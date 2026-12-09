import { Component, computed, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { CellDef } from '../../shared/components/data-table/cell-def';
import { DataTable, TableColumn } from '../../shared/components/data-table/data-table';
import { PageHeader } from '../../shared/components/page-header/page-header';
import { RelatedRecords } from '../../shared/components/related-records/related-records';
import { StatusChip } from '../../shared/components/status-chip/status-chip';
import { nameMap } from '../../shared/data/name-map';
import { valueOr } from '../../shared/data/resource-value';
import { CreditorNames } from '../organization/data/organization.lookups';
import { PortalAdminApi } from './data/portal-admin.api';
import { Icon } from '../../shared/components/icon/icon';

/** Portais de autonegociação por credor (`PORTAL_MANAGE`). */
@Component({
  selector: 'app-portal-config-list',
  imports: [Icon, RouterLink, DataTable, CellDef, PageHeader, StatusChip],
  template: `
    <app-page-header title="Portal de autonegociação" subtitle="Endereço, marca, carteiras e segurança do portal de cada credor.">
      <a class="btn btn-primary" routerLink="novo"><app-icon name="plus-lg" /> Configurar portal</a>
    </app-page-header>
    <app-data-table
      caption="Portais configurados"
      [rows]="rows()"
      [columns]="columns"
      [loading]="list.isLoading()"
      [failed]="list.status() === 'error'"
      (retry)="list.reload()"
      emptyIcon="shop-window"
      emptyMessage="Nenhum portal configurado."
      emptyHint="Configure o portal de um credor para que os devedores negociem sozinhos."
    >
      <ng-template appCell="displayName" [appCellOf]="rows()" let-r>
        <a [routerLink]="r.id">{{ r.displayName }}</a>
        <div class="app-muted">
          @if (canOpenCreditor()) {
            <a [routerLink]="['/organizacao/credores', r.creditorId]">{{ creditors.name(r.creditorId) }}</a>
          } @else {
            {{ creditors.name(r.creditorId) }}
          }
        </div>
      </ng-template>
      <ng-template appCell="slug" [appCellOf]="rows()" let-r><code>/portal/{{ r.slug }}</code></ng-template>
      <ng-template appCell="portfolios" [appCellOf]="rows()" let-r>{{ r.portfolioIds.length }}</ng-template>
      <ng-template appCell="enabled" [appCellOf]="rows()" let-r><app-status-chip domain="active" [status]="r.enabled" /></ng-template>
    </app-data-table>
  `,
})
export class PortalConfigList {
  private readonly api = inject(PortalAdminApi);
  private readonly auth = inject(AuthService);
  /** Ficha do credor: mesmas permissões da rota (destino `creditor`, conferido contra as rotas). */
  protected readonly canOpenCreditor = computed(() => RelatedRecords.canOpen('creditor', (p) => this.auth.hasPermission(p)));
  protected readonly list = rxResource({ stream: () => this.api.list() });
  protected readonly rows = valueOr(this.list, []);
  protected readonly creditors = nameMap(inject(CreditorNames), () => this.rows().map((r) => r.creditorId));
  protected readonly columns: TableColumn[] = [
    { key: 'displayName', header: 'Portal' },
    { key: 'slug', header: 'Endereço' },
    { key: 'portfolios', header: 'Carteiras habilitadas', align: 'end' },
    { key: 'enabled', header: 'Situação' },
  ];
  protected readonly total = computed(() => this.rows().length);
}
