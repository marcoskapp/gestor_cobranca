import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { ConfirmDialogData } from '../../shared/components/confirm-dialog/confirm-dialog';
import { ConfirmService } from '../../shared/components/confirm-dialog/confirm.service';
import { DeskConversation } from './creditor-requests.models';
import { DisputeCreditorMessages } from './dispute-creditor-messages';

const BASE = '/api/v1/creditor-requests';

function conversation(o: Partial<DeskConversation> = {}): DeskConversation {
  return {
    requestId: 'r1',
    disputeId: 'd1',
    open: true,
    awaitingAgency: true,
    awaitingAgencySince: '2026-12-07T12:00:00Z',
    agencyDueOn: '2026-12-09',
    overdue: false,
    messages: [
      {
        id: 'm1', sequenceNumber: 1, kind: 'TEXT', authorType: 'CREDITOR', authorId: 'cu1', authorName: null,
        sentAt: '2026-12-07T12:00:00Z', text: 'Segue o contrato.\n<img src=x>', anonymized: false,
        documents: [{ id: 'f1', fileName: 'contrato.pdf', contentType: 'application/pdf', size: 4096, sha256: 'a'.repeat(64),
          status: 'AVAILABLE', verdict: 'CLEAN', evidenceId: null, attachedAt: null }],
      },
    ],
    ...o,
  };
}

/** Mensagens do credor na ficha da contestação (fase C2): texto sem HTML, resposta e juntada só para quem trabalha. */
describe('mensagens do credor na contestação (assessoria)', () => {
  let http: HttpTestingController;
  const confirmations: ConfirmDialogData[] = [];

  beforeEach(() => {
    confirmations.length = 0;
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: ConfirmService, useValue: { confirm: (data: ConfirmDialogData) => (confirmations.push(data), of(true)) } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function render(workable: boolean, value: DeskConversation = conversation()): Promise<ComponentFixture<DisputeCreditorMessages>> {
    const fixture = TestBed.createComponent(DisputeCreditorMessages);
    fixture.componentRef.setInput('disputeId', 'd1');
    fixture.componentRef.setInput('workable', workable);
    fixture.detectChanges();
    http.expectOne(`${BASE}/disputes/d1`).flush(value);
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  const buttons = (f: ComponentFixture<unknown>) => [...(f.nativeElement as HTMLElement).querySelectorAll('button')];

  it('sem trabalhar a contestação: lê e baixa, sem responder nem juntar; o texto não vira HTML', async () => {
    const fixture = await render(false);
    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('Pessoa do credor (portal)');
    expect(root.textContent).toContain('responder até');
    expect(root.querySelector('.dcm-text img')).toBeNull();
    expect(root.querySelector('.dcm-text')!.textContent).toContain('<img src=x>');
    expect(buttons(fixture).some((b) => b.textContent?.includes('Baixar'))).toBe(true);
    expect(buttons(fixture).some((b) => b.textContent?.includes('Juntar como evidência'))).toBe(false);
    expect(root.querySelector('form')).toBeNull();
  });

  it('responde ao credor só com texto, com o aviso de não copiar o relato do devedor', async () => {
    const fixture = await render(true);
    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('Não copie o relato do devedor');
    const area = root.querySelector<HTMLTextAreaElement>('textarea')!;
    area.value = 'Recebemos, vamos analisar.';
    area.dispatchEvent(new Event('input'));
    root.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    const req = http.expectOne(`${BASE}/r1/replies`);
    expect(req.request.body).toEqual({ text: 'Recebemos, vamos analisar.' });
    req.flush(conversation({ awaitingAgency: false, agencyDueOn: null }));
    await fixture.whenStable();
    fixture.detectChanges();
    expect(root.textContent).not.toContain('responder até');
  });

  it('juntar como evidência pede confirmação e avisa a ficha para recarregar as evidências', async () => {
    const fixture = await render(true);
    let changed = 0;
    fixture.componentInstance.changed.subscribe(() => changed++);
    buttons(fixture).find((b) => b.textContent?.includes('Juntar como evidência'))!.click();
    expect(confirmations[0].message).toContain('não pode ser desfeita');
    const req = http.expectOne(`${BASE}/r1/documents/f1/attach`);
    const attached = conversation();
    attached.messages[0].documents[0] = { ...attached.messages[0].documents[0], evidenceId: 'e1', attachedAt: '2026-12-07T14:00:00Z' };
    req.flush(attached);
    await fixture.whenStable();
    fixture.detectChanges();
    expect(changed).toBe(1);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('juntado como evidência');
    expect(buttons(fixture).some((b) => b.textContent?.includes('Juntar como evidência'))).toBe(false);
  });

  it('resposta recusada com 409: alerta no bloco, conversa recarregada e o texto digitado fica', async () => {
    const fixture = await render(true);
    const root = fixture.nativeElement as HTMLElement;
    const area = root.querySelector<HTMLTextAreaElement>('textarea')!;
    area.value = 'Vamos analisar.';
    area.dispatchEvent(new Event('input'));
    root.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    http.expectOne(`${BASE}/r1/replies`).flush(
      { status: 409, code: 'creditor_request.closed', detail: 'A contestação foi encerrada.' },
      { status: 409, statusText: 'Conflict' });
    TestBed.tick();
    http.expectOne(`${BASE}/disputes/d1`).flush(conversation({ open: false, awaitingAgency: false }));
    await fixture.whenStable();
    fixture.detectChanges();
    expect(root.querySelector('[role="alert"]')!.textContent).toContain('A resposta não foi enviada');
    expect(root.textContent).toContain('foi encerrada');
    expect(fixture.componentInstance['form'].getRawValue().text).toBe('Vamos analisar.');
  });

  it('documento juntado e depois removido (anonimização): mostra "Juntado como evidência" sem baixar', async () => {
    const value = conversation();
    value.messages[0].documents[0] = { ...value.messages[0].documents[0], fileName: null, status: 'REMOVED', evidenceId: 'e1',
      attachedAt: '2026-12-07T14:00:00Z' };
    const fixture = await render(true, value);
    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('Juntado como evidência');
    expect(buttons(fixture).some((b) => b.textContent?.includes('Baixar'))).toBe(false);
    expect(buttons(fixture).some((b) => b.textContent?.includes('ver nas evidências'))).toBe(true);
  });

  it('sem data de início da espera: não mostra "desde"', async () => {
    const fixture = await render(false, conversation({ awaitingAgencySince: null }));
    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('Aguardando a assessoria');
    expect(root.textContent).not.toContain('desde');
  });

  it('sem mensagens: orienta a usar o pedido formal', async () => {
    const fixture = await render(true, conversation({ requestId: null, awaitingAgency: false, agencyDueOn: null, messages: [] }));
    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('O credor ainda não escreveu');
    expect(root.querySelector('form')).toBeNull();
  });
});
