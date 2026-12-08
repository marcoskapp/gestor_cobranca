import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, catchError, map, of } from 'rxjs';
import { API_V1 } from '../../core/config/api';
import { silentErrorContext } from '../../core/http/http-context';
import { FileDownloadService } from '../../shared/data/file-download';
import { PageRequest, PageResponse } from '../../shared/models/page';
import { DeskDocument } from './creditor-requests.models';
import { InstructionFilter, InstructionRow, InstructionTheme, InstructionView } from './creditor-instructions.models';

const BASE = `${API_V1}/creditor-requests/instructions`;

/**
 * Instruções do credor na assessoria (Portal 3): a central e a ficha com as ações. Quem vê e age em cada tema é decidido
 * no servidor (roteamento por tema e local); a abertura da ficha fica registrada no log de acesso.
 */
@Injectable({ providedIn: 'root' })
export class CreditorInstructionsApi {
  private readonly http = inject(HttpClient);
  private readonly files = inject(FileDownloadService);

  search(filter: InstructionFilter, page: PageRequest): Observable<PageResponse<InstructionRow>> {
    let params = new HttpParams().set('page', page.page).set('size', page.size);
    for (const [key, value] of [['theme', filter.theme], ['location', filter.location], ['situation', filter.situation],
      ['creditorId', filter.creditorId]] as const) {
      if (value) {
        params = params.set(key, value);
      }
    }
    if (filter.mine) {
      params = params.set('mine', true);
    }
    if (filter.overdue) {
      params = params.set('overdue', true);
    }
    return this.http.get<PageResponse<InstructionRow>>(BASE, { params });
  }

  get(id: string): Observable<InstructionView> {
    return this.http.get<InstructionView>(`${BASE}/${encodeURIComponent(id)}`, { context: silentErrorContext() });
  }

  take(id: string): Observable<InstructionView> {
    return this.post(id, 'take', null);
  }

  acknowledge(id: string): Observable<InstructionView> {
    return this.post(id, 'acknowledge', null);
  }

  complete(id: string, effectReference: string | null, answer: string | null): Observable<InstructionView> {
    return this.post(id, 'complete', { effectReference, answer });
  }

  decline(id: string, reason: string): Observable<InstructionView> {
    return this.post(id, 'decline', { reason });
  }

  /**
   * Reclassificação. `null` (204) quando quem reclassificou deixou de ver o pedido (o novo tema é de outra área): a tela
   * volta à central.
   */
  reclassify(id: string, theme: InstructionTheme): Observable<InstructionView | null> {
    return this.http.post<InstructionView | null>(`${BASE}/${encodeURIComponent(id)}/reclassify`, { theme },
      { context: silentErrorContext() });
  }

  /**
   * A pessoa abre a ficha deste pedido? (link "Ver o pedido" no caso e no título). Sem registro de abertura; erro ou
   * fora do que ela vê → `false` (o link some, nunca "acesso negado").
   */
  openable(id: string): Observable<boolean> {
    return this.http.get<{ openable: boolean }>(`${BASE}/${encodeURIComponent(id)}/openable`, { context: silentErrorContext() })
      .pipe(map((r) => !!r?.openable), catchError(() => of(false)));
  }

  /** Mensagem ao credor; com `question`, a assessoria aguarda a resposta dele. */
  reply(id: string, text: string, question: boolean): Observable<InstructionView> {
    return this.post(id, 'replies', { text, question });
  }

  download(requestId: string, doc: DeskDocument): Observable<string> {
    return this.files.download(`${BASE}/${encodeURIComponent(requestId)}/documents/${encodeURIComponent(doc.id)}/content`,
      doc.fileName ?? 'documento');
  }

  /** O erro aparece na própria ficha. */
  private post(id: string, action: string, body: unknown): Observable<InstructionView> {
    return this.http.post<InstructionView>(`${BASE}/${encodeURIComponent(id)}/${action}`, body, { context: silentErrorContext() });
  }
}
