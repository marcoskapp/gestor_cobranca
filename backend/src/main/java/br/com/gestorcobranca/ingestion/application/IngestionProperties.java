package br.com.gestorcobranca.ingestion.application;

import br.com.gestorcobranca.debt.application.port.in.AnonymizedSubjectQueries;
import br.com.gestorcobranca.ingestion.domain.model.CanonicalField;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

import java.time.Duration;

/**
 * Parâmetros da ingestão ({@code app.ingestion.*}). Os limites protegem a aplicação de arquivos
 * maliciosos ou acidentalmente enormes; os padrões atendem cargas de até um milhão de títulos.
 *
 * @param maxFileSize                tamanho máximo do arquivo enviado (padrão 50 MB)
 * @param maxRows                    linhas de dados por lote (padrão 1.000.000); verificado na leitura prévia
 * @param maxApiRecords              registros por requisição da API de importação (padrão 1.000)
 * @param blockSize                  linhas por bloco: cada bloco confirma contadores, ocorrências e checkpoint (padrão 500)
 * @param sliceDuration              tempo máximo de uma execução do job; ao atingi-lo, o lote continua em
 *                                   nova execução a partir do checkpoint (padrão 2 min, bem abaixo do lease)
 * @param maxIssuesPerBatch          ocorrências gravadas por lote; além disso são apenas contadas (padrão 50.000)
 * @param xlsxMaxUncompressedSize    soma dos tamanhos descompactados das partes do XLSX (padrão 1 GB)
 * @param xlsxMaxSharedStringsSize   tamanho descompactado da tabela de textos, que fica em memória (padrão 100 MB)
 * @param xlsxMaxEntries             partes no pacote XLSX (padrão 1.000)
 * @param xlsxMaxCompressionRatio    razão máxima de descompactação por parte (padrão 100:1)
 * @param subjectRecheckSlack        folga antes do início do lote na reconferência do titular anonimizado no
 *                                   encerramento (padrão 1 h, mínimo 5 min; decisão 1625): a data da anonimização é
 *                                   gravada no começo da transação dela e as datas vêm do relógio de cada instância
 * @param stalledBatchAfter          lote recebido ou em processamento sem atualização há este tempo e sem job de
 *                                   processamento ativo é encerrado como falho pela varredura (padrão 2 h, mínimo
 *                                   30 min, acima das novas tentativas do job; SEG-20261202-05, decisão 1627)
 */
@ConfigurationProperties(prefix = "app.ingestion")
public record IngestionProperties(DataSize maxFileSize, int maxRows, int maxApiRecords, int blockSize,
                                  Duration sliceDuration, int maxIssuesPerBatch, DataSize xlsxMaxUncompressedSize,
                                  DataSize xlsxMaxSharedStringsSize, int xlsxMaxEntries, int xlsxMaxCompressionRatio,
                                  Duration subjectRecheckSlack, Duration stalledBatchAfter) {

    /** Piso do tempo sem atualização para a varredura de lotes parados (decisão 1627). */
    public static final Duration MIN_STALLED_BATCH_AFTER = Duration.ofMinutes(30);

    /** Piso da folga da reconferência do titular anonimizado (decisão 1625). */
    public static final Duration MIN_SUBJECT_RECHECK_SLACK = Duration.ofMinutes(5);

    /** Devedor e os coobrigados do layout canônico (cada um vira cadastro conferido contra o titular eliminado). */
    private static final int PEOPLE_PER_ROW = 1 + (int) java.util.Arrays.stream(CanonicalField.values())
            .filter(f -> f.name().startsWith("CO_OBLIGOR_") && f.name().endsWith("_DOCUMENT")).count();

    public IngestionProperties {
        maxFileSize = maxFileSize == null ? DataSize.ofMegabytes(50) : maxFileSize;
        maxRows = maxRows <= 0 ? 1_000_000 : maxRows;
        maxApiRecords = maxApiRecords <= 0 ? 1000 : maxApiRecords;
        blockSize = blockSize <= 0 ? 500 : blockSize;
        // devedor e até dois coobrigados por linha numa só consulta do titular eliminado (decisão 1471)
        if (blockSize * PEOPLE_PER_ROW > AnonymizedSubjectQueries.MAX_ERASED_SUBJECT_DOCUMENTS) {
            throw new IllegalArgumentException("app.ingestion.block-size acima de %d linhas".formatted(
                    AnonymizedSubjectQueries.MAX_ERASED_SUBJECT_DOCUMENTS / PEOPLE_PER_ROW));
        }
        sliceDuration = sliceDuration == null || sliceDuration.isNegative() || sliceDuration.isZero()
                ? Duration.ofMinutes(2) : sliceDuration;
        maxIssuesPerBatch = maxIssuesPerBatch <= 0 ? 50_000 : maxIssuesPerBatch;
        xlsxMaxUncompressedSize = xlsxMaxUncompressedSize == null ? DataSize.ofGigabytes(1) : xlsxMaxUncompressedSize;
        xlsxMaxSharedStringsSize = xlsxMaxSharedStringsSize == null ? DataSize.ofMegabytes(100) : xlsxMaxSharedStringsSize;
        xlsxMaxEntries = xlsxMaxEntries <= 0 ? 1000 : xlsxMaxEntries;
        xlsxMaxCompressionRatio = xlsxMaxCompressionRatio <= 0 ? 100 : xlsxMaxCompressionRatio;
        // folga só para trás e com piso: estreitar a janela deixaria a linha escapar de novo (SEG-20261130-05)
        subjectRecheckSlack = subjectRecheckSlack == null ? Duration.ofHours(1) : subjectRecheckSlack;
        if (subjectRecheckSlack.compareTo(MIN_SUBJECT_RECHECK_SLACK) < 0) {
            throw new IllegalArgumentException("app.ingestion.subject-recheck-slack abaixo de "
                    + MIN_SUBJECT_RECHECK_SLACK);
        }
        stalledBatchAfter = stalledBatchAfter == null ? Duration.ofHours(2) : stalledBatchAfter;
        if (stalledBatchAfter.compareTo(MIN_STALLED_BATCH_AFTER) < 0) {
            throw new IllegalArgumentException("app.ingestion.stalled-batch-after abaixo de " + MIN_STALLED_BATCH_AFTER);
        }
    }

    /** Valores padrão (testes e ferramentas). */
    public static IngestionProperties defaults() {
        return new IngestionProperties(null, 0, 0, 0, null, 0, null, null, 0, 0, null, null);
    }
}
