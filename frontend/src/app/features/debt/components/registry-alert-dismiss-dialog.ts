import { Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { finalize } from 'rxjs';
import { toApiError, userMessage } from '../../../core/http/problem';
import { Icon } from '../../../shared/components/icon/icon';
import { DIALOG_DATA, DialogRef } from '../../../shared/dialog/dialog-ref';
import { DIALOG_DIRECTIVES } from '../../../shared/dialog/dialog.directives';
import { FORM_FIELD } from '../../../shared/forms/field';
import { AppValidators } from '../../../shared/validation/validators';
import {
  ALERT_NOTE_MAX,
  COMPANY_QUALIFICATION_ERROR_LABELS,
  CompanyQualificationApi,
  RegistryAlertView,
  alertSituationLabel,
  monthLabel,
} from '../data/company-qualification';

export interface RegistryAlertDismissDialogData {
  alert: RegistryAlertView;
}

/**
 * Dispensa de um alerta da Receita com motivo (decisão 1772): o mesmo fato da Receita não volta a gerar alerta. O
 * servidor exige escopo sobre todos os credores do devedor; o motivo não vai para a auditoria.
 */
@Component({
  selector: 'app-registry-alert-dismiss-dialog',
  imports: [Icon, ReactiveFormsModule, ...FORM_FIELD, ...DIALOG_DIRECTIVES],
  template: `
    <div class="modal-header">
      <h2 appDialogTitle class="h5 mb-0">Dispensar o alerta da Receita</h2>
      <button type="button" class="btn-close" aria-label="Cancelar" appDialogClose></button>
    </div>
    <form class="d-flex flex-column overflow-hidden" [formGroup]="form" (ngSubmit)="send()" novalidate>
      <div class="modal-body">
        <p class="app-dialog-message">
          <strong>{{ situation }}</strong> (base de {{ month }}). O mesmo fato não volta a gerar alerta; se a Receita mudar a situação, um alerta novo aparece.
        </p>
        @if (error()) {
          <div class="alert alert-danger d-flex gap-2 align-items-start" role="alert"><app-icon name="exclamation-circle" /><span>{{ error() }}</span></div>
        }
        <app-field
          label="Motivo"
          hint="Por que não há o que fazer agora (ex.: credor confirmou que a empresa segue operando). Não escreva dado de pessoa física."
          [hintEnd]="length() + ' / ' + max"
          [error]="noteError()"
        >
          <textarea appInput formControlName="note" rows="3" [attr.maxlength]="max" required></textarea>
        </app-field>
      </div>
      <div class="modal-footer">
        <button class="btn btn-link" type="button" appDialogClose ngbAutofocus>Cancelar</button>
        <button type="submit" class="btn btn-primary" [disabled]="sending()">Dispensar</button>
      </div>
    </form>
  `,
})
export class RegistryAlertDismissDialog {
  protected readonly data = inject<RegistryAlertDismissDialogData>(DIALOG_DATA);
  private readonly ref = inject<DialogRef<RegistryAlertView>>(DialogRef);
  private readonly api = inject(CompanyQualificationApi);
  protected readonly max = ALERT_NOTE_MAX;
  protected readonly situation = alertSituationLabel(this.data.alert);
  protected readonly month = monthLabel(this.data.alert.referenceMonth);
  protected readonly sending = signal(false);
  protected readonly error = signal<string | null>(null);

  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly form = this.fb.group({
    note: ['', [Validators.required, AppValidators.notBlank, Validators.maxLength(ALERT_NOTE_MAX)]],
  });
  private readonly note = toSignal(this.form.controls.note.valueChanges, { initialValue: '' });
  private readonly status = toSignal(this.form.controls.note.statusChanges, { initialValue: this.form.controls.note.status });
  protected readonly length = computed(() => this.note().length);
  protected readonly noteError = computed(() => {
    this.status();
    return this.form.controls.note.hasError('maxlength') ? `Até ${ALERT_NOTE_MAX} caracteres.` : 'Informe o motivo da dispensa.';
  });

  protected send(): void {
    if (this.form.invalid || this.sending()) {
      this.form.markAllAsTouched();
      return;
    }
    this.sending.set(true);
    this.error.set(null);
    this.api
      .dismissAlert(this.data.alert.id, this.form.getRawValue().note.trim())
      .pipe(finalize(() => this.sending.set(false)))
      .subscribe({
        next: (saved) => this.ref.close(saved),
        error: (err: unknown) => {
          const e = toApiError(err);
          this.error.set((e.code && COMPANY_QUALIFICATION_ERROR_LABELS[e.code]) || userMessage(e));
        },
      });
  }
}
