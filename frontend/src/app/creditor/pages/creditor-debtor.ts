import { NgTemplateOutlet } from '@angular/common';
import { Component, DestroyRef, ElementRef, Injector, afterNextRender, computed, effect, inject, linkedSignal, signal, untracked, viewChild, viewChildren } from '@angular/core';
import { rxResource, toSignal } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Subscription, finalize, map } from 'rxjs';
import { toApiError, userMessage } from '../../core/http/problem';
import { Amount } from '../../shared/components/amount/amount';
import { EmptyState } from '../../shared/components/empty-state/empty-state';
import { Icon } from '../../shared/components/icon/icon';
import { KpiCard } from '../../shared/components/kpi-card/kpi-card';
import { Skeleton } from '../../shared/components/skeleton/skeleton';
import { StatusChip } from '../../shared/components/status-chip/status-chip';
import { Timeline, TimelineItem } from '../../shared/components/timeline/timeline';
import { AppDatePipe } from '../../shared/pipes/date-time.pipe';
import { injectCreditorAddress } from '../data/creditor-address';
import { CreditorDebtorApi } from '../data/creditor-debtor.api';
import { CreditorSession } from '../data/creditor-session';
import { CreditorTitlesApi } from '../data/creditor-titles.api';
import { CreditorTour } from '../data/creditor-tour';
import {
  CreditorDebtorAnalysis,
  CreditorDebtorEventType,
  CreditorDebtorPeriod,
  CreditorDebtorTimelineFilter,
  CreditorDebtorTimelineItem,
  CreditorPermission,
  CreditorTitleListItem,
} from '../data/creditor.models';
import {
  DEBTOR_EVENT_TYPES,
  DEBTOR_PERIODS,
  DEBTOR_TYPE_LABELS,
  businessToday,
  debtorEventIcon,
  debtorEventLink,
  debtorEventText,
  debtorRequestSituation,
  groupByMonth,
} from '../data/debtor-timeline';
import { titleSituationDetail } from '../data/title-situation';

const QUOTA = 'creditor_portal.debtor_analysis_quota';
const CREDITOR_QUOTA = 'creditor_portal.debtor_analysis_creditor_quota';
const BUSY = 'creditor_portal.busy';
const VIEW_EXPIRED = 'creditor_portal.debtor_view_expired';
const NAME_QUOTA = 'creditor_portal.debtor_name_quota';
const ALL_TYPES = DEBTOR_EVENT_TYPES.map((t) => t.type);

/** Página da linha do tempo já mostrada (o cursor com que foi pedida, para "Tentar novamente" pedir a mesma). */
interface TimelinePage {
  cursor: string | null;
  items: CreditorDebtorTimelineItem[];
  next: string | null;
  unavailable: CreditorDebtorEventType[];
}

/** Lê o filtro da linha do tempo da URL (tipos, período, datas e carteira; cursor nunca vai para a URL). */
export function filterFromQuery(q: { get(name: string): string | null }): CreditorDebtorTimelineFilter {
  const types = (q.get('tipos') ?? '').split(',').filter((t): t is CreditorDebtorEventType => (ALL_TYPES as string[]).includes(t));
  const raw = q.get('periodo');
  const period: CreditorDebtorPeriod = raw === 'tudo' ? 'ALL' : raw === 'datas' ? 'CUSTOM' : 'LAST_12_MONTHS';
  const date = (v: string | null) => (v && /^\d{4}-\d{2}-\d{2}$/.test(v) ? v : null);
  return { types, period, from: period === 'CUSTOM' ? date(q.get('de')) : null, to: period === 'CUSTOM' ? date(q.get('ate')) : null,
    portfolioId: q.get('carteira') || null };
}

/**
 * Ficha "Devedor" do portal do credor (ADR 0020), aberta a partir de um título: o devedor visto pelo credor — só os
 * títulos e os fatos deste credor. Cabeçalho com o documento mascarado e "Mostrar nome" (a mesma consulta registrada do
 * título), quatro indicadores, os títulos do devedor e a linha do tempo por mês com filtros na URL. A abertura conta no
 * limite diário da pessoa e do time e fica registrada; o passe da abertura fica só na memória da tela.
 */
