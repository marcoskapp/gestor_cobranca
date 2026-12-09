package br.com.gestorcobranca.debt.domain.model;

import br.com.gestorcobranca.debt.domain.service.CompanyQualificationCalculator;
import br.com.gestorcobranca.shared.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * Estado guardado da qualificação do devedor PJ (F2.3c-1, ADR 0021): o resumo do {@link CompanyQualificationCalculator}
 * e as entradas que mudam fora de uma verificação nova. Fonte única para fila, segmento, indicadores e portal; nenhum
 * consumidor recalcula o resumo (SEG-20261207-26). Só enums, datas e ids. Linha ausente vale "não verificada".
 */
@Entity
@Table(name = "company_qualification_state", schema = "debt")
public class CompanyQualificationState extends TenantScopedEntity {

    @Column(name = "debtor_id", nullable = false, updatable = false)
    private UUID debtorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 15)
    private CompanyQualificationCalculator.Status status;

    @Enumerated(EnumType.STRING)
    @Column(name = "registration_result", length = 20)
    private VerificationResult registrationResult;

    @Column(name = "insolvency_active", nullable = false)
    private boolean insolvencyActive;

    @Column(name = "divergent", nullable = false)
    private boolean divergent;

    @Column(name = "natural_person", nullable = false)
    private boolean naturalPerson;

    @Column(name = "stale_from")
    private LocalDate staleFrom;

    @Column(name = "registry_snapshot")
    private LocalDate registrySnapshot;

    @Column(name = "registry_load_id")
    private UUID registryLoadId;

    @Column(name = "computed_at", nullable = false)
    private Instant computedAt;

    @Column(name = "calculator_version", nullable = false)
    private short calculatorVersion;

    protected CompanyQualificationState() {
    }

    public CompanyQualificationState(UUID debtorId) {
        this.debtorId = Objects.requireNonNull(debtorId);
    }

    /** Resumo, situação cadastral ou insolvência mudaram (o que vai para o histórico). */
    public boolean differsFrom(CompanyQualificationCalculator.Stored s) {
        return status != s.summary().status() || registrationResult != s.registrationResult()
                || insolvencyActive != s.insolvencyActive();
    }

    /** Grava o cálculo; devolve {@code true} se o resumo, a situação ou a insolvência mudaram. */
    public boolean apply(CompanyQualificationCalculator.Stored s, Instant now) {
        boolean changed = status == null || differsFrom(s);
        status = s.summary().status();
        registrationResult = s.registrationResult();
        insolvencyActive = s.insolvencyActive();
        divergent = s.summary().divergent();
        naturalPerson = s.summary().naturalPerson();
        staleFrom = s.staleFrom();
        registrySnapshot = s.registrySnapshot();
        registryLoadId = s.registryLoadId();
        computedAt = now;
        calculatorVersion = CompanyQualificationCalculator.VERSION;
        return changed;
    }

    /** Alguma verificação usada passou da validade (aviso; não muda o resumo). */
    public boolean isStale(LocalDate today) {
        return staleFrom != null && !today.isBefore(staleFrom);
    }

    public UUID getDebtorId() {
        return debtorId;
    }

    public CompanyQualificationCalculator.Status getStatus() {
        return status;
    }

    public VerificationResult getRegistrationResult() {
        return registrationResult;
    }

    public boolean isInsolvencyActive() {
        return insolvencyActive;
    }

    public boolean isDivergent() {
        return divergent;
    }

    public boolean isNaturalPerson() {
        return naturalPerson;
    }

    public LocalDate getStaleFrom() {
        return staleFrom;
    }

    public LocalDate getRegistrySnapshot() {
        return registrySnapshot;
    }

    public UUID getRegistryLoadId() {
        return registryLoadId;
    }

    public Instant getComputedAt() {
        return computedAt;
    }

    public short getCalculatorVersion() {
        return calculatorVersion;
    }
}
