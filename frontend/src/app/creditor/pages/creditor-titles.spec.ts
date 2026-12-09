import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { CreditorSession } from '../data/creditor-session';
import { CreditorMe, CreditorTitleListItem, CreditorTitleSearchResult } from '../data/creditor.models';
import { CreditorTitles } from './creditor-titles';

function me(userId = 'u1'): CreditorMe {
  return { userId, name: 'Ana Souza', email: 'ana@banco.test', role: 'FINANCEIRO', roleLabel: 'Financeiro',
    permissions: ['CREDITOR_PORTAL_OVERVIEW'], creditorId: 'c1', creditorName: 'Banco A', tenantSlug: 'aurora', tenantName: 'Aurora',
    lastLoginAt: null, siteSlug: null };
}

function item(over: Partial<CreditorTitleListItem> = {}): CreditorTitleListItem {
  return {
    titleId: 't1', reference: 'T-60/1', masked: false, contractReference: 'CONTR-9', installmentNumber: 1, documentMasked: '***.456.789-**',
    situation: { code: 'IN_AGREEMENT', cancellationReason: null, reportedKind: null, paidInstallments: 2, installmentCount: 6 },
    openBalance: 300, dueDate: '2026-03-11', portfolio: { id: 'p1', name: 'Cartões' }, underAgreement: true,
    ...over,
  };
}

function page(items: CreditorTitleListItem[], nextCursor: string | null = null, unavailable: string[] = []): CreditorTitleSearchResult {
  return { items, nextCursor, unavailable: unavailable as CreditorTitleSearchResult['unavailable'] };
}

