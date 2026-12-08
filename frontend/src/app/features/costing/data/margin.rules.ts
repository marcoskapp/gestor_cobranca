import { ParamMap, Params } from '@angular/router';
import { Permission } from '../../../core/auth/permission';
import { formatAmount, toAmount } from '../../../shared/components/amount/amount';
import { presetRange } from '../../analytics/data/analytics.filters';
import { AnalyticsFilter } from '../../analytics/data/analytics.models';
import { CATEGORY_LABELS, CHANNEL_ITEM_LABELS, CostTab, RECONCILIATION_LABELS } from './costing.labels';
import {
  CHANNEL_CATEGORIES,
  CostCategory,
  DIRECT_CATEGORIES,
  INDIRECT_CATEGORIES,
  MarginBasis,
  MarginFilter,
  MarginLine,
  MarginReconciliation,
  MarginWarning,
  Money,
} from './costing.models';

/**
 * Regras puras do painel de margem (sem Angular além dos tipos do roteador): período padrão, filtro na URL,
 * formatação de margem e taxas, tradução dos avisos da apuração, ordenação da tabela e passos da cascata.
 */

// ------------------------------------------------------------------ filtro na URL

/** Parâmetros na URL: os mesmos nomes dos painéis (`de`, `ate`, `credor`, `carteira`), para links entre eles. */
export const MARGIN_QUERY = { from: 'de', to: 'ate', creditor: 'credor', portfolio: 'carteira', sort: 'ordem' } as const;

const ISO = /^\d{4}-\d{2}-\d{2}$/;
const ID = /^[0-9a-f-]{36}$/i;

/** Período padrão: o último mês fechado (a apuração do mês corrente ainda muda todos os dias). */
export function lastClosedMonth(today: Date): { from: string; to: string } {
  return presetRange('previous-month', today);
}

/** Lê o filtro da URL descartando valores malformados (a URL é editável); sem período válido, o último mês fechado. */
export function parseMarginFilter(params: ParamMap, today: Date): MarginFilter {
  let from = params.get(MARGIN_QUERY.from) ?? '';
  let to = params.get(MARGIN_QUERY.to) ?? '';
  if (!ISO.test(from) || !ISO.test(to) || to < from) {
    ({ from, to } = lastClosedMonth(today));
  }
  const ids = (name: string) => params.getAll(name).filter((v) => ID.test(v)).slice(0, 50);
  return { from, to, creditorIds: ids(MARGIN_QUERY.creditor), portfolioIds: ids(MARGIN_QUERY.portfolio) };
}

// ------------------------------------------------------------------ reapuração manual

/** Maior período de uma reapuração pedida na tela (`app.costing.max-refresh-days`; o servidor confere). */
export const MAX_REFRESH_DAYS = 93;

/** Dia anterior a uma data `AAAA-MM-DD` (calendário puro, sem fuso). */
export function previousDay(iso: string): string {
  const [y, m, d] = iso.split('-').map(Number);
  return new Date(Date.UTC(y, m - 1, d - 1)).toISOString().slice(0, 10);
}

function daysBetween(from: string, to: string): number {
  const at = (iso: string) => {
    const [y, m, d] = iso.split('-').map(Number);
    return Date.UTC(y, m - 1, d);
  };
  return Math.round((at(to) - at(from)) / 86_400_000);
}

export type RefreshPeriod = { ok: true; from: string; to: string } | { ok: false; message: string };

/**
 * Período da reapuração a partir do filtro: vai até ontem (o dia de hoje ainda não fechou; o fim do filtro é
 * cortado) e tem no máximo {@link MAX_REFRESH_DAYS} dias. `today` é a data de negócio (`zonedNow().date`).
 */
export function refreshPeriod(filter: Pick<MarginFilter, 'from' | 'to'>, today: string): RefreshPeriod {
  const yesterday = previousDay(today);
  const to = filter.to < yesterday ? filter.to : yesterday;
  if (filter.from > to) {
    return { ok: false, message: 'Não há dia fechado no período para reapurar: a reapuração vai até ontem.' };
  }
  if (daysBetween(filter.from, to) >= MAX_REFRESH_DAYS) {
    return { ok: false, message: `Reapure no máximo ${MAX_REFRESH_DAYS} dias por vez: escolha um período menor no filtro.` };
  }
  return { ok: true, from: filter.from, to };
}

