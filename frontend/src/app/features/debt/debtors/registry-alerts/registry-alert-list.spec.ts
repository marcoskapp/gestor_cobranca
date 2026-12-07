import { render, setup, text } from '../../../../../testing/component-harness';
import { RegistryAlertList } from './registry-alert-list';

describe('RegistryAlertList (alertas da Receita)', () => {
  it('lista as empresas com o que fazer e leva à ficha, sem códigos internos', async () => {
    const h = setup(RegistryAlertList, ['DEBTOR_QUALIFY_VIEW'], 'u-1', []);
    const f = await render(RegistryAlertList, h.http, (url) =>
      url.endsWith('/company-registry-alerts')
        ? {
            content: [
              { id: 'a-1', debtorId: 'd-1', debtorName: 'Empresa Fictícia Ltda', kind: 'REGISTRATION', situation: 'CLOSED', situationDate: null, branchOnly: false, referenceMonth: '2026-11', openedAt: '2026-12-01T10:00:00Z' },
              { id: 'a-2', debtorId: 'd-2', debtorName: 'Filial Fictícia Ltda', kind: 'REGISTRATION', situation: 'UNFIT', situationDate: null, branchOnly: true, referenceMonth: '2026-11', openedAt: '2026-12-02T10:00:00Z' },
            ],
            page: 0,
            size: 20,
            totalElements: 2,
            totalPages: 1,
          }
        : undefined,
    );
    const t = text(f).replace(/\s+/g, ' ');
    expect(t).toContain('Alertas da Receita');
    expect(t).toContain('Empresa Fictícia Ltda');
    expect(t).toContain('CNPJ baixado na Receita');
    expect(t).toContain('filial (matriz ativa)');
    expect(t).not.toMatch(/CLOSED|UNFIT|REGISTRATION/);
    const link = (f.nativeElement as HTMLElement).querySelector('a[href="/devedores/d-1"]');
    expect(link).not.toBeNull();
  });
});
