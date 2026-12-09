import { ApiError } from '../../../core/http/problem';
import { TermTemplateView } from './term-template.models';
import {
  contentOf,
  counterText,
  defaultVersion,
  insertVariable,
  isScheduled,
  periodText,
  publishAction,
  termTemplateError,
  unknownVariables,
} from './term-template.rules';

function view(over: Partial<TermTemplateView> = {}): TermTemplateView {
  return {
    id: 't-1',
    creditorId: 'c-1',
    version: 1,
    status: 'DRAFT',
    effectiveFrom: null,
    effectiveTo: null,
    effectiveNow: false,
    title: null,
    preamble: null,
    clauses: null,
    forum: null,
    signingCity: null,
    debtorDocument: 'MASKED',
    contentSha256: 'a'.repeat(64),
    draftedByMe: false,
    canPublish: true,
    publishedAt: null,
    legalReviewNote: null,
    retiredAt: null,
    createdAt: '2026-12-09T10:00:00Z',
    updatedAt: null,
    ...over,
  };
}

function error(over: Partial<ApiError>): ApiError {
  return { status: 422, code: null, detail: null, requestId: null, fieldErrors: [], ...over };
}

describe('publishAction (quatro olhos)', () => {
  it('oculta sem a permissão de publicar, mesmo para quem não redigiu', () => {
    expect(publishAction(view(), false)).toBe('hidden');
    expect(publishAction(view({ draftedByMe: true, canPublish: false }), false)).toBe('hidden');
  });

  it('desabilita (com o motivo) para quem tem a permissão mas redigiu ou alterou a versão', () => {
    expect(publishAction(view({ draftedByMe: true, canPublish: false }), true)).toBe('disabled');
  });

  it('habilita quando o servidor informa que a pessoa pode publicar', () => {
    expect(publishAction(view(), true)).toBe('enabled');
  });

  it('oculta para versão já publicada ou aposentada e quando o servidor nega por outro motivo', () => {
    expect(publishAction(view({ status: 'PUBLISHED', canPublish: false }), true)).toBe('hidden');
    expect(publishAction(view({ status: 'RETIRED', canPublish: false }), true)).toBe('hidden');
    expect(publishAction(view({ canPublish: false }), true)).toBe('hidden');
    expect(publishAction(null, true)).toBe('hidden');
  });
});

describe('termTemplateError', () => {
  it('texto inválido: aponta o campo e o motivo informados em details', () => {
    const p = termTemplateError(error({ code: 'term_template.text_too_long', detail: 'Cláusulas adicionais: até 10000 caracteres', details: { field: 'clauses', reason: 'até 10000 caracteres' } }));
    expect(p).toEqual({ field: 'clauses', message: 'Até 10000 caracteres' });
    expect(termTemplateError(error({ code: 'term_template.text_line_break', detail: 'Cidade de assinatura: escreva numa linha só', details: { field: 'signingCity', reason: 'escreva numa linha só' } })).field).toBe('signingCity');
    expect(termTemplateError(error({ code: 'term_template.text_reserved', detail: 'Texto de abertura: não repita os títulos', details: { field: 'preamble', reason: 'não repita os títulos' } })).field).toBe('preamble');
    expect(termTemplateError(error({ code: 'term_template.text_syntax', detail: 'Foro: escreva os campos como {{nome_do_campo}}', details: { field: 'forum', reason: 'escreva os campos como {{nome_do_campo}}' } })).field).toBe('forum');
    expect(termTemplateError(error({ code: 'term_template.text_character', detail: 'Título: o caractere "€" não pode', details: { field: 'title', reason: 'o caractere "€" não pode' } })).field).toBe('title');
  });

  it('sem detalhe do servidor, usa a mensagem do motivo e nunca mostra o código', () => {
    for (const reason of ['too_long', 'too_many_lines', 'reserved', 'line_break', 'character', 'variable_not_allowed', 'variable_unknown', 'syntax', 'personal_data']) {
      const p = termTemplateError(error({ code: `term_template.text_${reason}` }));
      expect(p.field).toBeNull();
      expect(p.message).not.toContain('term_template');
      expect(p.message.length).toBeGreaterThan(10);
    }
  });

  it('descarta detalhe que traga o código interno', () => {
    const p = termTemplateError(error({ code: 'term_template.text_syntax', detail: 'term_template.text_syntax' }));
    expect(p.message).not.toContain('term_template');
  });

  it('demais recusas com mensagem clara (texto mudou desde a revisão, autopublicação, rascunho existente)', () => {
    expect(termTemplateError(error({ status: 409, code: 'term_template.changed_since_review', detail: 'x' })).message).toMatch(/mudou depois/);
    expect(termTemplateError(error({ code: 'term_template.self_publish' })).message).toMatch(/outra pessoa do jurídico/);
    expect(termTemplateError(error({ status: 409, code: 'term_template.draft_exists' })).message).toMatch(/já tem um rascunho/);
    expect(termTemplateError(error({ code: 'term_template.effective_to_retroactive' })).message).toMatch(/antes de ontem/);
  });

  it('tamanho recusado pelo Bean Validation aponta o campo', () => {
    const p = termTemplateError(error({ status: 400, fieldErrors: [{ field: 'preamble', message: 'size must be between 0 and 6000' }] }));
    expect(p).toEqual({ field: 'preamble', message: 'Até 4.000 caracteres.' });
  });

  it('erro genérico segue a mensagem padrão (permissão, servidor)', () => {
    expect(termTemplateError(error({ status: 403 })).message).toMatch(/permissão/);
    expect(termTemplateError(error({ status: 500, requestId: 'r-1' })).message).toContain('r-1');
  });
});

