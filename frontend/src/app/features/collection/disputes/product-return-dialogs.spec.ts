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

  const openReport = { id: 'r-1', outcome: 'RECEIVED', reportedOn: '2026-12-01', reportedAt: '2026-12-02T12:00:00Z', note: null,
    status: 'OPEN', current: true, decidedAt: null, decidedBy: null, decidedByName: null, declineReason: null };

  it('registrar devolução com a informação do credor aberta: já vem preenchido e avisa que ela deixa de valer', () => {
    setup({ dispute, report: openReport });
    const fixture = TestBed.createComponent(CloseReturnDialog);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('O credor informou no portal que recebeu o produto em 01/12/2026');
    expect(root.textContent).toContain('Ao registrar aqui, essa informação deixa de valer');
    expect(root.textContent).toContain('"Confirmar recebimento"');
    expect(root.querySelector<HTMLInputElement>('#return-received')!.checked).toBe(true);
    root.querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
    const req = http.expectOne((r) => r.url.endsWith('/disputes/d-1/product-return/close'));
    expect(req.request.body).toEqual({ received: true, receivedOn: '2026-12-01' });
    req.flush({ id: 'd-1' });
  });

  it('prorrogar com a informação do credor aberta avisa que ela deixa de valer', () => {
    const awaiting = { id: 'd-1', productReturn: { status: 'AWAITING', dueDate: '2099-01-10', report: openReport } };
    setup({ dispute: awaiting, suggestedDueDate: '2099-01-10', fromCreditor: false });
    const fixture = TestBed.createComponent(AwaitReturnDialog);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent)
      .toContain('A informação do credor de 02/12/2026 deixa de valer; ele pode informar de novo.');
  });
});
