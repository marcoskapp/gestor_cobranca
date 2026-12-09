package br.com.gestorcobranca.negotiation.domain.model.term;

import br.com.gestorcobranca.shared.domain.ConflictException;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Versão do modelo do termo de acordo de um credor. Como a política: uma linha do tempo de versões por credor,
 * um rascunho por vez, versão publicada imutável (reforçado por gatilho) com vigência por dia que só pode ser
 * encurtada, nunca retroativa. Sem versão vigente, vale o modelo padrão da plataforma.
 * <p>
 * Quatro olhos: todos que editaram o rascunho ficam em {@code draftedBy} e nenhum deles publica (nem o
 * administrador). A publicação exige a nota da revisão jurídica e o SHA-256 do texto que o revisor conferiu.
 */
@Entity
@Table(name = "agreement_term_template", schema = "negotiation")
public class AgreementTermTemplate extends TenantScopedEntity {

    public static final int REVIEW_NOTE_MAX = 500;

    @Column(name = "creditor_id", nullable = false, updatable = false)
    private UUID creditorId;

    @Column(name = "template_version", nullable = false, updatable = false)
    private int templateVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private TermTemplateStatus status;

    @Column(name = "effective_from")
    private LocalDate effectiveFrom;

    @Column(name = "effective_to")
    private LocalDate effectiveTo;

    @Column(name = "title", length = TermTemplateContent.TITLE_MAX)
    private String title;

    @Column(name = "preamble", length = TermTemplateContent.PREAMBLE_MAX)
    private String preamble;

    @Column(name = "clauses", length = TermTemplateContent.CLAUSES_MAX)
    private String clauses;

    @Column(name = "forum", length = TermTemplateContent.FORUM_MAX)
    private String forum;

    @Column(name = "signing_city", length = TermTemplateContent.CITY_MAX)
    private String signingCity;

    @Enumerated(EnumType.STRING)
    @Column(name = "debtor_document", nullable = false, length = 10)
    private DebtorDocumentDisplay debtorDocument;

