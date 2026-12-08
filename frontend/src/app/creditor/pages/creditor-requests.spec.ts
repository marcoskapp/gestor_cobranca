import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { NgbConfig, NgbModal } from '@ng-bootstrap/ng-bootstrap';
import { provideBootstrapComponentDefaults } from '../../core/config/bootstrap-components.config';
import { provideBootstrapDefaults } from '../../core/config/bootstrap.config';
import { PageResponse } from '../../shared/models/page';
import { CreditorRequestDetail, CreditorRequestItem, creditorSystemText } from '../data/creditor-requests.models';
import { CreditorSession } from '../data/creditor-session';
import { CreditorMe } from '../data/creditor.models';
import { CreditorRequestDetailPage } from './creditor-request-detail';
import { CreditorRequestNew, locationsFor } from './creditor-request-new';
import { CreditorRequests, defaultRequestTab } from './creditor-requests';

function me(permissions: string[]): CreditorMe {
  return { userId: 'u1', name: 'Ana Souza', email: 'ana@banco.test', role: 'GESTAO', roleLabel: 'Gestão de recuperação', permissions,
    creditorId: 'c1', creditorName: 'Banco A', tenantSlug: 'aurora', tenantName: 'Aurora', lastLoginAt: null, siteSlug: null };
}

const ITEM: CreditorRequestItem = {
  id: 'r1', protocol: 'PC-ABCD-EFGH', theme: 'INFORMATION', location: 'TITLE', effect: 'INFORMATION', situation: 'IN_ANALYSIS',
  titleId: 't1', reference: 'T-60', unavailable: false, portfolioId: null, openedAt: '2026-12-07T12:00:00Z', awaitingYou: true,
  youRespondBy: '2026-12-14', agencyRespondsBy: '2026-12-09', lastMessageAt: '2026-12-07T13:00:00Z', sentByYou: true,
};

const DETAIL: CreditorRequestDetail = {
  item: ITEM, reasonCode: null, canReply: true, resumed: false,
  messages: [
    { id: 'm1', sequenceNumber: 1, kind: 'TEXT', author: 'YOU', sentAt: '2026-12-07T12:00:00Z', text: '<b>O devedor ligou</b>',
      systemCode: null, documents: [] },
    { id: 'm2', sequenceNumber: 2, kind: 'SITUATION_CHANGED', author: 'SYSTEM', sentAt: '2026-12-07T12:30:00Z', text: null,
      systemCode: 'IN_ANALYSIS', documents: [] },
  ],
};

const AWAITING_NONE = { total: 0, dueSoon: 0, overdue: 0, counts: { disputes: 0, statements: 0, rejectedPayments: 0, requests: 0 },
  items: [], unavailable: [] };

function page(content: CreditorRequestItem[]): PageResponse<CreditorRequestItem> {
  return { content, page: 0, size: 20, totalElements: content.length, totalPages: 1 };
}

