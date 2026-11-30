import { HttpErrorResponse, HttpInterceptorFn, HttpResponse } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, filter, switchMap, throwError } from 'rxjs';
import { SessionGrant } from './portal.models';
import { PORTAL_API } from './portal.api';
import { PortalSession } from './portal-session';

const ME = `${PORTAL_API}/me`;
const REFRESH = `${ME}/session/refresh`;

/**
 * Anexa o token do portal somente às chamadas do devedor (`/api/portal/v1/me`). Token perto do
 * vencimento é renovado antes (a sessão no servidor continua valendo); 401 tenta uma vez a retomada pelo cookie
 * (decisão 1683) e repete a chamada; recusada, encerra a sessão local e volta à entrada com o aviso de sessão expirada.
 */
export const portalInterceptor: HttpInterceptorFn = (req, next) => {
  if (!req.url.startsWith(ME)) {
    return next(req);
  }
  const session = inject(PortalSession);
  const router = inject(Router);
  const token = session.token();
  const withToken = (value: string | null) => (value ? req.clone({ setHeaders: { Authorization: `Bearer ${value}` } }) : req);
  /** Volta à entrada: `expired` só quando o servidor recusou também a retomada pelo cookie. */
  const leave = (slug: string | null, reason: 'expired' | null) => {
    session.clear(reason);
    if (slug) {
      void router.navigate(['/portal', slug]);
    }
  };
  const send = (value: string | null) => next(withToken(value))
    .pipe(catchError((error: unknown) => {
      if (!(error instanceof HttpErrorResponse && error.status === 401)) {
        return throwError(() => error);
      }
      const slug = session.slug();
      if (!slug) {
        return throwError(() => error);
      }
      // token de acesso vencido (parado mais de 10 min) com a sessão ainda válida no servidor: retoma pelo cookie e
      // repete uma vez — dizer "sessão expirada" sem isso deixaria a sessão retomável por quem recarregar (decisão 1683)
      return session.restore(slug).pipe(
        switchMap((outcome) => {
          if (outcome === 'renewed') {
            return next(withToken(session.token())).pipe(catchError((again: unknown) => {
              if (again instanceof HttpErrorResponse && again.status === 401) {
                leave(slug, 'expired');
              }
              return throwError(() => again);
            }));
          }
          // recusada: a sessão acabou no servidor; indisponível: a entrada tenta retomar de novo
          leave(slug, outcome === 'ended' ? 'expired' : null);
          return throwError(() => error);
        }),
      );
    }));
  if (token && req.url !== REFRESH && session.expiringSoon()) {
    return next(req.clone({ url: REFRESH, method: 'POST', body: {}, setHeaders: { Authorization: `Bearer ${token}` } }))
      .pipe(
        filter((event): event is HttpResponse<SessionGrant> => event instanceof HttpResponse),
        switchMap((response) => {
          const grant = response.body;
          if (grant?.accessToken && grant.expiresAt && grant.sessionId) {
            session.renew(grant);
          }
          return send(session.token());
        }),
        catchError(() => send(token)),
      );
  }
  return send(token);
};
