import { commercialOutcomeGroup, toCommercialOutcome } from './commercial-outcome-fields';

/** Desfecho comercial: só o que combina com a posição vai ao servidor, e só os campos do desfecho escolhido. */
describe('desfecho comercial da resposta do credor', () => {
  it('abatimento leva o valor e descarta o prazo de devolução', () => {
    const group = commercialOutcomeGroup();
    group.setValue({ commercialOutcome: 'DISCOUNT', outcomeAmount: 80, returnDueDate: '2027-01-10' });
    expect(toCommercialOutcome(group, 'PARTIAL')).toEqual({ commercialOutcome: 'DISCOUNT', outcomeAmount: 80, returnDueDate: null });
  });

  it('devolução aceita leva o prazo e descarta o valor', () => {
    const group = commercialOutcomeGroup();
    group.setValue({ commercialOutcome: 'RETURN_ACCEPTED', outcomeAmount: 50, returnDueDate: '2027-01-10' });
    expect(toCommercialOutcome(group, 'ACCEPTS_CLAIM')).toEqual({ commercialOutcome: 'RETURN_ACCEPTED', outcomeAmount: null, returnDueDate: '2027-01-10' });
  });

  it('desfecho que não combina com a posição (ex.: trocou a posição depois) não é enviado', () => {
    const group = commercialOutcomeGroup();
    group.setValue({ commercialOutcome: 'DISCOUNT', outcomeAmount: 80, returnDueDate: null });
    expect(toCommercialOutcome(group, 'CONFIRMS_DEBT')).toEqual({ commercialOutcome: null, outcomeAmount: null, returnDueDate: null });
    expect(toCommercialOutcome(group, 'INFORMATION').commercialOutcome).toBeNull();
  });

  it('abatimento sem valor é inválido', () => {
    const group = commercialOutcomeGroup();
    group.setValue({ commercialOutcome: 'DISCOUNT', outcomeAmount: null, returnDueDate: null });
    expect(group.hasError('discountAmount')).toBe(true);
  });
});
