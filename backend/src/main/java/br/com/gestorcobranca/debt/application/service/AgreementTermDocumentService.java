package br.com.gestorcobranca.debt.application.service;

import br.com.gestorcobranca.debt.application.port.in.terms.AgreementTermDocuments;
import br.com.gestorcobranca.debt.domain.model.Debtor;
import br.com.gestorcobranca.shared.domain.Document;
import br.com.gestorcobranca.shared.logging.access.AccessEvent;
import br.com.gestorcobranca.shared.logging.access.AccessEventType;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.security.CurrentActor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Documento completo do devedor só para o termo de acordo cujo modelo pede a identificação completa: não exige a
 * permissão de ver dado sensível (o devedor no portal e o assistente também emitem o termo), mas exige o devedor
 * visível ao ator e registra cada leitura com a finalidade.
 */
@Service
@Transactional(readOnly = true)
class AgreementTermDocumentService implements AgreementTermDocuments {

    private final DebtorVisibility visibility;
    private final AccessLogger accessLogger;
    private final CurrentActor currentActor;

    AgreementTermDocumentService(DebtorVisibility visibility, AccessLogger accessLogger, CurrentActor currentActor) {
        this.visibility = visibility;
        this.accessLogger = accessLogger;
        this.currentActor = currentActor;
    }

    @Override
    public Optional<String> fullDocument(UUID debtorId, UUID proposalId) {
        Debtor debtor = visibility.requireVisible(debtorId);
        Optional<Document> document = debtor.document();
        if (document.isEmpty()) {
            return Optional.empty();
        }
        Map<String, String> details = new LinkedHashMap<>();
        details.put("resource", "debtor");
        details.put("resourceId", debtorId.toString());
        details.put("field", "document");
        details.put("purpose", "AGREEMENT_TERM");
        if (proposalId != null) {
            details.put("proposalId", proposalId.toString());
        }
        accessLogger.log(AccessEvent.of(AccessEventType.SENSITIVE_DATA_VIEWED, currentActor.get(), details));
        return Optional.of(document.get().formatted());
    }
}
