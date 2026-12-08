import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { DIALOG_DATA, DialogRef } from '../../shared/dialog/dialog-ref';
import { CreditorSuspendDialog, CreditorSuspendDialogData } from './creditor-suspend-dialog';

/** "Suspender cobrança" na ficha do título (Portal 3): alvo, motivo da lista, código do autenticador e uma chave por envio. */
describe('CreditorSuspendDialog', () => {
  let http: HttpTestingController;
  const close = vi.fn();

  function create(data: CreditorSuspendDialogData) {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), { provide: DIALOG_DATA, useValue: data },
        { provide: DialogRef, useValue: { close } }],
    });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(CreditorSuspendDialog);
    fixture.detectChanges();
    return fixture;
  }

  function fill(root: HTMLElement, target: 'TITLE' | 'CASE', code: string): void {
    const radio = root.querySelector<HTMLInputElement>(target === 'TITLE' ? '#csd-title' : '#csd-case')!;
    radio.click();
    const select = root.querySelector<HTMLSelectElement>('select')!;
    select.value = select.options[1].value;
    select.dispatchEvent(new Event('change'));
    const input = root.querySelector<HTMLInputElement>('input[autocomplete="one-time-code"]')!;
    input.value = code;
    input.dispatchEvent(new Event('input'));
  }

  it('avisa que as parcelas do acordo continuam devidas e suspende o devedor na carteira pelo caminho do caso', () => {
    const fixture = create({ titleId: 't1', reference: 'T-60', agreementInForce: true });
    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('As parcelas continuam devidas');
    fill(root, 'CASE', '123456');
    root.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    const req = http.expectOne('/api/creditor/v1/titles/t1/case-suspension');
    expect(req.request.body).toEqual({ reasonCode: 'DIRECT_NEGOTIATION', note: null, code: '123456' });
    const key = req.request.headers.get('Idempotency-Key');
    expect(key).toBeTruthy();
    // código errado: a mesma suspensão é tentada de novo com a mesma chave (nada foi gravado)
    req.flush({ code: 'creditor_step_up.invalid', detail: 'Código inválido.' }, { status: 422, statusText: 'Unprocessable' });
    fixture.detectChanges();
    expect(root.textContent).toContain('Código inválido.');
    const input = root.querySelector<HTMLInputElement>('input[autocomplete="one-time-code"]')!;
    input.value = '654321';
    input.dispatchEvent(new Event('input'));
    root.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    const retry = http.expectOne('/api/creditor/v1/titles/t1/case-suspension');
    expect(retry.request.headers.get('Idempotency-Key')).toBe(key);
  });

  it('sem acordo, sem aviso; sem código, não envia', () => {
    const fixture = create({ titleId: 't1', reference: 'T-60', agreementInForce: false });
    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).not.toContain('As parcelas continuam devidas');
    fill(root, 'TITLE', '12');
    root.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    http.expectNone('/api/creditor/v1/titles/t1/suspension');
  });

  it('título já suspenso pela assessoria: abre na cobrança do devedor, com a opção do título indisponível e o motivo', () => {
    const fixture = create({ titleId: 't1', reference: 'T-60', agreementInForce: false, titleSuspended: true });
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector<HTMLInputElement>('#csd-title')!.disabled).toBe(true);
    expect(root.querySelector<HTMLInputElement>('#csd-case')!.checked).toBe(true);
    expect(root.textContent).toContain('a cobrança deste título já está suspensa.');
    const select = root.querySelector<HTMLSelectElement>('select')!;
    select.value = select.options[1].value;
    select.dispatchEvent(new Event('change'));
    const input = root.querySelector<HTMLInputElement>('input[autocomplete="one-time-code"]')!;
    input.value = '123456';
    input.dispatchEvent(new Event('input'));
    root.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    http.expectOne('/api/creditor/v1/titles/t1/case-suspension');
  });

  it('motivo "situação do devedor": a observação some, não vai ao servidor e o aviso indica a instrução própria', () => {
    const fixture = create({ titleId: 't1', reference: 'T-60', agreementInForce: false });
    const root = fixture.nativeElement as HTMLElement;
    const note = root.querySelector<HTMLTextAreaElement>('textarea')!;
    note.value = 'O devedor está internado.';
    note.dispatchEvent(new Event('input'));
    const select = root.querySelector<HTMLSelectElement>('select')!;
    select.value = 'DEBTOR_SITUATION';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    expect(root.querySelector('textarea')).toBeNull();
    expect(root.textContent).toContain('dado sensível');
    const input = root.querySelector<HTMLInputElement>('input[autocomplete="one-time-code"]')!;
    input.value = '123456';
    input.dispatchEvent(new Event('input'));
    root.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    const req = http.expectOne('/api/creditor/v1/titles/t1/suspension');
    expect(req.request.body).toEqual({ reasonCode: 'DEBTOR_SITUATION', note: null, code: '123456' });
    req.flush({ code: 'title.busy', detail: 'x' }, { status: 429, statusText: 'Too Many Requests' });
    fixture.detectChanges();
    expect(root.textContent).toContain('Aguarde alguns segundos');
  });
});
