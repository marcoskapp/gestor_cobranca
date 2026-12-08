import { CompanyRegistryAction, CompanyRegistryMonthView, CompanyRegistryRequestView } from '../data/company-registry.models';

/** Justificativa do pedido: mesmos limites do servidor (`CompanyRegistryOperations.JUSTIFICATION_MIN/MAX`). */
export const JUSTIFICATION_MIN = 20;
export const JUSTIFICATION_MAX = 500;

/** Passo da carga que falhou. */
export const FAILURE_STEP_LABELS: Readonly<Record<string, string>> = {
  download: 'ao baixar os arquivos da Receita',
  staging: 'ao ler os arquivos',
  load: 'ao carregar a base',
  validation: 'na conferência automática',
  activation: 'ao colocar o mês em uso',
};

/** Motivo da recusa ou da falha de um mês (código fechado do servidor; o código nunca aparece na tela). */
export const FAILURE_CODE_LABELS: Readonly<Record<string, string>> = {
  TOO_FEW_ROWS: 'menos estabelecimentos que o esperado em relação ao mês em uso',
  TOO_MANY_ROWS: 'mais estabelecimentos que o esperado em relação ao mês em uso',
  TOO_MANY_REJECTED: 'muitas linhas fora do padrão da Receita',
  ACTIVE_SHARE: 'proporção de estabelecimentos ativos fora do normal',
  WITHOUT_NATURE: 'muitos estabelecimentos sem natureza jurídica',
  NOT_LOADED: 'o mês não chegou a ser carregado',
  SOURCE_UNAVAILABLE: 'site da Receita indisponível',
  SOURCE_REFUSED: 'a Receita recusou o acesso',
  SOURCE_INVALID: 'resposta da Receita fora do padrão',
  SOURCE_CHANGED: 'a Receita trocou os arquivos durante a carga',
  FILE_MISSING: 'faltou arquivo na publicação da Receita',
  FILE_SIZE: 'arquivo com tamanho fora do esperado',
  ARCHIVE_ERROR: 'falha ao guardar a cópia dos arquivos',
  ARCHIVE_MISMATCH: 'a cópia guardada difere do arquivo baixado',
  ZIP_INVALID: 'arquivo compactado com defeito',
  ZIP_LIMIT: 'arquivo compactado acima do limite',
  STAGING_LOST: 'a leitura em andamento se perdeu',
  LOCK_TIMEOUT: 'banco de dados ocupado, tempo de espera esgotado',
  ACTIVE_TABLE_PROTECTED: 'a base em uso estava protegida',
  DATABASE_ERROR: 'erro no banco de dados',
  DEADLINE: 'a janela da carga terminou antes do fim',
  UNEXPECTED: 'erro inesperado',
};

const GENERIC_FAILURE = 'falha técnica (detalhes nos registros da carga)';

/** Motivo amigável de um código de falha ou recusa (desconhecido → texto genérico). */
export function failureLabel(code: string | null | undefined): string {
  return (code && FAILURE_CODE_LABELS[code]) || GENERIC_FAILURE;
}

/** Falha ou recusa do mês em uma frase: "Recusado na conferência automática: …". Nulo se não houver. */
export function monthProblem(m: CompanyRegistryMonthView): string | null {
  if (!m.failureCode && !m.failureStep) {
    return null;
  }
  const step = m.failureStep ? FAILURE_STEP_LABELS[m.failureStep] : null;
  const what = m.status === 'REJECTED' ? 'Recusado' : 'Falhou';
  return `${what}${step ? ' ' + step : ''}: ${failureLabel(m.failureCode)}.`;
}

/** Por que o mês recusado não pode ser liberado (limite duro), ou nulo. */
export function releaseBlockedText(m: CompanyRegistryMonthView): string | null {
  if (!m.releaseBlocked) {
    return null;
  }
  if (m.releaseBlocked === 'TABLE_REUSED') {
    return 'Não pode ser liberado: uma carga posterior já usou o espaço deste mês na base. Só uma nova tentativa resolve.';
  }
  if (m.releaseBlocked === 'NOT_LOADED') {
    return 'Não pode ser liberado: o mês não chegou a ser carregado. Só uma nova tentativa resolve.';
  }
  return `Não pode ser liberado: ${failureLabel(m.releaseBlocked)}, além do limite que nem a plataforma ultrapassa. Só uma nova tentativa resolve.`;
}