@Component({
  selector: 'app-creditor-debtor',
  imports: [RouterLink, FormsModule, NgTemplateOutlet, Amount, AppDatePipe, EmptyState, Icon, KpiCard, Skeleton, StatusChip, Timeline,
    TimelineItem],
  template: `
    <nav aria-label="Trilha">
      <ol class="breadcrumb">
        <li class="breadcrumb-item"><a [routerLink]="address.path('titulos')">Títulos</a></li>
        <li class="breadcrumb-item"><a [routerLink]="address.path('titulos', id())">{{ anchorLabel() }}</a></li>
        <li class="breadcrumb-item active" aria-current="page">Devedor</li>
      </ol>
    </nav>

    @if (analysis.isLoading() && !current()) {
      <app-skeleton variant="card" />
    } @else if (analysis.error() && !current()) {
      <section class="app-card">
        @switch (openError()) {
          @case ('not-found') {
            <app-empty-state tone="error" icon="card-list" title="Ficha do devedor indisponível."
                             message="O título não foi encontrado ou os dados do titular foram eliminados.">
              <a class="btn btn-outline-secondary" [routerLink]="address.path('titulos', id())">Abrir o título</a>
              <a class="btn btn-outline-secondary" [routerLink]="address.path('titulos')">Voltar aos títulos</a>
            </app-empty-state>
          }
          @case ('quota') {
            <app-empty-state tone="error" icon="hourglass" title="Limite diário atingido."
                             [message]="quotaText()">
              <a class="btn btn-outline-secondary" [routerLink]="address.path('titulos', id())">Voltar ao título</a>
            </app-empty-state>
          }
          @case ('busy') {
            <app-empty-state tone="error" icon="hourglass" title="A ficha não abriu agora."
                             message="Outras fichas do seu time estão abrindo neste momento. Tente de novo em alguns segundos; esta tentativa não contou no limite diário.">
              <button class="btn btn-outline-secondary" type="button" (click)="analysis.reload()">Tentar novamente</button>
            </app-empty-state>
          }
          @default {
            <app-empty-state tone="error" icon="exclamation-circle" title="Não foi possível abrir a ficha do devedor."
                             message="Verifique sua conexão e tente de novo. Se continuar, avise a assessoria.">
              <button class="btn btn-outline-secondary" type="button" (click)="analysis.reload()">Tentar novamente</button>
            </app-empty-state>
          }
        }
      </section>
    }

    @if (current(); as a) {
      <header class="app-page-header" data-tour="creditor-debtor-header">
        <div class="app-page-header__text">
          <h1 #pageTitle class="app-page-header__title" tabindex="-1">Devedor</h1>
          <p class="app-page-header__subtitle mb-0">
            @if (nameShown(); as n) {
              @if (n) { <span class="fw-semibold">{{ n }}</span> · }
            }
            {{ a.documentMasked ? (a.company ? 'CNPJ ' : 'CPF ') + a.documentMasked : 'Documento não informado' }}
            · {{ a.company ? 'Pessoa jurídica' : 'Pessoa física' }}
          </p>
        </div>
        <div class="app-page-header__actions d-flex flex-wrap gap-2">
          <button class="btn btn-outline-secondary" type="button" (click)="tour.start()"><app-icon name="signpost" /> Conhecer a tela</button>
          @if (a.canShowDebtorName && nameShown() === undefined) {
            <button class="btn btn-outline-secondary" type="button" (click)="showName()" [disabled]="nameBusy()" aria-describedby="cdv-name-note">
              <app-icon name="person" /> Mostrar nome
            </button>
          } @else if (nameShown()) {
            <button class="btn btn-outline-secondary" type="button" (click)="hideName()"><app-icon name="eye-slash" /> Ocultar nome</button>
          }
          @if (canSend()) {
            <!-- nova aba, como os fatos (decisões 2024 e 2026): a ficha fica onde estava, sem gastar outra abertura -->
            <a class="btn btn-outline-secondary" [routerLink]="address.path('pedidos', 'novo')"
               [queryParams]="{ titulo: a.anchorTitleId, origem: 'devedor' }" target="_blank" rel="noopener">
              <app-icon name="send" /> Enviar instrução <app-icon name="box-arrow-up-right" /><span class="visually-hidden"> (abre em nova aba)</span>
            </a>
          }
        </div>
      </header>
      <p class="app-muted small" id="cdv-name-note">
        Só os títulos e os fatos deste credor. Abrir esta ficha fica registrado e conta no limite diário de fichas de devedor.
        @if (a.canShowDebtorName && nameShown() === undefined) { A consulta do nome também. }
      </p>
      <div aria-live="polite">
        @if (notice(); as n) {
          <div class="alert alert-warning d-flex align-items-start gap-2"><app-icon name="exclamation-triangle" /><span>{{ n }}</span></div>
        }
      </div>
      @if (a.visibleUntil) {
        <p class="alert alert-info" role="note">
          Todos os títulos deste devedor foram devolvidos a você. Os fatos vão até {{ a.visibleUntil | appDate: 'date' }}, dia da devolução.
        </p>
      }

      <section aria-labelledby="cdv-resumo" data-tour="creditor-debtor-kpis">
        <h2 class="visually-hidden" id="cdv-resumo">Resumo</h2>
        <div class="app-kpi-grid">
          <app-kpi-card label="Saldo em aberto" info="creditor.debtor.balance" [manualLink]="false"
                        detail="Títulos em cobrança ou suspensos">
            <app-amount [value]="a.indicators.openBalance" />
          </app-kpi-card>
          <app-kpi-card label="Títulos em cobrança" info="creditor.debtor.titles" [manualLink]="false"
                        [detail]="'de ' + a.indicators.titlesTotal + (a.indicators.titlesTotal === 1 ? ' título' : ' títulos')">
            {{ a.indicators.titlesInCollection }}
          </app-kpi-card>
          <app-kpi-card label="Acordo em vigor" info="creditor.debtor.agreement" [manualLink]="false" variant="text"
                        [detail]="agreementDetail(a)">
            {{ agreementText(a) }}
            @if (agreementLink(a); as l) {
              <a appKpiExtra class="app-subline-link" [routerLink]="l" fragment="acordos" target="_blank" rel="noopener">Ver o
                acordo <app-icon name="box-arrow-up-right" /><span class="visually-hidden"> (abre em nova aba)</span></a>
            }
          </app-kpi-card>
          <app-kpi-card label="Último atendimento" info="creditor.debtor.attended" [manualLink]="false" variant="text"
                        detail="Contato da assessoria com o devedor">
            @if (indicatorDown(a, 'ATTENDANCE')) { Indisponível agora }
            @else if (a.indicators.lastAttendedOn) { {{ a.indicators.lastAttendedOn | appDate: 'date' }} }
            @else { Nenhum }
          </app-kpi-card>
        </div>
      </section>

      <section class="app-card" aria-labelledby="cdv-titulos" data-tour="creditor-debtor-titles">
        <h2 class="app-card__title" id="cdv-titulos">Títulos deste devedor</h2>
        @if (titlesDown().length) {
          <p class="alert alert-warning mb-3" role="note">Parte da situação dos títulos não pôde ser carregada agora: aparece como "Indisponível agora".</p>
        }
        <div class="table-responsive">
          <table class="table table-sm mb-0">
            <caption class="visually-hidden">Títulos do devedor neste credor</caption>
            <thead>
              <tr>
                <th scope="col">Título</th><th scope="col">Situação</th><th scope="col">Vencimento</th>
                <th scope="col" class="text-end">Saldo em aberto</th><th scope="col">Carteira</th>
              </tr>
            </thead>
            <tbody>
              @for (t of titles(); track t.titleId; let i = $index) {
                <tr>
                  <td class="text-nowrap"><a #titleLink [routerLink]="address.path('titulos', t.titleId)" [attr.data-title-index]="i">{{ t.reference }}</a></td>
                  <td>
                    <app-status-chip domain="creditorTitle" [status]="t.situation.code" />
                    @if (detailOf(t); as detail) { <span class="app-subline">{{ detail }}</span> }
                  </td>
                  <td>{{ t.dueDate | appDate: 'date' }}</td>
                  <td class="text-end"><app-amount [value]="t.openBalance" /></td>
                  <td>{{ t.portfolio.name }}</td>
                </tr>
              } @empty {
                <tr><td colspan="5" class="app-muted">Nenhum título deste devedor neste credor.</td></tr>
              }
            </tbody>
          </table>
        </div>
        @if (titlesCursor()) {
          <button class="btn btn-outline-secondary btn-sm mt-2" type="button" (click)="moreTitles()" [disabled]="titlesBusy()">
            Mostrar mais<span class="visually-hidden"> títulos</span>
          </button>
        }
        @if (titlesError(); as e) {
          <div class="alert alert-warning mt-2 mb-0" role="alert">{{ e }}</div>
        }
        @if (titlesExpired()) {
          <ng-container *ngTemplateOutlet="reopenAlert" />
        }
        <p class="visually-hidden" aria-live="polite">{{ titlesAnnouncement() }}</p>
      </section>

      <ng-template #reopenAlert>
        <div class="alert alert-warning d-flex flex-wrap align-items-center gap-2 mt-2 mb-0" role="alert">
          <span>A ficha ficou aberta de um dia para o outro. Para continuar, abra a ficha de novo; a nova abertura conta no limite diário.</span>
          <button #reopenButton class="btn btn-outline-secondary btn-sm" type="button" (click)="reopen()" [disabled]="reopening()">
            {{ reopening() ? 'Abrindo a ficha…' : 'Abrir a ficha de novo' }}
          </button>
        </div>
      </ng-template>

      <section class="app-card" aria-labelledby="cdv-linha">
        <h2 class="app-card__title" id="cdv-linha">O que aconteceu</h2>
        <p class="app-muted small mb-2" id="cdv-nova-aba">Os links dos fatos abrem em nova aba; esta ficha continua onde está.</p>
        <div class="cdv-filters" data-tour="creditor-debtor-filters">
          <fieldset class="mb-2">
            <legend class="form-label small mb-1">Mostrar</legend>
            <div class="d-flex flex-wrap gap-2">
              @for (t of eventTypes; track t.type) {
                <input type="checkbox" class="btn-check" [id]="'cdv-tipo-' + t.type" autocomplete="off"
                       [checked]="isTypeOn(t.type)" [disabled]="isOnlyTypeOn(t.type)" (change)="toggleType(t.type)"
                       [attr.aria-describedby]="isOnlyTypeOn(t.type) ? 'cdv-tipo-nota' : null" />
                <label class="btn btn-outline-secondary btn-sm" [for]="'cdv-tipo-' + t.type">{{ t.label }}</label>
              }
            </div>
            @if (onlyOneType()) {
              <p class="app-muted small mb-0 mt-1" id="cdv-tipo-nota">Ao menos um tipo fica ligado.</p>
            }
          </fieldset>
          <div class="d-flex flex-wrap align-items-end gap-3">
            <fieldset>
              <legend class="form-label small mb-1">Período</legend>
              <div class="btn-group btn-group-sm" role="group">
                @for (p of periods; track p.value) {
                  <input type="radio" class="btn-check" name="cdv-periodo" [id]="'cdv-periodo-' + p.value" autocomplete="off"
                         [checked]="filter().period === p.value" (change)="setPeriod(p.value)" />
                  <label class="btn btn-outline-secondary" [for]="'cdv-periodo-' + p.value">{{ p.label }}</label>
                }
              </div>
            </fieldset>
            @if (filter().period === 'CUSTOM') {
              <div>
                <label class="form-label small mb-1" for="cdv-de">De</label>
                <input class="form-control form-control-sm" type="date" id="cdv-de" [max]="today" [(ngModel)]="fromDraft"
                       [attr.aria-invalid]="datesError() ? 'true' : null" [attr.aria-describedby]="datesError() ? 'cdv-datas-erro' : null" />
              </div>
              <div>
                <label class="form-label small mb-1" for="cdv-ate">Até</label>
                <input class="form-control form-control-sm" type="date" id="cdv-ate" [max]="today" [(ngModel)]="toDraft"
                       [attr.aria-invalid]="datesError() === orderError ? 'true' : null"
                       [attr.aria-describedby]="datesError() === orderError ? 'cdv-datas-erro' : null" />
              </div>
              <button class="btn btn-outline-secondary btn-sm" type="button" (click)="applyDates()">Aplicar</button>
            }
            @if (portfolios().length > 1) {
              <div>
                <label class="form-label small mb-1" for="cdv-carteira">Carteira</label>
                <select class="form-select form-select-sm" id="cdv-carteira" [ngModel]="filter().portfolioId ?? ''"
                        (ngModelChange)="setPortfolio($event)">
                  <option value="">Todas</option>
                  @for (p of portfolios(); track p.id) { <option [value]="p.id">{{ p.name }}</option> }
                </select>
              </div>
            }
          </div>
          @if (datesError(); as e) {
            <p class="text-danger small mt-1 mb-0" id="cdv-datas-erro" role="alert">{{ e }}</p>
          }
        </div>

        <div class="mt-3" data-tour="creditor-debtor-timeline">
          @if (awaitingDates()) {
            <app-empty-state icon="calendar-event" title="Escolha as datas."
                             message="Informe o início do período (e o fim, se quiser) e clique em Aplicar." />
          } @else if (timelineExpired() && !pages().length) {
            <ng-container *ngTemplateOutlet="reopenAlert" />
          } @else if (timelineLoading() && !pages().length) {
            <app-skeleton variant="lines" />
          } @else if (timelineError(); as e) {
            <app-empty-state tone="error" icon="exclamation-circle" title="Não foi possível carregar o que aconteceu." [message]="e">
              <button class="btn btn-outline-secondary" type="button" (click)="retryTimeline()">Tentar novamente</button>
            </app-empty-state>
          } @else {
            <!-- "Carregar mais" só acrescenta ao fim: a posição dentro do mês não muda (track estável) -->
            @for (g of groups(); track g.key) {
              <h3 class="h6 mt-3">{{ g.label }}</h3>
              <app-timeline [label]="'Fatos de ' + g.label.toLowerCase()">
                @for (item of g.items; track $index; let i = $index) {
                  <li app-timeline-item [date]="item.occurredOn" [icon]="iconOf(item)" [attr.data-index]="g.start + i">
                    <span>{{ textOf(item) }}</span>
                    @if (requestSituation(item); as s) { <span class="app-subline">Situação: {{ s }}</span> }
                    @if (linkOf(item); as l) {
                      <!-- linha própria (o espaço entre elementos não é preservado); o título só para o leitor de tela -->
                      <a class="app-subline-link" [routerLink]="l.route" [fragment]="l.fragment ?? undefined" target="_blank"
                         rel="noopener">{{ l.label }} <app-icon name="box-arrow-up-right" /><span class="visually-hidden">{{ l.hidden }}
                        (abre em nova aba)</span></a>
                    }
                  </li>
                }
              </app-timeline>
            } @empty {
              @if (!down().length) {
                <app-empty-state icon="clock-history" [title]="emptyTitle()" [message]="emptyMessage()">
                  @if (offerClear()) {
                    <button class="btn btn-outline-secondary" type="button" (click)="clearFilters()">Ver tudo, sem filtros</button>
                  }
                </app-empty-state>
              }
            }
            @if (timelineExpired()) {
              <!-- passe vencido em "Carregar mais": a lista carregada fica; o aviso entra no lugar do botão -->
              <ng-container *ngTemplateOutlet="reopenAlert" />
            } @else if (down().length) {
              <div class="alert alert-warning d-flex flex-wrap align-items-center gap-2 mt-2" role="alert">
                <span>Não foi possível carregar agora: {{ downText() }}. O restante está na tela.</span>
                <button class="btn btn-outline-secondary btn-sm" type="button" (click)="retryTimeline()" [disabled]="timelineLoading()">Tentar novamente</button>
              </div>
            } @else if (nextCursor()) {
              <button class="btn btn-outline-secondary btn-sm mt-2" type="button" (click)="loadMore()" [disabled]="timelineLoading()">
                Carregar mais<span class="visually-hidden"> fatos</span>
              </button>
            }
          }
          <p class="visually-hidden" aria-live="polite">{{ announcement() }}</p>
        </div>
      </section>
    }
  `,
  styles: `
    .cdv-filters fieldset {
      border: 0;
      padding: 0;
      margin: 0;
    }
    /* o último tipo ligado fica desabilitado, mas continua com cara de ligado */
    .cdv-filters .btn-check:disabled:checked + .btn {
      opacity: 1;
      cursor: default;
    }
  `,
})
export class CreditorDebtorPage {
  private readonly api = inject(CreditorDebtorApi);
  private readonly titlesApi = inject(CreditorTitlesApi);
  private readonly session = inject(CreditorSession);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly injector = inject(Injector);
  protected readonly tour = inject(CreditorTour);
  protected readonly address = injectCreditorAddress(this.route);
  protected readonly eventTypes = DEBTOR_EVENT_TYPES;
  protected readonly periods = DEBTOR_PERIODS;
  /** Hoje no fuso de operação (o mesmo do servidor): limite das datas. */
  protected readonly today = businessToday();
  protected readonly orderError = 'A data de início precisa ser antes da data final.';

