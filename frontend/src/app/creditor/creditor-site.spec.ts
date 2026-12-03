import { Component } from '@angular/core';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, Routes, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import RESERVED from './creditor-site-reserved.json';
import { creditorPages, creditorSessionGuard } from './creditor.routes';
import { CREDITOR_RESERVED_SEGMENTS, brandColor, creditorSiteMatch, isSiteSegment } from './data/creditor-address';
import { CreditorLinkToken } from './data/creditor-link-token';
import { CreditorSession } from './data/creditor-session';
import { CreditorMe } from './data/creditor.models';
import { CreditorLayout } from './layout/creditor-layout';
import { CreditorActivation } from './pages/creditor-activation';
import { CreditorLogin } from './pages/creditor-login';

@Component({ template: '<p>conteúdo</p>' })
class Blank {}

function me(siteSlug: string | null): CreditorMe {
  return { userId: 'u1', name: 'Ana', email: 'ana@b.test', role: 'FINANCEIRO', roleLabel: 'Financeiro', permissions: [],
    creditorId: 'c1', creditorName: 'Banco A', tenantSlug: 'aurora', tenantName: 'Aurora', lastLoginAt: null, siteSlug };
}

/** As duas moldaduras, como em `CREDITOR_ROUTES`, com páginas de teste. */
function routes(pages: Routes): Routes {
  return [{
    path: 'credor/:slug',
    children: [
      { path: ':site', canMatch: [creditorSiteMatch], component: CreditorLayout, children: pages },
      { path: '', component: CreditorLayout, children: pages },
    ],
  }];
}

describe('endereço do credor no portal do credor', () => {
  it('todo primeiro segmento de rota do portal está reservado (nunca vira endereço de credor)', () => {
    const first = creditorPages().map((r) => r.path ?? '').filter((p) => p && p !== '**').map((p) => p.split('/')[0]!);
    expect(first.length).toBeGreaterThan(5);
    for (const segment of first) {
      expect(RESERVED, `rota "${segment}" sem reserva em creditor-site-reserved.json`).toContain(segment);
    }
    expect(CREDITOR_RESERVED_SEGMENTS.size).toBe(RESERVED.length);
  });

  it('segmento de endereço: formato do servidor e fora das rotas do portal', () => {
    expect(isSiteSegment('banco-horizonte-7k2p')).toBe(true);
    expect(isSiteSegment('entrar')).toBe(false);
    expect(isSiteSegment('inicio')).toBe(false);
    expect(isSiteSegment('ab')).toBe(false);
    expect(isSiteSegment('Banco')).toBe(false);
    expect(isSiteSegment('banco--a')).toBe(false);
    expect(isSiteSegment(undefined)).toBe(false);
  });

  it('cor da marca só em #RRGGBB maiúsculo; qualquer outra coisa é neutra (sem injeção de estilo)', () => {
    expect(brandColor('#1F4E79')).toBe('#1F4E79');
    expect(brandColor('#1f4e79')).toBeNull();
    expect(brandColor('#fff')).toBeNull();
    expect(brandColor('red;background:url(x)')).toBeNull();
    expect(brandColor('#1F4E79;background:url(https://x.test/a.png)')).toBeNull();
    expect(brandColor('var(--x)')).toBeNull();
    expect(brandColor(null)).toBeNull();
  });
});

