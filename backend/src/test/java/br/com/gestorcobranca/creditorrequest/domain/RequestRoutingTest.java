package br.com.gestorcobranca.creditorrequest.domain;

import br.com.gestorcobranca.creditorrequest.domain.model.CreditorRequest;
import br.com.gestorcobranca.creditorrequest.domain.model.CreditorRequest.Location;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.ClosedReason;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.ContextType;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.Effect;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.Stage;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.Status;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.Theme;
import br.com.gestorcobranca.creditorrequest.domain.service.InstructionLimits;
import br.com.gestorcobranca.creditorrequest.domain.service.RequestProtocol;
import br.com.gestorcobranca.creditorrequest.domain.service.RequestRouting;
import br.com.gestorcobranca.creditorrequest.domain.service.RequestRouting.Route;
import br.com.gestorcobranca.shared.domain.CreditorSuspension;
import br.com.gestorcobranca.shared.domain.DomainException;
import br.com.gestorcobranca.shared.security.Permission;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Roteamento, efeito, protocolo, tetos e ciclo das instruções do credor (Portal 3; decisões 1934–1940). */
class RequestRoutingTest {

    private static final Instant NOW = Instant.parse("2026-12-07T15:00:00Z");
    private static final LocalDate DUE = LocalDate.of(2026, 12, 9);

    /** Tabela tema × local → quem age com acesso pleno e se o responsável do caso também age. */
    @ParameterizedTest(name = "{0} em {1}")
    @CsvSource({
            "SUSPEND, TITLE, CASE_MANAGE, CASE_WORK",
            "SUSPEND, CASE, CASE_MANAGE, CASE_WORK",
            "SUSPEND, PORTFOLIO, PORTFOLIO_MANAGE, ",
            "SUSPEND, CREDITOR, PORTFOLIO_MANAGE, ",
            "RESUME, TITLE, DEBT_TITLE_MANAGE, ",
            "RESUME, CASE, CASE_MANAGE, ",
            "RESUME, PORTFOLIO, PORTFOLIO_MANAGE, ",
            "RESUME, CREDITOR, PORTFOLIO_MANAGE, ",
            "INFORMATION, TITLE, CASE_MANAGE, CASE_WORK",
            "INFORMATION, CASE, CASE_MANAGE, CASE_WORK",
            "INFORMATION, PORTFOLIO, PORTFOLIO_MANAGE, ",
            "INFORMATION, CREDITOR, PORTFOLIO_MANAGE, ",
            "DEBTOR_SITUATION, TITLE, VULNERABILITY_SENSITIVE_VIEW, ",
            "DEBTOR_SITUATION, CASE, VULNERABILITY_SENSITIVE_VIEW, ",
            "OTHER, TITLE, CREDITOR_REQUEST_MANAGE, ",
            "OTHER, CREDITOR, CREDITOR_REQUEST_MANAGE, "
    })
    void tabelaDeRoteamento(Theme theme, ContextType location, Permission manager, Permission assignee) {
        Route route = RequestRouting.of(theme, location);
        assertThat(route.managers()).containsExactly(manager);
        assertThat(route.assigneeWork()).isEqualTo(assignee);
    }

    @Test
    void situacaoDoDevedorSoNoTituloOuCasoENuncaNaTriagem() {
        assertThat(RequestRouting.valid(Theme.DEBTOR_SITUATION, ContextType.PORTFOLIO)).isFalse();
        assertThat(RequestRouting.valid(Theme.DEBTOR_SITUATION, ContextType.CREDITOR)).isFalse();
        assertThat(RequestRouting.valid(Theme.DISPUTE_MESSAGE, ContextType.TITLE)).isFalse();
        RequestRouting.Visibility triage = RequestRouting.visibility(EnumSet.of(Permission.CREDITOR_REQUEST_MANAGE));
        Set<String> all = new HashSet<>(triage.readable());
        all.addAll(triage.asAssignee());
        assertThat(all).noneMatch(k -> k.startsWith("DEBTOR_SITUATION"));
        // a triagem age em "Outro" e só lê o resto
        assertThat(triage.managed()).containsExactlyInAnyOrder("OTHER:TITLE", "OTHER:CASE", "OTHER:PORTFOLIO",
                "OTHER:CREDITOR");
        assertThat(triage.readOnly()).contains("SUSPEND:TITLE", "RESUME:PORTFOLIO", "INFORMATION:CASE");
    }

