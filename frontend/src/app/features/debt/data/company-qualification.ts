import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { API_V1 } from '../../../core/config/api';
import { silentErrorContext } from '../../../core/http/http-context';
import { PageRequest, PageResponse } from '../../../shared/models/page';

/**
 * Situação da empresa devedora (qualificação do devedor PJ — docs/negocio/qualificacao-devedor-pj.md): a pessoa
 * consulta as fontes públicas no próprio navegador e registra fonte (lista fechada), data, resultado e uma observação
 * curta (F1); a situação cadastral também vem da base aberta do CNPJ da Receita, sob demanda ou pela verificação mensal
 * automática (F2.2). O resumo é calculado pelo servidor por regra fixa (§4) e nunca entra no score.
 */
export type VerificationKind = 'REGISTRATION_STATUS' | 'ADDRESS' | 'PHONE' | 'COMMERCIAL_PRESENCE' | 'REPUTATION';

export type VerificationSource =
  | 'RECEITA_FEDERAL'
  | 'COMMERCIAL_REGISTRY'
  | 'GOOGLE_BUSINESS_PROFILE'
  | 'COMPANY_WEBSITE'
  | 'COMPANY_SOCIAL_PAGE'
  | 'RECLAME_AQUI';

export type VerificationResult =
  | 'ACTIVE'
  | 'CLOSED'
  | 'UNFIT'
  | 'SUSPENDED'
  | 'NULL_REGISTRATION'
  | 'MATCHES'
  | 'DIVERGES'
  | 'NOT_FOUND'
  | 'FOUND'
  | 'PERMANENTLY_CLOSED'
  | 'RECORDED';

export type QualificationStatus = 'ALERT' | 'VERIFIED' | 'PARTIAL' | 'NOT_VERIFIED';

export type QualificationReason =
  | 'REGISTRATION_CLOSED'
  | 'REGISTRATION_UNFIT'
  | 'REGISTRATION_SUSPENDED'
  | 'REGISTRATION_NULL'
  | 'INSOLVENCY_ACTIVE'
  | 'PERMANENTLY_CLOSED'
  | 'ADDRESS_MATCHES'
  | 'PHONE_MATCHES'
  | 'REGISTRATION_ACTIVE'
  | 'REGISTRATION_DIVERGENT';

export type VerificationOrigin = 'MANUAL' | 'AUTOMATIC';

export type CompanySpecialStatus = 'JUDICIAL_RECOVERY' | 'BANKRUPTCY' | 'LIQUIDATION' | 'INTERVENTION' | 'OTHER';

/** O que a Receita disse numa verificação automática. Pessoa natural (MEI) traz só situação, data e natureza. */
export interface RegistryDetails {
  /** Mês da base (`AAAA-MM`). */
  referenceMonth: string;
  statusDate: string | null;
  specialStatus: CompanySpecialStatus | null;
  specialStatusDate: string | null;
  legalNature: number | null;
  naturalPerson: boolean;
  openedOn: string | null;
  mainCnae: number | null;
  /** A base voltou ao mês anterior: esta verificação não conta no resumo. */
  discarded: boolean;
}

export type CompanyQualificationLegalBasis = 'CREDIT_PROTECTION' | 'LEGITIMATE_INTEREST';

/** `VerificationView` */
export interface VerificationView {
  id: string;
  kind: VerificationKind;
  source: VerificationSource;
  result: VerificationResult;
  /** Data da consulta à fonte (`LocalDate`). */
  verifiedOn: string;
  /** Mais de 180 dias: a verificação venceu. */
  stale: boolean;
  /** Nula para quem não tem `DEBTOR_VIEW`. */
  note: string | null;
  reputationScore: number | null;
  complaintCount: number | null;
  recordedAt: string;
  origin: VerificationOrigin;
  /** Só na automática. */
  registry: RegistryDetails | null;
}

export interface QualificationCheck {
  kind: VerificationKind;
  /** Nulo: nunca verificado. */
  latest: VerificationView | null;
}

