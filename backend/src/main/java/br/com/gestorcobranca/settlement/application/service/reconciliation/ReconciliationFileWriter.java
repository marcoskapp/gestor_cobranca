package br.com.gestorcobranca.settlement.application.service.reconciliation;

import br.com.gestorcobranca.debt.application.port.in.references.TitleDisplayReferences.TitleDisplay;
import br.com.gestorcobranca.settlement.application.port.out.ReconciliationMovements.MovementRow;
import br.com.gestorcobranca.settlement.application.service.reconciliation.MovementReader.MovementLine;
import br.com.gestorcobranca.settlement.domain.model.LineKind;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.export.SpreadsheetSafety;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Escritor do arquivo de baixas do credor, layout v1 ({@code docs/negocio/layout-baixas-credor.md}): CSV UTF-8,
 * separador {@code ;}, fim de linha CRLF, valores com ponto decimal e datas ISO. Primeira linha: os nomes das colunas;
 * depois uma linha {@code CABECALHO} (versão, credor, período e geração), as linhas de movimento e uma linha
 * {@code TOTAL} por tipo de movimento (soma das linhas daquele tipo). Lista branca de colunas (RS-131): nada de nome,
 * documento, contato, pagador, texto livre, negociador, alçada, score ou retenção. Todo texto passa por
 * {@link SpreadsheetSafety#neutralize} (RS-133). Códigos estáveis em português, nunca o nome de um enum interno.
 * <p>
 * Em memória, com teto de bytes (RS-134): passou do teto → 422 {@code reconciliation.too_large}.
 */
public final class ReconciliationFileWriter {

    public static final int LAYOUT_VERSION = 1;

    /** Colunas do layout v1 (ordem e nomes estáveis: mudança = nova versão do layout). */
    public static final String[] HEADER = {
            "id_movimento", "tipo_movimento", "id_movimento_estornado", "data_disponivel", "data_pagamento",
            "data_movimento", "id_titulo", "parcela", "contrato", "referencia_mascarada", "valor_principal",
            "valor_juros", "valor_multa", "valor_encargos", "valor_honorarios", "valor_total",
            "componentes_disponiveis", "honorarios_assessoria", "honorarios_credor", "meio", "recebido_por",
            "acordo_id", "acordo_valor", "acordo_parcelas", "parcelas_pagas", "situacao_titulo_apos",
            "situacao_acordo_apos", "situacao_titulo_atual", "demonstrativo_numero"};

    private static final int VALUE_FROM = 10;
    private static final int VALUE_TO = 14;
    private static final int TOTAL = 15;
    private static final int AGENCY_HONORARIUM = 17;
    private static final int CREDITOR_HONORARIUM = 18;

    private static final Map<String, String> METHODS = Map.of("PIX", "PIX", "BOLETO", "BOLETO", "CARD", "CARTAO",
            "TRANSFER", "TRANSFERENCIA", "CASH", "DINHEIRO", "OTHER", "OUTRO");
    private static final Map<String, String> TITLE_STATUS = Map.of("OPEN", "ABERTO", "SETTLED", "QUITADO",
            "SUSPENDED", "SUSPENSO", "CANCELLED", "CANCELADO", "RETURNED", "DEVOLVIDO");
    private static final Map<String, String> AGREEMENT_STATUS = Map.of("FORMALIZED", "FORMALIZADO", "IN_PAYMENT",
            "EM_PAGAMENTO", "SETTLED", "QUITADO", "BROKEN", "QUEBRADO", "CANCELLED", "CANCELADO", "RENEGOTIATED",
            "RENEGOCIADO");

    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final CSVPrinter printer;
    private final long maxBytes;
    private final Map<LineKind, BigDecimal[]> totals = new EnumMap<>(LineKind.class);
    private int rows;

    /**
     * @param creditorName nome de exibição do credor (cabeçalho)
     * @param maxBytes     teto do arquivo em bytes
     */
    public ReconciliationFileWriter(String creditorName, LocalDate from, LocalDate to, Instant generatedAt,
                                    long maxBytes) {
        this.maxBytes = maxBytes;
        try {
            this.printer = new CSVPrinter(new OutputStreamWriter(out, StandardCharsets.UTF_8),
                    CSVFormat.DEFAULT.builder().setDelimiter(';').setRecordSeparator("\r\n").setHeader(HEADER).get());
            String[] header = empty();
            header[0] = "LAYOUT_V" + LAYOUT_VERSION;
            header[1] = "CABECALHO";
            header[2] = creditorName == null ? "" : creditorName;
            header[3] = from.toString();
            header[4] = to.toString();
            header[5] = generatedAt.toString();
            print(header);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        for (LineKind kind : List.of(LineKind.PAYMENT, LineKind.REVERSAL, LineKind.DISCOUNT, LineKind.DISCOUNT_REVERSAL)) {
            totals.put(kind, zeros());
        }
    }

    public void write(MovementLine line) {
        MovementRow r = line.row();
        LineKind kind = LineKind.valueOf(r.kind());
        TitleDisplay title = line.title();
        String[] row = empty();
        row[0] = r.lineId().toString();
        row[1] = kind.fileCode();
        row[2] = str(r.reversesLineId());
        row[3] = date(r.availableOn());
        row[4] = date(r.paidOn());
        row[5] = date(r.occurredOn());
        row[6] = title == null || title.titleReference() == null ? "" : title.titleReference();
        row[7] = title == null || title.installmentNumber() == null ? "" : title.installmentNumber().toString();
        row[8] = title == null || title.contractReference() == null ? "" : title.contractReference();
        row[9] = title != null && title.masked() ? "S" : "N";
        if (r.componentsKnown()) {
            row[10] = plain(r.principal());
            row[11] = plain(r.interest());
            row[12] = plain(r.fine());
            row[13] = plain(r.fees());
            row[14] = plain(r.honorarium());
        }
        row[15] = plain(r.total());
        row[16] = r.componentsKnown() ? "S" : "N";
        row[17] = plain(line.agencyHonorarium());
        row[18] = plain(line.creditorHonorarium());
        row[19] = r.method() == null ? "" : METHODS.getOrDefault(r.method(), "OUTRO");
        row[20] = "CREDITOR".equals(r.receivedBy()) ? "CREDOR" : "ASSESSORIA";
        row[21] = str(r.agreementId());
        row[22] = r.agreementId() == null ? "" : plain(r.agreementAmount());
        row[23] = r.agreementId() == null || r.agreementInstallmentCount() == null ? ""
                : r.agreementInstallmentCount().toString();
        row[24] = r.installmentNumbers().stream().map(String::valueOf).collect(Collectors.joining(";"));
        row[25] = r.titleStatusAfter() == null ? "" : TITLE_STATUS.getOrDefault(r.titleStatusAfter(), "");
        row[26] = r.agreementStatusAfter() == null ? "" : AGREEMENT_STATUS.getOrDefault(r.agreementStatusAfter(), "");
        row[27] = title == null ? "" : TITLE_STATUS.getOrDefault(title.currentStatus(), "");
        row[28] = r.statementSequence() == null ? "" : r.statementSequence().toString();
        accumulate(kind, r, line);
        print(row);
        rows++;
    }

    /** Fecha o arquivo com as linhas TOTAL e devolve o conteúdo. */
    public byte[] finish() {
        totals.forEach((kind, sum) -> {
            String[] row = empty();
            row[0] = "TOTAL";
            row[1] = kind.fileCode();
            for (int i = VALUE_FROM; i <= VALUE_TO; i++) {
                row[i] = sum[i - VALUE_FROM].setScale(2).toPlainString();
            }
            row[TOTAL] = sum[5].setScale(2).toPlainString();
            row[AGENCY_HONORARIUM] = sum[6].setScale(2).toPlainString();
            row[CREDITOR_HONORARIUM] = sum[7].setScale(2).toPlainString();
            print(row);
        });
        try {
            printer.close(true);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        requireWithinLimit();
        return out.toByteArray();
    }

    public int rows() {
        return rows;
    }

    private void accumulate(LineKind kind, MovementRow r, MovementLine line) {
        BigDecimal[] sum = totals.computeIfAbsent(kind, k -> zeros());
        List<BigDecimal> values = Arrays.asList(r.principal(), r.interest(), r.fine(), r.fees(), r.honorarium(),
                r.total(), line.agencyHonorarium(), line.creditorHonorarium());
        for (int i = 0; i < values.size(); i++) {
            if (values.get(i) != null) {
                sum[i] = sum[i].add(values.get(i));
            }
        }
    }

    private void print(String[] row) {
        try {
            List<String> values = new ArrayList<>(row.length);
            for (String v : row) {
                values.add(SpreadsheetSafety.neutralize(v));
            }
            printer.printRecord(values);
            printer.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        requireWithinLimit();
    }

    private void requireWithinLimit() {
        if (out.size() > maxBytes) {
            throw tooLarge();
        }
    }

    public static BusinessRuleException tooLarge() {
        return new BusinessRuleException("reconciliation.too_large",
                "O período escolhido tem movimentos demais para um arquivo. Escolha um período menor.");
    }

    private static String[] empty() {
        String[] row = new String[HEADER.length];
        Arrays.fill(row, "");
        return row;
    }

    private static BigDecimal[] zeros() {
        BigDecimal[] values = new BigDecimal[8];
        Arrays.fill(values, BigDecimal.ZERO);
        return values;
    }

    private static String plain(BigDecimal value) {
        return value == null ? "" : value.setScale(2).toPlainString();
    }

    private static String date(LocalDate value) {
        return value == null ? "" : value.toString();
    }

    private static String str(Object value) {
        return value == null ? "" : value.toString();
    }
}