describe('moldura com a marca do credor', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(),
        provideRouter(routes([{ path: 'entrar', component: Blank }, { path: 'inicio', canActivate: [creditorSessionGuard], component: Blank }]))],
    });
    http = TestBed.inject(HttpTestingController);
  });

  async function open(url: string): Promise<RouterTestingHarness> {
    return RouterTestingHarness.create(url);
  }

  const host = (harness: RouterTestingHarness) =>
    (harness.fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('app-creditor-layout')!;

  it('no endereço do credor: logotipo versionado, nome e cores por variável CSS', async () => {
    const harness = await open('/credor/aurora/banco-a/entrar');
    http.expectOne('/api/creditor/v1/sites/aurora/banco-a').flush({ name: 'Aurora Cobranças',
      brand: { creditorName: 'Banco A', primaryColor: '#1F4E79', accentColor: '#0E7C66', logoVersion: 'abc123def456' } });
    await harness.fixture.whenStable();
    harness.detectChanges();
    const el = host(harness);
    expect(el.classList).toContain('cr--branded');
    expect(el.style.getPropertyValue('--creditor-primary')).toBe('#1F4E79');
    expect(el.style.getPropertyValue('--creditor-accent')).toBe('#0E7C66');
    const img = el.querySelector<HTMLImageElement>('img.cr__logo')!;
    expect(img.getAttribute('src')).toBe('/api/creditor/v1/sites/aurora/banco-a/logo?v=abc123def456');
    // decorativo: o nome do credor já está no texto ao lado
    expect(img.getAttribute('alt')).toBe('');
    expect(el.querySelector('.cr__tenant')!.textContent).toContain('Banco A');
    expect(el.textContent).toContain('Portal do credor · Aurora Cobranças');
  });

  it('cor fora do formato não vira estilo: a moldura fica neutra', async () => {
    const harness = await open('/credor/aurora/banco-a/entrar');
    http.expectOne('/api/creditor/v1/sites/aurora/banco-a').flush({ name: 'Aurora Cobranças',
      brand: { creditorName: 'Banco A', primaryColor: 'red;background:url(x)', accentColor: '#0E7C66', logoVersion: null } });
    await harness.fixture.whenStable();
    harness.detectChanges();
    const el = host(harness);
    expect(el.classList).not.toContain('cr--branded');
    expect(el.style.getPropertyValue('--creditor-primary')).toBe('');
    expect(el.getAttribute('style') ?? '').not.toContain('url(');
    expect(el.querySelector('img')).toBeNull();
  });

  it('endereço sem marca (desconhecido, sem portal) mostra a marca neutra da assessoria', async () => {
    const harness = await open('/credor/aurora/qualquer-um/entrar');
    http.expectOne('/api/creditor/v1/sites/aurora/qualquer-um').flush({ name: 'Aurora Cobranças', brand: null });
    await harness.fixture.whenStable();
    harness.detectChanges();
    const el = host(harness);
    expect(el.classList).not.toContain('cr--branded');
    expect(el.textContent).toContain('Aurora Cobranças');
  });

  it('endereço da assessoria continua neutro (rota reservada não vira credor)', async () => {
    const harness = await open('/credor/aurora/entrar');
    http.expectOne('/api/creditor/v1/sites/aurora').flush({ slug: 'aurora', name: 'Aurora Cobranças' });
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(host(harness).classList).not.toContain('cr--branded');
  });

  it('sessão de outro credor vai para o mesmo caminho no endereço do credor da sessão', async () => {
    TestBed.inject(CreditorSession).start({ status: 'AUTHENTICATED', accessToken: 't', accessTokenExpiresAt: null, stepToken: null,
      me: me('banco-b') });
    const harness = await open('/credor/aurora/banco-a/inicio?periodo=este-ano');
    http.match(() => true).forEach((r) => r.flush({ name: 'Aurora', brand: null }));
    expect(TestBed.inject(Router).url).toBe('/credor/aurora/banco-b/inicio?periodo=este-ano');
    harness.detectChanges();
  });

  it('sessão do credor com endereço próprio sai do endereço neutro para o dele', async () => {
    TestBed.inject(CreditorSession).start({ status: 'AUTHENTICATED', accessToken: 't', accessTokenExpiresAt: null, stepToken: null,
      me: me('banco-a') });
    await open('/credor/aurora/inicio');
    http.match(() => true).forEach((r) => r.flush({ name: 'Aurora', brand: null }));
    expect(TestBed.inject(Router).url).toBe('/credor/aurora/banco-a/inicio');
  });
});