describe('versões', () => {
  const draft = view({ id: 'd', version: 3 });
  const effective = view({ id: 'e', version: 2, status: 'PUBLISHED', effectiveFrom: '2026-12-01', effectiveNow: true, canPublish: false });
  const old = view({ id: 'o', version: 1, status: 'RETIRED', effectiveFrom: '2026-11-01', effectiveTo: '2026-11-30', canPublish: false });

  it('abre a versão pedida; senão o rascunho, a vigente ou a mais recente', () => {
    expect(defaultVersion([draft, effective, old], 'o')?.id).toBe('o');
    expect(defaultVersion([draft, effective, old], null)?.id).toBe('d');
    expect(defaultVersion([effective, old], 'desconhecida')?.id).toBe('e');
    expect(defaultVersion([old], null)?.id).toBe('o');
    expect(defaultVersion([], null)).toBeNull();
  });

  it('agendada é publicada com início depois de hoje', () => {
    expect(isScheduled(view({ status: 'PUBLISHED', effectiveFrom: '2026-12-20' }), '2026-12-09')).toBe(true);
    expect(isScheduled(view({ status: 'PUBLISHED', effectiveFrom: '2026-12-09' }), '2026-12-09')).toBe(false);
    expect(isScheduled(view({ effectiveFrom: '2026-12-20' }), '2026-12-09')).toBe(false);
  });

  it('período legível', () => {
    expect(periodText({ effectiveFrom: null, effectiveTo: null })).toBe('não publicada');
    expect(periodText({ effectiveFrom: '2026-12-01', effectiveTo: null })).toBe('desde 01/12/2026');
    expect(periodText({ effectiveFrom: '2026-11-01', effectiveTo: '2026-11-30' })).toBe('01/11/2026 a 30/11/2026');
    expect(periodText({ effectiveFrom: '2026-12-20', effectiveTo: '2026-12-19' })).toMatch(/sem vigência/);
  });
});

describe('editor', () => {
  it('insere o campo no cursor, substituindo a seleção', () => {
    expect(insertVariable('Credor: .', 8, 8, 'credor_nome')).toEqual({ text: 'Credor: {{credor_nome}}.', caret: 23 });
    expect(insertVariable('abc XYZ', 4, 7, 'cidade')).toEqual({ text: 'abc {{cidade}}', caret: 14 });
    expect(insertVariable('', 5, 9, 'desconhecido').text).toBe('{{desconhecido}}');
  });

  it('aponta campos inexistentes antes de salvar', () => {
    expect(unknownVariables('{{credor_nome}} e {{ devedor_nome }} e {{foo}} e {{foo}}', ['credor_nome', 'devedor_nome'])).toEqual(['foo']);
    expect(unknownVariables('sem campos', ['credor_nome'])).toEqual([]);
  });

  it('conteúdo enviado: texto vazio vira nulo e o documento só é completo quando escolhido', () => {
    const c = contentOf({ title: '  ', preamble: 'Abertura', clauses: '', forum: 'Foro', signingCity: 'São Paulo', debtorDocument: 'x' });
    expect(c).toEqual({ title: null, preamble: 'Abertura', clauses: null, forum: 'Foro', signingCity: 'São Paulo', debtorDocument: 'MASKED' });
    expect(contentOf({ title: '', preamble: '', clauses: '', forum: '', signingCity: '', debtorDocument: 'FULL' }).debtorDocument).toBe('FULL');
  });

  it('contador com separador de milhar', () => {
    expect(counterText('abc', 10000)).toBe('3 / 10.000');
  });
});
