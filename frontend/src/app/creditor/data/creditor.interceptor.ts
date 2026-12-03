import { HttpErrorResponse, HttpInterceptorFn, HttpRequest } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, switchMap, throwError } from 'rxjs';
import { CREDITOR_API, CREDITOR_PUBLIC } from './creditor.api';
import { CreditorSession } from './creditor-session';
import { creditorBase, isSiteSegment } from './creditor-address';

/**
 * Anexa o token do portal do credor só às chamadas autenticadas de `/api/creditor/v1` (nunca às rotas públicas de
 * autenticação nem a outra API). Token perto do vencimento é renovado antes; 401 tenta renovar uma vez pelo cookie e,
 * sem sessão, volta à entrada do portal do credor com o aviso de sessão encerrada.
 */
export const creditorInterceptor: HttpInterceptorFn = (req, next) => {
  if (!req.url.startsWith(CREDITOR_API + '/') || CREDITOR_PUBLIC.some((p) => req.url.startsWith(p))) {
    return next(req);
  }
  const session = inject(CreditorSession);
  const router = inject(Router);
  const withToken = (r: HttpRequest<unknown>) => {
    const token = session.token();
    return token ? r.clone({ setHeaders: { Authorization: `Bearer ${token}` } }) : r;
  };
  const leave = () => {
    // a entrada no mesmo endereço: o do credor da sessão ou, sem ela, o da barra de endereços
    const segments = router.url.split(/[?#]/)[0]!.split('/');
    const me = session.me();
    const inPortal = segments[1] === 'credor';
    const tenant = me?.tenantSlug ?? (inPortal ? segments[2] : '');
    const site = me ? me.siteSlug : inPortal && isSiteSegment(segments[3]) ? segments[3] : null;
    session.clear('expired');
    if (tenant) {
      void router.navigate([...creditorBase(tenant, site), 'entrar'], { replaceUrl: true });
    }
  };
  const send = () =>
    next(withToken(req)).pipe(
      catchError((error: unknown) => {
        if (!(error instanceof HttpErrorResponse) || error.status !== 401) {
          return throwError(() => error);
        }
        return session.restore().pipe(
          switchMap((outcome) => {
            if (outcome === 'renewed') {
              return next(withToken(req));
            }
            // só encerra quando o servidor recusou a renovação; rede, 5xx e 429 mantêm a sessão local
            if (outcome === 'ended') {
              leave();
            }
            return throwError(() => error);
          }),
        );
      }),
    );
  if (session.token() && session.expiringSoon()) {
    return session.restore().pipe(
      switchMap((outcome) => {
        if (outcome === 'ended') {
          leave();
          return throwError(() => new HttpErrorResponse({ status: 401, statusText: 'Unauthorized', url: req.urlWithParams }));
        }
        return send();
      }),
    );
  }
  return send();
};