  protected readonly id = toSignal(this.route.paramMap.pipe(map((p) => p.get('titleId') ?? '')), { initialValue: '' });
  private readonly query = toSignal(this.route.queryParamMap, { initialValue: this.route.snapshot.queryParamMap });
  protected readonly filter = computed(() => filterFromQuery(this.query()));

  protected readonly analysis = rxResource({ params: () => this.id() || undefined, stream: ({ params }) => this.api.open(params) });
  protected readonly current = computed<CreditorDebtorAnalysis | null>(() => {
    const a = this.analysis.hasValue() ? this.analysis.value() : undefined;
    return a && a.anchorTitleId === this.id() ? a : null;
  });
  protected readonly openError = computed(() => {
    const e = toApiError(this.analysis.error());
    if (e.status === 404) {
      return 'not-found';
    }
    if (e.status === 429 && (e.code === QUOTA || e.code === CREDITOR_QUOTA)) {
      return 'quota';
    }
    return e.status === 429 && e.code === BUSY ? 'busy' : 'other';
  });
  protected readonly quotaText = computed(() => toApiError(this.analysis.error()).code === CREDITOR_QUOTA
    ? 'Seu time chegou ao limite diário de fichas de devedor abertas. Tente de novo amanhã; o título continua disponível.'
    : 'Você chegou ao limite diário de fichas de devedor abertas. Tente de novo amanhã; o título continua disponível.');

