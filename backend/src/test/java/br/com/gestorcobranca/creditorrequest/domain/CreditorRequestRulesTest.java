package br.com.gestorcobranca.creditorrequest.domain;

import br.com.gestorcobranca.creditorrequest.domain.model.CreditorRequest;
import br.com.gestorcobranca.creditorrequest.domain.model.MessageText;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestDocument;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.AuthorType;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestMessage;
import br.com.gestorcobranca.creditorrequest.domain.service.AgencyDeadline;
import br.com.gestorcobranca.creditorrequest.domain.service.MessageLimits;
import br.com.gestorcobranca.creditorrequest.domain.service.MessageLimits.Usage;
import br.com.gestorcobranca.shared.domain.DomainException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Regras das mensagens do credor na contestação (fase C2; decisões 1885–1887, 1889 e 1892). */
class CreditorRequestRulesTest {

    private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");
    private static final Instant NOW = Instant.parse("2026-12-07T15:00:00Z");

    // ------------------------------------------------------------------ texto

    @Test
    void textoNormalizadoEObrigatorio() {
        assertThat(MessageText.normalize("  Olá\r\nsegunda linha\t fim  ")).isEqualTo("Olá\nsegunda linha\t fim");
        // NFC: "e" + acento combinado vira "é"
        assertThat(MessageText.normalize("café")).isEqualTo("café");
        assertCode(() -> MessageText.normalize(null), "creditor_request.text_required");
        assertCode(() -> MessageText.normalize("   \n "), "creditor_request.text_required");
    }

    @Test
    void textoAte4000CaracteresSemControleNemBidi() {
        assertThat(MessageText.normalize("a".repeat(MessageText.MAX_LENGTH))).hasSize(MessageText.MAX_LENGTH);
        assertCode(() -> MessageText.normalize("a".repeat(MessageText.MAX_LENGTH + 1)), "creditor_request.text_too_long");
        assertCode(() -> MessageText.normalize("a\u0000b"), "creditor_request.text_invalid");
        assertCode(() -> MessageText.normalize("a\u0007b"), "creditor_request.text_invalid");
        assertCode(() -> MessageText.normalize("pague ‮exe.fdp"), "creditor_request.text_invalid");
        assertCode(() -> MessageText.normalize("x⁦y"), "creditor_request.text_invalid");
        // C1 (U+0085) e as marcas de direção U+200F/U+200E/U+061C (RC-08)
        assertCode(() -> MessageText.normalize("a\u0085b"), "creditor_request.text_invalid");
        assertCode(() -> MessageText.normalize("a\u200Fb"), "creditor_request.text_invalid");
        assertCode(() -> MessageText.normalize("a\u200Eb"), "creditor_request.text_invalid");
        assertCode(() -> MessageText.normalize("a\u061Cb"), "creditor_request.text_invalid");
        assertThat(MessageText.normalize("linha 1\n\tlinha 2")).isEqualTo("linha 1\n\tlinha 2");
    }

    // ------------------------------------------------------------------ conversa

    @Test
    void mensagemDoCredorAguardaAAssessoriaComOPrazoDaPrimeira() {
        CreditorRequest r = conversation();
        LocalDate firstDue = LocalDate.of(2026, 12, 9);
        assertThat(r.creditorMessage(NOW, firstDue)).isEqualTo(1);
        assertThat(r.creditorMessage(NOW.plusSeconds(60), LocalDate.of(2026, 12, 10))).isEqualTo(2);
        assertThat(r.isAwaitingAgency()).isTrue();
        assertThat(r.getAgencyDueOn()).isEqualTo(firstDue);
        assertThat(r.isAgencyOverdue(firstDue)).isFalse();
        assertThat(r.isAgencyOverdue(firstDue.plusDays(1))).isTrue();

        assertThat(r.agencyAnswer(NOW.plusSeconds(120))).isEqualTo(3);
        assertThat(r.isAwaitingAgency()).isFalse();
        assertThat(r.getAgencyDueOn()).isNull();
        assertThat(r.getLastMessageAt()).isEqualTo(NOW.plusSeconds(120));
    }

    @Test
    void contextoEncerradoDeixaAConversaSoLeitura() {
        CreditorRequest r = conversation();
        r.creditorMessage(NOW, LocalDate.of(2026, 12, 9));
        assertThat(r.closeByContext(NOW)).isTrue();
        assertThat(r.closeByContext(NOW)).isFalse();
        assertThat(r.isOpen()).isFalse();
        assertThat(r.isAwaitingAgency()).isFalse();
        assertCode(() -> r.creditorMessage(NOW, LocalDate.of(2026, 12, 9)), "creditor_request.closed");
        assertCode(() -> r.agencyAnswer(NOW), "creditor_request.closed");
    }

