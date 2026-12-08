package br.com.gestorcobranca.payment;

import br.com.gestorcobranca.creditorportal.application.port.in.CreditorInstructionsPortalUseCases;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorInstructionsPortalUseCases.OpenCommand;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorInstructionsPortalUseCases.RequestDetail;
import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorInstructionDeskUseCases;
import br.com.gestorcobranca.shared.domain.Ids;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.ActorAuthentication;
import br.com.gestorcobranca.shared.security.Permission;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Banco como última barreira das instruções do credor (Portal 3; V2801 e V2802): identidade do pedido imutável (tema
 * escolhido, efeito, protocolo, motivo, título e caso), fechado não reabre nem muda o motivo, tema/etapa/responsável só
 * com o pedido aberto, "Ciente" e referência da mudança gravados uma vez, sem exclusão; ação imediata só fechada e
 * aplicada; registro do sistema sem texto e só com código de lista fechada.
 */
class CreditorInstructionGuardIT extends PaymentTestSupport {

    private static final Set<Permission> SENDER = Set.of(Permission.CREDITOR_PORTAL_OVERVIEW,
            Permission.CREDITOR_REQUEST_SEND);

    @Autowired
    CreditorInstructionsPortalUseCases portal;
    @Autowired
    CreditorInstructionDeskUseCases desk;

    @Test
    void instructionIdentityAndClosingAreGuardedByTheDatabase() {
        provision("p3guard");
        RequestDetail open = asCreditor(() -> portal.open(new OpenCommand("RESUME", "TITLE", title60, null,
                "Pode retomar a cobrança."), List.of(), "chave-guarda-00001"));
        UUID id = open.item().id();

        // identidade imutável
        for (String change : List.of("theme = 'INFORMATION'", "effect = 'INFORMATION'", "protocol = 'PC-0000-0000'",
                "title_id = '" + title30 + "', context_id = '" + title30 + "'", "opened_by = '" + Ids.newId() + "'",
                "creditor_id = '" + creditorB + "'")) {
            assertThatThrownBy(() -> update("update creditorrequest.request set " + change + " where id = ?", id))
                    .as(change).isInstanceOf(DataAccessException.class);
        }
        // sem exclusão
        assertThatThrownBy(() -> update("delete from creditorrequest.request where id = ?", id))
                .isInstanceOf(DataAccessException.class);
        // ação imediata só nasce fechada e aplicada, com motivo codificado
        assertThatThrownBy(() -> update("update creditorrequest.request set reason_code = 'OTHER' where id = ?", id))
                .isInstanceOf(DataAccessException.class);
        // responsável só em análise
        assertThatThrownBy(() -> update("update creditorrequest.request set assignee_user_id = ? where id = ?",
                manager, id)).isInstanceOf(DataAccessException.class);

        asManager(() -> desk.take(id));
        asManager(() -> desk.complete(id, "REF-1", null));
        // fechado: não reabre, não muda o motivo nem o tema encaminhado, a referência não muda
        assertThatThrownBy(() -> update("update creditorrequest.request set status = 'OPEN', stage = 'RECEIVED', "
                + "closed_reason = null, closed_at = null where id = ?", id)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> update("update creditorrequest.request set closed_reason = 'DECLINED' where id = ?", id))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> update("update creditorrequest.request set routed_theme = 'OTHER' where id = ?", id))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> update("update creditorrequest.request set effect_reference = 'REF-2' where id = ?", id))
                .isInstanceOf(DataAccessException.class);

        // "Ciente" gravado uma vez
        RequestDetail info = asCreditor(() -> portal.open(new OpenCommand("INFORMATION", "TITLE", title60, null,
                "O devedor nos procurou."), List.of(), "chave-guarda-00002"));
        asManager(() -> desk.acknowledge(info.item().id()));
        assertThatThrownBy(() -> update("update creditorrequest.request set acknowledged_at = now() where id = ?",
                info.item().id())).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> update("update creditorrequest.request set acknowledged_by = ? where id = ?",
                operator, info.item().id())).isInstanceOf(DataAccessException.class);

        // registro do sistema: sem texto, autor SYSTEM e código de lista fechada
        UUID systemMessage = system(() -> jdbcTemplate.queryForObject("select id from creditorrequest.request_message "
                + "where request_id = ? and kind = 'SITUATION_CHANGED' order by sequence_number limit 1", UUID.class, id));
        assertThat(systemMessage).isNotNull();
        assertThatThrownBy(() -> update("update creditorrequest.request_message set system_code = 'texto livre' "
                + "where id = ?", systemMessage)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> update("update creditorrequest.request_message set system_code = null where id = ?",
                systemMessage)).isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> update("update creditorrequest.request_message set kind = 'TEXT' where id = ? "
                + "and author_type = 'SYSTEM'", systemMessage)).isInstanceOf(DataAccessException.class);
    }

    private int update(String sql, Object... args) {
        return system(() -> jdbcTemplate.update(sql, args));
    }

    private <T> T asCreditor(Supplier<T> action) {
        SecurityContext previous = SecurityContextHolder.getContext();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(ActorAuthentication.of(Actor.creditor(tenant, Ids.newId(), Ids.newId(), creditorA,
                SENDER)));
        SecurityContextHolder.setContext(context);
        try {
            return action.get();
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }
}