    @Column(name = "content_sha256", nullable = false, length = 64)
    private String contentSha256;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "drafted_by", nullable = false)
    private UUID[] draftedBy;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "published_by")
    private UUID publishedBy;

    @Column(name = "legal_review_note", length = REVIEW_NOTE_MAX)
    private String legalReviewNote;

    @Column(name = "retired_at")
    private Instant retiredAt;

    @Column(name = "retired_by")
    private UUID retiredBy;

    protected AgreementTermTemplate() {
    }

    /** Novo rascunho (primeira versão do credor ou nova versão copiada de outra). */
    public AgreementTermTemplate(UUID creditorId, int templateVersion, TermTemplateContent content, UUID author) {
        Guard.require(creditorId != null, "term_template.creditor_required", "Credor obrigatório");
        Guard.require(templateVersion > 0, "term_template.version_invalid", "Versão inválida");
        Guard.require(author != null, "term_template.author_required", "Autor obrigatório");
        this.creditorId = creditorId;
        this.templateVersion = templateVersion;
        this.status = TermTemplateStatus.DRAFT;
        this.draftedBy = new UUID[0];
        edit(content, author);
    }

    /** Altera o texto do rascunho; quem edita passa a redator (não poderá publicar esta versão). */
    public void edit(TermTemplateContent content, UUID author) {
        requireDraft();
        Guard.require(content != null, "term_template.content_required", "Conteúdo obrigatório");
        Guard.require(author != null, "term_template.author_required", "Autor obrigatório");
        this.title = content.title();
        this.preamble = content.preamble();
        this.clauses = content.clauses();
        this.forum = content.forum();
        this.signingCity = content.signingCity();
        this.debtorDocument = content.debtorDocument();
        this.contentSha256 = content.sha256();
        Set<UUID> authors = new LinkedHashSet<>(Arrays.asList(draftedBy));
        authors.add(author);
        this.draftedBy = authors.toArray(UUID[]::new);
    }

    /**
     * Publica a versão a partir de {@code effectiveFrom} (hoje ou futuro).
     *
     * @param reviewedSha256 SHA-256 do texto que o revisor conferiu (mudou desde então → 409)
     * @param reviewNote     registro da revisão jurídica (obrigatório)
     */
    public void publish(LocalDate effectiveFrom, LocalDate today, String reviewedSha256, String reviewNote,
                        UUID publisher, Instant now) {
        requireDraft();
        Guard.require(publisher != null, "term_template.publisher_required", "Quem publica é obrigatório");
        Guard.require(!draftedBy().contains(publisher), "term_template.self_publish",
                "Quem redigiu ou alterou esta versão não pode publicá-la: peça a outra pessoa com permissão de publicar");
        if (reviewedSha256 == null || !reviewedSha256.equals(contentSha256)) {
            throw new ConflictException("term_template.changed_since_review",
                    "O rascunho mudou depois que você o abriu. Recarregue, confira o texto e publique de novo");
        }
        String note = reviewNote == null ? null : reviewNote.strip();
        Guard.require(note != null && !note.isEmpty() && note.length() <= REVIEW_NOTE_MAX,
                "term_template.review_note_required",
                "Registre a revisão jurídica (quem revisou e quando), até " + REVIEW_NOTE_MAX + " caracteres");
        Guard.require(effectiveFrom != null, "term_template.effective_from_required", "Informe o início de vigência");
        Guard.require(!effectiveFrom.isBefore(today), "term_template.effective_from_retroactive",
                "A vigência não pode começar no passado: termos já aceitos usaram a versão da época");
        this.status = TermTemplateStatus.PUBLISHED;
        this.effectiveFrom = effectiveFrom;
        this.effectiveTo = null;
        this.publishedAt = now;
        this.publishedBy = publisher;
        this.legalReviewNote = note;
    }

    /**
     * Encerra a vigência porque outra versão passa a valer em {@code nextStart}; versão agendada que ainda não
     * começou fica sem vigência.
     *
     * @return true se a vigência mudou
     */
    public boolean supersede(LocalDate nextStart) {
        Guard.requireState(status != TermTemplateStatus.DRAFT, "term_template.not_published", "Versão não publicada");
        LocalDate end = nextStart.isAfter(effectiveFrom) ? nextStart.minusDays(1) : effectiveFrom.minusDays(1);
        if (effectiveTo == null || effectiveTo.isAfter(end)) {
            this.effectiveTo = end;
            return true;
        }
        return false;
    }

    /** Aposenta a versão com vigência até {@code effectiveTo}; "ontem" volta ao padrão da plataforma na hora. */
    public void retire(LocalDate effectiveTo, LocalDate today, UUID actorId, Instant now) {
        Guard.requireState(status == TermTemplateStatus.PUBLISHED, "term_template.not_published",
                "Somente versão publicada pode ser aposentada");
        Guard.require(effectiveTo != null, "term_template.effective_to_required", "Informe o fim de vigência");
        Guard.require(!effectiveTo.isBefore(today.minusDays(1)), "term_template.effective_to_retroactive",
                "A vigência não pode terminar antes de ontem");
        Guard.require(!effectiveTo.isBefore(effectiveFrom.minusDays(1)), "term_template.effective_to_invalid",
                "Fim de vigência anterior ao início");
        if (this.effectiveTo == null || effectiveTo.isBefore(this.effectiveTo)) {
            this.effectiveTo = effectiveTo;
        }
        this.status = TermTemplateStatus.RETIRED;
        this.retiredAt = now;
        this.retiredBy = actorId;
    }

    public boolean isEffectiveOn(LocalDate date) {
        return status != TermTemplateStatus.DRAFT && effectiveFrom != null && !date.isBefore(effectiveFrom)
                && (effectiveTo == null || !date.isAfter(effectiveTo));
    }

    public TermTemplateContent content() {
        return new TermTemplateContent(title, preamble, clauses, forum, signingCity, debtorDocument);
    }

    private void requireDraft() {
        Guard.requireState(status == null || status == TermTemplateStatus.DRAFT, "term_template.not_draft",
                "Versão publicada não muda: crie uma nova versão");
    }

    public UUID getCreditorId() {
        return creditorId;
    }

    public int getTemplateVersion() {
        return templateVersion;
    }

    public TermTemplateStatus getStatus() {
        return status;
    }

    public LocalDate getEffectiveFrom() {
        return effectiveFrom;
    }

    public LocalDate getEffectiveTo() {
        return effectiveTo;
    }

    public String getContentSha256() {
        return contentSha256;
    }

    public List<UUID> draftedBy() {
        return List.of(draftedBy);
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public UUID getPublishedBy() {
        return publishedBy;
    }

    public String getLegalReviewNote() {
        return legalReviewNote;
    }

    public Instant getRetiredAt() {
        return retiredAt;
    }

    public UUID getRetiredBy() {
        return retiredBy;
    }
}
