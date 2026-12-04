import { Component, ElementRef, Injector, afterNextRender, computed, effect, inject, signal, untracked } from '@angular/core';
import { rxResource, takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { finalize } from 'rxjs';
import { toApiError } from '../../../../core/http/problem';
import { NotificationService } from '../../../../core/notification/notification.service';
import { Icon } from '../../../../shared/components/icon/icon';
import { Skeleton } from '../../../../shared/components/skeleton/skeleton';
import { DIALOG_DATA, DialogRef } from '../../../../shared/dialog/dialog-ref';
import { DIALOG_DIRECTIVES } from '../../../../shared/dialog/dialog.directives';
import { DocumentMask } from '../../../../shared/directives/document-mask';
import { FORM_FIELD } from '../../../../shared/forms/field';
import { formatDocument } from '../../../../shared/validation/document';
import { errorMessage } from '../../../../shared/validation/error-messages';
import { applyServerErrors } from '../../../../shared/validation/server-errors';
import { AppValidators, Limits, Patterns } from '../../../../shared/validation/validators';
import { TenantView } from '../../../organization/data/organization.models';
import { PlatformTenantsApi, TenantRegistration } from '../../data/platform.api';

type Field = 'slug' | 'legalName' | 'tradeName' | 'cnpj' | 'reason';

const digits = (value: string): string => value.replace(/\D/g, '');

/**
 * Correção do cadastro de uma assessoria pela plataforma: razão social, nome fantasia, CNPJ (correção da mesma empresa,
 * com confirmação) e, só antes do primeiro uso, o identificador de acesso. Motivo obrigatório; a assessoria vê a
 * correção na auditoria dela e recebe aviso por e-mail.
 */
@Component({
  selector: 'app-tenant-edit',
  imports: [Icon, Skeleton, ...FORM_FIELD, ReactiveFormsModule, ...DIALOG_DIRECTIVES, DocumentMask],
  template: `
    <div class="modal-header">
      <h2 appDialogTitle class="h5 mb-0">Editar dados de {{ row.tradeName }}</h2>
      <button type="button" class="btn-close" aria-label="Cancelar" appDialogClose></button>
    </div>
    @if (registration.isLoading() && !registration.hasValue()) {
      <div class="modal-body" aria-busy="true">
        <span class="visually-hidden">Carregando o cadastro da assessoria…</span>
        <app-skeleton [rows]="5" />
      </div>
    } @else if (registration.status() === 'error' && !registration.hasValue()) {
      <div class="modal-body">
        <div class="alert alert-danger d-flex align-items-start gap-2" role="alert">
          <app-icon name="exclamation-circle" />
          <span>Não foi possível carregar o cadastro da assessoria.</span>
        </div>
      </div>
      <div class="modal-footer">
        <button class="btn btn-link" type="button" appDialogClose>Cancelar</button>
        <button class="btn btn-primary" type="button" (click)="registration.reload()">Tentar novamente</button>
      </div>
    } @else {
      <form class="d-flex flex-column overflow-hidden" [formGroup]="form" (ngSubmit)="save()" novalidate>
        <div class="modal-body">
          @for (e of generalErrors(); track e) {
            <div class="alert alert-danger d-flex align-items-start gap-2" role="alert">
              <app-icon name="exclamation-circle" /><span>{{ e }}</span>
            </div>
          }
          @if (nothingChanged()) {
            <div class="alert alert-info d-flex align-items-start gap-2" aria-live="polite">
              <app-icon name="info-circle" /><span>Nenhuma alteração para salvar. Corrija algum campo ou cancele.</span>
            </div>
          }
          @if (stale()) {
            <div class="alert alert-warning d-flex align-items-start gap-2" role="alert">
              <app-icon name="exclamation-triangle" />
              <span class="flex-grow-1">O cadastro mudou enquanto você editava. Recarregue para ver os dados atuais e refaça a correção; o motivo continua preenchido.</span>
              <button class="btn btn-sm btn-outline-secondary" type="button" (click)="reloadRegistration()">Recarregar</button>
            </div>
          }
          <div class="app-form-grid row-gap-3">
            <app-field
              class="app-span-all"
              label="Identificador de acesso"
              [hint]="slugEditable() ? 'Usado no login e no endereço do portal do credor. Pode ser trocado enquanto ninguém entrou na assessoria.' : 'Não pode mais ser trocado: a assessoria já está em uso (login, links e portal do credor dependem dele).'"
              [error]="message('slug')"
            >
              <input appInput formControlName="slug" class="font-monospace" maxlength="50" autocapitalize="off" spellcheck="false" />
            </app-field>
            <app-field class="app-span-all" label="Razão social" [error]="message('legalName')">
              <input appInput formControlName="legalName" ngbAutofocus [maxlength]="limits.legalName" />
            </app-field>
            <app-field label="Nome fantasia" hint="Aparece nas mensagens que a assessoria envia." [error]="message('tradeName')">
              <input appInput formControlName="tradeName" [maxlength]="limits.legalName" />
            </app-field>
            <app-field label="CNPJ" [error]="message('cnpj')">
              <input appInput formControlName="cnpj" appDocumentMask="CNPJ" maxlength="18" />
            </app-field>
            @if (cnpjChanged()) {
              <div class="app-span-all form-check">
                <input class="form-check-input" type="checkbox" id="tenant-edit-cnpj-confirm" formControlName="cnpjConfirmed"
                  [class.is-invalid]="cnpjConfirmMissing()" [attr.aria-invalid]="cnpjConfirmMissing() || null"
                  [attr.aria-describedby]="cnpjConfirmMissing() ? 'tenant-edit-cnpj-confirm-error tenant-edit-cnpj-confirm-hint' : 'tenant-edit-cnpj-confirm-hint'" />
                <label class="form-check-label" for="tenant-edit-cnpj-confirm">
                  Confirmo que é a correção do CNPJ da mesma empresa
                </label>
                <div id="tenant-edit-cnpj-confirm-hint" class="form-text">
                  A troca da empresa contratante segue o contrato, fora do sistema.
                </div>
                <div id="tenant-edit-cnpj-confirm-error" class="invalid-feedback d-block" aria-live="polite">
                  @if (cnpjConfirmMissing()) {
                    Confirme para corrigir o CNPJ.
                  }
                </div>
              </div>
            }
            <app-field class="app-span-all" label="Motivo" hint="Fica na auditoria da plataforma e na da assessoria." [error]="message('reason')">
              <textarea appInput formControlName="reason" rows="3" [maxlength]="limits.reason"></textarea>
            </app-field>
          </div>
          <p class="app-muted small mt-3 mb-0">
            Os administradores da assessoria recebem um e-mail com os campos alterados.
          </p>
        </div>
        <div class="modal-footer">
          <button class="btn btn-link" type="button" appDialogClose>Cancelar</button>
          <button class="btn btn-primary" type="submit" [disabled]="saving() || stale() || registration.isLoading()">Salvar</button>
        </div>
      </form>
    }
  `,
})
export class TenantEdit {
  private readonly ref = inject<DialogRef<TenantView>>(DialogRef);
  private readonly api = inject(PlatformTenantsApi);
  private readonly notifications = inject(NotificationService);
  protected readonly row = inject<TenantView>(DIALOG_DATA);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  protected readonly limits = Limits;
  protected readonly saving = signal(false);
  protected readonly stale = signal(false);
  protected readonly nothingChanged = signal(false);
  protected readonly submitted = signal(false);
  protected readonly generalErrors = signal<string[]>([]);

  protected readonly form = inject(FormBuilder).nonNullable.group({
    slug: ['', [AppValidators.notBlank, Validators.pattern(Patterns.tenantSlug)]],
    legalName: ['', [AppValidators.notBlank, Validators.maxLength(Limits.legalName)]],
    tradeName: ['', [AppValidators.notBlank, Validators.maxLength(Limits.legalName)]],
    cnpj: ['', [AppValidators.notBlank, AppValidators.document('CNPJ')]],
    cnpjConfirmed: [false],
    reason: ['', [AppValidators.notBlank, Validators.maxLength(Limits.reason)]],
  });

  protected readonly registration = rxResource({ stream: () => this.api.registration(this.row.id) });
  protected readonly slugEditable = computed(() => this.registration.value()?.slugEditable ?? false);
  private readonly values = toSignal(this.form.valueChanges, { initialValue: this.form.getRawValue() });
  protected readonly cnpjChanged = computed(() => {
    const current = this.registration.value()?.tenant.cnpj;
    const typed = this.values().cnpj ?? '';
    return !!current && digits(typed).length === 14 && digits(typed) !== current;
  });
  protected readonly cnpjConfirmMissing = computed(
    () => this.submitted() && this.cnpjChanged() && !this.values().cnpjConfirmed,
  );

  constructor() {
    // CNPJ digitado de novo: a confirmação vale para o CNPJ que estava na tela
    this.form.controls.cnpj.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe(() => this.form.controls.cnpjConfirmed.setValue(false, { emitEvent: false }));
    effect(() => {
      const r = this.registration.value();
      if (r) {
        untracked(() => this.fill(r));
      }
    });
  }

  /** Preenche com o cadastro atual a cada carga (inclusive ao recarregar depois de um conflito), mantendo o motivo. */
  private fill(r: TenantRegistration): void {
    this.form.reset({
      slug: r.tenant.slug,
      legalName: r.tenant.legalName,
      tradeName: r.tenant.tradeName,
      cnpj: formatDocument(r.tenant.cnpj, 'CNPJ'),
      cnpjConfirmed: false,
      reason: this.form.controls.reason.value,
    });
    if (r.slugEditable) {
      this.form.controls.slug.enable({ emitEvent: false });
    } else {
      this.form.controls.slug.disable({ emitEvent: false });
    }
    afterNextRender(
      () => this.host.nativeElement.querySelector<HTMLInputElement>('[formControlName="legalName"]')?.focus(),
      { injector: this.injector },
    );
  }

  protected message(field: Field): string {
    const errors = this.form.controls[field].errors;
    if (field === 'slug' && errors?.['pattern']) {
      return 'Use 3 a 50 caracteres: letras minúsculas, números e hífen (sem hífen nas pontas).';
    }
    return errorMessage(errors);
  }

  protected reloadRegistration(): void {
    this.stale.set(false);
    this.generalErrors.set([]);
    this.registration.reload();
  }

  protected save(): void {
    this.submitted.set(true);
    this.nothingChanged.set(false);
    const current = this.registration.value();
    if (!current || this.form.invalid || this.saving() || this.cnpjConfirmMissing()) {
      this.form.markAllAsTouched();
      return;
    }
    const v = this.form.getRawValue();
    const request = {
      version: current.tenant.version,
      slug: v.slug.trim().toLowerCase(),
      legalName: v.legalName.trim(),
      tradeName: v.tradeName.trim(),
      cnpj: v.cnpj,
      reason: v.reason.trim(),
    };
    const t = current.tenant;
    if (
      request.slug === t.slug &&
      request.legalName === t.legalName &&
      request.tradeName === t.tradeName &&
      digits(request.cnpj) === t.cnpj
    ) {
      this.nothingChanged.set(true);
      return;
    }
    this.nothingChanged.set(false);
    this.saving.set(true);
    this.generalErrors.set([]);
    this.stale.set(false);
    this.api
      .correct(t.id, request)
      .pipe(finalize(() => this.saving.set(false)))
      .subscribe({
        next: (updated) => {
          this.notifications.success('Dados da assessoria salvos. Os administradores dela foram avisados por e-mail.');
          this.ref.close(updated);
        },
        error: (err: unknown) => {
          const error = toApiError(err);
          if (error.code === 'tenant.stale') {
            this.stale.set(true);
            return;
          }
          this.generalErrors.set(applyServerErrors(this.form, error));
        },
      });
  }
}
