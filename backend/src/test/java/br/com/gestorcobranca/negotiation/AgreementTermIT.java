package br.com.gestorcobranca.negotiation;

import br.com.gestorcobranca.identity.domain.model.DefaultRoles;
import br.com.gestorcobranca.negotiation.application.port.in.AgreementTermPreviewUseCases;
import br.com.gestorcobranca.negotiation.application.port.in.AgreementTermTemplateUseCases;
import br.com.gestorcobranca.negotiation.application.port.in.AgreementTermTemplateUseCases.ContentInput;
import br.com.gestorcobranca.negotiation.application.port.in.AgreementTermTemplateUseCases.PublishCommand;
import br.com.gestorcobranca.negotiation.application.port.in.AgreementTermTemplateUseCases.TemplateView;
import br.com.gestorcobranca.negotiation.application.port.in.NegotiationSimulationUseCases;
import br.com.gestorcobranca.negotiation.application.port.in.NegotiationSimulationUseCases.PlanInput;
import br.com.gestorcobranca.negotiation.application.port.in.NegotiationSimulationUseCases.SimulateCommand;
import br.com.gestorcobranca.negotiation.application.port.in.ProposalUseCases;
import br.com.gestorcobranca.negotiation.application.port.in.ProposalUseCases.AcceptCommand;
import br.com.gestorcobranca.negotiation.application.port.in.ProposalUseCases.CreateProposalCommand;
import br.com.gestorcobranca.negotiation.application.port.in.ProposalUseCases.ProposalView;
import br.com.gestorcobranca.negotiation.application.port.in.TermReadingLinkUseCases;
import br.com.gestorcobranca.negotiation.application.port.in.TermReadingLinkUseCases.IssuedLink;
import br.com.gestorcobranca.negotiation.domain.model.policy.StandardPolicyTerms;
import br.com.gestorcobranca.shared.domain.DomainException;
import br.com.gestorcobranca.shared.domain.Ids;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.events.IntegrationEvent;
import br.com.gestorcobranca.shared.events.communication.MessageStatusChanged;
import br.com.gestorcobranca.shared.events.debt.DebtorAnonymized;
import br.com.gestorcobranca.shared.security.CreditorScope;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.security.ScopeAccessDeniedException;
import br.com.gestorcobranca.support.TermAcceptance;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;

import java.io.InputStream;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Termo de acordo por credor contra PostgreSQL real: modelo com quatro olhos e escopo por credor, publicação imutável
 * (gatilho), versão do termo conferida no aceite (modelo trocado entre a prévia e o aceite → 409), referência do modelo
 * na evidência, formalização depois da aposentadoria do modelo e link de leitura (abertura pública com recusa única,
 * revogação por reemissão e anonimização).
 */
class AgreementTermIT extends NegotiationTestSupport {

    @Autowired
    AgreementTermTemplateUseCases templates;
    @Autowired
    AgreementTermPreviewUseCases termPreviews;
    @Autowired
    TermReadingLinkUseCases termLinks;
    @Autowired
    NegotiationSimulationUseCases simulations;
    @Autowired
    ProposalUseCases proposals;
    @Autowired
    br.com.gestorcobranca.negotiation.application.port.in.AgreementUseCases agreements;
    @Autowired
    ApplicationEventPublisher publisher;
    @Autowired
    io.micrometer.core.instrument.MeterRegistry meterRegistry;

    private final UUID legal = Ids.newId();

    private <T> T asLegal(Supplier<T> action) {
        return as(legal, DefaultRoles.JURIDICO, CreditorScope.ALL, action);
    }

    private static ContentInput content(String clauses) {
        return new ContentInput("INSTRUMENTO PARTICULAR DE CONFISSÃO DE DÍVIDA",
                "Pelo presente instrumento, {{devedor_nome}} e {{credor_razao_social}} ajustam:", clauses,
                "Fica eleito o foro do domicílio do devedor.", "Curitiba", "MASKED");
    }

    private TemplateView publishedTemplate(String clauses) {
        TemplateView draft = asManager(() -> templates.createDraft(creditorA, content(clauses)));
        return asLegal(() -> templates.publish(draft.id(), new PublishCommand(today, draft.contentSha256(),
                "Revisado pelo jurídico")));
    }

