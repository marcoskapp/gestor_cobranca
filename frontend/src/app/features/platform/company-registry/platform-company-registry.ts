import { Component, computed, effect, inject, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { AuthService } from '../../../core/auth/auth.service';
import { Permission } from '../../../core/auth/permission';
import { NotificationService } from '../../../core/notification/notification.service';
import { CellDef } from '../../../shared/components/data-table/cell-def';
import { CompactTables } from '../../../shared/components/data-table/compact-tables';
import { DataTable, TableColumn } from '../../../shared/components/data-table/data-table';
import { Icon } from '../../../shared/components/icon/icon';
import { PageHeader } from '../../../shared/components/page-header/page-header';
import { StatusChip } from '../../../shared/components/status-chip/status-chip';
import { DialogService } from '../../../shared/dialog/dialog.service';
import { AppDatePipe } from '../../../shared/pipes/date-time.pipe';
import { CompanyRegistryApi } from '../data/company-registry.api';
import { CompanyRegistryAction, CompanyRegistryMonthView, CompanyRegistryRequestView } from '../data/company-registry.models';
import { CompanyRegistryRequestDialog, CompanyRegistryRequestDialogData } from './company-registry-request-dialog';
import {
  ACTION_BUTTONS,
  ACTION_ORDER,
  actionLabel,
  activeShare,
  formatCount,
  monthProblem,
  releaseBlockedText,
  requestOutcome,
  shortMonth,
} from './company-registry.labels';

const POLL_MS = 30_000;

/** Mês que volta a valer em "voltar ao mês anterior": o anterior mais recente antes do ativo (como no servidor). */
function previousOf(months: CompanyRegistryMonthView[], active: CompanyRegistryMonthView): string | null {
  const previous = months
    .filter((x) => x.status === 'RETIRED' && x.referenceMonth < active.referenceMonth)
    .sort((a, b) => b.referenceMonth.localeCompare(a.referenceMonth))[0];
  return previous ? shortMonth(previous.referenceMonth) : null;
}

/**
 * Base do CNPJ (área da plataforma): andamento dos meses carregados dos Dados Abertos do CNPJ da Receita, o pedido
 * pendente e o histórico, e os pedidos de liberar um mês recusado, voltar ao mês anterior ou tentar de novo — só para
 * quem tem `PLATFORM_COMPANY_REGISTRY_MANAGE` e só as ações que o servidor oferece para o mês.
 */
@Component({
  selector: 'app-platform-company-registry',
  imports: [AppDatePipe, CellDef, CompactTables, DataTable, Icon, PageHeader, StatusChip],
  template: `
    <app-page-header title="Base do CNPJ" subtitle="Cópia mensal dos Dados Abertos do CNPJ da Receita Federal, usada nas consultas das assessorias.">
      <button class="btn btn-outline-secondary d-inline-flex align-items-center gap-2" type="button" (click)="overview.reload()" [disabled]="overview.isLoading()">
        <app-icon name="arrow-clockwise" />
        Atualizar
      </button>
    </app-page-header>

    @if (overview.hasValue()) {
      @let o = overview.value();
      @if (!o.jobEnabled) {
        <div class="alert alert-warning d-flex gap-2 align-items-start" role="status">
          <app-icon name="exclamation-triangle" />
          <span>A carga da base não está configurada nesta instalação: nenhum mês novo é baixado e não é possível pedir ações sobre os meses.</span>
        </div>
      }
      <p class="app-muted cr-intro" data-tour="registry-window">
        A base vem dos Dados Abertos do CNPJ da Receita e é carregada uma vez por mês. Os pedidos são aplicados em até 1 minuto;
        quando o pedido exige carregar o mês de novo, isso acontece na janela de {{ o.windowStart }} às {{ o.windowEnd }} (horário de
        Brasília).
      </p>

      @if (o.pending; as p) {
        <section class="app-card cr-pending" aria-labelledby="cr-pending-title" data-tour="registry-pending">
          <h2 class="app-card__title d-flex align-items-center gap-2" id="cr-pending-title"><app-icon name="hourglass-split" /> Pedido aguardando a carga</h2>
          <p class="mb-1">
            <strong>{{ actionLabel(p.action) }}</strong> — mês {{ shortMonth(p.referenceMonth) }}
            @if (p.requestedByMe) { <span class="badge rounded-pill border fw-normal bg-info-subtle text-info-emphasis border-info-subtle">feito por você</span> }
          </p>
          <p class="app-muted mb-0 cr-small">Pedido em {{ p.requestedAt | appDate }} · expira em {{ p.expiresAt | appDate }} se a carga não o aplicar. Esta tela atualiza sozinha enquanto o pedido aguarda.@if (canManage()) { Novas ações ficam disponíveis quando a carga tratar este pedido.}</p>
        </section>
      }
    }
    <p class="visually-hidden" aria-live="polite">{{ liveMessage() }}</p>

    <section class="app-card" aria-labelledby="cr-months" appCompactTables>
      <h2 class="app-card__title" id="cr-months">Meses carregados</h2>
      <app-data-table
        caption="Meses da base do CNPJ, o mais recente primeiro"
        [rows]="months()"
        [columns]="monthColumns"
        [loading]="overview.isLoading()"
        [failed]="overview.status() === 'error'"
        (retry)="overview.reload()"
        emptyIcon="buildings"
        emptyMessage="Nenhum mês carregado ainda"
        emptyHint="O primeiro mês aparece aqui quando a carga encontrar a publicação da Receita."
      >
        <ng-template appCell="month" [appCellOf]="months()" let-m><strong>{{ shortMonth(m.referenceMonth) }}</strong></ng-template>
        <ng-template appCell="status" [appCellOf]="months()" let-m>
          <div class="d-flex flex-wrap gap-1">
            <app-status-chip domain="companyRegistryMonth" [status]="m.status" />
            @if (m.released) {
              <span class="badge rounded-pill border fw-normal d-inline-flex align-items-center gap-1 bg-info-subtle text-info-emphasis border-info-subtle"><app-icon name="patch-check" />Liberado pela plataforma</span>
            }
          </div>
        </ng-template>
        <ng-template appCell="counts" [appCellOf]="months()" let-m>
          <div class="cr-small">{{ n(m.counts.read) }} lidos · {{ n(m.counts.loaded) }} carregados</div>
          <div class="cr-small">{{ n(m.counts.active) }} ativos@if (share(m); as s) { ({{ s }} dos carregados)}</div>
          @if (m.counts.rejected || m.counts.withoutNature) {
            <div class="cr-small app-muted">{{ n(m.counts.rejected) }} fora do padrão · {{ n(m.counts.withoutNature) }} sem natureza jurídica</div>
          }
        </ng-template>
        <ng-template appCell="problem" [appCellOf]="months()" let-m>
          @if (problem(m); as text) { <div class="cr-small">{{ text }}</div> }
          @if (blocked(m); as text) { <div class="cr-small text-warning-emphasis">{{ text }}</div> }
          @if (!problem(m) && !blocked(m)) { — }
        </ng-template>
        <ng-template appCell="dates" [appCellOf]="months()" let-m>
          @for (d of dates(m); track d.label) {
            <div class="cr-small"><span class="app-muted">{{ d.label }}</span> {{ d.at | appDate }}</div>
          }
        </ng-template>
        <ng-template appCell="actions" [appCellOf]="months()" let-m>
          @if (canRequest()) {
            <div class="d-flex flex-column align-items-end gap-1">
              @for (a of actionsOf(m); track a) {
                <button type="button" class="btn btn-sm btn-outline-secondary text-nowrap" data-tour="registry-action"
                  [attr.aria-label]="buttons[a] + ' — mês ' + shortMonth(m.referenceMonth)" (click)="ask(m, a)">{{ buttons[a] }}</button>
              }
            </div>
          }
        </ng-template>
      </app-data-table>
    </section>

    <section class="app-card" aria-labelledby="cr-requests" appCompactTables data-tour="registry-requests">
      <h2 class="app-card__title" id="cr-requests">Pedidos recentes</h2>
      <app-data-table
        caption="Pedidos recentes da plataforma sobre a base do CNPJ"
        [rows]="requests()"
        [columns]="requestColumns"
        [loading]="overview.isLoading()"
        [failed]="overview.status() === 'error'"
        (retry)="overview.reload()"
        emptyIcon="clock-history"
        emptyMessage="Nenhum pedido ainda"
        emptyHint="Os pedidos de liberar, voltar ao mês anterior ou tentar de novo aparecem aqui com o resultado."
      >
        <ng-template appCell="action" [appCellOf]="requests()" let-r>
          <strong>{{ actionLabel(r.action) }}</strong>
          @if (r.requestedByMe) { <div class="app-muted cr-small">feito por você</div> }
        </ng-template>
        <ng-template appCell="month" [appCellOf]="requests()" let-r>{{ shortMonth(r.referenceMonth) }}</ng-template>
        <ng-template appCell="requestedAt" [appCellOf]="requests()" let-r>{{ r.requestedAt | appDate }}</ng-template>
        <ng-template appCell="status" [appCellOf]="requests()" let-r>
          <app-status-chip domain="companyRegistryRequest" [status]="r.status" />
          @if (outcome(r); as text) { <div class="cr-small mt-1">{{ text }}@if (r.appliedAt) { · {{ r.appliedAt | appDate }}}</div> }
        </ng-template>
      </app-data-table>
    </section>
  `,
  styles: `
    .cr-small {
      font-size: var(--app-text-xs);
    }
    .cr-intro {
      max-width: 72ch;
    }
  `,
})
export class PlatformCompanyRegistry {
  private readonly api = inject(CompanyRegistryApi);
  private readonly auth = inject(AuthService);
  private readonly dialog = inject(DialogService);
  private readonly notifications = inject(NotificationService);

  protected readonly overview = rxResource({ stream: () => this.api.overview() });
  private readonly loaded = computed(() => (this.overview.hasValue() ? this.overview.value() : null));
  protected readonly months = computed<CompanyRegistryMonthView[]>(() => this.loaded()?.months ?? []);
  protected readonly requests = computed<CompanyRegistryRequestView[]>(() => this.loaded()?.requests ?? []);
  protected readonly pending = computed(() => this.loaded()?.pending ?? null);
  protected readonly canManage = computed(() => this.auth.hasPermission(Permission.PLATFORM_COMPANY_REGISTRY_MANAGE));
  /** Ações só com a permissão, sem pedido pendente e com a carga ligada (senão o pedido nunca seria aplicado). */
  protected readonly canRequest = computed(() => this.canManage() && !this.pending() && !!this.loaded()?.jobEnabled);
  protected readonly buttons = ACTION_BUTTONS;
  /** Desfecho do pedido que aguardava, anunciado ao leitor de tela quando a atualização automática o encontra. */
  protected readonly liveMessage = signal('');
  private watching: string | null = null;

  constructor() {
    // enquanto há pedido pendente, recarrega a cada 30 s com a aba visível
    effect((onCleanup) => {
      if (!this.pending()) {
        return;
      }
      const id = setInterval(() => {
        if (document.visibilityState === 'visible' && !this.overview.isLoading()) {
          this.overview.reload();
        }
      }, POLL_MS);
      onCleanup(() => clearInterval(id));
    });
    effect(() => {
      const pending = this.pending();
      if (pending) {
        this.watching = pending.id;
        return;
      }
      const done = this.watching ? this.requests().find((r) => r.id === this.watching && r.status !== 'PENDING') : undefined;
      if (done) {
        this.watching = null;
        this.liveMessage.set(`${done.status === 'APPLIED' ? 'Pedido aplicado' : 'Pedido não aplicado'}: ${requestOutcome(done)}.`);
      }
    });
  }

  protected readonly monthColumns: TableColumn[] = [
    { key: 'month', header: 'Mês', mobile: 'title' },
    { key: 'status', header: 'Situação', mobile: 'badge' },
    { key: 'counts', header: 'Estabelecimentos', info: 'platform.company-registry.counts', infoLabel: 'Estabelecimentos lidos, carregados e ativos' },
    { key: 'problem', header: 'Motivo' },
    { key: 'dates', header: 'Datas' },
    { key: 'actions', header: 'Ações', actions: true },
  ];

  protected readonly requestColumns: TableColumn[] = [
    { key: 'action', header: 'Ação', mobile: 'title' },
    { key: 'month', header: 'Mês' },
    { key: 'requestedAt', header: 'Pedido em' },
    { key: 'status', header: 'Situação', mobile: 'badge' },
  ];

  protected readonly actionLabel = actionLabel;
  protected readonly shortMonth = shortMonth;
  protected readonly n = formatCount;
  protected readonly share = activeShare;
  protected readonly problem = monthProblem;
  protected readonly blocked = releaseBlockedText;
  protected readonly outcome = requestOutcome;

  /** Só as ações que o servidor oferece para o mês, na ordem fixa dos botões. */
  protected actionsOf(m: CompanyRegistryMonthView): CompanyRegistryAction[] {
    return ACTION_ORDER.filter((a) => m.actions.includes(a));
  }

  /** Datas que explicam a situação do mês, na ordem em que aconteceram. */
  protected dates(m: CompanyRegistryMonthView): { label: string; at: string }[] {
    const all: [string, string | null][] = [
      ['Encontrado', m.discoveredAt],
      ['Conferido', m.validatedAt],
      ['Em uso desde', m.activatedAt],
      ['Anterior desde', m.retiredAt],
      ['Descartado em', m.discardedAt],
    ];
    const dated = all.filter((d): d is [string, string] => !!d[1]).map(([label, at]) => ({ label, at }));
    return dated.length ? dated : [{ label: 'Atualizado em', at: m.updatedAt }];
  }

  protected ask(month: CompanyRegistryMonthView, action: CompanyRegistryAction): void {
    const o = this.loaded();
    if (!o) {
      return;
    }
    const ref = this.dialog.open<CompanyRegistryRequestDialog, CompanyRegistryRequestDialogData, CompanyRegistryRequestView>(CompanyRegistryRequestDialog, {
      data: {
        month,
        action,
        windowStart: o.windowStart,
        windowEnd: o.windowEnd,
        previousMonth: previousOf(this.months(), month),
        activeLoaded: this.months().find((x) => x.status === 'ACTIVE')?.counts.loaded ?? null,
      },
    });
    ref.afterClosed().subscribe((request) => {
      if (request) {
        this.notifications.success('Pedido registrado. A carga aplica em até 1 minuto e esta tela mostra o resultado.');
      }
      if (request || ref.componentInstance?.stale()) {
        this.overview.reload();
      }
    });
  }
}
