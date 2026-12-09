import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { CreditorSession } from '../data/creditor-session';
import { CreditorDebtorAnalysis, CreditorDebtorTimeline, CreditorDebtorTimelineItem, CreditorMe } from '../data/creditor.models';
import { CreditorDebtorPage, filterFromQuery } from './creditor-debtor';
import { CreditorTitleDetailPage } from './creditor-title-detail';

function me(permissions: string[]): CreditorMe {
  return { userId: 'u1', name: 'Ana Souza', email: 'ana@banco.test', role: 'GESTOR', roleLabel: 'Gestão', permissions,
    creditorId: 'c1', creditorName: 'Banco A', tenantSlug: 'aurora', tenantName: 'Aurora', lastLoginAt: null, siteSlug: null };
}

const ALL = ['CREDITOR_PORTAL_OVERVIEW', 'CREDITOR_DEBTOR_ANALYSIS_VIEW', 'CREDITOR_DEBTOR_NAME_VIEW', 'CREDITOR_REQUEST_SEND'];

function analysis(over: Partial<CreditorDebtorAnalysis> = {}): CreditorDebtorAnalysis {
  return {
    anchorTitleId: 't1', documentMasked: '***.982.247-**', company: false, canShowDebtorName: true,
    indicators: { openBalance: 1500, titlesInCollection: 2, titlesTotal: 3, activeAgreement: { installmentCount: 6, paidCount: 2, titleId: 't1' },
      lastAttendedOn: '2026-12-01' },
    titles: { items: [
      { titleId: 't1', reference: 'T-60/1', masked: false, contractReference: null, installmentNumber: 1, documentMasked: '***.982.247-**',
        situation: { code: 'IN_COLLECTION', cancellationReason: null, reportedKind: null, paidInstallments: null, installmentCount: null },
        openBalance: 1000, dueDate: '2026-10-01', portfolio: { id: 'p1', name: 'Cartões' }, underAgreement: false },
    ], nextCursor: null, unavailable: [] },
    visibleUntil: null, unavailable: [], viewToken: 'passe-1', anchorReference: 'T-60/1', anchorReferenceMasked: false, ...over,
  };
}

function event(day: string, over: Partial<CreditorDebtorTimelineItem> = {}): CreditorDebtorTimelineItem {
  return { occurredOn: day, type: 'ATTENDANCE', kind: 'ATTENDED', titleId: null, reference: null, referenceMasked: false, amount: null,
    installmentNumber: null, installmentCount: null, detail: null, requestId: null, protocol: null, theme: null, situation: null,
    disputeId: null, byYou: false, ...over };
}

function timeline(items: CreditorDebtorTimelineItem[], over: Partial<CreditorDebtorTimeline> = {}): CreditorDebtorTimeline {
  return { items, nextCursor: null, unavailable: [], from: '2025-12-08', until: '2026-12-08', ...over };
}

