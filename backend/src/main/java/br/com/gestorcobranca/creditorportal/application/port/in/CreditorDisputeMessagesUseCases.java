package br.com.gestorcobranca.creditorportal.application.port.in;

import java.io.InputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Mensagens da contestação no portal do credor (fase C2, ADR 0016): a conversa, o envio (texto e até 5 documentos) e o
 * download de documento já verificado. Permissão, credor do ator e contestação visível são conferidos no
 * {@code creditorrequest} (e no collection, dono da contestação). Records próprios: lista de campos permitidos.
 */
public interface CreditorDisputeMessagesUseCases {

    MessagesView messages(UUID disputeId);

    MessagesView send(UUID disputeId, String text, List<MessageUpload> documents, String idempotencyKey);

    MessageDocumentContent download(UUID disputeId, UUID documentId);

    /**
     * @param readOnly       a contestação foi encerrada (a conversa fica só leitura)
     * @param awaitingAgency a última mensagem do credor ainda não foi respondida
     * @param agencyDueOn    "a assessoria responde até" (nulo se não aguarda)
     */
    record MessagesView(boolean readOnly, boolean awaitingAgency, LocalDate agencyDueOn, boolean agencyOverdue,
                        List<MessageItem> messages) {
    }

    /**
     * @param kind   TEXT ou FORMAL_REQUEST_SENT
     * @param author     YOU, TEAM (outra pessoa do credor, sem nome) ou AGENCY
     * @param authorName forma reduzida do nome de quem respondeu na assessoria ("Ana S.", decisão 1893 revista); nula
     *                   para YOU, TEAM, no registro do sistema e quando o usuário não é encontrado (só "Assessoria")
     * @param text       nulo no registro do pedido formal e depois do apagamento pelo prazo de retenção
     */
    record MessageItem(UUID id, int sequenceNumber, String kind, String author, String authorName, Instant sentAt,
                       String text, List<MessageDocument> documents) {
    }

    /**
     * @param status     IN_VERIFICATION, AVAILABLE, REJECTED (recusado pela verificação) ou UNAVAILABLE
     * @param notScanned liberado sem verificação de malware (destacar)
     * @param sha256     só quando disponível
     * @param fromAgency enviado pela assessoria
     * @param downloadable a pessoa pode baixar (documento da assessoria só com {@code CREDITOR_DISPUTE_RESPOND})
     */
    record MessageDocument(UUID id, String fileName, long size, String status, boolean notScanned, String sha256,
                           boolean fromAgency, boolean downloadable) {
    }

    record MessageUpload(String fileName, InputStream content) {
    }

    record MessageDocumentContent(String fileName, String contentType, long size, String sha256, InputStream content) {
    }
}
