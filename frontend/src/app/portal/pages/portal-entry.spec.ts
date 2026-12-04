import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { provideAppLocale } from '../../core/config/app-locale';
import { PortalSession } from '../data/portal-session';
import { PortalSite } from '../layout/portal-site';
import { PortalEntry, lockMessage } from './portal-entry';
import { HttpErrorResponse } from '@angular/common/http';

describe('PortalEntry', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [PortalEntry],
      providers: [provideAppLocale(), provideRouter([]), provideHttpClient(), provideHttpClientTesting(), PortalSite],
    });
    http = TestBed.inject(HttpTestingController);
    TestBed.inject(PortalSite).set({
      slug: 'banco-a', displayName: 'Banco A', primaryColor: '#1D4E89', accentColor: '#0B6E4F', hasLogo: false, logoVersion: null,
      otpChannels: ['WHATSAPP'], knowledgeChallenge: 'BIRTH_DATE', supportText: null, privacyNoticeVersion: 1, privacyNotice: 'x',
    });
  });

  afterEach(() => http.verify());

  /** Abre a entrada; sem cookie do portal, a retomada é recusada (401) e o formulário aparece. */
  async function render() {
    const fixture = TestBed.createComponent(PortalEntry);
    fixture.componentRef.setInput('slug', 'banco-a');
    fixture.detectChanges();
    await Promise.resolve();
    http.expectOne({ method: 'POST', url: '/api/portal/v1/sites/banco-a/session/refresh' })
      .flush({ code: 'auth.invalid_token' }, { status: 401, statusText: 'Unauthorized' });
    await new Promise((resolve) => setTimeout(resolve));
    fixture.detectChanges();
    return fixture;
  }

  it('retoma a sessão pelo cookie ao recarregar a página, sem pedir código', async () => {
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    const fixture = TestBed.createComponent(PortalEntry);
    fixture.componentRef.setInput('slug', 'banco-a');
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Carregando');
    await Promise.resolve();
    http.expectOne('/api/portal/v1/sites/banco-a/session/refresh')
      .flush({ accessToken: 't', expiresAt: new Date(Date.now() + 600_000).toISOString(), sessionId: 's1' });
    await new Promise((resolve) => setTimeout(resolve));
    http.expectOne('/api/portal/v1/me/session').flush({ privacyAcknowledged: true });
    expect(navigate).toHaveBeenCalledWith(['/portal', 'banco-a', 'dividas']);
    expect(TestBed.inject(PortalSession).activeFor('banco-a')).toBe(true);
  });

  it('não tenta retomar logo depois de sair', () => {
    TestBed.inject(PortalSession).clear('logout');
    const fixture = TestBed.createComponent(PortalEntry);
    fixture.componentRef.setInput('slug', 'banco-a');
    fixture.detectChanges();
    http.expectNone('/api/portal/v1/sites/banco-a/session/refresh');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Você saiu do portal');
  });

  it('não envia documento inválido e mostra a mesma mensagem neutra após pedir o código', async () => {
    const fixture = await render();
    const el: HTMLElement = fixture.nativeElement;
    const input = el.querySelector('input') as HTMLInputElement;
    input.value = '52998224724';
    input.dispatchEvent(new Event('input'));
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    http.expectNone('/api/portal/v1/sites/banco-a/access/code');
    expect(el.textContent).toContain('Confira o CPF ou CNPJ');

    input.value = '52998224725';
    input.dispatchEvent(new Event('input'));
    expect(input.value).toBe('529.982.247-25');
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = http.expectOne('/api/portal/v1/sites/banco-a/access/code');
    expect(req.request.body).toEqual({ document: '529.982.247-25', channel: 'WHATSAPP' });
    req.flush({ challengeId: 'c1', expiresAt: new Date().toISOString(), channel: 'WHATSAPP', knowledgeChallenge: 'BIRTH_DATE', codeRequired: true, codeLength: 6 });
    fixture.detectChanges();
    await fixture.whenStable();
    expect(el.textContent).toContain('Se o documento estiver cadastrado');
    expect(el.textContent).toContain('Data de nascimento');
  });

  it('aceita CNPJ com letras: teclado de texto, maiúsculas e envio com as letras (issue #41)', async () => {
    const fixture = await render();
    const el: HTMLElement = fixture.nativeElement;
    const input = el.querySelector('input') as HTMLInputElement;
    expect(input.getAttribute('inputmode')).toBe('text');
    expect(input.getAttribute('autocapitalize')).toBe('characters');
    expect(input.getAttribute('autocorrect')).toBe('off');
    input.value = '12abc34501de35';
    input.dispatchEvent(new Event('input'));
    expect(input.value).toBe('12.ABC.345/01DE-35');
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = http.expectOne('/api/portal/v1/sites/banco-a/access/code');
    expect(req.request.body).toEqual({ document: '12.ABC.345/01DE-35', channel: 'WHATSAPP' });
    req.flush({ challengeId: 'c1', expiresAt: new Date().toISOString(), channel: 'WHATSAPP', knowledgeChallenge: 'BIRTH_DATE', codeRequired: true, codeLength: 6 });
  });

  it('CNPJ com letras e dígito verificador errado não é enviado', async () => {
    const fixture = await render();
    const el: HTMLElement = fixture.nativeElement;
    const input = el.querySelector('input') as HTMLInputElement;
    input.value = '12ABC34501DE36';
    input.dispatchEvent(new Event('input'));
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    http.expectNone('/api/portal/v1/sites/banco-a/access/code');
    expect(el.textContent).toContain('Confira o CPF ou CNPJ');
  });

  it('bloqueio progressivo vira mensagem de espera em minutos', () => {
    const error = new HttpErrorResponse({ status: 429, error: { code: 'portal.access_locked', retryAfterSeconds: 900 } });
    expect(lockMessage(error)).toContain('15 minutos');
    expect(lockMessage(new HttpErrorResponse({ status: 401 }))).toBeNull();
    // teto diário de códigos (marcado pelo servidor): "amanhã", mesmo com o relógio do aparelho perto da meia-noite
    const locked = (seconds: number, reason = 'THROTTLE') =>
      new HttpErrorResponse({ status: 429, error: { code: 'portal.access_locked', reason, retryAfterSeconds: seconds } });
    const afternoon = new Date(2026, 10, 11, 15, 0);
    expect(lockMessage(locked(9 * 3600, 'DAILY_CODE_CAP'), afternoon)).toContain('peça um novo código a partir de amanhã');
    expect(lockMessage(locked(30, 'DAILY_CODE_CAP'), new Date(2026, 10, 11, 23, 59, 30))).toContain('a partir de amanhã');
    // bloqueio progressivo longo: pelo horário de liberação, hoje ou amanhã
    expect(lockMessage(locked(2 * 3600), afternoon)).toContain('tente de novo a partir das 17:00');
    expect(lockMessage(locked(23 * 3600), afternoon)).toContain('tente de novo amanhã, a partir das 14:00');
  });
});