/** Parâmetros de URL do filtro (listas vazias somem). */
export function marginFilterParams(filter: MarginFilter): Params {
  return {
    [MARGIN_QUERY.from]: filter.from,
    [MARGIN_QUERY.to]: filter.to,
    [MARGIN_QUERY.creditor]: filter.creditorIds.length ? filter.creditorIds : null,
    [MARGIN_QUERY.portfolio]: filter.portfolioIds.length ? filter.portfolioIds : null,
  };
}

/** O filtro no formato da barra de filtros e do drill-down dos painéis (sem pessoa, equipe, canal nem tipo de pessoa). */
export function asAnalyticsFilter(filter: MarginFilter): AnalyticsFilter {
  return { ...filter, operatorIds: [], teamIds: [], channels: [], personTypes: [], groupBy: null };
}

export function fromAnalyticsFilter(filter: AnalyticsFilter): MarginFilter {
  return { from: filter.from, to: filter.to, creditorIds: filter.creditorIds, portfolioIds: filter.portfolioIds };
}

export function sameMarginFilter(a: MarginFilter, b: MarginFilter): boolean {
  return JSON.stringify(a) === JSON.stringify(b);
}

// ------------------------------------------------------------------ formatação

const PERCENT = new Intl.NumberFormat('pt-BR', { style: 'percent', minimumFractionDigits: 1, maximumFractionDigits: 1 });
const HOURS = new Intl.NumberFormat('pt-BR', { maximumFractionDigits: 1 });
const INTEGER = new Intl.NumberFormat('pt-BR', { maximumFractionDigits: 0 });

export function num(value: Money | null | undefined): number {
  return toAmount(value) ?? 0;
}

export function isNegative(value: Money | null | undefined): boolean {
  return (toAmount(value) ?? 0) < 0;
}

/** Taxa (fração) como percentual; sem base → "—". */
export function rateText(value: Money | null | undefined): string {
  const n = toAmount(value);
  return n === null ? '—' : PERCENT.format(n);
}

/**
 * Margem em reais com o sinal escrito e, quando negativa, a palavra "negativa" (a cor nunca é o único sinal — WCAG
 * 1.4.1): "R$ 1.200,00", "−R$ 350,00 (negativa)".
 */
export function marginText(value: Money | null | undefined): string {
  const n = toAmount(value);
  if (n === null) {
    return '—';
  }
  return n < 0 ? `−${formatAmount(-n)} (negativa)` : formatAmount(n);
}

/** Margem compacta para cartões e gráficos ("R$ 1,25 mi", "−R$ 350,00"). */
export function marginShort(value: Money | null | undefined): string {
  const n = toAmount(value);
  if (n === null) {
    return '—';
  }
  return n < 0 ? `−${formatAmount(-n, true)}` : formatAmount(n, true);
}

export function hoursText(value: Money | null | undefined): string {
  const n = toAmount(value);
  return n === null ? '—' : `${HOURS.format(n)} h`;
}

export function countText(value: number | null | undefined): string {
  return value === null || value === undefined ? '—' : INTEGER.format(value);
}

/** Mês do servidor (`AAAA-MM` ou `AAAA-MM-01`) por extenso curto: "out. de 2026". */
export function monthLabel(month: string): string {
  const match = /^(\d{4})-(\d{2})/.exec(month);
  if (!match) {
    return month;
  }
  const date = new Date(Number(match[1]), Number(match[2]) - 1, 1);
  return new Intl.DateTimeFormat('pt-BR', { month: 'short', year: 'numeric' }).format(date);
}

// ------------------------------------------------------------------ avisos da apuração

/** Aviso traduzido: o que aconteceu, o efeito no número e o próximo passo, com o atalho para a configuração. */
export interface WarningView {
  code: string;
  text: string;
  /** Aba da configuração de custos onde se corrige. */
  tab: CostTab | null;
  linkLabel: string | null;
  /** Permissões da aba de destino (o atalho só aparece para quem pode corrigir). */
  permissions: readonly string[];
  queryParams: Record<string, string> | null;
}

