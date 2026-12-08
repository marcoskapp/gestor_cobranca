import { Component, inject, input } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { debounceTime, map, startWith } from 'rxjs';
import { CellDef } from '../../shared/components/data-table/cell-def';
import { DataTable, TableColumn } from '../../shared/components/data-table/data-table';
import { EntityPicker } from '../../shared/components/entity-picker/entity-picker';
import { FilterBar } from '../../shared/components/filter-bar/filter-bar';
import { Icon } from '../../shared/components/icon/icon';
import { PageHeader } from '../../shared/components/page-header/page-header';
import { activeFilterCount } from '../../shared/data/filter-count';
import { nameMap } from '../../shared/data/name-map';
import { pagedQuery } from '../../shared/data/paged-query';
import { sameValue } from '../../shared/data/same-value';
import { syncFormWithUrl, urlParam } from '../../shared/data/url-state';
import { FORM_FIELD } from '../../shared/forms/field';
import { AppDatePipe } from '../../shared/pipes/date-time.pipe';
import { CreditorLookup, CreditorNames } from '../organization/data/organization.lookups';
import { CreditorRequestsApi } from './creditor-requests.api';
import {
  CREDITOR_REQUEST_SITUATION_LABELS,
  CreditorRequestFilter,
  CreditorRequestQueueItem,
  CreditorRequestSituation,
} from './creditor-requests.models';

const SITUATIONS = Object.keys(CREDITOR_REQUEST_SITUATION_LABELS) as CreditorRequestSituation[];

/**
 * "Mensagens dos credores" (fase C2): as conversas que as pessoas dos credores abriram pelo portal nas contestações, com
 * a situação e o "responder até". Nunca mostra o texto das mensagens (ele fica na contestação, com o acesso registrado).
 * Filtros na URL (`situacao`, `credor`, `minhas`, `vencidas`); "Minhas pendências" já gera esses parâmetros.
 */
