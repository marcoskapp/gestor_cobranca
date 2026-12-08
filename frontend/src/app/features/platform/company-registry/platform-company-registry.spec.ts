import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Subject } from 'rxjs';
import { AuthService } from '../../../core/auth/auth.service';
import { provideAppLocale } from '../../../core/config/app-locale';
import { NotificationService } from '../../../core/notification/notification.service';
import { DialogService } from '../../../shared/dialog/dialog.service';
import { CompanyRegistryMonthView, CompanyRegistryOverview, CompanyRegistryRequestView } from '../data/company-registry.models';
import { activeShare, failureLabel, monthProblem, releaseBlockedText, requestOutcome, shortMonth } from './company-registry.labels';
import { PlatformCompanyRegistry } from './platform-company-registry';

const BASE = '/api/v1/platform/company-registry';

const month = (overrides: Partial<CompanyRegistryMonthView> = {}): CompanyRegistryMonthView => ({
  id: 's-11', referenceMonth: '2026-11', status: 'ACTIVE',
  counts: { read: 60_000_000, rejected: 10, loaded: 59_000_000, active: 22_656_000, withoutNature: 0 },
  failureStep: null, failureCode: null, updatedAt: '2026-11-20T23:30:00Z', discoveredAt: '2026-11-20T23:00:00Z',
  validatedAt: '2026-11-20T23:20:00Z', activatedAt: '2026-11-20T23:30:00Z', retiredAt: null, discardedAt: null,
  released: false, actions: [], releaseBlocked: null,
  ...overrides,
});

const request = (overrides: Partial<CompanyRegistryRequestView> = {}): CompanyRegistryRequestView => ({
  id: 'r-1', action: 'RETRY', snapshotId: 's-12', referenceMonth: '2026-12', requestedAt: '2026-12-08T10:00:00Z',
  expiresAt: '2026-12-09T10:00:00Z', status: 'REFUSED', result: 'LIMIT_EXCEEDED', appliedAt: '2026-12-08T10:01:00Z', requestedByMe: false,
  ...overrides,
});

const overview = (overrides: Partial<CompanyRegistryOverview> = {}): CompanyRegistryOverview => ({
  jobEnabled: true,
  windowStart: '20:30',
  windowEnd: '00:05',
  months: [
    month({ id: 's-12', referenceMonth: '2026-12', status: 'REJECTED', failureStep: 'validation', failureCode: 'ACTIVE_SHARE', activatedAt: null,
      validatedAt: null, actions: ['RETRY', 'RELEASE'] }),
    month({ actions: ['ROLLBACK'], released: true }),
    month({ id: 's-10', referenceMonth: '2026-10', status: 'RETIRED', retiredAt: '2026-11-20T23:30:00Z' }),
  ],
  pending: null,
  requests: [request()],
  ...overrides,
});

describe('base do CNPJ: rótulos', () => {
  it('mês, percentual de ativos, falha e resultado em texto amigável (nunca o código cru)', () => {
    expect(shortMonth('2026-11')).toBe('11/2026');
    expect(activeShare(month())).toBe('38,4%');
    expect(activeShare(month({ counts: { read: 0, rejected: 0, loaded: 0, active: 0, withoutNature: 0 } }))).toBeNull();
    expect(monthProblem(month({ status: 'REJECTED', failureStep: 'validation', failureCode: 'TOO_FEW_ROWS' })))
      .toBe('Recusado na conferência automática: menos estabelecimentos que o esperado em relação ao mês em uso.');
    expect(monthProblem(month({ status: 'FAILED', failureStep: 'download', failureCode: 'CODIGO_NOVO' })))
      .toBe('Falhou ao baixar os arquivos da Receita: falha técnica (detalhes nos registros da carga).');
    expect(failureLabel('CODIGO_NOVO')).not.toContain('CODIGO_NOVO');
    expect(releaseBlockedText(month({ releaseBlocked: 'TOO_MANY_REJECTED' }))).toContain('muitas linhas fora do padrão');
    expect(requestOutcome(request({ status: 'PENDING', result: null }))).toBeNull();
    expect(requestOutcome(request())).toBe('O mês passa dos limites da liberação');
    expect(requestOutcome(request({ status: 'APPLIED', result: 'OUTRO' }))).toBe('Aplicado');
  });
});

