package br.com.gestorcobranca.creditorrequest.application.service;

import org.springframework.context.ApplicationContext;

import java.time.Instant;
import java.util.UUID;

/**
 * Acesso dos testes de integração às tarefas periódicas do módulo (o agendamento fica desligado nos testes). Os métodos
 * abrem a própria transação no tenant, como o job.
 */
public final class CreditorRequestTestHooks {

    private CreditorRequestTestHooks() {
    }

    /** Retenção {@code CREDITOR_REQUESTS} de uma assessoria, com o corte calculado a partir de {@code now}. */
    public static int runRetention(ApplicationContext context, UUID tenantId, Instant now) {
        return context.getBean(CreditorRequestRetentionJob.class).run(tenantId, now);
    }
}
