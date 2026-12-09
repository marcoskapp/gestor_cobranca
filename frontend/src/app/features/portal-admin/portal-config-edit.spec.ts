import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { FormControl } from '@angular/forms';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { fakeUser } from '../../../testing/auth-fixtures';
import { AuthService } from '../../core/auth/auth.service';
import { provideAppLocale } from '../../core/config/app-locale';
import { PortalAdminApi, PortalConfigurationView } from './data/portal-admin.api';
import { PortalConfigEdit } from './portal-config-edit';

function config(overrides: Partial<PortalConfigurationView> = {}): PortalConfigurationView {
  return {
    id: 'cfg-1', creditorId: 'cred-1', slug: 'tigre', enabled: true, displayName: 'Tigre', primaryColor: '#1D4E89',
    accentColor: '#0B6E4F', hasLogo: false, logoSha256: null, portfolioIds: [], otpChannels: ['EMAIL'],
    knowledgeChallenge: 'NONE', linkValidityHours: 48, privacyNoticeVersion: 1, privacyNoticeText: 'Aviso de privacidade fictício.',
    supportText: null, publicUrl: '/portal/tigre', updatedAt: '2026-12-08T11:47:37Z', version: 0,
    ...overrides,
  };
}

describe('PortalConfigEdit — aviso de portal ativo sem carteira', () => {
  let fixture: ComponentFixture<PortalConfigEdit>;

  async function render(view: PortalConfigurationView): Promise<void> {
    TestBed.configureTestingModule({
      providers: [
        provideAppLocale(),
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: PortalAdminApi,
          useValue: {
            get: () => of(view),
            funnel: () => of(undefined),
            sessions: () => of({ content: [], page: 0, size: 10, totalElements: 0, totalPages: 0 }),
          },
        },
      ],
    });
    fixture = TestBed.createComponent(PortalConfigEdit);
    fixture.componentRef.setInput('id', view.id);
    await settle();
  }

  /** Deixa o effect de carga rodar e responde as consultas dos seletores (nomes de credor e carteiras). */
  async function settle(): Promise<void> {
    const http = TestBed.inject(HttpTestingController);
    for (let i = 0; i < 3; i++) {
      fixture.detectChanges();
      await fixture.whenStable();
      http.match(() => true).forEach((r) => r.flush([]));
    }
    fixture.detectChanges();
  }

  function warning(): HTMLElement | null {
    return (fixture.nativeElement as HTMLElement).querySelector('[data-testid="no-portfolio-warning"]');
  }

  function enabledSwitch(): HTMLInputElement {
    return (fixture.nativeElement as HTMLElement).querySelector('#portal-enabled') as HTMLInputElement;
  }

  function portfolioControl(): FormControl<string[]> {
    return (fixture.componentInstance as unknown as { portfolioControl: FormControl<string[]> }).portfolioControl;
  }

  afterEach(() => {
    // nenhuma consulta além das já respondidas (pega consulta extra ou em laço)
    TestBed.inject(HttpTestingController).verify();
    fixture?.destroy();
  });

  it('avisa quando o portal ativo não tem carteira e liga o aviso ao switch', async () => {
    await render(config());
    expect(warning()?.textContent).toContain('Sem carteira habilitada, nenhum devedor consegue entrar');
    expect(warning()?.closest('[role="status"]')).not.toBeNull();
    expect(enabledSwitch().getAttribute('aria-describedby')).toBe('no-portfolio-warning');
  });

  it('não avisa quando o portal ativo tem carteira habilitada', async () => {
    await render(config({ portfolioIds: ['port-1'] }));
    expect(warning()).toBeNull();
    expect(enabledSwitch().hasAttribute('aria-describedby')).toBe(false);
  });

  it('não avisa quando o portal está inativo, e avisa ao ativar pelo switch', async () => {
    await render(config({ enabled: false }));
    expect(warning()).toBeNull();

    enabledSwitch().click();
    await settle();
    expect(warning()).not.toBeNull();
    expect(enabledSwitch().getAttribute('aria-describedby')).toBe('no-portfolio-warning');
  });

  it('o aviso some ao escolher uma carteira', async () => {
    await render(config());
    const region = warning()?.closest('[role="status"]');
    expect(region).toBeTruthy();

    portfolioControl().setValue(['port-1']);
    await settle();
    expect(warning()).toBeNull();
    expect(enabledSwitch().hasAttribute('aria-describedby')).toBe(false);
    // a mesma região de status continua na tela para anunciar o aviso quando ele voltar
    expect(region?.isConnected).toBe(true);
  });
});