  private readonly portfolioList = rxResource({ stream: () => this.titlesApi.portfolios() });
  protected readonly portfolios = computed(() => (this.portfolioList.hasValue() ? this.portfolioList.value() : []));

  // ---------------------------------------------------------------- títulos
  private readonly moreTitleItems = linkedSignal<CreditorDebtorAnalysis | null, CreditorTitleListItem[]>({
    source: () => this.current(), computation: () => [] });
  private readonly moreTitlesCursor = linkedSignal<CreditorDebtorAnalysis | null, string | null | undefined>({
    source: () => this.current(), computation: () => undefined });
  protected readonly titles = computed(() => [...(this.current()?.titles.items ?? []), ...this.moreTitleItems()]);
  protected readonly titlesCursor = computed(() => {
    const more = this.moreTitlesCursor();
    return more === undefined ? (this.current()?.titles.nextCursor ?? null) : more;
  });
  protected readonly titlesDown = computed(() => this.current()?.titles.unavailable ?? []);
  protected readonly titlesBusy = signal(false);
  protected readonly titlesError = signal<string | null>(null);
  /** Trilha com a referência do título de onde a ficha foi aberta (vinda do servidor; mascarada → só "Título"). */
  protected readonly anchorLabel = computed(() => {
    const a = this.current();
    return a?.anchorReference && !a.anchorReferenceMasked ? `Título ${a.anchorReference}` : 'Título';
  });
  protected readonly titlesAnnouncement = signal('');
  /** O passe da abertura venceu ("Mostrar mais" títulos): a tela oferece abrir a ficha de novo, sem recarregar sozinha. */
  protected readonly titlesExpired = signal(false);
  private readonly titleLinks = viewChildren<ElementRef<HTMLElement>>('titleLink');

