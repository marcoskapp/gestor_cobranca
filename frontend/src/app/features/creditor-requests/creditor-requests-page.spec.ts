import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { of } from 'rxjs';
import { PageResponse } from '../../shared/models/page';
import { CreditorLookup, CreditorNames } from '../organization/data/organization.lookups';
import { CreditorRequestsPage } from './creditor-requests-page';
import { CreditorRequestQueueItem } from './creditor-requests.models';

const BASE = '/api/v1/creditor-requests';

function page(content: CreditorRequestQueueItem[]): PageResponse<CreditorRequestQueueItem> {
  return { content, page: 0, size: 20, totalElements: content.length, totalPages: 1 };
}

const item: CreditorRequestQueueItem = {
  requestId: 'r1', disputeId: 'd1', protocol: 'AB12CD34', creditorId: 'c1', situation: 'AWAITING',
  awaitingAgencySince: '2026-12-07T12:00:00Z', agencyDueOn: '2026-12-09', overdue: true,
  lastMessageAt: '2026-12-07T12:00:00Z', lastCreditorMessageAt: '2026-12-07T12:00:00Z',
};

/** Fila "Mensagens dos credores" (fase C2): filtros na URL, link para a contestação e nunca o texto das mensagens. */
describe('CreditorRequestsPage', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'cobranca/mensagens-dos-credores', component: CreditorRequestsPage },
          { path: 'cobranca/contestacoes/:id', children: [] },
        ]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: CreditorNames, useValue: { resolve: (ids: string[]) => of(ids.map((value) => ({ value, label: 'Banco Fictício' }))) } },
        { provide: CreditorLookup, useValue: { search: () => of([]), resolve: () => of([]) } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  async function request(harness: RouterTestingHarness): Promise<TestRequest> {
    return vi.waitFor(() => {
      harness.detectChanges();
      return http.expectOne((r) => r.url === BASE);
    });
  }

  it('os parâmetros de "Minhas pendências" viram filtros da consulta', async () => {
    const harness = await RouterTestingHarness.create('/cobranca/mensagens-dos-credores?situacao=AWAITING&minhas=1');
    const req = await request(harness);
    expect(req.request.params.get('situation')).toBe('AWAITING');
    expect(req.request.params.get('mine')).toBe('true');
    expect(req.request.params.get('overdue')).toBeNull();
    req.flush(page([item]));
    await harness.fixture.whenStable();
    harness.detectChanges();

    const root = harness.routeNativeElement!;
    expect(root.textContent).toContain('Contestação AB12CD34');
    expect(root.textContent).toContain('Banco Fictício');
    expect(root.textContent).toContain('(vencido)');
    expect(root.textContent).toContain('Sem resposta');
    // o link abre a contestação direto no bloco das mensagens do credor
    const link = root.querySelector<HTMLAnchorElement>('a[href="/cobranca/contestacoes/d1#mensagens-do-credor"]');
    expect(link).not.toBeNull();
  });

  it('sem filtros: consulta tudo e mostra o vazio com o próximo passo', async () => {
    const harness = await RouterTestingHarness.create('/cobranca/mensagens-dos-credores');
    const req = await request(harness);
    expect(req.request.params.get('situation')).toBeNull();
    expect(req.request.params.get('mine')).toBeNull();
    req.flush(page([]));
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(harness.routeNativeElement!.textContent).toContain('Nenhuma mensagem de credor com estes filtros.');
  });
});
