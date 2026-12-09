import { NavigationHistory } from '../../../../core/layout/breadcrumbs/navigation-history';
import { Component, Type, computed, inject, input } from '@angular/core';
import { recordLabel } from '../../../../core/layout/breadcrumbs/breadcrumbs';
import { rxResource } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../../../core/auth/auth.service';
import { Permission } from '../../../../core/auth/permission';
import { NotificationService } from '../../../../core/notification/notification.service';
import { ConfirmService } from '../../../../shared/components/confirm-dialog/confirm.service';
import { CellDef } from '../../../../shared/components/data-table/cell-def';
import { DataTable, TableColumn } from '../../../../shared/components/data-table/data-table';
import { PageHeader } from '../../../../shared/components/page-header/page-header';
import { StatusChip } from '../../../../shared/components/status-chip/status-chip';
import { valueOr } from '../../../../shared/data/resource-value';
import { AppDatePipe } from '../../../../shared/pipes/date-time.pipe';
import { DocumentPipe } from '../../../../shared/pipes/document.pipe';
import { ContractForm, ContractFormData } from '../../contracts/contract-form/contract-form';
import { ContractIntegrationPricing } from '../../contracts/contract-integration-pricing/contract-integration-pricing';
import { ContractTerminate } from '../../contracts/contract-terminate/contract-terminate';
import { ContractsApi, CreditorsApi } from '../../data/organization.api';
import { ContractView, CreditorView } from '../../data/organization.models';
import { CreditorForm } from '../creditor-form/creditor-form';
import { CreditorDisputeContacts } from './creditor-dispute-contacts';
import { CreditorPortalAccess } from './creditor-portal-access';
import { Icon } from '../../../../shared/components/icon/icon';
import { NgbTooltip } from '@ng-bootstrap/ng-bootstrap';
import { DialogService } from '../../../../shared/dialog/dialog.service';
import { MoreAction, MoreActions } from '../../../../shared/components/more-actions/more-actions';
import { RelatedRecords } from '../../../../shared/components/related-records/related-records';
import { RelatedRecord } from '../../../../shared/components/related-records/related-targets';
import { zonedNow } from '../../../collection/data/collection.rules';
import { currentPolicy, currentPolicyHint } from '../../../negotiation/data/current-policy';
import { PoliciesApi } from '../../../negotiation/data/negotiation.api';
import { TermTemplatesApi } from '../../../negotiation/data/term-template.api';
import { isScheduled } from '../../../negotiation/data/term-template.rules';
import { PortalAdminApi } from '../../../portal-admin/data/portal-admin.api';

@Component({
  selector: 'app-creditor-detail',
  imports: [NgbTooltip, Icon,
    RouterLink,
    PageHeader,
    StatusChip,
    DataTable,
    CellDef,
    AppDatePipe,
    DocumentPipe,
    CreditorDisputeContacts,
    CreditorPortalAccess,
    MoreActions,
    RelatedRecords,
  ],
  templateUrl: './creditor-detail.html',
})
export class CreditorDetail {
  /** Retorno à lista com os filtros, a página e a rolagem de quando o usuário saiu dela (ux.md §16). */
  protected readonly history = inject(NavigationHistory);
  readonly id = input.required<string>();

  private readonly api = inject(CreditorsApi);
  private readonly contractsApi = inject(ContractsApi);
  private readonly dialog = inject(DialogService);
  private readonly confirm = inject(ConfirmService);
  private readonly notifications = inject(NotificationService);
  private readonly auth = inject(AuthService);
  private readonly policiesApi = inject(PoliciesApi);
  private readonly portalApi = inject(PortalAdminApi);
  private readonly termTemplatesApi = inject(TermTemplatesApi);

  protected readonly canManage = computed(() => this.auth.hasPermission(Permission.CREDITOR_MANAGE));
  protected readonly canManageContracts = computed(() => this.auth.hasPermission(Permission.CONTRACT_MANAGE));
  protected readonly canViewPortfolios = computed(() => this.auth.hasPermission(Permission.PORTFOLIO_VIEW));
  /** Portal do credor: a seção só aparece para quem administra (ADMIN e GESTOR — decisão 1394). */
  protected readonly canManagePortal = computed(() => this.auth.hasPermission(Permission.CREDITOR_PORTAL_MANAGE));