/** Consulta de títulos no portal do credor: o termo vai só no corpo do POST; carteira e situação ficam na URL. */
describe('consulta de títulos no portal do credor', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(),
        provideRouter([{ path: 'credor/:slug', children: [
          { path: 'titulos', component: CreditorTitles },
          { path: 'inicio', children: [] },
        ] }])],
    });
    http = TestBed.inject(HttpTestingController);
    TestBed.inject(CreditorSession).start({ status: 'AUTHENTICATED', accessToken: 't', accessTokenExpiresAt: null, stepToken: null, me: me() });
  });

  afterEach(() => http.verify());

  async function open(url = '/credor/aurora/titulos'): Promise<{ harness: RouterTestingHarness; root: HTMLElement }> {
    const harness = await RouterTestingHarness.create(url);
    http.expectOne('/api/creditor/v1/titles/portfolios').flush([{ id: 'p1', name: 'Cartões' }]);
    harness.detectChanges();
    return { harness, root: harness.routeNativeElement! };
  }

  async function search(harness: RouterTestingHarness, root: HTMLElement, term: string): Promise<void> {
    const input = root.querySelector<HTMLInputElement>('input[formcontrolname="term"]')!;
    input.value = term;
    input.dispatchEvent(new Event('input'));
    root.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    harness.detectChanges();
  }

  it('busca pelo POST com o termo no corpo, nunca na URL', async () => {
    const { harness, root } = await open();
    expect(root.textContent).toContain('Busque pelo número do título ou do contrato.');
    await search(harness, root, ' T-60 ');

    const req = http.expectOne('/api/creditor/v1/titles/search');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ term: 'T-60', portfolioId: null, situation: null, cursor: null });
    req.flush(page([item()]));
    await harness.fixture.whenStable();
    harness.detectChanges();

    expect(TestBed.inject(Router).url).not.toContain('T-60');
    expect(root.textContent).toContain('T-60/1');
    expect(root.textContent).toContain('2 de 6 parcelas pagas');
    expect(root.textContent).not.toContain('Em acordo (2 de 6 parcelas pagas)');
    expect(root.querySelector('a[href="/credor/aurora/titulos/t1"]')).not.toBeNull();
  });

  it('carteira e situação vêm da URL e vão no corpo da busca', async () => {
    const { harness, root } = await open('/credor/aurora/titulos?carteira=p1&situacao=SETTLED');
    await search(harness, root, 'CONTR-9');
    const req = http.expectOne('/api/creditor/v1/titles/search');
    expect(req.request.body).toEqual({ term: 'CONTR-9', portfolioId: 'p1', situation: 'SETTLED', cursor: null });
    req.flush(page([]));
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(root.textContent).toContain('Nenhum título com este número nesta situação.');
  });

  it('"Mostrar mais" pede a próxima página pelo cursor e junta as linhas', async () => {
    const { harness, root } = await open();
    await search(harness, root, 'CONTR-9');
    http.expectOne('/api/creditor/v1/titles/search').flush(page([item()], 'c2', ['AGREEMENTS']));
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(root.textContent).toContain('Não foi possível consultar os acordos agora');

    [...root.querySelectorAll('button')].find((b) => b.textContent?.includes('Mostrar mais'))!.click();
    const more = http.expectOne('/api/creditor/v1/titles/search');
    expect(more.request.body).toEqual({ term: 'CONTR-9', portfolioId: null, situation: null, cursor: 'c2' });
    more.flush(page([item({ titleId: 't2', reference: 'T-60/2' })]));
    harness.detectChanges();
    expect(root.textContent).toContain('T-60/1');
    expect(root.textContent).toContain('T-60/2');
    expect([...root.querySelectorAll('button')].some((b) => b.textContent?.includes('Mostrar mais'))).toBe(false);
  });

  it('"Mostrar mais" pendente é cancelado quando outra busca chega', async () => {
    const { harness, root } = await open();
    await search(harness, root, 'CONTR-9');
    http.expectOne('/api/creditor/v1/titles/search').flush(page([item()], 'c2'));
    await harness.fixture.whenStable();
    harness.detectChanges();

    [...root.querySelectorAll('button')].find((b) => b.textContent?.includes('Mostrar mais'))!.click();
    const stale = http.expectOne((r) => r.body?.cursor === 'c2');
    await search(harness, root, 'T-77');
    http.expectOne((r) => r.body?.term === 'T-77').flush(page([item({ titleId: 't9', reference: 'T-77/1' })]));
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(stale.cancelled).toBe(true);
    expect(root.textContent).toContain('T-77/1');
    expect(root.textContent).not.toContain('T-60/2');
    expect(root.textContent).toContain('Resultado para o número T-77');
  });

  it('segunda linha da situação só quando acrescenta algo ao selo', async () => {
    const { harness, root } = await open();
    await search(harness, root, 'T-60');
    const plain = { cancellationReason: null, reportedKind: null, paidInstallments: null, installmentCount: null };
    http.expectOne('/api/creditor/v1/titles/search').flush(page([
      item({ titleId: 't1', reference: 'T-60/1', underAgreement: false, situation: { code: 'LEGAL', ...plain } }),
      item({ titleId: 't2', reference: 'T-60/2', underAgreement: false, situation: { code: 'DISPUTED', ...plain } }),
    ]));
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(root.textContent).not.toContain('Encaminhado ao jurídico');
    expect(root.textContent).toContain('Suspenso: o devedor contestou');
  });

  it('página vazia com mais resultados: o vazio diz que é só desta parte', async () => {
    const { harness, root } = await open('/credor/aurora/titulos?situacao=SETTLED');
    await search(harness, root, 'CONTR-9');
    http.expectOne('/api/creditor/v1/titles/search').flush(page([], 'c2'));
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(root.textContent).toContain('Nenhum título desta situação nos primeiros resultados.');
    expect(root.textContent).toContain('Use Mostrar mais para ver os próximos.');
    // o aviso ao leitor de tela diz o mesmo que o vazio
    expect(root.querySelector('[role="status"]')!.textContent).toContain('Nenhum título desta situação nos primeiros resultados.');
  });

  it('contestado e em acordo: a segunda linha junta o detalhe e o acordo', async () => {
    const { harness, root } = await open();
    await search(harness, root, 'T-60');
    const plain = { cancellationReason: null, reportedKind: null, paidInstallments: null, installmentCount: null };
    http.expectOne('/api/creditor/v1/titles/search').flush(page([
      item({ titleId: 't2', reference: 'T-60/2', underAgreement: true, situation: { code: 'DISPUTED', ...plain } }),
    ]));
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(root.textContent).toContain('Suspenso: o devedor contestou · Em acordo');
  });

  it('busca sem resultado: o aviso ao leitor de tela é o texto do vazio', async () => {
    const { harness, root } = await open();
    await search(harness, root, 'T-404');
    http.expectOne('/api/creditor/v1/titles/search').flush(page([]));
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(root.textContent).toContain('Nenhum título com este número.');
    expect(root.querySelector('[role="status"]')!.textContent!.trim()).toBe(
      'Nenhum título com este número. Confira o número do título ou do contrato como ele vem na sua carga.');
  });

  it('trocar o filtro com o número inválido no campo mostra o erro do campo', async () => {
    const { harness, root } = await open();
    await search(harness, root, 'T-60');
    http.expectOne('/api/creditor/v1/titles/search').flush(page([item()]));
    await harness.fixture.whenStable();
    const input = root.querySelector<HTMLInputElement>('input[formcontrolname="term"]')!;
    input.value = '   ';
    input.dispatchEvent(new Event('input'));
    const select = root.querySelectorAll<HTMLSelectElement>('select')[1];
    select.value = 'SETTLED';
    select.dispatchEvent(new Event('change'));
    harness.detectChanges();
    // o filtro vale para a busca já feita (T-60) e o campo mostra o erro
    const req = http.expectOne('/api/creditor/v1/titles/search');
    expect(req.request.body).toEqual({ term: 'T-60', portfolioId: null, situation: 'SETTLED', cursor: null });
    req.flush(page([]));
    harness.detectChanges();
    expect(root.textContent).toContain('Informe o número do título ou do contrato.');
  });

  it('trocar o filtro com outro número no campo busca o número novo', async () => {
    const { harness, root } = await open();
    await search(harness, root, 'T-60');
    http.expectOne('/api/creditor/v1/titles/search').flush(page([item()]));
    await harness.fixture.whenStable();
    const input = root.querySelector<HTMLInputElement>('input[formcontrolname="term"]')!;
    input.value = 'T-77';
    input.dispatchEvent(new Event('input'));
    const select = root.querySelectorAll<HTMLSelectElement>('select')[1];
    select.value = 'SETTLED';
    select.dispatchEvent(new Event('change'));
    harness.detectChanges();
    const req = http.expectOne('/api/creditor/v1/titles/search');
    expect(req.request.body).toEqual({ term: 'T-77', portfolioId: null, situation: 'SETTLED', cursor: null });
    req.flush(page([]));
  });

  it('falha da busca: a tabela mostra o erro com "tentar de novo"', async () => {
    const { harness, root } = await open();
    await search(harness, root, 'T-60');
    http.expectOne('/api/creditor/v1/titles/search').flush({ status: 500 }, { status: 500, statusText: 'Server Error' });
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(root.querySelector('app-data-table')).not.toBeNull();
    expect(root.textContent).not.toContain('Muitas buscas');
  });

  it('limite de buscas (429): avisa e oferece tentar de novo', async () => {
    const { harness, root } = await open();
    await search(harness, root, 'T-60');
    http.expectOne('/api/creditor/v1/titles/search').flush({ status: 429 }, { status: 429, statusText: 'Too Many Requests' });
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(root.textContent).toContain('Muitas buscas em pouco tempo');
  });

  it('voltar à lista refaz a mesma busca (o termo fica só na memória da aba)', async () => {
    const { harness, root } = await open('/credor/aurora/titulos?situacao=SETTLED');
    await search(harness, root, 'T-60');
    http.expectOne('/api/creditor/v1/titles/search').flush(page([item()]));
    await harness.fixture.whenStable();

    await harness.navigateByUrl('/credor/aurora/inicio');
    await harness.navigateByUrl('/credor/aurora/titulos?situacao=SETTLED');
    http.expectOne('/api/creditor/v1/titles/portfolios').flush([]);
    harness.detectChanges();
    const again = http.expectOne('/api/creditor/v1/titles/search');
    expect(again.request.body).toEqual({ term: 'T-60', portfolioId: null, situation: 'SETTLED', cursor: null });
    again.flush(page([item()]));
    expect(TestBed.inject(Router).url).not.toContain('T-60');
    expect(JSON.stringify({ ...sessionStorage, ...localStorage })).not.toContain('T-60');
  });

  it('outra pessoa na mesma aba não herda a busca', async () => {
    const { harness, root } = await open();
    await search(harness, root, 'T-60');
    http.expectOne('/api/creditor/v1/titles/search').flush(page([item()]));
    await harness.navigateByUrl('/credor/aurora/inicio');

    const session = TestBed.inject(CreditorSession);
    session.clear('logout');
    session.start({ status: 'AUTHENTICATED', accessToken: 't', accessTokenExpiresAt: null, stepToken: null, me: me('u2') });
    await harness.navigateByUrl('/credor/aurora/titulos');
    http.expectOne('/api/creditor/v1/titles/portfolios').flush([]);
    harness.detectChanges();
    http.expectNone('/api/creditor/v1/titles/search');
    expect(harness.routeNativeElement!.textContent).toContain('Busque pelo número do título ou do contrato.');
  });
});
