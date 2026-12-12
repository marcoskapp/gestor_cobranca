import { HttpClient, HttpHeaders, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { API_V1 } from '../../core/config/api';
import { silentErrorContext } from '../../core/http/http-context';
import { FileDownloadService } from '../../shared/data/file-download';
import { PageRequest, PageResponse } from '../../shared/models/page';
import { CreditorRequestFilter, CreditorRequestQueueItem, DeskConversation, DeskDocument } from './creditor-requests.models';

const BASE = `${API_V1}/creditor-requests`;

/** Mensagens do credor na assessoria (fase C2). Permissão e escopo conferidos no servidor; a tela só esconde. */
@Injectable({ providedIn: 'root' })
export class CreditorRequestsApi {
  private readonly http = inject(HttpClient);
  private readonly files = inject(FileDownloadService);

  /** Conversa da contestação (vazia se o credor ainda não escreveu); a abertura fica registrada no log de acesso. */
  ofDispute(disputeId: string): Observable<DeskConversation> {
    // a falha aparece no próprio bloco (a ficha da contestação continua)
    return this.http.get<DeskConversation>(`${BASE}/disputes/${encodeURIComponent(disputeId)}`, { context: silentErrorContext() });
  }

  /**
   * Resposta ao credor com até 5 documentos (decisão 1893 revista); a mesma chave em todas as tentativas do mesmo envio.
   * O erro aparece no próprio bloco (com o texto e os arquivos mantidos).
   */
  reply(requestId: string, text: string, files: readonly File[], idempotencyKey: string): Observable<DeskConversation> {
    const body = new FormData();
    body.append('message', new Blob([JSON.stringify({ text })], { type: 'application/json' }));
    files.forEach((f) => body.append('files', f, f.name));
    return this.http.post<DeskConversation>(`${BASE}/${encodeURIComponent(requestId)}/replies`, body,
      { headers: new HttpHeaders({ 'Idempotency-Key': idempotencyKey }), context: silentErrorContext() });
  }

  /** O erro aparece no próprio bloco. */
  attach(requestId: string, documentId: string): Observable<DeskConversation> {
    return this.http.post<DeskConversation>(
      `${BASE}/${encodeURIComponent(requestId)}/documents/${encodeURIComponent(documentId)}/attach`, null,
      { context: silentErrorContext() });
  }

  download(requestId: string, doc: DeskDocument): Observable<string> {
    return this.files.download(`${BASE}/${encodeURIComponent(requestId)}/documents/${encodeURIComponent(doc.id)}/content`,
      doc.fileName ?? 'documento');
  }

  search(filter: CreditorRequestFilter, page: PageRequest): Observable<PageResponse<CreditorRequestQueueItem>> {
    let params = new HttpParams().set('page', page.page).set('size', page.size);
    if (filter.situation) {
      params = params.set('situation', filter.situation);
    }
    if (filter.creditorId) {
      params = params.set('creditorId', filter.creditorId);
    }
    if (filter.mine) {
      params = params.set('mine', true);
    }
    if (filter.overdue) {
      params = params.set('overdue', true);
    }
    return this.http.get<PageResponse<CreditorRequestQueueItem>>(BASE, { params });
  }
}
