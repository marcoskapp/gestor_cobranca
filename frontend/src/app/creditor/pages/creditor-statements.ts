import { Component, computed, inject, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { Amount } from '../../shared/components/amount/amount';
import { CumulativeChart } from '../../shared/components/charts/cumulative-chart';
import { CellDef } from '../../shared/components/data-table/cell-def';
import { DataTable, TableColumn } from '../../shared/components/data-table/data-table';
import { Icon } from '../../shared/components/icon/icon';
import { PageHeader } from '../../shared/components/page-header/page-header';
import { Skeleton } from '../../shared/components/skeleton/skeleton';
import { StatusChip } from '../../shared/components/status-chip/status-chip';
import { DialogService } from '../../shared/dialog/dialog.service';
import { AppDatePipe } from '../../shared/pipes/date-time.pipe';
import { groupedHash } from '../../shared/util/hash';
import { CreditorSession } from '../data/creditor-session';
import { CreditorTour } from '../data/creditor-tour';
import { CreditorStatementsApi } from '../data/creditor-statements.api';
import { statementDeadlineText } from '../data/creditor-awaiting';
import { cumulativeRows, cumulativeSummary } from '../data/creditor-indicators';
import { CreditorOpenPeriod, CreditorPermission, CreditorStatementItem, TransferDirection } from '../data/creditor.models';
import { CreditorReconciliationDialog, ReconciliationDownloaded } from './creditor-reconciliation-dialog';

/** Texto de "quem paga quem" para o credor (o valor vem sempre positivo na tela). */
export function directionText(direction: TransferDirection, estimated = false): string {
  switch (direction) {
    case 'AGENCY_TO_CREDITOR':
      return estimated ? 'A assessoria deve repassar a você' : 'A assessoria repassa a você';
    case 'CREDITOR_TO_AGENCY':
      return estimated ? 'Você deve pagar à assessoria' : 'Você paga à assessoria';
    default:
      return 'Nada a repassar';
  }
}

/**
 * Prestação de contas no portal do credor: período em aberto (estimativa) e os demonstrativos já enviados, do mais
 * recente ao mais antigo. Cada linha leva à ficha, onde a pessoa confere os arquivos e responde.
 */
@Component({
  selector: 'app-creditor-statements',
  imports: [RouterLink, Amount, AppDatePipe, CumulativeChart, CellDef, DataTable, Icon, PageHeader, Skeleton, StatusChip],
  template: `
    <app-page-header title="Prestação de contas"
                     subtitle="O que a assessoria recebeu, o que ficou com ela e o valor a repassar, por período.">
      <button class="btn btn-outline-secondary" type="button" (click)="tour.start()">
        <app-icon name="signpost" /> Conhecer a tela
      </button>
      @if (canExport()) {
        <button class="btn btn-outline-primary" type="button" (click)="reconciliation()" data-tour="creditor-reconciliation-file">
          <app-icon name="download" /> Arquivo de baixas
        </button>
      }
    </app-page-header>
    <div aria-live="polite">
      @if (downloaded(); as f) {
        <div class="alert alert-success d-flex align-items-start gap-2">
          <app-icon name="check-circle" />
          <span>{{ f.fileName }} baixado. O código de integridade confere: <span class="cs-hash">{{ hash(f.sha256) }}</span></span>
        </div>
      }
    </div>

    <section class="app-card" aria-labelledby="cs-aberto" data-tour="creditor-open-period">
      <h2 class="app-card__title" id="cs-aberto">Período em aberto</h2>
      @if (open.isLoading()) {
        <app-skeleton variant="lines" [rows]="3" />
      } @else if (open.error()) {
        <div class="d-flex flex-wrap align-items-center gap-2" role="alert">
          <span>Não foi possível calcular a posição agora.</span>
          <button class="btn btn-outline-secondary btn-sm" type="button" (click)="open.reload()">Tentar novamente</button>
        </div>
      } @else if (open.value(); as p) {
        <dl class="app-definition-list">
          <dt>Período</dt>
          <dd>desde {{ p.periodStart | appDate: 'date' }}{{ p.expectedPeriodEnd ? ' · fecha em ' : '' }}{{ p.expectedPeriodEnd ? (p.expectedPeriodEnd | appDate: 'date') : '' }}</dd>
          <dt>Recuperado até agora</dt>
          <dd><app-amount [value]="p.recovered" /></dd>
          <dt>{{ direction(p.direction, true) }}</dt>
          <dd><app-amount [value]="abs(p.netTransfer)" /></dd>
        </dl>
        <p class="app-muted mb-0">Estimativa calculada em {{ p.calculatedAt | appDate }}. O valor final sai no demonstrativo do fechamento.</p>
        @if (p.daily.length) {
          <div class="cs-chart" data-tour="creditor-open-period-chart">
            <app-cumulative-chart
              title="Recuperado acumulado no período"
              [summary]="cumulativeSummary(p)"
              [rows]="cumulative(p)"
              currentLabel="Período em aberto"
              previousLabel="Período anterior"
            />
          </div>
        }
      }
    </section>

    <section aria-labelledby="cs-lista" data-tour="creditor-statement-list">
      <h2 class="app-section-title" id="cs-lista">Demonstrativos enviados</h2>
      <app-data-table
        caption="Demonstrativos enviados pela assessoria"
        [rows]="rows()"
        [columns]="columns"
        [loading]="list.isLoading()"
        [failed]="!!list.error()"
        (retry)="list.reload()"
        emptyIcon="file-earmark-text"
        emptyMessage="Nenhum demonstrativo enviado ainda."
        emptyHint="Quando a assessoria fechar um período, o demonstrativo aparece aqui para você conferir e responder."
      >
        <ng-template appCell="period" [appCellOf]="rows()" let-s>
          <a [routerLink]="[s.id]">nº {{ s.sequenceNumber }} · {{ s.periodStart | appDate: 'date' }} a {{ s.periodEnd | appDate: 'date' }}</a>
          <!-- no celular o selo da situação fica no canto e sem espaço para o prazo: ele vem abaixo do título -->
          @if (s.status === 'SENT' && deadline(s); as due) {
            <span class="app-subline d-sm-none" [class.cs-late]="s.responseOverdue">
              @if (s.responseOverdue) { <app-icon name="exclamation-triangle" /> }{{ due }}
            </span>
          }
        </ng-template>
        <ng-template appCell="status" [appCellOf]="rows()" let-s>
          <app-status-chip domain="creditorStatement" [status]="s.status" />
          @if (s.status === 'SENT' && deadline(s); as due) {
            <span class="app-subline d-none d-sm-block" [class.cs-late]="s.responseOverdue">
              @if (s.responseOverdue) { <app-icon name="exclamation-triangle" /> }{{ due }}
            </span>
          }
        </ng-template>
        <ng-template appCell="recovered" [appCellOf]="rows()" let-s><app-amount [value]="s.recovered" /></ng-template>
        <ng-template appCell="net" [appCellOf]="rows()" let-s>
          <app-amount [value]="abs(s.netTransfer)" />
          <span class="app-subline">{{ direction(s.direction) }}</span>
        </ng-template>
        <ng-template appCell="outstanding" [appCellOf]="rows()" let-s>
          @if (s.direction === 'NONE') {
            <span class="app-muted">Nada a pagar</span>
          } @else {
            <app-amount [value]="s.outstanding" />
            <span class="app-subline">Já pago: <app-amount [value]="s.transferred" /></span>
          }
        </ng-template>
        <ng-template appCell="sentAt" [appCellOf]="rows()" let-s>{{ s.sentAt | appDate: 'date' }}</ng-template>
      </app-data-table>
    </section>

    <p class="app-muted mt-3">
      <app-icon name="info-circle" />
      Os valores de um demonstrativo enviado não mudam: correções entram como ajuste no período seguinte.
    </p>
  `,
  styles: `
    .cs-chart {
      margin-top: var(--app-space-3);
    }
    .cs-hash {
      font-family: var(--bs-font-monospace);
      word-break: break-all;
    }
    .cs-late {
      font-weight: var(--app-weight-semibold);
      color: var(--app-danger-fg);
    }
  `,
})
export class CreditorStatements {
  private readonly api = inject(CreditorStatementsApi);
  private readonly dialog = inject(DialogService);
  private readonly session = inject(CreditorSession);
  protected readonly tour = inject(CreditorTour);
  /** Arquivo de baixas: só Financeiro e Gestão de recuperação (sem a permissão, a ação não aparece). */
  protected readonly canExport = computed(() => this.session.has(CreditorPermission.RECONCILIATION_EXPORT));
  protected readonly downloaded = signal<ReconciliationDownloaded | null>(null);
  protected readonly hash = groupedHash;
  protected readonly list = rxResource({ stream: () => this.api.list() });
  protected readonly open = rxResource({ stream: () => this.api.openPeriod() });
  protected readonly rows = computed(() => this.list.value() ?? []);
  protected readonly direction = directionText;
  protected readonly abs = (value: number) => Math.abs(Number(value));
  protected readonly deadline = (s: CreditorStatementItem) => statementDeadlineText(s.responseDueOn, s.responseOverdue);
  protected readonly cumulative = (p: CreditorOpenPeriod) => cumulativeRows(p.daily, p.previousDaily);
  protected readonly cumulativeSummary = (p: CreditorOpenPeriod) => cumulativeSummary(p.daily, p.previousDaily);

  protected readonly columns: TableColumn[] = [
    { key: 'period', header: 'Demonstrativo', mobile: 'title' },
    { key: 'status', header: 'Situação', mobile: 'badge' },
    { key: 'recovered', header: 'Recuperado', align: 'end' },
    { key: 'net', header: 'Líquido', align: 'end' },
    { key: 'outstanding', header: 'Falta pagar', align: 'end' },
    { key: 'sentAt', header: 'Enviado em' },
  ];

  protected reconciliation(): void {
    this.dialog
      .open<CreditorReconciliationDialog, void, ReconciliationDownloaded>(CreditorReconciliationDialog, { size: 'lg' })
      .afterClosed()
      .subscribe((file) => {
        if (file) {
          this.downloaded.set(file);
        }
      });
  }
}
