import { formatAmount } from '../../shared/components/amount/amount';
import { CREDITOR_REQUEST_SITUATION_LABELS, CREDITOR_REQUEST_THEME_LABELS, CreditorRequestSituation, CreditorRequestTheme } from './creditor-requests.models';
import { CreditorDebtorEventType, CreditorDebtorPeriod, CreditorDebtorTimelineItem } from './creditor.models';

/** Tipos da linha do tempo, na ordem dos filtros, com o rótulo e o ícone decorativo de cada um. */
export const DEBTOR_EVENT_TYPES: readonly { type: CreditorDebtorEventType; label: string; icon: string }[] = [
  { type: 'TITLES', label: 'Títulos', icon: 'card-list' },
  { type: 'ATTENDANCE', label: 'Atendimentos', icon: 'headset' },
  { type: 'AGREEMENTS', label: 'Acordos', icon: 'file-earmark-check' },
  { type: 'PAYMENTS', label: 'Pagamentos', icon: 'cash-coin' },
  { type: 'DISPUTES', label: 'Contestações', icon: 'exclamation-circle' },
  { type: 'REQUESTS', label: 'Pedidos', icon: 'send' },
  { type: 'LEGAL', label: 'Jurídico', icon: 'hammer' },
];

export const DEBTOR_PERIODS: readonly { value: CreditorDebtorPeriod; label: string }[] = [
  { value: 'LAST_12_MONTHS', label: 'Últimos 12 meses' },
  { value: 'ALL', label: 'Tudo' },
  { value: 'CUSTOM', label: 'Escolher datas' },
];

/** Partes da linha do tempo que podem ficar fora do ar, como a tela as chama. */
export const DEBTOR_TYPE_LABELS: Record<CreditorDebtorEventType, string> = Object.fromEntries(
  DEBTOR_EVENT_TYPES.map((t) => [t.type, t.label]),
) as Record<CreditorDebtorEventType, string>;

const SUSPENSION_TEXT: Record<string, string> = {
  CREDITOR_IMPORT_PAID: 'suspenso: você informou o pagamento na carga',
  CREDITOR_IMPORT_CANCELLED: 'suspenso: você informou o cancelamento na carga',
  CREDITOR: 'suspenso a seu pedido',
  AGENCY: 'suspenso pela assessoria',
};

const REPORT_TEXT: Record<string, string> = {
  IN_REVIEW: 'em análise pela assessoria',
  CONFIRMED: 'confirmado pela assessoria',
  REJECTED: 'recusado pela assessoria',
  REVERSED: 'estornado',
};

const AGREEMENT_END: Record<string, string> = {
  AGREEMENT_SETTLED: 'Acordo quitado',
  AGREEMENT_BROKEN: 'Acordo quebrado (parcelas em atraso)',
  AGREEMENT_CANCELLED: 'Acordo cancelado',
  AGREEMENT_RENEGOTIATED: 'Acordo renegociado',
};

const LEGAL_TEXT: Record<string, string> = {
  LEGAL_REFERRED: 'encaminhado ao jurídico',
  LEGAL_EXTRAJUDICIAL: 'em cobrança extrajudicial pelo jurídico',
  LEGAL_FILED: 'com ação judicial proposta',
  LEGAL_CLOSED: 'com a atuação do jurídico encerrada',
};

const money = (v: number | null) => formatAmount(v ?? 0);

/** " do título T-60/1" quando o fato aponta para um título com referência (acordo e pagamento não citam o título sozinhos). */
function ofTitle(item: CreditorDebtorTimelineItem): string {
  return item.titleId && item.reference ? ` do título ${item.reference}` : '';
}

function title(item: CreditorDebtorTimelineItem): string {
  if (!item.reference) {
    return 'Título';
  }
  return `Título ${item.reference}`;
}

/**
 * Texto do fato para o credor, sem código interno, canal, hora, operador ou motivo (lista branca do servidor). O
 * título citado vira link na tela (o texto já o nomeia).
 */
export function debtorEventText(item: CreditorDebtorTimelineItem): string {
  switch (item.kind) {
    case 'TITLE_RECEIVED':
      return `${title(item)} recebido para cobrança`;
    case 'TITLE_SUSPENDED':
      return `${title(item)} ${SUSPENSION_TEXT[item.detail ?? ''] ?? 'suspenso'}`;
    case 'TITLE_RELEASED':
      return item.reference ? `Cobrança do título ${item.reference} retomada a seu pedido` : 'Cobrança do título retomada a seu pedido';
    case 'TITLE_SETTLED':
      return `${title(item)} quitado`;
    case 'TITLE_CANCELLED':
      return `${title(item)} cancelado`;
    case 'TITLE_RETURNED':
      return `${title(item)} devolvido a você`;
    case 'ATTENDED':
      return 'Devedor atendido pela assessoria';
    case 'DISPUTE_OPENED':
      return item.reference ? `O devedor contestou a cobrança do título ${item.reference}` : 'O devedor contestou a cobrança';
    case 'DISPUTE_CLOSED':
      return item.reference ? `Contestação do título ${item.reference} encerrada` : 'Contestação encerrada';
    case 'AGREEMENT_FORMALIZED': {
      const n = item.installmentCount ?? 0;
      return `Acordo${ofTitle(item)} fechado: ${money(item.amount)} em ${n} ${n === 1 ? 'parcela' : 'parcelas'}`;
    }
    case 'INSTALLMENT_PAID':
      return `Parcela ${item.installmentNumber ?? '?'} de ${item.installmentCount ?? '?'} do acordo${ofTitle(item)} paga`;
    case 'PAYMENT_RECEIVED':
      return item.detail === 'CREDITOR'
        ? `Pagamento de ${money(item.amount)}${ofTitle(item)} feito a você, confirmado pela assessoria`
        : `Pagamento de ${money(item.amount)}${ofTitle(item)} recebido pela assessoria`;
    case 'PAYMENT_REVERSED':
      return `Pagamento de ${money(item.amount)}${ofTitle(item)} estornado`;
    case 'PAYMENT_REPORTED':
      return `Pagamento de ${money(item.amount)}${ofTitle(item)} informado pelo seu time, ${REPORT_TEXT[item.detail ?? ''] ?? 'em análise pela assessoria'}`;
    case 'REQUEST_OPENED': {
      const theme = CREDITOR_REQUEST_THEME_LABELS[item.theme as CreditorRequestTheme] ?? 'Pedido';
      const who = item.byYou ? 'por você' : 'pelo seu time';
      return `Pedido ${item.protocol ?? ''} enviado ${who}: ${theme}`.replace('  ', ' ');
    }
    default:
      if (AGREEMENT_END[item.kind]) {
        return AGREEMENT_END[item.kind].replace(/^Acordo/, `Acordo${ofTitle(item)}`);
      }
      if (LEGAL_TEXT[item.kind]) {
        return `${title(item)} ${LEGAL_TEXT[item.kind]}`;
      }
      return 'Fato da cobrança';
  }
}

