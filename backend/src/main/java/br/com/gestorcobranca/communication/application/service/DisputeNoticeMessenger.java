package br.com.gestorcobranca.communication.application.service;

import br.com.gestorcobranca.collection.application.port.spi.DisputeDebtorMessenger;
import br.com.gestorcobranca.communication.domain.model.Message;
import br.com.gestorcobranca.communication.domain.repository.MessageRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Implementa a porta do collection para a resposta da contestação ao devedor (ADR-0010, {@code collection :: spi}):
 * mensagem transacional por e-mail ou WhatsApp, com o porteiro de contato na categoria {@code TRANSACTIONAL}. A
 * mensagem segue o fluxo normal (fila de envio, conversa, linha do tempo e interação no caso).
 */
@Component
@Transactional
class DisputeNoticeMessenger implements DisputeDebtorMessenger {

    private final MessageService messageService;
    private final MessageRepository messages;
    private final TransactionalChannels channels;

    DisputeNoticeMessenger(MessageService messageService, MessageRepository messages, TransactionalChannels channels) {
        this.messageService = messageService;
        this.messages = messages;
        this.channels = channels;
    }

    @Override
    @Transactional(readOnly = true)
    public List<ChannelCheck> check(UUID debtorId, UUID creditorId) {
        return channels.check(debtorId, creditorId).stream().map(c -> new ChannelCheck(c.channel(), c.allowed(),
                c.reasons(), c.nextAllowedAt(), c.contactId(), c.maskedContact())).toList();
    }

    @Override
    public Sent send(Notice notice) {
        Message m = messageService.queueTransactional(notice.debtorId(), notice.creditorId(), notice.caseId(),
                notice.channel(), notice.contactId(), notice.subject(), notice.body(), "dispute", notice.disputeId());
        return new Sent(m.getId(), m.getStatus().name(), m.getFailureCode(), m.getFailureDetail());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Status> status(UUID messageId) {
        return messages.findById(messageId).map(m -> new Status(m.getId(), m.getStatus().name(), m.getFailureCode(),
                m.getFailureDetail(), m.getStatusAt()));
    }
}
