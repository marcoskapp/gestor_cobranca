import { FilterBar } from '../../../shared/components/filter-bar/filter-bar';
import { activeFilterCount } from '../../../shared/data/filter-count';
import { Component, afterNextRender, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { NgbTooltip } from '@ng-bootstrap/ng-bootstrap';
import { debounceTime, finalize, map, startWith, switchMap } from 'rxjs';
import { AuthService } from '../../../core/auth/auth.service';
import { Permission } from '../../../core/auth/permission';
import { toApiError } from '../../../core/http/problem';
import { NotificationService } from '../../../core/notification/notification.service';
import { CellDef } from '../../../shared/components/data-table/cell-def';
import { DataTable, TableColumn } from '../../../shared/components/data-table/data-table';
import { EntityPicker } from '../../../shared/components/entity-picker/entity-picker';
import { Icon } from '../../../shared/components/icon/icon';
import { PageHeader } from '../../../shared/components/page-header/page-header';
import { RelatedRecords } from '../../../shared/components/related-records/related-records';
import { StatusChip } from '../../../shared/components/status-chip/status-chip';
import { nameMap } from '../../../shared/data/name-map';
import { pagedQuery } from '../../../shared/data/paged-query';
import { syncFormWithUrl, urlParam } from '../../../shared/data/url-state';
import { sameValue } from '../../../shared/data/same-value';
import { DIALOG_DATA, DialogRef } from '../../../shared/dialog/dialog-ref';
import { DIALOG_DIRECTIVES } from '../../../shared/dialog/dialog.directives';
import { DialogService } from '../../../shared/dialog/dialog.service';
import { FORM_FIELD } from '../../../shared/forms/field';
import { AppDatePipe } from '../../../shared/pipes/date-time.pipe';
import { statusOptions } from '../../../shared/status/status';
import { applyServerErrors } from '../../../shared/validation/server-errors';
import { AppValidators } from '../../../shared/validation/validators';
import { CreditorLookup, CreditorNames } from '../../organization/data/organization.lookups';
import { PoliciesApi } from '../data/negotiation.api';
import { PolicyView } from '../data/negotiation.models';

interface PolicyFilter {
  creditorId: string | null;
  status: string | null;
}

/** Credor já escolhido ao abrir (filtro da lista ou atalho da ficha do credor). */
export interface PolicyCreateData {
  creditorId: string | null;
}

/** Primeira versão da política do credor, a partir do modelo de mercado. */
@Component({
  selector: 'app-policy-create',
  imports: [...FORM_FIELD, ...DIALOG_DIRECTIVES, ReactiveFormsModule, EntityPicker],
  template: `
    <div class="modal-header">
      <h2 appDialogTitle class="h5 mb-0" tabindex="-1" ngbAutofocus>Nova política de cobrança</h2>
      <button type="button" class="btn-close" aria-label="Fechar" appDialogClose></button>
    </div>
    <form class="d-flex flex-column overflow-hidden" [formGroup]="form" (ngSubmit)="save()" novalidate>
      <div class="modal-body">
        @for (e of errors(); track e) {
          <div class="alert alert-danger d-flex gap-2 align-items-start" role="alert">{{ e }}</div>
        }
        <p class="app-dialog-message">
          A política começa como rascunho com o <strong>modelo de mercado</strong> (juros 1% a.m., multa 2%, honorários 10%, até 12 pagamentos,
          escada de 4 níveis), pensado para carteira de consumo (CDC). Para carteira empresarial, use os encargos do contrato.
          Ajuste os parâmetros às condições do credor antes de publicar.
        </p>
        <app-entity-picker [control]="form.controls.creditor" [source]="creditors" label="Credor" [single]="true" hint="Cada credor tem uma única linha de versões." />
        @if (form.controls.creditor.touched && form.controls.creditor.invalid) {
          <div class="invalid-feedback d-block" role="alert">Escolha o credor.</div>
        }
        <app-field class="mb-3" label="Nome">
          <input appInput formControlName="name" maxlength="120" required />
        </app-field>
        <app-field class="mb-3" label="Descrição">
          <textarea appInput formControlName="description" rows="2" maxlength="1000"></textarea>
        </app-field>
      </div>
      <div class="modal-footer">
        <button class="btn btn-link" type="button" appDialogClose>Cancelar</button>
        <button class="btn btn-primary" type="submit" [disabled]="saving()">Criar rascunho</button>
      </div>
    </form>
  `,
})
export class PolicyCreate {
  private readonly ref = inject<DialogRef<PolicyView>>(DialogRef);
  private readonly data = inject<PolicyCreateData | undefined>(DIALOG_DATA);
  private readonly api = inject(PoliciesApi);
  protected readonly creditors = inject(CreditorLookup);
  protected readonly saving = signal(false);
  protected readonly errors = signal<string[]>([]);

  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly form = this.fb.group({
    creditor: this.fb.control<string[]>(this.data?.creditorId ? [this.data.creditorId] : [], [AppValidators.notBlank]),
    name: ['Política de cobrança e negociação', [AppValidators.notBlank, Validators.maxLength(120)]],
    description: ['', [Validators.maxLength(1000)]],
  });

  protected save(): void {
    if (this.form.invalid || this.saving()) {
      this.form.markAllAsTouched();
      return;
    }
    const v = this.form.getRawValue();
    this.saving.set(true);
    this.api
      .template()
      .pipe(
        switchMap((terms) => this.api.create({ creditorId: v.creditor[0], name: v.name.trim(), description: v.description.trim() || null, terms })),
        finalize(() => this.saving.set(false)),
      )
      .subscribe({
        next: (created) => this.ref.close(created),
        error: (err: unknown) => this.errors.set(applyServerErrors(this.form, toApiError(err))),
      });
  }
}

/** Políticas de cobrança e negociação por credor, com versões, vigência e situação. */
@Component({
  selector: 'app-policy-list',
  imports: [FilterBar, Icon, NgbTooltip, ...FORM_FIELD, ReactiveFormsModule, RouterLink, CellDef, DataTable, EntityPicker, PageHeader, StatusChip, AppDatePipe],
  template: `
    <app-page-header title="Políticas de cobrança" subtitle="Encargos, descontos máximos, parcelamento e escada de concessões de cada credor, em versões imutáveis após a publicação.">
      @if (canSeeHealth()) {
        <a class="btn btn-outline-secondary d-inline-flex align-items-center gap-2" routerLink="/negociacao/politicas/saude" [queryParams]="healthParams()">
          <app-icon name="clipboard-data" />
          Saúde das políticas
        </a>
      }
      @if (canManage()) {
        <button class="btn btn-primary d-inline-flex align-items-center gap-2" type="button" (click)="create()">
          <app-icon name="plus-lg" />
          Nova política
        </button>
      }
    </app-page-header>
    <app-filter-bar [activeCount]="activeFilters()">
    <form class="app-filters" data-tour="filters" [formGroup]="filters" role="search" aria-label="Filtrar políticas">
      <div class="app-filters__wide">
        <app-entity-picker [control]="filters.controls.creditor" [source]="creditorSource" label="Credor" [single]="true" />
      </div>
      <app-field label="Situação">
        <select appInput formControlName="status">
          <option value="">Todas</option>
          @for (s of statuses; track s.value) {
            <option [ngValue]="s.value">{{ s.label }}</option>
          }
        </select>
      </app-field>
    </form>
    </app-filter-bar>
    <app-data-table
      caption="Versões de políticas"
      [rows]="query.rows()"
      [columns]="columns"
      [loading]="query.loading()"
      [failed]="query.failed()"
      [page]="query.tablePage()"
      (pageChange)="query.setPage($event)"
      (retry)="query.reload()"
      emptyIcon="shield-check"
      emptyMessage="Nenhuma política encontrada."
      emptyHint="Sem política publicada, o credor não pode ser negociado (simulações retornam erro)."
    >
      <ng-template appCell="creditor" [appCellOf]="query.rows()" let-p>
        @if (canOpenCreditor()) {
          <a [routerLink]="['/organizacao/credores', p.creditorId]">{{ creditors.name(p.creditorId) }}</a>
        } @else {
          {{ creditors.name(p.creditorId) }}
        }
      </ng-template>
      <ng-template appCell="version" [appCellOf]="query.rows()" let-p>
        <a [routerLink]="['/negociacao/politicas', p.id]">v{{ p.version }} · {{ p.name }}</a>
      </ng-template>
      <ng-template appCell="status" [appCellOf]="query.rows()" let-p><app-status-chip domain="collectionPolicy" [status]="p.status" /></ng-template>
      <ng-template appCell="period" [appCellOf]="query.rows()" let-p>
        @if (p.effectiveFrom) {
          {{ p.effectiveFrom | appDate: 'date' }} a {{ p.effectiveTo ? (p.effectiveTo | appDate: 'date') : 'em aberto' }}
        } @else {
          <span class="app-muted">não publicada</span>
        }
      </ng-template>
      <ng-template appCell="overrides" [appCellOf]="query.rows()" let-p><span class="app-numeric">{{ p.terms.overrides.length }}</span></ng-template>
      <ng-template appCell="actions" [appCellOf]="query.rows()" let-p>
        <a class="btn btn-sm btn-link" [routerLink]="['/negociacao/politicas', p.id]" aria-label="Abrir versão" ngbTooltip="Abrir">
          <app-icon name="chevron-right" />
        </a>
      </ng-template>
    </app-data-table>
  `,
})
export class PolicyList {
  private readonly api = inject(PoliciesApi);
  private readonly auth = inject(AuthService);
  private readonly dialog = inject(DialogService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly notifications = inject(NotificationService);
  protected readonly creditorSource = inject(CreditorLookup);
  protected readonly statuses = statusOptions('collectionPolicy');
  protected readonly canManage = computed(() => this.auth.hasPermission(Permission.POLICY_MANAGE));
  /** Saúde das políticas: quem altera a política ou analisa resultados (decisão 1087). */
  protected readonly canSeeHealth = computed(() => this.auth.hasAnyPermission([Permission.POLICY_MANAGE, Permission.REPORT_VIEW]));
  /** Ficha do credor: mesmas permissões da rota (destino `creditor`, conferido contra as rotas). */
  protected readonly canOpenCreditor = computed(() => RelatedRecords.canOpen('creditor', (p) => this.auth.hasPermission(p)));
  protected readonly healthParams = computed(() => {
    const creditor = this.filter().creditorId;
    return creditor ? { credor: creditor } : {};
  });

  private readonly fb = inject(FormBuilder).nonNullable;
  /** Filtros na URL (`?credor=&situacao=`), preservados ao voltar. */
  protected readonly filters = syncFormWithUrl(this.fb.group({ creditor: this.fb.control<string[]>([]), status: [''] }), {
    creditor: urlParam.ids('credor'),
    status: urlParam.choice('situacao', statusOptions('collectionPolicy').map((s) => s.value)),
  });
  private readonly filter = toSignal(
    this.filters.valueChanges.pipe(
      startWith(null),
      debounceTime(250),
      map(() => this.current()),
    ),
    { initialValue: this.current(), equal: sameValue },
  );
  protected readonly query = pagedQuery(this.filter, (f, page) => this.api.search(f, page), { url: true });
  protected readonly creditors = nameMap(inject(CreditorNames), () => this.query.rows().map((p) => p.creditorId));

  protected readonly columns: TableColumn[] = [
    { key: 'creditor', header: 'Credor' },
    { key: 'version', header: 'Versão' },
    { key: 'status', header: 'Situação' },
    { key: 'period', header: 'Vigência' },
    { key: 'overrides', header: 'Sobreposições', align: 'end' },
    { key: 'actions', header: 'Ações', actions: true },
  ];

  constructor() {
    // "Criar a política de cobrança" na ficha do credor: `?credor=<id>&nova=1` abre a criação com o credor escolhido;
    // o `nova` sai da URL na hora (voltar ou recarregar não reabre o diálogo)
    // (depois da primeira renderização: a navegação de entrada já terminou e o `replaceUrl` não a interrompe)
    const params = this.route.snapshot.queryParamMap;
    if (params.get('nova') === '1') {
      const creditorId = params.get('credor');
      afterNextRender(() => {
        void this.router.navigate([], { relativeTo: this.route, queryParams: { nova: null }, queryParamsHandling: 'merge', replaceUrl: true });
        if (this.canManage()) {
          this.create(creditorId);
        }
      });
    }
  }

  /** Sem credor informado, o do filtro (lido do formulário, sem a espera da busca). */
  protected create(creditorId: string | null = this.current().creditorId): void {
    this.dialog
      .open<PolicyCreate, PolicyCreateData, PolicyView>(PolicyCreate, { data: { creditorId } })
      .afterClosed()
      .subscribe((created) => {
        if (created) {
          this.notifications.success('Rascunho criado a partir do modelo de mercado.');
          void this.router.navigate(['/negociacao/politicas', created.id]);
        }
      });
  }

  private current(): PolicyFilter {
    const v = this.filters.getRawValue();
    return { creditorId: v.creditor[0] ?? null, status: v.status || null };
  }

  /** "Filtros (n)" do `app-filter-bar` no celular (ux.md §12.3). */
  protected readonly activeFilters = activeFilterCount(this.filters);
}