/** `CompanyQualificationView` */
export interface CompanyQualificationView {
  debtorId: string;
  /** `false` para pessoa física: a ficha não mostra o bloco. */
  company: boolean;
  /** Base legal registrada pela assessoria; sem ela, ninguém registra verificação nova. */
  enabled: boolean;
  canRecord: boolean;
  /** Mesmo critério do marcador de insolvência (`DEBTOR_MANAGE` com escopo total). */
  canRegisterInsolvency: boolean;
  insolvencyActive: boolean;
  summary: {
    status: QualificationStatus;
    reasons: QualificationReason[];
    stale: boolean;
    /** A situação manual que vale difere da Receita do mês: as duas aparecem. */
    divergent: boolean;
    /** MEI ou empresário individual (pela Receita): só a situação cadastral conta. */
    naturalPerson: boolean;
  };
  /** Pode consultar a base da Receita agora (permissão, base legal e base disponível). */
  canCheckRegistry: boolean;
  /** Mês da base da Receita em uso (`AAAA-MM`), nulo sem base. */
  registryMonth: string | null;
  /** A verificação automática do mês em uso, se já houve. */
  registryCheck: VerificationView | null;
  /** Alertas da Receita abertos (pendência prioritária). */
  alerts: RegistryAlertView[];
  /** Pode dispensar (`DEBTOR_MANAGE` com todos os credores do devedor). */
  canDismissAlerts: boolean;
  /** Os 5 tipos, na ordem de exibição (pessoa natural: só a situação cadastral). */
  checks: QualificationCheck[];
  /** Mais recente primeiro, até 50. */
  history: VerificationView[];
}

export type RegistryAlertKind = 'REGISTRATION' | 'INSOLVENCY';

/** Alerta da Receita (pendência prioritária para revisão humana; nada é suspenso automaticamente). */
export interface RegistryAlertView {
  id: string;
  debtorId: string;
  /** Razão social (só na lista). */
  debtorName: string | null;
  kind: RegistryAlertKind;
  /** Situação cadastral (CLOSED, UNFIT, SUSPENDED, NULL_REGISTRATION) ou especial (JUDICIAL_RECOVERY, BANKRUPTCY). */
  situation: string;
  situationDate: string | null;
  /** Filial com a matriz ativa: só conferência, sem sugerir devolução. */
  branchOnly: boolean;
  /** Mês da base (`AAAA-MM`). */
  referenceMonth: string;
  openedAt: string;
}

export const ALERT_NOTE_MAX = 280;

/** Situação do CNPJ (masculino: "o CNPJ baixado"). */
const CNPJ_SITUATION: Readonly<Record<string, string>> = { CLOSED: 'baixado', UNFIT: 'inapto', SUSPENDED: 'suspenso', NULL_REGISTRATION: 'nulo' };

/** Texto do alerta para a pessoa, sem códigos, com a data da situação quando a Receita informa. */
export function alertSituationLabel(a: Pick<RegistryAlertView, 'kind' | 'situation' | 'situationDate'>): string {
  const base =
    a.kind === 'INSOLVENCY'
      ? a.situation === 'BANKRUPTCY'
        ? 'Falência na Receita'
        : 'Recuperação judicial na Receita'
      : `CNPJ ${CNPJ_SITUATION[a.situation] ?? 'irregular'} na Receita`;
  if (!a.situationDate) {
    return base;
  }
  const [y, m, d] = a.situationDate.split('-');
  return `${base} desde ${d}/${m}/${y}`;
}

/** O que a pessoa pode fazer: só as ações a que ela tem acesso aparecem no texto. */
export interface AlertCapabilities {
  dismiss: boolean;
  register: boolean;
}

