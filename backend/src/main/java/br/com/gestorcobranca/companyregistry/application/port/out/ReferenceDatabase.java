package br.com.gestorcobranca.companyregistry.application.port.out;

import br.com.gestorcobranca.companyregistry.domain.model.CompanyRecord;
import br.com.gestorcobranca.companyregistry.domain.model.EstablishmentRecord;
import br.com.gestorcobranca.companyregistry.domain.model.OperationRequest;
import br.com.gestorcobranca.companyregistry.domain.model.OperationResult;
import br.com.gestorcobranca.companyregistry.domain.model.RefreshFailure;
import br.com.gestorcobranca.companyregistry.domain.model.Snapshot;
import br.com.gestorcobranca.companyregistry.domain.model.SnapshotStatus;
import br.com.gestorcobranca.companyregistry.domain.model.TargetTable;

import java.time.Instant;
import java.time.YearMonth;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * Escrita da base do CNPJ com o papel próprio {@code app_reference_loader} ({@code companyregistry.md} §5), numa
 * conexão aberta só enquanto o job segura a trava. Cada operação roda na própria transação curta, salvo indicação.
 * Falhas viram {@link DatabaseException} com código fechado, nunca a mensagem do PostgreSQL (que pode trazer o CNPJ).
 */
public interface ReferenceDatabase {

    /** Credencial do loader configurada; sem ela o job fica desligado. */
    boolean configured();

    /**
     * Abre a sessão do loader e toma a trava consultiva de sessão do job; vazio se outra sessão já roda.
     */
    <T> Optional<T> inSession(Function<Session, T> work);

    interface Session {

        Optional<Snapshot> active();

        /** Mês com passo pendente (no máximo um). */
        Optional<Snapshot> inProgress();

        /** Maior mês já tentado, em qualquer estado menos descartado (o descartado é tratado à parte, AQ-01). */
        Optional<YearMonth> latestAttemptedMonth();

        void insert(Snapshot snapshot, Instant now);

        void save(Snapshot snapshot, Instant now);

        List<FileEntry> files(UUID snapshotId);

        void saveFile(UUID snapshotId, FileEntry entry);

        /** Volta todos os arquivos do mês para pendente (a origem republicou). */
        void resetFiles(UUID snapshotId);

        void truncateStaging();

        long copyCompanies(Iterator<CompanyRecord> records);

        long copyEstablishments(Iterator<EstablishmentRecord> records);

        StagingCounts stagingCounts();

        /**
         * Esvazia a tabela alvo numa transação curta com {@code lock_timeout} (SEG-20261204-40) e marca como
         * {@code PURGED} o mês aposentado que estava nela. Recusada pelo banco se a tabela for a ativa.
         */
        void truncateTarget(TargetTable table);

        /**
         * Carrega a faixa {@code [from, to)} de CNPJ (to nulo = até o fim) do staging para a tabela e grava {@code from}
         * como progresso do mês, na mesma transação: a retomada nunca repete uma faixa já gravada.
         */
        long loadRange(UUID snapshotId, TargetTable table, String from, String to);

        TargetCounts targetCounts(TargetTable table);

        /** Troca o mês ativo sob a trava consultiva da base, numa transação. */
        void activate(Snapshot snapshot, Instant now);

        /** Um mês pelo id, em qualquer estado. */
        Optional<Snapshot> snapshot(UUID id);

        /** Arquivos do descarte mais recente do mês (para saber se a Receita republicou; vazio se nunca descartado). */
        List<FileEntry> lastDiscardedFiles(YearMonth month);

        /** O pedido da plataforma pendente (no máximo um). */
        Optional<OperationRequest> pendingRequest();

        /** Recusa o pedido sem mudar a base. */
        void refuse(OperationRequest request, OperationResult result, Instant now);

        /**
         * Volta ao mês anterior numa transação, sob a trava da base: o ativo (o do pedido, na versão vista) vira
         * {@code DISCARDED} e o aposentado mais recente volta a ativo, se nenhum mês em andamento usa a tabela dele.
         * Grava o resultado no pedido na mesma transação.
         */
        OperationResult rollback(OperationRequest request, Instant now);

        /**
         * Ativa o mês recusado do pedido (na versão vista, o mais recente e com a tabela intacta — conferida antes pelo
         * serviço sob a trava de sessão), aposentando o ativo, numa transação sob a trava da base.
         */
        OperationResult release(OperationRequest request, Instant now);

        /**
         * Rearma o mês do pedido (falho ou recusado, na versão vista e o mais recente) no passo {@code resumeFrom}, com as
         * falhas zeradas e a tabela alvo a esvaziar de novo.
         */
        OperationResult retry(OperationRequest request, SnapshotStatus resumeFrom, Instant now);
    }

    record FileEntry(String name, long size, String etag, String sha256, String storageKey, boolean downloaded,
                     Instant downloadedAt) {
    }

    /** @param duplicateCompanyBases CNPJs básicos repetidos no arquivo de Empresas (natureza tratada como desconhecida) */
    record StagingCounts(long companies, long establishments, long duplicateCompanyBases) {
    }

    record TargetCounts(long loaded, long active, long withoutNature) {
    }

    class DatabaseException extends RuntimeException {
        private final RefreshFailure failure;
        private final String sqlState;

        public DatabaseException(RefreshFailure failure, String sqlState, Throwable cause) {
            super("Falha no banco da base do CNPJ (" + failure + ", SQLState " + sqlState + ")", cause);
            this.failure = failure;
            this.sqlState = sqlState;
        }

        public RefreshFailure failure() {
            return failure;
        }

        public String sqlState() {
            return sqlState;
        }
    }
}
