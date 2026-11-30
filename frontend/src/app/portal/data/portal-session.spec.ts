import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, Router, UrlTree, provideRouter } from '@angular/router';
import { Observable, firstValueFrom } from 'rxjs';
import { portalSessionGuard } from '../portal.routes';
import { portalInterceptor } from './portal.interceptor';
import { PortalSession } from './portal-session';

const URL = '/api/portal/v1/sites/banco-a/session/refresh';
const grant = () => ({ accessToken: 'novo', expiresAt: new Date(Date.now() + 600_000).toISOString(), sessionId: 's1' });

describe('PortalSession.restore (decisão 1683)', () => {
  let http: HttpTestingController;
  let session: PortalSession;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(withInterceptors([portalInterceptor])), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    session = TestBed.inject(PortalSession);
  });

  afterEach(() => http.verify());

  async function flushRefresh(body: object | null, init?: { status: number; statusText: string }) {
    await Promise.resolve();
    const req = http.expectOne(URL);
    expect(req.request.method).toBe('POST');
    // o cookie vai sozinho (mesma origem); nunca um token no cabeçalho
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush(body, init);
  }

  it('retoma pelo cookie e guarda o token só em memória, no endereço canônico', async () => {
    const outcome = firstValueFrom(session.restore('Banco-A'));
    await flushRefresh(grant());
    expect(await outcome).toBe('renewed');
    expect(session.activeFor('banco-a')).toBe(true);
    expect(session.token()).toBe('novo');
  });

  it('falha passageira deixa a entrada sem apagar nada; recusa encerra e não repete o pedido', async () => {
    const unavailable = firstValueFrom(session.restore('banco-a'));
    await flushRefresh(null, { status: 503, statusText: 'Unavailable' });
    expect(await unavailable).toBe('unavailable');

    const limited = firstValueFrom(session.restore('banco-a'));
    await flushRefresh(null, { status: 429, statusText: 'Too Many Requests' });
    expect(await limited).toBe('unavailable');

    const ended = firstValueFrom(session.restore('banco-a'));
    await flushRefresh({ code: 'auth.invalid_token' }, { status: 401, statusText: 'Unauthorized' });
    expect(await ended).toBe('ended');
    expect(session.activeFor('banco-a')).toBe(false);

    // a guarda recusou e mandou à entrada: a entrada não faz outro pedido (o cookie já foi apagado)
    expect(await firstValueFrom(session.restore('banco-a'))).toBe('ended');
    http.expectNone(URL);

    // uma nova entrada (código ou link) volta a permitir a retomada
    session.start('banco-a', grant());
    session.clear();
    const again = firstValueFrom(session.restore('banco-a'));
    await flushRefresh(grant());
    expect(await again).toBe('renewed');
  });

  it('endereço com maiúsculas é o mesmo portal (sem laço entre a guarda e a entrada)', () => {
    session.start('Banco-A', grant());
    expect(session.activeFor('banco-a')).toBe(true);
    expect(session.activeFor('BANCO-A')).toBe(true);
    expect(session.slug()).toBe('banco-a');
  });

  it('pedidos simultâneos na mesma aba fazem uma só retomada', async () => {
    const a = firstValueFrom(session.restore('banco-a'));
    const b = firstValueFrom(session.restore('banco-a'));
    await flushRefresh(grant());
    expect(await a).toBe('renewed');
    expect(await b).toBe('renewed');
  });

  it('a guarda das telas do devedor retoma ao recarregar e volta à entrada sem sessão', async () => {
    const route = { paramMap: new Map(), parent: { paramMap: new Map([['slug', 'banco-a']]) } } as unknown as ActivatedRouteSnapshot;
    const guard = () => TestBed.runInInjectionContext(() => portalSessionGuard(route, {} as never)) as Observable<boolean | UrlTree>;

    const allowed = firstValueFrom(guard());
    await flushRefresh(grant());
    expect(await allowed).toBe(true);

    // rota com maiúsculas: a sessão retomada vale (uma só retomada, sem laço)
    session.clear();
    const upper = { paramMap: new Map(), parent: { paramMap: new Map([['slug', 'Banco-A']]) } } as unknown as ActivatedRouteSnapshot;
    const allowedUpper = firstValueFrom(
      TestBed.runInInjectionContext(() => portalSessionGuard(upper, {} as never)) as Observable<boolean | UrlTree>,
    );
    await flushRefresh(grant());
    expect(await allowedUpper).toBe(true);

    session.clear();
    const refused = firstValueFrom(guard());
    await flushRefresh({ code: 'auth.invalid_token' }, { status: 401, statusText: 'Unauthorized' });
    expect(TestBed.inject(Router).serializeUrl((await refused) as UrlTree)).toBe('/portal/banco-a');
  });
});
