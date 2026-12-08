import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { API_V1 } from '../../../core/config/api';
import { silentErrorContext } from '../../../core/http/http-context';
import { CompanyRegistryOperationRequest, CompanyRegistryOverview, CompanyRegistryRequestView } from './company-registry.models';

/** Base do CNPJ na área da plataforma (`CompanyRegistryPlatformController`). */
@Injectable({ providedIn: 'root' })
export class CompanyRegistryApi {
  private readonly http = inject(HttpClient);
  private readonly base = `${API_V1}/platform/company-registry`;

  overview(): Observable<CompanyRegistryOverview> {
    return this.http.get<CompanyRegistryOverview>(this.base);
  }

  /** Pede a operação; a carga aplica e confere tudo de novo. Erros tratados no diálogo. */
  request(body: CompanyRegistryOperationRequest): Observable<CompanyRegistryRequestView> {
    return this.http.post<CompanyRegistryRequestView>(`${this.base}/requests`, body, { context: silentErrorContext() });
  }
}