  // ---------------------------------------------------------------- nome
  /** Nome mostrado a pedido: `undefined` = não consultado; `null` = titular eliminado. Só neste sinal. */
  private readonly shownName = linkedSignal<string, string | null | undefined>({ source: () => this.id(), computation: () => undefined });
  protected readonly nameShown = computed(() => this.shownName());
  protected readonly nameBusy = signal(false);
  protected readonly notice = linkedSignal<string, string | null>({ source: () => this.id(), computation: () => null });
  private readonly pageTitle = viewChild<ElementRef<HTMLElement>>('pageTitle');
  /** "Abrir a ficha de novo": um aviso por seção que encontrou o passe vencido; o foco vai ao da seção onde a pessoa agiu. */
  private readonly reopenButtons = viewChildren<ElementRef<HTMLElement>>('reopenButton');

  // ---------------------------------------------------------------- linha do tempo
  protected readonly pages = signal<TimelinePage[]>([]);
  protected readonly timelineLoading = signal(false);
  protected readonly timelineError = signal<string | null>(null);
  /** O passe da abertura venceu (linha do tempo): mesmo aviso, com "Abrir a ficha de novo". */
  protected readonly timelineExpired = signal(false);
  /** "Abrir a ficha de novo" em andamento: o botão fica visível e desabilitado até a ficha nova chegar. */
  protected readonly reopening = signal(false);
  protected readonly datesError = signal<string | null>(null);
  protected readonly announcement = signal('');
  protected fromDraft = '';
  protected toDraft = '';
  private request: Subscription | null = null;
  /** Posição do primeiro item novo depois de "Carregar mais" (recebe o foco). */
  private focusIndex: number | null = null;
  private readonly timelineItems = viewChildren(TimelineItem, { read: ElementRef });

