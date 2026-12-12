import { Routes } from '@angular/router';
import { DEBTOR_ROUTES, TITLE_ROUTES } from '../../../features/debt/debt.routes';
import { CAMPAIGN_ROUTES } from '../../../features/campaign/campaign.routes';
import { COLLECTION_ROUTES } from '../../../features/collection/collection.routes';
import { COMMUNICATION_ROUTES } from '../../../features/communication/communication.routes';
import { LEGAL_ROUTES } from '../../../features/legal/legal.routes';
import { COMPLIANCE_ROUTES } from '../../../features/compliance/compliance.routes';
import { INGESTION_ROUTES } from '../../../features/ingestion/ingestion.routes';
import { NEGOTIATION_ROUTES } from '../../../features/negotiation/negotiation.routes';
import { PAYMENT_ROUTES } from '../../../features/payment/payment.routes';
import { ASSISTANT_ROUTES } from '../../../features/assistant/assistant.routes';
import { SETTLEMENT_ROUTES } from '../../../features/settlement/settlement.routes';
import { INCENTIVE_ROUTES } from '../../../features/incentive/incentive.routes';
import { TELEPHONY_ROUTES } from '../../../features/telephony/telephony.routes';
import { CREDITOR_REQUESTS_ROUTES } from '../../../features/creditor-requests/creditor-requests.routes';
import { RELEASE_NOTES } from './release-notes';
import { NAVIGATION, routePermissionsOf } from '../../layout/navigation';
import { CHECKLISTS } from './checklists';
import { SCREENS, findScreen } from './screens';
import { TOURS, findTour } from './tours';

