import { Component, DestroyRef, computed, effect, inject, input, model, output, signal } from '@angular/core';
import { HELD_TITLE_BADGE, HELD_TITLE_HINT, heldTitles } from '../../payment/data/held-titles';
import { rxResource } from '@angular/core/rxjs-interop';
import { catchError, of } from 'rxjs';
import { NgbDropdownModule, NgbNavModule, NgbTooltip } from '@ng-bootstrap/ng-bootstrap';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../../core/auth/auth.service';
import { Permission } from '../../../core/auth/permission';
import { NotificationService } from '../../../core/notification/notification.service';
import { Amount, formatAmount } from '../../../shared/components/amount/amount';
import { ConfirmService } from '../../../shared/components/confirm-dialog/confirm.service';
import { DocumentDisplay } from '../../../shared/components/document-display/document-display';
import { EmptyState } from '../../../shared/components/empty-state/empty-state';
import { Icon } from '../../../shared/components/icon/icon';
import { StatusChip } from '../../../shared/components/status-chip/status-chip';
import { NameMap, nameMap } from '../../../shared/data/name-map';
import { valueOr } from '../../../shared/data/resource-value';
import { DialogService } from '../../../shared/dialog/dialog.service';
import { AppDatePipe } from '../../../shared/pipes/date-time.pipe';
import { USER_NAMES_BATCH, UserNames } from '../../admin/data/user-names';
import { RESTRICTION_TYPE_LABELS } from '../../compliance/data/compliance.labels';
import { OverdueBadge } from '../../debt/components/overdue-badge';
import { ContactNoveltyBadge } from '../../debt/components/contact-novelty-badge';
import { CaseNegotiation } from '../../negotiation/case/case-negotiation';
import { CaseDealCard } from '../../negotiation/case/case-deal-card';
import { ProposalView } from '../../negotiation/data/agreement.models';
import { CaseConversations } from '../../communication/station/case-conversations';
import { CaseScoreCard } from '../../scoring/case/case-score-card';
import { ContactProfileCard } from '../../scoring/contact/contact-profile-card';
import { DebtorContactsApi, DebtorsApi } from '../../debt/data/debt.api';
import { CONTACT_LABEL_LABELS, CONTACT_TYPE_ICONS, CONTACT_TYPE_LABELS } from '../../debt/data/debt.labels';
import { PaymentReviewAlert } from '../../payment/components/payment-review-alert';
import { PaymentLauncher } from '../../payment/data/payment-launcher';
import { PaymentReviewStatusApi } from '../../payment/data/review-status';
import { InteractionsApi, PromisesApi, TasksApi } from '../data/collection.api';
import { CHANNEL_ICONS, CHANNEL_LABELS, DISPUTE_TYPE_LABELS, TASK_TYPE_LABELS, eligibilityText } from '../data/collection.labels';
import { CaseSheet, InteractionView, PromiseView, SheetContact, SheetTitle, TabulationView, TaskView } from '../data/collection.models';
import { formatLocalDateTime, taskLate, zonedNow } from '../data/collection.rules';
import { ScheduleDialog, ScheduleDialogData } from './schedule-dialog';
import type { OwnEvaluation } from '../../incentive/data/incentive.models';
import { EvaluationLauncher, attendanceDate, ownEvaluationHint, ownEvaluationText } from '../../incentive/quality/evaluation-launcher';
import { VulnerabilityBadge } from '../../compliance/vulnerability/vulnerability-badge';
import { InsolvencyNotice } from '../../debt/components/insolvency-notice';
import { AgreementHistory } from '../../negotiation/agreements/agreement-history';
import { CreditorRequestLink } from '../../creditor-requests/creditor-request-link';

