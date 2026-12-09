import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { fakeUser } from '../../../../../testing/auth-fixtures';
import { AuthService } from '../../../../core/auth/auth.service';
import { provideAppLocale } from '../../../../core/config/app-locale';
import { CreditorDetail } from './creditor-detail';

const tick = () => new Promise((r) => setTimeout(r, 0));

const CREDITOR = { id: 'c-1', legalName: 'Tubos Exemplo S.A.', tradeName: 'Tubos Exemplo', document: '11222333000181', status: 'ACTIVE' };

function page(content: unknown[]) {
  return { content, page: 0, size: 100, totalElements: content.length, totalPages: 1 };
}

describe('CreditorDetail — Relacionados (política de cobrança e portal de autonegociação)', () => {
  const permissions = signal<string[]>([]);
  let fixture: ComponentFixture<CreditorDetail>;
  let requested: string[];

  async function render(policies: unknown[], portals: unknown[]): Promise<void> {
    TestBed.configureTestingModule({
      providers: [
        provideAppLocale(),
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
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
    requested = [];
    const http = TestBed.inject(HttpTestingController);
    const reply = (r: TestRequest) => {
      const url = r.request.url;
      requested.push(url);
      if (url === '/api/v1/creditors/c-1') r.flush(CREDITOR);
      else if (url === '/api/v1/negotiation/policies') r.flush(page(policies));
      else if (url === '/api/v1/portal/configurations') r.flush(portals);
      else r.flush([]);
    };
    fixture = TestBed.createComponent(CreditorDetail);
    fixture.componentRef.setInput('id', 'c-1');
    for (let i = 0; i < 4; i++) {
      fixture.detectChanges();
      await tick();
      http.match(() => true).forEach(reply);
    }
    fixture.detectChanges();
  }

  const related = () =>
    [...(fixture.nativeElement as HTMLElement).querySelectorAll<HTMLAnchorElement>('app-related-records a')].map((a) => ({
      href: a.getAttribute('href'),
      text: a.textContent?.trim(),
    }));

  afterEach(() => fixture?.destroy());

  it('liga a política vigente, todas as versões e o portal do credor', async () => {
    permissions.set(['ORGANIZATION_AREA_VIEW', 'CREDITOR_VIEW', 'POLICY_AREA_VIEW', 'POLICY_VIEW', 'PORTAL_MANAGE']);
    await render(
      [
        { id: 'pol-1', creditorId: 'c-1', version: 1, name: 'Política', status: 'PUBLISHED', effectiveFrom: '2026-01-01', effectiveTo: null, retiredAt: null },
        { id: 'pol-2', creditorId: 'c-1', version: 2, name: 'Política', status: 'DRAFT', effectiveFrom: null, effectiveTo: null, retiredAt: null },
      ],
      [
        { id: 'cfg-9', creditorId: 'c-9', displayName: 'Outro credor', enabled: true },
        { id: 'cfg-1', creditorId: 'c-1', displayName: 'Tubos Exemplo', enabled: false },
      ],
    );
    expect(related()).toEqual([
      { href: '/negociacao/politicas/pol-1', text: 'v1 · Política' },
      { href: '/negociacao/politicas?credor=c-1', text: 'Todas as versões' },
      { href: '/autonegociacao/cfg-1', text: 'Tubos Exemplo' },
    ]);
    expect((fixture.nativeElement as HTMLElement).querySelector('app-related-records')?.textContent).toContain('Inativo');
  });

  it('sem política nem portal, oferece criar a quem pode', async () => {
    permissions.set(['ORGANIZATION_AREA_VIEW', 'CREDITOR_VIEW', 'POLICY_AREA_VIEW', 'POLICY_VIEW', 'POLICY_MANAGE', 'PORTAL_MANAGE']);
    await render([], []);
    expect(related()).toEqual([
      { href: '/negociacao/politicas?credor=c-1&nova=1', text: 'Criar a política de cobrança' },
      { href: '/autonegociacao/novo?credor=c-1', text: 'Configurar o portal de autonegociação' },
    ]);
  });

  it('só consulta a política: sem política, não oferece criar', async () => {
    permissions.set(['ORGANIZATION_AREA_VIEW', 'CREDITOR_VIEW', 'POLICY_AREA_VIEW', 'POLICY_VIEW']);
    await render([], []);
    expect(requested).not.toContain('/api/v1/portal/configurations');
    expect(related()).toEqual([]);
  });

  it('só com o portal: não consulta a política e mostra só o portal', async () => {
    permissions.set(['ORGANIZATION_AREA_VIEW', 'CREDITOR_VIEW', 'PORTAL_MANAGE']);
    await render([], [{ id: 'cfg-1', creditorId: 'c-1', displayName: 'Tubos Exemplo', enabled: true }]);
    expect(requested).not.toContain('/api/v1/negotiation/policies');
    expect(related()).toEqual([{ href: '/autonegociacao/cfg-1', text: 'Tubos Exemplo' }]);
  });

  it('sem as permissões dos destinos, não consulta política nem portal e o cartão não aparece', async () => {
    permissions.set(['ORGANIZATION_AREA_VIEW', 'CREDITOR_VIEW']);
    await render([], []);
    expect(requested).not.toContain('/api/v1/negotiation/policies');
    expect(requested).not.toContain('/api/v1/portal/configurations');
    expect(related()).toEqual([]);
  });
});
