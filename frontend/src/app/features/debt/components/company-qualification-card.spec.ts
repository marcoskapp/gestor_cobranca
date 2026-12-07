import { TestBed } from '@angular/core/testing';
import { EMPTY, of } from 'rxjs';
import { button, render, setup, text } from '../../../../testing/component-harness';
import { DialogService } from '../../../shared/dialog/dialog.service';
import { CompanyQualificationView, VerificationView } from '../data/company-qualification';
import { NotificationService } from '../../../core/notification/notification.service';
import { InsolvencyActions } from '../data/insolvency-actions';
import { CompanyQualificationCard } from './company-qualification-card';
import { CompanyVerificationDialog } from './company-verification-dialog';

const URL = '/api/v1/debtors/d-1/company-qualification';

const registration: VerificationView = {
  id: 'v-1',
  kind: 'REGISTRATION_STATUS',
  source: 'RECEITA_FEDERAL',
  result: 'ACTIVE',
  verifiedOn: '2026-11-30',
  stale: false,
  note: 'Comprovante emitido no dia',
  reputationScore: null,
  complaintCount: null,
  recordedAt: '2026-11-30T13:00:00Z',
  origin: 'MANUAL',
  registry: null,
};

const reputation: VerificationView = {
  ...registration,
  id: 'v-2',
  kind: 'REPUTATION',
  source: 'RECLAME_AQUI',
  result: 'RECORDED',
  verifiedOn: '2026-05-01',
  stale: true,
  note: null,
  reputationScore: 6.8,
  complaintCount: 42,
};

function view(overrides: Partial<CompanyQualificationView> = {}): CompanyQualificationView {
  return {
    debtorId: 'd-1',
    company: true,
    enabled: true,
    canRecord: true,
    canRegisterInsolvency: false,
    insolvencyActive: false,
    canCheckRegistry: false,
    registryMonth: null,
    registryCheck: null,
    alerts: [],
    canDismissAlerts: false,
    summary: { status: 'VERIFIED', reasons: ['REGISTRATION_ACTIVE', 'ADDRESS_MATCHES'], stale: false, divergent: false, naturalPerson: false },
    checks: [
      { kind: 'REGISTRATION_STATUS', latest: registration },
      { kind: 'ADDRESS', latest: null },
      { kind: 'PHONE', latest: null },
      { kind: 'COMMERCIAL_PRESENCE', latest: null },
      { kind: 'REPUTATION', latest: reputation },
    ],
    history: [registration, reputation],
    ...overrides,
  };
}

