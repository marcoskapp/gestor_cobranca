import { HttpClient, HttpHeaders } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { silentErrorContext } from '../../core/http/http-context';
import { CREDITOR_API } from './creditor.api';
import { CreditorVerifiedDownload } from './creditor-download';
import { CreditorCommercialOutcome, CreditorDisputeDetail, CreditorDisputeDocument, CreditorDisputeItem, CreditorDisputeMessages, CreditorDisputePosition, CreditorMessageDocument, CreditorReturnReportOutcome } from './creditor.models';

/** Desfecho comercial opcional (contestação de produto ou serviço). */
export interface CreditorResponseOutcome {
  commercialOutcome: CreditorCommercialOutcome | null;
  outcomeAmount: number | null;
  returnDueDate: string | null;
}

/** Contestações no portal do credor (`/api/creditor/v1/disputes`). O credor vem sempre da sessão. */
@Injectable({ providedIn: 'root' })
export class CreditorDisputesApi {
  private readonly http = inject(HttpClient);
  private readonly downloads = inject(CreditorVerifiedDownload);
  private readonly base = `${CREDITOR_API}/disputes`;

  list(): Observable<CreditorDisputeItem[]> {
    return this.http.get<CreditorDisputeItem[]>(this.base, { context: silentErrorContext() });
  }

  get(id: string): Observable<CreditorDisputeDetail> {
    return this.http.get<CreditorDisputeDetail>(`${this.base}/${encodeURIComponent(id)}`, { context: silentErrorContext() });
  }

  /** Resposta ao pedido: posição, resumo e até 5 documentos (passam pela verificação de segurança da assessoria). */
  respond(id: string, requestId: string, position: CreditorDisputePosition, note: string, files: readonly File[],
          outcome?: CreditorResponseOutcome): Observable<CreditorDisputeDetail> {
    const body = new FormData();
    body.append('response', new Blob([JSON.stringify({ requestId, position, note, ...outcome })], { type: 'application/json' }));
    files.forEach((f) => body.append('files', f, f.name));
    return this.http.post<CreditorDisputeDetail>(`${this.base}/${encodeURIComponent(id)}/responses`, body,
      { context: silentErrorContext() });
  }

  /**
   * Informa se recebeu o produto devolvido (fase C1). Sem efeito até a assessoria confirmar. A chave de idempotência é
   * a mesma em todas as tentativas do mesmo envio.
   */
  reportReturn(id: string, report: { outcome: CreditorReturnReportOutcome; reportedOn: string | null; note: string | null },
               idempotencyKey: string): Observable<CreditorDisputeDetail> {
    return this.http.post<CreditorDisputeDetail>(`${this.base}/${encodeURIComponent(id)}/return-report`, report,
      { headers: new HttpHeaders({ 'Idempotency-Key': idempotencyKey }), context: silentErrorContext() });
  }

  download(disputeId: string, doc: CreditorDisputeDocument): Observable<{ verified: boolean }> {
    return this.downloads.fetch(`${this.base}/${encodeURIComponent(disputeId)}/documents/${encodeURIComponent(doc.id)}/content`,
      doc.sha256, doc.fileName);
  }

  /** Mensagens da contestação com a assessoria (fase C2). */
  messages(id: string): Observable<CreditorDisputeMessages> {
    return this.http.get<CreditorDisputeMessages>(`${this.base}/${encodeURIComponent(id)}/messages`, { context: silentErrorContext() });
  }

  /**
   * Mensagem à assessoria: texto e até 5 documentos (passam pela verificação de segurança). A chave de idempotência é a
   * mesma em todas as tentativas do mesmo envio.
   */
  sendMessage(id: string, text: string, files: readonly File[], idempotencyKey: string): Observable<CreditorDisputeMessages> {
    const body = new FormData();
    body.append('message', new Blob([JSON.stringify({ text })], { type: 'application/json' }));
    files.forEach((f) => body.append('files', f, f.name));
    return this.http.post<CreditorDisputeMessages>(`${this.base}/${encodeURIComponent(id)}/messages`, body,
      { headers: new HttpHeaders({ 'Idempotency-Key': idempotencyKey }), context: silentErrorContext() });
  }

  /** Documento já verificado de uma mensagem, com conferência estrita do código de integridade. */
  downloadMessageDocument(disputeId: string, doc: CreditorMessageDocument): Observable<{ verified: boolean }> {
    return this.downloads.fetch(
      `${this.base}/${encodeURIComponent(disputeId)}/messages/documents/${encodeURIComponent(doc.id)}/content`,
      doc.sha256 ?? '', doc.fileName ?? 'documento');
  }
}