/** Abas da ficha na ordem dos atalhos `Alt + 1…8`. */
export const SHEET_TABS = ['Títulos', 'Contatos', 'Histórico', 'Agenda e promessas', 'Contestações', 'Negociação', 'Conversas', 'Acordos'] as const;
/** Valor de cada aba no parâmetro `?aba=` da URL (mesma ordem de `SHEET_TABS`). */
export const SHEET_TAB_SLUGS = ['titulos', 'contatos', 'historico', 'agenda', 'contestacoes', 'negociacao', 'conversas', 'acordos'] as const;
/** Índice da aba "Conversas" (oculta sem `INBOX_VIEW`). */
export const CONVERSATIONS_TAB = 6;
/** Índice da aba "Acordos" (histórico de acordos do caso; oculta sem `AGREEMENT_VIEW`). */
export const AGREEMENTS_TAB = 7;

/** Aba que a pessoa pode abrir: as ocultas pelo perfil (Conversas, Acordos) voltam para a primeira. */
export function allowedSheetTab(i: number, can: { conversations: boolean; agreements: boolean }): number {
  if ((i === CONVERSATIONS_TAB && !can.conversations) || (i === AGREEMENTS_TAB && !can.agreements)) {
    return 0;
  }
  return i;
}
/** Índice da aba "Negociação" (acordo formalizado e propostas do caso). */
export const NEGOTIATION_TAB = 5;
/** Nome curto da aba no botão "Mais" quando ela está aberta (mesma ordem e tamanho de `SHEET_TABS`; o completo fica no menu, na dica e no rótulo acessível). */
/** Tupla de textos com o mesmo tamanho de `T` (mapeado homomórfico: o compilador recusa nome curto faltando). */
type TabTexts<T extends readonly unknown[]> = { readonly [K in keyof T]: string };
export const SHEET_TAB_SHORT: TabTexts<typeof SHEET_TABS> = ['Títulos', 'Contatos', 'Histórico', 'Agenda', 'Contestações', 'Negociação', 'Conversas', 'Acordos'];
/**
 * Abas sempre à vista (as mais usadas no atendimento); as demais ficam em "Mais N ▾", que mostra o
 * nome curto da aba quando ela está ativa ("Agenda +2 ▾"). Cabe na coluna central a 1366 px sem rolagem lateral.
 */
export const PRIMARY_TABS: readonly number[] = [0, 1, 2, NEGOTIATION_TAB];

/** Índice da aba pelo valor da URL (desconhecido ou ausente = nulo). */
export function tabFromSlug(slug: string | null | undefined): number | null {
  const i = slug ? (SHEET_TAB_SLUGS as readonly string[]).indexOf(slug) : -1;
  return i >= 0 ? i : null;
}

/**
 * Ficha do caso no centro da estação: devedor (documento e contatos mascarados, revelação
 * auditada), posição, elegibilidade e abas com títulos, contatos, histórico, agenda/promessas e
 * contestações/restrições. Reaproveita os componentes da ficha do devedor (atraso, documento,
 * situação, valores).
 */
@Component({
  selector: 'app-case-sheet-panel',
  imports: [
    RouterLink,
    CreditorRequestLink,
    NgbNavModule,
    NgbDropdownModule,
    NgbTooltip,
    Icon,
    Amount,
    DocumentDisplay,
    EmptyState,
    StatusChip,
    AppDatePipe,
    OverdueBadge,
    ContactNoveltyBadge,
    CaseNegotiation,
    CaseConversations,
    CaseScoreCard,
    ContactProfileCard,
    CaseDealCard,
    PaymentReviewAlert,
    VulnerabilityBadge,
    InsolvencyNotice,
    AgreementHistory,
  ],
  templateUrl: './case-sheet-panel.html',
  styleUrl: './case-sheet-panel.scss',
})
export class CaseSheetPanel {
  readonly sheet = input.required<CaseSheet>();
  readonly tabulations = input<readonly TabulationView[]>([]);
  readonly creditors = input.required<NameMap>();
  readonly portfolios = input.required<NameMap>();
  readonly tab = model(0);
  /** Muda quando a estação envia uma mensagem (a aba Conversas recarrega). */
  readonly conversationsRevision = input(0);
  /** Acordo formalizado agora na estação (cartão "Acordo formalizado"). */
  readonly agreementId = input<string | null>(null);
  /** Muda quando a estação cria ou avança uma proposta (cartão e aba Negociação recarregam). */
  readonly dealRevision = input(0);
  /** A ficha mudou (tarefa, promessa): a estação recarrega. */
  readonly changed = output<void>();
  /** "Ficha do devedor": a estação abre o painel lateral. */
  readonly debtorRequested = output<void>();
  /** "Simular" da aba Negociação: a estação abre o simulador no painel lateral. */
  readonly simulateRequested = output<void>();
  /** "Fechar acordo" numa proposta pronta para o aceite. */
  readonly closeRequested = output<ProposalView>();