/** O que fazer com o alerta, conforme o que a pessoa pode fazer. */
export function alertGuidance(a: Pick<RegistryAlertView, 'kind' | 'branchOnly'>, can: AlertCapabilities): string {
  const orDismiss = can.dismiss ? ' ou dispense com o motivo' : '';
  const whoDismisses = can.dismiss ? '' : ' A dispensa é feita por quem gerencia devedores com acesso a todos os credores.';
  if (a.kind === 'INSOLVENCY') {
    return can.register
      ? `Confira o processo e registre a recuperação judicial ou falência (a cobrança da empresa fica suspensa)${orDismiss}.${whoDismisses}`
      : `Confira o processo; o registro da recuperação judicial ou falência é feito por quem gerencia devedores.${whoDismisses}`;
  }
  if (a.branchOnly) {
    return `Esta unidade é filial e a matriz está ativa: confira antes de qualquer ação.${can.dismiss ? ' Se não houver problema, dispense com o motivo.' : whoDismisses}`;
  }
  return `Revise: peça ao credor a devolução dos títulos (o alerta se encerra quando não houver título em cobrança)${orDismiss}.${whoDismisses}`;
}

export type RegistryCheckOutcome = 'FOUND' | 'ALREADY_VERIFIED' | 'NOT_FOUND';

export interface RegistryCheckView {
  outcome: RegistryCheckOutcome;
  /** Mês da base consultada (`AAAA-MM`). */
  referenceMonth: string;
  verification: VerificationView | null;
}

export interface RecordVerificationRequest {
  kind: VerificationKind;
  source: VerificationSource;
  result: VerificationResult;
  verifiedOn: string;
  note: string | null;
  reputationScore: number | null;
  complaintCount: number | null;
}

export interface CompanyQualificationSettings {
  enabled: boolean;
  legalBasis: CompanyQualificationLegalBasis | null;
  legalBasisReference: string | null;
  registeredAt: string | null;
}

export interface CompanyQualificationLegalBasisRequest {
  legalBasis: CompanyQualificationLegalBasis;
  /** Até 500; obrigatória para legítimo interesse (referência da avaliação). */
  reference: string | null;
}

/** Validade de uma verificação (dias): mais antiga não pode ser registrada e, registrada, vence. */
export const VERIFICATION_VALIDITY_DAYS = 180;
export const VERIFICATION_NOTE_MAX = 280;
export const LEGAL_BASIS_REFERENCE_MAX = 500;

/** Combinações aceitas pelo servidor (fora delas, 422 `company_qualification.invalid_combination`). */
const PUBLIC_PROFILE_SOURCES: readonly VerificationSource[] = ['RECEITA_FEDERAL', 'GOOGLE_BUSINESS_PROFILE', 'COMPANY_WEBSITE', 'COMPANY_SOCIAL_PAGE'];
export const VERIFICATION_COMBINATIONS: Readonly<Record<VerificationKind, { sources: readonly VerificationSource[]; results: readonly VerificationResult[] }>> = {
  REGISTRATION_STATUS: { sources: ['RECEITA_FEDERAL', 'COMMERCIAL_REGISTRY'], results: ['ACTIVE', 'CLOSED', 'UNFIT', 'SUSPENDED', 'NULL_REGISTRATION'] },
  ADDRESS: { sources: PUBLIC_PROFILE_SOURCES, results: ['MATCHES', 'DIVERGES', 'NOT_FOUND'] },
  PHONE: { sources: PUBLIC_PROFILE_SOURCES, results: ['MATCHES', 'DIVERGES', 'NOT_FOUND'] },
  COMMERCIAL_PRESENCE: { sources: ['GOOGLE_BUSINESS_PROFILE', 'COMPANY_WEBSITE', 'COMPANY_SOCIAL_PAGE'], results: ['FOUND', 'PERMANENTLY_CLOSED', 'NOT_FOUND'] },
  REPUTATION: { sources: ['RECLAME_AQUI'], results: ['RECORDED', 'NOT_FOUND'] },
};

