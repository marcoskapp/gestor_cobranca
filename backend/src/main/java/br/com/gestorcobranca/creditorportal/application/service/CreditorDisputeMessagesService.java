package br.com.gestorcobranca.creditorportal.application.service;

import br.com.gestorcobranca.creditorportal.application.port.in.CreditorDisputeMessagesUseCases;
import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorRequestUseCases;
import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorRequestUseCases.DisputeConversation;
import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorRequestUseCases.DocumentContent;
import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorRequestUseCases.DocumentUpload;
import org.springframework.stereotype.Service;
import br.com.gestorcobranca.shared.domain.LimitExceededException;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/** Mensagens da contestação no portal do credor: traduz para a lista de campos permitidos do portal. */
@Service
@Transactional
class CreditorDisputeMessagesService implements CreditorDisputeMessagesUseCases {

    private final CreditorRequestUseCases requests;

    CreditorDisputeMessagesService(CreditorRequestUseCases requests) {
        this.requests = requests;
    }

    @Override
    @Transactional(readOnly = true)
    public MessagesView messages(UUID disputeId) {
        return view(requests.disputeConversation(disputeId));
    }

    @Override
    // a recusa por teto confirma a transação com o evento da recusa (nada mais foi gravado; SEG-20261205-77)
    @Transactional(noRollbackFor = LimitExceededException.class)
    public MessagesView send(UUID disputeId, String text, List<MessageUpload> documents, String idempotencyKey) {
        List<DocumentUpload> uploads = documents == null ? List.of() : documents.stream()
                .map(u -> new DocumentUpload(u.fileName(), null, -1, u.content())).toList();
        return view(requests.postDisputeMessage(disputeId, text, uploads, idempotencyKey));
    }

    @Override
    @Transactional(readOnly = true)
    public MessageDocumentContent download(UUID disputeId, UUID documentId) {
        DocumentContent f = requests.download(disputeId, documentId);
        return new MessageDocumentContent(f.fileName(), f.contentType(), f.size(), f.sha256(), f.content());
    }

    private static MessagesView view(DisputeConversation c) {
        return new MessagesView(c.readOnly(), c.awaitingAgency(), c.agencyDueOn(), c.agencyOverdue(),
                c.messages().stream().map(m -> new MessageItem(m.id(), m.sequenceNumber(), m.kind(), m.author(),
                        m.authorName(), m.sentAt(), m.text(), m.documents().stream().map(d -> new MessageDocument(d.id(),
                                d.fileName(), d.size(), d.status(), d.notScanned(), d.sha256(), d.fromAgency(),
                                d.downloadable())).toList())).toList());
    }
}