/** Consistência do conteúdo de onboarding com o contrato de docs/tecnico/desenho/ux.md §8.4. */
describe('conteúdo do onboarding', () => {
  it('toda tela com tour aponta para um tour existente e curto (≤ 6 passos, ≤ 25 palavras por passo)', () => {
    for (const screen of SCREENS.filter((s) => s.tourId)) {
      const tour = findTour(screen.tourId!);
      expect(tour, `tour ${screen.tourId}`).toBeDefined();
    }
    for (const tour of TOURS) {
      expect(tour.steps.length, tour.id).toBeLessThanOrEqual(6);
      for (const step of tour.steps) {
        expect(step.body.split(/\s+/).length, `${tour.id}: ${step.title}`).toBeLessThanOrEqual(25);
      }
    }
  });

  it('telas de devedores, títulos e compliance estão registradas', () => {
    expect(findScreen('/devedores')?.key).toBe('debt.debtors');
    expect(findScreen('/devedores/d-1')?.key).toBe('debt.debtor-detail');
    // a configuração dos contatos recebidos é uma seção de Configurações da assessoria (a rota antiga redireciona)
    expect(findScreen('/organizacao/configuracoes#contatos-recebidos')?.key).toBe('organization.settings');
    expect(SCREENS.some((s) => s.path === '/devedores/contatos-recebidos')).toBe(false);
    expect(findScreen('/titulos?devedor=d-1')?.key).toBe('debt.titles');
    expect(findScreen('/titulos/t-1')?.key).toBe('debt.title-detail');
    expect(findScreen('/compliance/solicitacoes-titulares/q-1')?.key).toBe('compliance.request-detail');
    expect(findScreen('/compliance/retencao')?.key).toBe('compliance.retention');
    expect(findScreen('/compliance/verificacao-de-empresas')?.tourId).toBe('compliance.company-qualification');
  });

  it('itens de checklist de telas publicadas no menu apontam para telas registradas', () => {
    const routes = new Set(NAVIGATION.flatMap((s) => s.items.map((i) => i.route)));
    const keys = new Set(SCREENS.map((s) => s.key));
    const published = CHECKLISTS.flatMap((p) => p.items).filter((i) => i.route && routes.has(i.route));
    for (const item of published) {
      if (item.completion.kind === 'visit') {
        expect(keys.has(item.completion.screenKey), item.id).toBe(true);
      }
    }
    // o checklist do negociador aponta para a busca de devedores, agora publicada no menu
    expect(published.map((i) => i.id)).toContain('negotiator.debtor');
    expect(published.map((i) => i.id)).toContain('compliance.requests');
  });

  it('itens do menu exigem as mesmas permissões que as rotas (permissionGuard)', () => {
    const guarded = (prefix: string, routes: Routes) =>
      routes.filter((r) => r.data?.['permissions']).map((r) => [`${prefix}${r.path ? '/' + r.path : ''}`, r.data!['permissions']] as const);
    const routePermissions = new Map<string, readonly string[]>([
      ...guarded('/devedores', DEBTOR_ROUTES),
      ...guarded('/titulos', TITLE_ROUTES),
      ...guarded('/compliance', COMPLIANCE_ROUTES),
      ...guarded('/cobranca', COLLECTION_ROUTES),
      ...guarded('/negociacao', NEGOTIATION_ROUTES),
      ...guarded('/importacao', INGESTION_ROUTES),
      ...guarded('/conversas', COMMUNICATION_ROUTES),
      ...guarded('/juridico', LEGAL_ROUTES),
      ...guarded('/campanhas', CAMPAIGN_ROUTES),
      ...guarded('/pagamentos', PAYMENT_ROUTES),
      ...guarded('/prestacao-de-contas', SETTLEMENT_ROUTES),
      ...guarded('/remuneracao', INCENTIVE_ROUTES),
      ...guarded('/telefonia', TELEPHONY_ROUTES),
      ...guarded('/assistente', ASSISTANT_ROUTES),
      ...guarded('/pedidos-dos-credores', CREDITOR_REQUESTS_ROUTES),
    ]);
    const items = NAVIGATION.flatMap((s) => s.items).filter((i) => routePermissions.has(i.route));
    expect(items.length).toBe(74);
    for (const item of items) {
      expect([...routePermissionsOf(item)].sort(), item.route).toEqual([...routePermissions.get(item.route)!].sort());
    }
  });

  it('telas do portal do credor registradas (manual "portal-credor"), com o tour leve do Início', () => {
    expect(findScreen('/credor/aurora/inicio')?.tourId).toBe('creditor.home');
    expect(findScreen('/credor/aurora/prestacao-de-contas')?.key).toBe('creditor.statements');
    expect(findScreen('/credor/aurora/prestacao-de-contas/s-1')?.key).toBe('creditor.statement');
    expect(findScreen('/credor/aurora/contestacoes?situacao=CLOSED')?.key).toBe('creditor.disputes');
    expect(findScreen('/credor/aurora/contestacoes/d-1')?.key).toBe('creditor.dispute');
    expect(findScreen('/credor/aurora/pagamentos')?.key).toBe('creditor.payments');
    const anchors = findTour('creditor.home')!.steps.map((s) => s.anchor);
    expect(anchors).toEqual(['creditor-home-period', 'creditor-home-kpis', 'info-hint', 'creditor-home-awaiting', 'creditor-home-charts',
      'creditor-home-account']);
    expect(findScreen('/credor/aurora/atividade?aba=time')?.key).toBe('creditor.activity');
    expect(findScreen('/credor/aurora/titulos?situacao=SETTLED')?.tourId).toBe('creditor.titles');
    expect(findScreen('/credor/aurora/titulos/t-1')?.tourId).toBe('creditor.title');
    expect(findTour('creditor.titles')!.steps.map((s) => s.anchor)).toEqual(['creditor-titles-search', 'creditor-titles-list']);
    expect(findTour('creditor.title')!.steps.map((s) => s.anchor)).toEqual(['creditor-title-summary', 'creditor-title-debtor',
      'creditor-title-movements']);
    expect(findTour('creditor.title')!.version).toBe(2);
    // Portal 3: "Meus pedidos", a nova instrução (rota fixa antes de :id) e a ficha do pedido
    expect(findScreen('/credor/aurora/pedidos?aba=DONE')?.tourId).toBe('creditor.requests');
    expect(findScreen('/credor/aurora/pedidos/novo?titulo=t-1')?.key).toBe('creditor.request-new');
    expect(findScreen('/credor/aurora/pedidos/r-1')?.key).toBe('creditor.request');
    expect(SCREENS.find((s) => s.key === 'creditor.title')!.version).toBe(5);
    // atalho "Ver tudo deste devedor" anunciado onde aparece (ficha "Devedor", ADR 0020)
    expect(SCREENS.find((s) => s.key === 'creditor.titles')!.version).toBe(3);
    expect(SCREENS.find((s) => s.key === 'creditor.dispute')!.version).toBe(8);
    expect(SCREENS.find((s) => s.key === 'creditor.request')!.version).toBe(3);
    // ficha "Devedor" (ADR 0020): rota com um segmento a mais que a do título, com tour próprio de até 5 passos
    expect(findScreen('/credor/aurora/titulos/t-1/devedor?tipos=PAYMENTS')?.key).toBe('creditor.debtor');
    expect(findScreen('/credor/aurora/titulos/t-1/devedor')?.tourId).toBe('creditor.debtor');
    expect(findTour('creditor.debtor')!.steps.map((s) => s.anchor)).toEqual(['creditor-debtor-header', 'creditor-debtor-kpis',
      'creditor-debtor-titles', 'creditor-debtor-filters', 'creditor-debtor-timeline']);
    // situação do acordo com os nomes do portal ("Acordo em andamento"…) no demonstrativo e na ficha do título
    expect(SCREENS.find((s) => s.key === 'creditor.statement')!.version).toBe(4);
  });

  it('Portal 3: central "Pedidos dos credores" e a ficha do pedido registradas com tour e novidade', () => {
    const central = findScreen('/pedidos-dos-credores?tema=DISPUTE_MESSAGE');
    expect(central?.key).toBe('collection.creditor-requests');
    expect(central?.tourId).toBe('collection.creditor-requests');
    expect(central?.version).toBe(2);
    expect(central?.changes?.some((c) => c.version === 2)).toBe(true);
    expect(findScreen('/pedidos-dos-credores/r-1')?.tourId).toBe('collection.creditor-request');
    expect(NAVIGATION.flatMap((s) => s.items).some((i) => i.route === '/pedidos-dos-credores')).toBe(true);
  });

  it('estação de cobrança, gestão e negociação registradas com tour', () => {
    expect(findScreen('/cobranca/fila?caso=k-1')?.key).toBe('collection.queue');
    expect(findScreen('/cobranca/casos/k-1')?.tourId).toBe('collection.station');
    expect(findScreen('/cobranca/casos')?.key).toBe('collection.cases');
    expect(findScreen('/cobranca/contestacoes')?.tourId).toBe('collection.disputes');
    // a configuração vem antes do detalhe (":id" casaria "configuracao")
    expect(findScreen('/cobranca/contestacoes/configuracao')?.key).toBe('collection.dispute-config');
    expect(findScreen('/cobranca/contestacoes/x-1')?.tourId).toBe('collection.dispute');
    expect(findScreen('/paineis/contestacoes?de=2026-06-01')?.tourId).toBe('analytics.disputes');
    expect(findScreen('/negociacao/simulador?credor=c-1')?.tourId).toBe('negotiation.simulator');
    expect(findScreen('/negociacao/politicas/pol-1')?.key).toBe('negotiation.policy-detail');
    expect(findScreen('/importacao/layouts')?.key).toBe('ingestion.layouts');
    expect(findScreen('/importacao/b-1')?.tourId).toBe('ingestion.batch-detail');
    // o checklist do negociador aponta para a estação, agora publicada no menu
    const routes = new Set(NAVIGATION.flatMap((s) => s.items.map((i) => i.route)));
    expect(routes.has('/cobranca/fila')).toBe(true);
    const negotiator = CHECKLISTS.find((c) => c.id === 'negotiator')!;
    expect(negotiator.items.filter((i) => i.route === '/cobranca/fila').map((i) => i.id)).toEqual(['negotiator.queue', 'negotiator.interaction']);
  });

  it('propostas, acordos, caixa de entrada e jurídico registrados com tour', () => {
    expect(findScreen('/negociacao/propostas/p-1')?.tourId).toBe('negotiation.proposal-detail');
    expect(findScreen('/negociacao/aprovacoes')?.tourId).toBe('negotiation.approvals');
    expect(findScreen('/negociacao/acordos/a-1')?.tourId).toBe('negotiation.agreement-detail');
    expect(findScreen('/conversas')?.key).toBe('communication.inbox');
    // rotas fixas antes da conversa por id
    expect(findScreen('/conversas/templates')?.key).toBe('communication.templates');
    expect(findScreen('/conversas/canais')?.key).toBe('communication.channels');
    expect(findScreen('/conversas/c-1')?.key).toBe('communication.conversation');
    expect(findScreen('/juridico')?.tourId).toBe('legal.dashboard');
    expect(findScreen('/juridico/casos/m-1?aba=prazos')?.tourId).toBe('legal.matter-detail');
    const legal = CHECKLISTS.find((c) => c.id === 'legal')!;
    const keys = new Set(SCREENS.map((s) => s.key));
    for (const item of legal.items) {
      if (item.completion.kind === 'visit') {
        expect(keys.has(item.completion.screenKey), item.id).toBe(true);
      }
    }
  });

  it('campanhas, segmentos, régua, execução e testes A/B registrados com tour (rotas fixas antes de :id)', () => {
    expect(findScreen('/campanhas')?.tourId).toBe('campaign.list');
    expect(findScreen('/campanhas/segmentos')?.key).toBe('campaign.segments');
    expect(findScreen('/campanhas/segmentos/novo?copiar=s-1')?.tourId).toBe('campaign.segment');
    expect(findScreen('/campanhas/segmentos/s-1')?.key).toBe('campaign.segment');
    expect(findScreen('/campanhas/testes')?.key).toBe('campaign.experiments');
    expect(findScreen('/campanhas/cp-1')?.tourId).toBe('campaign.detail');
    expect(findScreen('/campanhas/cp-1/regua')?.tourId).toBe('campaign.cadence');
    expect(findScreen('/campanhas/cp-1/execucao')?.tourId).toBe('campaign.execution');
    expect(findScreen('/campanhas/cp-1/testes')?.tourId).toBe('campaign.experiment');
    const manager = CHECKLISTS.find((c) => c.id === 'manager')!;
    const keys = new Set(SCREENS.map((s) => s.key));
    for (const item of manager.items) {
      if (item.completion.kind === 'visit') {
        expect(keys.has(item.completion.screenKey), item.id).toBe(true);
      }
    }
    // o gestor (gestão de campanha, sem administração) vê o checklist de campanhas antes do de negociador
    expect(CHECKLISTS.findIndex((c) => c.id === 'manager')).toBeLessThan(CHECKLISTS.findIndex((c) => c.id === 'negotiator'));
  });

  it('cada painel com tour próprio, que aponta para os indicadores e para o "i", e nota de versão própria', () => {
    const panels: [string, string][] = [
      ['/paineis', 'analytics.operational'],
      ['/paineis/recuperacao', 'analytics.recovery'],
      ['/paineis/conversao', 'analytics.conversion'],
      ['/paineis/produtividade', 'analytics.productivity'],
      ['/paineis/confiabilidade', 'analytics.reliability'],
    ];
    for (const [path, tourId] of panels) {
      const screen = findScreen(path + '?de=2026-06-01')!;
      expect(screen.tourId, path).toBe(tourId);
      expect(screen.version, `${path}: versão aumentada com o tour novo`).toBeGreaterThanOrEqual(2);
      expect(screen.changes?.some((c) => c.version === screen.version), path).toBe(true);
      const tour = findTour(tourId)!;
      expect(tour.steps.length).toBeLessThanOrEqual(6);
      const anchors = tour.steps.map((s) => s.anchor ?? '');
      expect(anchors.filter((a) => a.startsWith('kpi-')).length, `${tourId}: passos nos cartões`).toBeGreaterThanOrEqual(3);
      expect(anchors, tourId).toContain('info-hint');
    }
    expect(findTour('analytics.panels')).toBeUndefined();
    expect(RELEASE_NOTES.find((n) => n.version === 7)?.title).toContain('Painéis');
    expect(RELEASE_NOTES.find((n) => n.version === 12)?.title).toContain('número');
    // v4: drill-down nos indicadores da operação (frente F)
    expect(findScreen('/')?.version).toBe(4);
  });

  it('classificação de desempenho registrada com tour e nota de versão (com a distribuição por nível nas filas)', () => {
    expect(findScreen('/remuneracao/classificacao?rodada=r-1')?.tourId).toBe('incentive.tiers');
    expect(findScreen('/remuneracao/desempenho')?.version).toBeGreaterThanOrEqual(5);
    const note = RELEASE_NOTES.find((n) => n.version === 31)!;
    expect(note.title).toBe('Distribuição por desempenho');
    expect(note.date).toBe('2026-11-12');
    expect(note.items.map((i) => i.route)).toEqual(['/remuneracao/classificacao', '/remuneracao/desempenho', '/cobranca/filas', '/cobranca/filas']);
  });

  it('rankings dos painéis com muitos itens registrados nas telas e na nota de versão', () => {
    for (const path of ['/paineis', '/paineis/conversao', '/paineis/produtividade', '/paineis/confiabilidade', '/paineis/margem', '/remuneracao/desempenho']) {
      const screen = findScreen(path)!;
      expect(screen.changes?.some((c) => c.version === screen.version), screen.key).toBe(true);
    }
    const note = RELEASE_NOTES.find((n) => n.version === 33)!;
    expect(note.title).toBe('Painéis com muitos credores');
    expect(note.items.map((i) => i.route)).toEqual(['/paineis', '/paineis', '/paineis/margem']);
  });

  it('margem por carteira e custos operacionais registrados com tour e nota de versão', () => {
    expect(findScreen('/paineis/margem?de=2026-10-01&credor=c-1')?.tourId).toBe('analytics.margin');
    expect(findScreen('/organizacao/custos?aba=tarifas')?.tourId).toBe('organization.costs');
    expect(findTour('analytics.margin')!.steps.map((s) => s.anchor)).toContain('info-hint');
    const note = RELEASE_NOTES.find((n) => n.version === 30)!;
    expect(note.title).toBe('Margem por carteira e credor');
    expect(note.items.map((i) => i.route)).toEqual(['/paineis/margem', '/organizacao/custos']);
  });

  it('painel de margem compacto e relatório completo registrados, com tour e nota de versão', () => {
    const panel = findScreen('/paineis/margem?de=2026-10-01')!;
    expect(panel.version).toBe(5);
    expect(panel.changes?.some((c) => c.version === 4)).toBe(true);
    expect(panel.changes?.some((c) => c.version === 5)).toBe(true);
    expect(findTour('analytics.margin')?.version).toBe(3);
    // relatório: rota própria, antes do painel não casaria (segmentos diferentes), sem item no menu
    const report = findScreen('/paineis/margem/relatorio?de=2026-10-01&base=conciliado')!;
    expect(report.key).toBe('analytics.margin-report');
    expect(findTour(report.tourId!)!.steps.map((s) => s.anchor)).toContain('info-hint');
    const note = RELEASE_NOTES.find((n) => n.version === 34)!;
    expect(note.title).toBe('Painéis mais enxutos e prévia de template');
    // a novidade da margem aponta para o painel (o relatório não tem item no menu: abre pelo painel)
    expect(note.items.map((i) => i.route)).toEqual(['/paineis/margem', '/paineis', '/conversas']);
    // v35: carteiras como grupo do credor no relatório
    expect(report.version).toBe(2);
    expect(report.changes?.some((c) => c.version === 2)).toBe(true);
    expect(findTour('analytics.margin-report')?.version).toBe(2);
    expect(RELEASE_NOTES.find((n) => n.version === 35)?.items.map((i) => i.route)).toEqual(['/paineis/margem', '/', '/paineis']);
    // v36: portal do credor (acesso) na ficha do credor
    const creditor = findScreen('/organizacao/credores/c-1')!;
    expect(creditor.key).toBe('organization.creditor-detail');
    expect(creditor.changes?.some((c) => c.version === 4)).toBe(true);
    expect(RELEASE_NOTES.find((n) => n.version === 36)?.items.map((i) => i.route)).toEqual(['/organizacao/credores']);
  });

  it('pagamentos, instruções, aprovação, sobras, conciliação e contas Pix registrados com tour (rotas fixas antes de :id)', () => {
    expect(findScreen('/pagamentos?devedor=d-1')?.tourId).toBe('payment.list');
    expect(findScreen('/pagamentos/instrucoes')?.tourId).toBe('payment.instructions');
    expect(findScreen('/pagamentos/instrucoes/in-1')?.tourId).toBe('payment.instruction');
    expect(findScreen('/pagamentos/aprovacoes')?.tourId).toBe('payment.review');
    expect(findScreen('/pagamentos/sobras')?.tourId).toBe('payment.reallocation');
    expect(findScreen('/pagamentos/conciliacao')?.tourId).toBe('payment.reconciliation');
    expect(findScreen('/pagamentos/conciliacao/st-1')?.tourId).toBe('payment.statement');
    expect(findScreen('/pagamentos/divergencias?situacao=OPEN')?.tourId).toBe('payment.divergences');
    expect(findScreen('/pagamentos/contas-pix')?.tourId).toBe('payment.pix-accounts');
    expect(findScreen('/pagamentos/parametros')?.key).toBe('payment.settings');
    expect(findScreen('/pagamentos/pg-1')?.tourId).toBe('payment.detail');
    // a ficha do acordo e a estação ganharam o Pix: novidades na tela e tour revisado
    expect(findScreen('/negociacao/acordos/a-1')?.version).toBeGreaterThanOrEqual(2);
    expect(findTour('negotiation.agreement-detail')?.version).toBe(2);
    expect(findScreen('/cobranca/fila')?.changes?.find((c) => c.version === 4)).toBeDefined();
    // nota de versão nova, a mais recente primeiro
    expect(RELEASE_NOTES[0].version).toBe(Math.max(...RELEASE_NOTES.map((n) => n.version)));
    expect(RELEASE_NOTES.find((n) => n.version === 6)?.title).toContain('Pagamentos');
    expect(RELEASE_NOTES.find((n) => n.version === 9)?.title).toContain('Conferência da importação');
    // financeiro: checklist próprio antes do negociador; itens de visita apontam para telas registradas
    const finance = CHECKLISTS.find((c) => c.id === 'finance')!;
    const keys = new Set(SCREENS.map((s) => s.key));
    for (const item of finance.items) {
      if (item.completion.kind === 'visit') {
        expect(keys.has(item.completion.screenKey), item.id).toBe(true);
      }
    }
    expect(CHECKLISTS.findIndex((c) => c.id === 'finance')).toBeLessThan(CHECKLISTS.findIndex((c) => c.id === 'negotiator'));
  });

  it('prestação de contas, telefonia e assistente registrados com tour (rotas fixas antes de :id)', () => {
    expect(findScreen('/prestacao-de-contas/regras')?.tourId).toBe('settlement.rules');
    expect(findScreen('/prestacao-de-contas/regras/rs-1')?.tourId).toBe('settlement.rule-set');
    expect(findScreen('/prestacao-de-contas/razao?credor=c-1')?.tourId).toBe('settlement.ledger');
    expect(findScreen('/prestacao-de-contas/demonstrativos')?.tourId).toBe('settlement.statements');
    expect(findScreen('/prestacao-de-contas/demonstrativos/st-1')?.tourId).toBe('settlement.statement');
    expect(findScreen('/prestacao-de-contas/repasses')?.tourId).toBe('settlement.transfers');
    expect(findScreen('/telefonia/campanhas/dc-1')?.tourId).toBe('telephony.campaign');
    expect(findScreen('/telefonia/chamadas')?.tourId).toBe('telephony.calls');
    expect(findScreen('/telefonia/operadores')?.key).toBe('telephony.agents');
    expect(findScreen('/assistente/politicas/p-1')?.tourId).toBe('assistant.policy');
    expect(findScreen('/assistente/turnos/t-1?revisao=r-1')?.tourId).toBe('assistant.turn');
    expect(findScreen('/assistente/qualidade')?.tourId).toBe('assistant.quality');
    // estação: atendimento guardado por caso, painel lateral e acordo sem sair do caso (revisão de 2026-11); v9: aba "Mais" com seta e contagem
    // v10: endereço único do caso (J9); v11: selo de vulnerabilidade; v12: "Avaliado por você" no histórico; v13: responsável do retorno só entre quem pode trabalhar o caso
    // v14: empresa em recuperação judicial ou falência (cobrança B2B §7); v15: cartão "Melhor forma de contato"; v16: selo "Novo" no contato recebido numa nova carga
    // v17: aba "Acordos"; v18: prévia do template com o nome e o credor preenchidos, acompanhando a digitação
    // v19: selo "Pago ao credor"; v20: canal no aviso de pagamento em aprovação (H07, UX-09)
    // v21: aviso "Cobrança em conferência" e selo "Estorno em conferência" (H07 parte 3)
    // v22: contestação de produto ou serviço com os dados da compra (devolução B2B, fase A)
    // v23: "Ver o pedido" só para quem abre o pedido e o contexto na retomada da suspensão do credor (Portal 3)
    // v24: termo completo ao devedor antes do aceite (termo por credor)
    expect(findScreen('/cobranca/fila')?.version).toBe(24);
    expect(findScreen('/cobranca/fila')?.changes?.at(-1)?.version).toBe(24);
    // ficha do caso v19 e fila de aprovação v8: estorno em conferência (H07 parte 3, UX-07); ficha do caso v20: produto ou serviço
    // ficha do caso v21: suspensão do credor (Portal 3); v22: termo completo ao devedor antes do aceite
    expect(findScreen('/cobranca/casos/k-1')?.version).toBe(23);
    expect(findTour('collection.station')?.version).toBe(4);
    expect(findScreen('/pagamentos/aprovacoes')?.version).toBe(8);
    // aprovações no padrão único (revisão 11/2026, 3.1): decisão da fila antes do detalhe (":id" casaria o caminho)
    expect(findScreen('/pagamentos/aprovacoes/pay-1')?.key).toBe('payment.approval');
    expect(findScreen('/titulos/correcoes-de-valor/aj-1')?.key).toBe('debt.title-amount-approval');
    expect(findScreen('/negociacao/aprovacoes/p-1?credor=c-1')?.key).toBe('negotiation.approval');
    for (const url of ['/pagamentos/aprovacoes/pay-1', '/titulos/correcoes-de-valor/aj-1', '/negociacao/aprovacoes/p-1']) {
      expect(findTour(findScreen(url)!.tourId!)?.id, url).toBe('approval.decision');
    }
    expect(findScreen('/pagamentos/p-1')?.key).toBe('payment.detail');
    expect(findScreen('/titulos/t-1')?.key).toBe('debt.title-detail');
    // decisões do responsável às 856 e 873: aviso da segunda conferência para quem informa e nova tentativa do extrato
    expect(findScreen('/pagamentos')?.changes?.find((c) => c.version === 2)).toBeDefined();
    expect(findScreen('/negociacao/acordos/a-1')?.changes?.find((c) => c.version === 3)).toBeDefined();
    expect(findScreen('/pagamentos/conciliacao/st-1')?.changes?.find((c) => c.version === 3)?.items.join(' ')).toContain('Tentar novamente');
    // pedido do responsável: cancelar o processamento do extrato, com novidade na tela e tour revisado
    // v5: "Cancelar processamento" no "Mais ações" (frente F)
    expect(findScreen('/pagamentos/conciliacao/st-1')?.version).toBe(6);
    expect(findScreen('/pagamentos/conciliacao/st-1')?.changes?.find((c) => c.version === 4)?.items.join(' ')).toContain('Cancelar processamento');
    expect(findTour('payment.statement')?.version).toBe(4);
    // nota de versão nova, a mais recente primeiro
    expect(RELEASE_NOTES.find((n) => n.version === 8)?.title).toContain('Prestação de contas');
    // checklists: itens de visita apontam para telas registradas; supervisão antes do negociador
    const keys = new Set(SCREENS.map((s) => s.key));
    for (const item of CHECKLISTS.flatMap((c) => c.items)) {
      if (item.completion.kind === 'visit') {
        expect(keys.has(item.completion.screenKey), item.id).toBe(true);
      }
    }
    expect(CHECKLISTS.findIndex((c) => c.id === 'supervision')).toBeLessThan(CHECKLISTS.findIndex((c) => c.id === 'negotiator'));
    const ids = CHECKLISTS.flatMap((c) => c.items.map((i) => `${c.id}/${i.id}`));
    expect(new Set(ids).size).toBe(ids.length);
  });

  it('CNPJ com letras (issue #41): novidade na busca de devedores e nota de versão', () => {
    const debtors = findScreen('/devedores')!;
    expect(debtors.version).toBe(5);
    expect(debtors.changes?.find((c) => c.version === 5)?.items.join(' ')).toContain('CNPJ com letras');
    const note = RELEASE_NOTES.find((n) => n.version === 50)!;
    expect(note.title).toBe('CNPJ com letras');
    expect(note.items.map((i) => i.route)).toEqual(['/devedores', '/compliance/solicitacoes-titulares', '/autonegociacao']);
    for (const [path, version] of [
      ['/compliance/solicitacoes-titulares', 4],
      ['/juridico/escritorios', 3],
      ['/organizacao/credores', 2],
      ['/plataforma/assessorias', 4],
    ] as const) {
      const screen = findScreen(path)!;
      expect(screen.version, path).toBe(version);
      expect(screen.changes?.find((c) => c.version === version)?.items.join(' '), path).toContain('letras');
    }
  });
});
