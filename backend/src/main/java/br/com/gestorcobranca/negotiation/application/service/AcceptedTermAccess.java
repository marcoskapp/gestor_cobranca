package br.com.gestorcobranca.negotiation.application.service;

import br.com.gestorcobranca.negotiation.domain.model.agreement.AcceptanceEvidence;
import br.com.gestorcobranca.negotiation.domain.model.agreement.AcceptanceEvidence.TermReference;
import br.com.gestorcobranca.negotiation.domain.model.term.DebtorDocumentDisplay;
import br.com.gestorcobranca.negotiation.domain.repository.AgreementTermTemplateRepository;
import br.com.gestorcobranca.shared.logging.access.AccessEvent;
import br.com.gestorcobranca.shared.logging.access.AccessEventType;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.security.ScopeAccessDeniedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

/**
 * Download do termo aceito (decisão do responsável de 09/12/2026, risco SEG-20261209-TC10, opção B): quando o modelo
 * do credor aplicado no aceite pede o documento completo do devedor, o PDF guardado traz o CPF/CNPJ inteiro; baixá-lo
 * exige {@code DEBTOR_SENSITIVE_VIEW} (o próprio devedor, no portal, sempre baixa o seu) e cada download fica no log
 * de acesso como leitura de dado sensível. O modelo publicado é imutável, então a versão gravada no aceite diz como
 * o documento saiu.
 */
@Component
class AcceptedTermAccess {

    private static final Logger LOG = LoggerFactory.getLogger(AcceptedTermAccess.class);

    private final AgreementTermTemplateRepository templates;
    private final AccessScope accessScope;
    private final CurrentActor currentActor;
    private final AccessLogger accessLogger;

    AcceptedTermAccess(AgreementTermTemplateRepository templates, AccessScope accessScope, CurrentActor currentActor,
                       AccessLogger accessLogger) {
        this.templates = templates;
        this.accessScope = accessScope;
        this.currentActor = currentActor;
        this.accessLogger = accessLogger;
    }

    /** O termo guardado foi gerado com o documento completo do devedor. */
    boolean fullDocument(AcceptanceEvidence acceptance) {
        TermReference term = acceptance == null ? null : acceptance.termReference();
        if (term == null || term.templateId() == null) {
            return false;
        }
        return templates.findById(term.templateId())
                .map(t -> t.content().debtorDocument() == DebtorDocumentDisplay.FULL)
                .orElseGet(() -> {
                    // modelo publicado não é removido; se faltar, trata como documento completo (falha fechada)
                    LOG.atWarn().addKeyValue("termTemplateId", term.templateId())
                            .log("Modelo do termo citado no aceite não encontrado; download tratado como restrito");
                    return true;
                });
    }

    /** Exige a permissão (e registra a leitura) antes de entregar um termo com documento completo. */
    void requireDownload(AcceptanceEvidence acceptance, String resource, UUID resourceId, UUID debtorId) {
        if (!fullDocument(acceptance)) {
            return;
        }
        Actor actor = currentActor.get();
        if (DebtorSelfScope.isDebtor(actor)) {
            return;
        }
        // lista fechada, como na prévia: só usuário com a permissão (assistente e integrações, nunca)
        if (!actor.isUser()) {
            throw new ScopeAccessDeniedException();
        }
        accessScope.requirePermission(Permission.DEBTOR_SENSITIVE_VIEW);
        accessLogger.log(AccessEvent.of(AccessEventType.SENSITIVE_DATA_VIEWED, actor, Map.of("resource", "debtor",
                "resourceId", debtorId.toString(), "field", "document", "purpose", "AGREEMENT_TERM",
                "via", resource, "viaId", resourceId.toString())));
    }
}
