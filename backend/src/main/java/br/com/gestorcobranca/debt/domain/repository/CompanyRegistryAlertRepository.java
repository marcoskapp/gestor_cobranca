package br.com.gestorcobranca.debt.domain.repository;

import br.com.gestorcobranca.debt.domain.model.CompanyRegistryAlert;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Alertas da Receita (RLS por assessoria). */
public interface CompanyRegistryAlertRepository {

    CompanyRegistryAlert save(CompanyRegistryAlert alert);

    Optional<CompanyRegistryAlert> findById(UUID id);

    /** Abertos do devedor (no máximo um por tipo). */
    List<CompanyRegistryAlert> findOpenByDebtorId(UUID debtorId);

    /**
     * Abertos do devedor que ainda pedem revisão, com o mesmo critério da lista: devedor com título em cobrança e
     * insolvência fora do marcador da empresa.
     */
    List<CompanyRegistryAlert> findReviewableByDebtorId(UUID debtorId);

    /**
     * Devedores cujo alerta foi fechado por "situação mudou" por uma automática de mês posterior ao ativo e não reabriu
     * (a base voltou ao mês anterior, decisão 1837): o job reavalia pela automática que voltou a valer.
     */
    List<UUID> findDebtorsClosedByDiscardedMonth(LocalDate activeSnapshot);

    /** O último encerrado por dispensa do devedor e tipo (a mesma situação não reabre). */
    Optional<CompanyRegistryAlert> findLastDismissed(UUID debtorId, CompanyRegistryAlert.Kind kind);

    /** Abertos de mês posterior ao ativo (a base voltou ao mês anterior). */
    List<CompanyRegistryAlert> findOpenAfter(LocalDate activeSnapshot);

    /** Abertos que vieram de carga descartada (o mês pode ter sido republicado e voltado a valer; decisão 1967). */
    List<CompanyRegistryAlert> findOpenFromLoads(java.util.Collection<UUID> loadIds);

    /**
     * Como {@link #findDebtorsClosedByDiscardedMonth}, pela carga: fechados por "situação mudou" por uma automática de
     * carga descartada, sem alerta aberto do tipo.
     */
    List<UUID> findDebtorsClosedByLoads(java.util.Collection<UUID> loadIds);

    /** Abertos de devedores sem título em cobrança (devolvidos, quitados ou cancelados). */
    List<CompanyRegistryAlert> findOpenWithoutActiveTitles();

    /** Abertos de recuperação judicial ou falência de devedores com o marcador de insolvência em curso. */
    List<CompanyRegistryAlert> findOpenInsolvencyUnderMarker();

    /** Dispensas encerradas antes do corte que ainda guardam o motivo (retenção, decisão 1902), até o limite. */
    List<UUID> findIdsWithDismissNoteClosedBefore(Instant cutoff, int limit);

    /**
     * Retenção do motivo da dispensa (SEG-20261207-03, decisão 1902): apaga o texto dos alertas e marca quando saiu; a
     * situação dispensada fica. @return motivos apagados
     */
    int purgeDismissNotes(List<UUID> ids, Instant now);

    /** Anonimização: apaga os alertas do devedor. */
    long deleteByDebtorId(UUID debtorId);
}