  private readonly auth = inject(AuthService);
  private readonly debtorsApi = inject(DebtorsApi);
  private readonly contactsApi = inject(DebtorContactsApi);
  private readonly interactionsApi = inject(InteractionsApi);
  private readonly tasksApi = inject(TasksApi);
  private readonly promisesApi = inject(PromisesApi);
  private readonly confirm = inject(ConfirmService);
  private readonly dialog = inject(DialogService);
  private readonly notifications = inject(NotificationService);
  private readonly paymentLauncher = inject(PaymentLauncher);
  private readonly reviewApi = inject(PaymentReviewStatusApi);

  protected readonly tabs = SHEET_TABS;
  protected readonly shortTabs = SHEET_TAB_SHORT;
  protected readonly primaryTabs = PRIMARY_TABS;
  /** Abas recolhidas em "Mais ▾" (Conversas só com `INBOX_VIEW`; Acordos só com `AGREEMENT_VIEW`). */
  protected readonly moreTabs = computed(() =>
    SHEET_TABS.map((_, i) => i).filter(
      (i) =>
        !PRIMARY_TABS.includes(i) &&
        allowedSheetTab(i, { conversations: this.canSeeConversations(), agreements: this.canSeeAgreements() }) === i,
    ),
  );
  protected readonly activeInMore = computed(() => this.moreTabs().includes(this.tab()));
  /** Teclas do menu "Mais" que o `ngbNav` da faixa também escuta: não sobem (o foco iria para a primeira aba). */
  protected keepMenuKeys(event: KeyboardEvent): void {
    if (['ArrowUp', 'ArrowDown', 'Home', 'End'].includes(event.key)) {
      event.stopPropagation();
    }
  }

  /** Dica do botão "Mais": as abas que ele guarda (o rótulo mostra só a ativa ou a contagem). */
  protected readonly moreHint = computed(() => {
    const all = `Mais abas: ${this.moreTabs().map((i) => SHEET_TABS[i]).join(', ')}`;
    return this.activeInMore() ? `Aberta: ${SHEET_TABS[this.tab()]}. ${all}` : all;
  });
  /** Rótulo acessível curto (a lista das abas do menu já é lida pela dica, via `aria-describedby`). */
  protected readonly moreAriaLabel = computed(() =>
    this.activeInMore() ? `Mais abas (aberta: ${SHEET_TABS[this.tab()]})` : `Mais abas (${this.moreTabs().length})`,
  );
  protected readonly channelLabels = CHANNEL_LABELS;
  protected readonly channelIcons = CHANNEL_ICONS;
  protected readonly contactTypes = CONTACT_TYPE_LABELS;
  protected readonly contactIcons = CONTACT_TYPE_ICONS;
  protected readonly contactLabels = CONTACT_LABEL_LABELS;
  protected readonly disputeTypes = DISPUTE_TYPE_LABELS;
  protected readonly taskTypes = TASK_TYPE_LABELS;
  protected readonly restrictionTypes: Record<string, string> = RESTRICTION_TYPE_LABELS;
  protected readonly eligibilityText = eligibilityText;
  protected readonly formatLocal = formatLocalDateTime;

