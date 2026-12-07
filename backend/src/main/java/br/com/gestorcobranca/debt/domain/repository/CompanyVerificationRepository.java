package br.com.gestorcobranca.debt.domain.repository;

import br.com.gestorcobranca.debt.domain.model.CompanyVerification;
import br.com.gestorcobranca.debt.domain.model.VerificationKind;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Set;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CompanyVerificationRepository {

    CompanyVerification save(CompanyVerification verification);

    /** Histórico do devedor (até 50), a mais recente primeiro (data da consulta, depois registro). */
    List<CompanyVerification> findTop50ByDebtorIdOrderByVerifiedOnDescCreatedAtDesc(UUID debtorId);

    /** A mais recente de um tipo (o resumo usa no máximo uma por tipo). */
    Optional<CompanyVerification> findFirstByDebtorIdAndKindOrderByVerifiedOnDescCreatedAtDesc(UUID debtorId,
                                                                                            VerificationKind kind);

    /** Registros do devedor desde o instante (teto diário, decisão 1768). */
    long countByDebtorIdAndCreatedAtAfter(UUID debtorId, Instant since);

    /** Anonimização do devedor: apaga as verificações. @return quantas foram apagadas */
    long deleteByDebtorId(UUID debtorId);

    /** Data máxima: sem base ativa, toda automática conta. */
    LocalDate NO_ACTIVE_SNAPSHOT = LocalDate.of(9999, 12, 1);

    /**
     * A que vale para o tipo (decisão 1772): a mais recente pela data do fato, a manual no empate e o registro mais
     * recente depois; automática de mês posterior ao ativo (base que voltou ao mês anterior) não conta.
     *
     * @param activeSnapshot primeiro dia do mês ativo da base, ou {@link #NO_ACTIVE_SNAPSHOT}
     */
    Optional<CompanyVerification> findEffective(UUID debtorId, VerificationKind kind, LocalDate activeSnapshot);

    /** A automática mais recente até o mês ativo (pessoa natural e divergência). */
    Optional<CompanyVerification> findLatestAutomatic(UUID debtorId, LocalDate activeSnapshot);

    /** A automática do devedor no mês da base (uma no máximo). */
    Optional<CompanyVerification> findAutomatic(UUID debtorId, LocalDate snapshot);

    /** Quais devedores já têm a automática do mês (releitura sob trava no lote). */
    Set<UUID> findDebtorIdsWithAutomatic(Collection<UUID> debtorIds, LocalDate snapshot);

    /**
     * Pessoa natural confirmada pela Receita: apaga as verificações manuais de endereço, telefone, presença e
     * reputação (decisão do responsável de 05/12/2026; §2). @return quantas foram apagadas
     */
    long deleteManualNonRegistration(UUID debtorId);

    /**
     * Retenção das automáticas (decisão 1846): apaga, de meses anteriores a {@code keepFrom}, as automáticas que só
     * repetem a anterior do mesmo devedor (mesma situação, situação especial, natureza e pessoa natural). Ficam a
     * primeira de cada mudança e as dos meses a partir de {@code keepFrom}. @return quantas foram apagadas
     */
    int deleteRepeatedAutomaticBefore(LocalDate keepFrom);

    /** Todas do devedor (pedido de acesso do titular), a mais recente primeiro. */
    List<CompanyVerification> findAllByDebtorIdOrderByVerifiedOnDescCreatedAtDesc(UUID debtorId);
}