describe('entrada e ativação no endereço do credor', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(),
        provideRouter([{ path: 'credor/:slug', children: [
          { path: ':site', canMatch: [creditorSiteMatch], children: [{ path: 'entrar', component: CreditorLogin }, { path: 'ativar', component: CreditorActivation }] },
          { path: '', children: [{ path: 'entrar', component: CreditorLogin }, { path: 'ativar', component: CreditorActivation }] },
        ] }])],
    });
    http = TestBed.inject(HttpTestingController);
  });

  function type(root: HTMLElement, selector: string, value: string): void {
    const input = root.querySelector<HTMLInputElement>(selector)!;
    input.value = value;
    input.dispatchEvent(new Event('input'));
  }

  it('a entrada pelo endereço do credor manda o endereço; a sessão abre no endereço do credor dela', async () => {
    const harness = await RouterTestingHarness.create('/credor/aurora/banco-a/entrar');
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const root = harness.routeNativeElement!;
    type(root, 'input[type="email"]', 'ana@banco-a.test');
    type(root, 'input[type="password"]', 'Senha-forte-123!');
    root.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    const login = http.expectOne('/api/creditor/v1/auth/login');
    expect(login.request.body).toEqual({ tenant: 'aurora', site: 'banco-a', email: 'ana@banco-a.test', password: 'Senha-forte-123!' });
    login.flush({ status: 'AUTHENTICATED', accessToken: 't', accessTokenExpiresAt: null, stepToken: null, me: me('banco-a') });
    expect(navigate).toHaveBeenCalledWith(['/credor', 'aurora', 'banco-a', 'inicio']);
  });

  it('no endereço do credor, a entrada sempre leva também ao endereço da assessoria (o mesmo texto em qualquer endereço)', async () => {
    const harness = await RouterTestingHarness.create('/credor/aurora/qualquer-um/entrar');
    const root = harness.routeNativeElement!;
    expect(root.textContent).toContain('Não consegue entrar? Use o endereço do convite mais recente');
    expect(root.querySelector<HTMLAnchorElement>('a[href="/credor/aurora/entrar"]')!.textContent).toContain('endereço da assessoria');
  });

  it('no endereço da assessoria, a entrada não manda endereço', async () => {
    const harness = await RouterTestingHarness.create('/credor/aurora/entrar');
    const root = harness.routeNativeElement!;
    type(root, 'input[type="email"]', 'ana@banco-a.test');
    type(root, 'input[type="password"]', 'Senha-forte-123!');
    root.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    const login = http.expectOne('/api/creditor/v1/auth/login');
    expect(login.request.body).toEqual({ tenant: 'aurora', email: 'ana@banco-a.test', password: 'Senha-forte-123!' });
    login.flush({ status: 'MFA_REQUIRED', accessToken: null, accessTokenExpiresAt: null, stepToken: 'e', me: null });
    expect(root.textContent).not.toContain('Não consegue entrar?');
  });

  it('convite com endereço antigo: troca para o endereço atual do credor e guarda o token só em memória', async () => {
    TestBed.inject(CreditorLinkToken).keep('link-secreto');
    const harness = await RouterTestingHarness.create('/credor/aurora/endereco-antigo/ativar');
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    http.expectOne('/api/creditor/v1/auth/activation/start').flush({ name: 'Ana', account: 'a***@b.test', creditorName: 'Banco A',
      tenantName: 'Aurora', secret: 'S', otpAuthUri: 'otpauth://totp/x', siteSlug: 'banco-a' });
    harness.detectChanges();
    expect(navigate).toHaveBeenCalledWith(['/credor', 'aurora', 'banco-a', 'ativar'], { replaceUrl: true });
    expect(TestBed.inject(CreditorLinkToken).take()).toBe('link-secreto');
    expect(harness.routeNativeElement!.textContent).not.toContain('Banco A');
  });
});
