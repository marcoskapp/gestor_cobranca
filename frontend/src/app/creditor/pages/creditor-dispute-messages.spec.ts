import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { CreditorSession } from '../data/creditor-session';
import { CreditorDisputeMessages, CreditorMe } from '../data/creditor.models';
import { CreditorDisputeMessagesBlock } from './creditor-dispute-messages';

const URL = '/api/creditor/v1/disputes/d1/messages';

function me(permissions: string[]): CreditorMe {
  return { userId: 'u1', name: 'Ana Souza', email: 'ana@banco.test', role: 'JURIDICO', roleLabel: 'Jurídico', permissions,
    creditorId: 'c1', creditorName: 'Banco A', tenantSlug: 'aurora', tenantName: 'Aurora', lastLoginAt: null, siteSlug: null };
}

function conversation(o: Partial<CreditorDisputeMessages> = {}): CreditorDisputeMessages {
  return {
    readOnly: false,
    awaitingAgency: true,
    agencyDueOn: '2026-12-09',
    agencyOverdue: false,
    messages: [
      { id: 'm1', sequenceNumber: 1, kind: 'TEXT', author: 'YOU', authorName: null, sentAt: '2026-12-07T12:00:00Z',
        text: 'Segue o extrato.\n<b>sem negrito</b>',
        documents: [{ id: 'f1', fileName: 'extrato.pdf', size: 2048, status: 'IN_VERIFICATION', notScanned: false, sha256: null,
          fromAgency: false, downloadable: false }] },
      { id: 'm2', sequenceNumber: 2, kind: 'TEXT', author: 'AGENCY', authorName: 'Carla M.', sentAt: '2026-12-07T13:00:00Z',
        text: 'Recebido, obrigado.', documents: [] },
    ],
    ...o,
  };
}