/** Ação pedida, para o histórico e o pedido pendente. */
export const ACTION_LABELS: Readonly<Record<string, string>> = {
  RELEASE: 'Liberar o mês recusado',
  ROLLBACK: 'Voltar ao mês anterior',
  RETRY: 'Tentar de novo',
};

export function actionLabel(action: string): string {
  return ACTION_LABELS[action] ?? 'Ação da plataforma';
}

/** Texto do botão de cada ação na linha do mês. */
export const ACTION_BUTTONS: Readonly<Record<CompanyRegistryAction, string>> = {
  RELEASE: 'Liberar',
  ROLLBACK: 'Voltar ao mês anterior',
  RETRY: 'Tentar de novo',
};

/** Ordem dos botões na linha. */
export const ACTION_ORDER: readonly CompanyRegistryAction[] = ['RELEASE', 'RETRY', 'ROLLBACK'];

/** Resultado do pedido depois que a carga o tratou. */
export const RESULT_LABELS: Readonly<Record<string, string>> = {
  RELEASED: 'Mês liberado e em uso',
  ROLLED_BACK: 'Voltou ao mês anterior',
  RETRY_ARMED: 'Nova tentativa preparada',
  EXPIRED: 'Expirou sem ser aplicado (24 horas)',
  STALE: 'O mês mudou antes da aplicação',
  NOT_LATEST: 'O mês não era mais o mais recente',
  TABLE_REUSED: 'A base do mês já foi reaproveitada por outra carga',
  IN_PROGRESS: 'Havia uma carga em andamento',
  NO_PREVIOUS: 'Não havia mês anterior completo para voltar',
  LIMIT_EXCEEDED: 'O mês passa dos limites da liberação',
};

/** Situação do pedido: pendente, ou o resultado amigável (desconhecido → genérico pela situação). */
export function requestOutcome(r: CompanyRegistryRequestView): string | null {
  if (r.status === 'PENDING') {
    return null;
  }
  return (r.result && RESULT_LABELS[r.result]) || (r.status === 'APPLIED' ? 'Aplicado' : 'Não aplicado pela carga');
}

/** Mensagens dos erros do pedido (o restante cai na mensagem padrão). */
export const COMPANY_REGISTRY_ERRORS: Readonly<Record<string, string>> = {
  'company_registry.stale': 'O mês mudou desde que a tela foi aberta. Feche para atualizar a tela e confira de novo.',
  'company_registry.busy': 'Já há um pedido aguardando a carga. Feche para atualizar a tela e acompanhe o pedido.',
  'company_registry.action_unavailable': 'Esta ação não está mais disponível para o mês. Feche e atualize a tela.',
  'company_registry.justification_invalid': `A justificativa precisa ter de ${JUSTIFICATION_MIN} a ${JUSTIFICATION_MAX} caracteres.`,
  'company_registry.job_disabled': 'A carga da base não está configurada nesta instalação; o pedido não seria aplicado. Feche e atualize a tela.',
  'company_registry.request_invalid': 'Pedido incompleto. Feche, atualize a tela e tente de novo.',
  'staff_step_up.invalid': 'Código do autenticador inválido ou já usado. Espere o próximo código; várias tentativas erradas bloqueiam a conta.',
  'staff_step_up.mfa_required': 'Você precisa ativar a verificação em duas etapas no seu perfil antes de pedir esta ação.',
};

const NUMBER = new Intl.NumberFormat('pt-BR');
const PERCENT = new Intl.NumberFormat('pt-BR', { minimumFractionDigits: 1, maximumFractionDigits: 1 });

export function formatCount(value: number): string {
  return NUMBER.format(value);
}

/** Percentual de ativos sobre carregados ("38,4%"), ou nulo sem carregados. */
export function activeShare(m: CompanyRegistryMonthView): string | null {
  if (!m.counts.loaded) {
    return null;
  }
  return `${PERCENT.format((m.counts.active * 100) / m.counts.loaded)}%`;
}

/** "2026-11" → "11/2026". */
export function shortMonth(month: string | null | undefined): string {
  if (!month) {
    return '—';
  }
  const [y, m] = month.split('-');
  return `${m}/${y}`;
}
