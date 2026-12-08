import { Component, computed, effect, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { CellDef } from '../../shared/components/data-table/cell-def';
import { DataTable, TableColumn } from '../../shared/components/data-table/data-table';
import { Icon } from '../../shared/components/icon/icon';
import { PageHeader } from '../../shared/components/page-header/page-header';
import { StatusChip } from '../../shared/components/status-chip/status-chip';
import { pagedQuery } from '../../shared/data/paged-query';
import { sameValue } from '../../shared/data/same-value';
import { AppDatePipe } from '../../shared/pipes/date-time.pipe';
import { injectCreditorAddress } from '../data/creditor-address';
import { CreditorRequestsApi } from '../data/creditor-requests.api';
import {
  CREDITOR_REQUEST_LOCATION_LABELS,
  CREDITOR_REQUEST_TAB_LABELS,
  CREDITOR_REQUEST_THEME_LABELS,
  CreditorRequestItem,
  CreditorRequestTab,
} from '../data/creditor-requests.models';
import { CreditorAwaitingState } from '../data/creditor-awaiting';
import { CreditorRequestListMemory } from '../data/creditor-request-list-memory';
import { CreditorSession } from '../data/creditor-session';
import { CreditorPermission } from '../data/creditor.models';

const TABS: readonly { value: CreditorRequestTab; empty: string; hint: string }[] = [
  { value: 'AWAITING_YOU', empty: 'Nada depende de você agora.',
    hint: 'Quando a assessoria fizer uma pergunta sobre um pedido, ele aparece aqui para você responder.' },
  { value: 'IN_PROGRESS', empty: 'Nenhum pedido em andamento.',
    hint: 'As instruções enviadas à assessoria ficam aqui até ela concluir, recusar ou registrar.' },
  { value: 'DONE', empty: 'Nenhum pedido concluído.',
    hint: 'Os pedidos concluídos, recusados ou encerrados aparecem aqui, com a conversa.' },
];

/**
 * Aba sem `?aba=` na URL: "Aguardando você" quando a assessoria perguntou algo (contador do menu), senão "Em
 * andamento".
 */
export function defaultRequestTab(awaitingRequests: number): CreditorRequestTab {
  return awaitingRequests > 0 ? 'AWAITING_YOU' : 'IN_PROGRESS';
}

/** Filtro da lista vindo da URL (`?aba=` e `?meus=1`). */
interface ListFilter {
  tab: CreditorRequestTab;
  mine: boolean;
}

/**
 * "Meus pedidos" no portal do credor (Portal 3): as instruções enviadas à assessoria e as suspensões feitas na hora,
 * com abas por situação (na URL, em `?aba=`; sem ela, "Aguardando você" quando houver pergunta da assessoria, senão
 * "Em andamento") e "Só os que eu enviei" (`?meus=1`). Cada linha leva
 * à ficha, com a conversa. "Nova instrução" aparece só para quem pode enviar.
 */
@Component({
  selector: 'app-creditor-requests',
  imports: [RouterLink, AppDatePipe, CellDef, DataTable, Icon, PageHeader, StatusChip],
  template: `
    <app-page-header title="Meus pedidos"
                     subtitle="Instruções e pedidos à assessoria, com a situação e a conversa de cada um.">
      @if (canSend()) {
        <a class="btn btn-primary" [routerLink]="address.path('pedidos', 'novo')" data-tour="creditor-request-new">
          <app-icon name="plus-lg" /> Nova instrução
        </a>
      }
    </app-page-header>

    <section aria-labelledby="crq-lista">
      <h2 class="visually-hidden" id="crq-lista">Pedidos</h2>
      <div class="d-flex flex-wrap align-items-end justify-content-between gap-2 mb-3">
        <nav class="nav nav-tabs app-scroll-x flex-grow-1" aria-label="Filtrar por situação" data-tour="creditor-requests-tabs">
          @for (t of tabs; track t.value) {
            <a class="nav-link" [routerLink]="[]" [queryParams]="{ aba: t.value, pagina: null }"
               queryParamsHandling="merge" [class.active]="filter().tab === t.value"
               [attr.aria-current]="filter().tab === t.value ? 'page' : null">{{ tabLabels[t.value] }}</a>
          }
        </nav>
        <div class="form-check form-switch">
          <input class="form-check-input" type="checkbox" role="switch" id="crq-mine" [checked]="filter().mine"
                 (change)="toggleMine($any($event.target).checked)" />
          <label class="form-check-label" for="crq-mine">Só os que eu enviei</label>
        </div>
      </div>
      <app-data-table
        caption="Meus pedidos à assessoria"
        [rows]="query.rows()"
        [columns]="columns"
        [loading]="query.loading()"
        [failed]="query.failed()"
        [page]="query.tablePage()"
        (pageChange)="query.setPage($event)"
        (retry)="query.reload()"
        emptyIcon="send"
        [emptyMessage]="current().empty"
        [emptyHint]="current().hint"
      >
        <ng-template appCell="protocol" [appCellOf]="query.rows()" let-r>
          <a [routerLink]="address.path('pedidos', r.id)">Pedido {{ r.protocol }}</a>
          <span class="app-subline">{{ themeLabels[r.theme] }}</span>
        </ng-template>
        <ng-template appCell="where" [appCellOf]="query.rows()" let-r>{{ where(r) }}</ng-template>
        <ng-template appCell="situation" [appCellOf]="query.rows()" let-r>
          <app-status-chip domain="creditorRequest" [status]="r.situation" />
          @if (r.awaitingYou) {
            <span class="app-subline crq-attention"><app-icon name="exclamation-circle" /> A assessoria perguntou{{ r.youRespondBy ? ': responda até ' + (r.youRespondBy | appDate: 'date') : '' }}</span>
          } @else if (r.agencyRespondsBy && (r.situation === 'RECEIVED' || r.situation === 'IN_ANALYSIS')) {
            <span class="app-subline">A assessoria responde até {{ r.agencyRespondsBy | appDate: 'date' }}</span>
          }
        </ng-template>
        <ng-template appCell="openedAt" [appCellOf]="query.rows()" let-r>
          {{ r.openedAt | appDate: 'date' }}
          @if (!r.sentByYou) {
            <span class="app-subline">Enviado pelo seu time</span>
          }
        </ng-template>
      </app-data-table>
    </section>
  `,
  styles: `
    .crq-attention {
      font-weight: var(--app-weight-semibold);
      color: var(--app-warning-fg, inherit);
    }
  `,
})
export class CreditorRequests {
  private readonly api = inject(CreditorRequestsApi);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly session = inject(CreditorSession);
  protected readonly address = injectCreditorAddress(this.route);
  protected readonly tabs = TABS;
  protected readonly tabLabels = CREDITOR_REQUEST_TAB_LABELS;
  protected readonly themeLabels = CREDITOR_REQUEST_THEME_LABELS;
  private readonly awaiting = inject(CreditorAwaitingState).resource;
  private readonly params = toSignal(this.route.queryParamMap, { initialValue: this.route.snapshot.queryParamMap });
  protected readonly filter = computed((): ListFilter => {
    const q = this.params();
    const value = q.get('aba');
    const requests = this.awaiting.hasValue() ? (this.awaiting.value()!.counts.requests ?? 0) : 0;
    return {
      tab: (TABS.some((t) => t.value === value) ? value : defaultRequestTab(requests)) as CreditorRequestTab,
      mine: q.get('meus') === '1',
    };
  }, { equal: sameValue });
  protected readonly query = pagedQuery(this.filter, (f, page) => this.api.list(f.tab, f.mine, page.page, page.size), { url: true });
  protected readonly current = computed(() => TABS.find((t) => t.value === this.filter().tab)!);
  private readonly memory = inject(CreditorRequestListMemory);
  constructor() {
    // o estado da lista (só abas e números) para o "voltar" da ficha e da nova instrução
    effect(() => {
      const q = this.params();
      const kept: Record<string, string> = {};
      for (const key of ['aba', 'meus', 'pagina', 'tamanho']) {
        const v = q.get(key);
        if (v) {
          kept[key] = v;
        }
      }
      this.memory.remember(kept);
    });
  }
  protected readonly canSend = computed(() => this.session.me()?.permissions.includes(CreditorPermission.REQUEST_SEND) ?? false);

  protected where(r: CreditorRequestItem): string {
    if (r.location === 'TITLE' || r.location === 'CASE') {
      const title = r.unavailable || !r.reference ? 'título indisponível' : `título ${r.reference}`;
      return r.location === 'TITLE' ? `No ${title}` : `Devedor do ${title}`;
    }
    return CREDITOR_REQUEST_LOCATION_LABELS[r.location];
  }

  protected toggleMine(mine: boolean): void {
    void this.router.navigate([], { relativeTo: this.route, queryParams: { meus: mine ? '1' : null, pagina: null },
      queryParamsHandling: 'merge', replaceUrl: true });
  }

  protected readonly columns: TableColumn[] = [
    { key: 'protocol', header: 'Pedido', mobile: 'title' },
    { key: 'situation', header: 'Situação', mobile: 'badge' },
    { key: 'where', header: 'Onde vale' },
    { key: 'openedAt', header: 'Enviado em' },
  ];
}
