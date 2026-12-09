import { formatAmount } from '../../shared/components/amount/amount';
import { CreditorDebtorTimelineItem } from './creditor.models';
import { DEBTOR_EVENT_TYPES, businessToday, debtorEventLink, debtorEventText, debtorRequestSituation, groupByMonth } from './debtor-timeline';

function item(over: Partial<CreditorDebtorTimelineItem>): CreditorDebtorTimelineItem {
  return { occurredOn: '2026-12-08', type: 'TITLES', kind: 'TITLE_RECEIVED', titleId: 't1', reference: 'T-60/1',
    referenceMasked: false, amount: null, installmentNumber: null, installmentCount: null, detail: null, requestId: null,
    protocol: null, theme: null, situation: null, disputeId: null, byYou: false, ...over };
}

const BASE = ['/credor', 'aurora'];

/** Textos e links da linha do tempo da ficha "Devedor": sem código interno, canal, hora ou motivo. */
describe('linha do tempo da ficha do devedor', () => {
  it('traduz cada fato sem códigos internos', () => {
    expect(debtorEventText(item({}))).toBe('Título T-60/1 recebido para cobrança');
    expect(debtorEventText(item({ kind: 'TITLE_SUSPENDED', detail: 'AGENCY' }))).toBe('Título T-60/1 suspenso pela assessoria');
    expect(debtorEventText(item({ kind: 'TITLE_SUSPENDED', detail: 'CREDITOR_IMPORT_PAID' })))
      .toBe('Título T-60/1 suspenso: você informou o pagamento na carga');
    expect(debtorEventText(item({ kind: 'TITLE_RELEASED' }))).toBe('Cobrança do título T-60/1 retomada a seu pedido');
    expect(debtorEventText(item({ kind: 'TITLE_RETURNED' }))).toBe('Título T-60/1 devolvido a você');
    expect(debtorEventText(item({ type: 'ATTENDANCE', kind: 'ATTENDED', titleId: null, reference: null })))
      .toBe('Devedor atendido pela assessoria');
    // acordo e pagamento citam o título no próprio texto (o link fica curto)
    expect(debtorEventText(item({ type: 'AGREEMENTS', kind: 'AGREEMENT_FORMALIZED', amount: 600, installmentCount: 6 })))
      .toBe(`Acordo do título T-60/1 fechado: ${formatAmount(600)} em 6 parcelas`);
    expect(debtorEventText(item({ type: 'AGREEMENTS', kind: 'INSTALLMENT_PAID', installmentNumber: 2, installmentCount: 6 })))
      .toBe('Parcela 2 de 6 do acordo do título T-60/1 paga');
    expect(debtorEventText(item({ type: 'AGREEMENTS', kind: 'AGREEMENT_BROKEN' }))).toBe('Acordo do título T-60/1 quebrado (parcelas em atraso)');
    expect(debtorEventText(item({ type: 'AGREEMENTS', kind: 'AGREEMENT_BROKEN', titleId: null }))).toBe('Acordo quebrado (parcelas em atraso)');
    expect(debtorEventText(item({ type: 'PAYMENTS', kind: 'PAYMENT_RECEIVED', amount: 150, detail: 'AGENCY' })))
      .toBe(`Pagamento de ${formatAmount(150)} do título T-60/1 recebido pela assessoria`);
    expect(debtorEventText(item({ type: 'PAYMENTS', kind: 'PAYMENT_RECEIVED', amount: 150, detail: 'AGENCY', titleId: null })))
      .toBe(`Pagamento de ${formatAmount(150)} recebido pela assessoria`);
    expect(debtorEventText(item({ type: 'PAYMENTS', kind: 'PAYMENT_REPORTED', amount: 80, detail: 'REJECTED', titleId: null })))
      .toBe(`Pagamento de ${formatAmount(80)} informado pelo seu time, recusado pela assessoria`);
    expect(debtorEventText(item({ type: 'REQUESTS', kind: 'REQUEST_OPENED', protocol: 'PED-1', theme: 'INFORMATION', byYou: true })))
      .toBe('Pedido PED-1 enviado por você: Informação');
    expect(debtorEventText(item({ type: 'LEGAL', kind: 'LEGAL_FILED' }))).toBe('Título T-60/1 com ação judicial proposta');
    expect(debtorEventText(item({ kind: 'ALGO_NOVO' }))).toBe('Fato da cobrança');
    for (const t of DEBTOR_EVENT_TYPES) {
      expect(t.label).not.toMatch(/[A-Z_]{4,}/);
    }
  });

  it('leva ao pedido, à contestação com pedido ou ao título (acordo e pagamento na seção deles)', () => {
    // texto visível curto; o complemento (título, protocolo) vai só para o leitor de tela
    expect(debtorEventLink(item({ type: 'REQUESTS', requestId: 'r1', protocol: 'PED-1' }), BASE))
      .toEqual({ route: [...BASE, 'pedidos', 'r1'], fragment: null, label: 'Abrir o pedido', hidden: ' PED-1' });
    expect(debtorEventLink(item({ type: 'DISPUTES', kind: 'DISPUTE_OPENED', disputeId: 'd1' }), BASE))
      .toEqual({ route: [...BASE, 'contestacoes', 'd1'], fragment: null, label: 'Abrir a contestação', hidden: ' do título T-60/1' });
    expect(debtorEventLink(item({ type: 'AGREEMENTS', kind: 'AGREEMENT_FORMALIZED' }), BASE))
      .toEqual({ route: [...BASE, 'titulos', 't1'], fragment: 'acordos', label: 'Ver o acordo', hidden: ' no título T-60/1' });
    expect(debtorEventLink(item({ type: 'PAYMENTS', kind: 'PAYMENT_RECEIVED' }), BASE))
      .toEqual({ route: [...BASE, 'titulos', 't1'], fragment: 'pagamentos', label: 'Ver os pagamentos', hidden: ' do título T-60/1' });
    expect(debtorEventLink(item({ type: 'PAYMENTS', kind: 'PAYMENT_RECEIVED', titleId: null }), BASE)).toBeNull();
    expect(debtorEventLink(item({ type: 'TITLES', kind: 'TITLE_RECEIVED' }), BASE))
      .toEqual({ route: [...BASE, 'titulos', 't1'], fragment: null, label: 'Abrir o título', hidden: ' T-60/1' });
    expect(debtorEventLink(item({ type: 'ATTENDANCE', kind: 'ATTENDED', titleId: null }), BASE)).toBeNull();
    expect(debtorRequestSituation(item({ type: 'REQUESTS', situation: 'IN_ANALYSIS' }))).toBe('Em análise');
    expect(debtorRequestSituation(item({ situation: 'IN_ANALYSIS' }))).toBeNull();
  });

  it('agrupa por mês, do mais recente ao mais antigo', () => {
    const groups = groupByMonth([item({ occurredOn: '2026-12-08' }), item({ occurredOn: '2026-12-01' }),
      item({ occurredOn: '2026-11-30' })]);
    expect(groups.map((g) => [g.label, g.items.length, g.start])).toEqual([['Dezembro de 2026', 2, 0], ['Novembro de 2026', 1, 2]]);
  });

  it('"hoje" é o dia no fuso de operação, não o UTC', () => {
    // 01:30 UTC de 09/12 ainda é 08/12 em São Paulo
    expect(businessToday(new Date('2026-12-09T01:30:00Z'))).toBe('2026-12-08');
    expect(businessToday(new Date('2026-12-09T03:30:00Z'))).toBe('2026-12-09');
  });
});
