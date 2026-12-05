import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { fakeUser } from '../../../../testing/auth-fixtures';
import { AuthService } from '../../../core/auth/auth.service';
import { ConfirmDialogData } from '../../../shared/components/confirm-dialog/confirm-dialog';
import { ConfirmService } from '../../../shared/components/confirm-dialog/confirm.service';
import { DisputeDetail, DisputeView, MailReplyView } from '../data/collection.models';
import { DisputePage } from './dispute-page';

const ID = 'abcdef12-0000-4000-8000-000000000001';

function dispute(o: Partial<DisputeView> = {}): DisputeView {
  return {
    id: ID,
    caseId: 'k-1',
    debtorId: 'd-1',
    creditorId: 'c-1',
    portfolioId: 'p-1',
    titleIds: ['t-1'],
    titles: [{ titleId: 't-1', externalId: 'CT-10', installmentNumber: null, dueDate: '2026-06-10', principalAmount: 1000, openBalance: 1000, status: 'OPEN' }],
    type: 'NOT_RECOGNIZED',
    origin: 'DEBTOR',
    status: 'OPEN',
    description: 'Não reconheço',
    blocksCollection: true,
    disputedAmount: null,
    openedAt: '2026-11-01T12:00:00Z',
    responseDueDate: '2026-11-20',
    overdue: false,
    outcome: null,
    resolutionNote: null,
    resolvedAt: null,
    resolvedBy: null,
    evidenceCount: 0,
    assigneeId: 'u-9',
    assigneeName: 'Ana Analista',
    assignedAt: '2026-11-01T12:00:00Z',
    internalDueDate: '2026-11-10',
    deadlineSource: 'TYPE',
    awaitingCreditorSince: null,
    debtorNoticeStatus: 'PENDING',
    adjustmentAction: null,
    adjustmentStatus: null,
    adjustmentBaseline: null,
    adjustmentNote: null,
    adjustmentClosedAt: null,
    originInteractionId: null,
    product: null,
    repeatOfDisputeId: null,
    productReturn: null,
    version: 1,
    ...o,
  };
}

function detail(d: DisputeView, o: Partial<DisputeDetail> = {}): DisputeDetail {
  return { dispute: d, assignments: [], creditorRequests: [], creditorResponses: [], debtorNotices: [], ...o };
}

