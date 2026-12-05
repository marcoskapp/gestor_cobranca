import { Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { Icon } from '../../../../shared/components/icon/icon';
import { DIALOG_DATA, DialogRef } from '../../../../shared/dialog/dialog-ref';
import { DIALOG_DIRECTIVES } from '../../../../shared/dialog/dialog.directives';
import { FORM_FIELD } from '../../../../shared/forms/field';
import { AppValidators, Limits } from '../../../../shared/validation/validators';
import { CANCELLATION_REASON_LABELS } from '../../data/debt.labels';
import { CancellationReason } from '../../data/debt.models';

export interface TitleCancelDialogData {
  /** Resumo do impacto (devedor, valor, situação). */
  details: readonly { label: string; value: string }[];
  /** Texto sugerido pelo atalho da contestação procedente. */
  suggestedReason?: string;
  /** Motivo padronizado sugerido (ex.: contestação procedente ou o motivo informado pelo credor na carga). */
  suggestedCode?: CancellationReason;
  /** O motivo sugerido veio da carga do credor (a dica diz de onde veio). */
  suggestedByCreditor?: boolean;
}

export interface TitleCancelResult {
  reasonCode: CancellationReason;
  reason: string;
}

const CONFIRMATION = 'CANCELAR';

/**
 * Cancelamento do título (irreversível) com o motivo padronizado — devolução do produto, pago ao credor, erro de
 * cadastro, acordo com o credor, contestação procedente ou outro — além do texto livre, para os indicadores da carteira.
 */
@Component({
  selector: 'app-title-cancel-dialog',
  imports: [ReactiveFormsModule, Icon, ...DIALOG_DIRECTIVES, ...FORM_FIELD],
  template: `
    <div class="modal-header">
      <h2 appDialogTitle class="h5 d-flex align-items-center gap-2 mb-0">
        <app-icon class="text-danger-emphasis" name="exclamation-triangle" />
        Cancelar título
      </h2>
      <button type="button" class="btn-close" aria-label="Cancelar" appDialogClose></button>
    </div>
    <div class="modal-body">
      <p class="app-dialog-message">O título deixa de existir para a cobrança. O razão e o histórico são preservados.</p>
      @if (data.details.length) {
        <dl class="app-definition-list tc-details">
          @for (d of data.details; track d.label) {
            <dt>{{ d.label }}</dt>
            <dd>{{ d.value }}</dd>
          }
        </dl>
      }
      <div class="alert alert-warning d-flex gap-2 align-items-start" role="note">
        <app-icon name="info-circle" />
        <span>Esta ação não pode ser desfeita.</span>
      </div>
      <app-field class="mb-3" label="Motivo" [hint]="codeHint"
                 error="Escolha o motivo.">
        <select appInput [formControl]="code" required>
          <option value="" disabled>Selecione</option>
          @for (c of codes; track c.value) {
            <option [ngValue]="c.value">{{ c.label }}</option>
          }
        </select>
      </app-field>
      <app-field class="mb-3" label="Detalhe" [hintEnd]="reason.value.length + ' / ' + maxReason" error="Descreva o motivo do cancelamento.">
        <textarea appInput [formControl]="reason" rows="3" [maxlength]="maxReason" required></textarea>
      </app-field>
      <app-field [label]="'Digite ' + confirmation + ' para confirmar'">
        <input appInput [formControl]="typed" autocomplete="off" spellcheck="false" />
      </app-field>
    </div>
    <div class="modal-footer">
      <!-- foco inicial em "Cancelar" (prevenção de erro, docs/tecnico/desenho/ux.md §2) -->
      <button type="button" class="btn btn-link" ngbAutofocus appDialogClose>Cancelar</button>
      <button type="button" class="btn btn-danger" [disabled]="!typedMatches()" (click)="confirm()">Cancelar título</button>
    </div>
  `,
  styles: `
    .tc-details {
      margin: 0 0 16px;
      padding: 12px 16px;
      border-radius: var(--bs-border-radius);
      background: var(--bs-tertiary-bg);
    }
  `,
})
export class TitleCancelDialog {
  protected readonly data = inject<TitleCancelDialogData>(DIALOG_DATA);
  private readonly ref = inject<DialogRef<TitleCancelResult>>(DialogRef);
  protected readonly confirmation = CONFIRMATION;
  protected readonly maxReason = Limits.reason;
  protected readonly codeHint = this.data.suggestedByCreditor && this.data.suggestedCode
    ? `O credor informou "${CANCELLATION_REASON_LABELS[this.data.suggestedCode]}" na carga. Confira antes de confirmar; o motivo entra nos indicadores da carteira.`
    : 'Usado nos indicadores da carteira (ex.: quantos títulos saem por devolução do produto).';
  protected readonly codes = Object.entries(CANCELLATION_REASON_LABELS).map(([value, label]) => ({ value: value as CancellationReason, label }));
  protected readonly code = new FormControl<CancellationReason | ''>(this.data.suggestedCode ?? '', {
    nonNullable: true,
    validators: [AppValidators.notBlank],
  });
  protected readonly reason = new FormControl((this.data.suggestedReason ?? '').slice(0, Limits.reason), {
    nonNullable: true,
    validators: [AppValidators.notBlank, Validators.maxLength(Limits.reason)],
  });
  protected readonly typed = new FormControl('', { nonNullable: true });
  private readonly typedValue = toSignal(this.typed.valueChanges, { initialValue: '' });
  protected readonly typedMatches = computed(() => this.typedValue().trim().toUpperCase() === CONFIRMATION);

  protected confirm(): void {
    if (!this.typedMatches()) {
      return;
    }
    if (this.code.invalid || this.reason.invalid) {
      this.code.markAsTouched();
      this.reason.markAsTouched();
      return;
    }
    this.ref.close({ reasonCode: this.code.value as CancellationReason, reason: this.reason.value.trim() });
  }
}
