import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { API_V1 } from '../../../core/config/api';
import { silentErrorContext } from '../../../core/http/http-context';

/** Perfil da pessoa do credor no portal do credor (fixo no servidor — decisão 1396). */
export interface CreditorPortalRoleOption {
  code: string;
  label: string;
}

export type CreditorPortalUserStatus = 'INVITED' | 'ACTIVE' | 'REVOKED';

export interface CreditorPortalUserView {
  id: string;
  name: string;
  email: string;
  role: string;
  roleLabel: string;
  status: CreditorPortalUserStatus;
  invitedAt: string;
  lastLoginAt: string | null;
  revokedAt: string | null;
  locked: boolean;
}

export interface CreditorPortalView {
  creditorId: string;
  enabled: boolean;
  enabledAt: string | null;
  users: CreditorPortalUserView[];
  roles: CreditorPortalRoleOption[];
}

/**
 * Endereço e marca próprios do credor no portal do credor (`/credor/<assessoria>/<slug>`): cores, logotipo e o
 * endereço. Sem configuração, o credor usa só o endereço da assessoria, com a marca neutra.
 */
export interface CreditorPortalSiteView {
  configured: boolean;
  slug: string | null;
  /** Sugestão para o primeiro cadastro: nome do credor + sufixo aleatório curto (editável). */
  suggestedSlug: string;
  primaryColor: string | null;
  accentColor: string | null;
  hasLogo: boolean;
  logoSha256: string | null;
  /** Entrada do credor: `<base>/credor/<assessoria>/<slug>/entrar` (nula sem endereço salvo). */
  address: string | null;
  /** Entrada da assessoria, com a marca neutra: `<base>/credor/<assessoria>/entrar`. */
  neutralAddress: string;
  portalEnabled: boolean;
  /** Há marca do portal do devedor deste credor que você pode copiar. */
  debtorBrandAvailable: boolean;
  minPrimaryContrast: number;
  minAccentContrast: number;
}

export interface CreditorPortalSiteRequest {
  slug: string;
  primaryColor: string | null;
  accentColor: string | null;
}

/** Portal do credor na ficha do credor (`CREDITOR_PORTAL_MANAGE` — ADR 0011). */
@Injectable({ providedIn: 'root' })
export class CreditorPortalApi {
  private readonly http = inject(HttpClient);

  private base(creditorId: string): string {
    return `${API_V1}/creditors/${encodeURIComponent(creditorId)}/portal`;
  }

  status(creditorId: string): Observable<CreditorPortalView> {
    return this.http.get<CreditorPortalView>(this.base(creditorId));
  }

  enable(creditorId: string): Observable<CreditorPortalView> {
    return this.http.post<CreditorPortalView>(`${this.base(creditorId)}/enable`, {});
  }

  disable(creditorId: string): Observable<CreditorPortalView> {
    return this.http.post<CreditorPortalView>(`${this.base(creditorId)}/disable`, {});
  }

  invite(creditorId: string, request: { name: string; email: string; role: string }): Observable<CreditorPortalUserView> {
    return this.http.post<CreditorPortalUserView>(`${this.base(creditorId)}/users`, request);
  }

  resendInvitation(creditorId: string, userId: string): Observable<CreditorPortalUserView> {
    return this.http.post<CreditorPortalUserView>(`${this.base(creditorId)}/users/${encodeURIComponent(userId)}/resend-invitation`, {});
  }

  resetAccess(creditorId: string, userId: string): Observable<CreditorPortalUserView> {
    return this.http.post<CreditorPortalUserView>(`${this.base(creditorId)}/users/${encodeURIComponent(userId)}/reset-access`, {});
  }

  changeRole(creditorId: string, userId: string, role: string): Observable<CreditorPortalUserView> {
    return this.http.put<CreditorPortalUserView>(`${this.base(creditorId)}/users/${encodeURIComponent(userId)}/role`, { role });
  }

  revoke(creditorId: string, userId: string, reason: string): Observable<CreditorPortalUserView> {
    return this.http.post<CreditorPortalUserView>(`${this.base(creditorId)}/users/${encodeURIComponent(userId)}/revoke`, { reason });
  }

  // ------------------------------------------------------------------ endereço e marca do credor (popup)

  site(creditorId: string): Observable<CreditorPortalSiteView> {
    return this.http.get<CreditorPortalSiteView>(`${this.base(creditorId)}/site`, { context: silentErrorContext() });
  }

  saveSite(creditorId: string, request: CreditorPortalSiteRequest): Observable<CreditorPortalSiteView> {
    return this.http.put<CreditorPortalSiteView>(`${this.base(creditorId)}/site`, request, { context: silentErrorContext() });
  }

  /** Prévia do logotipo atual (o `<img>` não manda o token: lido como arquivo e mostrado por endereço local). */
  siteLogo(creditorId: string): Observable<Blob> {
    return this.http.get(`${this.base(creditorId)}/site/logo`, { responseType: 'blob', context: silentErrorContext() });
  }

  uploadSiteLogo(creditorId: string, file: File): Observable<CreditorPortalSiteView> {
    const body = new FormData();
    body.append('file', file);
    return this.http.put<CreditorPortalSiteView>(`${this.base(creditorId)}/site/logo`, body, { context: silentErrorContext() });
  }

  removeSiteLogo(creditorId: string): Observable<CreditorPortalSiteView> {
    return this.http.delete<CreditorPortalSiteView>(`${this.base(creditorId)}/site/logo`, { context: silentErrorContext() });
  }

  /** Copia no servidor as cores e o logotipo do portal do devedor do mesmo credor (arquivo próprio, nunca compartilhado). */
  copyDebtorBrand(creditorId: string): Observable<CreditorPortalSiteView> {
    return this.http.post<CreditorPortalSiteView>(`${this.base(creditorId)}/site/copy-debtor-brand`, {}, { context: silentErrorContext() });
  }
}
