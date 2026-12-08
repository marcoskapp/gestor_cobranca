import { Component, computed, effect, inject, input, viewChild } from '@angular/core';
import { HELD_TITLE_BADGE, HELD_TITLE_HINT, heldTitles } from '../../../payment/data/held-titles';
import { NavigationHistory } from '../../../../core/layout/breadcrumbs/navigation-history';
import { urlTab } from '../../../../shared/data/url-state';
import { rxResource } from '@angular/core/rxjs-interop';
import { Router, RouterLink } from '@angular/router';
import { Observable, catchError, map, of } from 'rxjs';
import { AuthService } from '../../../../core/auth/auth.service';
import { Permission } from '../../../../core/auth/permission';
import { BreadcrumbService } from '../../../../core/layout/breadcrumbs/breadcrumbs';
import { NotificationService } from '../../../../core/notification/notification.service';
import { Amount, formatAmount } from '../../../../shared/components/amount/amount';
import { ConfirmService } from '../../../../shared/components/confirm-dialog/confirm.service';
import { EmptyState } from '../../../../shared/components/empty-state/empty-state';
import { PageHeader } from '../../../../shared/components/page-header/page-header';
import { Skeleton } from '../../../../shared/components/skeleton/skeleton';
import { StatusChip } from '../../../../shared/components/status-chip/status-chip';
import { nameMap } from '../../../../shared/data/name-map';
import { valueOr } from '../../../../shared/data/resource-value';
import { AppDatePipe } from '../../../../shared/pipes/date-time.pipe';
import { TITLE_MANUAL_ACTIONS, describeStatus } from '../../../../shared/status/status';
import { CreditorNames, PortfolioNames } from '../../../organization/data/organization.lookups';
import { OriginContractsApi, TitlesApi } from '../../data/debt.api';
import { OverdueBadge } from '../../components/overdue-badge';
import { CANCELLATION_REASON_LABELS, INSTRUMENT_TYPE_LABELS, titleLabel } from '../../data/debt.labels';
import { DebtorNames } from '../../data/debt.lookups';
import { TitleView, CancellationReason } from '../../data/debt.models';
import { TitleBalance } from '../title-ledger/title-balance';
import { TitleLedger } from '../title-ledger/title-ledger';
import { TitleOwnership } from '../title-ledger/title-ownership';
import { TitlePrescription } from '../title-ledger/title-prescription';
import { TitleTransfer, TitleTransferData } from '../title-transfer/title-transfer';
import { Icon } from '../../../../shared/components/icon/icon';
import { DialogService } from '../../../../shared/dialog/dialog.service';
import { creditorReasonOutsideRequest, creditorSuspensionDetails } from '../../../creditor-requests/creditor-instructions.models';
import { CreditorRequestLink } from '../../../creditor-requests/creditor-request-link';
import {
  CreditorReleaseDialog,
  CreditorReleaseDialogData,
  CreditorReleaseReason,
} from '../../../../shared/components/creditor-release-dialog/creditor-release-dialog';
import { NgbNavModule } from '@ng-bootstrap/ng-bootstrap';
import { TitleAmountDialog, TitleAmountDialogData } from '../title-amount/title-amount-dialog';
import { TitleCancelDialog, TitleCancelDialogData, TitleCancelResult } from './title-cancel-dialog';
import { TitleAmountHistory } from '../title-amount/title-amount-history';
import { AmountAdjustmentView } from '../../data/debt.models';
import { KpiCard } from '../../../../shared/components/kpi-card/kpi-card';
import { MoreAction, MoreActions } from '../../../../shared/components/more-actions/more-actions';
import { TabsMore } from '../../../../shared/components/tabs-more/tabs-more';
import { RelatedRecords } from '../../../../shared/components/related-records/related-records';
import { RelatedRecord } from '../../../../shared/components/related-records/related-targets';
import { activeCases, debtorLinks } from '../../data/debtor-links';

type ManualAction = 'suspend' | 'reactivate' | 'cancel' | 'return';

/** Detalhe do título: dados, saldo por componente, razão, titularidade e ações de ciclo de vida. */
@Component({
  selector: 'app-title-detail',
  imports: [TabsMore, RouterLink, PageHeader, StatusChip, Skeleton, EmptyState, Amount, AppDatePipe, TitleBalance, TitleLedger, TitleOwnership, TitlePrescription, TitleAmountHistory, OverdueBadge, Icon, NgbNavModule, KpiCard, MoreActions, RelatedRecords, CreditorRequestLink],
  templateUrl: './title-detail.html',
  styleUrl: '../../debt.scss',
})
export class TitleDetail {
  /** Volta para a lista com os filtros e a página de quando o usuário saiu dela. */
  protected readonly history = inject(NavigationHistory);
  readonly id = input.required<string>();
  /** `?acao=cancelar&motivo=…`: abre a confirmação do cancelamento com o motivo sugerido (atalho da contestação procedente). */
  readonly acao = input<string | undefined>();
  readonly motivo = input<string | undefined>();
  /** `&codigo=…`: motivo padronizado sugerido pelo atalho (ex.: PRODUCT_RETURN quando o credor aceitou a devolução). */
  readonly codigo = input<string | undefined>();
  /** `?acao=corrigir-valor&contestacao=<id>`: abre a correção do valor vinculada à contestação procedente. */
  readonly contestacao = input<string | undefined>();
  private shortcutHandled = false;
  private readonly router = inject(Router);

