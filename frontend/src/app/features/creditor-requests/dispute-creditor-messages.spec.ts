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
          status: 'AVAILABLE', verdict: 'CLEAN', evidenceId: null, attachedAt: null, fromAgency: false }],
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

  it('responde ao credor só com texto, sem confirmação, com a chave do envio e o aviso de não copiar o relato', async () => {
    const fixture = await render(true);
    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('Não copie o relato do devedor');
    expect(root.textContent).toContain('primeiro nome e a inicial do sobrenome');
    const area = root.querySelector<HTMLTextAreaElement>('textarea')!;
    area.value = 'Recebemos, vamos analisar.';
    area.dispatchEvent(new Event('input'));
    root.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    const req = http.expectOne(`${BASE}/r1/replies`);
    expect(confirmations).toHaveLength(0);
    const body = req.request.body as FormData;
    expect(JSON.parse(await (body.get('message') as Blob).text())).toEqual({ text: 'Recebemos, vamos analisar.' });
    expect(body.getAll('files')).toHaveLength(0);
    expect(req.request.headers.get('Idempotency-Key')).toBeTruthy();
    req.flush(conversation({ awaitingAgency: false, agencyDueOn: null }));
    await fixture.whenStable();
    fixture.detectChanges();
    expect(root.textContent).not.toContain('responder até');
  });

  it('resposta com documentos: confere tipo e tamanho, confirma o envio com os nomes e manda os arquivos', async () => {
    const fixture = await render(true);
    const root = fixture.nativeElement as HTMLElement;
    const area = root.querySelector<HTMLTextAreaElement>('textarea')!;
    area.value = 'Segue o extrato.';
    area.dispatchEvent(new Event('input'));
    const pdf = new File(['%PDF-1.4'], 'extrato.pdf', { type: 'application/pdf' });
    const exe = new File(['MZ'], 'programa.exe', { type: 'application/x-msdownload' });
    fixture.componentInstance['pick']([pdf, exe] as unknown as FileList);
    fixture.detectChanges();
    expect(root.textContent).toContain('programa.exe: só PDF, PNG ou JPEG');
    expect(root.textContent).toContain('extrato.pdf');
    root.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    expect(confirmations[0].title).toBe('Enviar documentos ao credor');
    expect(confirmations[0].details).toEqual([{ label: 'Documento 1', value: 'extrato.pdf (0,0 MB)' }]);
    const req = http.expectOne(`${BASE}/r1/replies`);
    expect((req.request.body as FormData).getAll('files')).toHaveLength(1);
    const answered = conversation({ awaitingAgency: false });
    answered.messages.push({ id: 'm2', sequenceNumber: 2, kind: 'TEXT', authorType: 'USER', authorId: 'u1',
      authorName: 'Ana Analista', sentAt: '2026-12-07T13:00:00Z', text: 'Segue o extrato.', anonymized: false,
      documents: [{ id: 'f2', fileName: 'extrato.pdf', contentType: 'application/pdf', size: 1024, sha256: 'b'.repeat(64),
        status: 'AVAILABLE', verdict: 'CLEAN', evidenceId: null, attachedAt: null, fromAgency: true }] });
    req.flush(answered);
    await fixture.whenStable();
    fixture.detectChanges();
    expect(root.textContent).toContain('disponível ao credor');
    // documento da assessoria nunca vira evidência "do credor": só o do credor tem o botão
    expect(buttons(fixture).filter((b) => b.textContent?.includes('Juntar como evidência'))).toHaveLength(1);
    expect(fixture.componentInstance['files']()).toHaveLength(0);
  });

  it('documento sem o nome original (devedor anonimizado) continua disponível como "Documento"', async () => {
    const value = conversation();
    value.messages[0].documents[0] = { ...value.messages[0].documents[0], fileName: null };
    const fixture = await render(false, value);
    expect((fixture.nativeElement as HTMLElement).querySelector('.dcm-file')!.textContent).toContain('Documento');
    expect(buttons(fixture).some((b) => b.getAttribute('aria-label') === 'Baixar Documento (acesso registrado)')).toBe(true);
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
