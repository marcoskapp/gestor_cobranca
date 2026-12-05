import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideBootstrapDefaults } from '../../core/config/bootstrap.config';
import { DIALOG_DATA, DialogRef } from '../../shared/dialog/dialog-ref';
import { CreditorDisputeDetail, CreditorReturnReport } from '../data/creditor.models';
import { CreditorReturnReportDialog } from './creditor-return-report-dialog';

function detail(dueDate: string, report: CreditorReturnReport | null = null): CreditorDisputeDetail {
  return {
    dispute: { id: 'd1', protocol: 'AB12CD34', type: 'PRODUCT_OR_SERVICE', situation: 'ANSWERED', outcome: null,
      openedAt: '2026-11-10T12:00:00Z', disputedAmount: 300, titleCount: 1, requestedDueDate: '2026-11-30', overdue: false,
      lastResponseAt: null, closedAt: null },
    titles: [],
    requests: [],
    responses: [],
    product: null,
    productReturn: { status: 'AWAITING', dueDate, overdue: false, receivedOn: null, report, awaitedOn: '2026-11-25' },
  };
}

/** Informar recebimento (fase C1): data de hoje preenchida, "não recebi" só depois do prazo e chave de idempotência. */
describe('diálogo "Informar recebimento" do portal do credor', () => {
  let http: HttpTestingController;
  let ref: DialogRef;

  function setup(dueDate: string, today = '2026-12-05', report: CreditorReturnReport | null = null) {
    ref = new DialogRef();
    vi.spyOn(ref, 'close');
    TestBed.configureTestingModule({
      providers: [provideBootstrapDefaults(), provideHttpClient(), provideHttpClientTesting(),
        { provide: DIALOG_DATA, useValue: { detail: detail(dueDate, report), today } }, { provide: DialogRef, useValue: ref }],
    });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(CreditorReturnReportDialog);
    fixture.detectChanges();
    return { fixture, root: fixture.nativeElement as HTMLElement };
  }

  afterEach(() => http.verify());

  function choose(root: HTMLElement, id: string): void {
    const radio = root.querySelector<HTMLInputElement>('#' + id)!;
    radio.click();
  }

  it('recebi: envia a data de hoje e a observação, com a mesma chave nas tentativas', () => {
    const { fixture, root } = setup('2026-12-20');
    choose(root, 'rr-received');
    fixture.detectChanges();
    const note = root.querySelector<HTMLTextAreaElement>('textarea')!;
    note.value = '  Caixa amassada  ';
    note.dispatchEvent(new Event('input'));
    root.querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
    const first = http.expectOne((r) => r.url.endsWith('/disputes/d1/return-report'));
    expect(first.request.method).toBe('POST');
    expect(first.request.body).toEqual({ outcome: 'RECEIVED', reportedOn: '2026-12-05', note: 'Caixa amassada' });
    const key = first.request.headers.get('Idempotency-Key');
    expect(key).toBeTruthy();
    first.flush({ type: 'about:blank', status: 503, title: 'Indisponível' }, { status: 503, statusText: 'Unavailable' });
    fixture.detectChanges();
    expect(ref.close).not.toHaveBeenCalled();

    root.querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
    const retry = http.expectOne((r) => r.url.endsWith('/disputes/d1/return-report'));
    expect(retry.request.headers.get('Idempotency-Key')).toBe(key);
    retry.flush(detail('2026-12-20'));
    expect(ref.close).toHaveBeenCalled();
  });

  it('antes do prazo, "não recebi" fica desabilitado e explicado', () => {
    const { root } = setup('2026-12-20');
    expect(root.querySelector<HTMLInputElement>('#rr-not')!.disabled).toBe(true);
    expect(root.textContent).toContain('fica disponível depois do prazo da devolução (20/12/2026)');
  });

  it('depois do prazo, "não recebi" vai sem data', () => {
    const { fixture, root } = setup('2026-12-01');
    choose(root, 'rr-not');
    fixture.detectChanges();
    expect(root.querySelector('input[formcontrolname="reportedOn"]')).toBeNull();
    root.querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
    const req = http.expectOne((r) => r.url.endsWith('/disputes/d1/return-report'));
    expect(req.request.body).toEqual({ outcome: 'NOT_RECEIVED', reportedOn: null, note: null });
    req.flush(detail('2026-12-01'));
  });

  it('sem escolher, mostra o erro e não chama o servidor', () => {
    const { fixture, root } = setup('2026-12-20');
    root.querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
    fixture.detectChanges();
    expect(root.textContent).toContain('Escolha se recebeu o produto.');
    http.expectNone((r) => r.url.endsWith('/return-report'));
  });

  it('data anterior ao início da espera: erro com o intervalo e nada enviado', () => {
    const { fixture, root } = setup('2026-12-20');
    choose(root, 'rr-received');
    fixture.detectChanges();
    const date = root.querySelector<HTMLInputElement>('input[formcontrolname="reportedOn"]')!;
    date.value = '20/11/2026';
    date.dispatchEvent(new Event('input'));
    root.querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
    fixture.detectChanges();
    expect(root.textContent).toContain('Informe uma data entre 25/11/2026 e hoje.');
    http.expectNone((r) => r.url.endsWith('/return-report'));
  });

  it('com uma informação aberta: avisa que este envio a substitui e já vem com o que foi informado', () => {
    const { root } = setup('2026-12-20', '2026-12-05', { outcome: 'RECEIVED', reportedOn: '2026-12-01',
      reportedAt: '2026-12-02T12:00:00Z', mine: false, status: 'OPEN', decidedAt: null, declineReason: null });
    expect(root.textContent).toContain('Já há uma informação do seu time aguardando a assessoria. Este envio a substitui.');
    expect(root.querySelector<HTMLInputElement>('#rr-received')!.checked).toBe(true);
    expect(root.querySelector<HTMLInputElement>('input[formcontrolname="reportedOn"]')!.value).toBe('01/12/2026');
    expect(root.querySelector('button[type="submit"]')!.textContent).toContain('Enviar informação');
  });

  it('falha de integridade (409 data_integrity) também fecha e recarrega', () => {
    const { fixture, root } = setup('2026-12-20');
    choose(root, 'rr-received');
    fixture.detectChanges();
    root.querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
    http.expectOne((r) => r.url.endsWith('/return-report')).flush(
      { type: 'about:blank', status: 409, title: 'Conflito', code: 'data_integrity' }, { status: 409, statusText: 'Conflict' });
    expect(ref.close).toHaveBeenCalledWith(expect.objectContaining({ reload: true }));
  });

  it('a espera mudou (409): fecha e pede a recarga da ficha', () => {
    const { fixture, root } = setup('2026-12-20');
    choose(root, 'rr-received');
    fixture.detectChanges();
    root.querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
    http.expectOne((r) => r.url.endsWith('/return-report')).flush(
      { type: 'about:blank', status: 409, title: 'Conflito', code: 'dispute.return_not_awaiting' }, { status: 409, statusText: 'Conflict' });
    expect(ref.close).toHaveBeenCalledWith(expect.objectContaining({ reload: true }));
  });
});