  private readonly api = inject(TitlesApi);
  private readonly auth = inject(AuthService);
  private readonly confirm = inject(ConfirmService);
  private readonly dialog = inject(DialogService);
  private readonly notifications = inject(NotificationService);
  private readonly breadcrumbs = inject(BreadcrumbService);
  /** Aba ativa na URL (`?aba=`): voltar para a ficha reabre a mesma aba. */
  protected readonly tab = urlTab(['saldo', 'razao', 'prescricao', 'correcoes', 'titularidade'], 'saldo');

  protected readonly title = rxResource({ params: () => this.id(), stream: ({ params }) => this.api.get(params) });
  protected readonly current = valueOr(this.title, undefined);
  /** Aviso "Estorno em conferência" (H07 parte 3). */
  protected readonly held = heldTitles(() => this.current()?.debtorId);
  protected readonly heldBadge = HELD_TITLE_BADGE;
  protected readonly heldHint = HELD_TITLE_HINT;
  protected readonly canViewPayments = computed(() => this.auth.hasPermission(Permission.PAYMENT_VIEW));

  private readonly contractsApi = inject(OriginContractsApi);
  /** Contrato de origem (produto e instrumento); indisponível não impede a tela. */
  protected readonly contract = rxResource({
    params: () => this.current()?.originContractId ?? undefined,
    stream: ({ params }) => this.contractsApi.get(params).pipe(catchError(() => of(null))),
  });
  protected readonly contractView = valueOr(this.contract, null);
  protected readonly instruments = INSTRUMENT_TYPE_LABELS;

  protected readonly canManage = computed(() => this.auth.hasPermission(Permission.DEBT_TITLE_MANAGE));
  protected readonly canOpenDebtor = computed(() => this.auth.hasPermission(Permission.DEBTOR_VIEW));
  protected readonly actions = computed(() => {
    const t = this.current();
    return t && this.canManage() ? (TITLE_MANUAL_ACTIONS[t.status] ?? []) : [];
  });
  protected readonly canTransfer = computed(() => this.actions().includes('return'));
  /** Correção manual do valor: só em cobrança (em aberto ou suspenso) e com a permissão própria. */
  protected readonly canAdjustAmount = computed(() => {
    const t = this.current();
    return !!t && (t.status === 'OPEN' || t.status === 'SUSPENDED') && this.auth.hasPermission(Permission.TITLE_AMOUNT_ADJUST);
  });
  protected readonly amountHistory = viewChild(TitleAmountHistory);

  /**
   * Ciclo de vida no menu "Mais ações" (padrão de ação da ficha, ux.md §12.2): a reativação, quando
   * houver, é a ação primária no cabeçalho; o cancelamento (irreversível) fica por último, separado.
   */
  protected readonly moreActions = computed<MoreAction[]>(() => {
    const t = this.current();
    const actions = this.actions();
    if (!t) {
      return [];
    }
    const list: MoreAction[] = [];
    if (actions.includes('suspend')) {
      list.push({ id: 'suspend', label: 'Suspender', icon: 'pause-circle', run: () => this.run('suspend', t) });
    }
    if (this.canTransfer()) {
      list.push({ id: 'transfer', label: 'Transferir', icon: 'folder-symlink', run: () => this.transfer(t) });
    }
    if (actions.includes('return')) {
      list.push({ id: 'return', label: 'Devolver ao credor', icon: 'arrow-return-left', run: () => this.run('return', t) });
    }
    if (actions.includes('cancel')) {
      list.push({ id: 'cancel', label: 'Cancelar', icon: 'slash-circle', danger: true, run: () => this.run('cancel', t) });
    }
    return list;
  });

  protected readonly debtors = nameMap(inject(DebtorNames), () => [this.canOpenDebtor() ? this.current()?.debtorId : null]);
  protected readonly creditors = nameMap(inject(CreditorNames), () => [this.current()?.creditorId]);
  protected readonly portfolios = nameMap(inject(PortfolioNames), () => [this.current()?.portfolioId]);

  protected readonly titleLabel = titleLabel;
  protected creditorReasonLabel(code: string | null | undefined): string {
    return creditorReasonOutsideRequest(code);
  }

