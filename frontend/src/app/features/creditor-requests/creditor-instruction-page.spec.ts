import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { of } from 'rxjs';
import { AuthService } from '../../core/auth/auth.service';
import { NotificationService } from '../../core/notification/notification.service';
import { ConfirmDialogData } from '../../shared/components/confirm-dialog/confirm-dialog';
import { ConfirmService } from '../../shared/components/confirm-dialog/confirm.service';
import { PageResponse } from '../../shared/models/page';
import { CreditorLookup, CreditorNames } from '../organization/data/organization.lookups';
import { CreditorInstructionPage } from './creditor-instruction-page';
import { InstructionRow, InstructionView, instructionSystemText } from './creditor-instructions.models';
import { CreditorRequestsCentral } from './creditor-requests-central';

const ROW: InstructionRow = {
  id: 'r1', protocol: 'PC-ABCD-EFGH', creditorId: 'c1', theme: 'SUSPEND', routedTheme: 'SUSPEND', location: 'TITLE',
  effect: 'IMMEDIATE', situation: 'DONE', toAcknowledge: true, awaitingCreditor: false, titleId: 't1', titleReference: 'T-60',
  caseId: 'k1', portfolioId: 'p1', assigneeUserId: null, openedAt: '2026-12-07T12:00:00Z', agencyDueOn: '2026-12-09',
  overdue: false, lastMessageAt: null, readOnly: false,
};

const VIEW: InstructionView = {
  row: ROW, reasonCode: 'DIRECT_NEGOTIATION', effectReference: null, acknowledgedAt: null, acknowledgedBy: null,
  acknowledgedByName: null, assigneeName: null, creditorHoldActive: true, actions: ['ACKNOWLEDGE', 'RESUME_TITLE'],
  messages: [
    { id: 'm1', sequenceNumber: 1, kind: 'ACTION_APPLIED', authorType: 'SYSTEM', authorId: null, authorName: null,
      sentAt: '2026-12-07T12:00:00Z', text: null, systemCode: 'TITLE_SUSPENDED:DIRECT_NEGOTIATION', anonymized: false, documents: [] },
    { id: 'm2', sequenceNumber: 2, kind: 'TEXT', authorType: 'CREDITOR', authorId: null, authorName: null,
      sentAt: '2026-12-07T12:00:00Z', text: '<i>negociando</i>', systemCode: null, anonymized: false, documents: [] },
  ],
};

