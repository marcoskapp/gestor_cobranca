import { Component, computed, inject } from '@angular/core';
import { rxResource, toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { NgbTooltip } from '@ng-bootstrap/ng-bootstrap';
import { map, startWith } from 'rxjs';
import { CellDef } from '../../../shared/components/data-table/cell-def';
import { DataTable, TableColumn } from '../../../shared/components/data-table/data-table';
import { EntityPicker } from '../../../shared/components/entity-picker/entity-picker';
import { Icon } from '../../../shared/components/icon/icon';
import { PageHeader } from '../../../shared/components/page-header/page-header';
import { nameMap } from '../../../shared/data/name-map';
import { syncFormWithUrl, urlParam } from '../../../shared/data/url-state';
import { DialogService } from '../../../shared/dialog/dialog.service';
import { CreditorLookup, CreditorNames } from '../../organization/data/organization.lookups';
import { TermTemplatesApi } from '../data/term-template.api';
import { CreditorTermTemplateSummary } from '../data/term-template.models';
import { periodText } from '../data/term-template.rules';
import { TermCreditorDialog } from './term-template-dialogs';

/** Rota da tela (lista e ficha por credor). */
export const TERM_TEMPLATES_ROUTE = '/negociacao/modelos-de-termo';

/**
 * Modelo do termo de acordo por credor: situação de cada credor com modelo próprio (vigente, agendada, rascunho).
 * Os credores fora da lista usam o padrão da plataforma; "Abrir modelo de um credor" leva a qualquer credor do escopo.
 */
@Component({
  selector: 'app-term-template-list',
  imports: [Icon, NgbTooltip, ReactiveFormsModule, RouterLink, CellDef, DataTable, EntityPicker, PageHeader],
  template: `
    <app-page-header
      title="Modelos do termo de acordo"
      subtitle="Título, abertura, cláusulas adicionais, foro e cidade do termo de cada credor, em versões revisadas pelo jurídico. Sem modelo próprio, vale o padrão da plataforma."
    >
      <button class="btn btn-primary d-inline-flex align-items-center gap-2" type="button" (click)="openCreditor()">
        <app-icon name="file-earmark-text" />
        Abrir modelo de um credor
      </button>
    </app-page-header>
    <form class="app-filters" data-tour="filters" [formGroup]="filters" role="search" aria-label="Filtrar modelos do termo">
      <div class="app-filters__wide">
        <app-entity-picker [control]="filters.controls.creditor" [source]="creditorSource" label="Credor" [single]="true" />
      </div>
    </form>
    <app-data-table
      caption="Modelos do termo por credor"
      [rows]="rows()"
      [columns]="columns"
      [loading]="summary.isLoading()"
      [failed]="summary.status() === 'error'"
      [rowKey]="rowKey"
      (retry)="summary.reload()"
      emptyIcon="file-earmark-text"
      [emptyMessage]="selected() ? 'Este credor usa o padrão da plataforma.' : 'Nenhum credor com modelo próprio.'"
      emptyHint="Sem modelo próprio, o termo usa o padrão da plataforma. Abra o credor para ver a prévia e começar o rascunho."
    >
      @if (selected(); as creditorId) {
        <a appEmptyAction class="btn btn-outline-primary" [routerLink]="[route, creditorId]">Abrir o modelo do credor</a>
      }
      <ng-template appCell="creditor" [appCellOf]="rows()" let-s>
        <a [routerLink]="[route, s.creditorId]">{{ creditors.name(s.creditorId) }}</a>
      </ng-template>
      <ng-template appCell="effective" [appCellOf]="rows()" let-s>
        @if (s.effective; as v) {
          v{{ v.version }} <span class="app-muted">· {{ period(v) }}</span>
        } @else {
          <span class="app-muted">Padrão da plataforma</span>
        }
      </ng-template>
      <ng-template appCell="scheduled" [appCellOf]="rows()" let-s>
        @if (s.scheduled; as v) {
          <a [routerLink]="[route, s.creditorId]" [queryParams]="{ versao: v.id }">v{{ v.version }}</a> <span class="app-muted">· a partir de {{ date(v.effectiveFrom) }}</span>
        } @else {
          <span class="app-muted">—</span>
        }
      </ng-template>
      <ng-template appCell="draft" [appCellOf]="rows()" let-s>
        @if (s.draft; as v) {
          <a [routerLink]="[route, s.creditorId]" [queryParams]="{ versao: v.id }">v{{ v.version }} em rascunho</a>
        } @else {
          <span class="app-muted">—</span>
        }
      </ng-template>
      <ng-template appCell="actions" [appCellOf]="rows()" let-s>
        <a class="btn btn-sm btn-link" [routerLink]="[route, s.creditorId]" aria-label="Abrir modelo do credor" ngbTooltip="Abrir">
          <app-icon name="chevron-right" />
        </a>
      </ng-template>
    </app-data-table>
  `,
})
export class TermTemplateList {
  private readonly api = inject(TermTemplatesApi);
  private readonly dialog = inject(DialogService);
  private readonly router = inject(Router);
  protected readonly creditorSource = inject(CreditorLookup);
  protected readonly route = TERM_TEMPLATES_ROUTE;

  private readonly fb = inject(FormBuilder).nonNullable;
  /** Credor filtrado na URL (`?credor=`), preservado ao voltar da ficha. */
  protected readonly filters = syncFormWithUrl(this.fb.group({ creditor: this.fb.control<string[]>([]) }), {
    creditor: urlParam.ids('credor'),
  });
  protected readonly selected = toSignal(
    this.filters.valueChanges.pipe(
      startWith(null),
      map(() => this.filters.getRawValue().creditor[0] ?? null),
    ),
    { initialValue: this.filters.getRawValue().creditor[0] ?? null },
  );

  protected readonly summary = rxResource({ stream: () => this.api.summary() });
  private readonly all = computed(() => (this.summary.hasValue() ? this.summary.value()! : []));
  protected readonly creditors = nameMap(inject(CreditorNames), () => this.all().map((s) => s.creditorId));
  /** Ordem alfabética do credor (os nomes chegam depois; até lá, a ordem do servidor). */
  protected readonly rows = computed(() => {
    const creditor = this.selected();
    const names = this.creditors.names();
    return this.all()
      .filter((s) => !creditor || s.creditorId === creditor)
      .sort((a, b) => (names.get(a.creditorId) ?? '').localeCompare(names.get(b.creditorId) ?? '', 'pt-BR'));
  });
  protected readonly rowKey = (s: CreditorTermTemplateSummary) => s.creditorId;

  protected readonly columns: TableColumn[] = [
    { key: 'creditor', header: 'Credor' },
    { key: 'effective', header: 'Vigente' },
    { key: 'scheduled', header: 'Agendada' },
    { key: 'draft', header: 'Rascunho' },
    { key: 'actions', header: 'Ações', actions: true },
  ];

  protected period = periodText;

  protected date(iso: string | null): string {
    return iso ? iso.split('-').reverse().join('/') : '';
  }

  protected openCreditor(): void {
    this.dialog
      .open<TermCreditorDialog, void, string>(TermCreditorDialog)
      .afterClosed()
      .subscribe((creditorId) => {
        if (creditorId) {
          void this.router.navigate([TERM_TEMPLATES_ROUTE, creditorId]);
        }
      });
  }
}