export const VERIFICATION_KINDS: readonly VerificationKind[] = ['REGISTRATION_STATUS', 'ADDRESS', 'PHONE', 'COMMERCIAL_PRESENCE', 'REPUTATION'];

export const VERIFICATION_KIND_LABELS: Record<VerificationKind, string> = {
  REGISTRATION_STATUS: 'Situação cadastral',
  ADDRESS: 'Endereço',
  PHONE: 'Telefone comercial',
  COMMERCIAL_PRESENCE: 'Presença comercial',
  REPUTATION: 'Reputação',
};

export const VERIFICATION_SOURCE_LABELS: Record<VerificationSource, string> = {
  RECEITA_FEDERAL: 'Receita Federal (comprovante do CNPJ)',
  COMMERCIAL_REGISTRY: 'Junta comercial',
  GOOGLE_BUSINESS_PROFILE: 'Perfil da Empresa no Google',
  COMPANY_WEBSITE: 'Site da empresa',
  COMPANY_SOCIAL_PAGE: 'Página da empresa em rede social',
  RECLAME_AQUI: 'Reclame Aqui',
};

export const VERIFICATION_RESULT_LABELS: Record<VerificationResult, string> = {
  ACTIVE: 'Ativa',
  CLOSED: 'Baixada',
  UNFIT: 'Inapta',
  SUSPENDED: 'Suspensa',
  NULL_REGISTRATION: 'Nula',
  MATCHES: 'Confere',
  DIVERGES: 'Diverge',
  NOT_FOUND: 'Não encontrado',
  FOUND: 'Encontrada',
  PERMANENTLY_CLOSED: 'Fechada permanentemente',
  RECORDED: 'Registrada',
};

export type Tone = 'success' | 'warning' | 'danger' | 'info' | 'neutral';

/** Divergência e "não encontrado" não são alerta (empresa pequena pode não ter presença na internet, §4). */
export const VERIFICATION_RESULT_TONES: Record<VerificationResult, Tone> = {
  ACTIVE: 'success',
  CLOSED: 'danger',
  UNFIT: 'danger',
  SUSPENDED: 'danger',
  NULL_REGISTRATION: 'danger',
  MATCHES: 'success',
  DIVERGES: 'neutral',
  NOT_FOUND: 'neutral',
  FOUND: 'success',
  PERMANENTLY_CLOSED: 'danger',
  RECORDED: 'neutral',
};

export const QUALIFICATION_STATUS: Record<QualificationStatus, { label: string; tone: Tone; icon: string }> = {
  ALERT: { label: 'Com alerta', tone: 'danger', icon: 'exclamation-triangle' },
  VERIFIED: { label: 'Verificada', tone: 'success', icon: 'check-circle' },
  PARTIAL: { label: 'Verificação parcial', tone: 'info', icon: 'info-circle' },
  NOT_VERIFIED: { label: 'Não verificada', tone: 'neutral', icon: 'dash-circle' },
};

export const QUALIFICATION_REASON_LABELS: Record<QualificationReason, string> = {
  REGISTRATION_CLOSED: 'CNPJ baixado',
  REGISTRATION_UNFIT: 'CNPJ inapto',
  REGISTRATION_SUSPENDED: 'CNPJ suspenso',
  REGISTRATION_NULL: 'CNPJ nulo',
  INSOLVENCY_ACTIVE: 'Recuperação judicial ou falência registrada',
  PERMANENTLY_CLOSED: 'Fechada permanentemente',
  ADDRESS_MATCHES: 'Endereço confere',
  PHONE_MATCHES: 'Telefone confere',
  REGISTRATION_ACTIVE: 'CNPJ ativo',
  REGISTRATION_DIVERGENT: 'Registro manual diferente da Receita',
};

export const SPECIAL_STATUS_LABELS: Record<CompanySpecialStatus, string> = {
  JUDICIAL_RECOVERY: 'Recuperação judicial',
  BANKRUPTCY: 'Falência',
  LIQUIDATION: 'Em liquidação',
  INTERVENTION: 'Intervenção',
  OTHER: 'Outra situação especial',
};

