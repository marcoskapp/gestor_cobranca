package br.com.gestorcobranca.companyregistry.domain.model;

/**
 * Estado de um mês da base ({@code companyregistry.md} §6): o último passo concluído. {@code PURGED} é o mês que já foi
 * ativo e cuja tabela foi reaproveitada por uma carga posterior. {@code DISCARDED} é o mês que a plataforma tirou de uso
 * voltando ao anterior: terminal, nunca volta a ser ativado (a republicação pela Receita entra como carga nova;
 * decisão 1967).
 */
public enum SnapshotStatus {
    DISCOVERED, DOWNLOADED, STAGED, LOADED, VALIDATED, ACTIVE, RETIRED, PURGED, REJECTED, FAILED, DISCARDED;

    /** Ainda há passo a executar. */
    public boolean inProgress() {
        return this == DISCOVERED || this == DOWNLOADED || this == STAGED || this == LOADED || this == VALIDATED;
    }
}
