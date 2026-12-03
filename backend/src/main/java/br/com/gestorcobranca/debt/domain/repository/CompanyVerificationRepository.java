package br.com.gestorcobranca.debt.domain.repository;

import br.com.gestorcobranca.debt.domain.model.CompanyVerification;
import br.com.gestorcobranca.debt.domain.model.VerificationKind;

import java.time.Instant;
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
}
