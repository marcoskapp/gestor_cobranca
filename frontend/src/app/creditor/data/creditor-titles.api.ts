import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { silentErrorContext } from '../../core/http/http-context';
import { CREDITOR_API } from './creditor.api';
import {
  CreditorDebtorName,
  CreditorPortfolioOption,
  CreditorTitleDetail,
  CreditorTitleSearchRequest,
  CreditorTitleSearchResult,
} from './creditor.models';

/**
 * Consulta de títulos no portal do credor (`/api/creditor/v1/titles`). O termo da busca vai sempre no corpo (nunca na
 * URL: pode ser um CPF/CNPJ usado como número no credor — SEG-20261205-67). O credor vem sempre da sessão.
 */
@Injectable({ providedIn: 'root' })
export class CreditorTitlesApi {
  private readonly http = inject(HttpClient);
  private readonly base = `${CREDITOR_API}/titles`;

  search(request: CreditorTitleSearchRequest): Observable<CreditorTitleSearchResult> {
    return this.http.post<CreditorTitleSearchResult>(`${this.base}/search`, request, { context: silentErrorContext() });
  }

  portfolios(): Observable<CreditorPortfolioOption[]> {
    return this.http.get<CreditorPortfolioOption[]>(`${this.base}/portfolios`, { context: silentErrorContext() });
  }

  get(titleId: string): Observable<CreditorTitleDetail> {
    return this.http.get<CreditorTitleDetail>(`${this.base}/${encodeURIComponent(titleId)}`, { context: silentErrorContext() });
  }

  /** "Mostrar nome": conta na cota diária da pessoa e fica registrado; o nome nunca é guardado pela tela. */
  debtorName(titleId: string): Observable<CreditorDebtorName> {
    return this.http.post<CreditorDebtorName>(`${this.base}/${encodeURIComponent(titleId)}/debtor-name`, null,
      { context: silentErrorContext() });
  }
}