describe('CompanyQualificationCard (situação da empresa na ficha)', () => {
  const open = vi.fn();
  const register = vi.fn(() => EMPTY);
  const providers = [
    { provide: DialogService, useValue: { open } },
    { provide: InsolvencyActions, useValue: { register, revision: () => 0 } },
  ];
  afterEach(() => vi.clearAllMocks());

  it('pessoa física ou sem permissão de consulta: nada é consultado nem exibido', async () => {
    let calls = 0;
    const h = setup(CompanyQualificationCard, ['DEBTOR_VIEW', 'DEBTOR_QUALIFY'], 'u-1', providers);
    const f = await render(CompanyQualificationCard, h.http, () => (calls++, view()), { debtorId: 'd-1', personType: 'COMPANY' });
    expect(calls).toBe(0);
    expect(text(f).trim()).toBe('');

    TestBed.resetTestingModule();
    const h2 = setup(CompanyQualificationCard, ['DEBTOR_QUALIFY_VIEW'], 'u-1', providers);
    const f2 = await render(CompanyQualificationCard, h2.http, () => (calls++, view()), { debtorId: 'd-1', personType: 'INDIVIDUAL' });
    expect(calls).toBe(0);
    expect(text(f2).trim()).toBe('');
  });

  it('mostra o resumo com o motivo, as cinco verificações com fonte e data e o histórico recolhível', async () => {
    const h = setup(CompanyQualificationCard, ['DEBTOR_QUALIFY_VIEW'], 'u-1', providers);
    let calls = 0;
    const f = await render(CompanyQualificationCard, h.http, (url) => (url === URL ? (calls++, view({ canRecord: false })) : undefined), {
      debtorId: 'd-1',
      personType: 'COMPANY',
    });
    expect(calls).toBe(1);
    const t = text(f).replace(/\s+/g, ' ');
    expect(t).toContain('Situação da empresa');
    expect(t).toContain('Verificada');
    expect(t).toContain('CNPJ ativo · Endereço confere');
    expect(t).toContain('Situação cadastral');
    expect(t).toContain('Ativa');
    expect(t).toContain('Receita Federal (comprovante do CNPJ) · 30/11/2026');
    expect(t).toContain('Nota 6,8 · 42 reclamações');
    expect(t).toContain('Vencida');
    expect((t.match(/Não verificado/g) ?? []).length).toBe(3);
    // sem códigos internos na tela
    expect(t).not.toMatch(/REGISTRATION_|RECEITA_FEDERAL|RECORDED/);
    // sem DEBTOR_QUALIFY (canRecord falso), sem botão de registrar
    expect(button(f, 'Registrar verificação')).toBeUndefined();

    const toggle = button(f, 'Histórico de verificações (2)')!;
    expect(toggle.getAttribute('aria-expanded')).toBe('false');
    expect((f.nativeElement as HTMLElement).querySelector('#cq-history')).toBeNull();
    toggle.click();
    f.detectChanges();
    expect(toggle.getAttribute('aria-expanded')).toBe('true');
    expect((f.nativeElement as HTMLElement).querySelectorAll('#cq-history li').length).toBe(2);
  });

  it('com alerta, vencida e insolvência: alerta do marcador e aviso de verificação vencida', async () => {
    const h = setup(CompanyQualificationCard, ['DEBTOR_QUALIFY_VIEW'], 'u-1', providers);
    const f = await render(
      CompanyQualificationCard,
      h.http,
      (url) => (url === URL ? view({ insolvencyActive: true, canRegisterInsolvency: true, summary: { status: 'ALERT', reasons: ['INSOLVENCY_ACTIVE'], stale: true, divergent: false, naturalPerson: false } }) : undefined),
      { debtorId: 'd-1', personType: 'COMPANY' },
    );
    const t = text(f).replace(/\s+/g, ' ');
    expect(t).toContain('Com alerta');
    expect(t).toContain('Recuperação judicial ou falência registrada');
    expect(t).toContain('Verificação vencida (mais de 180 dias)');
    // o aviso do processo fica no topo da ficha (app-insolvency-notice): o bloco não repete
    expect((f.nativeElement as HTMLElement).querySelector('.alert')).toBeNull();
    // processo já ativo: sem o atalho para registrar de novo
    expect(t).not.toContain('Encontrou recuperação judicial ou falência?');
  });

  it('registrar verificação abre o formulário e recarrega; atalho leva ao marcador de insolvência', async () => {
    const h = setup(CompanyQualificationCard, ['DEBTOR_QUALIFY_VIEW', 'DEBTOR_QUALIFY', 'DEBTOR_MANAGE'], 'u-1', providers);
    const company = { name: 'Comercial Aurora Ltda', maskedDocument: '12.***.***/0001-**' };
    const f = await render(CompanyQualificationCard, h.http, (url) => (url === URL ? view({ canRegisterInsolvency: true }) : undefined), {
      debtorId: 'd-1',
      personType: 'COMPANY',
      company,
    });
    open.mockReturnValue({ afterClosed: () => of(undefined) });
    const row = (f.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('button[aria-label="Registrar verificação: Endereço"]')!;
    expect(row.textContent?.trim()).toBe('Registrar');
    expect((f.nativeElement as HTMLElement).querySelectorAll('button[aria-label^="Registrar verificação: "]').length).toBe(5);
    row.click();
    expect(open).toHaveBeenCalledWith(
      CompanyVerificationDialog,
      expect.objectContaining({ data: { debtorId: 'd-1', kind: 'ADDRESS', companyName: company.name, maskedDocument: company.maskedDocument } }),
    );
    open.mockClear();
    open.mockReturnValue({ afterClosed: () => of(registration) });
    button(f, 'Registrar verificação')!.click();
    expect(open).toHaveBeenCalledWith(
      CompanyVerificationDialog,
      expect.objectContaining({ data: { debtorId: 'd-1', companyName: company.name, maskedDocument: company.maskedDocument } }),
    );
    expect(h.notifications.success).toContain('Verificação registrada.');
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
    h.http.expectOne(URL).flush(view({ canRegisterInsolvency: true }));
    await new Promise((r) => setTimeout(r, 0));
    f.detectChanges();

    expect(text(f)).toContain('Encontrou recuperação judicial ou falência?');
    expect(text(f)).not.toContain('marcador');
    button(f, 'Registrar o processo')!.click();
    expect(register).toHaveBeenCalledWith('d-1');
  });

  it('sem base legal: atalho para a configuração com a permissão; sem ela, frase neutra', async () => {
    const h = setup(CompanyQualificationCard, ['DEBTOR_QUALIFY_VIEW', 'DEBTOR_QUALIFY_MANAGE'], 'u-1', providers);
    const disabled = view({ enabled: false, canRecord: false, summary: { status: 'NOT_VERIFIED', reasons: [], stale: false, divergent: false, naturalPerson: false } });
    const f = await render(CompanyQualificationCard, h.http, (url) => (url === URL ? disabled : undefined), { debtorId: 'd-1', personType: 'COMPANY' });
    const link = (f.nativeElement as HTMLElement).querySelector('app-config-link a');
    expect(link?.getAttribute('href')).toBe('/compliance/verificacao-de-empresas');
    expect(text(f)).toContain('Não verificada');
    expect(text(f)).toContain('Nenhuma verificação registrada.');

    TestBed.resetTestingModule();
    const h2 = setup(CompanyQualificationCard, ['DEBTOR_QUALIFY_VIEW', 'DEBTOR_QUALIFY'], 'u-1', providers);
    const f2 = await render(CompanyQualificationCard, h2.http, (url) => (url === URL ? disabled : undefined), { debtorId: 'd-1', personType: 'COMPANY' });
    expect(text(f2)).toContain('A assessoria ainda não habilitou a verificação de empresas. Fale com a área de Compliance.');
    expect((f2.nativeElement as HTMLElement).querySelector('app-config-link a')).toBeNull();

    // só consulta (sem registrar nem configurar): nenhum aviso
    TestBed.resetTestingModule();
    const h3 = setup(CompanyQualificationCard, ['DEBTOR_QUALIFY_VIEW'], 'u-1', providers);
    const f3 = await render(CompanyQualificationCard, h3.http, (url) => (url === URL ? disabled : undefined), { debtorId: 'd-1', personType: 'COMPANY' });
    expect(text(f3)).not.toContain('habilit');
    expect(text(f3)).toContain('Não verificada');
  });

  it('devedor anonimizado (sem verificações nem linhas): só o resumo, sem registrar', async () => {
    const h = setup(CompanyQualificationCard, ['DEBTOR_QUALIFY_VIEW', 'DEBTOR_QUALIFY'], 'u-1', providers);
    const anonymized = view({ canRecord: false, checks: [], history: [], summary: { status: 'NOT_VERIFIED', reasons: [], stale: false, divergent: false, naturalPerson: false } });
    const f = await render(CompanyQualificationCard, h.http, (url) => (url === URL ? anonymized : undefined), { debtorId: 'd-1', personType: 'COMPANY' });
    const el = f.nativeElement as HTMLElement;
    expect(text(f)).toContain('Não verificada');
    expect(text(f)).toContain('Nenhuma verificação registrada.');
    expect(el.querySelector('.cq-checks')).toBeNull();
    expect(text(f)).not.toContain('Histórico de verificações');
    expect(el.querySelector('button')).toBeNull();
  });

  it('falha ao carregar: avisa e oferece nova tentativa', async () => {
    const h = setup(CompanyQualificationCard, ['DEBTOR_QUALIFY_VIEW'], 'u-1', providers);
    const f = TestBed.createComponent(CompanyQualificationCard);
    f.componentRef.setInput('debtorId', 'd-1');
    f.componentRef.setInput('personType', 'COMPANY');
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
    h.http.expectOne(URL).flush({ status: 500 }, { status: 500, statusText: 'Erro' });
    await new Promise((r) => setTimeout(r, 0));
    f.detectChanges();
    expect(text(f)).toContain('Não foi possível carregar a situação da empresa.');
    button(f, 'Tentar novamente')!.click();
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
    h.http.expectOne(URL).flush(view());
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
    f.detectChanges();
    expect(text(f)).toContain('Verificada');
  });

  const automatic: VerificationView = {
    ...registration,
    id: 'v-9',
    result: 'CLOSED',
    verifiedOn: '2026-11-01',
    note: null,
    origin: 'AUTOMATIC',
    registry: {
      referenceMonth: '2026-11',
      statusDate: '2024-05-10',
      specialStatus: 'JUDICIAL_RECOVERY',
      specialStatusDate: '2025-02-03',
      legalNature: 2062,
      naturalPerson: false,
      openedOn: '2010-03-01',
      mainCnae: 4711302,
      discarded: false,
    },
  };

  it('consulta à Receita: botão com a permissão, aviso do resultado e recarga', async () => {
    const notify = { success: vi.fn(), info: vi.fn(), error: vi.fn() };
    const h = setup(CompanyQualificationCard, ['DEBTOR_QUALIFY_VIEW', 'DEBTOR_QUALIFY'], 'u-1', [
      ...providers,
      { provide: NotificationService, useValue: notify },
    ]);
    const f = await render(CompanyQualificationCard, h.http, (url) => (url === URL ? view({ canCheckRegistry: true, registryMonth: '2026-11' }) : undefined), {
      debtorId: 'd-1',
      personType: 'COMPANY',
    });
    button(f, 'Consultar a Receita')!.click();
    f.detectChanges();
    const post = h.http.expectOne(URL + '/registry-check');
    expect(post.request.method).toBe('POST');
    expect(post.request.body).toBeNull();
    post.flush({ outcome: 'NOT_FOUND', referenceMonth: '2026-11', verification: null });
    await new Promise((r) => setTimeout(r, 0));
    expect(notify.info).toHaveBeenCalledWith(expect.stringContaining('não encontrado na base da Receita de novembro de 2026'));
    h.http.expectOne(URL).flush(view({ canCheckRegistry: true }));
  });

  it('verificação automática: mês da base, situação especial, abertura, CNAE e divergência sem códigos', async () => {
    const h = setup(CompanyQualificationCard, ['DEBTOR_QUALIFY_VIEW'], 'u-1', providers);
    const v = view({
      canRecord: false,
      registryMonth: '2026-11',
      registryCheck: automatic,
      summary: { status: 'ALERT', reasons: ['REGISTRATION_CLOSED', 'REGISTRATION_DIVERGENT'], stale: false, divergent: true, naturalPerson: false },
      checks: [{ kind: 'REGISTRATION_STATUS', latest: automatic }, { kind: 'ADDRESS', latest: null }, { kind: 'PHONE', latest: null }, { kind: 'COMMERCIAL_PRESENCE', latest: null }, { kind: 'REPUTATION', latest: null }],
      history: [automatic, { ...automatic, id: 'v-10', registry: { ...automatic.registry!, referenceMonth: '2026-12', discarded: true } }],
    });
    const f = await render(CompanyQualificationCard, h.http, (url) => (url === URL ? v : undefined), { debtorId: 'd-1', personType: 'COMPANY' });
    button(f, 'Histórico de verificações (2)')!.click();
    f.detectChanges();
    const t = text(f).replace(/\s+/g, ' ');
    expect(t).toContain('Base da Receita de novembro de 2026');
    expect(t).toContain('Recuperação judicial');
    expect(t).toContain('aberta em 01/03/2010 · atividade principal (CNAE 4711-3/02) · Sociedade limitada');
    expect(t).toContain('A Receita (base de novembro de 2026) indica Baixada');
    expect(t).toContain('Desconsiderada (a Receita voltou ao mês anterior)');
    expect(t).not.toMatch(/JUDICIAL_RECOVERY|AUTOMATIC|REGISTRATION_/);
    expect(button(f, 'Consultar a Receita')).toBeUndefined();
  });

  it('MEI pela Receita: explica que só a situação cadastral conta', async () => {
    const h = setup(CompanyQualificationCard, ['DEBTOR_QUALIFY_VIEW'], 'u-1', providers);
    const mei: VerificationView = { ...automatic, result: 'ACTIVE', registry: { ...automatic.registry!, legalNature: 2135, naturalPerson: true, openedOn: null, mainCnae: null, specialStatus: null, specialStatusDate: null } };
    const v = view({
      registryCheck: mei,
      summary: { status: 'PARTIAL', reasons: ['REGISTRATION_ACTIVE'], stale: false, divergent: false, naturalPerson: true },
      checks: [{ kind: 'REGISTRATION_STATUS', latest: mei }],
      history: [mei],
    });
    const f = await render(CompanyQualificationCard, h.http, (url) => (url === URL ? v : undefined), { debtorId: 'd-1', personType: 'COMPANY' });
    const t = text(f).replace(/\s+/g, ' ');
    expect(t).toContain('Empresário individual ou MEI, segundo a Receita: só a situação cadastral é considerada.');
    expect(t).not.toContain('Telefone comercial');
    expect(t).toContain('Empresário individual');
  });

  it('alerta da Receita: o que fazer, registrar o processo e dispensar com motivo para quem pode', async () => {
    const h = setup(CompanyQualificationCard, ['DEBTOR_QUALIFY_VIEW', 'DEBTOR_MANAGE'], 'u-1', providers);
    const alerts = [
      { id: 'a-1', debtorId: 'd-1', debtorName: null, kind: 'INSOLVENCY' as const, situation: 'JUDICIAL_RECOVERY', situationDate: '2025-02-03', branchOnly: false, referenceMonth: '2026-11', openedAt: '2026-12-01T10:00:00Z' },
      { id: 'a-2', debtorId: 'd-1', debtorName: null, kind: 'REGISTRATION' as const, situation: 'UNFIT', situationDate: '2024-05-10', branchOnly: true, referenceMonth: '2026-11', openedAt: '2026-12-01T10:00:00Z' },
    ];
    const f = await render(CompanyQualificationCard, h.http, (url) => (url === URL ? view({ alerts, canDismissAlerts: true, canRegisterInsolvency: true }) : undefined), {
      debtorId: 'd-1',
      personType: 'COMPANY',
    });
    const t = text(f).replace(/\s+/g, ' ');
    expect(t).toContain('Recuperação judicial na Receita desde 03/02/2025 (base de novembro de 2026)');
    expect(t).toContain('CNPJ inapto na Receita');
    expect(t).toContain('matriz está ativa: confira antes de qualquer ação');
    expect(t).not.toMatch(/JUDICIAL_RECOVERY|UNFIT|INSOLVENCY/);
    expect(button(f, 'Registrar o processo')).toBeDefined();
    open.mockReturnValue({ afterClosed: () => EMPTY });
    button(f, 'Dispensar com motivo')!.click();
    expect(open).toHaveBeenCalled();
  });

  it('alerta sem permissão de dispensar: só o aviso', async () => {
    const h = setup(CompanyQualificationCard, ['DEBTOR_QUALIFY_VIEW'], 'u-1', providers);
    const alerts = [{ id: 'a-1', debtorId: 'd-1', debtorName: null, kind: 'REGISTRATION' as const, situation: 'CLOSED', situationDate: null, branchOnly: false, referenceMonth: '2026-11', openedAt: '2026-12-01T10:00:00Z' }];
    const f = await render(CompanyQualificationCard, h.http, (url) => (url === URL ? view({ alerts }) : undefined), { debtorId: 'd-1', personType: 'COMPANY' });
    expect(text(f)).toContain('peça ao credor a devolução dos títulos');
    expect(button(f, 'Dispensar com motivo')).toBeUndefined();
  });
});