const plural = (n: number, one: string, many: string) => (n === 1 ? one : many);

export function warningView(warning: MarginWarning): WarningView {
  const n = warning.count;
  const qty = countText(n);
  switch (warning.code) {
    case 'HOURS_WITHOUT_BAND':
      return {
        code: warning.code,
        text: `${HOURS.format(n)} ${plural(n, 'hora', 'horas')} de trabalho sem faixa de custo: ${plural(n, 'entrou', 'entraram')} com custo zero, e a margem aparece maior do que é. Atribua uma faixa a cada pessoa a partir da data em que ela começou.`,
        tab: 'faixas',
        linkLabel: 'Atribuir faixas de custo',
        permissions: [Permission.COST_RATE_MANAGE],
        queryParams: { aba: 'faixas' },
      };
    case 'MISSING_FX_RATE':
      return {
        code: warning.code,
        text: `${qty} ${plural(n, 'mês', 'meses')} sem câmbio do dólar informado: o custo de inteligência artificial usou o último câmbio informado (ou ficou zerado, se não há nenhum). Informe o câmbio de cada mês.`,
        tab: 'cambio',
        linkLabel: 'Informar o câmbio',
        permissions: [Permission.COST_MANAGE],
        queryParams: { aba: 'cambio' },
      };
    case 'NO_FX_RATE':
      return {
        code: warning.code,
        text: 'Nenhum câmbio do dólar informado: o custo de inteligência artificial ficou zerado. Informe o câmbio do mês.',
        tab: 'cambio',
        linkLabel: 'Informar o câmbio',
        permissions: [Permission.COST_MANAGE],
        queryParams: { aba: 'cambio' },
      };
    case 'OVERHEAD_WITHOUT_BASIS':
      return {
        code: warning.code,
        text: `${qty} ${plural(n, 'custo fixo ficou', 'custos fixos ficaram')} sem base de rateio no mês (nenhuma hora, recebimento ou caso): ${plural(n, 'aparece', 'aparecem')} em "Sem credor". Confira a regra de rateio.`,
        tab: 'fixos',
        linkLabel: 'Ver custos fixos',
        permissions: [Permission.COST_MANAGE],
        queryParams: { aba: 'fixos' },
      };
    case 'NOT_REFRESHED':
      return {
        code: warning.code,
        text: `${qty} ${plural(n, 'dia do período ainda não foi apurado', 'dias do período ainda não foram apurados')}: a apuração roda toda madrugada. Os números desses dias aparecem depois dela, ou reapure o período.`,
        tab: null,
        linkLabel: null,
        permissions: [],
        queryParams: null,
      };
    case 'INVOICE_WITHOUT_USAGE':
      return {
        code: warning.code,
        text: `${qty} ${plural(n, 'fatura de canal sem', 'faturas de canal sem')} nenhum uso do item no mês: o valor ${plural(n, 'aparece', 'dessas faturas aparece')} em "Sem credor". Confira o mês e o item.`,
        tab: 'faturas',
        linkLabel: 'Ver faturas de canal',
        permissions: [Permission.COST_MANAGE],
        queryParams: { aba: 'faturas' },
      };
    case 'MISSING_TARIFF':
      return {
        code: warning.code,
        text: `${qty} ${plural(n, 'unidade', 'unidades')} de uso sem tarifa (minutos de ligação, conversas de WhatsApp ou mensagens): ${plural(n, 'entrou', 'entraram')} com custo zero. Cadastre a tarifa de cada canal usado (a de telefonia fica na conta do provedor).`,
        tab: 'tarifas',
        linkLabel: 'Cadastrar tarifas de canal',
        permissions: [Permission.COST_MANAGE],
        queryParams: { aba: 'tarifas' },
      };
    default:
      return {
        code: warning.code,
        text: `A apuração encontrou ${qty} ${plural(n, 'registro', 'registros')} sem o custo completo. Confira os cadastros de custo.`,
        tab: null,
        linkLabel: 'Ver custos operacionais',
        permissions: [Permission.COST_MANAGE, Permission.COST_RATE_MANAGE],
        queryParams: null,
      };
  }
}

