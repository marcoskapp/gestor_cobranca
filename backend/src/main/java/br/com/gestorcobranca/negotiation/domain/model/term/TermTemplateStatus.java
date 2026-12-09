package br.com.gestorcobranca.negotiation.domain.model.term;

/** Situação de uma versão do modelo de termo: rascunho editável, publicada (imutável) ou aposentada. */
public enum TermTemplateStatus {
    DRAFT,
    PUBLISHED,
    RETIRED
}