  protected readonly canReveal = computed(() => this.auth.hasPermission(Permission.DEBTOR_SENSITIVE_VIEW));
  protected readonly canViewDebtor = computed(() => this.auth.hasPermission(Permission.DEBTOR_VIEW));
  protected readonly canManageTasks = computed(() => this.auth.hasPermission(Permission.TASK_MANAGE));
  protected readonly canCancelPromise = computed(() => this.auth.hasPermission(Permission.INTERACTION_REGISTER));
  /** Aba "Conversas": só para quem vê a caixa de entrada. */
  protected readonly canSeeConversations = computed(() => this.auth.hasPermission(Permission.INBOX_VIEW));
  /** Aba "Acordos" (histórico de acordos do caso): só para quem consulta acordos. */
  protected readonly canSeeAgreements = computed(() => this.auth.hasPermission(Permission.AGREEMENT_VIEW));
  protected readonly agreementsTab = AGREEMENTS_TAB;
  /** Pix de título avulso; com acordo em vigor, o Pix é da parcela (aba Negociação). */
  protected readonly canPix = computed(() => this.auth.hasPermission(Permission.PAYMENT_INSTRUCTION_CREATE) && this.sheet().collectionCase.status !== 'AGREEMENT');
  protected readonly userId = computed(() => this.auth.user()?.id ?? null);

  protected readonly c = computed(() => this.sheet().collectionCase);
  /** Selo "Estorno em conferência" nos títulos e aviso no caso (H07 parte 3). */
  protected readonly held = heldTitles(() => this.c().debtorId);
  protected readonly heldBadge = HELD_TITLE_BADGE;
  protected readonly heldHint = HELD_TITLE_HINT;
  protected readonly reversalHold = computed(() => this.c().eligibilityReasons.includes('PAYMENT_REVERSAL_HOLD'));
  /** Motivos de inelegibilidade além da retenção (ela tem o aviso próprio, sem repetir; UX-03). */
  protected readonly otherReasons = computed(() => this.c().eligibilityReasons.filter((r) => r !== 'PAYMENT_REVERSAL_HOLD'));
  protected readonly canViewPayments = computed(() => this.auth.hasPermission(Permission.PAYMENT_VIEW));
  protected readonly heldPaymentId = computed(() => [...this.held().values()].find((h) => h.paymentId)?.paymentId ?? null);
  protected readonly debtor = computed(() => this.sheet().debtor);
  protected readonly active = computed(() => this.debtor().status === 'ACTIVE');
  private readonly caseId = computed(() => this.c().id);

  /**
   * Pagamentos informados do devedor no credor aguardando aprovação e recusados recentes (aviso
   * mínimo; o detalhe fica no acordo). Só com `AGREEMENT_VIEW`; falha silenciosa.
   */
  private readonly reviewResource = rxResource({
    params: () =>
      this.auth.hasPermission(Permission.AGREEMENT_VIEW) ? { creditorId: this.c().creditorId, debtorId: this.c().debtorId, caseId: this.c().id } : undefined,
    stream: ({ params }) => this.reviewApi.debtor(params.creditorId, params.debtorId).pipe(catchError(() => of(undefined))),
  });
  protected readonly review = valueOr(this.reviewResource, undefined);

  /** Histórico completo sob demanda (a ficha traz as 10 últimas). */
  protected readonly showAllHistory = signal(false);
  private readonly history = rxResource({
    params: () => (this.showAllHistory() ? this.caseId() : undefined),
    stream: ({ params }) => this.interactionsApi.list(params, { page: 0, size: 100 }),
  });
  protected readonly interactions = computed(() =>
    this.showAllHistory() && this.history.hasValue() ? this.history.value()!.content : this.sheet().recentInteractions,
  );
  protected readonly historyLoading = this.history.isLoading;
  /** Autores das interações (só id → nome, pelo lookup leve de usuários). */
  private readonly authors = nameMap(
    inject(UserNames),
    () => this.interactions().filter((i) => i.actorType === 'USER' && i.operatorId !== this.userId()).map((i) => i.operatorId),
    { batch: USER_NAMES_BATCH },
  );