  protected readonly creditor = rxResource({ params: () => this.id(), stream: ({ params }) => this.api.get(params) });
  protected readonly current = valueOr(this.creditor, undefined);
  /** Inativar fica no menu "Mais ações" (padrão de ação da ficha, ux.md §12.2); ativar é a ação primária. */
  protected readonly moreActions = computed<MoreAction[]>(() => {
    const c = this.current();
    return c && this.canManage() && c.status === 'ACTIVE'
      ? [{ id: 'deactivate', label: 'Inativar credor', icon: 'pause-circle', danger: true, run: () => this.setActive(c, false) }]
      : [];
  });
  /**
   * "Relacionados": a política de cobrança, o modelo do termo de acordo e o portal de autonegociação do credor,
   * configurados em outras telas. Só
   * busca o que o perfil abre (permissões da rota de destino); sem o item, oferece a criação a quem pode criar.
   */
  private readonly has = (permission: string) => this.auth.hasPermission(permission);
  private readonly policies = rxResource({
    params: () => (RelatedRecords.canOpen('collectionPolicy', this.has) ? this.id() : undefined),
    stream: ({ params }) => this.policiesApi.search({ creditorId: params }, { page: 0, size: 100 }),
  });
  private readonly portals = rxResource({
    params: () => (RelatedRecords.canOpen('selfServicePortal', this.has) ? this.id() : undefined),
    stream: () => this.portalApi.list(),
  });
  private readonly termTemplates = rxResource({
    params: () => (RelatedRecords.canOpen('termTemplate', this.has) ? this.id() : undefined),
    stream: ({ params }) => this.termTemplatesApi.versions(params),
  });
  protected readonly related = computed<RelatedRecord[]>(() => {
    const id = this.id();
    const records: RelatedRecord[] = [];
    if (this.policies.hasValue()) {
      const versions = this.policies.value()!.content;
      const today = zonedNow().date;
      const policy = currentPolicy(versions, today);
      if (policy) {
        records.push({ kind: 'collectionPolicy', id: policy.id, label: `v${policy.version} · ${policy.name}`, hint: currentPolicyHint(policy, today) });
        if (versions.length > 1) {
          records.push({ kind: 'collectionPolicyList', label: 'Todas as versões', queryParams: { credor: id } });
        }
      } else if (this.has(Permission.POLICY_MANAGE)) {
        records.push({
          kind: 'collectionPolicyList',
          label: 'Criar a política de cobrança',
          hint: 'Sem política publicada, o credor não pode ser negociado.',
          queryParams: { credor: id, nova: '1' },
        });
      }
    }
    if (this.termTemplates.hasValue()) {
      const versions = this.termTemplates.value()!;
      const today = zonedNow().date;
      const current = versions.find((v) => v.effectiveNow);
      const scheduled = versions.find((v) => isScheduled(v, today));
      const draft = versions.find((v) => v.status === 'DRAFT');
      const shown = current ?? scheduled ?? draft;
      records.push(
        shown
          ? {
              kind: 'termTemplate',
              id,
              queryParams: { versao: shown.id },
              label: current
                ? `Modelo próprio · v${current.version}`
                : scheduled
                  ? `Modelo próprio · v${scheduled.version} agendada`
                  : 'Modelo próprio em rascunho',
              hint: current
                ? draft ? 'Vigente; há um rascunho em edição' : 'Vigente'
                : scheduled
                  ? `Vale a partir de ${(scheduled.effectiveFrom ?? '').split('-').reverse().join('/')}; até lá, os termos usam o padrão da plataforma.`
                  : 'Os termos usam o padrão até a publicação.',
            }
          : { kind: 'termTemplate', id, label: 'Termo padrão da plataforma', hint: 'Sem modelo próprio: os termos usam o padrão da plataforma.' },
      );
    }
    if (this.portals.hasValue()) {
      const portal = this.portals.value()!.find((c) => c.creditorId === id);
      records.push(
        portal
          ? { kind: 'selfServicePortal', id: portal.id, label: portal.displayName, hint: portal.enabled ? 'Ativo' : 'Inativo' }
          : {
              kind: 'selfServicePortal',
              id: 'novo',
              label: 'Configurar o portal de autonegociação',
              hint: 'Os devedores deste credor ainda não negociam sozinhos.',
              queryParams: { credor: id },
            },
      );
    }
    return records;
  });
  /** Nome do registro na trilha e no "Voltar para" de quem sair desta ficha. */
  protected readonly crumb = recordLabel(() => this.current()?.tradeName || this.current()?.legalName);
  protected readonly contracts = rxResource({
    params: () => this.id(),
    stream: ({ params }) => this.contractsApi.listByCreditor(params),
  });
  protected readonly contractRows = valueOr(this.contracts, []);

  protected readonly contractColumns: TableColumn[] = [
    { key: 'number', header: 'Número' },
    { key: 'startDate', header: 'Início' },
    { key: 'endDate', header: 'Fim' },
    { key: 'returnAfterDays', header: 'Devolução (dias)', align: 'end' },
    { key: 'settlementDay', header: 'Dia do repasse', align: 'end' },
    { key: 'status', header: 'Situação' },
    { key: 'actions', header: 'Ações', actions: true },
  ];

  protected edit(creditor: CreditorView): void {
    this.dialog
      .open<CreditorForm, CreditorView, CreditorView>(CreditorForm, { data: creditor, size: 'lg' })
      .afterClosed()
      .subscribe((saved) => saved && this.creditor.set(saved));
  }

  protected setActive(creditor: CreditorView, active: boolean): void {
    this.confirm
      .confirm({
        title: active ? 'Ativar credor' : 'Inativar credor',
        message: active
          ? `Ativar o credor ${creditor.legalName}?`
          : `O credor ${creditor.legalName} deixará de aceitar novas carteiras.`,
        confirmLabel: active ? 'Ativar' : 'Inativar',
        destructive: !active,
      })
      .subscribe(() =>
        this.api.setActive(creditor.id, active).subscribe((updated) => {
          this.notifications.success(active ? 'Credor ativado.' : 'Credor inativado.');
          this.creditor.set(updated);
        }),
      );
  }

  protected newContract(): void {
    this.openContractDialog(ContractForm, { creditorId: this.id(), contract: null } satisfies ContractFormData);
  }

  protected editTerms(contract: ContractView): void {
    this.openContractDialog(ContractForm, { creditorId: this.id(), contract } satisfies ContractFormData);
  }

  /** Preço das integrações (API pública) e dia de fechamento do ciclo de consumo, versionados no contrato. */
  protected integrationPricing(contract: ContractView): void {
    this.openContractDialog(ContractIntegrationPricing, contract);
  }

  protected terminate(contract: ContractView): void {
    this.openContractDialog(ContractTerminate, contract);
  }

  private openContractDialog<C, D>(component: Type<C>, data: D): void {
    this.dialog
      .open<C, D, ContractView>(component, { data, size: 'lg' })
      .afterClosed()
      .subscribe((saved) => saved && this.contracts.reload());
  }
}
