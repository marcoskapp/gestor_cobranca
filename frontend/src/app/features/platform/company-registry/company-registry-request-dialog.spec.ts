import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideAppLocale } from '../../../core/config/app-locale';
import { DIALOG_DATA, DialogRef } from '../../../shared/dialog/dialog-ref';
import { CompanyRegistryMonthView } from '../data/company-registry.models';
import { CompanyRegistryRequestDialog, justificationProblem } from './company-registry-request-dialog';

const URL = '/api/v1/platform/company-registry/requests';

const month: CompanyRegistryMonthView = {
  id: 's-11', referenceMonth: '2026-11', status: 'REJECTED',
  counts: { read: 1000, rejected: 2, loaded: 990, active: 400, withoutNature: 0 },
  failureStep: 'validation', failureCode: 'TOO_FEW_ROWS', updatedAt: '2026-11-20T23:10:00Z', discoveredAt: '2026-11-20T23:00:00Z',
  validatedAt: null, activatedAt: null, retiredAt: null, discardedAt: null, released: false, actions: ['RELEASE', 'RETRY'], releaseBlocked: null,
};

const JUSTIFICATION = 'Receita confirmou a republicação parcial do mês';

describe('pedido da plataforma sobre a base do CNPJ', () => {
  it('justificativa: obrigatória, de 20 a 500 caracteres sem os espaços das pontas', () => {
    expect(justificationProblem('   ')).toContain('Informe');
    expect(justificationProblem('   curta demais   ')).toContain('ao menos 20');
    expect(justificationProblem(' ' + 'a'.repeat(20) + ' ')).toBeNull();
    expect(justificationProblem('a'.repeat(501))).toContain('500');
  });

  function render(action: 'RELEASE' | 'ROLLBACK' | 'RETRY' = 'RELEASE') {
    const close = vi.fn();
    TestBed.configureTestingModule({
      providers: [
        provideAppLocale(),
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: DIALOG_DATA, useValue: { month, action, windowStart: '20:30', windowEnd: '00:05' } },
        { provide: DialogRef, useValue: { close } },
      ],
    });
    const fixture = TestBed.createComponent(CompanyRegistryRequestDialog);
    fixture.detectChanges();
    return { fixture, close, http: TestBed.inject(HttpTestingController), el: fixture.nativeElement as HTMLElement };
  }

  function type(el: HTMLElement, selector: string, value: string): void {
    const input = el.querySelector(selector) as HTMLInputElement | HTMLTextAreaElement;
    input.value = value;
    input.dispatchEvent(new Event('input'));
  }

  const submit = (el: HTMLElement) => (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));

  it('explica o efeito, valida justificativa e código e envia o corpo com a versão do mês', () => {
    const { fixture, close, http, el } = render();
    expect(el.textContent).toContain('Liberar o mês recusado — 11/2026');
    expect(el.textContent).toContain('limites que nem a plataforma ultrapassa');
    expect(el.textContent).toContain('20:30 a 00:05');
    expect(el.textContent).toContain('outros administradores da plataforma recebem um e-mail');
    const code = el.querySelector('input') as HTMLInputElement;
    expect(code.getAttribute('inputmode')).toBe('numeric');
    expect(code.getAttribute('autocomplete')).toBe('one-time-code');

    type(el, 'textarea', 'curta');
    type(el, 'input', '12a4');
    submit(el);
    fixture.detectChanges();
    http.expectNone(URL);
    expect(el.textContent).toContain('ao menos 20');
    expect(code.value).toBe('124');
    expect(el.textContent).toContain('Digite os 6 dígitos.');

    type(el, 'textarea', `  ${JUSTIFICATION}  `);
    type(el, 'input', '123456');
    fixture.detectChanges();
    expect(el.textContent).toContain(`${JUSTIFICATION.length} / 500`);
    submit(el);
    fixture.detectChanges();
    const req = http.expectOne(URL);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({
      snapshotId: 's-11', action: 'RELEASE', expectedUpdatedAt: '2026-11-20T23:10:00Z', justification: JUSTIFICATION, code: '123456',
    });
    expect((el.querySelector('button[type=submit]') as HTMLButtonElement).disabled).toBe(true);
    req.flush({ id: 'r-1', status: 'PENDING' });
    expect(close).toHaveBeenCalledWith(expect.objectContaining({ id: 'r-1' }));
    http.verify();
  });

  it('mês mudado no servidor: avisa, bloqueia novo envio e marca para recarregar a tela', () => {
    const { fixture, close, http, el } = render('ROLLBACK');
    expect(el.textContent).toContain('descartado de vez');
    expect(el.textContent).toContain('deixam de valer');
    type(el, 'textarea', JUSTIFICATION);
    type(el, 'input', '654321');
    submit(el);
    http.expectOne(URL).flush({ code: 'company_registry.stale', detail: 'x' }, { status: 409, statusText: 'Conflict', headers: { 'Content-Type': 'application/problem+json' } });
    fixture.detectChanges();
    expect(el.textContent).toContain('O mês mudou desde que a tela foi aberta');
    expect(fixture.componentInstance.stale()).toBe(true);
    expect(el.querySelector('button[type=submit]')).toBeNull();
    expect(el.textContent).toContain('Fechar e atualizar');
    // o código não fica na tela depois do erro
    expect((el.querySelector('input') as HTMLInputElement).value).toBe('');
    expect(close).not.toHaveBeenCalled();
    http.verify();
  });

  it('código inválido e pessoa sem autenticador: mensagem amigável, sem código cru, e atalho para ativar', () => {
    const { fixture, http, el } = render('RETRY');
    expect(el.textContent).toContain('volta a andar a partir do passo');
    type(el, 'textarea', JUSTIFICATION);
    type(el, 'input', '111111');
    submit(el);
    http.expectOne(URL).flush({ code: 'staff_step_up.mfa_required' }, { status: 422, statusText: 'Unprocessable', headers: { 'Content-Type': 'application/problem+json' } });
    fixture.detectChanges();
    expect(el.textContent).toContain('ativar a verificação em duas etapas');
    expect(el.textContent).not.toContain('staff_step_up');
    expect(el.querySelector('a[href="/conta/mfa"]')).not.toBeNull();
    expect(fixture.componentInstance.stale()).toBe(false);
    http.verify();
  });
});
