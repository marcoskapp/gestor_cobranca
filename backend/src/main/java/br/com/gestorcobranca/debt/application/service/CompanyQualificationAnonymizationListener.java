package br.com.gestorcobranca.debt.application.service;

import br.com.gestorcobranca.shared.config.AsyncConfig;
import br.com.gestorcobranca.shared.events.TenantEventListener;
import br.com.gestorcobranca.shared.events.debt.DebtorAnonymized;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Anonimização do devedor (LGPD; docs/negocio/qualificacao-devedor-pj.md §8): as verificações públicas da empresa são
 * apagadas — guarda igual à dos dados do devedor.
 */
@Component
class CompanyQualificationAnonymizationListener extends TenantEventListener {

    private final CompanyQualificationService qualification;

    CompanyQualificationAnonymizationListener(CompanyQualificationService qualification) {
        this.qualification = qualification;
    }

    @Async(AsyncConfig.EVENT_EXECUTOR)
    @TransactionalEventListener
    void on(DebtorAnonymized event) {
        handleOnce(event, "debt.company-qualification-anonymized", () -> qualification.forget(event.debtorId()));
    }
}
