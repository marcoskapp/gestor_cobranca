package br.com.gestorcobranca.collection.application.port.in.requests;

import java.io.InputStream;
import java.util.Set;
import java.util.UUID;

/**
 * Contexto da contestação para as mensagens do credor (fase C2, ADR 0016), com as regras de acesso do collection — sem
 * duplicá-las no {@code creditorrequest}. Respostas: contestação de outro credor → 404 com {@code SCOPE_DENIED};
 * inexistente ou sem pedido ao credor → o mesmo 404 sem o registro; encerrada → 409 só depois de confirmada a
 * visibilidade. Exige transação do chamador (as travas valem até o fim dela).
 */
public interface DisputeRequestContexts {

    /** Ator {@code CREDITOR} com {@code CREDITOR_PORTAL_OVERVIEW}; só contestação do credor dele e com pedido (1423). */
    DisputeMessagingContext forCreditorRead(UUID disputeId);

    /**
     * Como {@link #forCreditorRead}, com {@code CREDITOR_DISPUTE_RESPOND}, a contestação aberta (senão 409) e travada com
     * {@code FOR SHARE} até o fim da transação (o encerramento concorrente espera o envio).
     */
    DisputeMessagingContext forCreditorPost(UUID disputeId);

    /** Usuário da assessoria com {@code DISPUTE_WORK} ou {@code DISPUTE_MANAGE} e a contestação no escopo (404). */
    DisputeMessagingContext forAgencyRead(UUID disputeId);

    /**
     * Quem pode trabalhar a contestação agora (regra de toda ação: {@code DISPUTE_MANAGE}, ou o responsável com
     * {@code DISPUTE_WORK}; sem responsável, quem age assume). Contestação de outro responsável → 409.
     */
    DisputeMessagingContext forAgencyWork(UUID disputeId);

    /** Contestações abertas atribuídas ao usuário da sessão (pendência e filtro "Minhas"). */
    Set<UUID> openDisputesAssignedToCurrentUser();

    /**
     * Junta o documento de uma mensagem do credor como evidência da contestação (D5): {@link #forAgencyWork}, contestação
     * aberta, teto de evidências, tipo e conteúdo ativo conferidos de novo e o SHA-256 recalculado (divergente → 409).
     * Repetição com o mesmo documento devolve a evidência já criada. O chamador fecha o stream.
     *
     * @return id da evidência
     */
    UUID attachCreditorMessageDocument(UUID disputeId, CreditorMessageDocument document);

    /**
     * @param caseId   caso da contestação (para o link interno; nunca exposto ao credor)
     * @param debtorId devedor (só para a anonimização; nunca exposto)
     * @param protocol protocolo exibido da contestação
     * @param open     contestação aberta (aceita mensagens)
     */
    record DisputeMessagingContext(UUID disputeId, UUID creditorId, UUID caseId, UUID debtorId, String protocol,
                                   boolean open) {
    }

    /**
     * Documento da mensagem a juntar. Sem o nome original do arquivo (pode trazer nome ou CPF do devedor): a evidência
     * recebe um nome neutro e a tela a identifica pela origem (SEG-20261205-78).
     *
     * @param sourceDocumentId documento da mensagem no {@code creditorrequest} (origem gravada na evidência)
     * @param contentType      tipo conferido pelo conteúdo na chegada
     * @param sha256           SHA-256 conferido na chegada (o collection recalcula)
     */
    record CreditorMessageDocument(UUID sourceDocumentId, String contentType, long size, String sha256,
                                   InputStream content) {
    }
}