/** "novembro de 2026" a partir de `AAAA-MM`. */
export function monthLabel(month: string): string {
  const [y, m] = month.split('-').map(Number);
  return new Date(y, m - 1, 1).toLocaleDateString('pt-BR', { month: 'long', year: 'numeric' });
}

/** Naturezas jurídicas mais comuns entre devedores PJ (tabela da Receita); as demais aparecem pelo código. */
export const LEGAL_NATURE_LABELS: Readonly<Record<number, string>> = {
  2011: 'Empresa pública',
  2038: 'Sociedade de economia mista',
  2046: 'Sociedade anônima aberta',
  2054: 'Sociedade anônima fechada',
  2062: 'Sociedade limitada',
  2135: 'Empresário individual',
  2143: 'Cooperativa',
  2232: 'Sociedade simples pura',
  2240: 'Sociedade simples limitada',
  2305: 'Empresa individual de responsabilidade limitada',
  2313: 'Empresa individual de responsabilidade limitada (simples)',
  3069: 'Fundação privada',
  3999: 'Associação privada',
};

/** Natureza jurídica no formato da Receita ("206-2"). */
export function legalNatureText(code: number | null): string | null {
  if (code === null) {
    return null;
  }
  const s = String(code).padStart(4, '0');
  return `${s.slice(0, 3)}-${s.slice(3)}`;
}

/** CNAE no formato "4711-3/02". */
export function cnaeText(code: number | null): string | null {
  if (code === null) {
    return null;
  }
  const s = String(code).padStart(7, '0');
  return `${s.slice(0, 4)}-${s.slice(4, 5)}/${s.slice(5)}`;
}

export const COMPANY_QUALIFICATION_LEGAL_BASIS_LABELS: Record<CompanyQualificationLegalBasis, string> = {
  CREDIT_PROTECTION: 'Proteção do crédito (LGPD, art. 7º, X)',
  LEGITIMATE_INTEREST: 'Legítimo interesse (LGPD, art. 7º, IX)',
};

export const COMPANY_QUALIFICATION_ERROR_LABELS: Record<string, string> = {
  'company_qualification.not_company': 'A verificação vale só para empresa (pessoa jurídica).',
  'company_qualification.disabled': 'A assessoria ainda não habilitou a verificação de empresas.',
  'company_qualification.debtor_anonymized': 'Os dados deste devedor foram eliminados: não há o que verificar.',
  'company_qualification.invalid_combination': 'Essa fonte ou esse resultado não vale para o tipo escolhido. Revise os campos.',
  'company_qualification.reputation_required': 'Informe a nota (0 a 10) e o número de reclamações.',
  'company_qualification.verified_on_invalid': 'A data da consulta precisa estar entre os últimos 180 dias e hoje.',
  'company_qualification.fields_required': 'Preencha o tipo, a fonte, o resultado e a data da consulta.',
  'company_qualification.reputation_score_invalid': 'Informe a nota de 0 a 10 com até uma casa decimal (ex.: 7,5).',
  'company_qualification.complaint_count_invalid': 'Informe o número de reclamações: um número inteiro, zero ou mais.',
  'company_qualification.reputation_not_applicable': 'Nota e número de reclamações valem só para a reputação registrada.',
  'company_qualification.note_too_long': 'A observação pode ter até 280 caracteres.',
  'company_qualification.legal_basis_invalid': 'Escolha proteção do crédito ou legítimo interesse.',
  'company_qualification.legal_basis_reference_required': 'Informe a referência da avaliação de legítimo interesse.',
  'company_qualification.legal_basis_reference_too_long': 'A referência pode ter até 500 caracteres.',
  'company_qualification.daily_limit': 'Limite de 20 verificações desta empresa em 24 horas atingido. Tente de novo amanhã.',
  'company_qualification.natural_person': 'Empresário individual ou MEI: registre só a situação cadastral.',
  'company_qualification.registry_unavailable': 'A base da Receita ainda não está disponível. Tente mais tarde.',
  'company_qualification.registry_check_limit': 'Limite de consultas à Receita atingido. Tente de novo mais tarde.',
  'company_registry_alert.note_required': 'Informe o motivo da dispensa.',
  'company_registry_alert.note_too_long': 'O motivo pode ter até 280 caracteres.',
  'company_registry_alert.closed': 'Este alerta já foi encerrado. Atualize a página.',
};

