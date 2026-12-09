import { CancellationReason } from '../../features/debt/data/debt.models';
import { describeStatus } from '../../shared/status/status';
import { CreditorTitleDetail, CreditorTitleSituation, CreditorTitleSituationCode, CreditorTitleSource } from './creditor.models';

const CODES: readonly CreditorTitleSituationCode[] = [
  'IN_COLLECTION', 'IN_AGREEMENT', 'NOT_IN_COLLECTION', 'SUSPENDED_BY_YOU', 'REPORTED_BY_YOU', 'DISPUTED', 'CONFORMITY',
  'LEGAL', 'SUSPENDED_BY_AGENCY', 'SETTLED', 'CANCELLED', 'RETURNED', 'UNAVAILABLE',
];

/**
 * Rótulo curto de cada situação — o mesmo do selo (`describeStatus('creditorTitle', …)`, fonte única) — usado no
 * filtro. O texto completo, com o detalhe, sai de `titleSituationText`.
 */
export const TITLE_SITUATION_LABELS: Record<CreditorTitleSituationCode, string> = Object.fromEntries(
  CODES.map((c) => [c, describeStatus('creditorTitle', c).label]),
) as Record<CreditorTitleSituationCode, string>;

/** Texto completo de cada situação, sem o detalhe variável (motivo do cancelamento, parcelas, o que foi informado). */
const TITLE_SITUATION_TEXTS: Record<CreditorTitleSituationCode, string> = {
  IN_COLLECTION: 'Em cobrança',
  IN_AGREEMENT: 'Em acordo',
  NOT_IN_COLLECTION: 'Sem cobrança em andamento',
  SUSPENDED_BY_YOU: 'Suspenso a seu pedido',
  REPORTED_BY_YOU: 'Suspenso: você informou na carga',
  DISPUTED: 'Suspenso: o devedor contestou',
  CONFORMITY: 'Cobrança suspensa por conformidade',
  LEGAL: 'Encaminhado ao jurídico',
  SUSPENDED_BY_AGENCY: 'Cobrança suspensa pela assessoria',
  SETTLED: 'Quitado',
  CANCELLED: 'Cancelado',
  RETURNED: 'Devolvido a você',
  UNAVAILABLE: 'Indisponível agora',
};

/** Motivo do cancelamento na voz do credor; "Outro" não acrescenta nada (fica só "Cancelado"). */
const CANCELLATION_DETAIL: Partial<Record<CancellationReason, string>> = {
  PRODUCT_RETURN: 'devolução do produto',
  PAID_TO_CREDITOR: 'pago diretamente a você',
  REGISTRATION_ERROR: 'erro de cadastro',
  CREDITOR_AGREEMENT: 'acordo com você',
  DISPUTE_UPHELD: 'contestação procedente',
};

/** Situações que o filtro oferece (o servidor nunca filtra por "Indisponível agora"). */
export const TITLE_SITUATION_FILTERS: readonly CreditorTitleSituationCode[] = CODES.filter((c) => c !== 'UNAVAILABLE');

/** Parcelas pagas do acordo, sem o "Em acordo" (o selo ou o texto completo acrescentam); nulo sem parcelas. */
function agreementProgress(s: CreditorTitleSituation): string | null {
  const total = s.installmentCount ?? 0;
  const paid = s.paidInstallments ?? 0;
  if (!total) {
    return null;
  }
  if (total === 1) {
    return paid > 0 ? 'parcela única paga' : 'parcela única ainda não paga';
  }
  return paid > 0 ? `${paid} de ${total} parcelas pagas` : `nenhuma das ${total} parcelas paga`;
}

/** Situação do título em linguagem do credor, com o detalhe (motivo do cancelamento, parcelas pagas do acordo). */
export function titleSituationText(s: CreditorTitleSituation): string {
  switch (s.code) {
    case 'CANCELLED': {
      const reason = s.cancellationReason ? CANCELLATION_DETAIL[s.cancellationReason as CancellationReason] : undefined;
      return reason ? `Cancelado (${reason})` : 'Cancelado';
    }
    case 'REPORTED_BY_YOU':
      return s.reportedKind === 'CANCELLED'
        ? 'Suspenso: você informou cancelamento na carga'
        : 'Suspenso: você informou pagamento na carga';
    case 'IN_AGREEMENT': {
      const progress = agreementProgress(s);
      return progress ? `Em acordo (${progress})` : 'Em acordo';
    }
    default:
      return TITLE_SITUATION_TEXTS[s.code] ?? 'Indisponível agora';
  }
}

/** Situações cujo texto fixo diz mais que o selo (o selo "Contestado" não diz que a cobrança está suspensa). */
const SAYS_MORE_THAN_CHIP: ReadonlySet<CreditorTitleSituationCode> = new Set<CreditorTitleSituationCode>(['DISPUTED']);

/**
 * Segunda linha da situação na lista, só quando acrescenta algo ao selo: o detalhe variável (motivo do cancelamento,
 * parcelas pagas, o que foi informado na carga) ou o texto fixo que diz mais que o selo. Nulo quando repetiria o selo
 * com outras palavras (ex.: "No jurídico" / "Encaminhado ao jurídico").
 */
export function titleSituationDetail(s: CreditorTitleSituation): string | null {
  if (s.code === 'IN_AGREEMENT') {
    // o selo já diz "Em acordo": a segunda linha traz só as parcelas, com maiúscula como as demais
    const progress = agreementProgress(s);
    return progress ? progress.charAt(0).toUpperCase() + progress.slice(1) : null;
  }
  const text = titleSituationText(s);
  return text !== TITLE_SITUATION_TEXTS[s.code] || SAYS_MORE_THAN_CHIP.has(s.code) ? text : null;
}

const SOURCE_LABELS: Record<CreditorTitleSource, string> = {
  CASES: 'a situação da cobrança',
  AGREEMENTS: 'os acordos',
  PAYMENTS: 'os pagamentos informados',
  MOVEMENTS: 'os pagamentos e estornos',
  DISPUTES: 'as contestações',
};

/** "os acordos e as contestações" (fontes fora do ar nesta resposta). */
export function titleSourcesText(sources: readonly CreditorTitleSource[]): string {
  const names = sources.map((s) => SOURCE_LABELS[s] ?? 'parte dos dados');
  return names.length <= 1 ? (names[0] ?? '') : `${names.slice(0, -1).join(', ')} e ${names.at(-1)}`;
}

/** Situações em que a ficha oferece "Suspender cobrança" (já suspenso a seu pedido, encerrado ou indisponível, não). */
const SUSPENDABLE: readonly CreditorTitleSituationCode[] = [
  'IN_COLLECTION', 'IN_AGREEMENT', 'NOT_IN_COLLECTION', 'DISPUTED', 'CONFORMITY', 'LEGAL', 'SUSPENDED_BY_AGENCY',
];

/**
 * O título admite a suspensão na hora agora (fonte única da ficha e da "Nova instrução"; a permissão é conferida à
 * parte e o servidor decide de novo).
 */
export function suspendableNow(d: Pick<CreditorTitleDetail, 'masked' | 'situation'>): boolean {
  return !d.masked && SUSPENDABLE.includes(d.situation.code);
}
