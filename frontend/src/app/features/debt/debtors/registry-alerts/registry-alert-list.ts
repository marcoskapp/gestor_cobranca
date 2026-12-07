import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { CellDef } from '../../../../shared/components/data-table/cell-def';
import { DataTable, TableColumn } from '../../../../shared/components/data-table/data-table';
import { Icon } from '../../../../shared/components/icon/icon';
import { PageHeader } from '../../../../shared/components/page-header/page-header';
import { pagedQuery } from '../../../../shared/data/paged-query';
import { AppDatePipe } from '../../../../shared/pipes/date-time.pipe';
import { CompanyQualificationApi, RegistryAlertView, alertGuidance, alertSituationLabel, monthLabel } from '../../data/company-qualification';

/**
 * Alertas da Receita (qualificação do devedor PJ, F2.2b): empresas devedoras em que a base aberta do CNPJ indica
 * situação baixada, inapta, suspensa ou nula, ou recuperação judicial ou falência, para revisão humana. Nada é suspenso
 * automaticamente; a revisão acontece na ficha (registrar o processo, pedir a devolução ou dispensar com motivo). O
 * servidor filtra pelo escopo de credores e registra o acesso. Página na URL (`?pagina=`), preservada ao voltar da ficha.
 */
@Component({
  selector: 'app-registry-alert-list',
  imports: [RouterLink, Icon, AppDatePipe, CellDef, DataTable, PageHeader],
  template: `
    <app-page-header
      title="Alertas da Receita"
      subtitle="Empresas devedoras com situação irregular na base da Receita, para revisão. Nada é suspenso automaticamente."
    />
    <app-data-table
      caption="Empresas com alerta da Receita"
      data-tour="registry-alerts-table"
      [rows]="query.rows()"
      [columns]="columns"
      [loading]="query.loading()"
      [failed]="query.failed()"
      [page]="query.tablePage()"
      (pageChange)="query.setPage($event)"
      (retry)="query.reload()"
      emptyIcon="check-circle"
      emptyMessage="Nenhuma empresa com alerta."
      emptyHint="Os alertas aparecem quando a consulta à Receita indica situação irregular de uma empresa em cobrança."
    >
      <ng-template appCell="debtor" [appCellOf]="query.rows()" let-r>
        <a [routerLink]="['/devedores', r.debtorId]">{{ r.debtorName }}</a>
      </ng-template>
      <ng-template appCell="situation" [appCellOf]="query.rows()" let-r>
        @if (r.branchOnly) {
          <span class="app-status app-status--info"><app-icon class="app-status__icon" name="info-circle" />{{ label(r) }} · filial (matriz ativa)</span>
        } @else {
          <span class="app-status app-status--danger"><app-icon class="app-status__icon" name="exclamation-triangle" />{{ label(r) }}</span>
        }
        <div class="app-muted ra-small">{{ guidance(r, generic) }} Abra a ficha para ver as ações disponíveis para você.</div>
      </ng-template>
      <ng-template appCell="month" [appCellOf]="query.rows()" let-r>{{ month(r.referenceMonth) }}</ng-template>
      <ng-template appCell="opened" [appCellOf]="query.rows()" let-r>{{ r.openedAt | appDate: 'date' }}</ng-template>
      <ng-template appCell="actions" [appCellOf]="query.rows()" let-r>
        <a class="btn btn-sm btn-outline-primary" [routerLink]="['/devedores', r.debtorId]" [attr.aria-label]="'Revisar ' + r.debtorName + ' na ficha'">Revisar na ficha</a>
      </ng-template>
    </app-data-table>
  `,
  styles: `
    .ra-small {
      font-size: var(--app-text-xs);
      margin-top: 2px;
    }
  `,
})
export class RegistryAlertList {
  private readonly api = inject(CompanyQualificationApi);
  protected readonly label = alertSituationLabel;
  protected readonly guidance = alertGuidance;
  protected readonly month = monthLabel;
  /** Na lista, sem as ações de cada pessoa: a ficha mostra o que ela pode fazer. */
  protected readonly generic = { dismiss: false, register: true };
  private readonly filter = signal({});
  protected readonly query = pagedQuery<object, RegistryAlertView>(this.filter, (_f, page) => this.api.alerts(page), { url: true });

  protected readonly columns: TableColumn[] = [
    { key: 'debtor', header: 'Empresa' },
    { key: 'situation', header: 'Situação na Receita' },
    { key: 'month', header: 'Mês da consulta' },
    { key: 'opened', header: 'Alerta desde' },
    { key: 'actions', header: 'Ações', actions: true },
  ];
}