  protected readonly items = computed(() => this.pages().flatMap((p) => p.items));
  protected readonly groups = computed(() => groupByMonth(this.items()));
  protected readonly nextCursor = computed(() => this.pages().at(-1)?.next ?? null);
  protected readonly down = computed(() => this.pages().at(-1)?.unavailable ?? []);
  protected readonly downText = computed(() => this.down().map((t) => DEBTOR_TYPE_LABELS[t].toLowerCase()).join(', '));
  /** "Escolher datas" sem datas aplicadas: nada a pedir ainda. */
  protected readonly awaitingDates = computed(() => this.filter().period === 'CUSTOM' && !this.filter().from);
  protected readonly onlyOneType = computed(() => this.filter().types.length === 1);
  /** Filtro de verdade: tipos, carteira ou datas ("Tudo" e os 12 meses padrão não contam). */
  protected readonly filtered = computed(() => {
    const f = this.filter();
    return f.types.length > 0 || f.period === 'CUSTOM' || !!f.portfolioId;
  });
  /** "Ver tudo, sem filtros" só quando há o que ampliar: com filtro ou nos 12 meses padrão. */
  protected readonly offerClear = computed(() => this.filtered() || this.filter().period === 'LAST_12_MONTHS');
  protected readonly emptyTitle = computed(() => {
    if (this.filtered()) {
      return 'Nada com estes filtros.';
    }
    return this.filter().period === 'LAST_12_MONTHS' ? 'Nada nos últimos 12 meses.' : 'Nada registrado na cobrança.';
  });
  protected readonly emptyMessage = computed(() => {
    const f = this.filter();
    if (f.types.length > 0 || f.portfolioId) {
      return 'Nenhum fato dos tipos ou da carteira escolhidos neste período. Ligue outros tipos, troque a carteira ou veja tudo.';
    }
    if (f.period === 'CUSTOM') {
      return 'Nenhum fato da cobrança deste devedor no período escolhido. Escolha outro período ou veja tudo.';
    }
    return f.period === 'LAST_12_MONTHS'
      ? 'Nenhum fato da cobrança deste devedor nos últimos 12 meses. Veja tudo para ver os anteriores.'
      : 'Ainda não há fatos da cobrança deste devedor neste credor.';
  });

  constructor() {
    // filtro ou abertura nova: a linha do tempo recomeça da primeira página
    effect(() => {
      const a = this.current();
      const f = this.filter();
      untracked(() => {
        this.fromDraft = f.from ?? '';
        this.toDraft = f.to ?? '';
        this.pages.set([]);
        if (a) {
          this.fetch(a, f, null, false);
        }
      });
    });
    // reabertura concluída (ficha nova ou erro): limpa os avisos; com a ficha nova, o foco vai ao título da página
    effect(() => {
      const status = this.analysis.status();
      if (status !== 'resolved' && status !== 'error') {
        return;
      }
      untracked(() => {
        if (!this.reopening()) {
          return;
        }
        this.reopening.set(false);
        this.timelineExpired.set(false);
        this.titlesExpired.set(false);
        if (status === 'resolved') {
          afterNextRender(() => this.pageTitle()?.nativeElement.focus(), { injector: this.injector });
        }
      });
    });
    inject(DestroyRef).onDestroy(() => this.request?.unsubscribe());
  }

  protected readonly textOf = debtorEventText;
  protected readonly requestSituation = debtorRequestSituation;
  protected readonly iconOf = (item: CreditorDebtorTimelineItem) => debtorEventIcon(item.type);
  protected readonly linkOf = (item: CreditorDebtorTimelineItem) => debtorEventLink(item, this.address.base());
  protected readonly detailOf = (t: CreditorTitleListItem) => titleSituationDetail(t.situation);
  protected readonly indicatorDown = (a: CreditorDebtorAnalysis, part: string) => a.unavailable.includes(part);
  protected readonly canSend = () => this.session.has(CreditorPermission.REQUEST_SEND);

