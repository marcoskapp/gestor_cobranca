import { HttpClient, HttpHeaders, HttpParams, HttpResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';
import { silentErrorContext } from '../../core/http/http-context';
import { PageResponse } from '../../shared/models/page';
import { CREDITOR_API } from './creditor.api';
import { CreditorDownloadResult, CreditorVerifiedDownload } from './creditor-download';
import {
  CreditorOpenRequest,
  CreditorRequestDetail,
  CreditorRequestDocument,
  CreditorRequestItem,
  CreditorRequestLocation,
  CreditorRequestTab,
  CreditorRequestTheme,
  CreditorSuspendRequest,
  CreditorSuspensionTarget,
} from './creditor-requests.models';

/**
 * Pedidos e instruções do credor à assessoria (Portal 3, `/api/creditor/v1/requests`) e a suspensão na hora do título
 * ou do caso (`/titles/{id}/suspension`, com o código do autenticador). O credor vem sempre da sessão; o servidor confere
 * a permissão e o título. Os erros aparecem na própria tela.
 */
@Injectable({ providedIn: 'root' })
export class CreditorRequestsApi {
  private readonly http = inject(HttpClient);
  private readonly downloads = inject(CreditorVerifiedDownload);
  private readonly base = `${CREDITOR_API}/requests`;

  list(tab: CreditorRequestTab, mine: boolean, page: number, size: number): Observable<PageResponse<CreditorRequestItem>> {
    let params = new HttpParams().set('tab', tab).set('page', page).set('size', size);
    if (mine) {
      params = params.set('mine', true);
    }
    return this.http.get<PageResponse<CreditorRequestItem>>(this.base, { params, context: silentErrorContext() });
  }

  get(id: string): Observable<CreditorRequestDetail> {
    return this.http.get<CreditorRequestDetail>(`${this.base}/${encodeURIComponent(id)}`, { context: silentErrorContext() });
  }

  /** Pedido em aberto com o mesmo tema e local (aviso de duplicado); nulo quando não há. */
  similar(theme: CreditorRequestTheme, location: CreditorRequestLocation, titleId: string | null,
          portfolioId: string | null): Observable<CreditorRequestItem | null> {
    let params = new HttpParams().set('theme', theme).set('location', location);
    if (titleId) {
      params = params.set('titleId', titleId);
    }
    if (portfolioId) {
      params = params.set('portfolioId', portfolioId);
    }
    return this.http
      .get<CreditorRequestItem>(`${this.base}/similar`, { params, observe: 'response', context: silentErrorContext() })
      .pipe(map((r: HttpResponse<CreditorRequestItem>) => (r.status === 204 ? null : r.body)));
  }

  /** Instrução com até 5 documentos; a mesma chave em todas as tentativas do mesmo envio. */
  open(request: CreditorOpenRequest, files: readonly File[], idempotencyKey: string): Observable<CreditorRequestDetail> {
    const body = new FormData();
    body.append('request', new Blob([JSON.stringify(request)], { type: 'application/json' }));
    files.forEach((f) => body.append('files', f, f.name));
    return this.http.post<CreditorRequestDetail>(this.base, body,
      { headers: new HttpHeaders({ 'Idempotency-Key': idempotencyKey }), context: silentErrorContext() });
  }

  reply(id: string, text: string, files: readonly File[], idempotencyKey: string): Observable<CreditorRequestDetail> {
    const body = new FormData();
    body.append('message', new Blob([JSON.stringify({ text })], { type: 'application/json' }));
    files.forEach((f) => body.append('files', f, f.name));
    return this.http.post<CreditorRequestDetail>(`${this.base}/${encodeURIComponent(id)}/messages`, body,
      { headers: new HttpHeaders({ 'Idempotency-Key': idempotencyKey }), context: silentErrorContext() });
  }

  /** Suspensão na hora do título ou do devedor na carteira do título (caso), com o código do autenticador. */
  suspend(target: CreditorSuspensionTarget, titleId: string, request: CreditorSuspendRequest,
          idempotencyKey: string): Observable<CreditorRequestDetail> {
    const path = target === 'TITLE' ? 'suspension' : 'case-suspension';
    return this.http.post<CreditorRequestDetail>(`${CREDITOR_API}/titles/${encodeURIComponent(titleId)}/${path}`, request,
      { headers: new HttpHeaders({ 'Idempotency-Key': idempotencyKey }), context: silentErrorContext() });
  }

  /** Documento já verificado, com conferência estrita do código de integridade. */
  download(requestId: string, doc: CreditorRequestDocument): Observable<CreditorDownloadResult> {
    return this.downloads.fetch(
      `${this.base}/${encodeURIComponent(requestId)}/documents/${encodeURIComponent(doc.id)}/content`,
      doc.sha256 ?? '', doc.fileName ?? 'documento');
  }
}
