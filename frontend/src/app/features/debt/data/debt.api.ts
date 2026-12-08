import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { API_V1 } from '../../../core/config/api';
import { silentErrorContext } from '../../../core/http/http-context';
import { toHttpParams } from '../../../core/http/http-params';
import { PageRequest, PageResponse } from '../../../shared/models/page';
import { FileDownloadService } from '../../../shared/data/file-download';
import {
  AmountAdjustmentContext,
  AmountAdjustmentHistory,
  AmountAdjustmentRequest,
  AmountAdjustmentSettings,
  AmountAdjustmentApproval,
  AmountAdjustmentView,
  AmountDisputeSupport,
  AmountDivergenceView,
  AddContactRequest,
  ContactNoveltySettings,
  ContactView,
  DebtorFilter,
  DebtorName,
  DebtorSummary,
  DebtorView,
  LedgerPage,
  ObligationPartyView,
  OriginContractView,
  PrescriptionView,
  OwnershipView,
  RegisterDebtorRequest,
  RepresentativeRequest,
  RepresentativeView,
  RevealedContact,
  RevealedDocument,
  RevealedRepresentative,
  TitleBalanceView,
  TitleFilter,
  TitleView,
  UpdateContactRequest,
  UpdateDebtorRequest,
  CancellationReason,
} from './debt.models';

/**
 * Devedores. CPF/CNPJ completo nunca vai na URL: a busca exata por documento usa
 * `POST /debtors/lookup` (a URL fica em logs de proxy/ALB e no histórico do navegador).
 */
@Injectable({ providedIn: 'root' })
export class DebtorsApi {
  private readonly http = inject(HttpClient);
  private readonly base = `${API_V1}/debtors`;

  /** Busca por trecho do nome (o filtro `q` não deve receber documento: use {@link lookup}). */
  search(filter: DebtorFilter, page: PageRequest): Observable<PageResponse<DebtorView>> {
    return this.http.get<PageResponse<DebtorView>>(this.base, {
      params: toHttpParams({ ...filter, page: page.page, size: page.size, sort: page.sort }),
    });
  }

  /** Busca exata por documento no corpo da requisição. 404 = não encontrado (tratado pela tela). */
  lookup(document: string): Observable<DebtorView> {
    return this.http.post<DebtorView>(`${this.base}/lookup`, { document }, { context: silentErrorContext() });
  }

  /**
   * Nomes de exibição em lote (`GET /debtors/names`, até 200 ids): só id, nome e situação, para
   * telas operacionais com `CASE_VIEW`, `INBOX_VIEW` ou `DEBTOR_VIEW`; fora do escopo são omitidos.
   */
  names(ids: string[]): Observable<DebtorName[]> {
    return this.http.get<DebtorName[]>(`${this.base}/names`, { params: { ids: ids.join(',') }, context: silentErrorContext() });
  }

  get(id: string): Observable<DebtorView> {
    return this.http.get<DebtorView>(`${this.base}/${id}`);
  }

  /** Como {@link get}, sem aviso de erro: complemento opcional de outras telas (ex.: variáveis do template). */
  profile(id: string): Observable<DebtorView> {
    return this.http.get<DebtorView>(`${this.base}/${id}`, { context: silentErrorContext() });
  }

  summary(id: string): Observable<DebtorSummary> {
    return this.http.get<DebtorSummary>(`${this.base}/${id}/summary`);
  }

  /** Revelação auditada (`SENSITIVE_DATA_VIEWED`). O valor fica só em memória, na tela. */
  revealDocument(id: string): Observable<RevealedDocument> {
    return this.http.get<RevealedDocument>(`${this.base}/${id}/document`);
  }

  register(request: RegisterDebtorRequest): Observable<DebtorView> {
    return this.http.post<DebtorView>(this.base, request);
  }

  update(id: string, request: UpdateDebtorRequest): Observable<DebtorView> {
    return this.http.put<DebtorView>(`${this.base}/${id}`, request);
  }

  /** Janela de novidade dos contatos recebidos em nova carga (selo "Novo"), por assessoria. */
  contactNoveltySettings(): Observable<ContactNoveltySettings> {
    return this.http.get<ContactNoveltySettings>(`${this.base}/contact-novelty-settings`);
  }

  /** Erros de regra voltam para a tela (sem notificação genérica). */
  updateContactNoveltySettings(windowDays: number): Observable<ContactNoveltySettings> {
    return this.http.put<ContactNoveltySettings>(`${this.base}/contact-novelty-settings`, { windowDays }, { context: silentErrorContext() });
  }
}

@Injectable({ providedIn: 'root' })
export class DebtorContactsApi {
  private readonly http = inject(HttpClient);

  private base(debtorId: string): string {
    return `${API_V1}/debtors/${debtorId}/contacts`;
  }

  list(debtorId: string): Observable<ContactView[]> {
    return this.http.get<ContactView[]>(this.base(debtorId));
  }

  /** Revelação auditada (`SENSITIVE_DATA_VIEWED`). */
  reveal(debtorId: string, contactId: string): Observable<RevealedContact> {
    return this.http.get<RevealedContact>(`${this.base(debtorId)}/${contactId}/value`);
  }