/** Data `yyyy-MM-dd` de `days` dias antes de `today` (mesmo formato). */
export function daysBefore(today: string, days: number): string {
  const [y, m, d] = today.split('-').map(Number);
  const date = new Date(y, m - 1, d - days);
  const p = (n: number) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${p(date.getMonth() + 1)}-${p(date.getDate())}`;
}

/** "Nota 7,5 · 12 reclamações" (reputação registrada); nulo quando não há o que mostrar. */
export function reputationText(v: Pick<VerificationView, 'result' | 'reputationScore' | 'complaintCount'>): string | null {
  if (v.result !== 'RECORDED' || v.reputationScore === null || v.complaintCount === null) {
    return null;
  }
  const score = v.reputationScore.toLocaleString('pt-BR', { minimumFractionDigits: 1, maximumFractionDigits: 1 });
  const count = v.complaintCount.toLocaleString('pt-BR');
  return `Nota ${score} · ${count} ${v.complaintCount === 1 ? 'reclamação' : 'reclamações'}`;
}

@Injectable({ providedIn: 'root' })
export class CompanyQualificationApi {
  private readonly http = inject(HttpClient);

  /** Silenciosa: o bloco mostra o próprio estado de erro com "Tentar novamente". */
  ofDebtor(debtorId: string): Observable<CompanyQualificationView> {
    return this.http.get<CompanyQualificationView>(`${API_V1}/debtors/${debtorId}/company-qualification`, { context: silentErrorContext() });
  }

  record(debtorId: string, request: RecordVerificationRequest): Observable<VerificationView> {
    return this.http.post<VerificationView>(`${API_V1}/debtors/${debtorId}/company-qualification/verifications`, request, {
      context: silentErrorContext(),
    });
  }

  /** Consulta a situação na base da Receita (o documento é o do devedor, no servidor). */
  checkRegistry(debtorId: string): Observable<RegistryCheckView> {
    return this.http.post<RegistryCheckView>(`${API_V1}/debtors/${debtorId}/company-qualification/registry-check`, null, {
      context: silentErrorContext(),
    });
  }

  /** Alertas da Receita abertos no escopo (lista da pendência prioritária). */
  alerts(page: PageRequest): Observable<PageResponse<RegistryAlertView>> {
    return this.http.get<PageResponse<RegistryAlertView>>(`${API_V1}/company-registry-alerts`, {
      params: { page: page.page, size: page.size },
    });
  }

  dismissAlert(alertId: string, note: string): Observable<RegistryAlertView> {
    return this.http.post<RegistryAlertView>(`${API_V1}/company-registry-alerts/${alertId}/dismiss`, { note }, {
      context: silentErrorContext(),
    });
  }

  settings(): Observable<CompanyQualificationSettings> {
    return this.http.get<CompanyQualificationSettings>(`${API_V1}/company-qualification/settings`, { context: silentErrorContext() });
  }

  registerLegalBasis(request: CompanyQualificationLegalBasisRequest): Observable<CompanyQualificationSettings> {
    return this.http.put<CompanyQualificationSettings>(`${API_V1}/company-qualification/settings/legal-basis`, request, {
      context: silentErrorContext(),
    });
  }

  removeLegalBasis(): Observable<CompanyQualificationSettings> {
    return this.http.delete<CompanyQualificationSettings>(`${API_V1}/company-qualification/settings/legal-basis`, { context: silentErrorContext() });
  }
}
