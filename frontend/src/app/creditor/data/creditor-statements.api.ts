import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { silentErrorContext } from '../../core/http/http-context';
import { CREDITOR_API } from './creditor.api';
import { PageRequest } from '../../shared/models/page';
import { CreditorDownloadResult, CreditorVerifiedDownload } from './creditor-download';
import {
  CreditorMovementKind,
  CreditorMovementPage,
  CreditorOpenPeriod,
  CreditorStatementDetail,
  CreditorStatementFile,
  CreditorStatementItem,
} from './creditor.models';

/** Prestação de contas no portal do credor (`/api/creditor/v1/statements`). O credor vem sempre da sessão. */
@Injectable({ providedIn: 'root' })
export class CreditorStatementsApi {
  private readonly http = inject(HttpClient);
  private readonly downloads = inject(CreditorVerifiedDownload);
  private readonly base = `${CREDITOR_API}/statements`;

  list(): Observable<CreditorStatementItem[]> {
    return this.http.get<CreditorStatementItem[]>(this.base, { context: silentErrorContext() });
  }

  openPeriod(): Observable<CreditorOpenPeriod> {
    return this.http.get<CreditorOpenPeriod>(`${this.base}/open-period`, { context: silentErrorContext() });
  }

  get(id: string): Observable<CreditorStatementDetail> {
    return this.http.get<CreditorStatementDetail>(`${this.base}/${encodeURIComponent(id)}`, { context: silentErrorContext() });
  }

  /** Aceite com o código do autenticador e os SHA-256 dos arquivos que a pessoa viu (se mudaram, o servidor recusa). */
  acknowledge(id: string, code: string, note: string | null, fileSha256: readonly string[]): Observable<CreditorStatementDetail> {
    return this.http.post<CreditorStatementDetail>(`${this.base}/${encodeURIComponent(id)}/acknowledge`,
      { code, note, fileSha256 }, { context: silentErrorContext() });
  }

  contest(id: string, reason: string): Observable<CreditorStatementDetail> {
    return this.http.post<CreditorStatementDetail>(`${this.base}/${encodeURIComponent(id)}/contest`, { reason },
      { context: silentErrorContext() });
  }

  /** Baixa (o servidor registra o download) e confere o SHA-256 do conteúdo; só salva se conferir. */
  download(statementId: string, file: CreditorStatementFile): Observable<{ verified: boolean }> {
    return this.downloads.fetch(`${this.base}/${encodeURIComponent(statementId)}/files/${encodeURIComponent(file.id)}/content`,
      file.sha256, file.fileName);
  }

  /**
   * O que entrou no demonstrativo, por movimento × título (página do servidor; `kind` filtra pelo tipo). Com `focus`, o
   * servidor devolve a página que contém esse movimento (e `focusId`); id de fora do demonstrativo é ignorado.
   */
  movements(id: string, kind: CreditorMovementKind | null, page: PageRequest, focus: string | null = null): Observable<CreditorMovementPage> {
    let params = new HttpParams().set('page', page.page).set('size', page.size);
    if (kind) {
      params = params.set('kind', kind);
    }
    if (focus) {
      params = params.set('focus', focus);
    }
    return this.http.get<CreditorMovementPage>(`${this.base}/${encodeURIComponent(id)}/movements`,
      { params, context: silentErrorContext() });
  }

  /**
   * Arquivo de baixas do período (`from`/`to` em `AAAA-MM-DD`), gerado na hora: só salva se o SHA-256 do conteúdo
   * conferir com o cabeçalho `X-Content-SHA256` (obrigatório).
   */
  reconciliationFile(from: string, to: string): Observable<CreditorDownloadResult> {
    return this.downloads.fetchGenerated(`${CREDITOR_API}/reconciliation-file`, `conciliacao-${from}-a-${to}.csv`,
      new HttpParams().set('from', from).set('to', to));
  }
}