/** Central "Pedidos dos credores" e a ficha do pedido na assessoria (Portal 3). */
describe('pedidos dos credores na assessoria', () => {
  let http: HttpTestingController;
  let permissions: string[];
  const confirmations: ConfirmDialogData[] = [];
  const toasts: string[] = [];

  beforeEach(() => {
    permissions = ['CASE_MANAGE', 'DISPUTE_MANAGE'];
    confirmations.length = 0;
    toasts.length = 0;
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'pedidos-dos-credores', component: CreditorRequestsCentral },
          { path: 'pedidos-dos-credores/:id', component: CreditorInstructionPage },
          { path: 'cobranca/contestacoes/:id', children: [] },
        ]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: {
          user: () => null,
          hasPermission: (p: string) => permissions.includes(p),
          hasAnyPermission: (ps: readonly string[]) => ps.some((p) => permissions.includes(p)),
        } },
        { provide: CreditorNames, useValue: { resolve: (ids: string[]) => of(ids.map((value) => ({ value, label: 'Banco Fictício' }))) } },
        { provide: CreditorLookup, useValue: { search: () => of([]), resolve: () => of([]) } },
        { provide: ConfirmService, useValue: { confirm: (data: ConfirmDialogData) => (confirmations.push(data), of('confirm')) } },
        { provide: NotificationService, useValue: { success: (m: string) => toasts.push(m), error: (m: string) => toasts.push(m), info: (m: string) => toasts.push(m) } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  async function expectOne(harness: RouterTestingHarness, url: string): Promise<TestRequest> {
    return vi.waitFor(() => {
      harness.detectChanges();
      return http.expectOne((r) => r.url === url);
    });
  }

  it('os filtros de "Minhas pendências" viram a consulta das instruções', async () => {
    const harness = await RouterTestingHarness.create('/pedidos-dos-credores?tema=SUSPEND&situacao=TO_ACKNOWLEDGE&minhas=1');
    const req = await expectOne(harness, '/api/v1/creditor-requests/instructions');
    expect(req.request.params.get('theme')).toBe('SUSPEND');
    expect(req.request.params.get('situation')).toBe('TO_ACKNOWLEDGE');
    expect(req.request.params.get('mine')).toBe('true');
    req.flush({ content: [ROW], page: 0, size: 20, totalElements: 1, totalPages: 1 } satisfies PageResponse<InstructionRow>);
    await harness.fixture.whenStable();
    harness.detectChanges();
    const root = harness.routeNativeElement!;
    expect(root.textContent).toContain('Pedido PC-ABCD-EFGH');
    expect(root.textContent).toContain('sem "Ciente"');
    expect(root.querySelector('a[href="/pedidos-dos-credores/r1"]')).not.toBeNull();
  });

  it('?tema=DISPUTE_MESSAGE abre a fila das mensagens nas contestações (endereço da fase C2)', async () => {
    const harness = await RouterTestingHarness.create('/pedidos-dos-credores?tema=DISPUTE_MESSAGE&situacao=AWAITING');
    const req = await expectOne(harness, '/api/v1/creditor-requests');
    expect(req.request.params.get('situation')).toBe('AWAITING');
    req.flush({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
    http.expectNone('/api/v1/creditor-requests/instructions');
  });

  it('só com as contestações: a central abre direto as mensagens nas contestações, sem as abas', async () => {
    permissions = ['DISPUTE_WORK'];
    const harness = await RouterTestingHarness.create('/pedidos-dos-credores');
    (await expectOne(harness, '/api/v1/creditor-requests')).flush({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
    expect(harness.routeNativeElement!.textContent).not.toContain('Mensagens nas contestações');
    http.expectNone('/api/v1/creditor-requests/instructions');
  });

  it('a ficha mostra só as ações devolvidas pelo servidor, o texto do credor como texto e marca "Ciente"', async () => {
    const harness = await RouterTestingHarness.create('/pedidos-dos-credores/r1');
    (await expectOne(harness, '/api/v1/creditor-requests/instructions/r1')).flush(VIEW);
    await harness.fixture.whenStable();
    harness.detectChanges();
    const root = harness.routeNativeElement!;
    const buttons = Array.from(root.querySelectorAll('button')).map((b) => b.textContent!.trim());
    expect(buttons).toContain('Ciente');
    expect(buttons).not.toContain('Assumir');
    expect(root.textContent).not.toContain('Concluir');
    expect(root.querySelector('i')).toBeNull();
    expect(root.textContent).toContain('<i>negociando</i>');
    expect(root.textContent).toContain('O credor suspendeu na hora a cobrança do título');
    expect(root.textContent).toContain('Para retomar, abra o título, use "Reativar"');

    Array.from(root.querySelectorAll('button')).find((b) => b.textContent!.includes('Ciente'))!.click();
    const ack = http.expectOne('/api/v1/creditor-requests/instructions/r1/acknowledge');
    expect(ack.request.method).toBe('POST');
    ack.flush({ ...VIEW, row: { ...ROW, toAcknowledge: false }, acknowledgedAt: '2026-12-07T13:00:00Z', actions: [] });
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(toasts).toContain('Marcado como Ciente. O credor vê no pedido.');
  });

  async function openWith(view: InstructionView): Promise<{ harness: RouterTestingHarness; root: HTMLElement }> {
    const harness = await RouterTestingHarness.create('/pedidos-dos-credores/r1');
    (await expectOne(harness, '/api/v1/creditor-requests/instructions/r1')).flush(view);
    await harness.fixture.whenStable();
    harness.detectChanges();
    return { harness, root: harness.routeNativeElement! };
  }

  function submit(root: HTMLElement, label: string): void {
    Array.from(root.querySelectorAll('button')).find((b) => b.textContent!.trim().endsWith(label))!.click();
  }

  it('Concluir e Recusar pedem confirmação com o pedido e o que vai ao credor', async () => {
    const view: InstructionView = { ...VIEW, creditorHoldActive: false, actions: ['COMPLETE', 'DECLINE'] };
    const { harness, root } = await openWith(view);
    submit(root, 'Concluir');
    expect(confirmations[0].title).toBe('Concluir o pedido');
    expect(confirmations[0].details).toContainEqual({ label: 'Pedido', value: 'PC-ABCD-EFGH' });
    http.expectOne('/api/v1/creditor-requests/instructions/r1/complete').flush(view);
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(toasts).toContain('Pedido concluído. O credor vê no portal.');

    const reason = root.querySelector<HTMLTextAreaElement>('form textarea[formcontrolname="reason"]')!;
    reason.value = 'Fora do contrato';
    reason.dispatchEvent(new Event('input'));
    submit(root, 'Recusar');
    expect(confirmations[1].destructive).toBe(true);
    expect(confirmations[1].details).toContainEqual({ label: 'Motivo enviado ao credor', value: 'Fora do contrato' });
    expect(http.expectOne('/api/v1/creditor-requests/instructions/r1/decline').request.body).toEqual({ reason: 'Fora do contrato' });
  });

  it('reclassificar com resposta 204 volta à central com o aviso', async () => {
    const { harness, root } = await openWith({ ...VIEW, creditorHoldActive: false, actions: ['RECLASSIFY'] });
    const select = root.querySelector<HTMLSelectElement>('select[formcontrolname="theme"]')!;
    select.value = select.options[select.options.length - 1].value;
    select.dispatchEvent(new Event('change'));
    submit(root, 'Reclassificar');
    http.expectOne('/api/v1/creditor-requests/instructions/r1/reclassify').flush(null, { status: 204, statusText: 'No Content' });
    await vi.waitFor(() => expect(TestBed.inject(Router).url).toBe('/pedidos-dos-credores'));
    expect(toasts).toContain('Pedido reclassificado e encaminhado à área do novo tema.');
    harness.detectChanges();
    http.match(() => true).forEach((r) => r.flush({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 }));
  });

  it('registros do sistema para a assessoria sem o código cru', () => {
    expect(instructionSystemText('RESUMED:CREDITOR_ASKED')).toBe('Cobrança retomada: o credor pediu a retomada.');
    expect(instructionSystemText('RECLASSIFIED:INFORMATION')).toBe('Reclassificado para "Informação".');
    expect(instructionSystemText(null)).toBe('Atualização do pedido.');
  });
});
