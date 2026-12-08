import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { NgbConfig, NgbModal } from '@ng-bootstrap/ng-bootstrap';
import { CreditorSession } from '../data/creditor-session';
import { CreditorMe, CreditorTitleDetail } from '../data/creditor.models';
import { CreditorTitleDetailPage } from './creditor-title-detail';

function me(permissions: string[]): CreditorMe {
  return { userId: 'u1', name: 'Ana Souza', email: 'ana@banco.test', role: 'FINANCEIRO', roleLabel: 'Financeiro', permissions,
    creditorId: 'c1', creditorName: 'Banco A', tenantSlug: 'aurora', tenantName: 'Aurora', lastLoginAt: null, siteSlug: null };
}

function detail(over: Partial<CreditorTitleDetail> = {}): CreditorTitleDetail {
  return {
    titleId: 't1', reference: 'T-60/1', masked: false, contractReference: 'CONTR-9', installmentNumber: 1, documentMasked: '***.456.789-**',
    dueDate: '2026-03-11', principal: 500, openBalance: 300, portfolio: { id: 'p1', name: 'Cartões' },
    situation: { code: 'IN_AGREEMENT', cancellationReason: null, reportedKind: null, paidInstallments: 0, installmentCount: 6 },
    lastContactOn: '2026-11-20', paymentInReview: true,
    agreements: [{ status: 'IN_PAYMENT', total: 600, discountAmount: 50, installmentCount: 6, paidCount: 0, overdueCount: 1,
      next: { number: 1, dueDate: '2026-12-10', amount: 100 }, createdOn: '2026-11-01' }],
    movements: [
      { movementId: 'm1', kind: 'PAYMENT', occurredOn: '2026-11-05', paidOn: '2026-11-05', amount: 100, receivedBy: 'AGENCY',
        statementId: 's1', statementSequence: 7 },
      { movementId: null, kind: 'PAYMENT', occurredOn: '2026-11-25', paidOn: '2026-11-25', amount: 80, receivedBy: 'CREDITOR',
        statementId: null, statementSequence: null },
      { movementId: 'm3', kind: 'REVERSAL', occurredOn: '2026-11-06', paidOn: '2026-11-05', amount: -100, receivedBy: 'AGENCY',
        statementId: 's1', statementSequence: 7 },
    ],
    reportedPayments: [{ id: 'rp1', status: 'IN_REVIEW', amount: 80, paidOn: '2026-11-25', informedAt: '2026-11-26T10:00:00Z',
      decidedAt: null, rejectionReason: null }],
    disputes: [
      { openedOn: '2026-10-01', situation: 'CLOSED', disputeId: null },
      { openedOn: '2026-11-02', situation: 'IN_PROGRESS', disputeId: 'd1' },
    ],
    paymentReport: null,
    canShowDebtorName: false,
    unavailable: [],
    ...over,
  };
}

