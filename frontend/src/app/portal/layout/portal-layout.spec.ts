import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { provideAppLocale } from '../../core/config/app-locale';
import { portalInterceptor } from '../data/portal.interceptor';
import { PortalSession } from '../data/portal-session';
import { PortalLayout } from './portal-layout';

const SITE = {
  slug: 'banco-a', displayName: 'Banco A', primaryColor: '#1D4E89', accentColor: '#0B6E4F', hasLogo: false, logoVersion: null,
  otpChannels: ['WHATSAPP'], knowledgeChallenge: 'NONE', supportText: null, privacyNoticeVersion: 1, privacyNotice: 'x',
};
const tick = () => new Promise((resolve) => setTimeout(resolve));

/** Saída do portal do devedor (decisão 1683): só confirma depois que o servidor encerra a sessão e apaga o cookie. */
describe('PortalLayout — Sair', () => {
  let http: HttpTestingController;
  let session: PortalSession;
  let navigate: ReturnType<typeof vi.spyOn>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [PortalLayout],
      providers: [provideAppLocale(), provideRouter([]), provideHttpClient(withInterceptors([portalInterceptor])),
        provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    session = TestBed.inject(PortalSession);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
  });

  afterEach(() => http.verify());

  async function render() {
    const fixture = TestBed.createComponent(PortalLayout);
    fixture.componentRef.setInput('slug', 'banco-a');
    fixture.detectChanges();
    http.expectOne('/api/portal/v1/sites/banco-a').flush(SITE);
    await tick();
    fixture.detectChanges();
    return fixture;
  }

  function clickSair(el: HTMLElement) {
    const button = [...el.querySelectorAll('button')].find((b) => b.textContent?.trim() === 'Sair') as HTMLButtonElement;
    button.click();
  }

  it('mostra o lembrete de aparelho de outra pessoa e sai só depois da resposta do servidor', async () => {
    session.start('banco-a', { accessToken: 't', expiresAt: new Date(Date.now() + 600_000).toISOString(), sessionId: 's1' });
    const fixture = await render();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.textContent).toContain('Em computador ou celular de outra pessoa, saia do portal ao terminar.');
    expect(el.textContent).toContain('Sair do portal');

    clickSair(el);
    const logout = http.expectOne('/api/portal/v1/me/session/logout');
    expect(session.token()).toBe('t');
    logout.flush(null, { status: 204, statusText: 'No Content' });

    expect(session.token()).toBeNull();
    expect(session.endedReason()).toBe('logout');
    expect(navigate).toHaveBeenCalledWith(['/portal', 'banco-a']);
  });

  it('com o token de acesso vencido, retoma pelo cookie antes de encerrar no servidor', async () => {
    session.start('banco-a', { accessToken: 'vencido', expiresAt: new Date(Date.now() - 1_000).toISOString(), sessionId: 's1' });
    // a moldura mostra "Sair" enquanto há token em memória, mesmo vencido
    const fixture = await render();

    clickSair(fixture.nativeElement);
    await tick();
    http.expectOne('/api/portal/v1/sites/banco-a/session/refresh')
      .flush({ accessToken: 'novo', expiresAt: new Date(Date.now() + 600_000).toISOString(), sessionId: 's1' });
    await tick();
    const logout = http.expectOne('/api/portal/v1/me/session/logout');
    expect(logout.request.headers.get('Authorization')).toBe('Bearer novo');
    logout.flush(null, { status: 204, statusText: 'No Content' });

    expect(session.endedReason()).toBe('logout');
  });

  it('falha de rede na saída mantém a sessão e diz o próximo passo', async () => {
    session.start('banco-a', { accessToken: 't', expiresAt: new Date(Date.now() + 600_000).toISOString(), sessionId: 's1' });
    const fixture = await render();
    const el: HTMLElement = fixture.nativeElement;

    clickSair(el);
    http.expectOne('/api/portal/v1/me/session/logout').error(new ProgressEvent('error'));
    fixture.detectChanges();

    expect(session.token()).toBe('t');
    expect(session.endedReason()).toBeNull();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('Não foi possível sair agora');
    expect(navigate).not.toHaveBeenCalled();
  });

  it('401 na saída com a retomada indisponível não diz que saiu (o cookie pode continuar valendo)', async () => {
    session.start('banco-a', { accessToken: 't', expiresAt: new Date(Date.now() + 600_000).toISOString(), sessionId: 's1' });
    const fixture = await render();

    clickSair(fixture.nativeElement);
    http.expectOne('/api/portal/v1/me/session/logout').flush(null, { status: 401, statusText: 'Unauthorized' });
    await tick();
    http.expectOne('/api/portal/v1/sites/banco-a/session/refresh').flush(null, { status: 503, statusText: 'Unavailable' });
    await tick();
    fixture.detectChanges();

    expect(session.endedReason()).not.toBe('logout');
    expect((fixture.nativeElement as HTMLElement).querySelector('[role="alert"]')?.textContent).toContain('Não foi possível sair agora');
  });

  it('401 na saída com a retomada recusada pelo servidor: a sessão já tinha terminado, sai normalmente', async () => {
    session.start('banco-a', { accessToken: 't', expiresAt: new Date(Date.now() + 600_000).toISOString(), sessionId: 's1' });
    const fixture = await render();

    clickSair(fixture.nativeElement);
    http.expectOne('/api/portal/v1/me/session/logout').flush(null, { status: 401, statusText: 'Unauthorized' });
    await tick();
    http.expectOne('/api/portal/v1/sites/banco-a/session/refresh')
      .flush({ code: 'auth.invalid_token' }, { status: 401, statusText: 'Unauthorized' });
    await tick();

    expect(session.endedReason()).toBe('logout');
  });
});
