package br.com.gestorcobranca.communication.application.service;

import br.com.gestorcobranca.communication.domain.model.Message;
import br.com.gestorcobranca.negotiation.application.port.spi.TermReadingMessenger;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Implementa a porta do negotiation para o envio do link de leitura do termo de acordo ao devedor
 * ({@code negotiation :: spi}): mensagem transacional por e-mail ou WhatsApp, com o porteiro de contato na categoria
 * {@code TRANSACTIONAL}. A mensagem segue o fluxo normal (fila de envio, conversa, linha do tempo e interação no
 * caso) e a situação chega ao negotiation por {@code MessageStatusChanged}.
 */
@Component
@Transactional
class TermReadingNoticeMessenger implements TermReadingMessenger {

    static final String REFERENCE_TYPE = "term_reading_link";

    private final MessageService messageService;
    private final TransactionalChannels channels;

    TermReadingNoticeMessenger(MessageService messageService, TransactionalChannels channels) {
        this.messageService = messageService;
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
                notice.channel(), notice.contactId(), notice.subject(), notice.body(), REFERENCE_TYPE,
                notice.linkId());
        return new Sent(m.getId(), m.getStatus().name(), m.getFailureCode(), m.getFailureDetail());
    }
}
