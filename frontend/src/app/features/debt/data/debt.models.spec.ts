import { disputeReduction } from './debt.models';

describe('abatimento sugerido pela contestação (decisão 1864)', () => {
  const base = { id: 'd', standing: 'PARTIALLY_UPHELD', authorization: 'DISCOUNT', creditorAmount: 80, affectedAmount: 120, titleCount: 1, valid: true } as const;

  it('usa o valor autorizado pelo credor ou o valor afetado, só com a contestação válida e de um título', () => {
    expect(disputeReduction(base)).toEqual({ amount: 80, source: 'DISCOUNT' });
    expect(disputeReduction({ ...base, authorization: 'RETURN' })).toEqual({ amount: 120, source: 'AFFECTED' });
    expect(disputeReduction({ ...base, authorization: 'REFUSED' })).toBeNull();
    expect(disputeReduction({ ...base, valid: false })).toBeNull();
    expect(disputeReduction({ ...base, titleCount: 2 })).toBeNull();
    expect(disputeReduction(null)).toBeNull();
  });
});