  add(debtorId: string, request: AddContactRequest): Observable<ContactView> {
    return this.http.post<ContactView>(this.base(debtorId), request);
  }

  update(debtorId: string, contactId: string, request: UpdateContactRequest): Observable<ContactView> {
    return this.http.put<ContactView>(`${this.base(debtorId)}/${contactId}`, request);
  }

  invalidate(debtorId: string, contactId: string, reason: string): Observable<ContactView> {
    return this.http.post<ContactView>(`${this.base(debtorId)}/${contactId}/invalidate`, { reason });
  }

  validate(debtorId: string, contactId: string): Observable<ContactView> {
    return this.http.post<ContactView>(`${this.base(debtorId)}/${contactId}/validate`, null);
  }
}

/** Representantes da empresa devedora (`CompanyRepresentativeController`, cobrança B2B). */
@Injectable({ providedIn: 'root' })
export class CompanyRepresentativesApi {
  private readonly http = inject(HttpClient);

  private base(debtorId: string): string {
    return `${API_V1}/debtors/${debtorId}/representatives`;
  }

  list(debtorId: string): Observable<RepresentativeView[]> {
    return this.http.get<RepresentativeView[]>(this.base(debtorId));
  }

  /** Revelação auditada do CPF (`SENSITIVE_DATA_VIEWED`). */
  reveal(debtorId: string, representativeId: string): Observable<RevealedRepresentative> {
    return this.http.get<RevealedRepresentative>(`${this.base(debtorId)}/${representativeId}/document`);
  }

  add(debtorId: string, request: RepresentativeRequest): Observable<RepresentativeView> {
    return this.http.post<RepresentativeView>(this.base(debtorId), request);
  }

  update(debtorId: string, representativeId: string, request: RepresentativeRequest): Observable<RepresentativeView> {
    return this.http.put<RepresentativeView>(`${this.base(debtorId)}/${representativeId}`, request);
  }

  end(debtorId: string, representativeId: string, reason: string): Observable<RepresentativeView> {
    return this.http.post<RepresentativeView>(`${this.base(debtorId)}/${representativeId}/end`, { reason });
  }
}

/** Correção manual do valor do título (`TitleAmountAdjustmentController`). */
@Injectable({ providedIn: 'root' })
export class TitleAmountApi {
  private readonly http = inject(HttpClient);
  private readonly files = inject(FileDownloadService);

  /** Contestação citada e o que o credor autorizou nela, conferida no servidor (decisão 1864). */
  disputeSupport(titleId: string, disputeId: string): Observable<AmountDisputeSupport> {
    return this.http.get<AmountDisputeSupport>(`${API_V1}/titles/${titleId}/amount-adjustment-dispute`, { params: { disputeId } });
  }

  context(titleId: string): Observable<AmountAdjustmentContext> {
    return this.http.get<AmountAdjustmentContext>(`${API_V1}/titles/${titleId}/amount-adjustment-context`);
  }

  history(titleId: string): Observable<AmountAdjustmentHistory> {
    return this.http.get<AmountAdjustmentHistory>(`${API_V1}/titles/${titleId}/amount-adjustments`);
  }

  /** Com arquivo: multipart (`adjustment` em JSON + `file`). */
  request(titleId: string, request: AmountAdjustmentRequest, file: File | null): Observable<AmountAdjustmentView> {
    const url = `${API_V1}/titles/${titleId}/amount-adjustments`;
    if (!file) {
      return this.http.post<AmountAdjustmentView>(url, request);
    }
    const body = new FormData();
    body.append('adjustment', new Blob([JSON.stringify(request)], { type: 'application/json' }));
    body.append('file', file, file.name);
    return this.http.post<AmountAdjustmentView>(url, body);
  }

  approve(id: string, note: string | null): Observable<AmountAdjustmentView> {
    return this.http.post<AmountAdjustmentView>(`${API_V1}/title-amount-adjustments/${id}/approve`, { note });
  }

  reject(id: string, note: string): Observable<AmountAdjustmentView> {
    return this.http.post<AmountAdjustmentView>(`${API_V1}/title-amount-adjustments/${id}/reject`, { note });
  }

  cancel(id: string, note: string | null): Observable<AmountAdjustmentView> {
    return this.http.post<AmountAdjustmentView>(`${API_V1}/title-amount-adjustments/${id}/cancel`, { note });
  }

  /** Fila de aprovação (pedidos de outras pessoas); `creditorId` filtra pelo credor. */
  pending(page: PageRequest, filter: { creditorId?: string | null } = {}): Observable<PageResponse<AmountAdjustmentView>> {
    return this.http.get<PageResponse<AmountAdjustmentView>>(`${API_V1}/title-amount-adjustments/pending`, {
      params: toHttpParams({ creditorId: filter.creditorId ?? null, page: page.page, size: page.size }),
    });
  }

