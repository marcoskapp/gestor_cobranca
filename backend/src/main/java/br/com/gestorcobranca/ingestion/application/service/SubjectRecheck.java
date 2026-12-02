package br.com.gestorcobranca.ingestion.application.service;

import br.com.gestorcobranca.debt.application.port.in.AnonymizedSubjectQueries;
import br.com.gestorcobranca.debt.application.port.in.AnonymizedSubjectQueries.AnonymizedKey;
import br.com.gestorcobranca.ingestion.application.IngestionProperties;
import br.com.gestorcobranca.ingestion.domain.model.ImportBatch;
import br.com.gestorcobranca.ingestion.domain.model.ImportBatchRow;
import br.com.gestorcobranca.ingestion.domain.model.SubjectBlock;
import br.com.gestorcobranca.ingestion.domain.repository.ImportBatchRowRepository;
import br.com.gestorcobranca.ingestion.domain.repository.SubjectBlockRepository;
import br.com.gestorcobranca.shared.crypto.ExternalIdDigest.Kind;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Reconferência do titular anonimizado no encerramento do lote (SEG-20261130-05, decisão 1625).
 *
 * <p>O bloco da carga consulta o titular anonimizado no início e só registra as linhas que não passam pela gravação
 * (prévia, erro de validação, excluída na conferência, recusada a pedido) no fim do bloco; o consumidor do
 * {@code DebtorAnonymized} procura uma vez. Se a anonimização confirma entre as duas coisas e o consumidor procura antes
 * do fim do bloco, a linha escapa. O encerramento roda depois do último bloco: toda anonimização que causou a escapada
 * já está visível aqui, e a que confirmar depois acha todas as linhas pelo consumidor — nenhuma trava nova.
 *
 * <p>Pede ao debt as chaves dos títulos do credor cujo devedor foi anonimizado desde o início do lote menos a folga
 * ({@code app.ingestion.subject-recheck-slack}: a data da anonimização é gravada no começo da transação dela) e casa com
 * todas as linhas registradas do lote. Devolve só as linhas ainda fora do registro de bloqueio do lote.
 */
@Component
class SubjectRecheck {

    /** Chaves por consulta às linhas do lote (a mesma fatia do consumidor). */
    static final int KEY_CHUNK = 500;

    private final AnonymizedSubjectQueries anonymizedSubjects;
    private final ImportBatchRowRepository rows;
    private final SubjectBlockRepository subjectBlocks;
    private final IngestionProperties properties;

    SubjectRecheck(AnonymizedSubjectQueries anonymizedSubjects, ImportBatchRowRepository rows,
                   SubjectBlockRepository subjectBlocks, IngestionProperties properties) {
        this.anonymizedSubjects = anonymizedSubjects;
        this.rows = rows;
        this.subjectBlocks = subjectBlocks;
        this.properties = properties;
    }

    /**
     * Linhas novas do titular anonimizado e os devedores delas (para o aviso ao credor).
     *
     * @param ran falso quando o lote não começou (nenhuma linha registrada) e nada foi consultado
     */
    record Found(boolean ran, List<SubjectBlock.Line> lines, Set<UUID> debtorIds) {

        static final Found NOT_RUN = new Found(false, List.of(), Set.of());

        boolean any() {
            return !lines.isEmpty();
        }

        @Override
        public String toString() {
            return "Found[ran=" + ran + ", lines=" + lines.size() + "]";
        }
    }

    /**
     * Na transação do chamador, com o lote travado: aberto (encerramento) ou já encerrado (reconferência adiada, decisão
     * 1626).
     */
    Found recheck(ImportBatch batch) {
        if (batch.getStartedAt() == null) {
            return Found.NOT_RUN;
        }
        Instant since = batch.getStartedAt().minus(properties.subjectRecheckSlack());
        Map<String, UUID> debtorByKey = anonymizedSubjects.anonymizedKeysSince(batch.getCreditorId(), since).stream()
                .filter(k -> k.kind() == Kind.TITLE)
                .collect(Collectors.toMap(AnonymizedKey::key, AnonymizedKey::debtorId, (a, b) -> a, LinkedHashMap::new));
        if (debtorByKey.isEmpty()) {
            return new Found(true, List.of(), Set.of());
        }
        // linhas já no registro de bloqueio (consumidor ou recusa no bloco): o registro não é idempotente
        Set<Long> known = subjectBlocks.findByBatchIdOrderByCreatedAtAsc(batch.getId()).stream()
                .flatMap(b -> b.getLineList().stream()).map(SubjectBlock.Line::getRowNumber)
                .collect(Collectors.toSet());
        Map<Long, SubjectBlock.Line> found = new TreeMap<>();
        Set<UUID> debtorIds = new LinkedHashSet<>();
        List<String> keys = List.copyOf(debtorByKey.keySet());
        for (int from = 0; from < keys.size(); from += KEY_CHUNK) {
            List<String> chunk = keys.subList(from, Math.min(keys.size(), from + KEY_CHUNK));
            for (ImportBatchRow row : rows.findByBatchIdAndTitleKeyIn(batch.getId(), chunk)) {
                if (known.contains(row.getRowNumber())) {
                    continue;
                }
                found.putIfAbsent(row.getRowNumber(), new SubjectBlock.Line(row.getRowNumber(),
                        SubjectBlock.displayReference(row.getExternalId()), SubjectBlock.MatchedBy.TITLE_REFERENCE));
                debtorIds.add(debtorByKey.get(row.getTitleKey()));
            }
        }
        return new Found(true, List.copyOf(found.values()), debtorIds);
    }
}
