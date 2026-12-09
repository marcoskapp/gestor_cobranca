import { ApiError, userMessage } from '../../../core/http/problem';
import { TermTemplateContent, TermTemplateView, TermVersionRef } from './term-template.models';

/** Campos de texto do modelo. */
export type TermTextField = 'title' | 'preamble' | 'clauses' | 'forum' | 'signingCity';

/** Limites do domínio (`TermTemplateContent`) e se o campo aceita várias linhas e os campos `{{...}}`. */
export const TERM_TEXT_FIELDS: Readonly<Record<TermTextField, { label: string; max: number; multiline: boolean; variables: boolean }>> = {
  title: { label: 'Título', max: 120, multiline: false, variables: false },
  preamble: { label: 'Abertura', max: 4000, multiline: true, variables: true },
  clauses: { label: 'Cláusulas adicionais', max: 10000, multiline: true, variables: true },
  forum: { label: 'Foro', max: 600, multiline: true, variables: true },
  signingCity: { label: 'Cidade de assinatura', max: 80, multiline: false, variables: false },
};

/** Nota da revisão jurídica (`PublishRequest.reviewNote`). */
export const REVIEW_NOTE_MAX = 500;

/** Título usado quando o modelo não define um (`TermTemplateContent.DEFAULT_TITLE`). */
export const DEFAULT_TERM_TITLE = 'TERMO DE ACORDO E CONFISSÃO DE DÍVIDA';

/** Motivo do botão desabilitado (quatro olhos), exibido pelo `app-disabled-action`. */
export const SELF_PUBLISH_REASON = 'Quem redigiu ou alterou esta versão não pode publicá-la; peça a outra pessoa do jurídico';

/**
 * Como a tela mostra "Publicar" para a versão exibida:
 * - `hidden`: não é rascunho, ou a pessoa não tem a permissão de publicar (menus sem permissão ficam ocultos);
 * - `disabled`: tem a permissão, mas redigiu ou alterou a versão (quatro olhos; o servidor recusa também);
 * - `enabled`: o servidor informa que a pessoa pode publicar.
 */
export function publishAction(view: TermTemplateView | null | undefined, hasPublishPermission: boolean): 'hidden' | 'disabled' | 'enabled' {
  if (!view || view.status !== 'DRAFT' || !hasPublishPermission) {
    return 'hidden';
  }
  if (view.draftedByMe) {
    return 'disabled';
  }
  return view.canPublish ? 'enabled' : 'hidden';
}

/** Versão exibida ao abrir o credor: a pedida na URL; senão o rascunho, a vigente ou a mais recente. */
export function defaultVersion(versions: readonly TermTemplateView[], requested: string | null): TermTemplateView | null {
  return (
    versions.find((v) => v.id === requested) ??
    versions.find((v) => v.status === 'DRAFT') ??
    versions.find((v) => v.effectiveNow) ??
    versions[0] ??
    null
  );
}

/** Publicada com início depois de hoje ("yyyy-MM-dd"). */
export function isScheduled(view: Pick<TermTemplateView, 'status' | 'effectiveFrom'>, today: string): boolean {
  return view.status === 'PUBLISHED' && !!view.effectiveFrom && view.effectiveFrom > today;
}

/** Período de vigência legível ("01/12/2026 a em aberto" → "desde 01/12/2026"). */
export function periodText(ref: Pick<TermVersionRef, 'effectiveFrom' | 'effectiveTo'>): string {
  if (!ref.effectiveFrom) {
    return 'não publicada';
  }
  const from = brDate(ref.effectiveFrom);
  if (!ref.effectiveTo) {
    return `desde ${from}`;
  }
  if (ref.effectiveTo < ref.effectiveFrom) {
    return 'sem vigência (substituída antes de começar)';
  }
  return `${from} a ${brDate(ref.effectiveTo)}`;
}

function brDate(iso: string): string {
  return iso.split('-').reverse().join('/');
}

/** Conteúdo enviado ao servidor: textos vazios viram nulo (o servidor normaliza o resto). */
export function contentOf(form: Record<TermTextField, string> & { debtorDocument: string }): TermTemplateContent {
  const text = (v: string) => (v.trim() ? v : null);
  return {
    title: text(form.title),
    preamble: text(form.preamble),
    clauses: text(form.clauses),
    forum: text(form.forum),
    signingCity: text(form.signingCity),
    debtorDocument: form.debtorDocument === 'FULL' ? 'FULL' : 'MASKED',
  };
}

/** Insere `{{key}}` na posição do cursor (substitui a seleção) e devolve o texto e a nova posição do cursor. */
export function insertVariable(text: string, start: number, end: number, key: string): { text: string; caret: number } {
  const token = `{{${key}}}`;
  const from = Math.max(0, Math.min(start, text.length));
  const to = Math.max(from, Math.min(end, text.length));
  return { text: text.slice(0, from) + token + text.slice(to), caret: from + token.length };
}

const PLACEHOLDER = /\{\{\s*([A-Za-z0-9_.]+)\s*}}/g;

