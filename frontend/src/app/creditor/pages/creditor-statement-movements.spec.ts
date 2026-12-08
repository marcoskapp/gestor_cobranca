import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { formatAmount } from '../../shared/components/amount/amount';
import { CreditorSession } from '../data/creditor-session';
import { CreditorMe, CreditorMovement, CreditorMovementPage, CreditorStatementDetail } from '../data/creditor.models';
import { CreditorStatementDetailPage } from './creditor-statement-detail';
import { agreementText, commissionText, installmentProgressText, totalsText } from './creditor-statement-movements';

function me(): CreditorMe {
  return { userId: 'u1', name: 'Ana Souza', email: 'ana@banco.test', role: 'CONSULTA', roleLabel: 'Consulta',
    permissions: ['CREDITOR_PORTAL_OVERVIEW'], creditorId: 'c1', creditorName: 'Banco A', tenantSlug: 'aurora', siteSlug: null, tenantName: 'Aurora',
    lastLoginAt: null };
}

function detail(): CreditorStatementDetail {
  return {
    statement: { id: 's1', sequenceNumber: 3, periodStart: '2026-10-01', periodEnd: '2026-10-31', status: 'ACKNOWLEDGED', recovered: 1000,
      netTransfer: 820, direction: 'AGENCY_TO_CREDITOR', sentAt: '2026-11-05T12:00:00Z', respondedAt: '2026-11-06T12:00:00Z',
      responseDueOn: null, responseOverdue: false, transferred: 820, outstanding: 0 },
    totals: { receivedByAgency: 1000, receivedByCreditor: 0, reversed: 0, recovered: 1000, agencyHonorarium: 0, commission: 160,
      fixedFees: 20, expenses: 0, adjustments: 0, netTransfer: 820 },
    files: [], transferred: 820, outstanding: 0, responseNote: null, respondedInPortal: true,
  };
}

function movement(over: Partial<CreditorMovement>): CreditorMovement {
  return {
    id: 'm1', kind: 'PAYMENT', titleId: 't1', reversesId: null, reversedStatementId: null, reversedStatementSequence: null, occurredOn: '2026-10-10',
    paidOn: '2026-10-10', titleReference: 'CT-1001/2', referenceMasked: false, contractReference: 'CONTR-9', agreementId: null,
    agreementAmount: null, agreementInstallmentCount: null, installmentNumbers: [], method: 'PIX', receivedBy: 'AGENCY',
    components: { principal: 400, interest: 50, fine: 20, fees: 10, honorarium: 20 }, total: 500, agencyHonorarium: 20,
    creditorHonorarium: 0, commission: 50, commissionRate: 10, commissionRule: 'PADRAO', fixedFee: null, transferEffect: 430,
    titleStatusAfter: 'SETTLED', agreementStatusAfter: null, currentTitleStatus: 'SETTLED',
    ...over,
  };
}

const TOTALS = { payments: 1500, reversals: -500, discounts: 80, discountReversals: 0 };

function page(content: CreditorMovement[], over: Partial<CreditorMovementPage> = {}): CreditorMovementPage {
  return { content, page: 0, size: 20, totalElements: content.length, totalPages: 1, totals: TOTALS, focusId: null, ...over };
}

