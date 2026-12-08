import { Component, ElementRef, Injector, afterNextRender, computed, effect, inject, linkedSignal, signal, untracked, viewChild } from '@angular/core';
import { rxResource, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { finalize, map } from 'rxjs';
import { toApiError, userMessage } from '../../core/http/problem';
import { Amount } from '../../shared/components/amount/amount';
import { EmptyState } from '../../shared/components/empty-state/empty-state';
import { Icon } from '../../shared/components/icon/icon';
import { Skeleton } from '../../shared/components/skeleton/skeleton';
import { StatusChip } from '../../shared/components/status-chip/status-chip';
import { DialogService } from '../../shared/dialog/dialog.service';
import { AppDatePipe } from '../../shared/pipes/date-time.pipe';
import { CreditorPaymentReportDialog, CreditorPaymentReportDialogData } from '../components/creditor-payment-report-dialog';
import { CreditorSuspendDialog, CreditorSuspendDialogData } from '../components/creditor-suspend-dialog';
import { CreditorRequestDetail } from '../data/creditor-requests.models';
import { injectCreditorAddress } from '../data/creditor-address';
import { PAYMENT_PARAM } from '../data/creditor-awaiting';
import { CreditorSession } from '../data/creditor-session';
import { CreditorTitleSearchMemory } from '../data/creditor-title-search';
import { CreditorTour } from '../data/creditor-tour';
import { CreditorTitlesApi } from '../data/creditor-titles.api';
import {
  CREDITOR_REJECTION_REASON_LABELS,
  CreditorPermission,
  CreditorReportedPayment,
  CreditorTitleDetail,
  CreditorTitleMatch,
  CreditorTitleMovement,
  CreditorTitleSource,
} from '../data/creditor.models';
import { suspendableNow, titleSituationText } from '../data/title-situation';

const UNAVAILABLE_TEXT = 'Não foi possível carregar agora. Tente de novo.';
const NAME_QUOTA = 'creditor_portal.debtor_name_quota';
/** Seções que o endereço pode pedir (fragmento): rolam e recebem o foco depois que a ficha carrega. */
const SECTIONS = new Set(['acordos', 'pagamentos']);
/** Linha da cota presa por outras consultas ao mesmo tempo (SEG-20261207-61): passa em instantes. */
const NAME_BUSY = 'creditor_portal.busy';

/** Grupos dos pagamentos e estornos na ficha, na ordem em que aparecem. */
const MOVEMENT_GROUPS: readonly { key: string; title: string; match: (m: CreditorTitleMovement) => boolean }[] = [
  { key: 'agency', title: 'Recebidos pela assessoria', match: (m) => m.kind === 'PAYMENT' && m.receivedBy === 'AGENCY' },
  { key: 'creditor', title: 'Pagos a você', match: (m) => m.kind === 'PAYMENT' && m.receivedBy === 'CREDITOR' },
  { key: 'reversal', title: 'Estornos', match: (m) => m.kind === 'REVERSAL' || m.kind === 'DISCOUNT_REVERSAL' },
  { key: 'discount', title: 'Descontos', match: (m) => m.kind === 'DISCOUNT' },
];

/** Aviso no topo da ficha; depois da suspensão, com o link para o pedido criado e o atalho da situação do devedor. */
interface TitleNotice {
  ok: boolean;
  text: string;
  request?: { id: string; protocol: string };
  debtorSituation?: boolean;
}

/** Nome do devedor mostrado a pedido: só neste sinal (nunca em URL, storage ou log) e só para o título consultado. */
interface ShownName {
  titleId: string;
  name: string | null;
}

/**
 * Ficha do título no portal do credor: situação na cobrança (com o detalhe e o pagamento informado em análise), dados
 * do título, acordos, pagamentos e estornos (com o link para a linha do demonstrativo), pagamentos informados e
 * contestações. "Informar pagamento" abre o diálogo com o título já conferido; "Mostrar nome" consulta o nome do devedor
 * (registrado e com cota diária). Cada parte que não pôde ser carregada mostra o aviso no lugar, sem derrubar a ficha.
 */
@Component({
  selector: 'app-creditor-title-detail',
  imports: [RouterLink, Amount, AppDatePipe, EmptyState, Icon, Skeleton, StatusChip],
  template: `
    <nav aria-label="Trilha">
      <ol class="breadcrumb">
        <li class="breadcrumb-item"><a [routerLink]="address.path('titulos')" [queryParams]="backParams">Títulos</a></li>
        <li class="breadcrumb-item active" aria-current="page">{{ current() ? 'Título ' + current()!.reference : 'Título' }}</li>
      </ol>
    </nav>
    @if (detail.isLoading() && !current()) {
      <app-skeleton variant="card" />
    } @else if (detail.error() && !current()) {
      <section class="app-card">
        @if (notFound()) {
          <app-empty-state tone="error" icon="card-list" title="Título não encontrado."
                           message="Confira o link recebido ou busque o título pelo número.">
            <a class="btn btn-outline-secondary" [routerLink]="address.path('titulos')" [queryParams]="backParams">Voltar aos títulos</a>
          </app-empty-state>
        } @else {
          <app-empty-state tone="error" icon="exclamation-circle" title="Não foi possível abrir o título."
                           message="Verifique sua conexão e tente de novo. Se continuar, avise a assessoria.">
            <button class="btn btn-outline-secondary" type="button" (click)="detail.reload()">Tentar novamente</button>
          </app-empty-state>
        }
      </section>
    }
    @if (current(); as d) {
      <header class="app-page-header" data-tour="page-header">
        <div class="app-page-header__text">
          <div class="d-flex flex-wrap align-items-center gap-2">
            <h1 #pageTitle class="app-page-header__title" tabindex="-1">Título {{ d.reference }}</h1>
            <app-status-chip domain="creditorTitle" [status]="d.situation.code" />
            @if (d.paymentInReview) {
              <span class="badge rounded-pill text-bg-warning ctd-review">Pagamento informado em análise</span>
            }
          </div>
        </div>
        <div class="app-page-header__actions d-flex flex-wrap gap-2">
          <button class="btn btn-outline-secondary" type="button" (click)="tour.start()"><app-icon name="signpost" /> Conhecer a tela</button>
          @if (canSuspend(d)) {
            <button class="btn btn-outline-danger" type="button" (click)="suspend(d)" data-tour="creditor-title-suspend">
              <app-icon name="pause-circle" /> Suspender cobrança
            </button>
          }
          @if (canSend()) {
            <a class="btn btn-outline-secondary" [routerLink]="address.path('pedidos', 'novo')" [queryParams]="{ titulo: d.titleId }"
               data-tour="creditor-title-instruction">
              <app-icon name="send" /> Enviar instrução
            </a>
          }
          @if (canSeeDebtor(d)) {
            <a class="btn btn-outline-secondary" [routerLink]="address.path('titulos', d.titleId, 'devedor')" data-tour="creditor-title-debtor">
              <app-icon name="person-lines-fill" /> Ver tudo deste devedor
            </a>
          }
          @if (d.paymentReport) {
            <button class="btn btn-primary" type="button" (click)="reportPayment(d.paymentReport)">
              <app-icon name="cash-coin" /> Informar pagamento
            </button>
          }
          @if (d.canShowDebtorName && !nameShown()) {
            <button class="btn btn-outline-secondary" type="button" (click)="showName(d)" [disabled]="nameBusy()"
                    aria-describedby="ctd-name-note">
              <app-icon name="person" /> Mostrar nome
            </button>
          } @else if (nameShown()?.name) {
            <button class="btn btn-outline-secondary" type="button" (click)="hideName()">
              <app-icon name="eye-slash" /> Ocultar nome
            </button>
          }
        </div>
      </header>
      @if (d.canShowDebtorName && !nameShown()) {
        <p class="app-muted small" id="ctd-name-note">A consulta do nome fica registrada e conta no limite diário.</p>
      }
      <div aria-live="polite">
        @if (notice(); as n) {
          <div class="alert d-flex align-items-start gap-2" [class.alert-success]="n.ok" [class.alert-warning]="!n.ok">
            <app-icon [name]="n.ok ? 'check-circle' : 'exclamation-triangle'" />
            <span>{{ n.text }}
              @if (n.request; as r) {
                <a class="d-inline-block" [routerLink]="address.path('pedidos', r.id)">Abrir o pedido {{ r.protocol }}</a>
              }
              @if (n.debtorSituation && canSend()) {
                <span class="d-block mt-1">A situação do devedor é dado sensível: conte o que houve pela instrução própria, que vai
                  só à equipe de conformidade da assessoria.
                  <a [routerLink]="address.path('pedidos', 'novo')" [queryParams]="{ titulo: d.titleId, tema: 'DEBTOR_SITUATION' }">Nova instrução: Situação do devedor</a>
                </span>
              }
            </span>
          </div>
        }
      </div>

      <section class="app-card" aria-labelledby="ctd-resumo" data-tour="creditor-title-summary">
        <h2 class="app-card__title" id="ctd-resumo">Situação na cobrança</h2>
        @if (isDown(d, 'CASES')) {
          <p class="alert alert-warning mb-3" role="note">{{ unavailableText }}</p>
        }
        <dl class="app-definition-list">
          <dt>Situação</dt>
          <dd>
            {{ situationText(d) }}
            @if (d.situation.code === 'NOT_IN_COLLECTION') {
              <span class="app-subline">A assessoria não está cobrando este título agora. Em dúvida, fale com ela.</span>
            }
            @if (d.situation.code === 'SUSPENDED_BY_YOU' && (d.suspensionRequestId || canSend())) {
              <span class="d-flex flex-wrap gap-2 mt-1">
                @if (d.suspensionRequestId) {
                  <a [routerLink]="address.path('pedidos', d.suspensionRequestId)">Ver o pedido da suspensão</a>
                }
                @if (canSend()) {
                  <a [routerLink]="address.path('pedidos', 'novo')" [queryParams]="{ titulo: d.titleId, tema: 'RESUME' }">Pedir a retomada</a>
                }
              </span>
            }
          </dd>
          @if (d.lastContactOn) {
            <dt>Último contato em</dt>
            <dd>{{ d.lastContactOn | appDate: 'date' }}</dd>
          }
          <dt>Devedor</dt>
          <dd>
            @if (d.masked) {
              <span class="fst-italic">Dados do titular eliminados</span>
            } @else if (nameShown(); as n) {
              @if (n.name) { {{ n.name }} } @else { <span class="fst-italic">Dados do titular eliminados</span> }
            } @else {
              {{ d.documentMasked ? 'Documento ' + d.documentMasked : '—' }}
            }
          </dd>
          @if (nameShown() && d.documentMasked) {
            <dt>Documento</dt>
            <dd>{{ d.documentMasked }}</dd>
          }
          @if (d.contractReference) {
            <dt>Contrato</dt>
            <dd>{{ d.contractReference }}</dd>
          }
          @if (d.installmentNumber !== null) {
            <dt>Parcela</dt>
            <dd>{{ d.installmentNumber }}</dd>
          }
          <dt>Vencimento</dt>
          <dd>{{ d.dueDate | appDate: 'date' }}</dd>
          <dt>Valor original</dt>
          <dd><app-amount [value]="d.principal" /></dd>
          <dt>Saldo em aberto</dt>
          <dd><app-amount [value]="d.openBalance" /></dd>
          <dt>Carteira</dt>
          <dd>{{ d.portfolio.name }}</dd>
        </dl>
      </section>

      <section class="app-card" id="acordos" aria-labelledby="ctd-acordos">
        <h2 class="app-card__title" id="ctd-acordos" tabindex="-1">Acordos</h2>
        @if (isDown(d, 'AGREEMENTS')) {
          <p class="alert alert-warning mb-0" role="note">{{ unavailableText }}</p>
        } @else {
          @for (a of d.agreements; track $index) {
            <article class="ctd-item">
              <div class="d-flex flex-wrap align-items-center gap-2">
                <h3 class="h6 mb-0">Acordo de {{ a.createdOn | appDate: 'date' }}</h3>
                <app-status-chip domain="creditorAgreement" [status]="a.status" />
              </div>
              <p class="mb-1">
                <app-amount [value]="a.total" /> em {{ a.installmentCount }} {{ a.installmentCount === 1 ? 'parcela' : 'parcelas' }}
                · {{ a.paidCount }} {{ a.paidCount === 1 ? 'paga' : 'pagas' }}
                @if (a.overdueCount) {
                  · <span class="ctd-late">{{ a.overdueCount }} em atraso</span>
                }
              </p>
              @if (a.discountAmount > 0) {
                <p class="app-subline mb-1">Desconto concedido: <app-amount [value]="a.discountAmount" /></p>
              }
              @if (a.next; as n) {
                <p class="app-subline mb-0">Próxima parcela: nº {{ n.number }}, <app-amount [value]="n.amount" /> em {{ n.dueDate | appDate: 'date' }}</p>
              }
            </article>
          } @empty {
            <p class="app-muted mb-0">Nenhum acordo para este título.</p>
          }
        }
      </section>

      <section class="app-card" id="pagamentos" aria-labelledby="ctd-movimentos" data-tour="creditor-title-movements">
        <h2 class="app-card__title" id="ctd-movimentos" tabindex="-1">Pagamentos e estornos</h2>
        @if (isDown(d, 'MOVEMENTS')) {
          <p class="alert alert-warning mb-0" role="note">{{ unavailableText }}</p>
        } @else {
          @for (g of movementGroups(d); track g.key) {
            <h3 class="h6 mt-2">{{ g.title }}</h3>
            <div class="table-responsive">
              <table class="table table-sm mb-2">
                <caption class="visually-hidden">{{ g.title }}</caption>
                <thead>
                  <tr>
                    <th scope="col">Data</th><th scope="col">Tipo</th><th scope="col" class="text-end">Valor</th><th scope="col">Demonstrativo</th>
                  </tr>
                </thead>
                <tbody>
                  @for (m of g.items; track $index) {
                    <tr>
                      <td>
                        {{ m.occurredOn | appDate: 'date' }}
                        @if (m.paidOn && m.paidOn !== m.occurredOn) {
                          <span class="app-subline">Pago em {{ m.paidOn | appDate: 'date' }}</span>
                        }
                      </td>
                      <td><app-status-chip domain="creditorMovement" [status]="m.kind" /></td>
                      <td class="text-end"><app-amount [value]="m.amount" /></td>
                      <td>
                        @if (m.statementId) {
                          <a [routerLink]="address.path('prestacao-de-contas', m.statementId)"
                             [queryParams]="m.movementId ? { 'mov-linha': m.movementId } : null">
                            Demonstrativo{{ m.statementSequence !== null ? ' nº ' + m.statementSequence : '' }}
                          </a>
                        } @else {
                          <span class="app-muted">Entra no próximo demonstrativo</span>
                        }
                      </td>
                    </tr>
                  }
                </tbody>
              </table>
            </div>
          } @empty {
            <p class="app-muted mb-0">Nenhum pagamento, estorno ou desconto neste título.</p>
          }
        }
      </section>

      <section class="app-card" aria-labelledby="ctd-informados">
        <h2 class="app-card__title" id="ctd-informados">Pagamentos que você informou</h2>
        @if (isDown(d, 'PAYMENTS')) {
          <p class="alert alert-warning mb-0" role="note">{{ unavailableText }}</p>
        } @else {
          @for (p of d.reportedPayments; track p.id) {
            <article class="ctd-item">
              <div class="d-flex flex-wrap align-items-center gap-2">
                <a [routerLink]="address.path('pagamentos')" [queryParams]="paymentQuery(p.id)">
                  <app-amount [value]="p.amount" /> pago em {{ p.paidOn | appDate: 'date' }}
                </a>
                <app-status-chip domain="creditorPayment" [status]="p.status" />
              </div>
              <p class="app-subline mb-0">
                Informado em {{ p.informedAt | appDate: 'date' }}
                @if (p.decidedAt) { · analisado em {{ p.decidedAt | appDate: 'date' }} }
                @if (p.rejectionReason) { · {{ rejectionLabels[p.rejectionReason] }} }
              </p>
            </article>
          } @empty {
            <p class="app-muted mb-0">Nenhum pagamento informado em análise ou recusado.</p>
          }
        }
      </section>

      <section class="app-card" aria-labelledby="ctd-contestacoes">
        <h2 class="app-card__title" id="ctd-contestacoes">Contestações</h2>
        @if (isDown(d, 'DISPUTES')) {
          <p class="alert alert-warning mb-0" role="note">{{ unavailableText }}</p>
        } @else {
          @for (c of d.disputes; track $index) {
            <article class="ctd-item d-flex flex-wrap align-items-center gap-2">
              @if (c.disputeId) {
                <a [routerLink]="address.path('contestacoes', c.disputeId)">O devedor contestou a cobrança</a>
              } @else {
                <span>O devedor contestou a cobrança</span>
              }
              <app-status-chip domain="creditorTitleDispute" [status]="c.situation" />
              <span class="app-muted">em {{ c.openedOn | appDate: 'date' }}</span>
            </article>
          } @empty {
            <p class="app-muted mb-0">Nenhuma contestação neste título.</p>
          }
        }
      </section>
    }
  `,
  styles: `
    .ctd-item {
      padding: var(--app-space-2) 0;
    }
    .ctd-item + .ctd-item {
      border-top: var(--bs-border-width) solid var(--app-border);
    }
    .ctd-late {
      font-weight: var(--app-weight-semibold);
      color: var(--app-danger-fg);
    }
  `,
})
export class CreditorTitleDetailPage {
  private readonly api = inject(CreditorTitlesApi);
  private readonly dialog = inject(DialogService);
  private readonly session = inject(CreditorSession);
  private readonly route = inject(ActivatedRoute);
  private readonly injector = inject(Injector);
  protected readonly tour = inject(CreditorTour);
  protected readonly address = injectCreditorAddress(this.route);
  /** Filtros da última busca (o termo fica só na memória da aba e a lista o recupera de lá). */
  protected readonly backParams = inject(CreditorTitleSearchMemory).backParams();
  private readonly id = toSignal(this.route.paramMap.pipe(map((p) => p.get('titleId') ?? '')), { initialValue: '' });
  protected readonly detail = rxResource({ params: () => this.id() || undefined, stream: ({ params }) => this.api.get(params) });
  protected readonly current = computed(() => {
    const d = this.detail.hasValue() ? this.detail.value() : undefined;
    return d && d.titleId === this.id() ? d : null;
  });
  protected readonly notFound = computed(() => toApiError(this.detail.error()).status === 404);
  protected readonly unavailableText = UNAVAILABLE_TEXT;
  protected readonly rejectionLabels = CREDITOR_REJECTION_REASON_LABELS;
  protected readonly notice = linkedSignal<string, TitleNotice | null>({ source: () => this.id(), computation: () => null });
  /** Nome consultado: some ao trocar de título (e nunca sai deste sinal). */
  private readonly shownName = linkedSignal<string, ShownName | null>({ source: () => this.id(), computation: () => null });
  protected readonly nameShown = computed(() => {
    const n = this.shownName();
    return n && n.titleId === this.id() ? n : null;
  });
  protected readonly nameBusy = signal(false);
  private readonly pageTitle = viewChild<ElementRef<HTMLElement>>('pageTitle');
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  /** Seção pedida no endereço (ex.: "#acordos" vindo da ficha "Devedor"). */
  private readonly fragment = toSignal(this.route.fragment, { initialValue: this.route.snapshot.fragment });
  /** Título e seção já focados: recarregar a ficha (ex.: depois de "Mostrar nome" ou de uma ação) não move o foco. */
  private handledSection: string | null = null;

  constructor() {
    // a ficha carrega depois da navegação: só então a seção existe para rolar e receber o foco (sem anchorScrolling
    // global, que rolaria antes do conteúdo chegar)
    effect(() => {
      const d = this.current();
      const fragment = this.fragment();
      if (!d || !fragment || !SECTIONS.has(fragment)) {
        if (!fragment) {
          // sair da seção e voltar a ela na mesma tela leva o foco de novo
          this.handledSection = null;
        }
        return;
      }
      const key = `${d.titleId}#${fragment}`;
      if (key === this.handledSection) {
        return;
      }
      this.handledSection = key;
      untracked(() => afterNextRender(() => this.focusSection(fragment), { injector: this.injector }));
    });
  }

  private focusSection(fragment: string): void {
    const section = this.host.nativeElement.querySelector<HTMLElement>(`#${fragment}`);
    const heading = section?.querySelector<HTMLElement>('h2');
    if (!section || !heading) {
      return;
    }
    section.scrollIntoView?.({ block: 'start' });
    heading.focus({ preventScroll: true });
  }

  protected readonly situationText = (d: CreditorTitleDetail) => titleSituationText(d.situation);
  protected readonly isDown = (d: CreditorTitleDetail, source: CreditorTitleSource) => d.unavailable.includes(source);
  protected readonly paymentQuery = (id: string) => ({ [PAYMENT_PARAM]: id });
  protected movementGroups(d: CreditorTitleDetail) {
    return MOVEMENT_GROUPS
      .map((g) => ({ key: g.key, title: g.title, items: d.movements.filter(g.match) }))
      .filter((g) => g.items.length > 0);
  }

  protected showName(d: CreditorTitleDetail): void {
    if (this.nameBusy() || !this.session.has(CreditorPermission.DEBTOR_NAME_VIEW)) {
      return;
    }
    const titleId = d.titleId;
    this.nameBusy.set(true);
    this.notice.set(null);
    this.api.debtorName(titleId)
      .pipe(finalize(() => this.nameBusy.set(false)))
      .subscribe({
        next: (result) => {
          this.shownName.set({ titleId, name: result.name });
          // o aviso diz onde o nome apareceu, sem repeti-lo; o botão vira "Ocultar nome" e o foco vai ao título da ficha
          this.notice.set(result.name
            ? { ok: true, text: 'Nome do devedor exibido em "Situação na cobrança". A consulta ficou registrada.' }
            : { ok: false, text: 'Os dados do titular foram eliminados: não há nome para mostrar.' });
          afterNextRender(() => this.pageTitle()?.nativeElement.focus(), { injector: this.injector });
        },
        error: (err: unknown) => {
          const e = toApiError(err);
          this.notice.set({ ok: false, text: e.status === 429 && e.code === NAME_QUOTA
            ? 'Você chegou ao limite diário de consultas de nome. Tente de novo amanhã.'
            : e.status === 429 && e.code === NAME_BUSY
              ? 'Outras consultas de nome estão em andamento agora. Tente de novo em alguns segundos; esta tentativa não contou no limite diário.'
            : e.status === 429 ? 'Muitas consultas em pouco tempo. Aguarde um minuto e tente de novo.'
              : e.status === 404 ? 'Este título não está mais disponível.'
                : e.status === 403 ? 'O seu perfil não consulta o nome do devedor.'
                  : userMessage(e) });
        },
      });
  }

  /** Tira o nome da tela, sem nova consulta (mostrar de novo é uma nova consulta registrada). */
  protected hideName(): void {
    this.shownName.set(null);
    this.notice.set(null);
    afterNextRender(() => this.pageTitle()?.nativeElement.focus(), { injector: this.injector });
  }

  /** Pode suspender na hora (o servidor confere de novo a permissão, o título e o caso). */
  protected canSuspend(d: CreditorTitleDetail): boolean {
    return this.can(CreditorPermission.TITLE_SUSPEND) && suspendableNow(d);
  }

  protected readonly canSend = () => this.can(CreditorPermission.REQUEST_SEND);
  /** Ficha "Devedor" (ADR 0020): só com a permissão e com o titular não eliminado (o servidor confere de novo). */
  protected readonly canSeeDebtor = (d: CreditorTitleDetail) => !d.masked && this.can(CreditorPermission.DEBTOR_ANALYSIS_VIEW);

  private can(permission: string): boolean {
    return this.session.has(permission);
  }

  protected suspend(d: CreditorTitleDetail): void {
    const agreementInForce = d.agreements.some((a) => a.status === 'FORMALIZED' || a.status === 'IN_PAYMENT');
    this.dialog
      .open<CreditorSuspendDialog, CreditorSuspendDialogData, CreditorRequestDetail>(CreditorSuspendDialog,
        { data: { titleId: d.titleId, reference: d.reference, agreementInForce, titleSuspended: !!d.titleSuspended } })
      .afterClosed()
      .subscribe((saved) => {
        if (saved) {
          this.notice.set({ ok: true, text: 'Cobrança suspensa. A assessoria foi avisada e confirma a leitura no pedido.',
            request: { id: saved.item.id, protocol: saved.item.protocol },
            debtorSituation: saved.reasonCode === 'DEBTOR_SITUATION' });
          this.detail.reload();
        }
      });
  }

  protected reportPayment(title: CreditorTitleMatch): void {
    this.dialog
      .open<CreditorPaymentReportDialog, CreditorPaymentReportDialogData, CreditorReportedPayment>(CreditorPaymentReportDialog,
        { data: { titles: [title] } })
      .afterClosed()
      .subscribe((saved) => {
        if (saved) {
          this.notice.set({ ok: true, text: 'Pagamento enviado para análise da assessoria. Ele aparece em "Pagamentos que você informou", abaixo.' });
          this.detail.reload();
        }
      });
  }
}