/** Ficha do título no portal do credor: seções do contrato, "Mostrar nome" e "Informar pagamento". */
describe('ficha do título no portal do credor', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(),
        provideRouter([{ path: 'credor/:slug', children: [{ path: 'titulos/:titleId', component: CreditorTitleDetailPage }] }])],
    });
    http = TestBed.inject(HttpTestingController);
    TestBed.inject(NgbConfig).animation = false;
  });

  afterEach(() => TestBed.inject(NgbModal).dismissAll());

  function login(permissions: string[] = ['CREDITOR_PORTAL_OVERVIEW']): void {
    TestBed.inject(CreditorSession).start({ status: 'AUTHENTICATED', accessToken: 't', accessTokenExpiresAt: null, stepToken: null,
      me: me(permissions) });
  }

  async function open(value: CreditorTitleDetail = detail(), url = '/credor/aurora/titulos/t1'):
    Promise<{ harness: RouterTestingHarness; root: HTMLElement }> {
    const harness = await RouterTestingHarness.create(url);
    http.expectOne('/api/creditor/v1/titles/t1').flush(value);
    await harness.fixture.whenStable();
    harness.detectChanges();
    return { harness, root: harness.routeNativeElement! };
  }

  const buttons = (root: HTMLElement) => [...root.querySelectorAll('button')].map((b) => b.textContent?.trim() ?? '');

  it('mostra a situação, o pagamento em análise, os grupos de movimentos e os links', async () => {
    login();
    const { root } = await open();
    const text = root.textContent ?? '';
    expect(text).toContain('Título T-60/1');
    expect(text).toContain('Em acordo (nenhuma das 6 parcelas paga)');
    // mesmo nome do acordo que no demonstrativo (não "Em pagamento", que se confunde com o tipo Pagamento)
    const agreements = root.querySelector('[aria-labelledby="ctd-acordos"]')!.textContent!;
    expect(agreements).toContain('Acordo em andamento');
    expect(agreements).not.toContain('Em pagamento');
    expect(text.split('Pagamento informado em análise').length - 1).toBe(1);
    expect(text).toContain('Último contato em');
    expect(text).toContain('Recebidos pela assessoria');
    expect(text).toContain('Pagos a você');
    expect(text).toContain('Estornos');
    expect(text).toContain('Entra no próximo demonstrativo');
    expect(root.querySelector('a[href="/credor/aurora/prestacao-de-contas/s1?mov-linha=m1"]')).not.toBeNull();
    expect(text).toContain('O devedor contestou a cobrança');
    expect(root.querySelectorAll('a[href^="/credor/aurora/contestacoes/"]')).toHaveLength(1);
    expect(root.querySelector('a[href="/credor/aurora/contestacoes/d1"]')).not.toBeNull();
    expect(root.querySelector('a[href="/credor/aurora/pagamentos?pagamento=rp1"]')).not.toBeNull();
    // sem `paymentReport` nem `canShowDebtorName`, os botões não aparecem
    expect(buttons(root).some((b) => b.includes('Informar pagamento'))).toBe(false);
    expect(buttons(root).some((b) => b.includes('Mostrar nome'))).toBe(false);
  });

  it('parte fora do ar mostra o aviso só na seção dela', async () => {
    login();
    const { root } = await open(detail({ unavailable: ['AGREEMENTS'], agreements: [] }));
    const agreements = root.querySelector('[aria-labelledby="ctd-acordos"]')!;
    expect(agreements.textContent).toContain('Não foi possível carregar agora. Tente de novo.');
    expect(root.querySelector('[aria-labelledby="ctd-movimentos"]')!.textContent).not.toContain('Não foi possível carregar agora');
  });

  it('"Mostrar nome" mostra o nome só na tela, sem guardar em URL ou storage', async () => {
    login(['CREDITOR_PORTAL_OVERVIEW', 'CREDITOR_DEBTOR_NAME_VIEW']);
    const { harness, root } = await open(detail({ canShowDebtorName: true }));
    expect(root.textContent).toContain('A consulta do nome fica registrada e conta no limite diário.');
    [...root.querySelectorAll('button')].find((b) => b.textContent?.includes('Mostrar nome'))!.click();
    const req = http.expectOne('/api/creditor/v1/titles/t1/debtor-name');
    expect(req.request.method).toBe('POST');
    req.flush({ name: 'Maria Fictícia' });
    harness.detectChanges();
    expect(root.textContent).toContain('Maria Fictícia');
    expect(buttons(root).some((b) => b.includes('Mostrar nome'))).toBe(false);
    // o aviso (aria-live) diz onde o nome apareceu, sem repeti-lo
    const notice = root.querySelector('[aria-live="polite"]')!.textContent ?? '';
    expect(notice).toContain('Nome do devedor exibido em "Situação na cobrança". A consulta ficou registrada.');
    expect(notice).not.toContain('Maria');
    expect(TestBed.inject(Router).url).not.toContain('Maria');
    expect(JSON.stringify({ ...sessionStorage, ...localStorage })).not.toContain('Maria');

    // "Ocultar nome" tira o nome da tela sem nova consulta
    [...root.querySelectorAll('button')].find((b) => b.textContent?.includes('Ocultar nome'))!.click();
    harness.detectChanges();
    expect(root.textContent).not.toContain('Maria Fictícia');
    expect(buttons(root).some((b) => b.includes('Mostrar nome'))).toBe(true);
    http.expectNone('/api/creditor/v1/titles/t1/debtor-name');
  });

  it('"Mostrar nome" de titular eliminado avisa que não há nome', async () => {
    login(['CREDITOR_PORTAL_OVERVIEW', 'CREDITOR_DEBTOR_NAME_VIEW']);
    const { harness, root } = await open(detail({ canShowDebtorName: true }));
    [...root.querySelectorAll('button')].find((b) => b.textContent?.includes('Mostrar nome'))!.click();
    http.expectOne('/api/creditor/v1/titles/t1/debtor-name').flush({ name: null });
    harness.detectChanges();
    expect(root.querySelector('[aria-live="polite"]')!.textContent).toContain('Os dados do titular foram eliminados');
    // aviso, não sucesso; e nada para ocultar
    expect(root.querySelector('[aria-live="polite"] .alert-warning')).not.toBeNull();
    expect(buttons(root).some((b) => b.includes('Ocultar nome'))).toBe(false);
  });

  it('cota disputada por outras consultas (429 busy): pede para tentar em instantes', async () => {
    login(['CREDITOR_PORTAL_OVERVIEW', 'CREDITOR_DEBTOR_NAME_VIEW']);
    const { harness, root } = await open(detail({ canShowDebtorName: true }));
    [...root.querySelectorAll('button')].find((b) => b.textContent?.includes('Mostrar nome'))!.click();
    http.expectOne('/api/creditor/v1/titles/t1/debtor-name')
      .flush({ status: 429, code: 'creditor_portal.busy' }, { status: 429, statusText: 'Too Many Requests' });
    harness.detectChanges();
    expect(root.textContent).toContain(
      'Outras consultas de nome estão em andamento agora. Tente de novo em alguns segundos; esta tentativa não contou no limite diário.');
  });

  it('sem cobrança em andamento: explica e sugere falar com a assessoria', async () => {
    login();
    const { root } = await open(detail({ situation: { code: 'NOT_IN_COLLECTION', cancellationReason: null, reportedKind: null,
      paidInstallments: null, installmentCount: null } }));
    expect(root.textContent).toContain('A assessoria não está cobrando este título agora. Em dúvida, fale com ela.');
  });

  it('limite diário do nome (429): mostra o aviso do contrato', async () => {
    login(['CREDITOR_PORTAL_OVERVIEW', 'CREDITOR_DEBTOR_NAME_VIEW']);
    const { harness, root } = await open(detail({ canShowDebtorName: true }));
    [...root.querySelectorAll('button')].find((b) => b.textContent?.includes('Mostrar nome'))!.click();
    http.expectOne('/api/creditor/v1/titles/t1/debtor-name')
      .flush({ status: 429, code: 'creditor_portal.debtor_name_quota' }, { status: 429, statusText: 'Too Many Requests' });
    harness.detectChanges();
    expect(root.textContent).toContain('Você chegou ao limite diário de consultas de nome. Tente de novo amanhã.');
  });

  it('"Informar pagamento" abre o informe com o título já na lista', async () => {
    login(['CREDITOR_PORTAL_OVERVIEW', 'CREDITOR_PAYMENT_REPORT']);
    const { harness, root } = await open(detail({
      paymentReport: { number: 'T-60', installmentNumber: 1, dueDate: '2026-03-11', openBalance: 300, underAgreement: true },
    }));
    [...root.querySelectorAll('button')].find((b) => b.textContent?.includes('Informar pagamento'))!.click();
    harness.detectChanges();
    await harness.fixture.whenStable();
    const modal = document.querySelector('ngb-modal-window')!;
    expect(modal.textContent).toContain('T-60');
    expect(modal.querySelector('[aria-label="Remover título T-60"]')).not.toBeNull();
    // título já conferido: o foco começa em "Valor pago"
    expect(modal.querySelector('input[formcontrolname="amount"]')!.hasAttribute('ngbautofocus')).toBe(true);
    expect(modal.querySelector('input[formcontrolname="number"]')!.hasAttribute('ngbautofocus')).toBe(false);
    http.expectNone('/api/creditor/v1/payments/titles/search');
  });

  it('título de outro credor ou inexistente (404): "Título não encontrado."', async () => {
    login();
    const harness = await RouterTestingHarness.create('/credor/aurora/titulos/t9');
    http.expectOne('/api/creditor/v1/titles/t9').flush({ status: 404 }, { status: 404, statusText: 'Not Found' });
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(harness.routeNativeElement!.textContent).toContain('Título não encontrado.');
  });

  it('"Ver tudo deste devedor" só com a permissão da ficha do devedor e com o titular não eliminado; âncoras das seções', async () => {
    login(['CREDITOR_PORTAL_OVERVIEW', 'CREDITOR_DEBTOR_ANALYSIS_VIEW']);
    const { root } = await open();
    expect(root.querySelector('a[href="/credor/aurora/titulos/t1/devedor"]')?.textContent).toContain('Ver tudo deste devedor');
    expect(root.querySelector('#acordos')).not.toBeNull();
    expect(root.querySelector('#pagamentos')).not.toBeNull();
  });

  it('com "#acordos" no endereço, a seção recebe o foco depois que a ficha carrega', async () => {
    login();
    const { harness, root } = await open(detail(), '/credor/aurora/titulos/t1#acordos');
    await harness.fixture.whenStable();
    harness.detectChanges();
    const heading = root.querySelector<HTMLElement>('#acordos h2');
    expect(heading?.getAttribute('tabindex')).toBe('-1');
    expect(document.activeElement).toBe(heading);

    // recarregar a ficha (mesmo título e seção) não puxa o foco de volta
    const other = root.querySelector<HTMLElement>('a[href]')!;
    other.focus();
    (harness.routeDebugElement!.componentInstance as { detail: { reload(): void } }).detail.reload();
    harness.detectChanges();
    http.expectOne('/api/creditor/v1/titles/t1').flush(detail());
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(document.activeElement).toBe(other);
  });

  it('sem a permissão da ficha do devedor o atalho não aparece', async () => {
    login();
    const { root } = await open();
    expect(root.querySelector('a[href="/credor/aurora/titulos/t1/devedor"]')).toBeNull();
  });
});