/** Campos `{{...}}` do texto que não estão na lista (aviso antes de salvar; o servidor também confere). */
export function unknownVariables(text: string, known: readonly string[]): string[] {
  const found = new Set<string>();
  for (const m of text.matchAll(PLACEHOLDER)) {
    if (!known.includes(m[1])) {
      found.add(m[1]);
    }
  }
  return [...found];
}

/** Contador do campo ("12 / 4.000"). */
export function counterText(text: string, max: number): string {
  const fmt = new Intl.NumberFormat('pt-BR');
  return `${fmt.format(text.length)} / ${fmt.format(max)}`;
}

/** Recusa traduzida para a tela: campo a destacar (se houver) e mensagem sem códigos internos. */
export interface TermTemplateProblem {
  field: TermTextField | null;
  message: string;
}

/** Mensagens das recusas de texto (`TermText`, código `term_template.text_*`) quando o servidor não manda detalhe. */
const TEXT_MESSAGES: Record<string, string> = {
  too_long: 'O texto passou do tamanho permitido. Encurte-o.',
  too_many_lines: 'O texto tem linhas demais (até 120). Junte parágrafos curtos.',
  reserved:
    'Não repita os títulos das seções geradas pela plataforma (débitos, condições, pagamentos, quebra, declaração) nem o aviso de prévia.',
  line_break: 'Escreva numa linha só.',
  character: 'Há um caractere que não pode ser impresso no termo. Troque-o ou apague-o.',
  variable_not_allowed: 'Este campo não aceita campos {{...}}.',
  variable_unknown: 'Há um campo {{...}} que não existe. Use um dos campos da lista.',
  syntax: 'Escreva os campos como {{nome_do_campo}}, sem outros símbolos de chave.',
  personal_data:
    'O texto fixo não pode ter CPF, CNPJ, e-mail, telefone, site, chave Pix ou número de conta. Para os dados das partes, use os campos (ex.: {{credor_cnpj}}).',
};

/** Demais recusas do modelo (`term_template.*`). */
const OTHER_MESSAGES: Record<string, string> = {
  changed_since_review: 'O texto desta versão mudou depois que você a abriu. A versão foi recarregada: confira o texto e publique de novo.',
  self_publish: `${SELF_PUBLISH_REASON}.`,
  draft_exists: 'Este credor já tem um rascunho do modelo: continue a edição dele ou descarte-o.',
  not_draft: 'Versão publicada não muda: crie uma nova versão.',
  not_published: 'Só uma versão publicada pode ser aposentada.',
  review_note_required: `Registre a revisão jurídica (quem revisou e quando), em até ${REVIEW_NOTE_MAX} caracteres.`,
  effective_from_required: 'Informe o início da vigência.',
  effective_from_retroactive: 'A vigência não pode começar no passado: termos já aceitos usaram a versão da época.',
  effective_to_required: 'Informe o fim da vigência.',
  effective_to_retroactive: 'A vigência não pode terminar antes de ontem.',
  effective_to_invalid: 'O fim da vigência não pode ser anterior ao início.',
  debtor_document_invalid: 'Escolha como o documento do devedor aparece no termo.',
  publisher_must_be_user: 'Somente pessoas publicam o modelo.',
  author_must_be_user: 'Somente pessoas redigem o modelo.',
};

const PREFIX = 'term_template.';

/**
 * Traduz a recusa do servidor. Texto inválido (`term_template.text_*`): o campo e o motivo vêm em `details`
 * (`field`, `reason`) e a mensagem aparece junto do campo; sem eles, usa o detalhe ou a mensagem do motivo. Erros de tamanho do
 * Bean Validation (400 com `errors[].field`) também apontam o campo. O código nunca aparece para o usuário.
 */
export function termTemplateError(error: ApiError): TermTemplateProblem {
  const code = error.code?.startsWith(PREFIX) ? error.code.slice(PREFIX.length) : null;
  if (code?.startsWith('text_')) {
    const reason = code.slice('text_'.length);
    const field = error.details?.['field'];
    const why = error.details?.['reason'];
    if (typeof field === 'string' && field in TERM_TEXT_FIELDS && typeof why === 'string' && why.trim()) {
      return { field: field as TermTextField, message: capitalize(why.trim()) };
    }
    return { field: null, message: cleanDetail(error.detail) ?? TEXT_MESSAGES[reason] ?? 'O texto do modelo não pôde ser salvo. Revise os campos.' };
  }
  if (code && OTHER_MESSAGES[code]) {
    return { field: null, message: OTHER_MESSAGES[code] };
  }
  if (error.status === 400 && error.fieldErrors.length) {
    const fe = error.fieldErrors[0];
    const name = fe.field.split('.').pop() as TermTextField;
    if (name in TERM_TEXT_FIELDS) {
      return { field: name, message: `Até ${new Intl.NumberFormat('pt-BR').format(TERM_TEXT_FIELDS[name].max)} caracteres.` };
    }
  }
  return { field: null, message: userMessage({ ...error, detail: cleanDetail(error.detail) }) };
}

/** Detalhe do servidor sem códigos internos (descarta o texto se trouxer um). */
function cleanDetail(detail: string | null): string | null {
  const text = detail?.trim();
  return text && !text.includes(PREFIX) ? text : null;
}

function capitalize(text: string): string {
  return text ? text.charAt(0).toUpperCase() + text.slice(1) : text;
}