describe('PortalConfigEdit — atalhos para o que é configurado em outras telas', () => {
  let fixture: ComponentFixture<PortalConfigEdit>;
  const permissions = signal<string[]>([]);
  let requested: string[];

  async function render(id: string, policies: unknown[], query: { credor?: string } = {}): Promise<void> {
    requested = [];
    TestBed.configureTestingModule({
      providers: [
        provideAppLocale(),
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: AuthService,
          useValue: { user: signal(fakeUser()), hasPermission: (p: string) => permissions().includes(p), hasAnyPermission: (ps: readonly string[]) => ps.some((p) => permissions().includes(p)) },
        },
        {
          provide: PortalAdminApi,
          useValue: {
            get: () => of(config()),
            funnel: () => of(undefined),
            sessions: () => of({ content: [], page: 0, size: 10, totalElements: 0, totalPages: 0 }),
          },
        },
      ],
    });
    fixture = TestBed.createComponent(PortalConfigEdit);
    fixture.componentRef.setInput('id', id);
    if (query.credor) {
      fixture.componentRef.setInput('credor', query.credor);
    }
    const http = TestBed.inject(HttpTestingController);
    // sem whenStable: a consulta da política só sai depois de o credor ser conhecido e ficaria pendente na espera
    for (let i = 0; i < 5; i++) {
      fixture.detectChanges();
      await new Promise((r) => setTimeout(r, 0));
      http.match(() => true).forEach((r) => {
        const url = r.request.url;
        requested.push(url);
        if (url === '/api/v1/negotiation/policies') r.flush({ content: policies, page: 0, size: 100, totalElements: policies.length, totalPages: 1 });
        else if (url.startsWith('/api/v1/creditors/')) r.flush({ id: url.split('/').pop(), legalName: 'Tubos Exemplo S.A.', tradeName: 'Tubos Exemplo' });
        else r.flush([]);
      });
    }
    fixture.detectChanges();
  }

  const links = () =>
    [...(fixture.nativeElement as HTMLElement).querySelectorAll<HTMLAnchorElement>('app-config-link a')].map((a) => ({
      href: a.getAttribute('href'),
      text: a.textContent?.trim(),
      blank: a.target === '_blank',
    }));

  afterEach(() => {
    TestBed.inject(HttpTestingController).verify();
    fixture?.destroy();
  });

  it('ficha e carteiras do credor, política vigente e perfil de alçada do portal, todos em nova aba', async () => {
    permissions.set(['PORTAL_MANAGE', 'ORGANIZATION_AREA_VIEW', 'CREDITOR_VIEW', 'PORTFOLIO_VIEW', 'POLICY_AREA_VIEW', 'POLICY_VIEW', 'AUTHORITY_MANAGE']);
    await render('cfg-1', [{ id: 'pol-3', creditorId: 'cred-1', version: 3, name: 'Política Tigre', status: 'PUBLISHED', effectiveFrom: '2026-01-01', effectiveTo: null, retiredAt: null }]);
    expect(links()).toEqual([
      { href: '/organizacao/credores/cred-1', text: 'Ficha do credor (abre em nova aba)', blank: true },
      { href: '/organizacao/carteiras?credor=cred-1', text: 'Carteiras do credor (abre em nova aba)', blank: true },
      { href: '/negociacao/politicas/pol-3', text: 'Política de cobrança v3 (vigente) (abre em nova aba)', blank: true },
      { href: '/negociacao/alcadas', text: 'Perfis de alçada (abre em nova aba)', blank: true },
    ]);
    expect((fixture.nativeElement as HTMLElement).querySelector('[data-testid="no-policy-warning"]')).toBeNull();
  });

  it('sem versão vigente, avisa que o portal não oferece condições', async () => {
    permissions.set(['PORTAL_MANAGE', 'POLICY_AREA_VIEW', 'POLICY_VIEW']);
    await render('cfg-1', [{ id: 'pol-1', creditorId: 'cred-1', version: 1, name: 'Política', status: 'DRAFT', effectiveFrom: null, effectiveTo: null, retiredAt: null }]);
    expect(links()[0]?.text).toBe('Política de cobrança v1 (rascunho, ainda não publicada) (abre em nova aba)');
    const warning = (fixture.nativeElement as HTMLElement).querySelector('[data-testid="no-policy-warning"]');
    expect(warning?.textContent).toContain('não tem política de cobrança vigente');
    expect(warning?.closest('[role="status"]')).not.toBeNull();
  });

  it('só com a consulta da política, sem política: nem "Criar" nem consulta a mais', async () => {
    permissions.set(['PORTAL_MANAGE', 'POLICY_AREA_VIEW', 'POLICY_VIEW']);
    await render('cfg-1', []);
    expect(links()).toEqual([]);
  });

  it('sem política, oferece a criação a quem pode criar', async () => {
    permissions.set(['PORTAL_MANAGE', 'POLICY_AREA_VIEW', 'POLICY_VIEW', 'POLICY_MANAGE']);
    await render('cfg-1', []);
    expect(links()).toEqual([{ href: '/negociacao/politicas?credor=cred-1&nova=1', text: 'Criar a política de cobrança (abre em nova aba)', blank: true }]);
  });

  it('sem as permissões dos destinos, nenhum atalho nem consulta da política', async () => {
    permissions.set(['PORTAL_MANAGE']);
    await render('cfg-1', []);
    expect(links()).toEqual([]);
    expect(requested).not.toContain('/api/v1/negotiation/policies');
    expect((fixture.nativeElement as HTMLElement).querySelector('[data-testid="portal-related-config"]')).toBeNull();
  });

  it('"Configurar portal" vindo da ficha do credor já chega com o credor escolhido', async () => {
    permissions.set(['PORTAL_MANAGE', 'ORGANIZATION_AREA_VIEW', 'CREDITOR_VIEW']);
    await render('novo', [], { credor: 'cred-7' });
    const component = fixture.componentInstance as unknown as { creditorControl: FormControl<string[]>; form: { controls: { displayName: FormControl<string> } } };
    expect(component.creditorControl.value).toEqual(['cred-7']);
    // o nome exibido começa com o nome do credor
    expect(component.form.controls.displayName.value).toBe('Tubos Exemplo');
    expect(links()[0]?.href).toBe('/organizacao/credores/cred-7');
  });
});
