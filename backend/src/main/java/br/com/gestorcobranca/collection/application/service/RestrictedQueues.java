package br.com.gestorcobranca.collection.application.service;

import br.com.gestorcobranca.collection.domain.model.CollectionCase;
import br.com.gestorcobranca.collection.domain.model.CollectionQueue;
import br.com.gestorcobranca.collection.domain.repository.CollectionQueueRepository;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.logging.access.AccessEvent;
import br.com.gestorcobranca.shared.logging.access.AccessEventType;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Filas restritas (critério de situação da empresa; F2.3c-2, decisão 2060, SEG-20261209-04/-05): só quem tem
 * {@code DEBTOR_QUALIFY_VIEW} vê a fila, o caso nela ({@code queueId}) e o histórico de atribuição para ela. Processos
 * do sistema têm todas as permissões e enxergam tudo.
 */
@Component
class RestrictedQueues {

    private final CurrentActor currentActor;
    private final CollectionQueueRepository queues;
    private final AccessLogger accessLogger;

    RestrictedQueues(CurrentActor currentActor, CollectionQueueRepository queues, AccessLogger accessLogger) {
        this.currentActor = currentActor;
        this.queues = queues;
        this.accessLogger = accessLogger;
    }

    /** O ator corrente vê as filas restritas. */
    boolean visible() {
        return currentActor.find().map(a -> a.has(Permission.DEBTOR_QUALIFY_VIEW)).orElse(false);
    }

    /** A fila é visível ao ator corrente. */
    boolean visible(CollectionQueue queue) {
        return !queue.isQualificationRestricted() || visible();
    }

    /** Fila do caso como o ator corrente pode vê-la: nula quando é restrita e ele não tem a permissão. */
    UUID queueIdOf(CollectionCase c) {
        return c.isQueueRestricted() && !visible() ? null : c.getQueueId();
    }

    /** Filas restritas que o ator corrente não vê (vazio quando tem a permissão). */
    Set<UUID> hiddenQueueIds() {
        if (visible()) {
            return Set.of();
        }
        return queues.findAllByOrderByPriorityAscCodeAsc().stream().filter(CollectionQueue::isQualificationRestricted)
                .map(CollectionQueue::getId).collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Fila informada como filtro da lista de casos: restrita e invisível ao ator responde 404, como inexistente; vista
     * por quem tem a permissão, a consulta (não cada devedor) fica no log de acesso, porque a lista revela a situação
     * de todos os casos dela (SEG-20261209-14).
     */
    void requireVisibleQueue(UUID queueId) {
        if (queueId == null) {
            return;
        }
        CollectionQueue queue = queues.findById(queueId).orElse(null);
        if (queue == null || !queue.isQualificationRestricted()) {
            return;
        }
        if (!visible()) {
            throw ResourceNotFoundException.of("collection_queue", queueId);
        }
        currentActor.find().filter(a -> !a.isSystem()).ifPresent(a -> accessLogger.log(AccessEvent.of(
                AccessEventType.SENSITIVE_DATA_VIEWED, a, Map.of("resource", "restricted_queue_cases",
                        "queueId", queueId.toString()))));
    }
}