/** Avisos com ocorrência (contagem zero não aparece). */
export function warningViews(warnings: readonly MarginWarning[] | null | undefined): WarningView[] {
  return (warnings ?? []).filter((w) => w.count > 0).map(warningView);
}

// ------------------------------------------------------------------ ordenação

export type MarginSortKey =
  | 'name'
  | 'recovered'
  | 'revenue'
  | 'directCost'
  | 'totalCost'
  | 'contributionMargin'
  | 'netMargin'
  | 'netMarginRate'
  | 'roi';

export const MARGIN_SORT_KEYS: readonly MarginSortKey[] = [
  'name',
  'recovered',
  'revenue',
  'directCost',
  'totalCost',
  'contributionMargin',
  'netMargin',
  'netMarginRate',
  'roi',
];

export interface MarginSort {
  key: MarginSortKey;
  desc: boolean;
}

/** Padrão: menor margem líquida primeiro (o que consome margem aparece no topo). */
export const DEFAULT_MARGIN_SORT: MarginSort = { key: 'netMargin', desc: false };

/** `ordem=-netMargin` (decrescente) ou `ordem=revenue`; inválido → padrão. */
export function parseMarginSort(raw: string | null): MarginSort {
  if (!raw) {
    return DEFAULT_MARGIN_SORT;
  }
  const desc = raw.startsWith('-');
  const key = (desc ? raw.slice(1) : raw) as MarginSortKey;
  return MARGIN_SORT_KEYS.includes(key) ? { key, desc } : DEFAULT_MARGIN_SORT;
}

export function formatMarginSort(sort: MarginSort): string | null {
  return sort.key === DEFAULT_MARGIN_SORT.key && sort.desc === DEFAULT_MARGIN_SORT.desc ? null : `${sort.desc ? '-' : ''}${sort.key}`;
}

/**
 * Ordena linhas pela coluna. Taxa sem base (nula) fica sempre no fim, em qualquer direção (não é "zero"); empate
 * desempata pelo nome.
 */
export function sortMarginRows<T extends MarginLine>(rows: readonly T[], sort: MarginSort, nameOf: (row: T) => string): T[] {
  const dir = sort.desc ? -1 : 1;
  const byName = (a: T, b: T) => nameOf(a).localeCompare(nameOf(b), 'pt-BR');
  return [...rows].sort((a, b) => {
    if (sort.key === 'name') {
      return dir * byName(a, b);
    }
    const va = toAmount(a[sort.key] as Money | null);
    const vb = toAmount(b[sort.key] as Money | null);
    if (va === null || vb === null) {
      return va === vb ? byName(a, b) : va === null ? 1 : -1;
    }
    return va === vb ? byName(a, b) : dir * (va - vb);
  });
}

// ------------------------------------------------------------------ cascata

export type WaterfallKind = 'start' | 'cost' | 'subtotal';

/** Passo da cascata: a barra vai de `start` a `end` (subtotais partem do zero). */
export interface WaterfallStep {
  key: string;
  label: string;
  kind: WaterfallKind;
  start: number;
  end: number;
  /** Valor do passo com sinal escrito ("−R$ 1.200,00"). */
  display: string;
}

/**
 * Receita → custos diretos por categoria → margem de contribuição → ociosidade e custos fixos → margem líquida
 * (decisão do responsável, Q2: a ociosidade fica fora da margem de contribuição).
 */
export function waterfallSteps(line: MarginLine): WaterfallStep[] {
  const steps: WaterfallStep[] = [];
  const revenue = num(line.revenue);
  steps.push({ key: 'revenue', label: 'Receita', kind: 'start', start: 0, end: revenue, display: formatAmount(revenue) });
  let running = revenue;
  const cost = (category: (typeof DIRECT_CATEGORIES)[number]) => {
    const value = num(line.costs?.[category]);
    steps.push({ key: category, label: CATEGORY_LABELS[category], kind: 'cost', start: running, end: running - value, display: `−${formatAmount(value)}` });
    running -= value;
  };
  DIRECT_CATEGORIES.forEach(cost);
  const contribution = num(line.contributionMargin);
  steps.push({ key: 'contribution', label: 'Margem de contribuição', kind: 'subtotal', start: 0, end: contribution, display: marginText(contribution) });
  running = contribution;
  INDIRECT_CATEGORIES.forEach(cost);
  const net = num(line.netMargin);
  steps.push({ key: 'net', label: 'Margem líquida', kind: 'subtotal', start: 0, end: net, display: marginText(net) });
  return steps;
}