    @Test
    void operadorAgeSoComoResponsavelDoCaso() {
        RequestRouting.Visibility operator = RequestRouting.visibility(EnumSet.of(Permission.CASE_WORK));
        assertThat(operator.managed()).isEmpty();
        assertThat(operator.readOnly()).isEmpty();
        assertThat(operator.asAssignee()).containsExactlyInAnyOrder("SUSPEND:TITLE", "SUSPEND:CASE",
                "INFORMATION:TITLE", "INFORMATION:CASE");
        RequestRouting.Visibility compliance = RequestRouting.visibility(
                EnumSet.of(Permission.VULNERABILITY_SENSITIVE_VIEW));
        assertThat(compliance.managed()).containsExactlyInAnyOrder("DEBTOR_SITUATION:TITLE", "DEBTOR_SITUATION:CASE");
    }

    @Test
    void reclassificacaoSoEntreRetomarInformacaoEOutro() {
        Set<Permission> triage = EnumSet.of(Permission.CREDITOR_REQUEST_MANAGE);
        assertThat(RequestRouting.canReclassify(triage, Theme.OTHER, ContextType.CREDITOR, false)).isTrue();
        assertThat(RequestRouting.canReclassify(triage, Theme.SUSPEND, ContextType.PORTFOLIO, false)).isFalse();
        assertThat(RequestRouting.canReclassify(triage, Theme.DEBTOR_SITUATION, ContextType.TITLE, false)).isFalse();
        assertThat(RequestRouting.canReclassify(EnumSet.of(Permission.CASE_WORK), Theme.INFORMATION, ContextType.TITLE,
                true)).isTrue();
        assertThat(RequestRouting.canReclassify(EnumSet.of(Permission.CASE_WORK), Theme.INFORMATION, ContextType.TITLE,
                false)).isFalse();

        CreditorRequest r = instruction(Theme.OTHER, ContextType.CREDITOR);
        assertThat(r.reclassify(Theme.RESUME)).isEqualTo(Theme.OTHER);
        assertThat(r.getTheme()).isEqualTo(Theme.OTHER);
        assertThat(r.getRoutedTheme()).isEqualTo(Theme.RESUME);
        assertCode(() -> r.reclassify(Theme.SUSPEND), "creditor_request.reclassify_invalid");
        assertCode(() -> r.reclassify(Theme.RESUME), "creditor_request.reclassify_same");
    }

    @Test
    void efeitoPorTemaELocal() {
        assertThat(CreditorRequest.effectOf(Theme.SUSPEND, ContextType.TITLE)).isEqualTo(Effect.IMMEDIATE);
        assertThat(CreditorRequest.effectOf(Theme.SUSPEND, ContextType.PORTFOLIO)).isEqualTo(Effect.RULE);
        assertThat(CreditorRequest.effectOf(Theme.RESUME, ContextType.TITLE)).isEqualTo(Effect.OPERATIONAL);
        assertThat(CreditorRequest.effectOf(Theme.DEBTOR_SITUATION, ContextType.CASE)).isEqualTo(Effect.INFORMATION);
        // suspensão do título não vira pedido: só a ação imediata
        assertCode(() -> instruction(Theme.SUSPEND, ContextType.TITLE), "creditor_request.immediate_route");
    }

    @Test
    void suspensaoImediataNasceAplicadaEPendenteDeCiente() {
        UUID title = UUID.randomUUID();
        UUID reserved = UUID.randomUUID();
        CreditorRequest r = CreditorRequest.immediate(reserved, new Location(ContextType.TITLE, title,
                UUID.randomUUID(), UUID.randomUUID(), title, null), CreditorSuspension.Reason.DEBT_UNDER_REVIEW,
                RequestProtocol.next(), UUID.randomUUID(), NOW, null);
        assertThat(r.getId()).isEqualTo(reserved);
        assertThat(r.getStatus()).isEqualTo(Status.CLOSED);
        assertThat(r.getClosedReason()).isEqualTo(ClosedReason.IMMEDIATE_APPLIED);
        assertThat(r.getEffect()).isEqualTo(Effect.IMMEDIATE);
        assertThat(r.getAcknowledgedAt()).isNull();
        UUID user = UUID.randomUUID();
        r.acknowledge(user, NOW);
        assertThat(r.getAcknowledgedBy()).isEqualTo(user);
        assertThat(r.getStatus()).isEqualTo(Status.CLOSED);
        assertCode(() -> r.acknowledge(user, NOW), "creditor_request.already_acknowledged");
    }