/** Situação do pedido, para a linha de apoio do item. */
export function debtorRequestSituation(item: CreditorDebtorTimelineItem): string | null {
  return item.type === 'REQUESTS' && item.situation
    ? (CREDITOR_REQUEST_SITUATION_LABELS[item.situation as CreditorRequestSituation] ?? null)
    : null;
}

export function debtorEventIcon(type: CreditorDebtorEventType): string {
  return DEBTOR_EVENT_TYPES.find((t) => t.type === type)?.icon ?? 'circle';
}

/**
 * Link de um fato: o texto visível é curto (o texto do fato já nomeia o título, inclusive no acordo e no pagamento);
 * `hidden` completa o nome para o leitor de tela, que pode ouvir o link fora do fato.
 */
export interface DebtorEventLink {
  route: unknown[];
  fragment: string | null;
  label: string;
  hidden: string;
}

/**
 * Link do fato: o pedido, a contestação com pedido ao credor ou o título (no acordo, a seção "Acordos" da ficha do
 * título; no pagamento alocado a um título só, a seção "Pagamentos e estornos" — decisão 2026). A tela abre em nova aba
 * (decisão 2024): a ficha fica onde estava. O texto visível não repete o título em cada parcela; o nome acessível
 * continua único ("Ver o acordo no título T-60/1").
 */
export function debtorEventLink(item: CreditorDebtorTimelineItem, base: readonly string[]): DebtorEventLink | null {
  const ref = item.reference ? ` ${item.reference}` : '';
  if (item.requestId) {
    return { route: [...base, 'pedidos', item.requestId], fragment: null, label: 'Abrir o pedido',
      hidden: item.protocol ? ` ${item.protocol}` : '' };
  }
  if (item.disputeId) {
    return { route: [...base, 'contestacoes', item.disputeId], fragment: null, label: 'Abrir a contestação',
      hidden: ref ? ` do título${ref}` : '' };
  }
  if (!item.titleId) {
    return null;
  }
  const title = [...base, 'titulos', item.titleId];
  if (item.type === 'AGREEMENTS') {
    return { route: title, fragment: 'acordos', label: 'Ver o acordo', hidden: ` no título${ref}` };
  }
  if (item.type === 'PAYMENTS') {
    return { route: title, fragment: 'pagamentos', label: 'Ver os pagamentos', hidden: ref ? ` do título${ref}` : '' };
  }
  return { route: title, fragment: null, label: 'Abrir o título', hidden: ref };
}

/** Mês da linha do tempo; `start` é a posição do primeiro item do mês na lista inteira (track estável e foco). */
export interface DebtorMonthGroup {
  key: string;
  label: string;
  start: number;
  items: CreditorDebtorTimelineItem[];
}

/** Grupos por mês (a lista já vem do mais recente ao mais antigo). */
export function groupByMonth(items: readonly CreditorDebtorTimelineItem[]): DebtorMonthGroup[] {
  const groups: DebtorMonthGroup[] = [];
  items.forEach((item, index) => {
    const key = item.occurredOn.slice(0, 7);
    let group = groups.at(-1);
    if (!group || group.key !== key) {
      group = { key, label: monthLabel(key), start: index, items: [] };
      groups.push(group);
    }
    group.items.push(item);
  });
  return groups;
}

/** Hoje no fuso de operação (America/Sao_Paulo), em `AAAA-MM-DD`: o mesmo "hoje" do servidor. */
export function businessToday(now: Date = new Date()): string {
  return now.toLocaleDateString('sv-SE', { timeZone: 'America/Sao_Paulo' });
}

const MONTHS = ['janeiro', 'fevereiro', 'março', 'abril', 'maio', 'junho', 'julho', 'agosto', 'setembro', 'outubro',
  'novembro', 'dezembro'];

export function monthLabel(key: string): string {
  const [year, month] = key.split('-').map(Number);
  const name = MONTHS[(month ?? 1) - 1] ?? '';
  return `${name.charAt(0).toUpperCase()}${name.slice(1)} de ${year}`;
}
