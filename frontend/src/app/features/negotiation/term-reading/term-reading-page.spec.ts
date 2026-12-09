import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { TermReadingPage, readingError, readingToken } from './term-reading-page';

const TOKEN = 'A'.repeat(42) + '_';

describe('TermReadingPage (leitura do termo pelo link)', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([{ path: 'termo', component: TermReadingPage }]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('tira o token da barra de endereços e só pede o termo quando a pessoa clica', async () => {
    const harness = await RouterTestingHarness.create(`/termo#${TOKEN}`);
    await harness.fixture.whenStable();
    expect(TestBed.inject(Router).url).toBe('/termo');
    http.expectNone('/api/v1/term-links/open');

    const el = harness.routeNativeElement!;
    el.querySelector<HTMLButtonElement>('button')!.click();
    const req = http.expectOne({ method: 'POST', url: '/api/v1/term-links/open' });
    expect(req.request.body).toEqual({ token: TOKEN });
    req.flush(new Blob(['%PDF']));
    harness.detectChanges();
    expect(el.textContent).toContain('Termo baixado');

    // baixar de novo usa o arquivo em memória (não conta outra abertura)
    el.querySelector<HTMLButtonElement>('button')!.click();
    http.expectNone('/api/v1/term-links/open');
  });

  it('link recusado: a mesma mensagem para vencido, trocado ou inexistente, sem botão para tentar de novo', async () => {
    const harness = await RouterTestingHarness.create(`/termo#${TOKEN}`);
    const el = harness.routeNativeElement!;
    el.querySelector<HTMLButtonElement>('button')!.click();
    http.expectOne('/api/v1/term-links/open').flush(new Blob(), { status: 404, statusText: 'Not Found' });
    harness.detectChanges();
    expect(el.textContent).toContain('Este link não vale mais');
    expect(el.querySelector('button')).toBeNull();
  });

  it('link sem token no formato emitido não chama o servidor', async () => {
    const harness = await RouterTestingHarness.create('/termo#curto');
    expect(harness.routeNativeElement!.textContent).toContain('Abra de novo o link da mensagem');
    expect(readingToken(TOKEN)).toBe(TOKEN);
    expect(readingToken('x'.repeat(44))).toBeNull();
    expect(readingToken(null)).toBeNull();
    expect(readingError(429)).toContain('Aguarde um minuto');
    expect(readingError(0)).toContain('Sem conexão');
  });
});
