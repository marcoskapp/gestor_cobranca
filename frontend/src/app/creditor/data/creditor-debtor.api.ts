import { HttpClient, HttpHeaders, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { silentErrorContext } from '../../core/http/http-context';
import { CREDITOR_API } from './creditor.api';
import { CreditorDebtorAnalysis, CreditorDebtorTimeline, CreditorDebtorTimelineFilter, CreditorDebtorTitlePage } from './creditor.models';

/** Cabeçalho do passe da abertura (nunca na URL). */
export const DEBTOR_VIEW_HEADER = 'X-Debtor-View';

/**
 * Ficha "Devedor" do portal do credor (`/api/creditor/v1/titles/{titleId}/debtor`, ADR 0020), sempre ancorada num
 * título do credor da sessão: o devedor nunca aparece na URL. A abertura conta no limite diário e devolve o passe que as
 * páginas seguintes mandam no cabeçalho {@link DEBTOR_VIEW_HEADER}.
 */
@Injectable({ providedIn: 'root' })
export class CreditorDebtorApi {
  private readonly http = inject(HttpClient);

  private base(titleId: string): string {
    return `${CREDITOR_API}/titles/${encodeURIComponent(titleId)}/debtor`;
  }

  open(titleId: string): Observable<CreditorDebtorAnalysis> {
    return this.http.get<CreditorDebtorAnalysis>(this.base(titleId), { context: silentErrorContext() });
  }

  titles(titleId: string, viewToken: string, cursor: string): Observable<CreditorDebtorTitlePage> {
    return this.http.get<CreditorDebtorTitlePage>(`${this.base(titleId)}/titles`, {
      params: new HttpParams().set('cursor', cursor),
      headers: new HttpHeaders({ [DEBTOR_VIEW_HEADER]: viewToken }),
      context: silentErrorContext(),
    });
  }

  timeline(titleId: string, viewToken: string, filter: CreditorDebtorTimelineFilter, cursor: string | null): Observable<CreditorDebtorTimeline> {
    let params = new HttpParams().set('period', filter.period);
    for (const t of filter.types) {
      params = params.append('types', t);
    }
    if (filter.period === 'CUSTOM' && filter.from) {
      params = params.set('from', filter.from);
    }
    if (filter.period === 'CUSTOM' && filter.to) {
      params = params.set('to', filter.to);
    }
    if (filter.portfolioId) {
      params = params.set('portfolioId', filter.portfolioId);
    }
    if (cursor) {
      params = params.set('cursor', cursor);
    }
    return this.http.get<CreditorDebtorTimeline>(`${this.base(titleId)}/timeline`, {
      params,
      headers: new HttpHeaders({ [DEBTOR_VIEW_HEADER]: viewToken }),
      context: silentErrorContext(),
    });
  }
}