describe('DisputePage', () => {
  let http: HttpTestingController;
  const permissions = signal<string[]>([]);
  const confirmations: ConfirmDialogData[] = [];

  beforeEach(() => {
    confirmations.length = 0;
    TestBed.configureTestingModule({
      imports: [DisputePage],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: AuthService,
          useValue: {
            user: signal(fakeUser({ id: 'u-1' })),
            hasPermission: (p: string) => permissions().includes(p),
            hasAnyPermission: (ps: readonly string[]) => ps.some((p) => permissions().includes(p)),
          },
        },
        {
          provide: ConfirmService,
          useValue: {
            confirm: (data: ConfirmDialogData) => {
              confirmations.push(data);
              return of('Credor corrigiu na origem');
            },
          },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  async function render(value: DisputeDetail, mailReplies: MailReplyView[] = []): Promise<ComponentFixture<DisputePage>> {
    const fixture = TestBed.createComponent(DisputePage);
    fixture.componentRef.setInput('id', ID);
    fixture.detectChanges();
    http.expectOne(`/api/v1/collection/disputes/${ID}/detail`).flush(value);
    http.expectOne(`/api/v1/collection/disputes/${ID}/evidences`).flush([]);
    for (let i = 0; i < 3; i++) {
      fixture.detectChanges();
      await Promise.resolve();
      for (const req of http.match((r) => r.method === 'GET')) {
        const url = req.request.url;
        req.flush(url.includes('/mail-replies') ? mailReplies : url.includes('/debtors') ? [{ id: 'd-1', name: 'João Devedor' }] : { id: 'c-1', tradeName: 'Banco Alfa', legalName: 'Banco Alfa S.A.' });
      }
    }
    fixture.detectChanges();
    return fixture;
  }

  const actions = (f: ComponentFixture<DisputePage>) =>
    [...(f.nativeElement as HTMLElement).querySelectorAll('[data-tour="dispute-actions"] button')].map((b) => b.textContent!.trim());

  it('cabeçalho com protocolo e os três prazos; o prazo do devedor não é pausado', async () => {
    permissions.set(['DISPUTE_MANAGE']);
    const f = await render(detail(dispute()));
    const text = (f.nativeElement as HTMLElement).textContent!;
    expect(text).toContain('Contestação ABCDEF12');
    expect(text).toContain('Prazo interno');
    expect(text).toContain('não é pausado enquanto se aguarda o credor');
    expect(text).toContain('regra do tipo');
  });

  it('produto ou serviço: dados da alegação, selo de reincidência com link e desfecho na resposta do credor', async () => {
    permissions.set(['DISPUTE_MANAGE']);
    const response = {
      id: 'cr-1', disputeId: ID, requestId: null, source: 'CREDITOR_PORTAL' as const, position: 'PARTIAL' as const, note: 'Abatimento',
      receivedAt: '2026-11-05T10:00:00Z', recordedBy: 'u-9', recordedByName: 'Ana', evidenceIds: [], documentsInVerification: 0, documentsRejected: 0,
      commercialOutcome: 'DISCOUNT' as const, outcomeAmount: 80, returnDueDate: null,
    };
    const f = await render(
      detail(
        dispute({
          type: 'PRODUCT_OR_SERVICE',
          product: { request: 'RETURN', invoiceNumber: 'NF 123/1', receivedOn: '2026-10-20', affectedAmount: 320.5 },
          repeatOfDisputeId: 'old-1',
        }),
        { creditorResponses: [response] },
      ),
    );
    const el = f.nativeElement as HTMLElement;
    const product = el.querySelector('[data-tour="dispute-product"]')!;
    expect(product.textContent).toContain('O devedor pede: Devolver e cancelar');
    expect(product.textContent).toContain('NF 123/1');
    expect(product.textContent).toContain('Reincidente');
    expect(product.querySelector('a')!.getAttribute('href')).toBe('/cobranca/contestacoes/old-1');
    expect([...product.querySelectorAll('button')].map((b) => b.textContent!.trim())).toEqual(['Corrigir dados do produto']);
    expect(el.textContent).toContain('Abatimento no valor');
  });

  it('devolução aceita pelo credor: aguardar devolução; enquanto aguarda, registrar devolução no lugar de resolver', async () => {
    permissions.set(['DISPUTE_MANAGE']);
    const accepted = {
      id: 'cr-2', disputeId: ID, requestId: null, source: 'CREDITOR_PORTAL' as const, position: 'ACCEPTS_CLAIM' as const, note: 'Aceita',
      receivedAt: '2026-11-05T10:00:00Z', recordedBy: 'u-9', recordedByName: 'Ana', evidenceIds: [], documentsInVerification: 0, documentsRejected: 0,
      commercialOutcome: 'RETURN_ACCEPTED' as const, outcomeAmount: null, returnDueDate: '2026-12-20',
    };
    const product = { request: 'RETURN' as const, invoiceNumber: null, receivedOn: null, affectedAmount: null };
    const before = await render(detail(dispute({ type: 'PRODUCT_OR_SERVICE', product }), { creditorResponses: [accepted] }));
    const buttons = (f: typeof before) => [...(f.nativeElement as HTMLElement).querySelectorAll('button')].map((b) => b.textContent!.trim());
    expect(buttons(before)).toContain('Aguardar devolução');
    expect(buttons(before)).toContain('Resolver');

    const awaiting = await render(
      detail(dispute({ type: 'PRODUCT_OR_SERVICE', product, productReturn: { status: 'AWAITING', dueDate: '2026-12-20', overdue: true, receivedOn: null, closedAt: null, closedBy: null, closedByName: null, closedFromReportId: null, report: null } }),
        { creditorResponses: [accepted] }),
    );
    const block = (awaiting.nativeElement as HTMLElement).querySelector('[data-tour="dispute-return"]')!;
    expect(block.textContent).toContain('Aguardando devolução até');
    expect(block.textContent).toContain('Prazo vencido');
    expect(buttons(awaiting)).toEqual(expect.arrayContaining(['Registrar devolução', 'Prorrogar prazo']));
    expect(buttons(awaiting)).not.toContain('Resolver');
    expect(buttons(awaiting)).not.toContain('Aguardar devolução');
  });

  /** Fase C1: o credor informou o recebimento no portal; o responsável confirma ou não confirma com motivo. */
  const openReport = {
    id: 'rr-1', outcome: 'RECEIVED' as const, reportedOn: '2026-12-01', reportedAt: '2026-12-02T12:00:00Z', note: 'Caixa amassada',
    status: 'OPEN' as const, current: true, decidedAt: null, decidedBy: null, decidedByName: null, declineReason: null,
  };
  const awaitingWith = (report: typeof openReport | null) => dispute({
    type: 'PRODUCT_OR_SERVICE', assigneeId: 'u-1', product: { request: 'RETURN', invoiceNumber: null, receivedOn: null, affectedAmount: null },
    productReturn: { status: 'AWAITING', dueDate: '2026-12-20', overdue: false, receivedOn: null, closedAt: null, closedBy: null, closedByName: null, closedFromReportId: null, report },
  });

  it('informação do credor aberta: o responsável confirma o recebimento', async () => {
    permissions.set(['DISPUTE_WORK']);
    const f = await render(detail(awaitingWith(openReport)));
    const block = (f.nativeElement as HTMLElement).querySelector('[data-tour="dispute-return-report"]')!;
    expect(block.textContent).toContain('O credor informou no portal que recebeu o produto em 01/12/2026');
    expect(block.textContent).toContain('Observação do credor: Caixa amassada');
    // uma ação primária só: a confirmação; "Registrar devolução" fica secundária
    const all = [...(f.nativeElement as HTMLElement).querySelectorAll('button')];
    const direct = all.find((b) => b.textContent?.includes('Registrar devolução'))!;
    expect(direct.className).toContain('btn-outline-secondary');
    expect(all.filter((b) => b.classList.contains('btn-primary')).map((b) => b.textContent!.trim())).toEqual(['Confirmar recebimento']);
    [...block.querySelectorAll('button')].find((b) => b.textContent?.includes('Confirmar recebimento'))!.click();
    expect(confirmations[0].details).toEqual([{ label: 'O credor informou', value: 'recebeu o produto em 01/12/2026' }]);
    const req = http.expectOne({ method: 'POST', url: `/api/v1/collection/disputes/${ID}/product-return/reports/rr-1/confirm` });
    req.flush(awaitingWith(null));
  });

  it('não confirmar pede o motivo, que vai ao servidor', async () => {
    permissions.set(['DISPUTE_WORK']);
    const f = await render(detail(awaitingWith(openReport)));
    const block = (f.nativeElement as HTMLElement).querySelector('[data-tour="dispute-return-report"]')!;
    [...block.querySelectorAll('button')].find((b) => b.textContent?.includes('Não confirmar'))!.click();
    expect(confirmations[0].reason).toBe('required');
    expect(confirmations[0].reasonMaxLength).toBe(500);
    const req = http.expectOne({ method: 'POST', url: `/api/v1/collection/disputes/${ID}/product-return/reports/rr-1/decline` });
    expect(req.request.body).toEqual({ reason: 'Credor corrigiu na origem' });
    req.flush(awaitingWith(null));
  });

  it('quem não trabalha a contestação vê a informação do credor sem as ações; encerrada mostra a origem', async () => {
    permissions.set(['DISPUTE_WORK']);
    const other = await render(detail({ ...awaitingWith(openReport), assigneeId: 'u-9' }));
    const block = (other.nativeElement as HTMLElement).querySelector('[data-tour="dispute-return-report"]')!;
    expect(block.querySelectorAll('button').length).toBe(0);
    expect(block.textContent).toContain('Quem confirma é o responsável pela contestação ou a gestão');

    const closed = await render(detail(dispute({
      type: 'PRODUCT_OR_SERVICE', product: { request: 'RETURN', invoiceNumber: null, receivedOn: null, affectedAmount: null },
      productReturn: { status: 'RECEIVED', dueDate: '2026-12-20', overdue: false, receivedOn: '2026-12-01', closedAt: '2026-12-03T12:00:00Z',
        closedBy: 'u-9', closedByName: 'Ana Analista', closedFromReportId: 'rr-1', report: { ...openReport, status: 'CONFIRMED' } },
    })));
    expect((closed.nativeElement as HTMLElement).querySelector('[data-tour="dispute-return"]')!.textContent)
      .toContain('Informado pelo credor no portal, confirmado por Ana Analista');
  });

  it('outro motivo não mostra o bloco do produto', async () => {
    permissions.set(['DISPUTE_MANAGE']);
    const f = await render(detail(dispute()));
    expect((f.nativeElement as HTMLElement).querySelector('[data-tour="dispute-product"]')).toBeNull();
  });

  it('gestão trabalha qualquer contestação: responsável, pedido ao credor e resolução', async () => {
    permissions.set(['DISPUTE_MANAGE']);
    const f = await render(detail(dispute()));
    expect(actions(f)).toEqual(['Responsável', 'Solicitar ao credor', 'Enviar para análise', 'Registrar desistência', 'Resolver']);
  });

  it('analista não responsável só consulta, com o aviso de quem é a contestação', async () => {
    permissions.set(['DISPUTE_WORK']);
    const f = await render(detail(dispute()));
    expect(actions(f)).toEqual([]);
    expect((f.nativeElement as HTMLElement).textContent).toContain('Contestação de Ana Analista');
  });

  it('sem responsável, quem trabalha contestações pode assumir', async () => {
    permissions.set(['DISPUTE_WORK']);
    const f = await render(detail(dispute({ assigneeId: null, assigneeName: null })));
    expect(actions(f)[0]).toBe('Pegar para mim');
    expect(actions(f)).toContain('Solicitar ao credor');
  });

  it('canal com o credor: pedido com status, e-mails e resposta registrada', async () => {
    permissions.set(['DISPUTE_MANAGE']);
    const f = await render(
      detail(dispute({ awaitingCreditorSince: '2026-11-02T10:00:00Z' }), {
        creditorRequests: [
          {
            id: 'r-1',
            disputeId: ID,
            sequenceNumber: 1,
            templateKey: 'NOT_RECOGNIZED',
            templateVersion: 0,
            to: ['contestacoes@alfa.test'],
            cc: [],
            replyTo: 'ana@assessoria.test',
            subject: 'Contestação ABCDEF12',
            body: 'Texto',
            requestedDueDate: '2026-11-07',
            status: 'SENT',
            overdue: true,
            sentAt: '2026-11-02T10:00:00Z',
            answeredAt: null,
            linkExpiresAt: null,
            linkDownloads: 0,
            titleIds: [],
            evidenceIds: [],
            requestedBy: 'u-1',
            requestedByName: 'Maria',
            createdAt: '2026-11-02T10:00:00Z',
            mails: [{ id: 'm-1', purpose: 'OVERDUE', status: 'SENT', attempts: 1, sentAt: '2026-11-08T11:05:00Z', failedAt: null, failureCode: null }],
          },
        ],
      }),
    );
    const card = (f.nativeElement as HTMLElement).querySelector('[data-tour="dispute-creditor-channel"]')!.textContent!;
    expect(card).toContain('Pedido 1');
    expect(card).toContain('Aguardando o credor');
    expect(card).toContain('retorno vencido');
    expect(card).toContain('Cobrança do retorno vencido: enviado');
    expect(actions(f)).toContain('Registrar resposta do credor');
  });

  it('resposta do credor por e-mail: a confirmar pelo responsável; quarentena só a gestão decide', async () => {
    permissions.set(['DISPUTE_WORK']);
    const reply = (over: Partial<MailReplyView>): MailReplyView => ({
      id: 'mr-1',
      disputeId: ID,
      requestId: 'r-1',
      requestSequence: 1,
      creditorId: 'c-1',
      sender: 'contestacoes@alfa.test',
      subject: 'Re: Contestação ABCDEF12',
      text: 'Confirmamos a baixa.',
      textTruncated: false,
      receivedAt: '2026-11-04T10:00:00Z',
      status: 'PENDING_CONFIRMATION',
      quarantineReason: null,
      releasable: false,
      authenticated: true,
      spf: 'PASS',
      dkim: 'PASS',
      dmarc: 'PASS',
      virus: 'PASS',
      spam: 'PASS',
      rawSha256: 'a'.repeat(64),
      rawSize: 1200,
      attachments: 1,
      evidenceIds: ['e-1'],
      attachmentsInVerification: 0,
      attachmentsRejected: 0,
      responseId: null,
      decidedBy: null,
      decidedByName: null,
      decidedAt: null,
      decisionNote: null,
      releasedByName: null,
      releasedAt: null,
      releaseNote: null,
      ...over,
    });
    const f = await render(detail(dispute({ assigneeId: 'u-1', assigneeName: 'Eu' })), [
      reply({}),
      reply({ id: 'mr-2', status: 'QUARANTINED', quarantineReason: 'SENDER_NOT_REGISTERED', releasable: true, sender: 'x@golpe.test' }),
    ]);
    const items = [...(f.nativeElement as HTMLElement).querySelectorAll('[data-tour="dispute-mail-reply"]')];
    expect(items).toHaveLength(2);
    expect(items[0].textContent).toContain('Remetente autenticado');
    expect(items[0].textContent).toContain('1 nas evidências');
    expect([...items[0].querySelectorAll('button')].map((b) => b.textContent!.trim())).toEqual(['Confirmar posição', 'Descartar', 'Original']);
    expect(items[1].textContent).toContain('Remetente não é contato de contestação do credor');
    // o analista não libera nem descarta a quarentena
    expect([...items[1].querySelectorAll('button')].map((b) => b.textContent!.trim())).toEqual(['Original']);
  });

  const threadRequest = () => ({
    id: 'r-1', disputeId: ID, sequenceNumber: 1, templateKey: 'NOT_RECOGNIZED', templateVersion: 0,
    to: ['contestacoes@alfa.test'], cc: ['juridico@alfa.test'], replyTo: null, subject: 'Contestação ABCDEF12', body: 'Texto',
    requestedDueDate: '2026-11-07', status: 'SENT' as const, overdue: false, sentAt: '2026-11-02T10:00:00Z', answeredAt: null,
    linkExpiresAt: null, linkDownloads: 0, titleIds: [], evidenceIds: [], requestedBy: 'u-1', requestedByName: 'Maria',
    createdAt: '2026-11-02T10:00:00Z', mails: [],
  });
  const threadReply = (over: Partial<MailReplyView> = {}): MailReplyView => ({
    id: 'mr-1', disputeId: ID, requestId: 'r-1', requestSequence: 1, creditorId: 'c-1', sender: 'contestacoes@alfa.test',
    subject: 'Re: Contestação ABCDEF12', text: 'Ok', textTruncated: false, receivedAt: '2026-11-04T10:00:00Z',
    status: 'PENDING_CONFIRMATION', quarantineReason: null, releasable: false, authenticated: true, spf: 'PASS', dkim: 'PASS',
    dmarc: 'PASS', virus: 'PASS', spam: 'PASS', rawSha256: 'a'.repeat(64), rawSize: 1, attachments: 0, evidenceIds: [],
    attachmentsInVerification: 0, attachmentsRejected: 0, responseId: null, decidedBy: null, decidedByName: null, decidedAt: null,
    decisionNote: null, releasedByName: null, releasedAt: null, releaseNote: null,
    ...over,
  }) as MailReplyView;

  it('canal com o credor: cada pedido é um fio com os dados em pares e as respostas por e-mail logo abaixo dele', async () => {
    permissions.set(['DISPUTE_WORK']);
    const f = await render(detail(dispute({ assigneeId: 'u-1', assigneeName: 'Eu' }), { creditorRequests: [threadRequest()] }), [threadReply()]);
    const thread = (f.nativeElement as HTMLElement).querySelector('[data-tour="dispute-creditor-channel"] .dp-thread')!;
    const terms = [...thread.querySelectorAll('.dp-mail--out dl > dt')].map((t) => t.textContent!.trim());
    expect(terms).toEqual(['Para', 'Cópia', 'Prazo pedido']);
    // a resposta por e-mail aparece dentro do fio do pedido, uma vez só, sem repetir a referência ao pedido
    expect(thread.querySelectorAll('[data-tour="dispute-mail-reply"]')).toHaveLength(1);
    expect((f.nativeElement as HTMLElement).querySelectorAll('[data-tour="dispute-mail-reply"]')).toHaveLength(1);
    expect(thread.querySelector('[data-tour="dispute-mail-reply"]')!.textContent).not.toContain('Pedido 1');
  });

  it('canal com o credor: e-mail de pedido fora da lista e resposta sem pedido aparecem depois dos fios, uma vez só', async () => {
    permissions.set(['DISPUTE_WORK']);
    const orphanResponse = {
      id: 'cr-1', disputeId: ID, requestId: null, source: 'MANUAL' as const, position: 'INFORMATION' as const, note: 'Sem pedido',
      receivedAt: '2026-11-05T10:00:00Z', recordedBy: 'u-1', recordedByName: 'Eu', evidenceIds: [], documentsInVerification: 0, documentsRejected: 0,
      commercialOutcome: null, outcomeAmount: null, returnDueDate: null,
    };
    const f = await render(
      detail(dispute({ assigneeId: 'u-1', assigneeName: 'Eu' }), { creditorRequests: [threadRequest()], creditorResponses: [orphanResponse] }),
      [threadReply(), threadReply({ id: 'mr-2', requestId: 'r-9', requestSequence: 9 })],
    );
    const channel = (f.nativeElement as HTMLElement).querySelector('[data-tour="dispute-creditor-channel"]')!;
    expect(channel.querySelectorAll('[data-tour="dispute-mail-reply"]')).toHaveLength(2);
    expect(channel.querySelector('.dp-thread')!.querySelectorAll('[data-tour="dispute-mail-reply"]')).toHaveLength(1);
    // fora do fio, o e-mail diz a que pedido se refere
    expect(channel.querySelector(':scope > app-dispute-mail-replies')!.textContent).toContain('Pedido 9');
    expect(channel.querySelectorAll(':scope > app-creditor-response')).toHaveLength(1);
    expect(channel.querySelector('.dp-thread app-creditor-response')).toBeNull();
  });

  it('canal com o credor: os e-mails são lidos uma vez por contestação, compartilhados pelos fios', async () => {
    permissions.set(['DISPUTE_WORK']);
    const second = { ...threadRequest(), id: 'r-2', sequenceNumber: 2 };
    const fixture = TestBed.createComponent(DisputePage);
    fixture.componentRef.setInput('id', ID);
    fixture.detectChanges();
    http.expectOne(`/api/v1/collection/disputes/${ID}/detail`).flush(detail(dispute({ assigneeId: 'u-1', assigneeName: 'Eu' }), { creditorRequests: [threadRequest(), second] }));
    http.expectOne(`/api/v1/collection/disputes/${ID}/evidences`).flush([]);
    let mailReads = 0;
    for (let i = 0; i < 3; i++) {
      fixture.detectChanges();
      await Promise.resolve();
      for (const req of http.match((r) => r.method === 'GET')) {
        const url = req.request.url;
        if (url.includes('/mail-replies')) {
          mailReads++;
        }
        req.flush(url.includes('/mail-replies') ? [] : url.includes('/debtors') ? [{ id: 'd-1', name: 'João Devedor' }] : { id: 'c-1', tradeName: 'Banco Alfa', legalName: 'Banco Alfa S.A.' });
      }
    }
    expect(mailReads).toBe(1);
  });

  it('ajuste pendente: atalho leva ao cancelamento no título com o motivo sugerido', async () => {
    permissions.set(['DISPUTE_MANAGE', 'DEBT_TITLE_MANAGE']);
    const f = await render(
      detail(dispute({ status: 'RESOLVED', outcome: 'UPHELD', resolutionNote: 'Fraude confirmada', resolvedAt: '2026-11-05T12:00:00Z', adjustmentAction: 'CANCEL_TITLES', adjustmentStatus: 'PENDING' })),
    );
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const button = [...(f.nativeElement as HTMLElement).querySelectorAll('[data-tour="dispute-adjustment"] button')].find((b) => b.textContent?.includes('Cancelar no título')) as HTMLButtonElement;
    button.click();
    expect(navigate).toHaveBeenCalledWith(['/titulos', 't-1'], { queryParams: { acao: 'cancelar', motivo: 'Contestação ABCDEF12 procedente', codigo: 'DISPUTE_UPHELD' } });
    expect(actions(f)).toEqual(['Responder ao devedor']);
  });

  it('corrigir o valor: atalho abre a correção manual no título vinculada à contestação', async () => {
    permissions.set(['DISPUTE_MANAGE', 'TITLE_AMOUNT_ADJUST']);
    const f = await render(
      detail(dispute({ status: 'RESOLVED', type: 'WRONG_AMOUNT', outcome: 'PARTIALLY_UPHELD', resolutionNote: 'Juros', resolvedAt: '2026-11-05T12:00:00Z', adjustmentAction: 'ADJUST_AMOUNT', adjustmentStatus: 'PENDING' })),
    );
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const button = [...(f.nativeElement as HTMLElement).querySelectorAll('[data-tour="dispute-adjustment"] button')].find((b) => b.textContent?.includes('Corrigir o valor')) as HTMLButtonElement;
    button.click();
    expect(navigate).toHaveBeenCalledWith(['/titulos', 't-1'], { queryParams: { acao: 'corrigir-valor', contestacao: ID, motivo: 'Contestação ABCDEF12 procedente' } });
  });

  it('dispensar o ajuste exige motivo e chama o servidor', async () => {
    permissions.set(['DISPUTE_MANAGE']);
    const f = await render(
      detail(dispute({ status: 'RESOLVED', outcome: 'UPHELD', resolutionNote: 'ok', resolvedAt: '2026-11-05T12:00:00Z', adjustmentAction: 'CANCEL_TITLES', adjustmentStatus: 'PENDING' })),
    );
    const dismiss = [...(f.nativeElement as HTMLElement).querySelectorAll('button')].find((b) => b.textContent?.includes('Dispensar ajuste')) as HTMLButtonElement;
    expect([...(f.nativeElement as HTMLElement).querySelectorAll('button')].some((b) => b.textContent?.includes('Cancelar no título'))).toBe(false);
    dismiss.click();
    expect(confirmations[0].reason).toBe('required');
    const req = http.expectOne({ method: 'POST', url: `/api/v1/collection/disputes/${ID}/adjustment/dismiss` });
    expect(req.request.body).toEqual({ note: 'Credor corrigiu na origem' });
    req.flush(dispute({ status: 'RESOLVED', adjustmentStatus: 'DISMISSED' }));
  });
});
