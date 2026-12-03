package br.com.gestorcobranca.creditorportal.web;

import br.com.gestorcobranca.shared.security.CurrentActor;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;

/**
 * Gerações simultâneas do arquivo de baixas (RS-135): no máximo {@code app.creditor-portal.reconciliation-concurrency}
 * por instância (padrão 2) e uma por pessoa do credor. Sem vaga → 429 com {@code Retry-After} e a métrica
 * {@code creditor_portal.reads.rejected{operation=reconciliation_export,reason=busy}}. O arquivo fica em memória
 * (até 20 MB, mais a leitura em lotes de 2.000 linhas): com 2 gerações, o pico é da ordem de 2 × 20 MB de bytes mais os
 * objetos de um lote por geração.
 * <p>
 * Limita a <b>geração</b>, não a transmissão (SEG-20261202-16, aceito na decisão 1695): a vaga é devolvida quando o
 * controller devolve a resposta; o envio dos bytes ao cliente (já prontos em memória) acontece depois, fora da vaga.
 */
@Component
class CreditorExportGate {

    static final String OPERATION = "reconciliation_export";

    private final Semaphore slots;
    private final Set<UUID> running = ConcurrentHashMap.newKeySet();
    private final CurrentActor currentActor;
    private final MeterRegistry registry;

    CreditorExportGate(@Value("${app.creditor-portal.reconciliation-concurrency:2}") int concurrency,
                       CurrentActor currentActor, MeterRegistry registry) {
        if (concurrency < 1) {
            throw new IllegalArgumentException("app.creditor-portal.reconciliation-concurrency precisa ser positivo");
        }
        this.slots = new Semaphore(concurrency);
        this.currentActor = currentActor;
        this.registry = registry;
    }

    /** Reserva a vaga (devolva com {@link #release()} num {@code finally}). */
    void acquire(HttpServletResponse response) {
        UUID person = currentActor.actorId();
        if (!running.add(person)) {
            throw busy(response);
        }
        if (!slots.tryAcquire()) {
            running.remove(person);
            throw busy(response);
        }
    }

    void release() {
        running.remove(currentActor.actorId());
        slots.release();
    }

    private ResponseStatusException busy(HttpServletResponse response) {
        response.setHeader(HttpHeaders.RETRY_AFTER, "30");
        registry.counter("creditor_portal.reads.rejected", "operation", OPERATION, "reason", "busy").increment();
        return new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                "Outro arquivo de baixas está sendo gerado. Aguarde alguns segundos e tente de novo.");
    }
}
