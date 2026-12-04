import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { API_V1 } from '../../../core/config/api';
import { TenantView } from '../../organization/data/organization.models';

/** `PlatformTenantController.ProvisionRequest` */
export interface ProvisionTenantRequest {
  slug: string;
  legalName: string;
  tradeName: string;
  cnpj: string;
  adminName: string;
  adminEmail: string;
}

/** `TenantProvisioning.ProvisionedTenant` */
export interface ProvisionedTenant {
  tenant: TenantView;
  adminUserId: string;
}

/** `TenantProvisioning.AdminInvitation`: o e-mail volta mascarado. */
export interface AdminInvitation {
  tenantId: string;
  adminUserId: string;
  maskedEmail: string;
  expiresAt: string;
}

/** `TenantAdministration.TenantRegistration`: cadastro para edição. */
export interface TenantRegistration {
  tenant: TenantView;
  /** O identificador ainda pode ser trocado (a assessoria não teve uso: ninguém entrou, portal do credor sem configurar). */
  slugEditable: boolean;
}

/** `PlatformTenantController.CorrectionRequest` */
export interface TenantCorrectionRequest {
  version: number;
  slug: string;
  legalName: string;
  tradeName: string;
  cnpj: string;
  reason: string;
}

@Injectable({ providedIn: 'root' })
export class PlatformTenantsApi {
  private readonly http = inject(HttpClient);
  private readonly base = `${API_V1}/platform/tenants`;

  list(): Observable<TenantView[]> {
    return this.http.get<TenantView[]>(this.base);
  }

  provision(request: ProvisionTenantRequest): Observable<ProvisionedTenant> {
    return this.http.post<ProvisionedTenant>(this.base, request);
  }

  /** Cadastro para edição (registra o acesso da plataforma ao cadastro da assessoria). */
  registration(id: string): Observable<TenantRegistration> {
    return this.http.get<TenantRegistration>(`${this.base}/${id}`);
  }

  /** Correção do cadastro: razão social, nome fantasia, CNPJ e, antes do primeiro uso, o identificador. */
  correct(id: string, request: TenantCorrectionRequest): Observable<TenantView> {
    return this.http.put<TenantView>(`${this.base}/${id}`, request);
  }

  suspend(id: string, reason: string): Observable<TenantView> {
    return this.http.post<TenantView>(`${this.base}/${id}/suspend`, { reason });
  }

  reactivate(id: string, reason: string): Observable<TenantView> {
    return this.http.post<TenantView>(`${this.base}/${id}/reactivate`, { reason });
  }

  /** Novo link de ativação do administrador inicial, enquanto a assessoria não tem administrador ativo. */
  resendAdminInvitation(id: string, reason: string): Observable<AdminInvitation> {
    return this.http.post<AdminInvitation>(`${this.base}/${id}/admin-invitation`, { reason });
  }
}
