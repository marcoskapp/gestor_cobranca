import { Component, computed, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { Permission } from '../../../core/auth/permission';
import { ConfigLink } from '../../../shared/components/config-link/config-link';
import { EmptyState } from '../../../shared/components/empty-state/empty-state';
import { InfoHint } from '../../../shared/components/info-hint/info-hint';
import { Skeleton } from '../../../shared/components/skeleton/skeleton';
import { valueOr } from '../../../shared/data/resource-value';
import { BarChart } from '../../../shared/components/charts/bar-chart';
import { ChartRow } from '../../../shared/components/charts/chart.models';
import { DrillLink } from '../../../shared/components/charts/drill-link';
import { KpiCard } from '../../../shared/components/kpi-card/kpi-card';
import { AnalyticsFilters } from '../components/analytics-filters';
import { PanelFrame } from '../components/panel-frame';
import { AnalyticsApi } from '../data/analytics.api';
import { count, days, num, percent, ratioDetail, unavailable } from '../data/analytics.format';
import { CompanyAlertReport, CompanyAlertSituationRow, CompanyAttempts, CompanyCollectionExit, CompanyTitleReturn, CountRow, Ratio } from '../data/analytics.models';
import { registryAlertsAccess, registryAlertsTarget, todayIso } from '../data/drill-down';
import { urlFilter } from '../data/url-filter';

/** Situação do alerta para a pessoa, sem códigos. */
export const ALERT_SITUATION_LABELS: Readonly<Record<string, string>> = {
  'REGISTRATION:CLOSED': 'CNPJ baixado',
  'REGISTRATION:UNFIT': 'CNPJ inapto',
  'REGISTRATION:SUSPENDED': 'CNPJ suspenso',
  'REGISTRATION:NULL_REGISTRATION': 'CNPJ nulo',
  'INSOLVENCY:JUDICIAL_RECOVERY': 'Recuperação judicial',
  'INSOLVENCY:BANKRUPTCY': 'Falência',
};

export const ALERT_AGE_LABELS: Readonly<Record<string, string>> = {
  UP_TO_7: 'Até 7 dias',
  D8_30: 'De 8 a 30 dias',
  OVER_30: 'Mais de 30 dias',
};

export const ALERT_REASON_LABELS: Readonly<Record<string, string>> = {
  DISMISSED: 'Dispensado com motivo',
  INSOLVENCY_REGISTERED: 'Recuperação judicial ou falência registrada',
  NO_ACTIVE_TITLES: 'Devedor sem título em cobrança',
  SITUATION_CHANGED: 'Situação mudou na Receita',
  MONTH_DISCARDED: 'Mês da base descartado',
};

/**
 * Alertas da Receita (qualificação do devedor PJ, F2.3b; indicadores.md §11): o que está em aberto e há quanto tempo,
 * o que foi tratado e como, quanto tempo levou e quantas tentativas de contato foram feitas com alerta aberto. Só
 * contagens da assessoria (nunca por pessoa nem por devedor); exige a consulta da qualificação além do painel.
 */
@Component({
  selector: 'app-company-alerts-panel',
  imports: [ConfigLink, EmptyState, Skeleton, AnalyticsFilters, BarChart, DrillLink, InfoHint, KpiCard, PanelFrame],
  template: `
    <app-panel-frame title="Alertas da Receita" subtitle="Empresas devedoras com situação irregular na Receita: o que está em aberto, o que foi tratado e o esforço de contato."
                     report="company-alerts" [filter]="state.filter()" [meta]="report()?.meta" [loading]="data.isLoading()" (refreshed)="data.reload()">
      <app-analytics-filters panel-filters [filter]="state.filter()" [options]="{ period: true, creditor: true, portfolio: true }" (changed)="state.update($event)" />
      @if (data.error()) {
        <app-empty-state tone="error" icon="exclamation-circle" title="Não foi possível carregar os alertas da Receita" message="Tente novamente em instantes.">
          <button class="btn btn-primary" type="button" (click)="data.reload()">Tentar novamente</button>
        </app-empty-state>
      } @else if (!report()) {
        <app-skeleton variant="card" [rows]="4" />
      } @else if (empty()) {
        <app-empty-state icon="building-check" title="Nenhum alerta da Receita neste recorte"
                         message="Os alertas aparecem quando a verificação automática encontra empresa devedora baixada, inapta, suspensa, nula, em recuperação judicial ou em falência. A verificação só roda com a base legal registrada.">
          <app-config-link route="/compliance/verificacao-de-empresas" label="Ver a verificação de empresas devedoras" [permissions]="manage" />
        </app-empty-state>
      } @else {
        @let r = report()!;
        @let t = r.totals;
        <section class="app-kpi-grid" aria-label="Indicadores dos alertas da Receita" data-tour="analytics-kpis">
          <app-kpi-card label="Em aberto agora" info="analytics.company-alerts.open-now" data-tour="kpi-company-alerts-open" [detail]="branchDetail(t.openBranchOnly, true)"><app-drill-link [to]="openNowLink()">{{ count(t.openNow) }}</app-drill-link></app-kpi-card>
          <app-kpi-card label="Abertos no período" info="analytics.company-alerts.opened" [detail]="branchDetail(t.openedBranchOnly, false)">{{ count(t.openedInPeriod) }}</app-kpi-card>
          <app-kpi-card label="Tratados no período" info="analytics.company-alerts.treated" [detail]="count(t.closedOtherwise) + ' fechados sem tratamento'">{{ count(t.treated) }}</app-kpi-card>
          <app-kpi-card label="Dispensa" info="analytics.company-alerts.dismiss-rate" data-tour="kpi-company-alerts-dismiss" [detail]="ratioDetail(t.dismissRate) + ' tratados'">{{ percent(t.dismissRate) }}</app-kpi-card>
          <app-kpi-card label="Tempo médio até tratar" info="analytics.company-alerts.time-to-treat" data-tour="kpi-company-alerts-time" [detail]="t.treated ? 'sobre ' + count(t.treated) + ' tratados · mediana ' + days(t.medianDaysToTreat) + ' · 90% até ' + days(t.p90DaysToTreat) : 'nenhum alerta tratado no período'">{{ days(t.averageDaysToTreat) }}</app-kpi-card>
          <app-kpi-card label="Tentativas com alerta aberto" info="analytics.company-alerts.attempts" data-tour="kpi-company-alerts-attempts" [detail]="attemptsDetail(r.attempts)">{{ percent(r.attempts.share) }}</app-kpi-card>
          <app-kpi-card label="Contato efetivo com alerta" info="analytics.company-alerts.effective-contact" data-tour="kpi-company-alerts-effective" [detail]="effectiveDetail(r.attempts)">{{ percent(r.attempts.effectiveRateWithAlert) }}</app-kpi-card>
          <app-kpi-card label="Tempo médio até sair da cobrança" info="analytics.company-alerts.collection-exit" [detail]="exitDetail(r.exit)">{{ days(r.exit.averageDays) }}</app-kpi-card>
          <app-kpi-card label="Tempo médio até a devolução" info="analytics.company-alerts.title-return" data-tour="kpi-company-alerts-return" [detail]="returnDetail(r.returned)">{{ days(r.returned.averageDays) }}</app-kpi-card>
        </section>
        <div class="pn__grid app-columns">
          <section class="app-card" data-tour="analytics-company-alerts-age">
            <app-bar-chart title="Em aberto por tempo" info="analytics.company-alerts.age" categoryHeader="Tempo em aberto" [summary]="ageSummary(r)"
                           [series]="[{ name: 'Em aberto', color: '--app-chart-1' }]" [rows]="countRows(r.openByAge, ageLabels)" />
          </section>
          <section class="app-card">
            <app-bar-chart title="Fechados por motivo" info="analytics.company-alerts.closed-by-reason" categoryHeader="Motivo" [summary]="reasonSummary(r)"
                           [series]="[{ name: 'Fechados', color: '--app-chart-2' }]" [rows]="countRows(r.closedByReason, reasonLabels)" />
          </section>
        </div>
        <section class="app-card pn__table-wrap app-scroll-x" aria-labelledby="ca-situation" data-tour="analytics-company-alerts-situation">
          <h2 class="app-card__title" id="ca-situation">Em aberto por situação <app-info-hint indicator="analytics.company-alerts.by-situation" label="Em aberto por situação" /></h2>
          <table class="pn__table">
            <thead>
              <tr>
                <th scope="col">Situação na Receita</th>
                <th scope="col" class="num">Em aberto</th>
                <th scope="col" class="num">Filial só para conferência</th>
              </tr>
            </thead>
            <tbody>
              @for (row of r.openBySituation; track situationKey(row)) {
                <tr>
                  <th scope="row">{{ situationLabel(row) }}</th>
                  <td class="num app-numeric">{{ count(row.open) }}</td>
                  <td class="num app-numeric">{{ count(row.openBranchOnly) }}</td>
                </tr>
              } @empty {
                <tr><td colspan="3">Nenhum alerta em aberto agora.</td></tr>
              }
            </tbody>
          </table>
        </section>
      }
    </app-panel-frame>
  `,
  styleUrl: './panel.scss',
})
export class CompanyAlertsPanel {
  private readonly api = inject(AnalyticsApi);
  protected readonly state = urlFilter();
  protected readonly count = count;
  protected readonly percent = percent;
  protected readonly days = days;
  protected readonly ratioDetail = ratioDetail;
  protected readonly ageLabels = ALERT_AGE_LABELS;
  protected readonly reasonLabels = ALERT_REASON_LABELS;
  protected readonly manage = [Permission.DEBTOR_QUALIFY_MANAGE];

  protected readonly data = rxResource({ params: () => this.state.filter(), stream: ({ params }) => this.api.companyAlerts(params) });
  protected readonly report = valueOr(this.data, undefined);

  /** Nada em aberto e nada no período: estado vazio com o próximo passo (verificação e base legal). */
  protected readonly empty = computed(() => {
    const r = this.report();
    if (!r) {
      return false;
    }
    const t = r.totals;
    return t.openNow + t.openBranchOnly + t.openedInPeriod + t.openedBranchOnly + t.treated + t.closedOtherwise === 0;
  });

  /** "Em aberto agora" leva à lista de alertas só quando ela é a base exata: sem credor, sem carteira, até hoje. */
  private readonly access = registryAlertsAccess();
  protected readonly openNowLink = computed(() =>
    this.access(registryAlertsTarget(this.state.filter(), todayIso(), 'ver a lista de alertas em aberto, com as filiais só para conferência')),
  );

  /** Base das tentativas com alerta; sem tentativas com empresa no período, só o motivo. */
  protected attemptsDetail(a: CompanyAttempts): string {
    return unavailable(a.share) ?? `${ratioDetail(a.share)} tentativas com empresas`;
  }

  /** Os dois grupos rotulados; grupo sem tentativas mostra o motivo no lugar da base. */
  protected effectiveDetail(a: CompanyAttempts): string {
    const side = (label: string, r: Ratio, withPercent: boolean): string => {
      const reason = unavailable(r);
      if (reason) {
        return `${label}: ${reason}`;
      }
      return withPercent ? `${label} ${percent(r)} (${ratioDetail(r)})` : `${label} ${ratioDetail(r)}`;
    };
    return `${side('com alerta', a.effectiveRateWithAlert, false)} · ${side('sem alerta', a.effectiveRateWithoutAlert, true)}`;
  }

  protected exitDetail(e: CompanyCollectionExit): string {
    if (!e.companies) {
      return 'nenhuma empresa baixada ou inapta saiu da cobrança no período';
    }
    return `sobre ${count(e.companies)} ${e.companies === 1 ? 'empresa baixada ou inapta' : 'empresas baixadas ou inaptas'} · mediana ${days(e.medianDays)}`;
  }

  /** Base da devolução: títulos devolvidos com alerta aberto (o alerta não é a causa da devolução). */
  protected returnDetail(r: CompanyTitleReturn): string {
    if (!r.titles) {
      return 'nenhum título devolvido com alerta aberto no período';
    }
    return `sobre ${count(r.titles)} ${r.titles === 1 ? 'título devolvido' : 'títulos devolvidos'} com alerta aberto · mediana ${days(r.medianDays)}`;
  }

  /** Filiais só para conferência, fora do número principal (a lista de alertas mostra as duas). */
  protected branchDetail(n: number, inList: boolean): string {
    if (!n) {
      return 'nenhuma filial só para conferência';
    }
    return `mais ${count(n)} de filial, só conferência${inList ? ' (também na lista)' : ''}`;
  }

  protected situationKey(row: CompanyAlertSituationRow): string {
    return `${row.kind}:${row.situation}`;
  }

  protected situationLabel(row: CompanyAlertSituationRow): string {
    return ALERT_SITUATION_LABELS[this.situationKey(row)] ?? 'Outra situação';
  }

  protected countRows(rows: CountRow[], labels: Readonly<Record<string, string>>): ChartRow[] {
    return rows.map((r) => ({ key: r.key, label: labels[r.key] ?? 'Outro', values: [num(r.count)], display: [count(r.count)] }));
  }

  protected ageSummary(r: CompanyAlertReport): string {
    const over = r.openByAge.find((a) => a.key === 'OVER_30')?.count ?? 0;
    return `${count(r.totals.openNow)} alertas em aberto agora; ${count(over)} há mais de 30 dias.`;
  }

  protected reasonSummary(r: CompanyAlertReport): string {
    const total = r.closedByReason.reduce((s, c) => s + c.count, 0);
    const top = [...r.closedByReason].sort((a, b) => b.count - a.count)[0];
    return top
      ? `${count(total)} alertas fechados no período; motivo mais frequente: ${ALERT_REASON_LABELS[top.key] ?? 'outro'} (${count(top.count)}).`
      : 'Nenhum alerta fechado no período.';
  }
}