  /** Casos, acordos e casos jurídicos do devedor que envolvem este título (só o que o perfil abre). */
  private readonly links = debtorLinks(() => this.current()?.debtorId, ['cases', 'agreements', 'matters']);
  private readonly linkData = valueOr(this.links, undefined);
  private readonly dates = new AppDatePipe();

  /** Cartão "Relacionados": devedor, caso da carteira, acordos, contestação, caso jurídico e lote de importação. */
  protected readonly related = computed<RelatedRecord[]>(() => {
    const t = this.current();
    if (!t) {
      return [];
    }
    const l = this.linkData();
    const records: RelatedRecord[] = [{ kind: 'debtor', id: t.debtorId, label: this.debtors.name(t.debtorId) }];
    // o caso é por devedor e carteira: o ativo primeiro, depois os encerrados
    const cases = (l?.cases ?? []).filter((c) => c.portfolioId === t.portfolioId);
    for (const c of [...activeCases(cases), ...cases.filter((c) => c.status === 'CLOSED')]) {
      records.push({ kind: 'case', id: c.id, label: `${this.creditors.name(c.creditorId)} · ${this.portfolios.name(c.portfolioId)}`, hint: describeStatus('case', c.status).label });
    }
    for (const a of (l?.agreements ?? []).filter((a) => a.titleIds.includes(t.id))) {
      records.push({
        kind: 'agreement',
        id: a.id,
        label: `${formatAmount(a.totalAmount)} · formalizado em ${this.dates.transform(a.formalizedAt, 'date')}`,
        hint: describeStatus('agreement', a.status).label,
      });
    }
    if (t.disputeId) {
      records.push({ kind: 'dispute', id: t.disputeId, label: 'Contestação do título', hint: t.disputeBlocked ? 'Cobrança bloqueada' : undefined });
    }
    for (const m of (l?.matters ?? []).filter((m) => m.titleIds.includes(t.id))) {
      records.push({ kind: 'legalMatter', id: m.id, label: 'Caso jurídico', hint: describeStatus('legalStage', m.stage).label });
    }
    if (t.importBatchId) {
      records.push({ kind: 'importBatch', id: t.importBatchId, label: 'Última carga do título (lote de importação)' });
    }
    return records;
  });

  constructor() {
    effect(() => {
      const t = this.current();
      this.breadcrumbs.setCurrentLabel(t ? `Título ${titleLabel(t)}` : null);
    });
    effect(() => {
      const t = this.current();
      const acao = this.acao();
      if (!t || this.shortcutHandled || (acao !== 'cancelar' && acao !== 'corrigir-valor')) {
        return;
      }
      this.shortcutHandled = true;
      // a URL não reabre a confirmação ao voltar; sem a ação disponível (situação ou permissão), nada acontece
      this.router.navigate([], { queryParams: { acao: null, motivo: null, contestacao: null, codigo: null }, queryParamsHandling: 'merge', replaceUrl: true });
      if (acao === 'cancelar' && this.actions().includes('cancel')) {
        this.run('cancel', t, this.motivo());
      } else if (acao === 'corrigir-valor' && this.canAdjustAmount()) {
        this.adjustAmount(t, this.contestacao() ?? null, this.motivo() ?? null);
      }
    });
  }

  protected readonly cancellationReasons = CANCELLATION_REASON_LABELS;

  protected run(action: ManualAction, t: TitleView, suggestedReason?: string): void {
    if (action === 'cancel') {
      this.cancel(t, suggestedReason);
      return;
    }
    if (action === 'reactivate' && t.suspensionOrigin === 'CREDITOR_PORTAL') {
      this.releaseCreditorSuspension(t);
      return;
    }
    const details = this.impact(t);
    // o cancelamento tem diálogo próprio (motivo padronizado + detalhe): ver cancel()
    const configs: Record<Exclude<ManualAction, 'cancel'>, () => Observable<string>> = {
      suspend: () =>
        this.confirm.confirm({
          title: 'Suspender cobrança do título',
          message: 'O título deixa de ser cobrado (contatos, réguas e propostas) até ser reativado.',
          confirmLabel: 'Suspender',
          reason: 'required',
          details,
        }),
      reactivate: () =>
        this.confirm.confirm({
          title: 'Reativar cobrança do título',
          message: 'O título volta a ser cobrado normalmente.',
          confirmLabel: 'Reativar',
          details,
        }),
      return: () =>
        this.confirm.confirm({
          title: 'Devolver ao credor',
          message: 'A titularidade é encerrada e o título sai da carteira em cobrança.',
          confirmLabel: 'Devolver',
          destructive: true,
          reason: 'required',
          warning: 'Esta ação não pode ser desfeita.',
          confirmationText: 'DEVOLVER',
          details,
        }),
    };
    configs[action]().subscribe((reason) => {
      const request: Observable<TitleView> =
        action === 'suspend'
          ? this.api.suspend(t.id, reason)
          : action === 'reactivate'
            ? this.api.reactivate(t.id)
            : this.api.returnToCreditor([t.id], reason).pipe(map((list) => list[0]));
      request.subscribe((updated) => {
        this.notifications.success(SUCCESS[action]);
        this.title.set(updated);
      });
    });
  }

