/** Modelo do termo de acordo por credor (`/negotiation/term-templates`, `AgreementTermTemplateUseCases`). */

export type TermTemplateStatus = 'DRAFT' | 'PUBLISHED' | 'RETIRED';

/** CPF/CNPJ do devedor no termo: mascarado (padrão) ou completo. */
export type DebtorDocumentDisplay = 'MASKED' | 'FULL';

/** Texto que o credor define no termo (as seções 1 a 5 continuam geradas pela plataforma). */
export interface TermTemplateContent {
  title: string | null;
  preamble: string | null;
  clauses: string | null;
  forum: string | null;
  signingCity: string | null;
  debtorDocument: DebtorDocumentDisplay;
}

export interface TermTemplateView extends TermTemplateContent {
  id: string;
  creditorId: string;
  version: number;
  status: TermTemplateStatus;
  /** "yyyy-MM-dd" */
  effectiveFrom: string | null;
  effectiveTo: string | null;
  /** Versão vigente hoje. */
  effectiveNow: boolean;
  /** SHA-256 do texto; a publicação envia o da versão que a pessoa revisou. */
  contentSha256: string;
  /** A pessoa redigiu ou alterou esta versão (quatro olhos: não pode publicá-la). */
  draftedByMe: boolean;
  /** A pessoa pode publicar esta versão (rascunho, permissão, escopo e não redigiu). */
  canPublish: boolean;
  publishedAt: string | null;
  legalReviewNote: string | null;
  retiredAt: string | null;
  createdAt: string;
  updatedAt: string | null;
}

export interface TermVersionRef {
  id: string;
  version: number;
  effectiveFrom: string | null;
  effectiveTo: string | null;
}

/** Situação do modelo de um credor com alguma versão (os demais usam o padrão da plataforma). */
export interface CreditorTermTemplateSummary {
  creditorId: string;
  /** Vigente hoje (nula = padrão da plataforma). */
  effective: TermVersionRef | null;
  /** Próxima publicada com início futuro. */
  scheduled: TermVersionRef | null;
  draft: TermVersionRef | null;
}

/** Campo que o texto pode usar, escrito `{{key}}`. */
export interface TermVariableView {
  key: string;
  description: string;
}

export interface PublishTermTemplateRequest {
  effectiveFrom: string;
  reviewedSha256: string;
  reviewNote: string;
}