  /** Pedido para a tela de aprovação: o pedido e quanto passa do limite de quem corrige. */
  approval(id: string): Observable<AmountAdjustmentApproval> {
    return this.http.get<AmountAdjustmentApproval>(`${API_V1}/title-amount-adjustments/${id}/approval`);
  }

  divergences(page: PageRequest): Observable<PageResponse<AmountDivergenceView>> {
    return this.http.get<PageResponse<AmountDivergenceView>>(`${API_V1}/title-amount-divergences`, { params: toHttpParams({ page: page.page, size: page.size }) });
  }

  resolveDivergence(id: string, decision: 'KEEP_MANUAL' | 'ACCEPT_CREDITOR', note: string): Observable<AmountDivergenceView> {
    return this.http.post<AmountDivergenceView>(`${API_V1}/title-amount-divergences/${id}/resolve`, { decision, note });
  }

  downloadEvidence(adjustment: AmountAdjustmentView): Observable<string> {
    return this.files.download(`${API_V1}/title-amount-adjustments/${adjustment.id}/evidence`, adjustment.evidence?.fileName ?? 'evidencia');
  }

  settings(): Observable<AmountAdjustmentSettings> {
    return this.http.get<AmountAdjustmentSettings>(`${API_V1}/title-amount-adjustments/settings`);
  }

  updateSettings(approvalThreshold: number): Observable<AmountAdjustmentSettings> {
    return this.http.put<AmountAdjustmentSettings>(`${API_V1}/title-amount-adjustments/settings`, { approvalThreshold });
  }

  /** Confirma o aumento proposto no valor que a pessoa revisou (proposta alterada nesse meio-tempo → 409). */
  confirmSettings(proposedThreshold: number): Observable<AmountAdjustmentSettings> {
    return this.http.post<AmountAdjustmentSettings>(`${API_V1}/title-amount-adjustments/settings/confirm`, { proposedThreshold });
  }
}

@Injectable({ providedIn: 'root' })
export class TitlesApi {
  private readonly http = inject(HttpClient);
  private readonly base = `${API_V1}/titles`;

  search(filter: TitleFilter, page: PageRequest): Observable<PageResponse<TitleView>> {
    return this.http.get<PageResponse<TitleView>>(this.base, {
      params: toHttpParams({ ...filter, page: page.page, size: page.size, sort: page.sort }),
    });
  }

  listByDebtor(debtorId: string): Observable<TitleView[]> {
    return this.http.get<TitleView[]>(`${API_V1}/debtors/${debtorId}/titles`);
  }

  get(id: string): Observable<TitleView> {
    return this.http.get<TitleView>(`${this.base}/${id}`);
  }

  balance(id: string): Observable<TitleBalanceView> {
    return this.http.get<TitleBalanceView>(`${this.base}/${id}/balance`);
  }

  ledger(id: string, page: PageRequest): Observable<LedgerPage> {
    return this.http.get<LedgerPage>(`${this.base}/${id}/ledger`, {
      params: toHttpParams({ page: page.page, size: page.size }),
    });
  }

  ownership(id: string): Observable<OwnershipView[]> {
    return this.http.get<OwnershipView[]>(`${this.base}/${id}/ownership`);
  }

  suspend(id: string, reason: string): Observable<TitleView> {
    return this.http.post<TitleView>(`${this.base}/${id}/suspend`, { reason });
  }

  /** Com `releaseReason` (lista fechada) quando o credor suspendeu pelo portal: o credor vê a retomada no pedido. */
  reactivate(id: string, releaseReason: string | null = null): Observable<TitleView> {
    return this.http.post<TitleView>(`${this.base}/${id}/reactivate`, releaseReason ? { releaseReason } : null);
  }

  cancel(id: string, reason: string, reasonCode: CancellationReason | null = null): Observable<TitleView> {
    return this.http.post<TitleView>(`${this.base}/${id}/cancel`, { reasonCode, reason });
  }

  returnToCreditor(titleIds: string[], reason: string): Observable<TitleView[]> {
    return this.http.post<TitleView[]>(`${this.base}/return`, { titleIds, reason });
  }

  transfer(titleIds: string[], targetPortfolioId: string, reason: string): Observable<TitleView[]> {
    return this.http.post<TitleView[]>(`${this.base}/transfer`, { titleIds, targetPortfolioId, reason });
  }
}

/** Contratos de origem (`OriginContractController`) e suas partes, somente leitura nesta tela. */
@Injectable({ providedIn: 'root' })
export class OriginContractsApi {
  private readonly http = inject(HttpClient);
  private readonly base = `${API_V1}/debt/contracts`;

  get(id: string): Observable<OriginContractView> {
    return this.http.get<OriginContractView>(`${this.base}/${id}`);
  }

  parties(id: string): Observable<ObligationPartyView[]> {
    return this.http.get<ObligationPartyView[]>(`${this.base}/${id}/parties`);
  }

  /** Prescrição estimada do título (`PrescriptionController`). */
  prescription(titleId: string): Observable<PrescriptionView> {
    return this.http.get<PrescriptionView>(`${API_V1}/debt/titles/${titleId}/prescription`, { context: silentErrorContext() });
  }
}