    @Test
    void anonimizacaoTiraOTextoUmaVez() {
        CreditorRequest r = conversation();
        RequestMessage m = RequestMessage.text(r, r.creditorMessage(NOW, LocalDate.of(2026, 12, 9)),
                AuthorType.CREDITOR, UUID.randomUUID(), "Texto fictício");
        assertThat(m.eraseText(NOW)).isTrue();
        assertThat(m.getBody()).isNull();
        assertThat(m.getAnonymizedAt()).isEqualTo(NOW);
        assertThat(m.eraseText(NOW)).isFalse();
        RequestMessage formal = RequestMessage.formalRequest(r, 2, UUID.randomUUID());
        assertThat(formal.eraseText(NOW)).isFalse();
        assertCode(() -> RequestMessage.text(r, 3, AuthorType.SYSTEM, UUID.randomUUID(), "x"),
                "creditor_request.author_invalid");
    }

    // ------------------------------------------------------------------ documentos

    @Test
    void documentoSoViraEvidenciaDepoisDeLiberadoEUmaVez() {
        CreditorRequest r = conversation();
        RequestMessage m = RequestMessage.text(r, 1, AuthorType.CREDITOR, UUID.randomUUID(), "Segue a nota");
        RequestDocument d = new RequestDocument(r, m, "quarantine/k", "../pasta/nota‮.pdf", "application/pdf", 10,
                "ab".repeat(32));
        assertThat(d.getFileName()).isEqualTo("nota.pdf");
        assertThat(d.isPending()).isTrue();
        assertCode(() -> d.attach(UUID.randomUUID(), UUID.randomUUID(), NOW), "creditor_request.document_unavailable");
        d.release(RequestDocument.Verdict.CLEAN, "clamav", "creditor-requests/k", NOW);
        assertThat(d.isAvailable()).isTrue();
        UUID evidence = UUID.randomUUID();
        d.attach(evidence, UUID.randomUUID(), NOW);
        assertThat(d.getAttachedEvidenceId()).isEqualTo(evidence);
        assertCode(() -> d.attach(UUID.randomUUID(), UUID.randomUUID(), NOW), "creditor_request.document_attached");
    }

    @Test
    void documentoInfectadoOuSemVereditoPerdeOConteudo() {
        CreditorRequest r = conversation();
        RequestMessage m = RequestMessage.text(r, 1, AuthorType.CREDITOR, UUID.randomUUID(), "Segue");
        RequestDocument infected = new RequestDocument(r, m, "quarantine/a", "a.pdf", "application/pdf", 10, "a".repeat(64));
        assertThat(infected.infected("clamav", "Eicar-Test-Signature", NOW)).isEqualTo("quarantine/a");
        assertThat(infected.getFileKey()).isNull();
        assertThat(infected.getStatus()).isEqualTo(RequestDocument.Status.REJECTED);
        RequestDocument failed = new RequestDocument(r, m, "quarantine/b", "b.pdf", "application/pdf", 10, "b".repeat(64));
        assertThat(failed.failed(NOW)).isEqualTo("quarantine/b");
        assertThat(failed.getStatus()).isEqualTo(RequestDocument.Status.FAILED);
        RequestDocument removed = new RequestDocument(r, m, "quarantine/c", "c.pdf", "application/pdf", 10, "c".repeat(64));
        assertThat(removed.remove(NOW)).isEqualTo("quarantine/c");
        assertThat(removed.getFileName()).isNull();
        assertThat(removed.getStatus()).isEqualTo(RequestDocument.Status.REMOVED);
        assertCode(() -> new RequestDocument(r, m, "k", "x.exe", "application/x-msdownload", 10, "d".repeat(64)),
                "creditor_request.document_type_invalid");
    }

    @Test
    void anonimizacaoNaContestacaoSoEsqueceONomeEmQualquerSituacao() {
        CreditorRequest r = conversation();
        RequestMessage m = RequestMessage.text(r, 1, AuthorType.CREDITOR, UUID.randomUUID(), "Segue");
        RequestDocument available = new RequestDocument(r, m, "quarantine/d", "Fulano CPF.pdf", "application/pdf", 10,
                "d".repeat(64));
        available.release(RequestDocument.Verdict.CLEAN, "clamav", "creditor-requests/d", NOW);
        assertThat(available.forgetName()).isTrue();
        assertThat(available.getFileName()).isNull();
        // o documento fica disponível, com o mesmo arquivo (decisão 1892 revista)
        assertThat(available.getStatus()).isEqualTo(RequestDocument.Status.AVAILABLE);
        assertThat(available.getFileKey()).isEqualTo("creditor-requests/d");
        assertThat(available.forgetName()).isFalse();
        RequestDocument pending = new RequestDocument(r, m, "quarantine/e", "e.pdf", "application/pdf", 10,
                "e".repeat(64));
        assertThat(pending.forgetName()).isTrue();
        assertThat(pending.isPending()).isTrue();
    }

