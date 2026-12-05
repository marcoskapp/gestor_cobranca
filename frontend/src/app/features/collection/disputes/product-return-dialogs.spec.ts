import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { DIALOG_DATA, DialogRef } from '../../../shared/dialog/dialog-ref';
import { AwaitReturnDialog, CloseReturnDialog } from './product-return-dialogs';

const dispute = { id: 'd-1', productReturn: null } as never;

/** Etapa "aguardando devolução" (decisões 1860–1861): os diálogos enviam ao servidor e mostram o erro da escolha. */
describe('diálogos da devolução', () => {
  let http: HttpTestingController;
  let ref: DialogRef;

  function setup(data: unknown): void {
    ref = new DialogRef();
    vi.spyOn(ref, 'close');
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), { provide: DIALOG_DATA, useValue: data }, { provide: DialogRef, useValue: ref }],
    });
    http = TestBed.inject(HttpTestingController);
  }

  afterEach(() => http.verify());

  it('aguardar devolução envia o prazo sugerido ao servidor', () => {
    setup({ dispute, suggestedDueDate: '2099-01-10', fromCreditor: true });
    const fixture = TestBed.createComponent(AwaitReturnDialog);
    fixture.detectChanges();
    // prazo fora do calendário atual: ajusta para amanhã + 10 dias para passar na regra
    const due = new Date(Date.now() + 10 * 86400000).toISOString().slice(0, 10);
    (fixture.componentInstance as unknown as { form: { controls: { dueDate: { setValue: (v: string) => void } } } }).form.controls.dueDate.setValue(due);
    (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
    const req = http.expectOne((r) => r.url.endsWith('/disputes/d-1/product-return'));
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({ dueDate: due });
    req.flush({ id: 'd-1' });
    expect(ref.close).toHaveBeenCalled();
  });

  it('registrar devolução sem escolher mostra o erro e não chama o servidor', () => {
    setup({ dispute });
    const fixture = TestBed.createComponent(CloseReturnDialog);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    root.querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
    fixture.detectChanges();
    expect(root.querySelector('#return-received-error')!.textContent).toContain('Escolha se o produto foi devolvido');
    http.expectNone((r) => r.url.includes('product-return'));

    root.querySelector<HTMLInputElement>('#return-not')!.click();
    fixture.detectChanges();
    root.querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
    const req = http.expectOne((r) => r.url.endsWith('/disputes/d-1/product-return/close'));
    expect(req.request.body).toEqual({ received: false, receivedOn: null });
    req.flush({ id: 'd-1' });
  });
});
