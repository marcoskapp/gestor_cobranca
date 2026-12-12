package br.com.gestorcobranca.creditorrequest.application.port.in.creditor;

import java.io.InputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Mensagens da pessoa do credor numa contestação (fase C2, ADR 0016). Só o ator {@code CREDITOR}; o credor é sempre o
 * do ator; só as contestações visíveis no portal (com pedido ao credor, decisão 1423). Contestação de outro credor →
 * 404 com {@code SCOPE_DENIED}; inexistente ou sem pedido → o mesmo 404. A mensagem nunca muda a contestação, o título,
 * a cobrança ou prazo ao devedor (decisão 1862); o documento só vira evidência quando o analista aceita a juntada.
 */
public interface CreditorRequestUseCases {

    /**
     * Conversa da contestação ({@code CREDITOR_PORTAL_OVERVIEW}); quem respondeu na assessoria aparece pela forma
     * reduzida do nome ("Ana S."; decisão 1893 revista), nunca o e-mail.
     */
    DisputeConversation disputeConversation(UUID disputeId);

    /**
     * Mensagem com texto (obrigatório, até 4.000 caracteres) e até 5 documentos (PDF, PNG ou JPEG de até 10 MB, pela
     * quarentena) — {@code CREDITOR_DISPUTE_RESPOND}, contestação aberta (senão 409). {@code idempotencyKey} (8 a 80
     * caracteres) obrigatória: a repetição com a mesma chave e o mesmo conteúdo devolve a conversa sem gravar nem gastar
     * os tetos diários; com outro conteúdo → 409. Teto diário esgotado → 429 ({@code creditor_request.daily_limit}).
     */
    DisputeConversation postDisputeMessage(UUID disputeId, String text, List<DocumentUpload> documents,
                                           String idempotencyKey);

    /**
     * Documento disponível de uma mensagem da conversa do próprio credor; registra {@code FILE_DOWNLOADED}. Documento
     * enviado pela assessoria só para quem responde contestações ({@code CREDITOR_DISPUTE_RESPOND}; decisão 1893
     * revista): para os demais perfis, o mesmo 404.
     */
    DocumentContent download(UUID disputeId, UUID documentId);

    /**
     * @param readOnly       contestação encerrada: a conversa fica só leitura
     * @param awaitingAgency há mensagem do credor sem resposta da assessoria
     * @param agencyDueOn    "a assessoria responde até" (só lembrete; nulo sem mensagem aguardando)
     * @param agencyOverdue  o lembrete venceu
     */
    record DisputeConversation(boolean readOnly, boolean awaitingAgency, LocalDate agencyDueOn, boolean agencyOverdue,
                               List<ConversationMessage> messages) {
    }

    /**
     * @param kind   TEXT ou FORMAL_REQUEST_SENT (a assessoria mandou um pedido formal, que aparece nos pedidos)
     * @param author     YOU (a própria pessoa), TEAM (outra pessoa do credor) ou AGENCY (a assessoria)
     * @param authorName forma reduzida do nome de quem respondeu na assessoria ("Ana S."); nula para YOU, TEAM, no
     *                   registro do sistema e quando o usuário não é encontrado (a tela mostra só "Assessoria")
     * @param text       nulo no pedido formal e depois do apagamento (prazo de retenção)
     */
    record ConversationMessage(UUID id, int sequenceNumber, String kind, String author, String authorName,
                               Instant sentAt, String text, List<ConversationDocument> documents) {
    }

    /**
     * @param status     IN_VERIFICATION, AVAILABLE, REJECTED (recusado pela verificação) ou UNAVAILABLE (verificação
     *                   não concluída ou removido)
     * @param notScanned disponível sem verificação de malware (verificação desligada)
     * @param sha256     só quando disponível
     * @param fileName   nulo depois da anonimização do devedor ou do prazo de retenção (a tela mostra "documento")
     * @param fromAgency enviado pela assessoria
     * @param downloadable a pessoa pode baixar (documento da assessoria só com {@code CREDITOR_DISPUTE_RESPOND})
     */
    record ConversationDocument(UUID id, String fileName, long size, String status, boolean notScanned,
                                String sha256, boolean fromAgency, boolean downloadable) {
    }

    record DocumentUpload(String fileName, String contentType, long size, InputStream content) {
    }

    record DocumentContent(String fileName, String contentType, long size, String sha256, InputStream content) {
    }
}