    private ProposalView draftProposal() {
        UUID sim = asOperator(() -> simulations.simulate(new SimulateCommand(creditorA, debtor, List.of(), null, null,
                null, List.of(new PlanInput(1, null, null)), "PHONE")).id());
        return asOperator(() -> proposals.create(new CreateProposalCommand(sim, 0, null, new PlanInput(1, null, null),
                null, null, false, null)));
    }

    private double opens(String outcome) {
        var counter = meterRegistry.find("negotiation.term_link.opens").tag("outcome", outcome).counter();
        return counter == null ? 0 : counter.count();
    }

    private void publishAndAwait(IntegrationEvent event, String consumer) {
        tenantExecution.inTenant(tenant, "test.publish", () -> publisher.publishEvent(event));
        awaitTrue("consumo por " + consumer, () -> count(
                "select count(*) from shared.consumed_event where consumer = ? and event_id = ?", consumer,
                event.eventId()) == 1);
    }

    @Test
    void publicationNeedsASecondPersonTheReviewedTextAndStaysImmutable() {
        provisionTenant("termo-modelo");
        TemplateView draft = asManager(() -> templates.createDraft(creditorA,
                content("O devedor declara ciência do valor de {{valor_total}}.")));
        assertThat(draft.status()).isEqualTo("DRAFT");
        assertThat(draft.draftedByMe()).isTrue();
        assertThat(draft.canPublish()).isFalse();

        // quem redigiu não publica, nem com a permissão de publicar
        assertThatThrownBy(() -> as(manager, DefaultRoles.ADMIN, CreditorScope.ALL, () -> templates.publish(draft.id(),
                new PublishCommand(today, draft.contentSha256(), "Revisado")))).isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code()).isEqualTo("term_template.self_publish"));
        // o texto mudou depois da revisão
        assertThatThrownBy(() -> asLegal(() -> templates.publish(draft.id(),
                new PublishCommand(today, "0".repeat(64), "Revisado")))).isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code()).isEqualTo("term_template.changed_since_review"));
        // a revisão jurídica é registrada
        assertThatThrownBy(() -> asLegal(() -> templates.publish(draft.id(),
                new PublishCommand(today, draft.contentSha256(), " ")))).isInstanceOf(DomainException.class);

        TemplateView published = asLegal(() -> templates.publish(draft.id(),
                new PublishCommand(today, draft.contentSha256(), "Revisado pelo jurídico")));
        assertThat(published.status()).isEqualTo("PUBLISHED");
        assertThat(published.effectiveNow()).isTrue();
        assertThat(count("select count(*) from shared.audit_event where action = 'agreement_term_template.published'"))
                .isEqualTo(1);

        // escopo: o jurídico de outro credor não vê o modelo
        assertThatThrownBy(() -> as(legal, DefaultRoles.JURIDICO, CreditorScope.of(Set.of(creditorB)),
                () -> templates.get(published.id()))).isInstanceOf(DomainException.class);
        // o operador não tem acesso aos modelos
        assertThatThrownBy(() -> asOperator(() -> templates.versions(creditorA)))
                .isInstanceOf(RuntimeException.class);

        // versão publicada é imutável no banco (gatilho), mesmo fora da aplicação
        assertThatThrownBy(() -> system(() -> jdbcTemplate.update(
                "update negotiation.agreement_term_template set clauses = 'outro texto' where id = ?", published.id())))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    void acceptanceRefusesATermChangedAfterThePreviewAndRecordsTheModel() {
        provisionTenant("termo-aceite");
        publishPolicy(creditorA, StandardPolicyTerms.marketDefault());
        ProposalView proposal = draftProposal();

        AgreementTermPreviewUseCases.TermPreview platform = asOperator(() -> termPreviews.previewProposal(proposal.id(),
                null));
        assertThat(platform.model()).isEqualTo("PLATFORM:1");
        assertThat(new String(platform.content(), 0, 5)).isEqualTo("%PDF-");

        // o credor publica um modelo entre a prévia e o aceite: o devedor viu outro texto
        TemplateView template = publishedTemplate("O devedor declara ciência do valor de {{valor_total}}.");
        assertThatThrownBy(() -> asOperator(() -> proposals.accept(proposal.id(), new AcceptCommand("PHONE", "call-1",
                null, null, null, platform.termVersion(), "PRESENTED_BY_AGENT"))))
                .isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code()).isEqualTo("proposal.term_changed"));
        // forma de acesso ao termo obrigatória para o atendente
        AgreementTermPreviewUseCases.TermPreview creditorTerm = asOperator(() -> termPreviews.previewProposal(
                proposal.id(), null));
        assertThat(creditorTerm.model()).isEqualTo("CREDITOR:1");
        assertThatThrownBy(() -> asOperator(() -> proposals.accept(proposal.id(), new AcceptCommand("PHONE", "call-1",
                null, null, null, creditorTerm.termVersion(), null)))).isInstanceOf(DomainException.class);

        asOperator(() -> proposals.accept(proposal.id(), new AcceptCommand("PHONE", "call-1", null, null, null,
                creditorTerm.termVersion(), "PRESENTED_BY_AGENT")));
        assertThat(count("select count(*) from negotiation.proposal where id = ? and term_model = 'CREDITOR:1' "
                        + "and term_template_id = ? and term_template_sha256 = ? and term_content_digest = ? "
                        + "and term_delivery = 'PRESENTED_BY_AGENT' and term_layout_version = 2", proposal.id(),
                template.id(), template.contentSha256(), creditorTerm.termVersion())).isEqualTo(1);

        // o modelo é aposentado antes da formalização: o acordo sai com o termo aceito
        asLegal(() -> templates.retire(template.id(), today.minusDays(1)));
        assignProfile(manager, "GESTOR");
        UUID agreementId = asManager(() -> proposals.formalize(proposal.id())).id();
        assertThat(count("select count(*) from negotiation.agreement where id = ? and term_model = 'CREDITOR:1' "
                + "and term_content_digest = ?", agreementId, creditorTerm.termVersion())).isEqualTo(1);
    }

    @Test
    void fullDocumentInThePreviewOnlyForWhoSeesUnmaskedData() {
        provisionTenant("termo-documento");
        publishPolicy(creditorA, StandardPolicyTerms.marketDefault());
        ProposalView proposal = draftProposal();
        TemplateView draft = asManager(() -> templates.createDraft(creditorA, new ContentInput(null, null,
                "O devedor declara ciência do valor de {{valor_total}}.", null, null, "FULL")));
        asLegal(() -> templates.publish(draft.id(), new PublishCommand(today, draft.contentSha256(), "Revisado")));
        String fullDocumentRead = "select count(*) from shared.access_log where event_type = 'SENSITIVE_DATA_VIEWED' "
                + "and details ->> 'purpose' = 'AGREEMENT_TERM'";
        long before = count(fullDocumentRead);

        // operador sem DEBTOR_SENSITIVE_VIEW: prévia mascarada, sem leitura do documento completo
        assertThat(DefaultRoles.forTenant().stream().filter(r -> r.code().equals(DefaultRoles.OPERADOR)).findFirst()
                .orElseThrow().permissions()).doesNotContain(Permission.DEBTOR_SENSITIVE_VIEW);
        AgreementTermPreviewUseCases.TermPreview masked = asOperator(() -> termPreviews.previewProposal(proposal.id(),
                null));
        assertThat(count(fullDocumentRead)).isEqualTo(before);

        // com a permissão: documento completo, leitura registrada; o resumo do termo é o mesmo
        AgreementTermPreviewUseCases.TermPreview full = as(Ids.newId(), DefaultRoles.ADMIN, CreditorScope.ALL,
                () -> termPreviews.previewProposal(proposal.id(), null));
        assertThat(count(fullDocumentRead)).isEqualTo(before + 1);
        assertThat(full.termVersion()).isEqualTo(masked.termVersion());

        // termo aceito com o documento completo (TC10, opção B): baixar exige DEBTOR_SENSITIVE_VIEW
        asOperator(() -> proposals.accept(proposal.id(),
                TermAcceptance.presented(termPreviews, proposal.id(), "PHONE", null)));
        assertThat(asOperator(() -> proposals.get(proposal.id())).acceptance().termFullDocument()).isTrue();
        assertThatThrownBy(() -> asOperator(() -> proposals.openTerm(proposal.id())))
                .isInstanceOf(ScopeAccessDeniedException.class);
        long beforeDownload = count(fullDocumentRead);
        ProposalUseCases.TermContent term = as(Ids.newId(), DefaultRoles.ADMIN, CreditorScope.ALL,
                () -> proposals.openTerm(proposal.id()));
        try (InputStream in = term.content()) {
            assertThat(new String(in.readNBytes(5))).isEqualTo("%PDF-");
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        assertThat(count(fullDocumentRead + " and details ->> 'via' = 'negotiation_proposal'")).isEqualTo(1);
        assertThat(count(fullDocumentRead)).isEqualTo(beforeDownload + 1);
        // mesma regra no download pelo acordo formalizado
        UUID agreementId = asOperator(() -> proposals.formalize(proposal.id())).id();
        assertThatThrownBy(() -> asOperator(() -> agreements.openTerm(agreementId)))
                .isInstanceOf(ScopeAccessDeniedException.class);
        as(Ids.newId(), DefaultRoles.ADMIN, CreditorScope.ALL, () -> agreements.openTerm(agreementId));
        assertThat(count(fullDocumentRead + " and details ->> 'via' = 'negotiation_agreement'")).isEqualTo(1);
    }

    @Test
    void readingLinkServesTheTermAndRefusesEverythingElseTheSameWay() throws Exception {
        provisionTenant("termo-link");
        publishPolicy(creditorA, StandardPolicyTerms.marketDefault());
        ProposalView proposal = draftProposal();

        IssuedLink first = asOperator(() -> termLinks.issue(proposal.id(), null));
        String token = first.url().substring(first.url().indexOf('#') + 1);
        assertThat(token).matches("[A-Za-z0-9_-]{43}");
        assertThat(first.message()).contains(first.url()).contains("responda");
        // o banco guarda só o resumo do token
        assertThat(count("select count(*) from negotiation.term_reading_link where token_hash = ?", token)).isZero();
        assertThat(count("select count(*) from negotiation.term_reading_link_route")).isEqualTo(1);

        // abertura pública: o PDF de leitura com o documento mascarado
        TermReadingLinkUseCases.ReadingFile file = termLinks.open(token, "203.0.113.9");
        try (InputStream in = file.content()) {
            assertThat(new String(in.readNBytes(5))).isEqualTo("%PDF-");
        }
        assertThat(file.fileName()).isEqualTo("termo-acordo-leitura.pdf");
        assertThat(count("select count(*) from negotiation.term_reading_link where id = ? and open_count = 1",
                first.linkId())).isEqualTo(1);

        // recusas: mesma resposta para token malformado, desconhecido e revogado (reemissão)
        double malformed = opens("malformed");
        double unknown = opens("unknown");
        assertThatThrownBy(() -> termLinks.open("curto", "203.0.113.9")).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> termLinks.open("A".repeat(43), "203.0.113.9"))
                .isInstanceOf(ResourceNotFoundException.class);
        IssuedLink second = asOperator(() -> termLinks.issue(proposal.id(), null));
        assertThatThrownBy(() -> termLinks.open(token, "203.0.113.9")).isInstanceOf(ResourceNotFoundException.class);
        assertThat(count("select count(*) from negotiation.term_reading_link where id = ? "
                + "and revoke_reason = 'REISSUED' and file_key is null", first.linkId())).isEqualTo(1);
        assertThat(count("select count(*) from shared.access_log where event_type = 'TERM_LINK_OPENED'")).isEqualTo(1);
        // sem assessoria (token sem rota), a recusa fica no log de acesso técnico e na métrica, não na trilha do tenant
        assertThat(opens("malformed") - malformed).isEqualTo(1.0);
        assertThat(opens("unknown") - unknown).isEqualTo(2.0);
        // o token nunca vai para log nem auditoria
        assertThat(count("select count(*) from shared.access_log where details::text like ?", "%" + token + "%"))
                .isZero();
        assertThat(count("select count(*) from shared.audit_event where cast(metadata as text) like ?", "%" + token + "%"))
                .isZero();

        // aceite pelo link exige o envio registrado
        assertThatThrownBy(() -> asOperator(() -> proposals.accept(proposal.id(), new AcceptCommand("WHATSAPP", null,
                null, null, null, second.termVersion(), "READING_LINK")))).isInstanceOf(DomainException.class)
                .satisfies(e -> assertThat(((DomainException) e).code()).isEqualTo("proposal.term_link_required"));

        // anonimização: links revogados e PDFs apagados; o resumo do termo permanece
        publishAndAwait(new DebtorAnonymized(Ids.newId(), tenant, Instant.now(), debtor), "negotiation.debtor-anonymized");
        assertThat(count("select count(*) from negotiation.term_reading_link where debtor_id = ? and file_key is null "
                + "and revoked_at is not null and term_digest is not null", debtor)).isEqualTo(2);
        String secondToken = second.url().substring(second.url().indexOf('#') + 1);
        assertThatThrownBy(() -> termLinks.open(secondToken, "203.0.113.9"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void readingLinkLimitsOpensRevokesOnTermChangeOrFailedDispatchAndStaysInTheCreditorScope() throws Exception {
        provisionTenant("termo-link-limites");
        publishPolicy(creditorA, StandardPolicyTerms.marketDefault());
        ProposalView proposal = draftProposal();

        // quem não atende o credor da proposta não emite link (nem descobre que a proposta existe)
        assertThatThrownBy(() -> as(operator, DefaultRoles.OPERADOR, CreditorScope.of(Set.of(creditorB)),
                () -> termLinks.issue(proposal.id(), null)))
                .isInstanceOfAny(ResourceNotFoundException.class, ScopeAccessDeniedException.class);
        assertThat(count("select count(*) from negotiation.term_reading_link where proposal_id = ?", proposal.id()))
                .isZero();

        // limite de aberturas (20 no padrão): a 21ª é recusada como as demais, sem revogar o link
        IssuedLink link = asOperator(() -> termLinks.issue(proposal.id(), null));
        String token = link.url().substring(link.url().indexOf('#') + 1);
        for (int i = 0; i < 20; i++) {
            termLinks.open(token, "203.0.113.10").content().close();
        }
        double exhausted = opens("exhausted");
        assertThatThrownBy(() -> termLinks.open(token, "203.0.113.10")).isInstanceOf(ResourceNotFoundException.class);
        assertThat(opens("exhausted") - exhausted).isEqualTo(1.0);
        assertThat(count("select count(*) from negotiation.term_reading_link where id = ? and open_count = 20 "
                + "and revoked_at is null", link.linkId())).isEqualTo(1);

        // modelo do credor publicado depois do envio: o link deixa de valer na próxima abertura
        IssuedLink beforeTemplate = asOperator(() -> termLinks.issue(proposal.id(), null));
        String beforeToken = beforeTemplate.url().substring(beforeTemplate.url().indexOf('#') + 1);
        publishedTemplate("O devedor declara ciência do valor de {{valor_total}}.");
        assertThatThrownBy(() -> termLinks.open(beforeToken, "203.0.113.10"))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThat(count("select count(*) from negotiation.term_reading_link where id = ? "
                + "and revoke_reason = 'TERM_CHANGED' and file_key is null", beforeTemplate.linkId())).isEqualTo(1);
        assertThat(count("select count(*) from shared.audit_event where action = 'negotiation.term_link_revoked' "
                + "and entity_id = ? and metadata ->> 'reason' = 'TERM_CHANGED'", beforeTemplate.linkId())).isEqualTo(1);

        // falha na entrega da mensagem do atendente: o link é revogado e o aceite pelo link deixa de valer
        IssuedLink sent = asOperator(() -> termLinks.issue(proposal.id(), null));
        UUID messageId = Ids.newId();
        asOperator(() -> {
            termLinks.recordDispatch(sent.linkId(), "WHATSAPP", messageId, "QUEUED");
            return null;
        });
        publishAndAwait(new MessageStatusChanged(Ids.newId(), tenant, Instant.now(), messageId, Ids.newId(), debtor,
                creditorA, null, null, "WHATSAPP", "OUTBOUND", "FAILED", "USER", operator, null),
                "negotiation.term-link-message");
        assertThat(count("select count(*) from negotiation.term_reading_link where id = ? "
                + "and revoke_reason = 'DISPATCH_FAILED' and dispatch_status = 'FAILED'", sent.linkId())).isEqualTo(1);
        assertThatThrownBy(() -> asOperator(() -> proposals.accept(proposal.id(), new AcceptCommand("WHATSAPP", null,
                null, null, null, sent.termVersion(), "READING_LINK")))).isInstanceOf(DomainException.class);
        // revogações auditadas uma vez cada (a reemissão revogou os dois primeiros links ainda ativos)
        assertThat(count("select count(*) from shared.audit_event where action = 'negotiation.term_link_revoked' "
                + "and entity_id = ?", link.linkId())).isEqualTo(1);
    }
}