  protected agreementText(a: CreditorDebtorAnalysis): string {
    if (this.indicatorDown(a, 'AGREEMENTS')) {
      return 'Indisponível agora';
    }
    const ag = a.indicators.activeAgreement;
    return ag ? `${ag.paidCount} de ${ag.installmentCount} ${ag.installmentCount === 1 ? 'paga' : 'pagas'}` : 'Nenhum acordo em vigor';
  }

  /** Ficha do título do acordo em vigor (seção "Acordos"), em nova aba como os fatos. */
  protected agreementLink(a: CreditorDebtorAnalysis): string[] | null {
    const titleId = a.indicators.activeAgreement?.titleId;
    return titleId && !this.indicatorDown(a, 'AGREEMENTS') ? this.address.path('titulos', titleId) : null;
  }

  protected agreementDetail(a: CreditorDebtorAnalysis): string | null {
    return a.indicators.activeAgreement && !this.indicatorDown(a, 'AGREEMENTS') ? 'Parcelas do acordo mais recente' : null;
  }

  /** O único tipo ligado não se desliga (sem tipo nenhum a linha do tempo ficaria vazia sem motivo). */
  protected isOnlyTypeOn(type: CreditorDebtorEventType): boolean {
    return this.onlyOneType() && this.filter().types[0] === type;
  }

  protected clearFilters(): void {
    this.datesError.set(null);
    this.navigate({ tipos: null, periodo: 'tudo', de: null, ate: null, carteira: null });
  }

  /** Abre a ficha de novo depois do passe vencido (conta no limite diário; a pessoa decide). */
  protected reopen(): void {
    if (this.reopening()) {
      return;
    }
    this.reopening.set(true);
    this.analysis.reload();
  }

  protected isTypeOn(type: CreditorDebtorEventType): boolean {
    const types = this.filter().types;
    return types.length === 0 || types.includes(type);
  }

  protected toggleType(type: CreditorDebtorEventType): void {
    const on = ALL_TYPES.filter((t) => this.isTypeOn(t));
    const next = on.includes(type) ? on.filter((t) => t !== type) : [...on, type];
    if (next.length === 0) {
      return;
    }
    // todos ligados = sem filtro
    this.navigate({ tipos: next.length === ALL_TYPES.length ? null : ALL_TYPES.filter((t) => next.includes(t)).join(',') });
  }

  protected setPeriod(period: CreditorDebtorPeriod): void {
    this.datesError.set(null);
    if (period === 'CUSTOM') {
      // as datas entram em "Aplicar"; até lá, o período escolhido continua valendo
      this.navigate({ periodo: 'datas', de: null, ate: null });
      return;
    }
    this.navigate({ periodo: period === 'ALL' ? 'tudo' : null, de: null, ate: null });
  }

  protected applyDates(): void {
    if (!this.fromDraft) {
      this.datesError.set('Informe a data de início.');
      return;
    }
    if (this.toDraft && this.toDraft < this.fromDraft) {
      this.datesError.set(this.orderError);
      return;
    }
    this.datesError.set(null);
    this.navigate({ periodo: 'datas', de: this.fromDraft, ate: this.toDraft || null });
  }

  protected setPortfolio(id: string): void {
    this.navigate({ carteira: id || null });
  }

  protected loadMore(): void {
    const a = this.current();
    const next = this.nextCursor();
    if (a && next) {
      this.fetch(a, this.filter(), next, true);
    }
  }

  /** "Tentar novamente": a mesma página (o mesmo cursor), no lugar da que veio incompleta. */
  protected retryTimeline(): void {
    const a = this.current();
    if (!a) {
      return;
    }
    const last = this.pages().at(-1);
    if (last && last.unavailable.length) {
      this.pages.update((p) => p.slice(0, -1));
      this.fetch(a, this.filter(), last.cursor, last.cursor !== null);
      return;
    }
    this.pages.set([]);
    this.fetch(a, this.filter(), null, false);
  }