/** "O que entrou neste demonstrativo" na ficha do portal do credor. */
describe('o que entrou no demonstrativo (portal do credor)', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(),
        provideRouter([
          { path: 'credor/:slug/:site', children: [{ path: 'prestacao-de-contas/:id', component: CreditorStatementDetailPage }] },
          { path: 'credor/:slug', children: [{ path: 'prestacao-de-contas/:id', component: CreditorStatementDetailPage }] },
        ])],
    });
    http = TestBed.inject(HttpTestingController);
    TestBed.inject(CreditorSession).start({ status: 'AUTHENTICATED', accessToken: 't', accessTokenExpiresAt: null, stepToken: null, me: me() });
  });

  async function open(url: string): Promise<{ harness: RouterTestingHarness; movements: TestRequest }> {
    const harness = await RouterTestingHarness.create(url);
    http.expectOne('/api/creditor/v1/statements/s1').flush(detail());
    // a lista nasce com a ficha: o pedido dela fica pendente até a resposta (a ficha só estabiliza depois)
    const movements = await nextMovements(harness);
    return { harness, movements };
  }

  async function nextMovements(harness: RouterTestingHarness): Promise<TestRequest> {
    return vi.waitFor(() => {
      harness.detectChanges();
      return http.expectOne((r) => r.url === '/api/creditor/v1/statements/s1/movements');
    });
  }

  async function render(harness: RouterTestingHarness): Promise<HTMLElement> {
    await harness.fixture.whenStable();
    harness.detectChanges();
    return harness.routeNativeElement!;
  }

  function button(root: HTMLElement, text: string): HTMLButtonElement | undefined {
    return [...root.querySelectorAll('button')].find((b) => b.textContent?.includes(text));
  }

  it('lista por título com acordo, meio, comissão e "Divisão e código" com a divisão e o código do movimento', async () => {
    const { harness, movements } = await open('/credor/aurora/prestacao-de-contas/s1');
    expect(movements.request.params.get('page')).toBe('0');
    expect(movements.request.params.has('kind')).toBe(false);
    expect(movements.request.params.has('focus')).toBe(false);
    movements.flush(page([movement({ agreementId: 'a1', agreementAmount: 1200, agreementInstallmentCount: 6, installmentNumbers: [4, 3],
      titleStatusAfter: null, agreementStatusAfter: 'IN_PAYMENT' })]));
    const root = await render(harness);
    const text = root.textContent!;
    expect(text).toContain('O que entrou neste demonstrativo');
    expect(text).toContain('CT-1001/2');
    expect(text).toContain('Contrato CONTR-9');
    expect(text).toContain('em 6 parcelas');
    expect(text).toContain('Inclui as parcelas pagas de acordos que ainda estão em andamento');
    expect(text).toContain('Pix · Recebido pela assessoria');
    expect(text).toContain('10% · regra do contrato «PADRAO»');
    // situação logo depois: o selo diz que é o acordo (a coluna "Tipo" já diz "Pagamento") e as parcelas sobre o total
    const situation = root.querySelector<HTMLElement>('app-creditor-statement-movements tbody tr td:last-child')!.textContent!;
    expect(situation).toContain('Acordo em andamento');
    expect(situation).toContain('parcelas 3 e 4 de 6');
    expect(situation).not.toContain('Em pagamento');
    expect(root.querySelector('app-creditor-statement-movements thead')!.textContent).toContain('Situação logo depois');
    // perfil Consulta (sem a permissão do arquivo): sem a frase do arquivo de baixas
    expect(text).not.toContain('As mesmas linhas saem no arquivo de baixas');
    expect(root.querySelectorAll('app-creditor-statement-movements thead th').length).toBe(7);

    const toggle = button(root, 'Divisão e código')!;
    expect(toggle.textContent).toContain('de CT-1001/2');
    expect(toggle.getAttribute('aria-expanded')).toBe('false');
    const details = root.querySelector<HTMLElement>(`#${toggle.getAttribute('aria-controls')}`)!;
    expect(details.hidden).toBe(true);
    toggle.click();
    harness.detectChanges();
    expect(toggle.getAttribute('aria-expanded')).toBe('true');
    expect(details.hidden).toBe(false);
    for (const label of ['Principal', 'Juros', 'Multa', 'Encargos (inclui a correção monetária)', 'Honorários', 'Código do movimento', 'm1']) {
      expect(details.textContent).toContain(label);
    }
  });

  it('linha de conferência com as somas do demonstrativo por tipo', async () => {
    const { harness, movements } = await open('/credor/aurora/prestacao-de-contas/s1');
    movements.flush(page([movement({})], { totals: { payments: 1500, reversals: -500, discounts: 80, discountReversals: -80 } }));
    const root = await render(harness);
    const line = root.querySelector('[data-testid="movement-totals"]')!.textContent!;
    expect(line).toContain(`Pagamentos ${formatAmount(1500)}`);
    expect(line).toContain(`Estornos ${formatAmount(-500)}`);
    expect(line).toContain(`Descontos ${formatAmount(80)}`);
    expect(line).toContain(`Estornos de desconto ${formatAmount(-80)}`);
    expect(line).toContain('Pagamentos e estornos somam o Recuperado acima.');
    expect(totalsText(TOTALS)).not.toContain('Estornos de desconto');
  });

  it('sem divisão, titular eliminado (número mascarado), desconto e apuração pendente', async () => {
    const { harness, movements } = await open('/credor/aurora/prestacao-de-contas/s1');
    movements.flush(page([
      movement({ id: 'm1', components: null, referenceMasked: true, titleReference: 'CT-****/2', contractReference: null, commission: null,
        commissionRate: null, commissionRule: null, agencyHonorarium: null, transferEffect: null }),
      movement({ id: 'm2', kind: 'DISCOUNT', total: 80, method: null, commission: null, commissionRate: null, commissionRule: null,
        agencyHonorarium: null, transferEffect: null }),
    ]));
    const root = await render(harness);
    const text = root.textContent!;
    expect(text).toContain('Valor total (sem divisão)');
    expect(text).toContain('CT-****/2');
    expect(text).toContain('Dados do titular eliminados');
    expect(text).toContain('Em apuração');
    expect(text).toContain('Desconto');
    expect(text).toContain('não se aplica');
  });

  it('estorno: pede a página do estornado (focus), destaca a linha e guarda mov-linha na URL', async () => {
    const { harness, movements } = await open('/credor/aurora/prestacao-de-contas/s1');
    movements.flush(page([
      movement({ id: 'm2', kind: 'REVERSAL', reversesId: 'm1', reversedStatementId: 's1', reversedStatementSequence: 3, total: -500,
        transferEffect: -430 }),
      movement({ id: 'm3', kind: 'REVERSAL', reversesId: 'old', reversedStatementId: 's0', reversedStatementSequence: 2, total: -100 }),
    ], { totalElements: 30, totalPages: 2 }));
    const root = await render(harness);
    expect(root.textContent).not.toContain('em outra página');

    const previous = [...root.querySelectorAll('a')].find((a) => a.textContent?.includes('demonstrativo nº 2'))!;
    expect(previous.textContent).toContain('Ver o pagamento estornado');
    expect(previous.getAttribute('href')).toBe('/credor/aurora/prestacao-de-contas/s0?mov-linha=old');

    button(root, 'Ver o pagamento estornado')!.click();
    const focused = await nextMovements(harness);
    expect(focused.request.params.get('focus')).toBe('m1');
    focused.flush(page([movement({ id: 'm1' })], { page: 1, totalElements: 30, totalPages: 2, focusId: 'm1' }));
    await vi.waitFor(async () => {
      await harness.fixture.whenStable();
      harness.detectChanges();
      expect(root.querySelector<HTMLElement>('[aria-current="true"]')?.textContent).toContain('CT-1001/2');
      const url = TestBed.inject(Router).url;
      expect(url).toContain('mov-linha=m1');
      expect(url).toContain('mov-pagina=2');
    });
  });

  it('no endereço do credor (marca própria), o estorno de outro demonstrativo leva à ficha dele no mesmo endereço', async () => {
    const { harness, movements } = await open('/credor/aurora/marca-x/prestacao-de-contas/s1');
    movements.flush(page([
      movement({ id: 'm3', kind: 'REVERSAL', reversesId: 'old', reversedStatementId: 's0', reversedStatementSequence: 2, total: -100 }),
    ]));
    const root = await render(harness);
    const previous = [...root.querySelectorAll('a')].find((a) => a.textContent?.includes('demonstrativo nº 2'))!;
    expect(previous.getAttribute('href')).toBe('/credor/aurora/marca-x/prestacao-de-contas/s0?mov-linha=old');
  });

  it('com mov-linha na URL, a ficha abre na página da linha e a destaca', async () => {
    const { harness, movements } = await open('/credor/aurora/prestacao-de-contas/s1?mov-linha=m9');
    expect(movements.request.params.get('focus')).toBe('m9');
    movements.flush(page([movement({ id: 'm9' })], { page: 3, totalElements: 80, totalPages: 4, focusId: 'm9' }));
    const root = await render(harness);
    await vi.waitFor(() => {
      harness.detectChanges();
      expect(root.querySelector('[aria-current="true"]')).not.toBeNull();
      expect(TestBed.inject(Router).url).toContain('mov-pagina=4');
    });
  });

  it('linha de fora do demonstrativo: o servidor ignora o foco e a tela avisa, sem destaque', async () => {
    const { harness, movements } = await open('/credor/aurora/prestacao-de-contas/s1?mov-linha=x1');
    movements.flush(page([movement({})], { focusId: null }));
    const root = await render(harness);
    expect(root.querySelector('[aria-current="true"]')).toBeNull();
    expect(root.textContent).toContain('A linha indicada não está neste demonstrativo.');
    await vi.waitFor(() => expect(TestBed.inject(Router).url).not.toContain('mov-linha'));
  });

  it('com filtro de tipo, o estorno "mostra todos os tipos": limpa o filtro e pede o foco', async () => {
    const { harness, movements } = await open('/credor/aurora/prestacao-de-contas/s1?tipo=estornos');
    expect(movements.request.params.get('kind')).toBe('REVERSAL');
    movements.flush(page([movement({ id: 'm2', kind: 'REVERSAL', reversesId: 'm1', reversedStatementId: 's1', reversedStatementSequence: 3,
      total: -500 })]));
    const root = await render(harness);
    const go = button(root, 'Ver o pagamento estornado')!;
    expect(go.textContent).toContain('(mostra todos os tipos)');
    go.click();
    const all = await nextMovements(harness);
    expect(all.request.params.has('kind')).toBe(false);
    expect(all.request.params.get('focus')).toBe('m1');
    all.flush(page([movement({ id: 'm1' })], { focusId: 'm1' }));
    await vi.waitFor(async () => {
      await harness.fixture.whenStable();
      harness.detectChanges();
      expect(root.querySelector<HTMLSelectElement>('select')!.value).toBe('');
      expect(root.querySelector('[aria-current="true"]')).not.toBeNull();
      expect(TestBed.inject(Router).url).not.toContain('tipo=');
    });
  });

  it('filtro de tipo e página vêm da URL e vão ao servidor', async () => {
    const { harness, movements } = await open('/credor/aurora/prestacao-de-contas/s1?tipo=estornos&mov-pagina=2');
    expect(movements.request.params.get('kind')).toBe('REVERSAL');
    expect(movements.request.params.get('page')).toBe('1');
    movements.flush(page([], { page: 1, totalElements: 21, totalPages: 2 }));
    const root = await render(harness);
    expect(root.querySelector<HTMLSelectElement>('select')!.value).toBe('estornos');
  });

  it('erro: mensagem com "Tentar novamente", que pede de novo', async () => {
    const { harness, movements } = await open('/credor/aurora/prestacao-de-contas/s1');
    movements.flush({}, { status: 500, statusText: 'Erro' });
    const root = await render(harness);
    button(root, 'Tentar novamente')!.click();
    (await nextMovements(harness)).flush(page([]));
    const after = await render(harness);
    expect(after.textContent).toContain('Nenhum pagamento entrou neste demonstrativo.');
  });

  it('textos do acordo e da comissão', () => {
    expect(agreementText(movement({}))).toBeNull();
    expect(agreementText(movement({ agreementId: 'a', agreementAmount: 1200, agreementInstallmentCount: 6, installmentNumbers: [3] })))
      .toBe(`Acordo de ${formatAmount(1200)} em 6 parcelas`);
    expect(installmentProgressText(movement({}))).toBeNull();
    expect(installmentProgressText(movement({ agreementId: 'a', agreementInstallmentCount: 6, installmentNumbers: [4] })))
      .toBe('parcela 4 de 6');
    expect(installmentProgressText(movement({ agreementId: 'a', agreementInstallmentCount: 6, installmentNumbers: [5, 3, 4] })))
      .toBe('parcelas 3, 4 e 5 de 6');
    // sem o total de parcelas (acordo antigo): só as parcelas; sem parcelas na linha: nada a mostrar
    expect(installmentProgressText(movement({ agreementId: 'a', agreementInstallmentCount: null, installmentNumbers: [2] }))).toBe('parcela 2');
    expect(installmentProgressText(movement({ agreementId: 'a', agreementInstallmentCount: 6, installmentNumbers: [] }))).toBeNull();
    expect(commissionText(movement({ commissionRate: 7.5, commissionRule: null }))).toBe('7,5%');
    expect(commissionText(movement({ commissionRate: null, commissionRule: null }))).toBeNull();
  });
});
