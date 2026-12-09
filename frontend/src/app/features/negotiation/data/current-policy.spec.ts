import { currentPolicy, currentPolicyHint } from './current-policy';
import { PolicyView } from './negotiation.models';

const TODAY = '2026-12-09';

function policy(version: number, fields: Partial<PolicyView>): PolicyView {
  return {
    id: `p-${version}`,
    creditorId: 'c-1',
    version,
    name: `Política v${version}`,
    description: null,
    status: 'PUBLISHED',
    effectiveFrom: null,
    effectiveTo: null,
    terms: {} as PolicyView['terms'],
    termsSchemaVersion: 1,
    publishedAt: null,
    publishedBy: null,
    retiredAt: null,
    createdAt: '2026-01-01T00:00:00Z',
    ...fields,
  };
}

describe('currentPolicy', () => {
  it('escolhe a versão vigente hoje, mesmo com rascunho e versão futura mais novos', () => {
    const list = [
      policy(1, { effectiveFrom: '2026-01-01', effectiveTo: '2026-06-30' }),
      policy(2, { effectiveFrom: '2026-07-01', effectiveTo: '2026-12-31' }),
      policy(3, { effectiveFrom: '2027-01-01' }),
      policy(4, { status: 'DRAFT' }),
    ];
    expect(currentPolicy(list, TODAY)?.version).toBe(2);
    expect(currentPolicyHint(currentPolicy(list, TODAY)!, TODAY)).toBe('Vigente');
  });

  it('a vigência inclui o último dia', () => {
    const list = [policy(1, { effectiveFrom: '2026-01-01', effectiveTo: TODAY })];
    expect(currentPolicyHint(currentPolicy(list, TODAY)!, TODAY)).toBe('Vigente');
  });

  it('sem vigente, a próxima publicada; depois o rascunho; depois a última versão', () => {
    const future = [policy(1, { status: 'DRAFT' }), policy(2, { effectiveFrom: '2027-01-01' })];
    expect(currentPolicy(future, TODAY)?.version).toBe(2);
    expect(currentPolicyHint(currentPolicy(future, TODAY)!, TODAY)).toBe('Publicada, com vigência a começar');

    const draftOnly = [policy(1, { status: 'DRAFT' })];
    expect(currentPolicyHint(currentPolicy(draftOnly, TODAY)!, TODAY)).toBe('Rascunho, ainda não publicada');

    const retired = [
      policy(1, { status: 'RETIRED', effectiveFrom: '2025-01-01', effectiveTo: '2025-12-31', retiredAt: '2025-12-31T00:00:00Z' }),
      policy(2, { effectiveFrom: '2026-01-01', effectiveTo: '2026-06-30' }),
    ];
    expect(currentPolicy(retired, TODAY)?.version).toBe(2);
    expect(currentPolicyHint(currentPolicy(retired, TODAY)!, TODAY)).toBe('Sem vigência');
  });

  it('sem versões, nada', () => {
    expect(currentPolicy([], TODAY)).toBeNull();
  });
});
