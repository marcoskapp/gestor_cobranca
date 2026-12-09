package br.com.gestorcobranca.negotiation.application.service;

import br.com.gestorcobranca.debt.application.port.in.CompanyRepresentativeUseCases;
import br.com.gestorcobranca.debt.application.port.in.DebtTitleUseCases.TitleView;
import br.com.gestorcobranca.debt.application.port.in.DebtorUseCases;
import br.com.gestorcobranca.debt.application.port.in.terms.AgreementTermDocuments;
import br.com.gestorcobranca.negotiation.application.port.out.AgreementTermRenderer;
import br.com.gestorcobranca.negotiation.application.port.out.AgreementTermRenderer.TermDocument;
import br.com.gestorcobranca.negotiation.application.port.out.AgreementTermRenderer.TermInstallment;
import br.com.gestorcobranca.negotiation.application.port.out.AgreementTermRenderer.TermLayout;
import br.com.gestorcobranca.negotiation.application.port.out.AgreementTermRenderer.TermRepresentative;
import br.com.gestorcobranca.negotiation.application.port.out.AgreementTermRenderer.TermTitle;
import br.com.gestorcobranca.negotiation.application.service.NegotiationGuard.Evaluation;
import br.com.gestorcobranca.negotiation.application.service.TermModelResolver.Model;
import br.com.gestorcobranca.negotiation.domain.model.agreement.AcceptanceEvidence.TermReference;
import br.com.gestorcobranca.negotiation.domain.model.policy.PolicyRules.BreakRule;
import br.com.gestorcobranca.negotiation.domain.model.term.DebtorDocumentDisplay;
import br.com.gestorcobranca.organization.application.port.in.CreditorUseCases;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.domain.Document;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.storage.FileCategory;
import br.com.gestorcobranca.shared.storage.FileStorage;
import br.com.gestorcobranca.shared.storage.FileStorage.StoredFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Monta o termo de acordo (modelo vigente do credor ou padrão da plataforma + condições calculadas), calcula o resumo
 * do conteúdo ({@link TermReference#contentDigest()}) e gera o PDF — como prévia ou como o termo aceito, guardado no
 * {@code FileStorage} ({@code AGREEMENT_TERM}, chave prefixada pelo tenant, SHA-256). O armazenamento não participa
 * da transação do banco: se a transação for desfeita, o arquivo é removido (sem dado pessoal órfão).
 * <p>
 * O resumo cobre o que o devedor lê e aceita — modelo (versão e SHA-256 do texto), leiaute das seções da plataforma,
 * partes, títulos, valores, cronograma, regra de quebra, política e representante — e não depende do canal, da
 * proposta (a prévia do portal vem antes dela), do instante de emissão nem da forma de exibir o documento. A prévia
 * devolve o resumo; o aceite recalcula e recusa se for outro (o devedor aceitaria um texto que não leu).
 */
@Component
class TermIssuer {

    private static final Logger LOG = LoggerFactory.getLogger(TermIssuer.class);

    private final AgreementTermRenderer renderer;
    private final FileStorage fileStorage;
    private final CreditorUseCases creditors;
    private final DebtorUseCases debtors;
    private final AgreementTermDocuments termDocuments;
    private final CompanyRepresentativeUseCases representatives;
    private final DebtTitles debtTitles;
    private final TermModelResolver models;
    private final NegotiationMetrics metrics;
    private final CurrentActor currentActor;
    private final Clock clock;

    TermIssuer(AgreementTermRenderer renderer, FileStorage fileStorage, CreditorUseCases creditors,
               DebtorUseCases debtors, AgreementTermDocuments termDocuments, CompanyRepresentativeUseCases representatives,
               DebtTitles debtTitles, TermModelResolver models, NegotiationMetrics metrics, CurrentActor currentActor,
               Clock clock) {
        this.renderer = renderer;
        this.fileStorage = fileStorage;
        this.creditors = creditors;
        this.debtors = debtors;
        this.termDocuments = termDocuments;
        this.representatives = representatives;
        this.debtTitles = debtTitles;
        this.models = models;
        this.metrics = metrics;
        this.currentActor = currentActor;
        this.clock = clock;
    }

    /**
     * Dados de um termo.
     *
     * @param proposalId       proposta (nula na prévia de uma condição do portal ainda não proposta)
     * @param representativeId representante da empresa devedora que aceita (nulo = sem representante)
     */
    record Subject(UUID creditorId, UUID debtorId, UUID proposalId, UUID replacedAgreementId, int policyVersion,
                   Evaluation evaluation, BreakRule breakRule, String channel, UUID representativeId) {
    }

    /** Como o termo é gerado. */
    enum Purpose {
        /** Termo aceito: documento conforme o modelo, guardado. */
        ACCEPTED,
        /** Prévia autenticada (operador, portal), não guardada: documento completo só ao devedor ou a quem tem a permissão. */
        PREVIEW,
        /** Prévia do link de leitura: documento sempre mascarado. */
        READING_LINK
    }

    /**
     * Documento completo, quando o modelo pede: no termo aceito (instrumento guardado) e na prévia do próprio devedor
     * (portal); na prévia de um usuário interno, só com {@code DEBTOR_SENSITIVE_VIEW} (os demais veem mascarado, como
     * no resto da plataforma); nunca no link de leitura. O resumo do termo usa sempre o mascarado, então a versão é a
     * mesma em qualquer caso.
     */
    private boolean fullDocumentAllowed(Purpose purpose) {
        return switch (purpose) {
            case ACCEPTED -> true;
            case READING_LINK -> false;
            case PREVIEW -> {
                Actor actor = currentActor.get();
                // lista fechada: o próprio devedor (portal) ou o usuário que já vê o dado sem máscara;
                // qualquer outro ator (assistente, integração) recebe o documento mascarado
                yield DebtorSelfScope.isDebtor(actor)
                        || (actor.isUser() && actor.permissions().contains(Permission.DEBTOR_SENSITIVE_VIEW));
            }
        };
    }

    /** Termo montado e o resumo do conteúdo. */
    record Prepared(TermDocument document, TermReference reference) {
    }

    Prepared prepare(Subject s, Purpose purpose) {
        Model model = models.effective(s.creditorId(), LocalDate.now(clock.withZone(TimeConfig.BUSINESS_ZONE)));
        CreditorUseCases.CreditorView creditor = creditors.get(s.creditorId());
        DebtorUseCases.DebtorView debtor = debtors.get(s.debtorId());
        Map<UUID, TitleView> titles = debtTitles.ofDebtor(s.debtorId(), s.creditorId());
        List<TermTitle> termTitles = s.evaluation().priced().titles().stream().map(t -> {
            TitleView title = titles.get(t.titleId());
            return new TermTitle(title == null ? t.titleId().toString() : title.externalId(),
                    title == null ? null : title.dueDate(), t.gross().total().amount());
        }).toList();
        String debtorDocument = debtor.maskedDocument();
        if (model.content().debtorDocument() == DebtorDocumentDisplay.FULL && fullDocumentAllowed(purpose)) {
            debtorDocument = termDocuments.fullDocument(s.debtorId(), s.proposalId()).orElse(debtor.maskedDocument());
        }
        var plan = s.evaluation().plan();
        TermLayout layout = new TermLayout(model.content(), model.label(), creditor.legalName(),
                formattedCnpj(creditor.document()), purpose != Purpose.ACCEPTED);
        TermDocument document = new TermDocument(s.proposalId(), s.replacedAgreementId(),
                creditor.tradeName() == null ? creditor.legalName() : creditor.tradeName(), debtor.name(),
                debtorDocument, termTitles, s.evaluation().priced().gross().total().amount(),
                s.evaluation().priced().discount().total().amount(), plan.negotiated().amount(),
                plan.financingInterest().amount(), plan.total().amount(),
                plan.schedule().stream().map(p -> new TermInstallment(p.number(), p.dueDate(), p.amount().amount())).toList(),
                breakRule(s.breakRule()), s.policyVersion(), s.channel(), Instant.now(clock),
                s.representativeId() == null ? null : representative(s.debtorId(), s.representativeId()), layout);
        return new Prepared(document, new TermReference(model.model(), model.templateId(), model.templateSha256(),
                TermModelResolver.LAYOUT_VERSION, digest(document, model, debtor.maskedDocument()), null));
    }

    /** Gera o PDF (prévia, sem guardar). */
    byte[] render(Prepared prepared) {
        Instant started = Instant.now(clock);
        byte[] pdf = renderer.render(prepared.document());
        metrics.termRendered(Duration.between(started, Instant.now(clock)));
        return pdf;
    }

    /** Gera e guarda o termo aceito. */
    StoredFile store(Prepared prepared) {
        byte[] pdf = render(prepared);
        StoredFile stored = fileStorage.store(FileCategory.AGREEMENT_TERM,
                "termo-acordo-" + prepared.document().proposalId() + ".pdf", "application/pdf",
                new ByteArrayInputStream(pdf), pdf.length);
        deleteOnRollback(stored.key());
        return stored;
    }

    /** Gera e guarda o PDF do link de leitura (documento mascarado), removido se a transação for desfeita. */
    StoredFile storeReading(Prepared prepared) {
        byte[] pdf = render(prepared);
        StoredFile stored = fileStorage.store(FileCategory.TERM_READING, "termo-acordo-leitura.pdf", "application/pdf",
                new ByteArrayInputStream(pdf), pdf.length);
        deleteOnRollback(stored.key());
        return stored;
    }

    static String breakRule(BreakRule breakRule) {
        return "O acordo é considerado quebrado quando " + breakRule.overdueInstallments()
                + " parcela(s) estiverem em atraso há mais de " + breakRule.toleranceDays()
                + " dia(s); nesse caso as parcelas restantes são canceladas e o saldo devedor volta a ser cobrado"
                + " pelas condições originais, abatidos os pagamentos efetuados.";
    }

    /**
     * Resumo canônico (formato v1, congelado) do que o devedor lê: sem proposta, canal, instante de emissão e com o
     * documento sempre na forma mascarada.
     */
    static String digest(TermDocument d, Model model, String maskedDocument) {
        StringBuilder sb = new StringBuilder("term-content-v1\n");
        line(sb, "model", model.model());
        line(sb, "templateSha256", model.templateSha256());
        line(sb, "layout", String.valueOf(TermModelResolver.LAYOUT_VERSION));
        line(sb, "replacedAgreement", d.replacedAgreementId() == null ? null : d.replacedAgreementId().toString());
        line(sb, "creditor", d.creditorName());
        line(sb, "creditorLegalName", d.layout().creditorLegalName());
        line(sb, "creditorCnpj", d.layout().creditorCnpj());
        line(sb, "debtor", d.debtorName());
        line(sb, "debtorDocument", maskedDocument);
        for (TermTitle t : d.titles()) {
            line(sb, "title", t.externalId() + "|" + t.dueDate() + "|" + plain(t.updatedAmount()));
        }
        line(sb, "updated", plain(d.updatedAmount()));
        line(sb, "discount", plain(d.discountAmount()));
        line(sb, "negotiated", plain(d.negotiatedAmount()));
        line(sb, "interest", plain(d.financingInterest()));
        line(sb, "total", plain(d.totalAmount()));
        for (TermInstallment i : d.schedule()) {
            line(sb, "installment", i.number() + "|" + i.dueDate() + "|" + plain(i.amount()));
        }
        line(sb, "breakRule", d.breakRule());
        line(sb, "policyVersion", String.valueOf(d.policyVersion()));
        if (d.representative() != null) {
            line(sb, "representative", d.representative().name() + "|" + d.representative().maskedDocument() + "|"
                    + d.representative().role());
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(sb.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void line(StringBuilder sb, String name, String value) {
        sb.append(name).append(':');
        if (value == null) {
            sb.append("-\n");
        } else {
            sb.append(value.length()).append(':').append(value).append('\n');
        }
    }

    private static String plain(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    private static String formattedCnpj(String document) {
        if (document == null || document.isBlank()) {
            return null;
        }
        try {
            return Document.parse(document).formatted();
        } catch (RuntimeException e) {
            return document;
        }
    }

    /** Representante da empresa (404 se não for da empresa do devedor da proposta). */
    private TermRepresentative representative(UUID debtorId, UUID representativeId) {
        CompanyRepresentativeUseCases.RepresentativeView r = representatives.get(debtorId, representativeId);
        String role = switch (r.role()) {
            case "MANAGING_PARTNER" -> "Sócio administrador";
            case "ATTORNEY_IN_FACT" -> "Procurador";
            default -> "Representante";
        };
        return new TermRepresentative(r.name(), r.maskedDocument(), role);
    }

    private void deleteOnRollback(String key) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    try {
                        fileStorage.delete(key);
                    } catch (RuntimeException e) {
                        LOG.atError().addKeyValue("storageKey", key).setCause(e)
                                .log("Termo gravado por transação desfeita não pôde ser removido");
                    }
                }
            }
        });
    }
}
