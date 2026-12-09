package br.com.gestorcobranca.negotiation.application.port.spi;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Envio do link de leitura do termo de acordo ao devedor como mensagem <b>transacional</b> (implementada pelo
 * communication): passa pelo porteiro de contato com a categoria {@code TRANSACTIONAL} — opt-out, demais restrições,
 * janela de horário e feriados continuam valendo; a tentativa não conta para os limites de cobrança. A mensagem fica
 * na conversa e na linha do tempo do devedor. Exige o devedor e o credor no escopo do ator; o autor é o usuário da
 * sessão. A situação da entrega chega depois por {@code MessageStatusChanged}.
 */
public interface TermReadingMessenger {

    /** Canais e contatos que o envio usaria agora (sem registrar tentativa). */
    List<ChannelCheck> check(UUID debtorId, UUID creditorId);

    /** Enfileira a mensagem (ou a registra como bloqueada pelo porteiro). */
    Sent send(Notice notice);

    /**
     * @param channel   EMAIL ou WHATSAPP
     * @param contactId contato do devedor (nulo = o principal do canal)
     * @param subject   assunto (e-mail)
     */
    record Notice(UUID linkId, UUID debtorId, UUID creditorId, UUID caseId, String channel, UUID contactId,
                  String subject, String body) {
    }

    /**
     * @param status      QUEUED ou FAILED (bloqueada na verificação prévia)
     * @param failureCode {@code CONTACT_DENIED} e motivos em {@code failureDetail}, quando bloqueada
     */
    record Sent(UUID messageId, String status, String failureCode, String failureDetail) {
    }

    /**
     * @param allowed       o porteiro permite agora (categoria transacional)
     * @param reasons       motivos da negação
     * @param contactId     contato que seria usado (nulo = sem contato utilizável no canal)
     * @param maskedContact contato mascarado
     */
    record ChannelCheck(String channel, boolean allowed, List<String> reasons, Instant nextAllowedAt, UUID contactId,
                        String maskedContact) {
    }
}
