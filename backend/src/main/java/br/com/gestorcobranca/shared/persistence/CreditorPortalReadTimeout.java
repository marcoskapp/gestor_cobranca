package br.com.gestorcobranca.shared.persistence;

import br.com.gestorcobranca.shared.domain.TemporarilyUnavailableException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

/**
 * Tempo limite <b>de cada comando SQL</b> das fontes do Início do portal do credor
 * ({@code app.creditor-portal.source-timeout}, padrão 2 s). Cada porta {@code :: creditor} lida pelo Início chama
 * {@link #apply()} no começo da sua transação somente leitura, depois de conferir o ator: o comando que passar do limite
 * derruba só aquela fonte (seção indisponível). Não é prazo total da fonte: uma fonte com N consultas pode levar até
 * N × o limite. Vale também para quem mais chama a porta na mesma transação (ex.: a tela Prestação de contas, por
 * {@code CreditorStatementService.openPeriod}), até o fim dela; a conexão volta ao pool com o valor padrão.
 * <p>
 * Dentro de um prazo total ({@link ReadDeadline#within}, ex.: a linha do tempo da ficha "Devedor"), o limite é o menor
 * entre o da fonte e o que resta do prazo; prazo esgotado → {@link TemporarilyUnavailableException} sem consultar
 * (a fonte fica indisponível). O que resta é medido no começo da transação: as consultas seguintes da mesma fonte usam o
 * mesmo limite.
 */
@Component
public class CreditorPortalReadTimeout {

    private final StatementTimeout statementTimeout;
    private final Duration timeout;

    CreditorPortalReadTimeout(StatementTimeout statementTimeout,
                              @Value("${app.creditor-portal.source-timeout:PT2S}") Duration timeout) {
        if (timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("app.creditor-portal.source-timeout precisa ser positivo");
        }
        this.statementTimeout = statementTimeout;
        this.timeout = timeout;
    }

    public void apply() {
        Duration effective = timeout;
        Optional<Duration> remaining = ReadDeadline.remaining();
        if (remaining.isPresent()) {
            if (remaining.get().toMillis() < 1) {
                throw new TemporarilyUnavailableException("creditor_portal.read_deadline",
                        "Leitura interrompida pelo prazo total. Tente de novo.", 1);
            }
            effective = remaining.get().compareTo(timeout) < 0 ? remaining.get() : timeout;
        }
        statementTimeout.apply(effective);
    }

    public Duration timeout() {
        return timeout;
    }
}
