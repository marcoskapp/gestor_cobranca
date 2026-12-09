import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { agreement, proposal } from '../../../../testing/negotiation-fixtures';
import { provideAppLocale } from '../../../core/config/app-locale';
import { provideBootstrapDefaults } from '../../../core/config/bootstrap.config';
import { provideBootstrapComponentDefaults } from '../../../core/config/bootstrap-components.config';
import { NotificationService } from '../../../core/notification/notification.service';
import { DIALOG_DATA, DialogRef } from '../../../shared/dialog/dialog-ref';
import { CloseAgreementData, CloseAgreementDialog, acceptanceChannel } from './close-agreement-dialog';

describe('CloseAgreementDialog (fechar o acordo sem sair da estação)', () => {
  let http: HttpTestingController;
  const close = vi.fn();

  function setup(overrides: Partial<CloseAgreementData> = {}): ComponentFixture<CloseAgreementDialog> {
    const data: CloseAgreementData = {
      proposal: proposal({ status: 'DRAFT', channel: null }),
      details: [{ label: 'Total', value: 'R$ 3.000,00' }],
      channel: 'WHATSAPP',
      canFormalize: true,
      canPix: true,
      ...overrides,
    };
    TestBed.configureTestingModule({
      imports: [CloseAgreementDialog],
      providers: [
        provideAppLocale(),
        provideBootstrapDefaults(),
        provideBootstrapComponentDefaults(),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: DIALOG_DATA, useValue: data },
        { provide: DialogRef, useValue: { close } },
        { provide: NotificationService, useValue: { success: vi.fn(), error: vi.fn(), info: vi.fn() } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(CloseAgreementDialog);
    fixture.detectChanges();
    // situação do link de leitura (nenhum enviado)
    http.match('/api/v1/negotiation/proposals/p-1/term-link').forEach((r) => r.flush(null));
    fixture.detectChanges();
    return fixture;
  }

  const TERM_VERSION = 'b'.repeat(64);
  /** O atendente baixa o termo para apresentar ao devedor. */
  const presentTerm = (f: ComponentFixture<CloseAgreementDialog>) => {
    [...el(f).querySelectorAll('button')].find((b) => b.textContent?.includes('Baixar o termo'))!.click();
    http
      .expectOne({ method: 'GET', url: '/api/v1/negotiation/proposals/p-1/term-preview' })
      .flush(new Blob(['%PDF']), { headers: { 'X-Term-Version': TERM_VERSION } });
    f.detectChanges();
  };

  afterEach(() => {
    http.verify();
    vi.clearAllMocks();
  });

  const el = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
  const submit = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLButtonElement>('button[type="submit"]')!;
  const type = (f: ComponentFixture<CloseAgreementDialog>, value: string) => {
    f.componentInstance['form'].controls.typed.setValue(value);
    f.detectChanges();
  };

  it('canal do aceite vem do atendimento; aceite e formalização num passo só, com a confirmação digitada', () => {
    const fixture = setup();
    expect(fixture.componentInstance['form'].controls.channel.value).toBe('WHATSAPP');
    expect(el(fixture).textContent).toContain('Preenchido com o canal do atendimento.');
    expect(submit(fixture).textContent).toContain('Registrar aceite e formalizar');
    expect(submit(fixture).disabled).toBe(true);
    type(fixture, 'formalizar');
    // sem o termo apresentado ao devedor, o aceite não sai e o bloco do termo diz o que falta
    submit(fixture).click();
    fixture.detectChanges();
    http.expectNone('/api/v1/negotiation/proposals/p-1/accept');
    expect(el(fixture).textContent).toContain('Apresente o termo ao devedor ou envie o link de leitura');
    presentTerm(fixture);
    expect(submit(fixture).disabled).toBe(false);
    expect(el(fixture).textContent).not.toContain('Apresente o termo ao devedor ou envie o link de leitura');

    submit(fixture).click();
    const accept = http.expectOne({ method: 'POST', url: '/api/v1/negotiation/proposals/p-1/accept' });
    expect(accept.request.body).toEqual({ channel: 'WHATSAPP', reference: null, termVersion: TERM_VERSION, termDelivery: 'PRESENTED_BY_AGENT' });
    accept.flush(proposal({ status: 'ACCEPTED' }));
    http.expectOne({ method: 'POST', url: '/api/v1/negotiation/proposals/p-1/formalize' }).flush(agreement());
    fixture.detectChanges();
    expect(el(fixture).textContent).toContain('Acordo formalizado');
    expect(el(fixture).textContent).toContain('Pix da 2ª parcela');

    [...el(fixture).querySelectorAll('button')].find((b) => b.textContent?.includes('Gerar Pix'))!.click();
    expect(close).toHaveBeenCalledWith(expect.objectContaining({ pix: true, agreement: expect.objectContaining({ id: 'a-1' }) }));
  });

  it('se a formalização falha depois do aceite, o diálogo continua no passo de formalizar', () => {
    const fixture = setup();
    type(fixture, 'FORMALIZAR');
    presentTerm(fixture);
    submit(fixture).click();
    http.expectOne('/api/v1/negotiation/proposals/p-1/accept').flush(proposal({ status: 'ACCEPTED' }));
    http.expectOne('/api/v1/negotiation/proposals/p-1/formalize').flush({ code: 'proposal.expired' }, { status: 422, statusText: 'Unprocessable' });
    fixture.detectChanges();
    expect(submit(fixture).textContent).toContain('Formalizar');
    expect(el(fixture).textContent).toContain('O aceite do devedor já está registrado.');
    expect(el(fixture).querySelector('select')).toBeNull();

    submit(fixture).click();
    http.expectOne('/api/v1/negotiation/proposals/p-1/formalize').flush(agreement());
    fixture.detectChanges();
    expect(el(fixture).textContent).toContain('Acordo formalizado');
  });

  it('sem alçada para formalizar: só o aceite, sem pedir a confirmação digitada', () => {
    const fixture = setup({ canFormalize: false, channel: null, proposal: proposal({ status: 'APPROVED', channel: 'PHONE' }) });
    expect(fixture.componentInstance['form'].controls.channel.value).toBe('PHONE');
    expect(el(fixture).textContent).toContain('Sua alçada não formaliza acordos');
    expect(submit(fixture).textContent).toContain('Registrar aceite');
    expect(el(fixture).textContent).not.toContain('para confirmar');
    presentTerm(fixture);
    submit(fixture).click();
    http.expectOne('/api/v1/negotiation/proposals/p-1/accept').flush(proposal({ status: 'ACCEPTED' }));
    http.expectNone('/api/v1/negotiation/proposals/p-1/formalize');
    expect(close).toHaveBeenCalledWith(expect.objectContaining({ agreement: null, proposal: expect.objectContaining({ status: 'ACCEPTED' }) }));
  });

  it('aceite já registrado e sem alçada para formalizar: sem botão de envio, só "Voltar ao caso"', () => {
    const fixture = setup({ canFormalize: false, proposal: proposal({ status: 'ACCEPTED' }) });
    expect(el(fixture).querySelector('button[type="submit"]')).toBeNull();
    expect(el(fixture).textContent).toContain('Sua alçada não formaliza acordos');
    const back = [...el(fixture).querySelectorAll('button')].find((b) => b.textContent?.includes('Voltar ao caso'));
    expect(back).toBeDefined();
    back!.click();
    expect(close).toHaveBeenCalledWith(expect.objectContaining({ agreement: null }));
    http.expectNone('/api/v1/negotiation/proposals/p-1/formalize');
  });

  it('termo mudou depois de apresentado: o aceite é recusado e o termo precisa ser apresentado de novo', () => {
    const fixture = setup({ canFormalize: false });
    presentTerm(fixture);
    submit(fixture).click();
    http
      .expectOne('/api/v1/negotiation/proposals/p-1/accept')
      .flush({ code: 'proposal.term_changed', detail: 'O termo mudou' }, { status: 409, statusText: 'Conflict' });
    http.expectOne('/api/v1/negotiation/proposals/p-1/term-link').flush(null);
    fixture.detectChanges();
    // a escolha foi desfeita: registrar de novo pede o termo atual, sem chamar o servidor
    submit(fixture).click();
    fixture.detectChanges();
    http.expectNone('/api/v1/negotiation/proposals/p-1/accept');
    expect(el(fixture).textContent).toContain('Apresente o termo ao devedor ou envie o link de leitura');
    expect(close).not.toHaveBeenCalled();
  });

  it('link de leitura enviado e sem falha: o aceite vai com o termo do link', () => {
    const fixture = setup({ canFormalize: false });
    const radio = [...el(fixture).querySelectorAll<HTMLInputElement>('input[type="radio"]')].find((r) => r.id.endsWith('-link'))!;
    radio.click();
    fixture.detectChanges();
    http.expectOne('/api/v1/negotiation/proposals/p-1/term-link/channels').flush([
      { channel: 'EMAIL', allowed: true, reasons: [], nextAllowedAt: null, contactId: 'c-1', maskedContact: 'a***@x.com' },
      { channel: 'WHATSAPP', allowed: false, reasons: ['WHATSAPP_WINDOW_CLOSED'], nextAllowedAt: null, contactId: 'c-2', maskedContact: '(11) ****-0001' },
    ]);
    fixture.detectChanges();
    expect(el(fixture).textContent).toContain('fora da janela de 24 h do WhatsApp');
    [...el(fixture).querySelectorAll('button')].find((b) => b.textContent?.includes('Enviar o link'))!.click();
    const send = http.expectOne({ method: 'POST', url: '/api/v1/negotiation/proposals/p-1/term-link' });
    expect(send.request.body).toEqual({ channel: 'EMAIL', contactId: 'c-1' });
    send.flush({ linkId: 'l-1', messageId: 'm-1', messageStatus: 'QUEUED', blockReasons: [], expiresAt: '2026-12-12T12:00:00Z', termVersion: TERM_VERSION });
    http.expectOne('/api/v1/negotiation/proposals/p-1/term-link').flush({
      linkId: 'l-1', termVersion: TERM_VERSION, termModel: 'PLATFORM:1', origin: 'AGENT', createdAt: '2026-12-09T12:00:00Z',
      expiresAt: '2026-12-12T12:00:00Z', channel: 'EMAIL', messageId: 'm-1', dispatchedAt: '2026-12-09T12:00:00Z', dispatchStatus: 'QUEUED',
      openCount: 0, lastOpenedAt: null, revokedAt: null, revokeReason: null, usable: true, delivered: true,
    });
    fixture.detectChanges();
    expect(el(fixture).textContent).toContain('O devedor ainda não abriu o termo.');
    submit(fixture).click();
    const accept = http.expectOne('/api/v1/negotiation/proposals/p-1/accept');
    expect(accept.request.body).toEqual(expect.objectContaining({ termVersion: TERM_VERSION, termDelivery: 'READING_LINK' }));
    accept.flush(proposal({ status: 'ACCEPTED' }));
  });

  it('canal do chat do portal não vira canal de aceite da estação', () => {
    expect(acceptanceChannel('PHONE')).toBe('PHONE');
    expect(acceptanceChannel('LETTER')).toBe('');
    expect(acceptanceChannel(null)).toBe('');
  });
});