  /** Histórico de promessas sob demanda. */
  protected readonly showPromises = signal(false);
  private readonly promises = rxResource({
    params: () => (this.showPromises() ? this.caseId() : undefined),
    stream: ({ params }) => this.promisesApi.byCase(params),
  });
  protected readonly promiseHistory = valueOr(this.promises, []);

  /** Valores revelados (somente em memória, nesta tela; descartados ao trocar de caso). */
  protected readonly revealedDocument = signal<string | null>(null);
  protected readonly revealedContacts = signal<ReadonlyMap<string, string>>(new Map());

  protected readonly tabulationNames = computed(() => new Map(this.tabulations().map((t) => [t.code, t.name])));
  protected readonly now = computed(() => zonedNow());

  constructor() {
    effect(() => {
      this.caseId();
      this.revealedDocument.set(null);
      this.revealedContacts.set(new Map());
      this.showAllHistory.set(false);
      this.showPromises.set(false);
    });
    // monitoria: quais interações a própria pessoa já avaliou (o "Avaliar" vira "Avaliado por você")
    effect(() => this.evaluations.trackOwn('INTERACTION', this.interactions().filter((i) => this.evaluable(i)).map((i) => i.id)));
    inject(DestroyRef).onDestroy(() => {
      this.revealedDocument.set(null);
      this.revealedContacts.set(new Map());
    });
  }

  protected amountText(value: number): string {
    return formatAmount(value);
  }

  /** Rótulo da aba no menu "Mais" (com a contagem, como nas abas à vista). */
  protected moreLabel(i: number): string {
    return i === 3 ? `${SHEET_TABS[3]} (${this.sheet().openTasks.length})` : SHEET_TABS[i];
  }

  protected channelText(channel: string): string {
    return (CHANNEL_LABELS as Record<string, string>)[channel] ?? channel;
  }

  protected late(task: TaskView): boolean {
    return taskLate(task, this.now());
  }

  protected operatorText(operatorId: string | null, actorType: string): string {
    if (actorType === 'ASSISTANT') {
      return 'Assistente';
    }
    if (actorType !== 'USER') {
      return 'Sistema';
    }
    if (!operatorId) {
      return 'Operador';
    }
    return operatorId === this.userId() ? 'Você' : this.authors.name(operatorId);
  }

  private readonly evaluations = inject(EvaluationLauncher);

  /** "Avaliar" no histórico: interação registrada por outra pessoa (não o assistente nem o sistema), para quem avalia. */
  protected evaluable(i: InteractionView): boolean {
    return i.actorType === 'USER' && this.evaluations.canEvaluate(i.operatorId);
  }

  /** Avaliação que a própria pessoa já registrou para esta interação (mostra o selo no lugar do botão). */
  protected ownEvaluation(i: InteractionView): OwnEvaluation | null {
    return this.evaluations.ownEvaluation('INTERACTION', i.id);
  }

  protected readonly ownText = ownEvaluationText;
  protected readonly ownHint = ownEvaluationHint;

  /** Monitoria da interação do histórico, com o negociador, a interação e a data preenchidos. */
  protected evaluate(i: InteractionView): void {
    const outcome = this.tabulationNames().get(i.outcomeCode ?? '') ?? i.outcomeCode ?? 'sem tabulação';
    this.evaluations
      .open({
        userId: i.operatorId!,
        userName: this.authors.name(i.operatorId!),
        referenceType: 'INTERACTION',
        referenceId: i.id,
        evaluatedOn: attendanceDate(i.startedAt),
        label: `${CHANNEL_LABELS[i.channel] ?? i.channel} · ${outcome} · ${this.debtor().name}`,
      })
      .subscribe();
  }