  private fetch(a: CreditorDebtorAnalysis, f: CreditorDebtorTimelineFilter, cursor: string | null, append: boolean): void {
    // a resposta de um filtro anterior nunca chega depois da troca
    this.request?.unsubscribe();
    this.timelineLoading.set(false);
    this.timelineExpired.set(false);
    if (f.period === 'CUSTOM' && !f.from) {
      // "Escolher datas" sem datas aplicadas: nada a pedir ainda (a tela mostra o próximo passo)
      this.timelineError.set(null);
      this.announcement.set('Escolha as datas e clique em Aplicar.');
      return;
    }
    this.timelineLoading.set(true);
    this.timelineError.set(null);
    const before = this.items().length;
    this.request = this.api.timeline(a.anchorTitleId, a.viewToken, f, cursor)
      .pipe(finalize(() => this.timelineLoading.set(false)))
      .subscribe({
        next: (page) => {
          this.pages.update((p) => [...p, { cursor, items: page.items, next: page.nextCursor, unavailable: page.unavailable }]);
          const total = this.items().length;
          this.announcement.set(`Mostrando ${total} ${total === 1 ? 'fato' : 'fatos'}.`);
          if (append && page.items.length) {
            this.focusIndex = before;
            afterNextRender(() => this.focusNew(), { injector: this.injector });
          }
        },
        error: (err: unknown) => {
          const e = toApiError(err);
          if (e.status === 409 && e.code === VIEW_EXPIRED) {
            // sem reabrir sozinha: a nova abertura conta no limite diário (decisão 2006)
            this.titlesExpired.set(false);
            this.timelineExpired.set(true);
            if (append) {
              // "Carregar mais" saiu da tela: o foco vai para "Abrir a ficha de novo", no mesmo lugar
              afterNextRender(() => this.focusReopen('creditor-debtor-timeline'), { injector: this.injector });
            }
            return;
          }
          this.timelineError.set(e.status === 429 ? 'Muitas consultas em pouco tempo. Aguarde um minuto e tente de novo.'
            : userMessage(e));
        },
      });
  }

  /** Foco no "Abrir a ficha de novo" da seção onde a pessoa agiu (títulos ou linha do tempo). */
  private focusReopen(section: string): void {
    this.reopenButtons().map((r) => r.nativeElement)
      .find((b) => b.closest(`[data-tour="${section}"]`) !== null)?.focus();
  }

  private focusNew(): void {
    const index = this.focusIndex;
    this.focusIndex = null;
    const el = this.timelineItems().map((r) => r.nativeElement as HTMLElement).find((e) => e.dataset['index'] === String(index));
    el?.focus();
  }

  protected moreTitles(): void {
    const a = this.current();
    const cursor = this.titlesCursor();
    if (!a || !cursor || this.titlesBusy()) {
      return;
    }
    this.titlesBusy.set(true);
    this.titlesError.set(null);
    this.titlesExpired.set(false);
    const before = this.titles().length;
    this.api.titles(a.anchorTitleId, a.viewToken, cursor)
      .pipe(finalize(() => this.titlesBusy.set(false)))
      .subscribe({
        next: (page) => {
          this.moreTitleItems.update((items) => [...items, ...page.items]);
          this.moreTitlesCursor.set(page.nextCursor);
          const total = this.titles().length;
          this.titlesAnnouncement.set(`Mostrando ${total} ${total === 1 ? 'título' : 'títulos'}.`);
          if (page.items.length) {
            afterNextRender(() => this.focusTitle(before), { injector: this.injector });
          }
        },
        error: (err: unknown) => {
          const e = toApiError(err);
          if (e.status === 409 && e.code === VIEW_EXPIRED) {
            if (this.pages().length) {
              // a lista carregada fica e o aviso passa para os títulos; sem página nenhuma, a linha do tempo continua
              // pedindo para abrir de novo (senão mostraria "nenhum fato" sem ter consultado)
              this.timelineExpired.set(false);
            }
            this.titlesExpired.set(true);
            afterNextRender(() => this.focusReopen('creditor-debtor-titles'), { injector: this.injector });
            return;
          }
          this.titlesError.set(userMessage(e));
        },
      });
  }

  /** Foco no primeiro título novo depois de "Mostrar mais". */
  private focusTitle(index: number): void {
    this.titleLinks().map((r) => r.nativeElement).find((e) => e.dataset['titleIndex'] === String(index))?.focus();
  }

  protected showName(): void {
    if (this.nameBusy() || !this.session.has(CreditorPermission.DEBTOR_NAME_VIEW)) {
      return;
    }
    this.nameBusy.set(true);
    this.notice.set(null);
    this.titlesApi.debtorName(this.id())
      .pipe(finalize(() => this.nameBusy.set(false)))
      .subscribe({
        next: (result) => {
          this.shownName.set(result.name);
          if (!result.name) {
            this.notice.set('Os dados do titular foram eliminados: não há nome para mostrar.');
          }
          afterNextRender(() => this.pageTitle()?.nativeElement.focus(), { injector: this.injector });
        },
        error: (err: unknown) => {
          const e = toApiError(err);
          this.notice.set(e.status === 429 && e.code === NAME_QUOTA
            ? 'Você chegou ao limite diário de consultas de nome. Tente de novo amanhã.'
            : e.status === 429 && e.code === BUSY
              ? 'Outras consultas de nome estão em andamento agora. Tente de novo em alguns segundos; esta tentativa não contou no limite diário.'
              : e.status === 429 ? 'Muitas consultas em pouco tempo. Aguarde um minuto e tente de novo.'
                : e.status === 403 ? 'O seu perfil não consulta o nome do devedor.' : userMessage(e));
        },
      });
  }

  protected hideName(): void {
    this.shownName.set(undefined);
    this.notice.set(null);
    afterNextRender(() => this.pageTitle()?.nativeElement.focus(), { injector: this.injector });
  }

  private navigate(params: Record<string, string | null>): void {
    void this.router.navigate([], { relativeTo: this.route, queryParams: params, queryParamsHandling: 'merge', replaceUrl: true });
  }
}
