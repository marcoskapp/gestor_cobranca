package br.com.gestorcobranca.companyregistry.application.service;

import br.com.gestorcobranca.companyregistry.application.port.in.CompanyRegistration;
import br.com.gestorcobranca.companyregistry.application.port.in.CompanyRegistryLookup;
import br.com.gestorcobranca.companyregistry.application.port.in.DiscardedLoad;
import br.com.gestorcobranca.companyregistry.application.port.in.RegistrySnapshot;
import br.com.gestorcobranca.companyregistry.application.port.out.RegistryReader;
import br.com.gestorcobranca.companyregistry.domain.model.LegalNatures;
import br.com.gestorcobranca.companyregistry.domain.model.RegistrationStatus;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.Document;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Consulta à base ativa ({@code companyregistry.md} §8). Entra na transação de quem chama (sem segunda conexão) e não
 * guarda rastro de consulta; só contagens vão para a métrica.
 */
@Service
class CompanyRegistryLookupService implements CompanyRegistryLookup {

    private final RegistryReader reader;
    private final MeterRegistry meterRegistry;

    CompanyRegistryLookupService(RegistryReader reader, MeterRegistry meterRegistry) {
        this.reader = reader;
        this.meterRegistry = meterRegistry;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Document, CompanyRegistration> find(Collection<Document> cnpjs) {
        if (cnpjs.size() > MAX_BATCH) {
            throw new BusinessRuleException("company_registry.batch_too_large",
                    "No máximo " + MAX_BATCH + " CNPJs por consulta");
        }
        Map<String, Document> byNumber = new LinkedHashMap<>();
        for (Document document : cnpjs) {
            if (document == null || document.type() != Document.DocumentType.CNPJ) {
                throw new BusinessRuleException("company_registry.not_cnpj", "A base do CNPJ só responde por CNPJ");
            }
            byNumber.put(document.number(), document);
        }
        if (byNumber.isEmpty()) {
            return Map.of();
        }
        Map<Document, CompanyRegistration> result = new LinkedHashMap<>();
        for (RegistryReader.Row row : reader.find(byNumber.keySet())) {
            Document document = byNumber.get(row.cnpj());
            if (document != null) {
                result.put(document, toRegistration(document, row));
            }
        }
        meterRegistry.counter("companyregistry.lookup", "outcome", "found").increment(result.size());
        meterRegistry.counter("companyregistry.lookup", "outcome", "not_found").increment(byNumber.size() - result.size());
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<RegistrySnapshot> currentSnapshot() {
        return reader.active().map(a -> new RegistrySnapshot(a.referenceMonth(), a.activatedAt(), a.loadId()));
    }

    @Override
    @Transactional(readOnly = true)
    public List<DiscardedLoad> discardedLoads() {
        return reader.discarded().stream()
                .map(d -> new DiscardedLoad(d.loadId(), d.referenceMonth(), d.discardedAt())).toList();
    }

    static CompanyRegistration toRegistration(Document document, RegistryReader.Row row) {
        boolean naturalPerson = row.legalNature() == null || LegalNatures.isNaturalPerson(row.legalNature());
        CompanyRegistration.Status status = switch (RegistrationStatus.fromCode(row.registrationStatus())
                .orElseThrow(() -> new IllegalStateException("situação fora do catálogo"))) {
            case NULL_REGISTRATION -> CompanyRegistration.Status.NULL_REGISTRATION;
            case ACTIVE -> CompanyRegistration.Status.ACTIVE;
            case SUSPENDED -> CompanyRegistration.Status.SUSPENDED;
            case UNFIT -> CompanyRegistration.Status.UNFIT;
            case CLOSED -> CompanyRegistration.Status.CLOSED;
        };
        // pessoa natural: só situação, data e natureza, mesmo que a linha trouxesse mais (o check da tabela já impede)
        return new CompanyRegistration(document, status, row.statusDate(),
                naturalPerson ? null : row.statusReason(),
                naturalPerson || row.specialStatus() == null ? null : CompanyRegistration.SpecialStatus.valueOf(row.specialStatus()),
                naturalPerson ? null : row.specialStatusDate(), row.legalNature(), naturalPerson,
                naturalPerson ? null : row.openedOn(), naturalPerson ? null : row.mainCnae(), row.referenceMonth(),
                row.loadId());
    }
}