  protected revealDocument(): void {
    // a resposta só vale para o caso que pediu: trocado o caso no meio, o documento de outro devedor não aparece
    const caseId = this.caseId();
    this.debtorsApi.revealDocument(this.debtor().id).subscribe((r) => {
      if (this.caseId() === caseId) {
        this.revealedDocument.set(r.document);
      }
    });
  }

  protected revealContact(contact: SheetContact): void {
    this.contactsApi
      .reveal(this.debtor().id, contact.contactId)
      .subscribe((r) => this.revealedContacts.update((m) => new Map(m).set(contact.contactId, r.value)));
  }

  protected hideContact(contact: SheetContact): void {
    this.revealedContacts.update((m) => {
      const next = new Map(m);
      next.delete(contact.contactId);
      return next;
    });
  }

  protected reschedule(task: TaskView): void {
    this.dialog
      .open<ScheduleDialog, ScheduleDialogData, TaskView>(ScheduleDialog, { data: { caseId: task.caseId, task } })
      .afterClosed()
      .subscribe((saved) => saved && this.changed.emit());
  }

  protected complete(task: TaskView): void {
    this.tasksApi.complete(task.id, null).subscribe((done) => {
      this.notifications.success(done.completedOnTime === false ? 'Retorno concluído com atraso.' : 'Retorno concluído.');
      this.changed.emit();
    });
  }

  protected cancelTask(task: TaskView): void {
    this.confirm
      .confirm({
        title: 'Cancelar agendamento',
        message: 'O agendamento deixa de aparecer na agenda e na próxima ação do caso.',
        confirmLabel: 'Cancelar agendamento',
        destructive: true,
        reason: 'required',
        details: [
          { label: 'Tipo', value: TASK_TYPE_LABELS[task.type] },
          { label: 'Horário', value: formatLocalDateTime(task.dueAtLocal) },
        ],
      })
      .subscribe((reason) =>
        this.tasksApi.cancel(task.id, reason).subscribe(() => {
          this.notifications.success('Agendamento cancelado.');
          this.changed.emit();
        }),
      );
  }

  protected cancelPromise(promise: PromiseView): void {
    this.confirm
      .confirm({
        title: 'Cancelar promessa',
        message: 'Use apenas para promessa registrada por engano: o caso volta à negociação.',
        confirmLabel: 'Cancelar promessa',
        destructive: true,
        reason: 'required',
        details: [
          { label: 'Devedor', value: this.debtor().name },
          { label: 'Valor', value: formatAmount(promise.amount) },
          { label: 'Data prometida', value: promise.dueDate.split('-').reverse().join('/') },
        ],
      })
      .subscribe((reason) =>
        this.promisesApi.cancel(promise.id, reason).subscribe(() => {
          this.notifications.success('Promessa cancelada.');
          this.changed.emit();
        }),
      );
  }

  protected pixableTitle(t: SheetTitle): boolean {
    return t.status === 'OPEN' && t.openBalance > 0 && !t.disputeBlocked;
  }

  protected titlePix(t: SheetTitle): void {
    const cs = this.sheet().collectionCase;
    this.paymentLauncher
      .instruction({
        target: {
          kind: 'TITLE',
          creditorId: cs.creditorId,
          titleId: t.titleId,
          label: `Título ${t.externalId}${t.installmentNumber ? '/' + t.installmentNumber : ''}`,
          dueDate: t.dueDate,
          balance: t.openBalance,
        },
        debtorId: this.sheet().debtor.id,
        debtorName: this.sheet().debtor.name,
      })
      .subscribe((created) => {
        if (created?.status === 'PAID') {
          this.changed.emit();
        }
      });
  }
}