/** Ficha "Devedor" no portal do credor: abertura, indicadores, nome, filtros na URL, carregar mais e estados. */
describe('ficha do devedor no portal do credor', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(),
        provideRouter([{ path: 'credor/:slug', children: [
          { path: 'titulos/:titleId', component: CreditorTitleDetailPage },
          { path: 'titulos/:titleId/devedor', component: CreditorDebtorPage },
        ] }])],
    });
    http = TestBed.inject(HttpTestingController);
  });

  function login(permissions: string[] = ALL): void {
    TestBed.inject(CreditorSession).start({ status: 'AUTHENTICATED', accessToken: 't', accessTokenExpiresAt: null, stepToken: null,
      me: me(permissions) });
  }

  const timelineRequest = (): TestRequest =>
    http.expectOne((r) => r.url === '/api/creditor/v1/titles/t1/debtor/timeline');

  async function open(url = '/credor/aurora/titulos/t1/devedor', value: CreditorDebtorAnalysis = analysis(),
                      first: CreditorDebtorTimeline = timeline([event('2026-12-01'), event('2026-11-20')])) {
    const harness = await RouterTestingHarness.create(url);
    http.expectOne('/api/creditor/v1/titles/t1/debtor').flush(value);
    http.match('/api/creditor/v1/titles/portfolios').forEach((r) => r.flush([{ id: 'p1', name: 'Cartões' }, { id: 'p2', name: 'Veículos' }]));
    await harness.fixture.whenStable();
    harness.detectChanges();
    const req = timelineRequest();
    req.flush(first);
    await harness.fixture.whenStable();
    harness.detectChanges();
    return { harness, root: harness.routeNativeElement!, req };
  }

  it('mostra o cabeçalho sem nome, os quatro indicadores, os títulos e a linha do tempo por mês', async () => {
    login();
    const { root, req } = await open();
    const text = root.textContent ?? '';
    expect(root.querySelector('h1')?.textContent?.trim()).toBe('Devedor');
    expect(text).toContain('CPF ***.982.247-**');
    expect(text).toContain('Pessoa física');
    expect(text).not.toContain('Maria');
    expect([...root.querySelectorAll('app-kpi-card')].map((k) => k.getAttribute('aria-label')))
      .toEqual(['Saldo em aberto', 'Títulos em cobrança', 'Acordo em vigor', 'Último atendimento']);
    expect(text).toContain('2 de 6 pagas');
    expect(text).toContain('de 3 títulos');
    expect(root.querySelector('a[href="/credor/aurora/titulos/t1"]')).not.toBeNull();
    expect(text).toContain('Dezembro de 2026');
    expect(text).toContain('Novembro de 2026');
    expect(root.querySelectorAll('ol.app-timeline li')).toHaveLength(2);
    // o passe vai no cabeçalho; o período padrão (12 meses) não vai para a URL
    expect(req.request.headers.get('X-Debtor-View')).toBe('passe-1');
    expect(req.request.params.get('period')).toBe('LAST_12_MONTHS');
    expect(TestBed.inject(Router).url).toBe('/credor/aurora/titulos/t1/devedor');
    expect(text).toContain('Mostrando 2 fatos.');
    // trilha com a referência do título vinda do servidor; links da linha do tempo em nova aba
    expect(root.querySelector('nav[aria-label="Trilha"]')?.textContent).toContain('Título T-60/1');
    expect(text).toContain('abrem em nova aba');
  });

  it('referência mascarada não vai para a trilha', async () => {
    login();
    const { root } = await open('/credor/aurora/titulos/t1/devedor', analysis({ anchorReference: null, anchorReferenceMasked: true }));
    const crumbs = [...root.querySelectorAll('nav[aria-label="Trilha"] a')].map((a) => a.textContent?.trim());
    expect(crumbs).toEqual(['Títulos', 'Título']);
  });

  it('links dos fatos abrem em nova aba e "Enviar instrução" leva o título de onde a ficha foi aberta', async () => {
    login();
    const { root } = await open('/credor/aurora/titulos/t1/devedor', analysis(),
      timeline([event('2026-12-01', { type: 'AGREEMENTS', kind: 'AGREEMENT_SETTLED', titleId: 't9', reference: 'T-9/1',
        installmentCount: 3 })]));
    const link = root.querySelector<HTMLAnchorElement>('ol.app-timeline a')!;
    expect(link.getAttribute('target')).toBe('_blank');
    expect(link.getAttribute('rel')).toBe('noopener');
    expect(link.textContent).toContain('(abre em nova aba)');
    // linha própria, abaixo do texto do fato (sem colar "…pagaVer o acordo"), com a classe compartilhada
    expect(link.classList).toContain('app-subline-link');
    expect(link.parentElement?.classList).toContain('app-timeline__text');
    expect(link.previousElementSibling?.tagName).toBe('SPAN');
    // texto visível curto; o título completa o nome só para o leitor de tela
    expect(link.querySelector('.visually-hidden')?.textContent).toContain(' no título T-9/1');
    // espaço antes do ícone (o Angular descarta o texto só de espaço entre elementos)
    expect(link.firstChild?.textContent).toBe('Ver o acordo ');
    expect(link.textContent?.replace(/\s+/g, ' ').trim()).toBe('Ver o acordo no título T-9/1 (abre em nova aba)');
    // "Enviar instrução" também em nova aba, com o devedor como ponto de partida (decisão 2026)
    const send = [...root.querySelectorAll('a')].find((a) => a.textContent?.includes('Enviar instrução'))!;
    expect(send.getAttribute('href')).toBe('/credor/aurora/pedidos/novo?titulo=t1&origem=devedor');
    expect(send.getAttribute('target')).toBe('_blank');
    expect(send.textContent).toContain('(abre em nova aba)');
  });

  it('o cartão "Acordo em vigor" leva ao acordo, em nova aba; a situação do título não repete o selo', async () => {
    login();
    const { root } = await open();
    const card = [...root.querySelectorAll('app-kpi-card')].find((c) => c.textContent?.includes('Acordo em vigor'))!;
    const link = card.querySelector<HTMLAnchorElement>('a.app-subline-link')!;
    expect(link.getAttribute('href')).toBe('/credor/aurora/titulos/t1#acordos');
    expect(link.getAttribute('target')).toBe('_blank');
    expect(link.textContent).toContain('(abre em nova aba)');
    // o código do título não quebra no meio
    expect(root.querySelector('[data-tour="creditor-debtor-titles"] tbody td')?.classList).toContain('text-nowrap');
  });

  it('"Mostrar nome" usa a consulta do título e o nome fica só na tela', async () => {
    login();
    const { harness, root } = await open();
    const show = [...root.querySelectorAll('button')].find((b) => b.textContent?.includes('Mostrar nome'))!;
    show.click();
    http.expectOne({ method: 'POST', url: '/api/creditor/v1/titles/t1/debtor-name' }).flush({ name: 'Maria Ficticia' });
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(root.textContent).toContain('Maria Ficticia');
    expect(TestBed.inject(Router).url).not.toContain('Maria');
    const hide = [...root.querySelectorAll('button')].find((b) => b.textContent?.includes('Ocultar nome'))!;
    hide.click();
    harness.detectChanges();
    expect(root.textContent).not.toContain('Maria Ficticia');
  });

  it('sem a permissão do nome não há "Mostrar nome"; sem a de enviar, nem "Enviar instrução"', async () => {
    login(['CREDITOR_PORTAL_OVERVIEW', 'CREDITOR_DEBTOR_ANALYSIS_VIEW']);
    const { root } = await open('/credor/aurora/titulos/t1/devedor', analysis({ canShowDebtorName: false }));
    const labels = [...root.querySelectorAll('button, a')].map((b) => b.textContent?.trim() ?? '');
    expect(labels.some((l) => l.includes('Mostrar nome'))).toBe(false);
    expect(labels.some((l) => l.includes('Enviar instrução'))).toBe(false);
  });

  it('filtros vêm da URL e vão para ela (tipos, período e carteira)', async () => {
    login();
    const { harness, req } = await open('/credor/aurora/titulos/t1/devedor?tipos=PAYMENTS,AGREEMENTS&periodo=tudo&carteira=p2');
    expect(req.request.params.getAll('types')).toEqual(['PAYMENTS', 'AGREEMENTS']);
    expect(req.request.params.get('period')).toBe('ALL');
    expect(req.request.params.get('portfolioId')).toBe('p2');
    const root = harness.routeNativeElement!;
    (root.querySelector('#cdv-tipo-LEGAL') as HTMLInputElement).click();
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(TestBed.inject(Router).url).toContain('tipos=AGREEMENTS,PAYMENTS,LEGAL');
    timelineRequest().flush(timeline([]));
    await harness.fixture.whenStable();
    harness.detectChanges();
    // vazio com filtro: "Ver tudo, sem filtros" limpa tipos, período e carteira
    expect(root.textContent).toContain('Nada com estes filtros.');
    [...root.querySelectorAll('button')].find((b) => b.textContent?.includes('Ver tudo, sem filtros'))!.click();
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(TestBed.inject(Router).url).toBe('/credor/aurora/titulos/t1/devedor?periodo=tudo');
    timelineRequest().flush(timeline([]));
    expect(filterFromQuery({ get: (n: string) => ({ periodo: 'datas', de: '2026-01-01', ate: 'x' } as Record<string, string>)[n] ?? null }))
      .toEqual({ types: [], period: 'CUSTOM', from: '2026-01-01', to: null, portfolioId: null });
  });

  it('o último tipo ligado fica desabilitado, com a explicação', async () => {
    login();
    const { root } = await open('/credor/aurora/titulos/t1/devedor?tipos=PAYMENTS');
    const only = root.querySelector<HTMLInputElement>('#cdv-tipo-PAYMENTS')!;
    expect(only.disabled).toBe(true);
    expect(only.getAttribute('aria-describedby')).toBe('cdv-tipo-nota');
    expect(root.querySelector<HTMLInputElement>('#cdv-tipo-LEGAL')!.disabled).toBe(false);
    expect(root.textContent).toContain('Ao menos um tipo fica ligado.');
  });

  it('"Escolher datas" sem datas mostra o próximo passo e não consulta', async () => {
    login();
    const harness = await RouterTestingHarness.create('/credor/aurora/titulos/t1/devedor?periodo=datas');
    http.expectOne('/api/creditor/v1/titles/t1/debtor').flush(analysis());
    http.match('/api/creditor/v1/titles/portfolios').forEach((r) => r.flush([]));
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(harness.routeNativeElement!.textContent).toContain('Escolha as datas.');
    http.expectNone((r) => r.url.endsWith('/debtor/timeline'));
  });

  it('passe vencido: não reabre sozinha; "Abrir a ficha de novo" reabre', async () => {
    login();
    const harness = await RouterTestingHarness.create('/credor/aurora/titulos/t1/devedor');
    http.expectOne('/api/creditor/v1/titles/t1/debtor').flush(analysis());
    http.match('/api/creditor/v1/titles/portfolios').forEach((r) => r.flush([]));
    await harness.fixture.whenStable();
    harness.detectChanges();
    timelineRequest().flush({ code: 'creditor_portal.debtor_view_expired' }, { status: 409, statusText: 'Conflict' });
    await harness.fixture.whenStable();
    harness.detectChanges();
    const root = harness.routeNativeElement!;
    http.expectNone('/api/creditor/v1/titles/t1/debtor');
    expect(root.textContent).toContain('A ficha ficou aberta de um dia para o outro.');
    [...root.querySelectorAll('button')].find((b) => b.textContent?.includes('Abrir a ficha de novo'))!.click();
    harness.detectChanges();
    await Promise.resolve();
    // durante a reabertura o botão continua visível, desabilitado
    const busy = [...root.querySelectorAll('button')].find((b) => b.textContent?.includes('Abrindo a ficha…'))!;
    expect(busy.disabled).toBe(true);
    http.expectOne('/api/creditor/v1/titles/t1/debtor').flush(analysis({ viewToken: 'passe-2' }));
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(timelineRequest().request.headers.get('X-Debtor-View')).toBe('passe-2');
    await harness.fixture.whenStable();
    expect(root.textContent).not.toContain('A ficha ficou aberta de um dia para o outro.');
    expect(document.activeElement).toBe(root.querySelector('h1'));
  });

  it('passe vencido em "Carregar mais": a lista carregada fica e o aviso entra no lugar do botão', async () => {
    login();
    const { harness, root } = await open('/credor/aurora/titulos/t1/devedor', analysis(),
      timeline([event('2026-12-01')], { nextCursor: 'cur-2' }));
    [...root.querySelectorAll('button')].find((b) => b.textContent?.includes('Carregar mais'))!.click();
    timelineRequest().flush({ code: 'creditor_portal.debtor_view_expired' }, { status: 409, statusText: 'Conflict' });
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(root.querySelectorAll('ol.app-timeline li')).toHaveLength(1);
    expect(root.textContent).toContain('A ficha ficou aberta de um dia para o outro.');
    expect([...root.querySelectorAll('button')].some((b) => b.textContent?.includes('Carregar mais'))).toBe(false);
    // o botão que tinha o foco saiu da tela: o foco vai para "Abrir a ficha de novo"
    expect(document.activeElement?.textContent).toContain('Abrir a ficha de novo');
    expect(root.querySelector('[data-tour="creditor-debtor-timeline"]')!.contains(document.activeElement)).toBe(true);
    http.expectNone('/api/creditor/v1/titles/t1/debtor');
  });

  it('"Tudo" sem nada registrado: sem filtro a limpar, sem "Ver tudo, sem filtros"', async () => {
    login();
    const { root } = await open('/credor/aurora/titulos/t1/devedor?periodo=tudo', analysis(), timeline([]));
    expect(root.textContent).toContain('Nada registrado na cobrança.');
    expect([...root.querySelectorAll('button')].some((b) => b.textContent?.includes('Ver tudo, sem filtros'))).toBe(false);
  });

  it('nos 12 meses padrão, vazio oferece "Ver tudo, sem filtros"', async () => {
    login();
    const { root } = await open('/credor/aurora/titulos/t1/devedor', analysis(), timeline([]));
    expect(root.textContent).toContain('Nada nos últimos 12 meses.');
    expect([...root.querySelectorAll('button')].some((b) => b.textContent?.includes('Ver tudo, sem filtros'))).toBe(true);
  });

  it('passe vencido na linha do tempo e depois em "Mostrar mais": nunca mostra "nenhum fato"; o foco vai ao botão', async () => {
    login();
    const first = analysis();
    const harness = await RouterTestingHarness.create('/credor/aurora/titulos/t1/devedor');
    http.expectOne('/api/creditor/v1/titles/t1/debtor').flush({ ...first, titles: { ...first.titles, nextCursor: 'tc-2' } });
    http.match('/api/creditor/v1/titles/portfolios').forEach((r) => r.flush([]));
    await harness.fixture.whenStable();
    harness.detectChanges();
    timelineRequest().flush({ code: 'creditor_portal.debtor_view_expired' }, { status: 409, statusText: 'Conflict' });
    await harness.fixture.whenStable();
    harness.detectChanges();
    const root = harness.routeNativeElement!;
    [...root.querySelectorAll('button')].find((b) => b.textContent?.includes('Mostrar mais'))!.click();
    http.expectOne((r) => r.url === '/api/creditor/v1/titles/t1/debtor/titles')
      .flush({ code: 'creditor_portal.debtor_view_expired' }, { status: 409, statusText: 'Conflict' });
    await harness.fixture.whenStable();
    harness.detectChanges();
    await harness.fixture.whenStable();
    expect(root.textContent).not.toContain('Nada nos últimos 12 meses.');
    // a linha do tempo, sem página nenhuma, continua pedindo para abrir de novo; o foco fica no aviso dos títulos
    const timelineBox = root.querySelector('[data-tour="creditor-debtor-timeline"]')!;
    expect(timelineBox.textContent).toContain('Abrir a ficha de novo');
    expect(root.querySelectorAll('[role="alert"]')).toHaveLength(2);
    expect(document.activeElement?.textContent).toContain('Abrir a ficha de novo');
    expect(timelineBox.contains(document.activeElement)).toBe(false);
    http.expectNone('/api/creditor/v1/titles/t1/debtor');
  });

  it('"Mostrar mais" títulos anuncia o total e leva o foco ao primeiro novo', async () => {
    login();
    const first = analysis();
    const { harness, root } = await open('/credor/aurora/titulos/t1/devedor', { ...first, titles: { ...first.titles, nextCursor: 'tc-2' } });
    [...root.querySelectorAll('button')].find((b) => b.textContent?.includes('Mostrar mais'))!.click();
    const req = http.expectOne((r) => r.url === '/api/creditor/v1/titles/t1/debtor/titles');
    expect(req.request.params.get('cursor')).toBe('tc-2');
    req.flush({ items: [{ ...first.titles.items[0], titleId: 't2', reference: 'T-61/1' }], nextCursor: null, unavailable: [] });
    await harness.fixture.whenStable();
    harness.detectChanges();
    await harness.fixture.whenStable();
    expect(root.textContent).toContain('Mostrando 2 títulos.');
    expect((document.activeElement as HTMLElement | null)?.getAttribute('href')).toBe('/credor/aurora/titulos/t2');
  });

  it('"Carregar mais" traz a próxima página e anuncia o total', async () => {
    login();
    const { harness, root } = await open('/credor/aurora/titulos/t1/devedor', analysis(),
      timeline([event('2026-12-01')], { nextCursor: 'cur-2' }));
    const more = [...root.querySelectorAll('button')].find((b) => b.textContent?.includes('Carregar mais'))!;
    more.click();
    const req = timelineRequest();
    expect(req.request.params.get('cursor')).toBe('cur-2');
    req.flush(timeline([event('2026-10-05')]));
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(root.querySelectorAll('ol.app-timeline li')).toHaveLength(2);
    expect(root.textContent).toContain('Mostrando 2 fatos.');
    expect([...root.querySelectorAll('button')].some((b) => b.textContent?.includes('Carregar mais'))).toBe(false);
  });

  it('parte fora do ar: aviso com o que faltou e "Tentar novamente" com o mesmo cursor', async () => {
    login();
    const { harness, root } = await open('/credor/aurora/titulos/t1/devedor', analysis(),
      timeline([event('2026-12-01')], { unavailable: ['PAYMENTS'] }));
    expect(root.textContent).toContain('Não foi possível carregar agora: pagamentos.');
    expect([...root.querySelectorAll('button')].some((b) => b.textContent?.includes('Carregar mais'))).toBe(false);
    [...root.querySelectorAll('button')].find((b) => b.textContent?.includes('Tentar novamente'))!.click();
    const req = timelineRequest();
    expect(req.request.params.has('cursor')).toBe(false);
    req.flush(timeline([event('2026-12-01'), event('2026-11-01', { type: 'PAYMENTS', kind: 'PAYMENT_RECEIVED', amount: 10, detail: 'AGENCY' })]));
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(root.textContent).not.toContain('Não foi possível carregar agora');
    expect(root.querySelectorAll('ol.app-timeline li')).toHaveLength(2);
  });

  it('título não encontrado ou titular eliminado: mensagem neutra com os dois caminhos', async () => {
    login();
    const harness = await RouterTestingHarness.create('/credor/aurora/titulos/t1/devedor');
    http.expectOne('/api/creditor/v1/titles/t1/debtor').flush({ code: 'not_found' }, { status: 404, statusText: 'Not Found' });
    http.match('/api/creditor/v1/titles/portfolios').forEach((r) => r.flush([]));
    await harness.fixture.whenStable();
    harness.detectChanges();
    const root = harness.routeNativeElement!;
    expect(root.textContent).toContain('Ficha do devedor indisponível.');
    expect(root.textContent).toContain('O título não foi encontrado ou os dados do titular foram eliminados.');
    const links = [...root.querySelectorAll('app-empty-state a')].map((a) => [a.textContent?.trim(), a.getAttribute('href')]);
    expect(links).toEqual([['Abrir o título', '/credor/aurora/titulos/t1'], ['Voltar aos títulos', '/credor/aurora/titulos']]);
  });

  it('título não encontrado e limite diário mostram o próximo passo', async () => {
    login();
    const harness = await RouterTestingHarness.create('/credor/aurora/titulos/t1/devedor');
    http.expectOne('/api/creditor/v1/titles/t1/debtor').flush({ code: 'creditor_portal.debtor_analysis_quota' },
      { status: 429, statusText: 'Too Many Requests' });
    http.match('/api/creditor/v1/titles/portfolios').forEach((r) => r.flush([]));
    await harness.fixture.whenStable();
    harness.detectChanges();
    const root = harness.routeNativeElement!;
    expect(root.textContent).toContain('Limite diário atingido.');
    expect(root.querySelector('a[href="/credor/aurora/titulos/t1"]')).not.toBeNull();
    http.expectNone((r) => r.url.endsWith('/debtor/timeline'));
  });

  it('títulos todos devolvidos: o aviso diz até quando vão os fatos', async () => {
    login();
    const { root } = await open('/credor/aurora/titulos/t1/devedor', analysis({ visibleUntil: '2026-11-15' }));
    expect(root.textContent).toContain('Os fatos vão até 15/11/2026, dia da devolução.');
  });
});
