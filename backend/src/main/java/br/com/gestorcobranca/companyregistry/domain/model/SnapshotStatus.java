package br.com.gestorcobranca.companyregistry.domain.model;

/**
 * Estado de um mês da base ({@code companyregistry.md} §6): o último passo concluído. {@code PURGED} é o mês que já foi
 * ativo e cuja tabela foi reaproveitada por uma carga posterior.
 */
public enum SnapshotStatus {
    DISCOVERED, DOWNLOADED, STAGED, LOADED, VALIDATED, ACTIVE, RETIRED, PURGED, REJECTED, FAILED;

    /** Ainda há passo a executar. */
    public boolean inProgress() {
        return this == DISCOVERED || this == DOWNLOADED || this == STAGED || this == LOADED || this == VALIDATED;
    }
}
