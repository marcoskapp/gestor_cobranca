package br.com.gestorcobranca.debt.domain.repository;

import br.com.gestorcobranca.debt.domain.model.CompanyVerification;
import br.com.gestorcobranca.debt.domain.model.RegistryScope;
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

    /**
     * A que vale para o tipo (decisão 1772): a mais recente pela data do fato, a manual no empate e o registro mais
     * recente depois; automática fora do {@link RegistryScope} (mês posterior ao ativo ou carga descartada) não conta.
     */
    Optional<CompanyVerification> findEffective(UUID debtorId, VerificationKind kind, RegistryScope scope);

    /** A automática mais recente dentro do {@link RegistryScope} (pessoa natural e divergência). */
    Optional<CompanyVerification> findLatestAutomatic(UUID debtorId, RegistryScope scope);

    /** A automática do devedor na carga da base (uma no máximo; o mês republicado é outra carga). */
    Optional<CompanyVerification> findAutomatic(UUID debtorId, UUID loadId);

    /** Quais devedores já têm a automática da carga (releitura sob trava no lote). */
    Set<UUID> findDebtorIdsWithAutomatic(Collection<UUID> debtorIds, UUID loadId);

    /**
     * Pessoa natural confirmada pela Receita: apaga as verificações manuais de endereço, telefone, presença e
     * reputação (decisão do responsável de 05/12/2026; §2). @return quantas foram apagadas
     */
    long deleteManualNonRegistration(UUID debtorId);

    /**
     * Retenção das automáticas (decisão 1846): apaga, de meses anteriores a {@code keepFrom}, as automáticas que só
     * repetem a anterior do mesmo devedor (mesma situação, situação especial, natureza e pessoa natural). Ficam a
     * primeira de cada mudança e as dos meses a partir de {@code keepFrom}. As de carga descartada ficam fora da
     * comparação e não são apagadas (rastro do mês descartado, decisão 1967). @return quantas foram apagadas
     */
    int deleteRepeatedAutomaticBefore(LocalDate keepFrom, Collection<UUID> discardedLoads);

    /** Todas do devedor (pedido de acesso do titular), a mais recente primeiro. */
    List<CompanyVerification> findAllByDebtorIdOrderByVerifiedOnDescCreatedAtDesc(UUID debtorId);
}
