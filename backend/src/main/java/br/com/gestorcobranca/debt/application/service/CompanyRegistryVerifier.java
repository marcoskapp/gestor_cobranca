package br.com.gestorcobranca.debt.application.service;

import br.com.gestorcobranca.companyregistry.application.port.in.CompanyRegistration;
import br.com.gestorcobranca.companyregistry.application.port.in.CompanyRegistryLookup;
import br.com.gestorcobranca.debt.domain.model.CompanySpecialStatus;
import br.com.gestorcobranca.debt.domain.model.CompanyVerification;
import br.com.gestorcobranca.debt.domain.model.RegistryFacts;
import br.com.gestorcobranca.debt.domain.model.CompanyQualificationTransition;
import br.com.gestorcobranca.debt.domain.model.RegistryScope;
import br.com.gestorcobranca.debt.domain.model.VerificationResult;
import br.com.gestorcobranca.debt.domain.repository.CompanyVerificationRepository;
import br.com.gestorcobranca.debt.domain.service.CnpjUnits;
import br.com.gestorcobranca.shared.domain.Document;
import br.com.gestorcobranca.shared.audit.AuditEntry;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Grava a verificação automática da situação cadastral a partir da base aberta do CNPJ (qualificação F2.2), para a
 * consulta sob demanda e para o job. Quem chama já travou o devedor e conferiu que ele não foi anonimizado
 * (SEG-20261204-53) e que ainda não há automática do mês (idempotência por devedor e mês, SEG-20261204-49).
 * <p>
 * Pessoa natural confirmada pela Receita: as verificações manuais de endereço, telefone, presença e reputação são
 * apagadas, com auditoria (decisão do responsável de 05/12/2026; dado pessoal sem finalidade, §2).
 * <p>
 * Depois de gravar, avalia os alertas da Receita (F2.2b): situação diferente de ativa em filial consulta também a
 * matriz na mesma base (decisões 1838 e 1847).
 */
@Component
class CompanyRegistryVerifier {

    static final String METRIC_RECORDED = "debt.company_verification.recorded";

    private final CompanyVerificationRepository verifications;
    private final AuditTrail auditTrail;
    private final MeterRegistry meterRegistry;
    private final CompanyRegistryLookup registry;
    private final CompanyRegistryAlerts alerts;
    private final RegistryScopes scopes;
    private final CompanyQualificationStates states;

    CompanyRegistryVerifier(CompanyVerificationRepository verifications, AuditTrail auditTrail,
                            MeterRegistry meterRegistry, CompanyRegistryLookup registry, CompanyRegistryAlerts alerts,
                            RegistryScopes scopes, CompanyQualificationStates states) {
        this.scopes = scopes;
        this.states = states;
        this.verifications = verifications;
        this.auditTrail = auditTrail;
        this.meterRegistry = meterRegistry;
        this.registry = registry;
        this.alerts = alerts;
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
        alerts.evaluate(v, headquartersActive(registration.cnpj(), v));
        // estado guardado na mesma transação (F2.3c-1): toda automática passa por aqui (carga, sob demanda, mensal)
        states.recompute(debtorId, currentScope(), CompanyQualificationTransition.Trigger.AUTOMATIC_VERIFICATION);
        return new Recorded(v, erased);
    }

    /**
     * O que conta da base agora: mês ativo e cargas descartadas, lidos do companyregistry na hora (decisão 1967; a lista
     * é curta e nunca fica guardada no debt).
     */
    RegistryScope currentScope() {
        return scopes.current();
    }

    /** Reavalia os alertas pela automática que voltou a valer (a base voltou ao mês anterior, decisão 1837). */
    void reevaluate(CompanyVerification v, Document cnpj) {
        alerts.evaluate(v, headquartersActive(cnpj, v));
    }

    /** Filial com situação diferente de ativa: a matriz está ativa no mesmo mês da base? (decisão 1838) */
    private boolean headquartersActive(Document cnpj, CompanyVerification v) {
        if (v.getResult() == VerificationResult.ACTIVE) {
            return false;
        }
        return CnpjUnits.headquartersOf(cnpj).map(hq -> registry.find(List.of(hq)).get(hq))
                .filter(r -> r.status() == CompanyRegistration.Status.ACTIVE
                        && r.loadId().equals(v.getSourceLoadId()))
                .isPresent();
    }

    static RegistryFacts facts(CompanyRegistration r) {
        return new RegistryFacts(status(r.status()), r.statusDate(),
                r.specialStatus() == null ? null : CompanySpecialStatus.valueOf(r.specialStatus().name()),
                r.specialStatusDate(), r.legalNature(), r.naturalPerson(), r.openedOn(), r.mainCnae(),
                r.referenceMonth(), r.loadId());
    }

    /** Mesmos nomes nos dois catálogos (situação cadastral da Receita). */
    private static VerificationResult status(CompanyRegistration.Status status) {
        return VerificationResult.valueOf(status.name());
    }
}
