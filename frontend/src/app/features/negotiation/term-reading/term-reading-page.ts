import { HttpClient, HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { Component, OnInit, inject, signal } from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';
import { Observable, finalize, map } from 'rxjs';
import { API_V1 } from '../../../core/config/api';
import { silentErrorContext } from '../../../core/http/http-context';
import { Icon } from '../../../shared/components/icon/icon';
import { FileDownloadService, fileNameFrom } from '../../../shared/data/file-download';

/** Formato do token do link (32 bytes em base64url). */
const TOKEN = /^[A-Za-z0-9_-]{43}$/;

/**
 * Leitura do termo do acordo pelo link enviado ao devedor (`/termo#<token>`). O token vem no fragmento,
 * que o navegador não envia ao servidor nem no `Referer`; é lido uma vez, sai da barra de endereços e
 * vai no corpo de um POST só quando a pessoa pede o termo (robôs que pré-visualizam links não abrem o
 * arquivo). Qualquer recusa tem a mesma resposta (anti-enumeração): link vencido, trocado ou inexistente.
 */
@Component({
  selector: 'app-term-reading-page',
  imports: [Icon],
  template: `
    <main class="term-reading" id="conteudo">
      <div class="card shadow-sm term-reading__card">
        <div class="card-body">
          <h1 class="h4">Termo do acordo</h1>
          @if (!token) {
            <p class="alert alert-warning d-flex gap-2 align-items-start" role="alert">
              <app-icon name="exclamation-triangle" />
              <span>Abra de novo o link da mensagem que você recebeu. Se ele não funcionar, peça um novo ao atendimento.</span>
            </p>
          } @else {
            <p>Leia o termo completo do acordo antes de confirmar. O termo é baixado em PDF no seu aparelho.</p>
            @if (error(); as e) {
              <p class="alert alert-danger d-flex gap-2 align-items-start" role="alert">
                <app-icon name="exclamation-circle" />
                <span>{{ e }}</span>
              </p>
            }
            @if (downloaded()) {
              <p class="alert alert-success d-flex gap-2 align-items-start" role="status">
                <app-icon name="check-circle" />
                <span>Termo baixado. Depois de ler, responda à mensagem que você recebeu para dizer se aceita o acordo.</span>
              </p>
            }
            @if (!expired()) {
              <button type="button" class="btn btn-primary d-inline-flex align-items-center gap-2" [disabled]="busy()" (click)="open()">
                @if (busy()) {
                  <span class="spinner-border spinner-border-sm" aria-hidden="true"></span>
                } @else {
                  <app-icon name="file-earmark-pdf" />
                }
                {{ downloaded() ? 'Baixar o termo de novo' : 'Abrir o termo' }}
              </button>
            }
          }
          <p class="small text-body-secondary mt-3 mb-0">Não compartilhe este link: ele dá acesso às condições do seu acordo.</p>
        </div>
      </div>
    </main>
  `,
  styles: `
    .term-reading { min-height: 100vh; display: flex; align-items: center; justify-content: center; padding: 16px; }
    .term-reading__card { width: 100%; max-width: 480px; }
  `,
})
export class TermReadingPage implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly files = inject(FileDownloadService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);

  /** Lido do fragmento na criação e mantido só em memória. */
  protected readonly token: string | null = readingToken(this.route.snapshot.fragment);
  protected readonly busy = signal(false);
  protected readonly downloaded = signal(false);
  protected readonly expired = signal(false);
  protected readonly error = signal<string | null>(null);
  /** Arquivo já baixado: baixar de novo não conta outra abertura. */
  private file: { blob: Blob; name: string } | null = null;

  ngOnInit(): void {
    // tira o token da barra de endereços e do histórico do navegador
    if (this.route.snapshot.fragment) {
      void this.router.navigate([], { relativeTo: this.route, fragment: undefined, replaceUrl: true });
    }
  }

  protected open(): void {
    if (this.file) {
      this.files.saveBlob(this.file.blob, this.file.name);
      return;
    }
    if (!this.token || this.busy()) {
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    this.fetch(this.token)
      .pipe(finalize(() => this.busy.set(false)))
      .subscribe({
        next: (file) => {
          this.file = file;
          this.files.saveBlob(file.blob, file.name);
          this.downloaded.set(true);
        },
        error: (e: unknown) => {
          const status = e instanceof HttpErrorResponse ? e.status : -1;
          if (status === 404 || status === 400) {
            this.expired.set(true);
          }
          this.error.set(readingError(status));
        },
      });
  }

  private fetch(token: string): Observable<{ blob: Blob; name: string }> {
    return this.http
      .post(`${API_V1}/term-links/open`, { token }, { observe: 'response', responseType: 'blob', context: silentErrorContext() })
      .pipe(map((response: HttpResponse<Blob>) => ({ blob: response.body ?? new Blob(), name: fileNameFrom(response) ?? 'termo-do-acordo.pdf' })));
  }
}

/** Token do fragmento (`#<token>`), só no formato emitido. */
export function readingToken(fragment: string | null | undefined): string | null {
  const value = (fragment ?? '').trim();
  return TOKEN.test(value) ? value : null;
}

/** Mensagem da recusa, sem dizer o motivo (link vencido, trocado ou inexistente têm a mesma resposta). */
export function readingError(status: number): string {
  if (status === 0) {
    return 'Sem conexão com a internet. Confira sua conexão e tente de novo.';
  }
  if (status === 429 || status === 503) {
    return 'Muitas tentativas seguidas. Aguarde um minuto e tente de novo.';
  }
  if (status === 404 || status === 400) {
    return 'Este link não vale mais. Ele pode ter vencido ou ter sido trocado por um mais novo. Peça um novo link ao atendimento.';
  }
  return 'Não foi possível abrir o termo agora. Tente de novo em instantes.';
}
