package br.com.gestorcobranca.debt.application.service;

import br.com.gestorcobranca.companyregistry.application.port.in.CompanyRegistration;
import br.com.gestorcobranca.debt.domain.model.CompanySpecialStatus;
import br.com.gestorcobranca.debt.domain.model.CompanyVerification;
import br.com.gestorcobranca.debt.domain.model.RegistryFacts;
import br.com.gestorcobranca.debt.domain.model.VerificationResult;
import br.com.gestorcobranca.debt.domain.repository.CompanyVerificationRepository;
import br.com.gestorcobranca.shared.audit.AuditEntry;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Grava a verificação automática da situação cadastral a partir da base aberta do CNPJ (qualificação F2.2), para a
 * consulta sob demanda e para o job. Quem chama já travou o devedor e conferiu que ele não foi anonimizado
 * (SEG-20261204-53) e que ainda não há automática do mês (idempotência por devedor e mês, SEG-20261204-49).
 * <p>
 * Pessoa natural confirmada pela Receita: as verificações manuais de endereço, telefone, presença e reputação são
 * apagadas, com auditoria (decisão do responsável de 05/12/2026; dado pessoal sem finalidade, §2).
 */
@Component
class CompanyRegistryVerifier {

    static final String METRIC_RECORDED = "debt.company_verification.recorded";

    private final CompanyVerificationRepository verifications;
    private final AuditTrail auditTrail;
    private final MeterRegistry meterRegistry;

    CompanyRegistryVerifier(CompanyVerificationRepository verifications, AuditTrail auditTrail,
                            MeterRegistry meterRegistry) {
        this.verifications = verifications;
        this.auditTrail = auditTrail;
        this.meterRegistry = meterRegistry;
    }

    /** Resultado da gravação: a verificação e quantas manuais de pessoa natural foram apagadas. */
    record Recorded(CompanyVerification verification, long personalDataErased) {
    }

    Recorded record(UUID debtorId, CompanyRegistration registration, LocalDate today) {
        CompanyVerification v = verifications.save(CompanyVerification.automatic(debtorId, facts(registration), today));
        long erased = 0;
        if (v.isNaturalPerson()) {
            erased = verifications.deleteManualNonRegistration(debtorId);
            if (erased > 0) {
                auditTrail.record(AuditEntry.of("company_verification.natural_person_erased", "debtor", debtorId)
                        .meta("verifications", erased)
                        .meta("sourceSnapshot", v.getSourceSnapshot()));
            }
        }
        meterRegistry.counter(METRIC_RECORDED, "kind", v.getKind().name(), "result", v.getResult().name(),
                "origin", v.getOrigin().name()).increment();
        return new Recorded(v, erased);
    }

    static RegistryFacts facts(CompanyRegistration r) {
        return new RegistryFacts(status(r.status()), r.statusDate(),
                r.specialStatus() == null ? null : CompanySpecialStatus.valueOf(r.specialStatus().name()),
                r.specialStatusDate(), r.legalNature(), r.naturalPerson(), r.openedOn(), r.mainCnae(),
                r.referenceMonth());
    }

    /** Mesmos nomes nos dois catálogos (situação cadastral da Receita). */
    private static VerificationResult status(CompanyRegistration.Status status) {
        return VerificationResult.valueOf(status.name());
    }
}