/** Mensagens da contestação no portal do credor (fase C2): texto só por interpolação, envio só com a permissão. */
describe('mensagens da contestação no portal do credor', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function render(permissions: string[], value: CreditorDisputeMessages = conversation())
    : Promise<ComponentFixture<CreditorDisputeMessagesBlock>> {
    TestBed.inject(CreditorSession).start({ status: 'AUTHENTICATED', accessToken: 't', accessTokenExpiresAt: null, stepToken: null,
      me: me(permissions) });
    const fixture = TestBed.createComponent(CreditorDisputeMessagesBlock);
    fixture.componentRef.setInput('disputeId', 'd1');
    fixture.detectChanges();
    http.expectOne(URL).flush(value);
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  function submit(fixture: ComponentFixture<CreditorDisputeMessagesBlock>, text: string): void {
    const area = (fixture.nativeElement as HTMLElement).querySelector<HTMLTextAreaElement>('textarea')!;
    area.value = text;
    area.dispatchEvent(new Event('input'));
    (fixture.nativeElement as HTMLElement).querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
  }

  it('mostra a conversa com os autores e o prazo da assessoria; o texto nunca vira HTML', async () => {
    const fixture = await render(['CREDITOR_PORTAL_OVERVIEW']);
    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('Você');
    expect(root.textContent).toContain('Assessoria · Carla M.');
    expect(root.textContent).toContain('A assessoria responde até');
    expect(root.textContent).toContain('em verificação de segurança');
    expect(root.querySelector('.cdm-text b')).toBeNull();
    expect(root.querySelector('.cdm-text')!.textContent).toContain('<b>sem negrito</b>');
    // documento em verificação não tem download; sem a permissão, não há formulário
    expect([...root.querySelectorAll('button')].some((b) => b.textContent?.includes('Baixar'))).toBe(false);
    expect(root.querySelector('form')).toBeNull();
    expect(root.textContent).toContain('Gestão de recuperação e Jurídico');
  });

  it('documento da assessoria: só quem responde contestações baixa; os demais veem quem baixa', async () => {
    const value = conversation();
    value.messages[1] = { ...value.messages[1], authorName: null, documents: [{ id: 'f2', fileName: null, size: 1024,
      status: 'AVAILABLE', notScanned: false, sha256: 'c'.repeat(64), fromAgency: true, downloadable: false }] };
    const fixture = await render(['CREDITOR_PORTAL_OVERVIEW'], value);
    const root = fixture.nativeElement as HTMLElement;
    // sem o nome de quem respondeu (usuário não encontrado): só "Assessoria"
    expect([...root.querySelectorAll('.cdm-item strong')].map((e) => e.textContent)).toEqual(['Você', 'Assessoria']);
    expect(root.textContent).toContain('Documento');
    expect([...root.querySelectorAll('button')].some((b) => b.textContent?.includes('Baixar'))).toBe(false);
    expect(root.textContent).toContain('Só os perfis Gestão de recuperação e Jurídico baixam os documentos da assessoria.');
  });

  it('envia o texto com a chave de idempotência e mantém a mesma chave ao tentar de novo', async () => {
    const fixture = await render(['CREDITOR_PORTAL_OVERVIEW', 'CREDITOR_DISPUTE_RESPOND']);
    submit(fixture, 'Precisamos do contrato.');
    const first = http.expectOne((r) => r.method === 'POST' && r.url === URL);
    const key = first.request.headers.get('Idempotency-Key');
    expect(key).toBeTruthy();
    expect(first.request.body).toBeInstanceOf(FormData);
    first.flush({ code: 'x', detail: 'Falha temporária' }, { status: 503, statusText: 'Unavailable' });
    await fixture.whenStable();
    fixture.detectChanges();

    submit(fixture, 'Precisamos do contrato.');
    const retry = http.expectOne((r) => r.method === 'POST' && r.url === URL);
    expect(retry.request.headers.get('Idempotency-Key')).toBe(key);
    retry.flush(conversation());
    await fixture.whenStable();
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Mensagem enviada.');
  });

  it('limite diário: explica e sugere outro canal', async () => {
    const fixture = await render(['CREDITOR_PORTAL_OVERVIEW', 'CREDITOR_DISPUTE_RESPOND']);
    submit(fixture, 'Mais uma.');
    http.expectOne((r) => r.method === 'POST' && r.url === URL)
      .flush({ code: 'creditor_request.daily_limit', detail: 'x' }, { status: 429, statusText: 'Too Many Requests' });
    await fixture.whenStable();
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('limite diário');
  });

  it('mensagem alterada depois de uma tentativa: chave reutilizada explica e a chave muda', async () => {
    const fixture = await render(['CREDITOR_PORTAL_OVERVIEW', 'CREDITOR_DISPUTE_RESPOND']);
    submit(fixture, 'Primeira versão.');
    const first = http.expectOne((r) => r.method === 'POST' && r.url === URL);
    const key = first.request.headers.get('Idempotency-Key');
    first.flush({ code: 'idempotency.key_reused', detail: 'x' }, { status: 409, statusText: 'Conflict' });
    TestBed.tick();
    http.expectOne((r) => r.method === 'GET' && r.url === URL).flush(conversation());
    await fixture.whenStable();
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('A mensagem mudou depois de uma tentativa anterior');

    submit(fixture, 'Primeira versão.');
    const retry = http.expectOne((r) => r.method === 'POST' && r.url === URL);
    expect(retry.request.headers.get('Idempotency-Key')).not.toBe(key);
    retry.flush(conversation());
    await fixture.whenStable();
  });

  it('texto alterado: chave nova e o "Mensagem enviada." some', async () => {
    const fixture = await render(['CREDITOR_PORTAL_OVERVIEW', 'CREDITOR_DISPUTE_RESPOND']);
    submit(fixture, 'Uma.');
    const first = http.expectOne((r) => r.method === 'POST' && r.url === URL);
    const key = first.request.headers.get('Idempotency-Key');
    first.flush(conversation());
    await fixture.whenStable();
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('Mensagem enviada.');
    const area = root.querySelector<HTMLTextAreaElement>('textarea')!;
    area.value = 'Outra';
    area.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(root.textContent).not.toContain('Mensagem enviada.');
    submit(fixture, 'Outra.');
    const second = http.expectOne((r) => r.method === 'POST' && r.url === URL);
    expect(second.request.headers.get('Idempotency-Key')).not.toBe(key);
    second.flush(conversation());
    await fixture.whenStable();
  });

  it('contestação encerrada durante a escrita: explica e recarrega a conversa', async () => {
    const fixture = await render(['CREDITOR_PORTAL_OVERVIEW', 'CREDITOR_DISPUTE_RESPOND']);
    submit(fixture, 'Ainda dá?');
    http.expectOne((r) => r.method === 'POST' && r.url === URL)
      .flush({ code: 'dispute.not_open', detail: 'x' }, { status: 409, statusText: 'Conflict' });
    TestBed.tick();
    http.expectOne((r) => r.method === 'GET' && r.url === URL)
      .flush(conversation({ readOnly: true, awaitingAgency: false, agencyDueOn: null }));
    await fixture.whenStable();
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('só para leitura');
  });

  it('limite diário não diz que é "desta contestação" (o teto pode ser do credor)', async () => {
    const fixture = await render(['CREDITOR_PORTAL_OVERVIEW', 'CREDITOR_DISPUTE_RESPOND']);
    submit(fixture, 'Mais uma.');
    http.expectOne((r) => r.method === 'POST' && r.url === URL)
      .flush({ code: 'creditor_request.daily_limit', detail: 'x' }, { status: 429, statusText: 'Too Many Requests' });
    await fixture.whenStable();
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('desta contestação');
  });

  it('contestação encerrada: só leitura, sem formulário', async () => {
    const fixture = await render(['CREDITOR_PORTAL_OVERVIEW', 'CREDITOR_DISPUTE_RESPOND'],
      conversation({ readOnly: true, awaitingAgency: false, agencyDueOn: null }));
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('form')).toBeNull();
    expect(root.textContent).toContain('só para leitura');
  });
});
