package br.com.gestorcobranca.settlement.application.service.reconciliation;

import br.com.gestorcobranca.settlement.application.port.out.ReconciliationMovements;
import br.com.gestorcobranca.settlement.application.port.out.ReconciliationMovements.Cursor;
import br.com.gestorcobranca.settlement.application.port.out.ReconciliationMovements.MovementRow;
import br.com.gestorcobranca.shared.domain.TemporarilyUnavailableException;
import br.com.gestorcobranca.shared.persistence.StatementTimeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * Gera o arquivo de baixas do credor (layout v1) sob demanda, sem guardar (RS-134): conta as linhas do período até o
 * teto + 1 (acima do teto → 422 {@code reconciliation.too_large}, sem ler nada), lê em lotes pela chave e escreve em
 * memória com teto de bytes. Duração total limitada a {@code app.settlement.reconciliation.max-duration} (padrão 60 s;
 * conferida a cada lote, então pode passar dela em até um {@code statement_timeout}) → 503
 * {@code reconciliation.timeout}. Precisa de uma transação ativa do chamador (a de escrita do caso de uso, que grava o
 * evento de negócio da geração): aplica nela o {@code statement_timeout} local.
 * Nunca é um {@code SettlementExport} (não muda os arquivos nem os hashes do aceite do demonstrativo, RS-137).
 */
@Component
public class ReconciliationFileGenerator {

    static final int BATCH = 2000;

    private final ReconciliationMovements movements;
    private final MovementReader reader;
    private final StatementTimeout statementTimeout;
    private final long maxRows;
    private final long maxBytes;
    private final Duration timeout;
    private final Duration maxDuration;
    private final Clock clock;
    private final int batchSize;

    @Autowired
    ReconciliationFileGenerator(ReconciliationMovements movements, MovementReader reader,
                                StatementTimeout statementTimeout,
                                @Value("${app.settlement.reconciliation.max-rows:100000}") long maxRows,
                                @Value("${app.settlement.reconciliation.max-bytes:20971520}") long maxBytes,
                                @Value("${app.settlement.reconciliation.statement-timeout:PT15S}") Duration timeout,
                                @Value("${app.settlement.reconciliation.max-duration:PT60S}") Duration maxDuration,
                                Clock clock) {
        this(movements, reader, statementTimeout, maxRows, maxBytes, timeout, maxDuration, clock, BATCH);
    }

    /** @param batchSize linhas por lote (testes) */
    ReconciliationFileGenerator(ReconciliationMovements movements, MovementReader reader,
                                StatementTimeout statementTimeout, long maxRows, long maxBytes, Duration timeout,
                                Duration maxDuration, Clock clock, int batchSize) {
        if (maxRows < 1 || maxBytes < 1 || timeout.isNegative() || timeout.isZero() || maxDuration.isNegative()
                || maxDuration.isZero()) {
            throw new IllegalArgumentException("app.settlement.reconciliation.* precisa ser positivo");
        }
        this.maxDuration = maxDuration;
        this.batchSize = batchSize;
        this.clock = clock;
        this.movements = movements;
        this.reader = reader;
        this.statementTimeout = statementTimeout;
        this.maxRows = maxRows;
        this.maxBytes = maxBytes;
        this.timeout = timeout;
    }

    /**
     * @param rows       linhas de movimento (sem cabeçalho e totais)
     * @param sha256     hash do conteúdo (vai no cabeçalho {@code X-Content-SHA256}, RS-136)
     */
    public record GeneratedFile(String fileName, byte[] content, String sha256, int rows) {
    }

    public GeneratedFile generate(UUID creditorId, String creditorName, LocalDate from, LocalDate to,
                                  Instant generatedAt) {
        Instant deadline = Instant.now(clock).plus(maxDuration);
        statementTimeout.apply(timeout);
        if (movements.countAvailable(creditorId, from, to, maxRows + 1) > maxRows) {
            throw ReconciliationFileWriter.tooLarge();
        }
        ReconciliationFileWriter writer = new ReconciliationFileWriter(creditorName, from, to, generatedAt, maxBytes);
        Cursor after = null;
        while (true) {
            List<MovementRow> batch = movements.availableBatch(creditorId, from, to, after, batchSize);
            reader.complete(creditorId, batch).forEach(writer::write);
            if (writer.rows() > maxRows) {
                throw ReconciliationFileWriter.tooLarge();
            }
            if (batch.size() < batchSize) {
                break;
            }
            // duração total limitada (AQ-02): cada comando tem o statement_timeout; o laço, este prazo — conferido só
            // quando há próximo lote (RC2-02): o que já foi lido inteiro é entregue
            if (Instant.now(clock).isAfter(deadline)) {
                throw new TemporarilyUnavailableException("reconciliation.timeout",
                        "O arquivo demorou demais para ser gerado. Escolha um período menor ou tente mais tarde.", 60);
            }
            MovementRow last = batch.getLast();
            after = new Cursor(last.availableOn(), last.receiptId(), last.lineId());
        }
        byte[] content = writer.finish();
        return new GeneratedFile(fileName(from, to), content, sha256(content), writer.rows());
    }

    public static String fileName(LocalDate from, LocalDate to) {
        return "conciliacao-" + from + "-a-" + to + ".csv";
    }

    static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
