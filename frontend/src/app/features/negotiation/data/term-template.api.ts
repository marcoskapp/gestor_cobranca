import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { API_V1 } from '../../../core/config/api';
import { silentErrorContext } from '../../../core/http/http-context';
import { toHttpParams } from '../../../core/http/http-params';
import { FileDownloadService } from '../../../shared/data/file-download';
import {
  CreditorTermTemplateSummary,
  PublishTermTemplateRequest,
  TermTemplateContent,
  TermTemplateView,
  TermVariableView,
} from './term-template.models';

/**
 * Modelo do termo de acordo por credor: rascunho, prévia com dados fictícios, publicação com revisão jurídica e
 * quatro olhos, aposentadoria. As alterações usam contexto silencioso: a tela traduz a recusa
 * (`termTemplateError`) e a mostra junto do campo ou do diálogo.
 */
@Injectable({ providedIn: 'root' })
export class TermTemplatesApi {
  private readonly http = inject(HttpClient);
  private readonly files = inject(FileDownloadService);
  private readonly base = `${API_V1}/negotiation/term-templates`;

  summary(): Observable<CreditorTermTemplateSummary[]> {
    return this.http.get<CreditorTermTemplateSummary[]>(`${this.base}/summary`);
  }

  variables(): Observable<TermVariableView[]> {
    return this.http.get<TermVariableView[]>(`${this.base}/variables`);
  }

  /** Versões do credor, da mais recente para a mais antiga. */
  versions(creditorId: string): Observable<TermTemplateView[]> {
    return this.http.get<TermTemplateView[]>(this.base, { params: toHttpParams({ creditorId }) });
  }

  create(creditorId: string, content: TermTemplateContent): Observable<TermTemplateView> {
    return this.http.post<TermTemplateView>(this.base, { creditorId, content }, { context: silentErrorContext() });
  }

  update(id: string, content: TermTemplateContent): Observable<TermTemplateView> {
    return this.http.put<TermTemplateView>(`${this.base}/${id}`, content, { context: silentErrorContext() });
  }

  discard(id: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/${id}`, { context: silentErrorContext() });
  }

  newVersion(id: string): Observable<TermTemplateView> {
    return this.http.post<TermTemplateView>(`${this.base}/${id}/versions`, null, { context: silentErrorContext() });
  }

  publish(id: string, request: PublishTermTemplateRequest): Observable<TermTemplateView> {
    return this.http.post<TermTemplateView>(`${this.base}/${id}/publish`, request, { context: silentErrorContext() });
  }

  retire(id: string, effectiveTo: string): Observable<TermTemplateView> {
    return this.http.post<TermTemplateView>(`${this.base}/${id}/retire`, { effectiveTo }, { context: silentErrorContext() });
  }

  /** Prévia da versão em PDF, com dados fictícios. */
  preview(id: string, version: number): Observable<string> {
    return this.files.download(`${this.base}/${id}/preview`, `previa-modelo-termo-v${version}.pdf`);
  }

  /** Prévia do padrão da plataforma em PDF, com dados fictícios. */
  previewPlatformDefault(creditorId: string): Observable<string> {
    return this.files.download(`${this.base}/platform-default/preview?creditorId=${encodeURIComponent(creditorId)}`, 'previa-modelo-termo-padrao.pdf');
  }
}
