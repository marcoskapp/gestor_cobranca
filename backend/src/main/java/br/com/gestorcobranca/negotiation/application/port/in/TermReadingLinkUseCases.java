package br.com.gestorcobranca.negotiation.application.port.in;

import java.io.InputStream;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Link de leitura do termo de acordo: o devedor recebe por mensagem um link para ler o termo completo antes de
 * aceitar (atendimento por telefone, WhatsApp, e-mail ou assistente). O PDF é gerado na emissão, com o documento
 * mascarado, e o resumo do conteúdo é o mesmo que o aceite confere. Um novo link revoga o anterior da proposta.
 * <p>
 * Emissão e envio exigem {@code AGREEMENT_FORMALIZE} e a proposta aberta (rascunho ou aprovada) no escopo do ator.
 * A abertura é pública (sem login), pelo token, com resposta única de "não encontrado" para qualquer recusa.
 */
public interface TermReadingLinkUseCases {

    /**
     * Emite o link (o assistente envia pela própria conversa e registra o envio com {@link #recordDispatch}).
     * A URL só existe nesta resposta: não é guardada nem registrada em log.
     */
    IssuedLink issue(UUID proposalId, UUID representativeId);

    /** Registra a mensagem que levou o link ao devedor (situação {@code QUEUED}, {@code SENT} ou {@code FAILED}). */
    void recordDispatch(UUID linkId, String channel, UUID messageId, String status);

    /** Canais pelos quais o atendente pode enviar o link agora (porteiro de contato, categoria transacional). */
    List<ChannelOption> channels(UUID proposalId);

    /** Atendente: emite e envia o link pela mensagem transacional do canal escolhido. */
    SentLink send(UUID proposalId, SendCommand command);

    /** Link vigente da proposta (sem a URL), para a tela e para conferir o envio antes do aceite. */
    Optional<LinkStatus> latest(UUID proposalId);

    /** Abertura pública pelo token: devolve o PDF de leitura (404 genérico em qualquer recusa). */
    ReadingFile open(String token, String clientIp);

    /** Abertura recusada pelo limite de acessos por IP. */
    void rateLimited(String clientIp);

    /**
     * @param url     endereço público com o token no fragmento ({@code <base>/termo#<token>})
     * @param message texto fixo da mensagem ao devedor (link, valor total, parcelas, validade e pedido de confirmação)
     */
    record IssuedLink(UUID linkId, String url, Instant expiresAt, String termVersion, String termModel,
                      String message) {
    }

    /**
     * @param channel   EMAIL ou WHATSAPP
     * @param contactId contato do devedor (nulo = o principal do canal)
     */
    record SendCommand(String channel, UUID contactId, UUID representativeId) {
    }

    /** @param messageStatus QUEUED ou FAILED (bloqueada pelo porteiro de contato) */
    record SentLink(UUID linkId, UUID messageId, String messageStatus, List<String> blockReasons, Instant expiresAt,
                    String termVersion) {
    }

    /**
     * @param allowed       o porteiro permite agora
     * @param reasons       motivos da negação
     * @param maskedContact contato mascarado
     */
    record ChannelOption(String channel, boolean allowed, List<String> reasons, Instant nextAllowedAt, UUID contactId,
                         String maskedContact) {
    }

    /**
     * @param usable      não venceu, não foi revogado e o arquivo existe
     * @param delivered   o envio foi registrado e não falhou
     */
    record LinkStatus(UUID linkId, String termVersion, String termModel, String origin, Instant createdAt,
                      Instant expiresAt, String channel, UUID messageId, Instant dispatchedAt, String dispatchStatus,
                      int openCount, Instant lastOpenedAt, Instant revokedAt, String revokeReason, boolean usable,
                      boolean delivered) {
    }

    /** Arquivo de leitura entregue à página pública. */
    record ReadingFile(String fileName, long size, InputStream content) {
    }
}
