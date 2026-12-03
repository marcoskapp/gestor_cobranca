package br.com.gestorcobranca.debt.domain.model;

/**
 * Fonte pública consultada pelo operador (lista fechada, docs/negocio/qualificacao-devedor-pj.md §5). Rede social só a
 * página da empresa ({@link #COMPANY_SOCIAL_PAGE}), nunca perfil de pessoa (decisão 1760).
 */
public enum VerificationSource {
    RECEITA_FEDERAL, COMMERCIAL_REGISTRY, GOOGLE_BUSINESS_PROFILE, COMPANY_WEBSITE, COMPANY_SOCIAL_PAGE, RECLAME_AQUI
}