/** "Meus pedidos", a ficha do pedido e a nova instrução no portal do credor (Portal 3). */
describe('pedidos do credor no portal', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideBootstrapDefaults(),
        provideRouter([{ path: 'credor/:slug', providers: [provideBootstrapComponentDefaults()],
          children: [
            { path: 'pedidos', component: CreditorRequests },
            { path: 'pedidos/novo', component: CreditorRequestNew },
            { path: 'pedidos/:requestId', component: CreditorRequestDetailPage },
            { path: 'titulos/:titleId', children: [] },
          ] }])],
    });
    http = TestBed.inject(HttpTestingController);
    TestBed.inject(NgbConfig).animation = false;
  });

  afterEach(() => TestBed.inject(NgbModal).dismissAll());

  function login(permissions: string[]): void {
    TestBed.inject(CreditorSession).start({ status: 'AUTHENTICATED', accessToken: 't', accessTokenExpiresAt: null, stepToken: null,
      me: me(permissions) });
  }

  async function expectOne(harness: RouterTestingHarness, match: (r: TestRequest['request']) => boolean): Promise<TestRequest> {
    return vi.waitFor(() => {
      harness.detectChanges();
      return http.expectOne(match);
    });
  }

  it('sem aba na URL, abre em "Aguardando você" quando há pedido esperando o credor', async () => {
    expect(defaultRequestTab(0)).toBe('IN_PROGRESS');
    login(['CREDITOR_PORTAL_OVERVIEW']);
    const harness = await RouterTestingHarness.create('/credor/aurora/pedidos');
    (await expectOne(harness, (r) => r.url === '/api/creditor/v1/awaiting')).flush({ total: 2, dueSoon: 0, overdue: 0,
      counts: { disputes: 0, statements: 0, rejectedPayments: 0, requests: 2 }, items: [], unavailable: [] });
    const req = await expectOne(harness, (r) => r.url === '/api/creditor/v1/requests' && r.params.get('tab') === 'AWAITING_YOU');
    req.flush(page([ITEM]));
    http.match((r) => r.url === '/api/creditor/v1/requests').filter((r) => !r.cancelled).forEach((r) => r.flush(page([])));
  });

  it('a aba e "Só os que eu enviei" vêm da URL; quem só consulta não vê "Nova instrução"', async () => {
    login(['CREDITOR_PORTAL_OVERVIEW']);
    const harness = await RouterTestingHarness.create('/credor/aurora/pedidos?aba=AWAITING_YOU&meus=1');
    const req = await expectOne(harness, (r) => r.url === '/api/creditor/v1/requests');
    expect(req.request.params.get('tab')).toBe('AWAITING_YOU');
    expect(req.request.params.get('mine')).toBe('true');
    req.flush(page([ITEM]));
    http.match('/api/creditor/v1/awaiting').forEach((r) => r.flush(AWAITING_NONE));
    await harness.fixture.whenStable();
    harness.detectChanges();
    const root = harness.routeNativeElement!;
    expect(root.textContent).toContain('Pedido PC-ABCD-EFGH');
    expect(root.textContent).toContain('No título T-60');
    expect(root.textContent).toContain('A assessoria perguntou');
    expect(root.textContent).not.toContain('Nova instrução');
  });

  it('a ficha mostra a conversa só como texto e traduz os registros do sistema; responde com a chave de idempotência', async () => {
    login(['CREDITOR_PORTAL_OVERVIEW', 'CREDITOR_REQUEST_SEND']);
    const harness = await RouterTestingHarness.create('/credor/aurora/pedidos/r1');
    (await expectOne(harness, (r) => r.url === '/api/creditor/v1/requests/r1')).flush(DETAIL);
    await harness.fixture.whenStable();
    harness.detectChanges();
    const root = harness.routeNativeElement!;
    expect(root.querySelector('b')).toBeNull();
    expect(root.textContent).toContain('<b>O devedor ligou</b>');
    expect(root.textContent).toContain('A assessoria começou a analisar o pedido.');
    expect(root.textContent).not.toContain('IN_ANALYSIS');

    const textarea = root.querySelector<HTMLTextAreaElement>('textarea')!;
    textarea.value = 'Foi ontem à tarde.';
    textarea.dispatchEvent(new Event('input'));
    root.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    const sent = await expectOne(harness, (r) => r.method === 'POST' && r.url === '/api/creditor/v1/requests/r1/messages');
    expect(sent.request.headers.get('Idempotency-Key')).toBeTruthy();
    expect(sent.request.body instanceof FormData).toBe(true);
    sent.flush({ ...DETAIL, item: { ...ITEM, awaitingYou: false } });
  });

  it('a nova instrução a partir da ficha do título oferece o título e o devedor; carteira e credor sempre', () => {
    expect(locationsFor('INFORMATION', true)).toEqual(['TITLE', 'CASE', 'PORTFOLIO', 'CREDITOR']);
    expect(locationsFor('INFORMATION', false)).toEqual(['PORTFOLIO', 'CREDITOR']);
    // suspender o título ou o devedor é na ficha do título (na hora, com MFA); aqui, só o pedido de carteira ou credor
    expect(locationsFor('SUSPEND', true)).toEqual(['PORTFOLIO', 'CREDITOR']);
    // situação do devedor só vale para título ou devedor
    expect(locationsFor('DEBTOR_SITUATION', false)).toEqual([]);
    expect(locationsFor('DEBTOR_SITUATION', true)).toEqual(['TITLE', 'CASE']);
  });

  it('registros do sistema na voz do credor, nunca o código', () => {
    expect(creditorSystemText('TITLE_SUSPENDED:DIRECT_NEGOTIATION')).toBe(
      'Cobrança do título suspensa na hora (estou negociando direto com o devedor).');
    expect(creditorSystemText('RESUMED:SITUATION_RESOLVED')).toBe(
      'A assessoria retomou a cobrança: a situação que motivou a suspensão foi resolvida.');
    expect(creditorSystemText('RECLASSIFIED:RESUME')).toContain('Retomar cobrança');
    expect(creditorSystemText('ALGO_NOVO')).toBe('Atualização do pedido.');
  });
});