  /** Título suspenso pela pessoa do credor no portal (Portal 3): a retomada pede o motivo, que o credor vê no pedido. */
  private releaseCreditorSuspension(t: TitleView): void {
    this.dialog
      .open<CreditorReleaseDialog, CreditorReleaseDialogData, CreditorReleaseReason>(CreditorReleaseDialog,
        { data: { target: 'título', details: [...this.impact(t),
          ...creditorSuspensionDetails(t.creditorSuspendedAt, t.creditorSuspensionReason, this.dates)] } })
      .afterClosed()
      .subscribe((reason) => {
        if (reason) {
          this.api.reactivate(t.id, reason).subscribe((updated) => {
            this.notifications.success(SUCCESS.reactivate);
            this.title.set(updated);
          });
        }
      });
  }

  /**
   * Motivo sugerido: o código do atalho da contestação (só se for um dos conhecidos) tem precedência; senão, o motivo
   * que o credor informou na carga ao suspender o título; no atalho sem nenhum dos dois, "Contestação procedente".
   */
  private suggestedCode(t: TitleView, fromShortcut: boolean): { code?: CancellationReason; fromCreditor: boolean } {
    const code = this.codigo();
    if (fromShortcut && code && code in CANCELLATION_REASON_LABELS) {
      return { code: code as CancellationReason, fromCreditor: false };
    }
    const reported = t.status === 'SUSPENDED' ? t.reportedCancellationReasonCode : null;
    if (reported) {
      return { code: reported, fromCreditor: true };
    }
    return { code: fromShortcut ? 'DISPUTE_UPHELD' : undefined, fromCreditor: false };
  }

  /** Cancelamento irreversível com o motivo padronizado; o atalho da contestação e o motivo do credor já o sugerem. */
  private cancel(t: TitleView, suggestedReason?: string): void {
    const suggestion = this.suggestedCode(t, !!suggestedReason);
    this.dialog
      .open<TitleCancelDialog, TitleCancelDialogData, TitleCancelResult>(TitleCancelDialog, {
        data: { details: this.impact(t), suggestedReason, suggestedCode: suggestion.code, suggestedByCreditor: suggestion.fromCreditor },
      })
      .afterClosed()
      .subscribe((result) => {
        if (!result) {
          return;
        }
        this.api.cancel(t.id, result.reason, result.reasonCode).subscribe((updated) => {
          this.notifications.success(SUCCESS.cancel);
          this.title.set(updated);
        });
      });
  }

  protected adjustAmount(t: TitleView, disputeId: string | null = null, note: string | null = null): void {
    this.dialog
      .open<TitleAmountDialog, TitleAmountDialogData, AmountAdjustmentView>(TitleAmountDialog, {
        data: { titleId: t.id, titleLabel: titleLabel(t), disputeId, note },
        size: 'lg',
      })
      .afterClosed()
      .subscribe((a) => a && this.refresh());
  }

  /** Correção aplicada ou decidida: dados, saldos e histórico. */
  protected refresh(): void {
    this.title.reload();
    this.amountHistory()?.reload();
  }

  protected transfer(t: TitleView): void {
    this.dialog
      .open<TitleTransfer, TitleTransferData, TitleView>(TitleTransfer, { data: { title: t, details: this.impact(t) } })
      .afterClosed()
      .subscribe((updated) => updated && this.title.set(updated));
  }

  /** Resumo do impacto exibido nas confirmações (devedor sem documento). */
  private impact(t: TitleView): { label: string; value: string }[] {
    return [
      { label: 'Título', value: titleLabel(t) },
      ...(this.canOpenDebtor() ? [{ label: 'Devedor', value: this.debtors.name(t.debtorId) }] : []),
      { label: 'Credor', value: this.creditors.name(t.creditorId) },
      { label: 'Carteira', value: this.portfolios.name(t.portfolioId) },
      { label: 'Saldo em aberto', value: formatAmount(t.openBalance) },
      { label: 'Situação atual', value: describeStatus('title', t.status).label },
      ...(t.status === 'SUSPENDED' && t.reportedCancellationReasonCode
        ? [{ label: 'Motivo do credor', value: CANCELLATION_REASON_LABELS[t.reportedCancellationReasonCode] }]
        : []),
    ];
  }
}

const SUCCESS: Record<ManualAction, string> = {
  suspend: 'Cobrança do título suspensa.',
  reactivate: 'Cobrança do título reativada.',
  cancel: 'Título cancelado.',
  return: 'Título devolvido ao credor.',
};
