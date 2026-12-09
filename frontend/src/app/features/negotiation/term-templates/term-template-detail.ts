import { Component, ElementRef, computed, effect, inject, input, signal, untracked, viewChild } from '@angular/core';
import { rxResource, toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { finalize } from 'rxjs';
import { AuthService } from '../../../core/auth/auth.service';
import { Permission } from '../../../core/auth/permission';
import { recordLabel } from '../../../core/layout/breadcrumbs/breadcrumbs';
import { NavigationHistory } from '../../../core/layout/breadcrumbs/navigation-history';
import { toApiError } from '../../../core/http/problem';
import { NotificationService } from '../../../core/notification/notification.service';
import { ConfirmService } from '../../../shared/components/confirm-dialog/confirm.service';
import { DisabledAction } from '../../../shared/components/disabled-action/disabled-action';
import { EmptyState } from '../../../shared/components/empty-state/empty-state';
import { Icon } from '../../../shared/components/icon/icon';
import { MoreAction, MoreActions } from '../../../shared/components/more-actions/more-actions';
import { PageHeader } from '../../../shared/components/page-header/page-header';
import { Skeleton } from '../../../shared/components/skeleton/skeleton';
import { StatusChip } from '../../../shared/components/status-chip/status-chip';
import { nameMap } from '../../../shared/data/name-map';
import { valueOr } from '../../../shared/data/resource-value';
import { DialogService } from '../../../shared/dialog/dialog.service';
import { FORM_FIELD } from '../../../shared/forms/field';
import { AppDatePipe } from '../../../shared/pipes/date-time.pipe';
import { addDays, zonedNow } from '../../collection/data/collection.rules';
import { CreditorNames } from '../../organization/data/organization.lookups';
import { DateDialog, DateDialogData } from '../policies/policy-dialogs';
import { TermTemplatesApi } from '../data/term-template.api';
import { TermTemplateView } from '../data/term-template.models';
import {
  DEFAULT_TERM_TITLE,
  SELF_PUBLISH_REASON,
  TERM_TEXT_FIELDS,
  TermTextField,
  contentOf,
  counterText,
  defaultVersion,
  insertVariable,
  isScheduled,
  periodText,
  publishAction,
  termTemplateError,
  unknownVariables,
} from '../data/term-template.rules';
import { PublishTermDialog, PublishTermDialogData, PublishTermDialogResult } from './term-template-dialogs';
import { TERM_TEMPLATES_ROUTE } from './term-template-list';

/** Campos de várias linhas que aceitam `{{...}}` (destino do botão "Inserir"). */
type VariableField = 'preamble' | 'clauses' | 'forum';

/**
 * Modelo do termo de um credor: histórico de versões, edição do rascunho (com os campos `{{...}}` e contador),
 * prévia em PDF, publicação com revisão jurídica e quatro olhos, aposentadoria, descarte e nova versão. A versão
 * exibida fica na URL (`?versao=`); sem versões, o credor usa o padrão da plataforma.
 */
@Component({
  selector: 'app-term-template-detail',
  imports: [
    Icon,
    ...FORM_FIELD,
    ReactiveFormsModule,
    RouterLink,
    DisabledAction,
    EmptyState,
    MoreActions,
    PageHeader,
    Skeleton,
    StatusChip,
    AppDatePipe,
  ],
  templateUrl: './term-template-detail.html',
  styleUrl: './term-template-detail.scss',
})
export class TermTemplateDetail {
  /** Credor do modelo (parâmetro `:id` da rota). */
  readonly id = input.required<string>();
  private readonly creditorId = this.id;
  /** Versão exibida (`?versao=`). */
  readonly versao = input<string>();

  protected readonly history = inject(NavigationHistory);
  private readonly api = inject(TermTemplatesApi);
  private readonly auth = inject(AuthService);
  private readonly dialog = inject(DialogService);
  private readonly confirm = inject(ConfirmService);
  private readonly notifications = inject(NotificationService);
  private readonly router = inject(Router);

  protected readonly listRoute = TERM_TEMPLATES_ROUTE;
  protected readonly fields = TERM_TEXT_FIELDS;
  protected readonly defaultTitle = DEFAULT_TERM_TITLE;
  protected readonly selfPublishReason = SELF_PUBLISH_REASON;
  protected readonly canManage = computed(() => this.auth.hasPermission(Permission.AGREEMENT_TERM_TEMPLATE_MANAGE));
  private readonly hasPublishPermission = computed(() => this.auth.hasPermission(Permission.AGREEMENT_TERM_TEMPLATE_PUBLISH));

  protected readonly versionList = rxResource({ params: () => this.creditorId(), stream: ({ params }) => this.api.versions(params) });
  protected readonly versions = valueOr(this.versionList, [] as TermTemplateView[]);
  protected readonly variableList = rxResource({ stream: () => this.api.variables() });
  protected readonly variables = valueOr(this.variableList, []);
  private readonly variableKeys = computed(() => this.variables().map((v) => v.key));

  protected readonly creditors = nameMap(inject(CreditorNames), () => [this.creditorId()]);
  protected readonly creditorName = computed(() => this.creditors.name(this.creditorId()));
  protected readonly crumb = recordLabel(() => this.creditors.names().get(this.creditorId()));

  protected readonly selected = computed(() => defaultVersion(this.versions(), this.versao() ?? null));
  protected readonly today = signal(zonedNow().date);
  protected readonly draftVersion = computed(() => this.versions().find((v) => v.status === 'DRAFT') ?? null);
  protected readonly effectiveVersion = computed(() => this.versions().find((v) => v.effectiveNow) ?? null);
  protected readonly editable = computed(() => this.selected()?.status === 'DRAFT' && this.canManage());
  /** Quatro olhos: oculto sem a permissão; desabilitado com o motivo para quem redigiu (exceção do CLAUDE.md). */
  protected readonly publishState = computed(() => publishAction(this.selected(), this.hasPublishPermission()));

  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly form = this.fb.group({
    title: [''],
    preamble: [''],
    clauses: [''],
    forum: [''],
    signingCity: [''],
    debtorDocument: ['MASKED'],
  });
  private readonly values = toSignal(this.form.valueChanges, { initialValue: this.form.getRawValue() });
  protected readonly dirty = signal(false);
  protected readonly saving = signal(false);
  protected readonly previewing = signal(false);
  /** Recusa sem campo (mostrada acima do editor). */
  protected readonly formError = signal<string | null>(null);
  /** Campo que recebe o "Inserir" (o último texto longo que teve o foco). */
  protected readonly target = signal<VariableField>('clauses');

  private readonly preambleRef = viewChild<ElementRef<HTMLTextAreaElement>>('preambleInput');
  private readonly clausesRef = viewChild<ElementRef<HTMLTextAreaElement>>('clausesInput');
  private readonly forumRef = viewChild<ElementRef<HTMLTextAreaElement>>('forumInput');

  constructor() {
    this.form.valueChanges.subscribe(() => this.dirty.set(this.form.dirty));
    // carrega o texto da versão exibida (troca de versão ou versão recarregada do servidor)
    effect(() => {
      const v = this.selected();
      untracked(() => this.load(v));
    });
  }

  protected counter(field: TermTextField): string {
    return counterText((this.values()[field] as string | undefined) ?? '', TERM_TEXT_FIELDS[field].max);
  }

  /** Aviso de campo `{{...}}` inexistente antes de salvar (o servidor também confere). */
  protected unknown(field: VariableField): string | null {
    const names = unknownVariables((this.values()[field] as string | undefined) ?? '', this.variableKeys());
    return names.length && this.variableKeys().length ? `Campo inexistente: ${names.map((n) => `{{${n}}}`).join(', ')}. Use um dos campos da lista.` : null;
  }

  protected hint(field: VariableField, text: string): string {
    return this.unknown(field) ?? text;
  }

  /** Campo como se escreve no texto. */
  protected token(key: string): string {
    return `{{${key}}}`;
  }

  protected period(v: TermTemplateView): string {
    return periodText(v);
  }

  protected scheduled(v: TermTemplateView): boolean {
    return isScheduled(v, this.today());
  }

  protected focusField(field: VariableField): void {
    this.target.set(field);
  }

  /** Insere `{{key}}` no cursor do campo de destino e devolve o foco a ele. */
  protected insert(key: string): void {
    const field = this.target();
    const el = { preamble: this.preambleRef(), clauses: this.clausesRef(), forum: this.forumRef() }[field]?.nativeElement;
    const control = this.form.controls[field];
    const text = control.value;
    const start = el?.selectionStart ?? text.length;
    const end = el?.selectionEnd ?? text.length;
    const result = insertVariable(text, start, end, key);
    control.markAsDirty();
    control.setValue(result.text);
    if (el) {
      el.focus();
      el.setSelectionRange(result.caret, result.caret);
    }
  }

  protected readonly moreActions = computed<MoreAction[]>(() => {
    const v = this.selected();
    const actions: MoreAction[] = [];
    if (v?.status === 'DRAFT' && this.canManage()) {
      actions.push({ id: 'discard', label: 'Descartar rascunho', icon: 'trash3', danger: true, run: () => this.discardDraft(v) });
    }
    if (v?.status === 'PUBLISHED' && this.hasPublishPermission()) {
      actions.push({ id: 'retire', label: 'Aposentar versão', icon: 'calendar-x', danger: true, run: () => this.retire(v) });
    }
    return actions;
  });

  protected preview(): void {
    if (this.dirty()) {
      this.notifications.error('Salve o rascunho para ver a prévia com as alterações.');
      return;
    }
    const v = this.selected();
    this.previewing.set(true);
    (v ? this.api.preview(v.id, v.version) : this.api.previewPlatformDefault(this.creditorId()))
      .pipe(finalize(() => this.previewing.set(false)))
      .subscribe();
  }

  protected createDraft(): void {
    this.saving.set(true);
    this.api
      .create(this.creditorId(), { title: null, preamble: null, clauses: null, forum: null, signingCity: null, debtorDocument: 'MASKED' })
      .pipe(finalize(() => this.saving.set(false)))
      .subscribe({
        next: (created) => {
          this.notifications.success('Rascunho criado. Escreva o texto e salve; a publicação fica com outra pessoa do jurídico.');
          this.show(created.id);
        },
        error: (err: unknown) => this.fail(err),
      });
  }

  protected save(): void {
    const v = this.selected();
    if (!v || this.saving()) {
      return;
    }
    this.formError.set(null);
    this.saving.set(true);
    this.api
      .update(v.id, contentOf(this.form.getRawValue()))
      .pipe(finalize(() => this.saving.set(false)))
      .subscribe({
        next: (saved) => {
          this.versionList.update((list) => list?.map((x) => (x.id === saved.id ? saved : x)));
          this.load(saved);
          this.notifications.success('Rascunho salvo.');
        },
        error: (err: unknown) => {
          const problem = termTemplateError(toApiError(err));
          if (problem.field) {
            const control = this.form.controls[problem.field];
            control.setErrors({ ...(control.errors ?? {}), server: problem.message });
            control.markAsTouched();
          } else {
            this.formError.set(problem.message);
          }
        },
      });
  }

  protected discardChanges(): void {
    this.load(this.selected());
  }

  protected publish(): void {
    const v = this.selected();
    if (!v || this.dirty()) {
      return;
    }
    const current = this.effectiveVersion();
    this.dialog
      .open<PublishTermDialog, PublishTermDialogData, PublishTermDialogResult>(PublishTermDialog, {
        data: { template: v, creditorName: this.creditorName(), current: current ? `v${current.version}` : null, today: zonedNow().date },
      })
      .afterClosed()
      .subscribe((result) => {
        if (!result) {
          return;
        }
        if ('published' in result) {
          const from = result.published.effectiveFrom?.split('-').reverse().join('/');
          this.notifications.success(`Versão ${result.published.version} publicada a partir de ${from}.`);
        } else {
          this.notifications.error(result.changed);
        }
        this.versionList.reload();
      });
  }

  private retire(v: TermTemplateView): void {
    const today = zonedNow().date;
    this.dialog
      .open<DateDialog, DateDialogData, string | null>(DateDialog, {
        data: {
          title: `Aposentar versão ${v.version}`,
          message:
            'A vigência termina na data escolhida (inclusive). Sem outra versão vigente, os termos novos do credor voltam ao padrão da plataforma. Termos já aceitos não mudam.',
          label: 'Último dia de vigência',
          confirmLabel: 'Aposentar',
          min: addDays(today, -1),
          initial: today,
          details: [
            { label: 'Credor', value: this.creditorName() },
            { label: 'Versão', value: `v${v.version} · ${periodText(v)}` },
          ],
          warning: 'Escolha ontem para a retirada imediata.',
        },
      })
      .afterClosed()
      .subscribe((date) => {
        if (date) {
          this.api.retire(v.id, date).subscribe({
            next: (saved) => {
              this.notifications.success(`Versão ${saved.version} aposentada.`);
              this.versionList.reload();
            },
            error: (err: unknown) => this.fail(err),
          });
        }
      });
  }

  protected newVersion(): void {
    const v = this.selected();
    if (!v) {
      return;
    }
    this.saving.set(true);
    this.api
      .newVersion(v.id)
      .pipe(finalize(() => this.saving.set(false)))
      .subscribe({
        next: (created) => {
          this.notifications.success(`Rascunho da versão ${created.version} criado a partir da versão ${v.version}.`);
          this.show(created.id);
        },
        error: (err: unknown) => this.fail(err),
      });
  }

  private discardDraft(v: TermTemplateView): void {
    this.confirm
      .confirm({
        title: `Descartar rascunho v${v.version}`,
        message: 'O texto deste rascunho é apagado. As versões publicadas não mudam.',
        confirmLabel: 'Descartar',
        destructive: true,
        details: [{ label: 'Credor', value: this.creditorName() }],
      })
      .subscribe(() =>
        this.api.discard(v.id).subscribe({
          next: () => {
            this.notifications.success('Rascunho descartado.');
            this.show(null);
          },
          error: (err: unknown) => this.fail(err),
        }),
      );
  }

  /** Mostra a versão (ou a padrão da ficha) e recarrega a lista de versões. */
  private show(versionId: string | null): void {
    this.versionList.reload();
    void this.router.navigate([TERM_TEMPLATES_ROUTE, this.creditorId()], { queryParams: versionId ? { versao: versionId } : {} });
  }

  private load(v: TermTemplateView | null): void {
    this.formError.set(null);
    this.form.reset({
      title: v?.title ?? '',
      preamble: v?.preamble ?? '',
      clauses: v?.clauses ?? '',
      forum: v?.forum ?? '',
      signingCity: v?.signingCity ?? '',
      debtorDocument: v?.debtorDocument ?? 'MASKED',
    });
    this.dirty.set(false);
  }

  private fail(err: unknown): void {
    this.notifications.error(termTemplateError(toApiError(err)).message);
  }
}
