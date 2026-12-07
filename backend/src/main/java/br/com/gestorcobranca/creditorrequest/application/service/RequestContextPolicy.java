package br.com.gestorcobranca.creditorrequest.application.service;

import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.ContextType;

import java.io.InputStream;
import java.util.Set;
import java.util.UUID;

/**
 * Regra de acesso de um tipo de contexto da conversa (ADR 0016): quem lê, quem escreve, quem trabalha e a juntada de
 * documento, sempre decididas pelo módulo dono do contexto. Na fase C2 só existe a contestação
 * ({@link DisputeContextPolicy}); o Portal 3 acrescenta os demais sem mudar os serviços.
 */
interface RequestContextPolicy {

    ContextType type();

    Context forCreditorRead(UUID contextId);

    /** Contexto aberto e travado até o fim da transação (encerrado → 409). */
    Context forCreditorPost(UUID contextId);

    Context forAgencyRead(UUID contextId);

    /** Quem pode trabalhar o contexto agora (pode assumir o responsável). */
    Context forAgencyWork(UUID contextId);

    /** Contextos abertos atribuídos ao usuário da sessão ("Minhas"). */
    Set<UUID> assignedToCurrentUser();

    /**
     * Junta o documento como evidência no dono do contexto, sem o nome original do arquivo (SEG-20261205-78).
     * @return id da evidência
     */
    UUID attach(UUID contextId, UUID documentId, String contentType, long size, String sha256, InputStream content);

    /**
     * @param reference referência exibida (o protocolo da contestação)
     * @param debtorId  só para a anonimização (nunca exposto)
     */
    record Context(ContextType type, UUID id, UUID creditorId, UUID debtorId, String reference, boolean open) {
    }
}