@Component({
  selector: 'app-creditor-requests-page',
  imports: [ReactiveFormsModule, RouterLink, AppDatePipe, CellDef, DataTable, EntityPicker, FilterBar, Icon, PageHeader, ...FORM_FIELD],
  template: `
    @if (embedded()) {
      <p class="app-muted">O que os credores escreveram pelo portal nas contestações. Responda na própria contestação.</p>
    } @else {
      <app-page-header title="Mensagens dos credores"
                       subtitle="O que os credores escreveram pelo portal nas contestações. Responda na própria contestação." />
    }
    <app-filter-bar [activeCount]="activeFilters()">
      <form class="app-filters" data-tour="filters" [formGroup]="filters" role="search" aria-label="Filtrar mensagens dos credores">
        <div class="app-filters__wide">
          <app-entity-picker [control]="filters.controls.creditor" [source]="creditorSource" label="Credor" [single]="true" />
        </div>
        <app-field label="Situação">
          <select appInput formControlName="situation">
            <option value="">Todas</option>
            @for (s of situations; track s.value) {
              <option [ngValue]="s.value">{{ s.label }}</option>
            }
          </select>
        </app-field>
        <div class="crp-toggles">
          <div class="form-check form-switch">
            <input class="form-check-input" type="checkbox" role="switch" id="crp-mine" formControlName="mine" />
            <label class="form-check-label" for="crp-mine">Só as minhas contestações</label>
          </div>
          <div class="form-check form-switch">
            <input class="form-check-input" type="checkbox" role="switch" id="crp-overdue" formControlName="overdue" />
            <label class="form-check-label" for="crp-overdue">Resposta vencida</label>
          </div>
        </div>
      </form>
    </app-filter-bar>
    <app-data-table
      caption="Mensagens dos credores"
      [rows]="query.rows()"
      [columns]="columns"
      [loading]="query.loading()"
      [failed]="query.failed()"
      [page]="query.tablePage()"
      (pageChange)="query.setPage($event)"
      (retry)="query.reload()"
      emptyIcon="chat-square-text"
      emptyMessage="Nenhuma mensagem de credor com estes filtros."
      emptyHint="As mensagens chegam quando a pessoa do credor escreve pelo portal numa contestação com pedido ao credor."
    >
      <ng-template appCell="protocol" [appCellOf]="query.rows()" let-r>
        <a [routerLink]="['/cobranca/contestacoes', r.disputeId]" fragment="mensagens-do-credor">Contestação {{ r.protocol }}</a>
      </ng-template>
      <ng-template appCell="creditor" [appCellOf]="query.rows()" let-r>{{ creditors.name(r.creditorId) }}</ng-template>
      <ng-template appCell="arrived" [appCellOf]="query.rows()" let-r>
        {{ r.lastCreditorMessageAt ? (r.lastCreditorMessageAt | appDate) : '—' }}
      </ng-template>
      <ng-template appCell="due" [appCellOf]="query.rows()" let-r>
        @if (r.agencyDueOn) {
          <span [class.crp-late]="r.overdue">{{ r.agencyDueOn | appDate: 'date' }}{{ r.overdue ? ' (vencido)' : '' }}</span>
        } @else {
          —
        }
      </ng-template>
      <ng-template appCell="situation" [appCellOf]="query.rows()" let-r>{{ labels[r.situation] }}</ng-template>
      <ng-template appCell="actions" [appCellOf]="query.rows()" let-r>
        <a class="btn btn-sm btn-outline-primary" [routerLink]="['/cobranca/contestacoes', r.disputeId]" fragment="mensagens-do-credor"
           [attr.aria-label]="'Abrir a contestação ' + r.protocol">
          <app-icon name="chevron-right" /> Abrir
        </a>
      </ng-template>
    </app-data-table>
  `,
  styles: `
    .crp-toggles {
      display: flex;
      flex-wrap: wrap;
      align-items: end;
      gap: var(--app-space-3);
    }
    .crp-late {
      font-weight: var(--app-weight-semibold);
      color: var(--app-danger-fg);
    }
  `,
})
export class CreditorRequestsPage {
  /** Dentro da central "Pedidos dos credores" (a central tem o próprio título). */
  readonly embedded = input(false);
  private readonly api = inject(CreditorRequestsApi);
  protected readonly creditorSource = inject(CreditorLookup);
  protected readonly labels = CREDITOR_REQUEST_SITUATION_LABELS;
  protected readonly situations = SITUATIONS.map((value) => ({ value, label: CREDITOR_REQUEST_SITUATION_LABELS[value] }));

  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly filters = syncFormWithUrl(
    this.fb.group({
      creditor: this.fb.control<string[]>([]),
      situation: this.fb.control<CreditorRequestSituation | ''>(''),
      mine: [false],
      overdue: [false],
    }),
    {
      creditor: urlParam.ids('credor'),
      situation: urlParam.choice('situacao', SITUATIONS),
      mine: urlParam.flag('minhas'),
      overdue: urlParam.flag('vencidas'),
    },
  );
  private readonly filter = toSignal(
    this.filters.valueChanges.pipe(
      startWith(null),
      debounceTime(250),
      map(() => this.current()),
    ),
    { initialValue: this.current(), equal: sameValue },
  );
  protected readonly query = pagedQuery(this.filter, (f, page) => this.api.search(f, page), { url: true });
  protected readonly creditors = nameMap(inject(CreditorNames), () => this.query.rows().map((r: CreditorRequestQueueItem) => r.creditorId));
  protected readonly activeFilters = activeFilterCount(this.filters);

  private current(): CreditorRequestFilter {
    const v = this.filters.getRawValue();
    return { situation: v.situation || null, creditorId: v.creditor[0] ?? null, mine: v.mine, overdue: v.overdue };
  }

  protected readonly columns: TableColumn[] = [
    { key: 'protocol', header: 'Contestação' },
    { key: 'creditor', header: 'Credor' },
    { key: 'arrived', header: 'Última mensagem do credor' },
    { key: 'due', header: 'Responder até' },
    { key: 'situation', header: 'Situação' },
    { key: 'actions', header: 'Ações', actions: true },
  ];
}