// ------------------------------------------------------------------ base dos custos: conciliação com a fatura (§13)

/** Parâmetro da base na URL: `base=conciliado`; ausente = estimada (padrão). */
export const MARGIN_BASIS_QUERY = 'base';

export function parseMarginBasis(raw: string | null): MarginBasis {
  return raw === 'conciliado' ? 'RECONCILED' : 'ESTIMATED';
}

export function formatMarginBasis(basis: MarginBasis): string | null {
  return basis === 'RECONCILED' ? 'conciliado' : null;
}

/** Selo da base ao lado dos filtros: rótulo, tom e a explicação em uma frase. */
export interface BasisBadge {
  label: string;
  tone: 'secondary' | 'success' | 'warning';
  text: string;
}

export function basisBadge(basis: MarginBasis, reconciliation: MarginReconciliation | null | undefined): BasisBadge {
  if (basis !== 'RECONCILED') {
    return {
      label: RECONCILIATION_LABELS.ESTIMATED,
      tone: 'secondary',
      text: 'Custo = uso registrado × faixas de custo, tarifas e câmbio cadastrados; as faturas dos provedores não entram nesta base.',
    };
  }
  switch (reconciliation?.status) {
    case 'RECONCILED':
      return {
        label: RECONCILIATION_LABELS.RECONCILED,
        tone: 'success',
        text: 'Telefonia, mensagens e IA com o valor das faturas informadas: a diferença para a estimativa foi rateada pelo custo estimado de cada credor e carteira. Os demais custos seguem estimados.',
      };
    case 'PARTIAL':
      return {
        label: RECONCILIATION_LABELS.PARTIAL,
        tone: 'warning',
        text: 'Só parte dos canais com uso no período tem a fatura informada: esses usam o valor da fatura, os demais continuam estimados.',
      };
    default:
      return {
        label: RECONCILIATION_LABELS.ESTIMATED,
        tone: 'secondary',
        text: 'Nenhuma fatura de canal informada no período: os custos continuam estimados.',
      };
  }
}

/** Valor com sinal escrito: "+R$ 3,00", "−R$ 1,20". */
export function signedAmount(value: Money | null | undefined): string {
  const n = num(value);
  return n < 0 ? `−${formatAmount(-n)}` : `+${formatAmount(n)}`;
}

/** Ajuste de uma categoria de canal: estimado, com a fatura e a diferença (o que a tela explica). */
export interface AdjustmentView {
  category: CostCategory;
  label: string;
  estimated: number;
  reconciled: number;
  adjustment: number;
  text: string;
}

/**
 * Categorias de canal com ajuste no recorte. Na base conciliada os custos já incluem o ajuste (estimado = custo −
 * ajuste); na estimada, o conciliado = custo + ajuste.
 */
export function adjustmentViews(line: MarginLine | null | undefined, basis: MarginBasis, reconciliation: MarginReconciliation | null | undefined): AdjustmentView[] {
  if (!line || !reconciliation) {
    return [];
  }
  return CHANNEL_CATEGORIES.flatMap((category) => {
    const adjustment = num(reconciliation.adjustments?.[category]);
    if (adjustment === 0) {
      return [];
    }
    const cost = num(line.costs?.[category]);
    const estimated = basis === 'RECONCILED' ? cost - adjustment : cost;
    const reconciled = estimated + adjustment;
    const label = CATEGORY_LABELS[category];
    return [
      {
        category,
        label,
        estimated,
        reconciled,
        adjustment,
        text: `${label}: estimado ${formatAmount(estimated)}, com a fatura ${formatAmount(reconciled)} (ajuste ${signedAmount(adjustment)})`,
      },
    ];
  });
}

