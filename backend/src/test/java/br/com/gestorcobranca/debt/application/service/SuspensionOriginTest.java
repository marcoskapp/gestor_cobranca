package br.com.gestorcobranca.debt.application.service;

import br.com.gestorcobranca.debt.domain.model.SuspensionOrigin;
import br.com.gestorcobranca.shared.security.Actor.ActorType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Origem da suspensão comum pelo tipo do ator (decisões 1904 e 1919): só a API pública afirma que o credor pediu; o
 * processo do sistema sem origem explícita fica com a assessoria (a carga do credor usa o caso de uso próprio, com
 * {@code CREDITOR_IMPORT}); ator sem canal de suspensão é falha explícita.
 */
class SuspensionOriginTest {

    @Test
    void soAIntegracaoDoCredorDizQueOCredorPediu() {
        assertThat(DebtTitleService.suspensionOrigin(ActorType.INTEGRATION)).isEqualTo(SuspensionOrigin.CREDITOR_API);
        assertThat(DebtTitleService.suspensionOrigin(ActorType.USER)).isEqualTo(SuspensionOrigin.AGENCY);
        assertThat(DebtTitleService.suspensionOrigin(ActorType.ASSISTANT)).isEqualTo(SuspensionOrigin.AGENCY);
    }

    @Test
    void processoDoSistemaSemOrigemExplicitaNuncaAfirmaPedidoDoCredor() {
        assertThat(DebtTitleService.suspensionOrigin(ActorType.SYSTEM)).isEqualTo(SuspensionOrigin.AGENCY);
    }

    @Test
    void atorSemCanalDeSuspensaoFalhaExplicitamente() {
        assertThatThrownBy(() -> DebtTitleService.suspensionOrigin(ActorType.CREDITOR))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> DebtTitleService.suspensionOrigin(ActorType.DEBTOR))
                .isInstanceOf(IllegalStateException.class);
    }
}
