import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { NgbConfig, NgbModal } from '@ng-bootstrap/ng-bootstrap';
import { provideBootstrapDefaults } from '../../core/config/bootstrap.config';
import { provideBootstrapComponentDefaults } from '../../core/config/bootstrap-components.config';
import { FileDownloadService } from '../../shared/data/file-download';
import { sha256Hex } from '../../shared/util/hash';
import { CreditorSession } from '../data/creditor-session';
import { CreditorMe } from '../data/creditor.models';
import { defaultReconciliationPeriod, lastReconciliationEnd } from './creditor-reconciliation-dialog';
import { CreditorStatements } from './creditor-statements';

const EXPORT = 'CREDITOR_RECONCILIATION_EXPORT';
const STORAGE_KEY = 'gc.credor.arquivo-de-baixas.c1';

function me(permissions: string[]): CreditorMe {
  return { userId: 'u1', name: 'Ana Souza', email: 'ana@banco.test', role: 'FINANCEIRO', roleLabel: 'Financeiro', permissions,
    creditorId: 'c1', creditorName: 'Banco A', tenantSlug: 'aurora', siteSlug: null, tenantName: 'Aurora', lastLoginAt: null };
}

/** Prestação de contas do portal do credor: a ação "Arquivo de baixas" só com a permissão, e as recusas com o próximo passo. */
describe('arquivo de baixas no portal do credor', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideBootstrapDefaults(), provideBootstrapComponentDefaults(), provideHttpClient(), provideHttpClientTesting(),
        provideRouter([{ path: 'credor/:slug', children: [{ path: 'prestacao-de-contas', component: CreditorStatements }] }])],
    });
    http = TestBed.inject(HttpTestingController);
    TestBed.inject(NgbConfig).animation = false;
    try {
      localStorage.removeItem(STORAGE_KEY);
    } catch {
      // sem armazenamento no ambiente de teste
    }
  });

  afterEach(() => TestBed.inject(NgbModal).dismissAll());

  async function open(permissions: string[]): Promise<{ harness: RouterTestingHarness; root: HTMLElement }> {
    TestBed.inject(CreditorSession).start({ status: 'AUTHENTICATED', accessToken: 't', accessTokenExpiresAt: null, stepToken: null,
      me: me(permissions) });
    const harness = await RouterTestingHarness.create('/credor/aurora/prestacao-de-contas');
    http.expectOne('/api/creditor/v1/statements').flush([]);
    http.expectOne('/api/creditor/v1/statements/open-period').flush({}, { status: 500, statusText: 'Erro' });
    await harness.fixture.whenStable();
    harness.detectChanges();
    return { harness, root: harness.routeNativeElement! };
  }

  function action(root: HTMLElement): HTMLButtonElement | undefined {
    return [...root.querySelectorAll('button')].find((b) => b.textContent?.includes('Arquivo de baixas'));
  }

  async function submit(harness: RouterTestingHarness, root: HTMLElement): Promise<TestRequest> {
    action(root)!.click();
    harness.detectChanges();
    await harness.fixture.whenStable();
    document.querySelector<HTMLFormElement>('ngb-modal-window form')!.dispatchEvent(new Event('submit'));
    return http.expectOne((r) => r.url === '/api/creditor/v1/reconciliation-file');
  }

  async function dialogText(harness: RouterTestingHarness, expected: string): Promise<void> {
    await vi.waitFor(() => {
      harness.detectChanges();
      expect(document.querySelector('ngb-modal-window')!.textContent).toContain(expected);
    });
  }

  it('sem a permissão, a ação não aparece (perfil Consulta)', async () => {
    const { root } = await open(['CREDITOR_PORTAL_OVERVIEW']);
    expect(action(root)).toBeUndefined();
  });

  it('com a permissão, baixa o período padrão, confere o código e lembra o fim do período', async () => {
    const save = vi.spyOn(TestBed.inject(FileDownloadService), 'saveBlob').mockImplementation(() => undefined);
    const { harness, root } = await open(['CREDITOR_PORTAL_OVERVIEW', EXPORT]);
    const req = await submit(harness, root);
    const { from, to } = defaultReconciliationPeriod(req.request.params.get('to')!, null);
    expect(req.request.params.get('from')).toBe(from);
    expect(req.request.params.get('to')).toBe(to);
    const content = 'CABECALHO;Banco A\n';
    const hash = await sha256Hex(await new Blob([content]).arrayBuffer());
    req.flush(new Blob([content]), { headers: { 'X-Content-SHA256': hash, 'Content-Disposition': `attachment; filename="conciliacao-${from}-a-${to}.csv"` } });
    await vi.waitFor(() => {
      harness.detectChanges();
      expect(root.textContent).toContain(`conciliacao-${from}-a-${to}.csv baixado. O código de integridade confere`);
    });
    expect(save).toHaveBeenCalledOnce();
    expect(lastReconciliationEnd('c1')).toBe(to);
  });

  it('sem o cabeçalho do código de integridade, não salva e avisa', async () => {
    const save = vi.spyOn(TestBed.inject(FileDownloadService), 'saveBlob').mockImplementation(() => undefined);
    const { harness, root } = await open(['CREDITOR_PORTAL_OVERVIEW', EXPORT]);
    (await submit(harness, root)).flush(new Blob(['CABECALHO\n']));
    await dialogText(harness, 'não confere com o código de integridade e não foi salvo');
    expect(save).not.toHaveBeenCalled();
    expect(lastReconciliationEnd('c1')).toBeNull();
  });

  it('período com movimentos demais (422): pede um período menor', async () => {
    const { harness, root } = await open(['CREDITOR_PORTAL_OVERVIEW', EXPORT]);
    (await submit(harness, root)).flush(new Blob([JSON.stringify({ code: 'reconciliation.too_large', detail: 'x' })]),
      { status: 422, statusText: 'Unprocessable Entity' });
    await dialogText(harness, 'Escolha um período menor');
  });

  it('limite de uso (429): diz quanto esperar', async () => {
    const { harness, root } = await open(['CREDITOR_PORTAL_OVERVIEW', EXPORT]);
    (await submit(harness, root)).flush(new Blob([JSON.stringify({ code: 'rate_limited' })]),
      { status: 429, statusText: 'Too Many Requests', headers: { 'Retry-After': '42' } });
    await dialogText(harness, 'Aguarde 42 segundos e tente de novo');
  });

  it('período padrão: desde o último arquivo (até 366 dias) ou os últimos 30 dias', () => {
    expect(defaultReconciliationPeriod('2026-12-02', null)).toEqual({ from: '2026-11-03', to: '2026-12-02' });
    expect(defaultReconciliationPeriod('2026-12-02', '2026-11-20')).toEqual({ from: '2026-11-20', to: '2026-12-02' });
    expect(defaultReconciliationPeriod('2026-12-02', '2024-01-01')).toEqual({ from: '2025-12-02', to: '2026-12-02' });
    expect(defaultReconciliationPeriod('2026-12-02', '2027-01-01')).toEqual({ from: '2026-11-03', to: '2026-12-02' });
  });
});
