package br.com.gestorcobranca.communication.application.service;

import br.com.gestorcobranca.communication.domain.model.ChannelType;
import br.com.gestorcobranca.communication.domain.model.Message;
import br.com.gestorcobranca.communication.domain.repository.ChannelAccountRepository;
import br.com.gestorcobranca.communication.domain.repository.ConversationRepository;
import br.com.gestorcobranca.compliance.application.port.in.ContactGate;
import br.com.gestorcobranca.compliance.application.port.in.ContactGate.ContactDecision;
import br.com.gestorcobranca.compliance.application.port.in.ContactGate.ContactRequest;
import br.com.gestorcobranca.debt.application.port.in.DebtorContactUseCases;
import br.com.gestorcobranca.debt.application.port.in.DebtorContactUseCases.ChannelContact;
import br.com.gestorcobranca.shared.security.AccessScope;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Canais de uma mensagem transacional enviada por um usuário (e-mail ou WhatsApp): conta do canal configurada,
 * contato utilizável do devedor, decisão do porteiro na categoria {@code TRANSACTIONAL} e, no WhatsApp, a janela de
 * 24 h. Usado pelas portas de envio que outros módulos declaram (resposta da contestação, link de leitura do termo).
 */
@Component
@Transactional(readOnly = true)
class TransactionalChannels {

    private static final List<ChannelType> CHANNELS = List.of(ChannelType.EMAIL, ChannelType.WHATSAPP);

    private final ChannelAccountRepository accounts;
    private final DebtorContactUseCases debtorContacts;
    private final ContactGate gate;
    private final AccessScope accessScope;
    private final ConversationRepository conversations;
    private final Clock clock;

    TransactionalChannels(ChannelAccountRepository accounts, DebtorContactUseCases debtorContacts, ContactGate gate,
                          AccessScope accessScope, ConversationRepository conversations, Clock clock) {
        this.accounts = accounts;
        this.debtorContacts = debtorContacts;
        this.gate = gate;
        this.accessScope = accessScope;
        this.conversations = conversations;
        this.clock = clock;
    }

    /** Canais e contatos que a mensagem usaria agora (sem registrar tentativa). */
    List<Check> check(UUID debtorId, UUID creditorId) {
        accessScope.requireCreditor(creditorId);
        List<Check> out = new ArrayList<>();
        for (ChannelType channel : CHANNELS) {
            boolean configured = accounts.findActiveForCreditor(channel, creditorId)
                    .or(() -> accounts.findActiveDefault(channel)).isPresent();
            Optional<ChannelContact> contact = debtorContacts.contactsForChannel(debtorId,
                            channel == ChannelType.EMAIL ? "EMAIL" : "PHONE").stream()
                    .filter(c -> channel != ChannelType.WHATSAPP || c.whatsapp())
                    .findFirst();
            if (!configured || contact.isEmpty()) {
                out.add(new Check(channel.name(), false,
                        List.of(!configured ? "CHANNEL_NOT_CONFIGURED" : "NO_CONTACT"), null,
                        contact.map(ChannelContact::contactId).orElse(null), null));
                continue;
            }
            String masked = debtorContacts.fingerprint(contact.get().type(), contact.get().value()).maskedValue();
            ContactDecision decision = gate.evaluate(new ContactRequest(debtorId, creditorId, channel.name(),
                    contact.get().value(), null, "OPERATOR", null, null, Message.CATEGORY_TRANSACTIONAL));
            List<String> reasons = new ArrayList<>(decision.reasons().stream().map(Enum::name).toList());
            boolean windowOpen = channel != ChannelType.WHATSAPP || whatsappWindowOpen(creditorId, contact.get());
            if (!windowOpen) {
                // texto livre no WhatsApp só dentro da janela de 24 h desde a última mensagem do devedor
                reasons.add("WHATSAPP_WINDOW_CLOSED");
            }
            out.add(new Check(channel.name(), decision.allowed() && windowOpen, reasons, decision.nextAllowedAt(),
                    contact.get().contactId(), masked));
        }
        return out;
    }

    private boolean whatsappWindowOpen(UUID creditorId, ChannelContact contact) {
        Instant now = Instant.now(clock);
        String hash = debtorContacts.fingerprint(contact.type(), contact.value()).hash();
        return accounts.findActiveForCreditor(ChannelType.WHATSAPP, creditorId)
                .or(() -> accounts.findActiveDefault(ChannelType.WHATSAPP))
                .flatMap(a -> conversations.findOpen(a.getId(), hash, creditorId))
                .filter(c -> c.sessionWindowOpen(now)).isPresent();
    }

    /**
     * @param allowed       o porteiro permite agora (categoria transacional) e, no WhatsApp, a janela está aberta
     * @param reasons       motivos da negação
     * @param contactId     contato que seria usado (nulo = sem contato utilizável no canal)
     * @param maskedContact contato mascarado
     */
    record Check(String channel, boolean allowed, List<String> reasons, Instant nextAllowedAt, UUID contactId,
                 String maskedContact) {
    }
}