    // ------------------------------------------------------------------ tetos e prazo

    @Test
    void tetosDaAssessoriaSoComDocumentos() {
        // resposta só com texto: sem teto da assessoria
        assertThat(MessageLimits.agencyExceeded(new MessageLimits.AgencyUsage(99, 99, 999, Long.MAX_VALUE / 2), 0, 0))
                .isEmpty();
        assertThat(MessageLimits.agencyExceeded(new MessageLimits.AgencyUsage(5, 0, 0, 0), 5, 1)).isEmpty();
        assertThat(MessageLimits.agencyExceeded(new MessageLimits.AgencyUsage(6, 0, 0, 0), 5, 1))
                .contains("agency_dispute_documents");
        assertThat(MessageLimits.agencyExceeded(new MessageLimits.AgencyUsage(0, 48, 0, 0), 3, 1))
                .contains("agency_conversation_documents");
        assertThat(MessageLimits.agencyExceeded(new MessageLimits.AgencyUsage(0, 0, 98, 0), 3, 1))
                .contains("agency_user_documents");
        assertThat(MessageLimits.agencyExceeded(new MessageLimits.AgencyUsage(0, 0, 0,
                MessageLimits.AGENCY_BYTES_PER_USER_DAY - 10), 1, 11)).contains("agency_user_bytes");
    }

    @Test
    void tetosDiarios() {
        assertThat(MessageLimits.exceeded(new Usage(19, 0, 0, 0, 0), 0, 0)).isEmpty();
        assertThat(MessageLimits.exceeded(new Usage(20, 0, 0, 0, 0), 0, 0)).contains("dispute_messages");
        assertThat(MessageLimits.exceeded(new Usage(0, 8, 8, 0, 0), 2, 1)).isEmpty();
        assertThat(MessageLimits.exceeded(new Usage(0, 8, 8, 0, 0), 3, 1)).contains("dispute_documents");
        assertThat(MessageLimits.exceeded(new Usage(0, 0, 49, 0, 0), 2, 1)).contains("conversation_documents");
        assertThat(MessageLimits.exceeded(new Usage(0, 10, 0, 0, 0), 0, 0)).isEmpty();
        assertThat(MessageLimits.exceeded(new Usage(0, 0, 0, 200, 0), 0, 0)).contains("creditor_messages");
        assertThat(MessageLimits.exceeded(new Usage(0, 0, 0, 0, MessageLimits.BYTES_PER_CREDITOR_DAY - 10), 1, 11))
                .contains("creditor_bytes");
    }

    @Test
    void retryAfterAteAMeiaNoiteDoFuso() {
        Instant late = Instant.parse("2026-12-08T02:59:00Z"); // 23h59 em São Paulo
        assertThat(MessageLimits.secondsUntilMidnight(late, ZONE)).isEqualTo(60);
        assertThat(MessageLimits.startOfDay(late, ZONE)).isEqualTo(Instant.parse("2026-12-07T03:00:00Z"));
    }

    @Test
    void prazoDaAssessoriaEmDoisDiasUteisComFeriados() {
        // segunda → quarta
        assertThat(AgencyDeadline.dueOn(LocalDate.of(2026, 12, 7), Set.of())).isEqualTo(LocalDate.of(2026, 12, 9));
        // sexta → terça
        assertThat(AgencyDeadline.dueOn(LocalDate.of(2026, 12, 11), Set.of())).isEqualTo(LocalDate.of(2026, 12, 15));
        // sábado → terça
        assertThat(AgencyDeadline.dueOn(LocalDate.of(2026, 12, 12), Set.of())).isEqualTo(LocalDate.of(2026, 12, 15));
        // quarta antes do Natal (sexta, feriado) → segunda
        assertThat(AgencyDeadline.dueOn(LocalDate.of(2026, 12, 23), Set.of(LocalDate.of(2026, 12, 25))))
                .isEqualTo(LocalDate.of(2026, 12, 28));
    }

    private static CreditorRequest conversation() {
        return CreditorRequest.forDispute(UUID.randomUUID(), UUID.randomUUID(), "CT-0001", UUID.randomUUID(),
                UUID.randomUUID(), NOW);
    }

    private static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, String code) {
        assertThatThrownBy(call).isInstanceOf(DomainException.class).hasFieldOrPropertyWithValue("code", code);
    }
}
