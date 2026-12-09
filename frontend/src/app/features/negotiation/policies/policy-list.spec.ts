import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { EMPTY } from 'rxjs';
import { fakeUser } from '../../../../testing/auth-fixtures';
import { AuthService } from '../../../core/auth/auth.service';
import { provideAppLocale } from '../../../core/config/app-locale';
import { DialogService } from '../../../shared/dialog/dialog.service';
import { PolicyCreate, PolicyList } from './policy-list';

const tick = () => new Promise((r) => setTimeout(r, 0));

describe('PolicyList — "Criar a política de cobrança" vindo da ficha do credor', () => {
  const permissions = signal<string[]>([]);
  const dialog = { open: vi.fn(() => ({ afterClosed: () => EMPTY })) };

  async function open(url: string): Promise<{ harness: RouterTestingHarness; http: HttpTestingController }> {
    TestBed.configureTestingModule({
      providers: [
        provideAppLocale(),
        provideRouter([{ path: 'negociacao/politicas', component: PolicyList }]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: DialogService, useValue: dialog },
        {
          provide: AuthService,
          useValue: {
            user: signal(fakeUser()),
            hasPermission: (p: string) => permissions().includes(p),
            hasAnyPermission: (ps: readonly string[]) => ps.some((p) => permissions().includes(p)),
          },
        },
      ],
    });
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(url);
    const http = TestBed.inject(HttpTestingController);
    for (let i = 0; i < 3; i++) {
      harness.detectChanges();
      await tick();
      http.match(() => true).forEach((r) =>
        r.flush(r.request.url.startsWith('/api/v1/negotiation/policies') ? { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 } : {}),
      );
    }
    return { harness, http };
  }

  beforeEach(() => dialog.open.mockClear());

  it('abre a criação com o credor escolhido e tira o "nova" da URL', async () => {
    permissions.set(['POLICY_AREA_VIEW', 'POLICY_VIEW', 'POLICY_MANAGE']);
    await open('/negociacao/politicas?credor=c-1&nova=1');
    expect(dialog.open).toHaveBeenCalledTimes(1);
    expect(dialog.open).toHaveBeenCalledWith(PolicyCreate, { data: { creditorId: 'c-1' } });
    const url = TestBed.inject(Router).url;
    expect(url).toContain('credor=c-1');
    expect(url).not.toContain('nova');
  });

  it('"Nova política" já vem com o credor do filtro', async () => {
    permissions.set(['POLICY_AREA_VIEW', 'POLICY_VIEW', 'POLICY_MANAGE']);
    const { harness } = await open('/negociacao/politicas?credor=c-1');
    expect(dialog.open).not.toHaveBeenCalled();
    const button = [...(harness.routeNativeElement as HTMLElement).querySelectorAll('button')].find((b) => b.textContent?.includes('Nova política'));
    button!.click();
    expect(dialog.open).toHaveBeenCalledWith(PolicyCreate, { data: { creditorId: 'c-1' } });
  });

  it('sem permissão de criar, só mostra a lista filtrada', async () => {
    permissions.set(['POLICY_AREA_VIEW', 'POLICY_VIEW']);
    await open('/negociacao/politicas?credor=c-1&nova=1');
    expect(dialog.open).not.toHaveBeenCalled();
    expect(TestBed.inject(Router).url).not.toContain('nova');
  });
});
