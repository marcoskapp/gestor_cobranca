import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { Observable, catchError, finalize, firstValueFrom, map, of, shareReplay, tap } from 'rxjs';
import { CrossTabCoordinator } from '../../core/auth/cross-tab';
import { publicRequestContext } from '../../core/http/http-context';
import { SessionGrant } from './portal.models';

/** Resultado da retomada: retomada, recusada pelo servidor ou servidor indisponível (rede, 5xx, 429). */
export type RestoreOutcome = 'renewed' | 'ended' | 'unavailable';

/**
 * Trava própria entre abas: o token de renovação do portal gira a cada uso e o anterior apresentado de novo é lido como
 * roubo (sessão revogada) — duas abas recarregadas juntas renovam uma depois da outra, a segunda já com o cookie novo.
 */
const PORTAL_REFRESH_LOCK = 'gc-portal-refresh';

/** Endereço do portal como o servidor o trata (minúsculas, sem espaços): o cookie só vale nesse caminho. */
export function canonicalSlug(slug: string): string {
  return slug.trim().toLowerCase();
}

interface StoredSession {
  slug: string;
  token: string;
  expiresAt: string;
}

/**
 * Sessão do devedor no portal, separada da sessão dos usuários internos (outro token, outra
 * audiência). O token de acesso fica só em memória (regra do projeto: nenhum token em armazenamento do
 * navegador); recarregar a página retoma a sessão pelo cookie `HttpOnly` do portal, que o JavaScript não lê
 * (decisão 1683). Nenhum temporizador renova sozinho: só uma tela aberta pelo devedor retoma ou renova.
 */
@Injectable({ providedIn: 'root' })
export class PortalSession {
  private readonly http = inject(HttpClient);
  private readonly crossTab = inject(CrossTabCoordinator);
  private readonly state = signal<StoredSession | null>(null);
  private restoring: Observable<RestoreOutcome> | null = null;
  /** Portal cuja retomada o servidor acabou de recusar (o cookie foi apagado): não tenta de novo até a próxima entrada. */
  private refusedFor: string | null = null;

  readonly token = computed(() => this.state()?.token ?? null);
  readonly slug = computed(() => this.state()?.slug ?? null);
  readonly expiresAt = computed(() => {
    const value = this.state()?.expiresAt;
    return value ? new Date(value) : null;
  });
  /** Motivo do último encerramento (exibido na tela de entrada). */
  readonly endedReason = signal<'expired' | 'logout' | null>(null);

  /** Há sessão em memória para o portal informado, ainda dentro do prazo do token. */
  activeFor(slug: string): boolean {
    const s = this.state();
    return !!s && s.slug === canonicalSlug(slug) && new Date(s.expiresAt).getTime() > Date.now();
  }

  start(slug: string, grant: SessionGrant): void {
    const session = { slug: canonicalSlug(slug), token: grant.accessToken, expiresAt: grant.expiresAt };
    this.state.set(session);
    this.endedReason.set(null);
    this.refusedFor = null;
  }

  renew(grant: SessionGrant): void {
    const current = this.state();
    if (current) {
      this.start(current.slug, grant);
    }
  }

  clear(reason: 'expired' | 'logout' | null = null): void {
    this.state.set(null);
    this.endedReason.set(reason);
  }

  /**
   * Retoma a sessão pelo cookie do portal (depois de recarregar a página): chamadas simultâneas na aba viram uma só e
   * há exclusão mútua entre abas. Recusa (401/403) → `ended`, lembrada até a próxima entrada (a guarda e a entrada não
   * repetem o pedido); falha passageira (rede, 5xx, 429) → `unavailable`, sem apagar nada.
   */
  restore(slug: string): Observable<RestoreOutcome> {
    const canonical = canonicalSlug(slug);
    if (this.refusedFor === canonical) {
      return of<RestoreOutcome>('ended');
    }
    if (!this.restoring) {
      const url = `/api/portal/v1/sites/${encodeURIComponent(canonical)}/session/refresh`;
      this.restoring = this.crossTab
        .withRefreshLock(() => firstValueFrom(this.http.post<SessionGrant>(url, {}, { context: publicRequestContext() })),
          PORTAL_REFRESH_LOCK)
        .pipe(
          map((grant): RestoreOutcome => {
            if (grant?.accessToken && grant.expiresAt) {
              this.start(canonical, grant);
              return 'renewed';
            }
            return 'ended';
          }),
          catchError((error: unknown) =>
            of<RestoreOutcome>(
              error instanceof HttpErrorResponse && (error.status === 401 || error.status === 403) ? 'ended' : 'unavailable',
            ),
          ),
          tap((outcome) => (this.refusedFor = outcome === 'ended' ? canonical : null)),
          finalize(() => (this.restoring = null)),
          shareReplay({ bufferSize: 1, refCount: false }),
        );
    }
    return this.restoring;
  }

  /** O token vence em menos de um minuto (renovar antes de chamar a API). */
  expiringSoon(now = Date.now()): boolean {
    const expires = this.expiresAt();
    return !!expires && expires.getTime() - now < 60_000;
  }
}
