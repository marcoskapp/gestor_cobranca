import { Component, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { debounceTime, map, startWith } from 'rxjs';
import { CellDef } from '../../shared/components/data-table/cell-def';
import { DataTable, TableColumn } from '../../shared/components/data-table/data-table';
import { EntityPicker } from '../../shared/components/entity-picker/entity-picker';
import { FilterBar } from '../../shared/components/filter-bar/filter-bar';
import { Icon } from '../../shared/components/icon/icon';
import { StatusChip } from '../../shared/components/status-chip/status-chip';
import { activeFilterCount } from '../../shared/data/filter-count';
import { nameMap } from '../../shared/data/name-map';
import { pagedQuery } from '../../shared/data/paged-query';
import { sameValue } from '../../shared/data/same-value';
import { syncFormWithUrl, urlParam } from '../../shared/data/url-state';
import { FORM_FIELD } from '../../shared/forms/field';
import { AppDatePipe } from '../../shared/pipes/date-time.pipe';
import { CreditorLookup, CreditorNames } from '../organization/data/organization.lookups';
import { CreditorInstructionsApi } from './creditor-instructions.api';
import {
  INSTRUCTION_LOCATION_LABELS,
  INSTRUCTION_SITUATION_FILTER_LABELS,
  INSTRUCTION_THEME_LABELS,
  InstructionFilter,
  InstructionLocation,
  InstructionRow,
  InstructionSituationFilter,
  InstructionTheme,
} from './creditor-instructions.models';

const THEMES = Object.keys(INSTRUCTION_THEME_LABELS) as InstructionTheme[];
const LOCATIONS = Object.keys(INSTRUCTION_LOCATION_LABELS) as InstructionLocation[];
const SITUATIONS = Object.keys(INSTRUCTION_SITUATION_FILTER_LABELS) as InstructionSituationFilter[];

/**
 * Lista das instruções dos credores na central (Portal 3): filtros na URL (`tema`, `local`, `situacao`, `credor`,
 * `minhas`, `vencidas`), o prazo da assessoria e a situação. O texto do credor nunca aparece na lista (só na ficha, com
 * o acesso registrado).
 */
@Component({
  selector: 'app-creditor-instructions-list',
  imports: [ReactiveFormsModule, RouterLink, AppDatePipe, CellDef, DataTable, EntityPicker, FilterBar, Icon, StatusChip, ...FORM_FIELD],
  template: `
    <app-filter-bar [activeCount]="activeFilters()">
      <form class="app-filters" data-tour="filters" [formGroup]="filters" role="search" aria-label="Filtrar pedidos dos credores">
        <div class="app-filters__wide">
          <app-entity-picker [control]="filters.controls.creditor" [source]="creditorSource" label="Credor" [single]="true" />
        </div>
        <app-field label="Assunto">
          <select appInput formControlName="theme">
            <option value="">Todos</option>
            @for (t of themes; track t) {
              <option [ngValue]="t">{{ themeLabels[t] }}</option>
            }
          </select>
        </app-field>
        <app-field label="Onde vale">
          <select appInput formControlName="location">
            <option value="">Todos</option>
            @for (l of locations; track l) {
              <option [ngValue]="l">{{ locationLabels[l] }}</option>
            }
          </select>
        </app-field>
        <app-field label="Situação">
          <select appInput formControlName="situation">
            <option value="">Todas</option>
            @for (s of situations; track s) {
              <option [ngValue]="s">{{ situationLabels[s] }}</option>
            }
          </select>
        </app-field>
        <div class="crc-toggles">
          <div class="form-check form-switch">
            <input class="form-check-input" type="checkbox" role="switch" id="crc-mine" formControlName="mine" />
            <label class="form-check-label" for="crc-mine">Só os meus</label>
          </div>
          <div class="form-check form-switch">
            <input class="form-check-input" type="checkbox" role="switch" id="crc-overdue" formControlName="overdue" />
            <label class="form-check-label" for="crc-overdue">Prazo vencido</label>
          </div>
        </div>
      </form>
    </app-filter-bar>
    <app-data-table
      caption="Pedidos dos credores"
      [rows]="query.rows()"
      [columns]="columns"
      [loading]="query.loading()"
      [failed]="query.failed()"
      [page]="query.tablePage()"
      (pageChange)="query.setPage($event)"
      (retry)="query.reload()"
      emptyIcon="send"
      emptyMessage="Nenhum pedido de credor com estes filtros."
      emptyHint="Os pedidos chegam quando a pessoa do credor envia uma instrução ou suspende a cobrança pelo portal."
    >
      <ng-template appCell="protocol" [appCellOf]="query.rows()" let-r>
        <a [routerLink]="['/pedidos-dos-credores', r.id]">Pedido {{ r.protocol }}</a>
        <span class="app-subline">{{ themeLabels[r.routedTheme] }}{{ r.toAcknowledge ? ' · sem "Ciente"' : '' }}</span>
      </ng-template>
      <ng-template appCell="creditor" [appCellOf]="query.rows()" let-r>{{ creditors.name(r.creditorId) }}</ng-template>
      <ng-template appCell="where" [appCellOf]="query.rows()" let-r>
        {{ locationLabels[r.location] }}{{ r.titleReference ? ' ' + r.titleReference : '' }}
      </ng-template>
      <ng-template appCell="due" [appCellOf]="query.rows()" let-r>
        @if (r.agencyDueOn && (r.situation === 'RECEIVED' || r.situation === 'IN_ANALYSIS')) {
          <span [class.crc-late]="r.overdue">{{ r.agencyDueOn | appDate: 'date' }}{{ r.overdue ? ' (vencido)' : '' }}</span>
        } @else {
          —
        }
      </ng-template>
      <ng-template appCell="situation" [appCellOf]="query.rows()" let-r>
        <app-status-chip domain="creditorInstruction" [status]="r.situation" />
        @if (r.awaitingCreditor) {
          <span class="app-subline">Aguardando o credor</span>
        }
      </ng-template>
      <ng-template appCell="actions" [appCellOf]="query.rows()" let-r>
        <a class="btn btn-sm btn-outline-primary" [routerLink]="['/pedidos-dos-credores', r.id]"
           [attr.aria-label]="'Abrir o pedido ' + r.protocol">
          <app-icon name="chevron-right" /> Abrir
        </a>
      </ng-template>
    </app-data-table>
  `,
  styles: `
    .crc-toggles {
      display: flex;
      flex-wrap: wrap;
      align-items: end;
      gap: var(--app-space-3);
    }
    .crc-late {
      font-weight: var(--app-weight-semibold);
      color: var(--app-danger-fg);
    }
  `,
})
export class CreditorInstructionsList {
  private readonly api = inject(CreditorInstructionsApi);
  protected readonly creditorSource = inject(CreditorLookup);
  protected readonly themes = THEMES;
  protected readonly locations = LOCATIONS;
  protected readonly situations = SITUATIONS;
  protected readonly themeLabels = INSTRUCTION_THEME_LABELS;
  protected readonly locationLabels = INSTRUCTION_LOCATION_LABELS;
  protected readonly situationLabels = INSTRUCTION_SITUATION_FILTER_LABELS;

  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly filters = syncFormWithUrl(
    this.fb.group({
      creditor: this.fb.control<string[]>([]),
      theme: this.fb.control<InstructionTheme | ''>(''),
      location: this.fb.control<InstructionLocation | ''>(''),
      situation: this.fb.control<InstructionSituationFilter | ''>(''),
      mine: [false],
      overdue: [false],
    }),
    {
      creditor: urlParam.ids('credor'),
      theme: urlParam.choice('tema', THEMES),
      location: urlParam.choice('local', LOCATIONS),
      situation: urlParam.choice('situacao', SITUATIONS),
      mine: urlParam.flag('minhas'),
      overdue: urlParam.flag('vencidas'),
    },
  );
  private readonly filter = toSignal(
    this.filters.valueChanges.pipe(startWith(null), debounceTime(250), map(() => this.current())),
    { initialValue: this.current(), equal: sameValue },
  );
  protected readonly query = pagedQuery(this.filter, (f, page) => this.api.search(f, page), { url: true });
  protected readonly creditors = nameMap(inject(CreditorNames), () => this.query.rows().map((r: InstructionRow) => r.creditorId));
  protected readonly activeFilters = activeFilterCount(this.filters);

  private current(): InstructionFilter {
    const v = this.filters.getRawValue();
    return {
      theme: v.theme || null,
      location: v.location || null,
      situation: v.situation || null,
      creditorId: v.creditor[0] ?? null,
      mine: v.mine,
      overdue: v.overdue,
    };
  }

  protected readonly columns: TableColumn[] = [
    { key: 'protocol', header: 'Pedido' },
    { key: 'creditor', header: 'Credor' },
    { key: 'where', header: 'Onde vale' },
    { key: 'due', header: 'Responder até' },
    { key: 'situation', header: 'Situação' },
    { key: 'actions', header: 'Ações', actions: true },
  ];
}
