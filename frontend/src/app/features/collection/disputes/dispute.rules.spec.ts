import { countActiveFilters } from '../../../shared/data/filter-count';
import { convertToParamMap } from '@angular/router';
import { readUrlValues, urlParamsOf } from '../../../shared/data/url-state';
import {
  DISPUTE_FORM_DEFAULTS,
  DISPUTE_URL_CODECS,
  adjustmentShortcut,
  canAwaitReturn,
  canDecideReturnReport,
  canWorkDispute,
  cancellationCodeFor,
  disputeActions,
  dueTone,
  nearestDue,
  protocolOf,
  returnDueSuggestion,
  returnReportText,
  suggestedAdjustment,
  toDisputeFilter,
  unresolvedPlaceholders,
} from './dispute.rules';

describe('regras de tela das contestações', () => {
  const base = { internalDueDate: '2026-11-10', responseDueDate: '2026-11-15', overdue: false, status: 'OPEN' as const };

  it('ações pela situação', () => {
    expect(disputeActions('OPEN')).toEqual(['review', 'resolve', 'withdraw']);
    expect(disputeActions('UNDER_REVIEW')).toEqual(['resolve', 'withdraw']);
    expect(disputeActions('RESOLVED')).toEqual([]);
  });

  it('ajuste sugerido pelo tipo e resultado (espelha o servidor)', () => {
    expect(suggestedAdjustment('ALREADY_PAID', 'UPHELD')).toBe('SETTLE_BY_PAYMENT');
    expect(suggestedAdjustment('WRONG_AMOUNT', 'PARTIALLY_UPHELD')).toBe('ADJUST_AMOUNT');
    expect(suggestedAdjustment('FRAUD', 'UPHELD')).toBe('CANCEL_TITLES');
    expect(suggestedAdjustment('FRAUD', 'PARTIALLY_UPHELD')).toBe('ADJUST_AMOUNT');
    expect(suggestedAdjustment('FRAUD', 'REJECTED')).toBeNull();
    expect(suggestedAdjustment('OTHER', '')).toBeNull();
  });

  it('prazo mais próximo e destaque', () => {
    expect(nearestDue(base)).toBe('2026-11-10');
    expect(dueTone(base, '2026-11-01')).toBe('ok');
    expect(dueTone(base, '2026-11-09')).toBe('soon');
    expect(dueTone(base, '2026-11-11')).toBe('late');
    expect(dueTone({ ...base, overdue: true }, '2026-11-01')).toBe('late');
    expect(dueTone({ ...base, status: 'RESOLVED' }, '2026-11-20')).toBe('ok');
  });

  it('quem trabalha a contestação', () => {
    expect(canWorkDispute({ assigneeId: 'u1' }, 'u2', true, false)).toBe(true);
    expect(canWorkDispute({ assigneeId: 'u1' }, 'u1', false, true)).toBe(true);
    expect(canWorkDispute({ assigneeId: null }, 'u2', false, true)).toBe(true);
    expect(canWorkDispute({ assigneeId: 'u1' }, 'u2', false, true)).toBe(false);
    expect(canWorkDispute({ assigneeId: null }, 'u2', false, false)).toBe(false);
  });

  it('filtros da tela e da URL', () => {
    expect(toDisputeFilter({ creditor: ['c-1'], status: 'PENDING', overdue: true })).toEqual({ creditorId: 'c-1', status: 'OPEN,UNDER_REVIEW', overdue: true });
    expect(
      toDisputeFilter({ creditor: [], status: '', type: 'FRAUD', assignee: 'none', due: 'week', awaiting: true, noticePending: false, adjustmentPending: true }, '2026-11-05'),
    ).toEqual({ creditorId: null, status: null, overdue: null, type: 'FRAUD', unassigned: true, dueUntil: '2026-11-12', awaitingCreditor: true, adjustmentPending: true });
    expect(toDisputeFilter({ creditor: [], status: 'PENDING', assignee: 'supervision' }).supervision).toBe(true);
    expect(toDisputeFilter({ creditor: [], status: 'PENDING', assignee: 'me' }).assignee).toBe('me');
    expect(toDisputeFilter({ creditor: [], status: '', mailReplyPending: true }).mailReplyPending).toBe(true);
    expect(toDisputeFilter({ creditor: [], status: '', returnReportPending: true }).returnReportPending).toBe(true);
    expect(toDisputeFilter({ creditor: [], status: '' }).returnReportPending).toBeUndefined();
  });

  it('filtros na URL: padrão fora, "Todas" explícita, valores fora da lista caem no padrão', () => {
    const params = (map: Record<string, string>) => convertToParamMap(map);
    expect(urlParamsOf(DISPUTE_FORM_DEFAULTS, DISPUTE_URL_CODECS, DISPUTE_FORM_DEFAULTS)).toEqual(
      Object.fromEntries(Object.values(DISPUTE_URL_CODECS).map((c) => [c!.param, null])),
    );
    const value = { ...DISPUTE_FORM_DEFAULTS, creditor: ['c-1'], status: '', assignee: 'supervision', due: 'week', noticePending: true };
    const written = urlParamsOf(value, DISPUTE_URL_CODECS, DISPUTE_FORM_DEFAULTS);
    expect(written).toMatchObject({ credor: 'c-1', situacao: 'todas', responsavel: 'supervisao', prazo: 'semana', 'resposta-pendente': '1' });
    const present = Object.fromEntries(Object.entries(written).filter(([, v]) => v !== null)) as Record<string, string>;
    expect(readUrlValues(params(present), DISPUTE_URL_CODECS, DISPUTE_FORM_DEFAULTS)).toEqual(value);
    expect(readUrlValues(params({ situacao: 'XYZ', responsavel: 'outro', prazo: 'ontem' }), DISPUTE_URL_CODECS, DISPUTE_FORM_DEFAULTS)).toEqual(DISPUTE_FORM_DEFAULTS);
  });

  it('atalho do ajuste leva ao fluxo existente já preenchido', () => {
    expect(adjustmentShortcut('CANCEL_TITLES', ['t1', 't2'], 'AB12CD34', 'd-1')).toEqual({
      kind: 'title',
      titleId: 't1',
      queryParams: { acao: 'cancelar', motivo: 'Contestação AB12CD34 procedente', codigo: 'DISPUTE_UPHELD' },
    });
    expect(adjustmentShortcut('SETTLE_BY_PAYMENT', ['t1'], 'X', 'd-1')).toEqual({ kind: 'payment', titleIds: ['t1'] });
    expect(adjustmentShortcut('ADJUST_AMOUNT', ['t9'], 'X', 'd-1')).toEqual({
      kind: 'title',
      titleId: 't9',
      queryParams: { acao: 'corrigir-valor', contestacao: 'd-1', motivo: 'Contestação X procedente' },
    });
    expect(adjustmentShortcut('ADJUST_AMOUNT', [], 'X', 'd-1')).toBeNull();
  });

  it('motivo do cancelamento sugerido pelo desfecho comercial mais recente do credor', () => {
    const r = (commercialOutcome: string | null, receivedAt: string) => ({ commercialOutcome, receivedAt }) as never;
    expect(cancellationCodeFor([])).toBe('DISPUTE_UPHELD');
    expect(cancellationCodeFor([r('RETURN_ACCEPTED', '2026-11-01T10:00:00Z')])).toBe('PRODUCT_RETURN');
    expect(cancellationCodeFor([r('RETURN_ACCEPTED', '2026-11-01T10:00:00Z'), r('CANCELLATION', '2026-11-03T10:00:00Z'), r(null, '2026-11-05T10:00:00Z')]))
      .toBe('DISPUTE_UPHELD');
    expect(adjustmentShortcut('CANCEL_TITLES', ['t1'], 'X', 'd-1', 'PRODUCT_RETURN')).toMatchObject({ queryParams: { codigo: 'PRODUCT_RETURN' } });
  });

  it('aguardar devolução: só com o aceite do credor e prazo sugerido (decisão 1860)', () => {
    const accepted = (returnDueDate: string | null) => [{ commercialOutcome: 'RETURN_ACCEPTED', returnDueDate, receivedAt: '2026-11-01T10:00:00Z' }] as never;
    const d = { type: 'PRODUCT_OR_SERVICE', status: 'OPEN', productReturn: null } as const;
    expect(canAwaitReturn(d, accepted(null))).toBe(true);
    expect(canAwaitReturn(d, [])).toBe(false);
    expect(canAwaitReturn({ ...d, status: 'RESOLVED' }, accepted(null))).toBe(false);
    expect(canAwaitReturn({ ...d, productReturn: { status: 'NOT_RETURNED' } } as never, accepted(null))).toBe(false);
    expect(returnDueSuggestion(accepted('2026-12-20'), '2026-12-05')).toBe('2026-12-20');
    expect(returnDueSuggestion(accepted('2026-12-01'), '2026-12-05')).toBe('2026-12-20');
    expect(returnDueSuggestion(accepted('2027-06-01'), '2026-12-05')).toBe('2026-12-20');
    expect(returnDueSuggestion([], '2026-12-05')).toBe('2026-12-20');
  });

  it('protocolo e variáveis por preencher', () => {
    expect(protocolOf('0a1b2c3d-0000-0000-0000-000000000000')).toBe('0A1B2C3D');
    expect(unresolvedPlaceholders('Ver {{link_evidencias}} até {{validade_link}}')).toEqual([]);
    expect(unresolvedPlaceholders('Olá {{credor}} {{ titulos }}')).toEqual(['credor', 'titulos']);
  });

  it('conta os filtros aplicados para o botão "Filtros (n)" do celular', () => {
    // contagem padrão da aplicação (shared/data/filter-count) sobre o padrão do formulário
    const count = (v: typeof DISPUTE_FORM_DEFAULTS) => countActiveFilters(v, DISPUTE_FORM_DEFAULTS);
    expect(count(DISPUTE_FORM_DEFAULTS)).toBe(0);
    expect(count({ ...DISPUTE_FORM_DEFAULTS, creditor: ['c-1'], awaiting: true })).toBe(2);
    expect(count({ ...DISPUTE_FORM_DEFAULTS, status: '' })).toBe(1);
  });

  it('informação de recebimento do credor: texto sem códigos e só a aberta da espera atual é decidida (fase C1)', () => {
    expect(returnReportText({ outcome: 'RECEIVED', reportedOn: '2026-12-01' })).toBe('recebeu o produto em 01/12/2026');
    expect(returnReportText({ outcome: 'NOT_RECEIVED', reportedOn: null })).toBe('não recebeu o produto até o prazo');
    const report = { id: 'r', outcome: 'RECEIVED' as const, reportedOn: '2026-12-01', reportedAt: '2026-12-02T12:00:00Z', note: null,
      status: 'OPEN' as const, current: true, decidedAt: null, decidedBy: null, decidedByName: null, declineReason: null };
    const ret = { status: 'AWAITING' as const, dueDate: '2026-12-20', overdue: false, receivedOn: null, closedAt: null, closedBy: null,
      closedByName: null, closedFromReportId: null, report };
    expect(canDecideReturnReport({ status: 'UNDER_REVIEW', productReturn: ret })).toBe(true);
    expect(canDecideReturnReport({ status: 'UNDER_REVIEW', productReturn: { ...ret, report: { ...report, current: false } } })).toBe(false);
    expect(canDecideReturnReport({ status: 'UNDER_REVIEW', productReturn: { ...ret, report: { ...report, status: 'DECLINED' } } })).toBe(false);
    expect(canDecideReturnReport({ status: 'RESOLVED', productReturn: ret })).toBe(false);
    expect(canDecideReturnReport({ status: 'OPEN', productReturn: null })).toBe(false);
  });
});
