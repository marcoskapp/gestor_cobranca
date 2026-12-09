import { describeStatus } from '../../shared/status/status';
import { CreditorTitleSituation, CreditorTitleSituationCode } from './creditor.models';
import { TITLE_SITUATION_FILTERS, TITLE_SITUATION_LABELS, titleSituationDetail, titleSituationText, titleSourcesText } from './title-situation';

function situation(code: CreditorTitleSituationCode, over: Partial<CreditorTitleSituation> = {}): CreditorTitleSituation {
  return { code, cancellationReason: null, reportedKind: null, paidInstallments: null, installmentCount: null, ...over };
}

/** Situação do título em linguagem do credor (contrato do Portal 2): o texto de cada código e o detalhe. */
describe('situação do título no portal do credor', () => {
  it('cada código tem o texto completo do contrato', () => {
    expect(titleSituationText(situation('SETTLED'))).toBe('Quitado');
    expect(titleSituationText(situation('RETURNED'))).toBe('Devolvido a você');
    expect(titleSituationText(situation('LEGAL'))).toBe('Encaminhado ao jurídico');
    expect(titleSituationText(situation('CONFORMITY'))).toBe('Cobrança suspensa por conformidade');
    expect(titleSituationText(situation('SUSPENDED_BY_YOU'))).toBe('Suspenso a seu pedido');
    expect(titleSituationText(situation('DISPUTED'))).toBe('Suspenso: o devedor contestou');
    expect(titleSituationText(situation('SUSPENDED_BY_AGENCY'))).toBe('Cobrança suspensa pela assessoria');
    expect(titleSituationText(situation('IN_COLLECTION'))).toBe('Em cobrança');
    expect(titleSituationText(situation('NOT_IN_COLLECTION'))).toBe('Sem cobrança em andamento');
    expect(titleSituationText(situation('UNAVAILABLE'))).toBe('Indisponível agora');
  });

  it('o rótulo curto (filtro) é o mesmo do selo', () => {
    for (const code of [...TITLE_SITUATION_FILTERS, 'UNAVAILABLE' as const]) {
      expect(TITLE_SITUATION_LABELS[code]).toBe(describeStatus('creditorTitle', code).label);
      expect(TITLE_SITUATION_LABELS[code]).not.toBe(code);
    }
  });

  it('cancelado traz o motivo na voz do credor; "Outro" ou sem motivo, só "Cancelado"', () => {
    expect(titleSituationText(situation('CANCELLED'))).toBe('Cancelado');
    expect(titleSituationText(situation('CANCELLED', { cancellationReason: 'PRODUCT_RETURN' }))).toBe('Cancelado (devolução do produto)');
    expect(titleSituationText(situation('CANCELLED', { cancellationReason: 'PAID_TO_CREDITOR' }))).toBe('Cancelado (pago diretamente a você)');
    expect(titleSituationText(situation('CANCELLED', { cancellationReason: 'OTHER' }))).toBe('Cancelado');
    expect(titleSituationText(situation('CANCELLED', { cancellationReason: 'DESCONHECIDO' }))).toBe('Cancelado');
  });

  it('suspenso pela carga diz o que o credor informou', () => {
    expect(titleSituationText(situation('REPORTED_BY_YOU', { reportedKind: 'PAID' }))).toBe('Suspenso: você informou pagamento na carga');
    expect(titleSituationText(situation('REPORTED_BY_YOU', { reportedKind: 'CANCELLED' })))
      .toBe('Suspenso: você informou cancelamento na carga');
  });

  it('em acordo mostra as parcelas pagas (ou nenhuma paga)', () => {
    expect(titleSituationText(situation('IN_AGREEMENT', { paidInstallments: 2, installmentCount: 6 }))).toBe('Em acordo (2 de 6 parcelas pagas)');
    expect(titleSituationText(situation('IN_AGREEMENT', { paidInstallments: 0, installmentCount: 6 })))
      .toBe('Em acordo (nenhuma das 6 parcelas paga)');
  });

  it('a segunda linha da lista só aparece quando acrescenta algo ao selo', () => {
    expect(titleSituationDetail(situation('LEGAL'))).toBeNull();
    expect(titleSituationDetail(situation('CONFORMITY'))).toBeNull();
    expect(titleSituationDetail(situation('NOT_IN_COLLECTION'))).toBeNull();
    expect(titleSituationDetail(situation('CANCELLED'))).toBeNull();
    expect(titleSituationDetail(situation('DISPUTED'))).toBe('Suspenso: o devedor contestou');
    expect(titleSituationDetail(situation('CANCELLED', { cancellationReason: 'PRODUCT_RETURN' }))).toBe('Cancelado (devolução do produto)');
    expect(titleSituationDetail(situation('REPORTED_BY_YOU', { reportedKind: 'PAID' }))).toBe('Suspenso: você informou pagamento na carga');
    // o selo já diz "Em acordo": a segunda linha traz só as parcelas
    expect(titleSituationDetail(situation('IN_AGREEMENT', { paidInstallments: 2, installmentCount: 6 }))).toBe('2 de 6 parcelas pagas');
    expect(titleSituationDetail(situation('IN_AGREEMENT', { paidInstallments: 0, installmentCount: 6 }))).toBe('Nenhuma das 6 parcelas paga');
    expect(titleSituationDetail(situation('IN_AGREEMENT'))).toBeNull();
    expect(titleSituationDetail(situation('IN_AGREEMENT', { paidInstallments: 1, installmentCount: 1 }))).toBe('Parcela única paga');
    expect(titleSituationDetail(situation('IN_AGREEMENT', { paidInstallments: 0, installmentCount: 1 }))).toBe('Parcela única ainda não paga');
    expect(titleSituationText(situation('IN_AGREEMENT', { paidInstallments: 1, installmentCount: 1 }))).toBe('Em acordo (parcela única paga)');
  });

  it('o filtro oferece todas as situações menos "Indisponível agora"', () => {
    expect(TITLE_SITUATION_FILTERS).toHaveLength(12);
    expect(TITLE_SITUATION_FILTERS).toContain('NOT_IN_COLLECTION');
    expect(TITLE_SITUATION_FILTERS).not.toContain('UNAVAILABLE');
  });

  it('fontes fora do ar em texto corrido', () => {
    expect(titleSourcesText(['AGREEMENTS'])).toBe('os acordos');
    expect(titleSourcesText(['CASES', 'AGREEMENTS', 'DISPUTES'])).toBe('a situação da cobrança, os acordos e as contestações');
  });
});