    @Test
    void cicloDaInstrucao() {
        CreditorRequest r = instruction(Theme.RESUME, ContextType.PORTFOLIO);
        assertThat(r.getStage()).isEqualTo(Stage.RECEIVED);
        assertThat(r.isAwaitingAgency()).isTrue();
        UUID user = UUID.randomUUID();
        assertThat(r.take(user)).isTrue();
        assertThat(r.take(user)).isFalse();
        assertThat(r.getStage()).isEqualTo(Stage.IN_ANALYSIS);
        // pergunta ao credor: aguarda o credor até ele responder
        r.agencyInstructionMessage(NOW, true, DUE);
        assertThat(r.isAwaitingCreditor()).isTrue();
        r.creditorInstructionMessage(NOW);
        assertThat(r.isAwaitingCreditor()).isFalse();
        assertCode(() -> r.acknowledge(user, NOW), "creditor_request.not_acknowledgeable");
        r.complete("carteira reativada", NOW);
        assertThat(r.getClosedReason()).isEqualTo(ClosedReason.COMPLETED);
        assertThat(r.getStage()).isNull();
        assertThat(r.getAssigneeUserId()).isNull();
        assertCode(() -> r.decline(NOW), "creditor_request.closed");

        CreditorRequest info = instruction(Theme.INFORMATION, ContextType.CREDITOR);
        assertCode(() -> info.complete(null, NOW), "creditor_request.acknowledge_instead");
        // registro não se recusa: encerra com "Ciente" (decisão 1961)
        assertCode(info::requireDeclinable, "creditor_request.acknowledge_instead");
        assertCode(() -> info.decline(NOW), "creditor_request.acknowledge_instead");
        // Outro reclassificado para Informação passa a ser registro; reclassificado para Retomar, recusa-se
        CreditorRequest toInfo = instruction(Theme.OTHER, ContextType.CREDITOR);
        toInfo.reclassify(Theme.INFORMATION);
        assertCode(() -> toInfo.decline(NOW), "creditor_request.acknowledge_instead");
        CreditorRequest toResume = instruction(Theme.OTHER, ContextType.CREDITOR);
        toResume.reclassify(Theme.RESUME);
        toResume.decline(NOW);
        assertThat(toResume.getClosedReason()).isEqualTo(ClosedReason.DECLINED);
        info.acknowledge(user, NOW);
        assertThat(info.getClosedReason()).isEqualTo(ClosedReason.ACKNOWLEDGED);

        CreditorRequest situation = instruction(Theme.DEBTOR_SITUATION, ContextType.TITLE);
        assertCode(() -> situation.decline(NOW), "creditor_request.acknowledge_instead");
        assertThat(situation.closeByAnonymization(NOW)).isTrue();
        assertThat(situation.getClosedReason()).isEqualTo(ClosedReason.ANONYMIZED);
    }

    @Test
    void protocoloAleatorioNoFormato() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 2000; i++) {
            String p = RequestProtocol.next();
            assertThat(p).matches(RequestProtocol.FORMAT);
            seen.add(p);
        }
        assertThat(seen).hasSizeGreaterThan(1990);
    }

    @Test
    void tetosDaAcaoImediata() {
        assertThat(InstructionLimits.exceeded(9, 29, "title")).isEmpty();
        assertThat(InstructionLimits.exceeded(10, 0, "title")).contains("title_suspensions");
        assertThat(InstructionLimits.exceeded(0, 30, "case")).contains("case_suspensions");
    }

    private static CreditorRequest instruction(Theme theme, ContextType type) {
        UUID creditor = UUID.randomUUID();
        UUID title = UUID.randomUUID();
        UUID caseId = UUID.randomUUID();
        Location location = switch (type) {
            case TITLE -> new Location(type, title, creditor, UUID.randomUUID(), title, caseId);
            case CASE -> new Location(type, caseId, creditor, UUID.randomUUID(), title, caseId);
            case PORTFOLIO -> new Location(type, UUID.randomUUID(), creditor, null, null, null);
            default -> new Location(type, null, creditor, null, null, null);
        };
        return CreditorRequest.instruction(location, theme, RequestProtocol.next(), UUID.randomUUID(), NOW, DUE);
    }

    private static void assertCode(Runnable action, String code) {
        assertThatThrownBy(action::run).isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code()).isEqualTo(code));
    }
}