/** Meses com canais usados ainda sem fatura: "out. de 2026: WhatsApp e SMS". */
export function pendingInvoices(reconciliation: MarginReconciliation | null | undefined): string[] {
  return (reconciliation?.months ?? [])
    .filter((m) => m.invoiced.length > 0 && m.pending.length > 0)
    .map((m) => `${monthLabel(m.month)}: ${listText(m.pending.map((i) => CHANNEL_ITEM_LABELS[i]))}`);
}

/** "A", "A e B", "A, B e C". */
export function listText(items: readonly string[]): string {
  if (items.length <= 1) {
    return items[0] ?? '';
  }
  return `${items.slice(0, -1).join(', ')} e ${items[items.length - 1]}`;
}

// ------------------------------------------------------------------ painel compacto e relatório completo

/** Credores na tabela compacta do painel (como os cartões de ranking lado a lado, ux.md §22). */
export const MARGIN_COMPACT_LIMIT = 10;

/**
 * Parâmetros do relatório completo: o mesmo recorte do painel (período, credor, carteira), a base dos custos e a
 * ordem — só ids e códigos, nada de busca nem de dado pessoal (ux.md §16). Valores padrão não vão para a URL.
 */
export function marginReportParams(filter: MarginFilter, basis: MarginBasis, sort: MarginSort): Params {
  const params: Params = {
    ...marginFilterParams(filter),
    [MARGIN_BASIS_QUERY]: formatMarginBasis(basis),
    [MARGIN_QUERY.sort]: formatMarginSort(sort),
  };
  return Object.fromEntries(Object.entries(params).filter(([, v]) => v !== null && v !== undefined));
}

/** Corte da tabela compacta: os primeiros e o resto (linha "Outros"). */
export interface CompactCut<T> {
  visible: T[];
  rest: T[];
}

/**
 * Os `limit` primeiros (lista já ordenada) e o resto. Como nos rankings (ux.md §22), não corta quando sobraria um item
 * só: mostra-se o item em vez de "Outros (1 credor)".
 */
export function compactCut<T>(rows: readonly T[], limit = MARGIN_COMPACT_LIMIT): CompactCut<T> {
  if (rows.length <= limit + 1) {
    return { visible: [...rows], rest: [] };
  }
  return { visible: rows.slice(0, limit), rest: rows.slice(limit) };
}

/** Soma das colunas da tabela compacta (linha "Outros"): recuperado, receita, custo total e margem líquida com a taxa. */
export type MarginSum = Pick<MarginLine, 'recovered' | 'revenue' | 'totalCost' | 'netMargin' | 'netMarginRate'>;

export function sumMarginLines(lines: readonly MarginLine[]): MarginSum {
  const sum = (pick: (l: MarginLine) => Money) => Math.round(lines.reduce((acc, l) => acc + num(pick(l)), 0) * 100) / 100;
  const revenue = sum((l) => l.revenue);
  const netMargin = sum((l) => l.netMargin);
  return {
    recovered: sum((l) => l.recovered),
    revenue,
    totalCost: sum((l) => l.totalCost),
    netMargin,
    // sem receita, sem base para a taxa (como o servidor: nula, nunca zero)
    netMarginRate: revenue > 0 ? netMargin / revenue : null,
  };
}

const WHOLE_PERCENT = new Intl.NumberFormat('pt-BR', { style: 'percent', maximumFractionDigits: 0 });

/**
 * Aviso da tabela compacta, no estilo dos rankings (ux.md §22): "Mostrando 10 de 30 credores, que somam 62% da
 * receita." A participação só aparece com receita total positiva e sem credor de receita negativa (estorno); a
 * contagem fala só do que a lista tem (o escopo da pessoa), nunca de itens ocultos.
 */
export function compactNotice(visible: readonly MarginLine[], all: readonly MarginLine[]): string {
  const base = `Mostrando ${countText(visible.length)} de ${countText(all.length)} credores`;
  const total = all.reduce((acc, l) => acc + num(l.revenue), 0);
  if (total <= 0 || all.some((l) => num(l.revenue) < 0)) {
    return `${base}.`;
  }
  const share = visible.reduce((acc, l) => acc + num(l.revenue), 0) / total;
  return `${base}, que somam ${WHOLE_PERCENT.format(share)} da receita.`;
}
