/**
 * Base do CNPJ na área da plataforma (`CompanyRegistryPlatformController`, contrato `CompanyRegistryOperations`):
 * andamento dos meses carregados dos Dados Abertos do CNPJ e pedidos de liberar, voltar ao anterior ou tentar de
 * novo. Só ids, códigos, contagens e instantes: nenhum CNPJ.
 */

export type CompanyRegistryAction = 'RELEASE' | 'ROLLBACK' | 'RETRY';

export type CompanyRegistryMonthStatus =
  | 'DISCOVERED'
  | 'DOWNLOADED'
  | 'STAGED'
  | 'LOADED'
  | 'VALIDATED'
  | 'ACTIVE'
  | 'RETIRED'
  | 'PURGED'
  | 'REJECTED'
  | 'FAILED'
  | 'DISCARDED';

export type CompanyRegistryRequestStatus = 'PENDING' | 'APPLIED' | 'REFUSED';

/** Contagens da carga (estabelecimentos). */
export interface CompanyRegistryCounts {
  read: number;
  rejected: number;
  loaded: number;
  active: number;
  withoutNature: number;
}

export interface CompanyRegistryMonthView {
  id: string;
  /** `yyyy-MM`. */
  referenceMonth: string;
  status: CompanyRegistryMonthStatus | string;
  counts: CompanyRegistryCounts;
  failureStep: string | null;
  failureCode: string | null;
  /** Versão do mês que a pessoa viu: vai no pedido (`expectedUpdatedAt`). */
  updatedAt: string;
  discoveredAt: string | null;
  validatedAt: string | null;
  activatedAt: string | null;
  retiredAt: string | null;
  discardedAt: string | null;
  released: boolean;
  /** Ações que a pessoa pode pedir agora para o mês (a carga confere de novo). */
  actions: (CompanyRegistryAction | string)[];
  /** Limite que impede liberar o mês recusado, se houver. */
  releaseBlocked: string | null;
}

export interface CompanyRegistryRequestView {
  id: string;
  action: CompanyRegistryAction | string;
  snapshotId: string;
  referenceMonth: string | null;
  requestedAt: string;
  expiresAt: string;
  status: CompanyRegistryRequestStatus | string;
  result: string | null;
  appliedAt: string | null;
  requestedByMe: boolean;
}

export interface CompanyRegistryOverview {
  /** A carga está configurada nesta instalação. */
  jobEnabled: boolean;
  /** Janela da carga, horário de Brasília (`HH:mm`). */
  windowStart: string;
  windowEnd: string;
  /** Meses mais recentes, o mais novo primeiro. */
  months: CompanyRegistryMonthView[];
  pending: CompanyRegistryRequestView | null;
  requests: CompanyRegistryRequestView[];
}

export interface CompanyRegistryOperationRequest {
  snapshotId: string;
  action: CompanyRegistryAction;
  expectedUpdatedAt: string;
  justification: string;
  /** Código atual do autenticador (nunca gravado). */
  code: string;
}