describe('tela da base do CNPJ', () => {
  let http: HttpTestingController;
  const permissions = signal<string[]>([]);
  const opened: { data: unknown; closed: Subject<unknown>; stale: boolean }[] = [];
  const success = vi.fn();

  beforeEach(() => {
    opened.length = 0;
    success.mockReset();
    TestBed.configureTestingModule({
      providers: [
        provideAppLocale(),
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { user: signal(null), hasPermission: (p: string) => permissions().includes(p), hasAnyPermission: (ps: readonly string[]) => ps.some((p) => permissions().includes(p)) } },
        { provide: NotificationService, useValue: { success, error: vi.fn(), info: vi.fn(), warning: vi.fn() } },
        {
          provide: DialogService,
          useValue: {
            open: (_: unknown, config: { data: unknown }) => {
              const entry = { data: config.data, closed: new Subject<unknown>(), stale: false };
              opened.push(entry);
              return { afterClosed: () => entry.closed.asObservable(), get componentInstance() { return { stale: () => entry.stale }; } };
            },
          },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function settle<T>(fixture: ComponentFixture<T>): Promise<void> {
    for (let i = 0; i < 3; i++) {
      fixture.detectChanges();
      await new Promise((resolve) => setTimeout(resolve, 0));
    }
    fixture.detectChanges();
  }

  async function render(o: CompanyRegistryOverview = overview()): Promise<ComponentFixture<PlatformCompanyRegistry>> {
    const fixture = TestBed.createComponent(PlatformCompanyRegistry);
    await settle(fixture);
    http.expectOne(BASE).flush(o);
    await settle(fixture);
    return fixture;
  }

  const rows = (el: HTMLElement) => [...el.querySelectorAll('app-data-table')][0].querySelectorAll('tbody tr');
  const actionButtons = (el: HTMLElement) => [...el.querySelectorAll('button[data-tour="registry-action"]')] as HTMLButtonElement[];

  it('só consulta: meses com selos, contagens e motivos amigáveis, histórico, e nenhum botão de ação', async () => {
    permissions.set(['PLATFORM_COMPANY_REGISTRY_VIEW']);
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    const text = el.textContent ?? '';
    expect(text).toContain('Base do CNPJ');
    expect(text).toContain('20:30 às 00:05');
    expect(text).not.toContain('não está configurada');
    const r = rows(el);
    expect(r.length).toBe(3);
    expect(r[0].textContent).toContain('12/2026');
    expect(r[0].textContent).toContain('Recusado');
    expect(r[0].textContent).toContain('proporção de estabelecimentos ativos fora do normal');
    expect(r[0].textContent).not.toContain('ACTIVE_SHARE');
    expect(r[1].textContent).toContain('Em uso');
    expect(r[1].textContent).toContain('Liberado pela plataforma');
    expect(r[1].textContent).toContain('59.000.000 carregados');
    expect(r[1].textContent).toContain('38,4%');
    expect(r[2].textContent).toContain('Anterior');
    expect(text).toContain('Pedidos recentes');
    expect(text).toContain('O mês passa dos limites da liberação');
    expect(text).not.toContain('LIMIT_EXCEEDED');
    expect(actionButtons(el).length).toBe(0);
  });

  it('quem gerencia vê só as ações do mês; o pedido abre o diálogo e, ao concluir, recarrega a tela', async () => {
    permissions.set(['PLATFORM_COMPANY_REGISTRY_VIEW', 'PLATFORM_COMPANY_REGISTRY_MANAGE']);
    const fixture = await render();
    const el = fixture.nativeElement as HTMLElement;
    const r = rows(el);
    const labels = (row: Element) => [...row.querySelectorAll('button[data-tour="registry-action"]')].map((b) => b.textContent?.trim());
    expect(labels(r[0])).toEqual(['Liberar', 'Tentar de novo']);
    expect(labels(r[1])).toEqual(['Voltar ao mês anterior']);
    expect(labels(r[2])).toEqual([]);
    expect(actionButtons(el)[0].getAttribute('aria-label')).toBe('Liberar — mês 12/2026');

    actionButtons(el)[0].click();
    expect(opened[0].data).toEqual(expect.objectContaining({ action: 'RELEASE', windowStart: '20:30', windowEnd: '00:05' }));
    expect((opened[0].data as { month: CompanyRegistryMonthView }).month.id).toBe('s-12');
    opened[0].closed.next(request({ status: 'PENDING', result: null }));
    opened[0].closed.complete();
    expect(success).toHaveBeenCalled();
    await settle(fixture);
    http.expectOne(BASE).flush(overview());
    await settle(fixture);

    // mês mudado no servidor: fecha sem resultado e a tela recarrega
    actionButtons(el)[1].click();
    opened[1].stale = true;
    opened[1].closed.next(undefined);
    opened[1].closed.complete();
    await settle(fixture);
    http.expectOne(BASE).flush(overview());
    await settle(fixture);

    // cancelado: sem recarga
    actionButtons(el)[1].click();
    opened[2].closed.next(undefined);
    opened[2].closed.complete();
    await settle(fixture);
    http.expectNone(BASE);
  });

  it('pedido pendente em destaque e ações ocultas enquanto a carga não o aplica', async () => {
    permissions.set(['PLATFORM_COMPANY_REGISTRY_VIEW', 'PLATFORM_COMPANY_REGISTRY_MANAGE']);
    const pending = request({ action: 'ROLLBACK', referenceMonth: '2026-11', status: 'PENDING', result: null, appliedAt: null, requestedByMe: true });
    const fixture = await render(overview({ pending, requests: [pending], jobEnabled: false }));
    const el = fixture.nativeElement as HTMLElement;
    const card = el.querySelector('[data-tour="registry-pending"]')!;
    expect(card.textContent).toContain('Voltar ao mês anterior');
    expect(card.textContent).toContain('11/2026');
    expect(card.textContent).toContain('feito por você');
    expect(card.textContent).toContain('expira em');
    expect(el.textContent).toContain('A carga da base não está configurada nesta instalação');
    expect(actionButtons(el).length).toBe(0);
  });

  it('carga desligada: nenhuma ação, mesmo com a permissão e ações no mês', async () => {
    permissions.set(['PLATFORM_COMPANY_REGISTRY_VIEW', 'PLATFORM_COMPANY_REGISTRY_MANAGE']);
    const rejected = month({ id: 's-12', referenceMonth: '2026-12', status: 'REJECTED', actions: ['RELEASE', 'RETRY'] });
    const fixture = await render(overview({ months: [rejected], jobEnabled: false }));
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('não é possível pedir ações');
    expect(actionButtons(el).length).toBe(0);
  });

  it('mês recusado além dos limites: o motivo aparece em texto, sem botão de liberar', async () => {
    permissions.set(['PLATFORM_COMPANY_REGISTRY_VIEW', 'PLATFORM_COMPANY_REGISTRY_MANAGE']);
    const blocked = month({ id: 's-12', referenceMonth: '2026-12', status: 'REJECTED', failureStep: 'validation', failureCode: 'TOO_FEW_ROWS',
      releaseBlocked: 'TOO_FEW_ROWS', actions: ['RETRY'] });
    const fixture = await render(overview({ months: [blocked] }));
    const el = fixture.nativeElement as HTMLElement;
    expect(rows(el)[0].textContent).toContain('Não pode ser liberado');
    expect(actionButtons(el).map((b) => b.textContent?.trim())).toEqual(['Tentar de novo']);
  });

  it('sem meses: estado vazio; erro: tentar de novo', async () => {
    permissions.set(['PLATFORM_COMPANY_REGISTRY_VIEW']);
    const fixture = await render(overview({ months: [], requests: [] }));
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Nenhum mês carregado ainda');

    const failing = TestBed.createComponent(PlatformCompanyRegistry);
    await settle(failing);
    http.expectOne(BASE).flush({}, { status: 500, statusText: 'Erro' });
    await settle(failing);
    const fe = failing.nativeElement as HTMLElement;
    const retry = [...fe.querySelectorAll('button')].find((b) => b.textContent?.includes('Tentar novamente'))!;
    expect(retry).toBeDefined();
    retry.click();
    await settle(failing);
    http.expectOne(BASE).flush(overview());
    await settle(failing);
    expect(rows(fe).length).toBe(3);
  });
});
