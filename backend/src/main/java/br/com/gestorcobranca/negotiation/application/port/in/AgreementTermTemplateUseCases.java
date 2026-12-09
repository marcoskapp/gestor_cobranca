package br.com.gestorcobranca.negotiation.application.port.in;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Modelo do termo de acordo por credor: rascunho, prévia com dados fictícios, publicação com revisão jurídica e
 * quatro olhos (quem redigiu não publica), aposentadoria. Sem versão vigente, o termo usa o padrão da plataforma.
 * Consultar exige {@code AGREEMENT_TERM_TEMPLATE_MANAGE} ou {@code AGREEMENT_TERM_TEMPLATE_PUBLISH}; redigir, a
 * primeira; publicar e aposentar, a segunda. Tudo no escopo de credores do ator.
 */
public interface AgreementTermTemplateUseCases {

    /** Primeiro rascunho do credor (sem versões) ou, havendo versão, um rascunho com o texto informado. */
    TemplateView createDraft(UUID creditorId, ContentInput content);

    /** Nova versão em rascunho copiando o texto de uma versão existente. */
    TemplateView newVersion(UUID templateId);

    TemplateView updateDraft(UUID templateId, ContentInput content);

    void discardDraft(UUID templateId);

    TemplateView publish(UUID templateId, PublishCommand command);

    TemplateView retire(UUID templateId, LocalDate effectiveTo);

    TemplateView get(UUID templateId);

    /** Versões do credor, da mais recente para a mais antiga. */
    List<TemplateView> versions(UUID creditorId);

    /** Situação do modelo de cada credor do escopo que tem alguma versão (os demais usam o padrão). */
    List<CreditorTemplateSummary> summary();

    /** Prévia em PDF com dados fictícios (versão em qualquer situação). */
    PreviewFile preview(UUID templateId);

    /** Prévia em PDF do modelo padrão da plataforma, com dados fictícios. */
    PreviewFile previewPlatformDefault(UUID creditorId);

    /** Campos que o texto pode usar. */
    List<VariableView> variables();

    /**
     * @param debtorDocument MASKED (padrão) ou FULL
     */
    record ContentInput(String title, String preamble, String clauses, String forum, String signingCity,
                        String debtorDocument) {
    }

    /**
     * @param reviewedSha256 SHA-256 do texto que o revisor conferiu ({@link TemplateView#contentSha256()})
     * @param reviewNote     registro da revisão jurídica
     */
    record PublishCommand(LocalDate effectiveFrom, String reviewedSha256, String reviewNote) {
    }

    /**
     * @param status            DRAFT, PUBLISHED ou RETIRED
     * @param effectiveNow      é a versão vigente hoje
     * @param draftedByMe       o usuário corrente redigiu ou alterou esta versão (não pode publicá-la)
     * @param canPublish        o usuário corrente pode publicar esta versão
     */
    record TemplateView(UUID id, UUID creditorId, int version, String status, LocalDate effectiveFrom,
                        LocalDate effectiveTo, boolean effectiveNow, String title, String preamble, String clauses,
                        String forum, String signingCity, String debtorDocument, String contentSha256,
                        boolean draftedByMe, boolean canPublish, Instant publishedAt, String legalReviewNote,
                        Instant retiredAt, Instant createdAt, Instant updatedAt) {
    }

    /**
     * @param effective versão vigente hoje (nula = padrão da plataforma)
     * @param scheduled próxima versão publicada com início futuro (nula se não houver)
     * @param draft     rascunho em edição (nulo se não houver)
     */
    record CreditorTemplateSummary(UUID creditorId, VersionRef effective, VersionRef scheduled, VersionRef draft) {
    }

    record VersionRef(UUID id, int version, LocalDate effectiveFrom, LocalDate effectiveTo) {
    }

    record VariableView(String key, String description) {
    }

    record PreviewFile(String fileName, byte[] content) {

        @Override
        public String toString() {
            return "PreviewFile[fileName=" + fileName + ", size=" + content.length + "]";
        }
    }
}
