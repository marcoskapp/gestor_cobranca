import { Component, DestroyRef, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { recordLabel } from '../../core/layout/breadcrumbs/breadcrumbs';
import { rxResource, toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router } from '@angular/router';
import { map, of, startWith } from 'rxjs';
import { AuthService } from '../../core/auth/auth.service';
import { Permission } from '../../core/auth/permission';
import { toApiError } from '../../core/http/problem';
import { NotificationService } from '../../core/notification/notification.service';
import { ConfirmService } from '../../shared/components/confirm-dialog/confirm.service';
import { ConfigLink } from '../../shared/components/config-link/config-link';
import { CellDef } from '../../shared/components/data-table/cell-def';
import { DataTable, TableColumn } from '../../shared/components/data-table/data-table';
import { EntityPicker } from '../../shared/components/entity-picker/entity-picker';
import { PageHeader } from '../../shared/components/page-header/page-header';
import { RelatedRecords } from '../../shared/components/related-records/related-records';
import { StatusChip } from '../../shared/components/status-chip/status-chip';
import { valueOr } from '../../shared/data/resource-value';
import { PageRequest } from '../../shared/models/page';
import { AppDatePipe } from '../../shared/pipes/date-time.pipe';
import { applyServerErrors } from '../../shared/validation/server-errors';
import { zonedNow } from '../collection/data/collection.rules';
import { currentPolicy, currentPolicyHint } from '../negotiation/data/current-policy';
import { PoliciesApi } from '../negotiation/data/negotiation.api';
import { CreditorLookup, CreditorNames, PortfolioLookup } from '../organization/data/organization.lookups';
import { KnowledgeChallenge, PortalAdminApi, PortalConfigurationRequest, PortalSessionSummary, contrastWithWhite } from './data/portal-admin.api';
import { Icon } from '../../shared/components/icon/icon';
import { FORM_FIELD } from '../../shared/forms/field';

const DEFAULT_NOTICE =
  'Este portal é operado pela assessoria de cobrança contratada pelo credor. Usamos seu CPF/CNPJ, seus contatos ' +
  'cadastrados e os dados da dívida somente para identificar você, mostrar a dívida e registrar o acordo, com base no ' +
  'exercício regular de direitos e na proteção do crédito (LGPD, art. 7º, VI e X). Os acessos são registrados para sua ' +
  'segurança. Para exercer seus direitos de titular, fale com o encarregado pelo canal de atendimento.';

/** Configuração do portal de um credor, com prévia da marca, funil e sessões. */
@Component({
  selector: 'app-portal-config-edit',
  imports: [
    ...FORM_FIELD,
    Icon,
    ReactiveFormsModule,
    DataTable,
    CellDef,
    EntityPicker,
    PageHeader,
    StatusChip,
    AppDatePipe,
    ConfigLink,
  ],
  templateUrl: './portal-config-edit.html',
  styleUrl: './portal-config-edit.scss',
})
export class PortalConfigEdit {
  /** `novo` ou o id da configuração. */
  readonly id = input.required<string>();
  /** `?credor=<id>`: credor já escolhido na criação (atalho "Configurar o portal" da ficha do credor). */
  readonly credor = input<string>();

  private readonly api = inject(PortalAdminApi);
  private readonly router = inject(Router);
  private readonly notifications = inject(NotificationService);
  private readonly confirm = inject(ConfirmService);
  protected readonly creditorSource = inject(CreditorLookup);
  private readonly portfolioLookup = inject(PortfolioLookup);
  private readonly auth = inject(AuthService);
  private readonly policiesApi = inject(PoliciesApi);
  private readonly creditorNames = inject(CreditorNames);

  protected readonly isNew = computed(() => this.id() === 'novo');
  protected readonly config = rxResource({
    params: () => (this.isNew() ? null : this.id()),
    stream: ({ params }) => (params ? this.api.get(params) : of(undefined)),
  });
  protected readonly current = valueOr(this.config, undefined);
  /** Nome do registro na trilha e no "Voltar para" de quem sair desta ficha. */
  protected readonly crumb = recordLabel(() => this.current()?.displayName);
  protected readonly privacyHint = computed(() => {
    const version = this.current()?.privacyNoticeVersion;
    const base = 'Alterar o texto cria nova versão; os devedores confirmam de novo.';
    return version !== undefined ? `${base} Versão atual: ${version}.` : base;
  });
  protected readonly saving = signal(false);
  protected readonly errors = signal<string[]>([]);
  protected readonly logoPreview = signal<string | null>(null);
  protected readonly sessionPage = signal<PageRequest>({ page: 0, size: 10 });

  protected readonly creditorControl = new FormControl<string[]>([], { nonNullable: true });
  protected readonly portfolioControl = new FormControl<string[]>([], { nonNullable: true });
  protected readonly form = inject(FormBuilder).nonNullable.group({
    slug: ['', [Validators.required, Validators.pattern(/^[a-z0-9]+(-[a-z0-9]+)*$/), Validators.minLength(3), Validators.maxLength(60)]],
    enabled: [false],
    displayName: ['', [Validators.required, Validators.maxLength(80)]],
    primaryColor: ['#1D4E89', [Validators.required, Validators.pattern(/^#[0-9a-fA-F]{6}$/)]],
    accentColor: ['#0B6E4F', [Validators.required, Validators.pattern(/^#[0-9a-fA-F]{6}$/)]],
    whatsapp: [true],
    sms: [false],
    email: [false],
    knowledgeChallenge: ['NONE' as KnowledgeChallenge],
    linkValidityHours: [48, [Validators.required, Validators.min(1), Validators.max(168)]],
    privacyNoticeText: [DEFAULT_NOTICE, [Validators.required, Validators.minLength(50), Validators.maxLength(8000)]],
    supportText: ['', [Validators.maxLength(300)]],
  });

  private readonly formValue = toSignal(this.form.valueChanges.pipe(startWith(this.form.getRawValue()), map(() => this.form.getRawValue())), {
    requireSync: true,
  });
  protected readonly creditorId = toSignal(
    this.creditorControl.valueChanges.pipe(startWith([] as string[]), map((ids) => ids[0] ?? null)),
    { initialValue: null },
  );
  /**
   * Atalhos para o que o portal usa e é configurado em outras telas (abrem em nova aba, ux.md §20), só com as
   * permissões da rota de destino: ficha e carteiras do credor, política de cobrança e perfil de alçada do portal.
   */
  protected readonly selectedCreditorId = computed(() => this.current()?.creditorId ?? this.creditorId());
  private readonly has = (permission: string) => this.auth.hasPermission(permission);
  protected readonly canOpenCreditor = computed(() => RelatedRecords.canOpen('creditor', this.has));
  protected readonly canOpenPortfolios = computed(() => this.has(Permission.ORGANIZATION_AREA_VIEW) && this.has(Permission.PORTFOLIO_VIEW));
  private readonly canOpenPolicies = computed(() => this.has(Permission.POLICY_AREA_VIEW) && this.has(Permission.POLICY_VIEW));
  protected readonly organizationPermissions = [Permission.ORGANIZATION_AREA_VIEW];
  protected readonly policyPermissions = [Permission.POLICY_AREA_VIEW];
  protected readonly authorityPermissions = [Permission.AUTHORITY_MANAGE];
  protected readonly canManageAuthority = computed(() => this.has(Permission.AUTHORITY_MANAGE));
  private readonly creditorPolicies = rxResource({
    params: () => (this.canOpenPolicies() ? (this.selectedCreditorId() ?? undefined) : undefined),
    stream: ({ params }) => this.policiesApi.search({ creditorId: params }, { page: 0, size: 100 }),
  });
  /** Política escolhida para o atalho (vigente; senão a próxima, o rascunho ou a última), com a situação. */
  private readonly policyStatus = computed(() => {
    if (!this.selectedCreditorId() || !this.creditorPolicies.hasValue()) {
      return null;
    }
    const today = zonedNow().date;
    const policy = currentPolicy(this.creditorPolicies.value()!.content, today);
    return { policy, hint: policy ? currentPolicyHint(policy, today) : null };
  });
  /** Sem versão vigente hoje, o portal não consegue oferecer condições ao devedor (aviso junto do de carteiras). */
  protected readonly withoutPolicyInForce = computed(() => {
    const status = this.policyStatus();
    return status !== null && status.hint !== 'Vigente';
  });
  /** A versão vigente (ou a que vale a seguir); sem política, "Criar a política de cobrança" para quem pode criar. */
  protected readonly policyLink = computed<{ route: string; label: string; queryParams: Record<string, string> | null } | null>(() => {
    const creditorId = this.selectedCreditorId();
    const status = this.policyStatus();
    if (!creditorId || !status) {
      return null;
    }
    const { policy, hint } = status;
    if (policy) {
      return { route: `/negociacao/politicas/${policy.id}`, label: `Política de cobrança v${policy.version} (${hint!.toLowerCase()})`, queryParams: null };
    }
    return this.has(Permission.POLICY_MANAGE)
      ? { route: '/negociacao/politicas', label: 'Criar a política de cobrança', queryParams: { credor: creditorId, nova: '1' } }
      : null;
  });

  protected readonly portfolioSource = this.portfolioLookup.source(() => this.creditorId() ?? this.current()?.creditorId ?? null);
  private readonly portfolioIds = toSignal(
    this.portfolioControl.valueChanges.pipe(startWith(this.portfolioControl.value)),
    { requireSync: true },
  );
  /** Portal ativo sem carteira: ninguém entra e o pedido de código não envia nada (anti-enumeração). */
  protected readonly activeWithoutPortfolios = computed(() => this.formValue().enabled && this.portfolioIds().length === 0);
  protected readonly primaryContrast = computed(() => contrastWithWhite(this.formValue().primaryColor));
  protected readonly accentContrast = computed(() => contrastWithWhite(this.formValue().accentColor));

  protected readonly funnel = rxResource({
    params: () => this.current()?.id ?? null,
    stream: ({ params }) => (params ? this.api.funnel(params, null, null) : of(undefined)),
  });
  protected readonly sessions = rxResource({
    params: () => (this.current()?.id ? { id: this.current()!.id, page: this.sessionPage() } : null),
    stream: ({ params }) => (params ? this.api.sessions(params.id, params.page) : of(undefined)),
  });
  protected readonly sessionRows = computed(() => this.sessions.value()?.content ?? []);
  protected readonly sessionTablePage = computed(() => {
    const p = this.sessions.value();
    return p ? { index: p.page, size: p.size, total: p.totalElements } : null;
  });
  protected readonly sessionColumns: TableColumn[] = [
    { key: 'createdAt', header: 'Início' },
    { key: 'method', header: 'Acesso' },
    { key: 'lastSeenAt', header: 'Último uso' },
    { key: 'status', header: 'Situação' },
    { key: 'actions', header: 'Ações', actions: true },
  ];

  constructor() {
    effect(() => {
      const creditorId = this.credor();
      if (this.isNew() && creditorId && untracked(() => this.creditorControl.value.length === 0)) {
        this.creditorControl.setValue([creditorId]);
        // o nome exibido no portal começa com o nome do credor (ajustável); falha na consulta deixa o campo vazio
        this.creditorNames.resolve([creditorId]).subscribe({
          next: ([option]) => {
            const name = this.form.controls.displayName;
            if (option && !name.value) {
              name.setValue(option.label.slice(0, 80));
            }
          },
          error: () => undefined,
        });
      }
    });
    effect(() => {
      const c = this.current();
      if (!c) {
        return;
      }
      this.creditorControl.setValue([c.creditorId]);
      this.creditorControl.disable();
      this.portfolioControl.setValue(c.portfolioIds);
      this.form.reset({
        slug: c.slug, enabled: c.enabled, displayName: c.displayName, primaryColor: c.primaryColor, accentColor: c.accentColor,
        whatsapp: c.otpChannels.includes('WHATSAPP'), sms: c.otpChannels.includes('SMS'), email: c.otpChannels.includes('EMAIL'),
        knowledgeChallenge: c.knowledgeChallenge, linkValidityHours: c.linkValidityHours,
        privacyNoticeText: c.privacyNoticeText, supportText: c.supportText ?? '',
      });
      this.loadLogo(c.id, c.hasLogo);
    });
    inject(DestroyRef).onDestroy(() => this.revokePreview());
  }

  protected save(): void {
    this.form.markAllAsTouched();
    const v = this.form.getRawValue();
    const channels = [v.whatsapp && 'WHATSAPP', v.sms && 'SMS', v.email && 'EMAIL'].filter(Boolean) as string[];
    const creditorId = this.current()?.creditorId ?? this.creditorId();
    const problems: string[] = [];
    if (!creditorId) {
      problems.push('Escolha o credor.');
    }
    if (channels.length === 0) {
      problems.push('Escolha ao menos um canal para o código de acesso.');
    }
    if ((this.primaryContrast() ?? 0) < 4.5) {
      problems.push('A cor primária precisa de contraste de pelo menos 4,5:1 com texto branco.');
    }
    if ((this.accentContrast() ?? 0) < 3) {
      problems.push('A cor de destaque precisa de contraste de pelo menos 3:1 com o fundo branco.');
    }
    this.errors.set(problems);
    if (this.form.invalid || problems.length) {
      return;
    }
    const request: PortalConfigurationRequest = {
      creditorId, slug: v.slug, enabled: v.enabled, displayName: v.displayName, primaryColor: v.primaryColor.toUpperCase(),
      accentColor: v.accentColor.toUpperCase(), portfolioIds: this.portfolioControl.value, otpChannels: channels,
      knowledgeChallenge: v.knowledgeChallenge, linkValidityHours: v.linkValidityHours, privacyNoticeText: v.privacyNoticeText,
      supportText: v.supportText || null,
    };
    const c = this.current();
    this.saving.set(true);
    (c ? this.api.update(c.id, request) : this.api.create(request)).subscribe({
      next: (saved) => {
        this.saving.set(false);
        this.notifications.success(c ? 'Portal atualizado.' : 'Portal configurado.');
        if (c) {
          this.config.reload();
        } else {
          void this.router.navigate(['/autonegociacao', saved.id]);
        }
      },
      error: (e: unknown) => {
        this.saving.set(false);
        this.errors.set(applyServerErrors(this.form, toApiError(e)));
      },
    });
  }

  protected onLogo(event: Event): void {
    const file = (event.target as HTMLInputElement).files?.[0];
    const c = this.current();
    if (!file || !c) {
      return;
    }
    this.api.uploadLogo(c.id, file).subscribe({
      next: () => {
        this.notifications.success('Logotipo atualizado.');
        this.config.reload();
      },
    });
  }

  protected removeLogo(): void {
    const c = this.current();
    if (c) {
      this.api.removeLogo(c.id).subscribe({ next: () => this.config.reload() });
    }
  }

  protected revoke(s: PortalSessionSummary): void {
    this.confirm
      .confirm({ title: 'Encerrar a sessão do devedor?', message: 'O devedor precisará entrar de novo no portal.',
        confirmLabel: 'Encerrar sessão', destructive: true, reason: 'required', reasonMaxLength: 300 })
      .subscribe((reason) => this.api.revokeSession(s.id, reason).subscribe(() => this.sessions.reload()));
  }

  private loadLogo(id: string, hasLogo: boolean): void {
    this.revokePreview();
    if (!hasLogo) {
      return;
    }
    this.api.logo(id).subscribe({ next: (blob) => this.logoPreview.set(URL.createObjectURL(blob)), error: () => undefined });
  }

  private revokePreview(): void {
    const url = this.logoPreview();
    if (url) {
      URL.revokeObjectURL(url);
      this.logoPreview.set(null);
    }
  }
}
