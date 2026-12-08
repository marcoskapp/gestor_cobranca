package br.com.gestorcobranca.companyregistry.application.port.in;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Operação da base do CNPJ pela equipe da plataforma ({@code companyregistry.md} §7, ADR 0019): ver o andamento dos
 * meses e pedir liberar um mês recusado, voltar ao mês anterior ou tentar de novo. Só o ator do tenant da plataforma,
 * com a permissão; o pedido exige justificativa e o código atual do autenticador e é aplicado pelo job, que confere
 * tudo de novo sob as travas (decisões 1967–1970). Só ids, códigos, contagens e instantes: nenhum CNPJ.
 */
public interface CompanyRegistryOperations {

    /** Justificativa: entre {@value #JUSTIFICATION_MIN} e {@value #JUSTIFICATION_MAX} caracteres, só na auditoria. */
    int JUSTIFICATION_MIN = 20;
    int JUSTIFICATION_MAX = 500;

    /** Meses mais recentes mostrados. */
    int MONTHS = 12;

    /** Pedidos mais recentes mostrados. */
    int REQUESTS = 10;

    /** Andamento da base (permissão {@code PLATFORM_COMPANY_REGISTRY_VIEW}). */
    Overview overview();

    /** Pede a operação (permissão {@code PLATFORM_COMPANY_REGISTRY_MANAGE}, justificativa e código do autenticador). */
    RequestView request(OperationCommand command);

    /**
     * @param action            RELEASE, ROLLBACK ou RETRY
     * @param expectedUpdatedAt versão do mês que a pessoa viu (o pedido é recusado se o mês mudou)
     * @param code              código atual do autenticador (nunca gravado)
     */
    record OperationCommand(UUID snapshotId, String action, Instant expectedUpdatedAt, String justification,
                            String code) {

        @Override
        public String toString() {
            return "OperationCommand[snapshotId=" + snapshotId + ", action=" + action + "]";
        }
    }

    /**
     * @param jobEnabled  a carga está configurada nesta instalação (fonte e credencial do job)
     * @param months      meses mais recentes, o mais novo primeiro
     * @param pending     pedido esperando o job, se houver
     * @param requests    pedidos mais recentes (inclui o pendente)
     */
    record Overview(boolean jobEnabled, String windowStart, String windowEnd, List<MonthView> months,
                    RequestView pending, List<RequestView> requests) {
    }

    /**
     * @param actions        ações que a pessoa pode pedir agora para o mês (o job confere de novo)
     * @param releaseBlocked limite duro que impede liberar o mês recusado, se houver (TOO_FEW_ROWS, ACTIVE_SHARE...)
     */
    record MonthView(UUID id, String referenceMonth, String status, Counts counts, String failureStep,
                     String failureCode, Instant updatedAt, Instant discoveredAt, Instant validatedAt,
                     Instant activatedAt, Instant retiredAt, Instant discardedAt, boolean released,
                     List<String> actions, String releaseBlocked) {
    }

    /** Contagens da carga (estabelecimentos). */
    record Counts(long read, long rejected, long loaded, long active, long withoutNature) {
    }

    /**
     * @param requestedByMe o pedido é da própria pessoa (quem pediu fica na auditoria)
     * @param result        código do job ao tratar o pedido (RELEASED, STALE, LIMIT_EXCEEDED...), nulo se pendente
     */
    record RequestView(UUID id, String action, UUID snapshotId, String referenceMonth, Instant requestedAt,
                       Instant expiresAt, String status, String result, Instant appliedAt, boolean requestedByMe) {
    }
}
