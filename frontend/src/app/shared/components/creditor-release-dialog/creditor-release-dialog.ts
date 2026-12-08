import { Component, inject } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { DIALOG_DATA, DialogRef } from '../../dialog/dialog-ref';
import { DIALOG_DIRECTIVES } from '../../dialog/dialog.directives';
import { Icon } from '../icon/icon';

/** Motivo da retomada da cobrança suspensa pelo credor no portal (lista fechada; o credor vê no pedido de origem). */
export type CreditorReleaseReason = 'CREDITOR_ASKED' | 'SITUATION_RESOLVED' | 'SUSPENDED_BY_MISTAKE';

export const CREDITOR_RELEASE_REASONS: readonly { value: CreditorReleaseReason; label: string }[] = [
  { value: 'CREDITOR_ASKED', label: 'O credor pediu a retomada' },
  { value: 'SITUATION_RESOLVED', label: 'A situação que motivou a suspensão foi resolvida' },
  { value: 'SUSPENDED_BY_MISTAKE', label: 'A suspensão foi feita por engano' },
];

export interface CreditorReleaseDialogData {
  /** "título" ou "caso" (vai no texto). */
  target: 'título' | 'caso';
  /** Resumo: o registro e, quando houver, "Suspenso em" e "Motivo do credor" (rótulos, nunca códigos). */
  details?: readonly { label: string; value: string }[];
}

/**
 * Retomada da cobrança que a pessoa do credor suspendeu pelo portal (Portal 3): o motivo é escolhido numa lista fechada
 * (nunca texto livre) e o credor recebe a mensagem no pedido de origem. Devolve o código do motivo (ou nada, se cancelar).
 */
@Component({
  selector: 'app-creditor-release-dialog',
  imports: [ReactiveFormsModule, ...DIALOG_DIRECTIVES, Icon],
  template: `
    <div class="modal-header">
      <h2 appDialogTitle class="h5 mb-0">Retomar cobrança suspensa pelo credor</h2>
      <button type="button" class="btn-close" aria-label="Cancelar" appDialogClose></button>
    </div>
    <form class="d-flex flex-column overflow-hidden" [formGroup]="form" (ngSubmit)="submit()" novalidate>
      <div class="modal-body">
        <p class="app-dialog-message">
          O credor suspendeu a cobrança deste {{ data.target }} pelo portal. Ao retomar, a cobrança volta a correr: o devedor
          entra de novo na fila de contato e nas réguas de mensagens. O credor recebe uma mensagem no pedido com o motivo
          escolhido.
        </p>
        @if (data.details?.length) {
          <dl class="app-definition-list mb-3">
            @for (d of data.details; track d.label) {
              <dt>{{ d.label }}</dt>
              <dd>{{ d.value }}</dd>
            }
          </dl>
        }
        <fieldset>
          <legend class="form-label">Motivo da retomada</legend>
          @for (r of reasons; track r.value; let first = $first) {
            <div class="form-check">
              <input class="form-check-input" type="radio" [id]="'crl-' + r.value" formControlName="reason" [value]="r.value"
                     [attr.ngbAutofocus]="first ? '' : null" />
              <label class="form-check-label" [for]="'crl-' + r.value">{{ r.label }}</label>
            </div>
          }
        </fieldset>
        @if (form.touched && form.invalid) {
          <div class="invalid-feedback d-block" role="alert"><app-icon name="exclamation-circle" /> Escolha o motivo da retomada.</div>
        }
      </div>
      <div class="modal-footer">
        <button class="btn btn-link" type="button" appDialogClose>Cancelar</button>
        <button class="btn btn-primary" type="submit">Retomar</button>
      </div>
    </form>
  `,
})
export class CreditorReleaseDialog {
  private readonly ref = inject<DialogRef<CreditorReleaseReason>>(DialogRef);
  protected readonly data = inject<CreditorReleaseDialogData>(DIALOG_DATA);
  protected readonly reasons = CREDITOR_RELEASE_REASONS;
  protected readonly form = inject(FormBuilder).nonNullable.group({
    reason: ['' as CreditorReleaseReason | '', Validators.required],
  });

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.ref.close(this.form.getRawValue().reason as CreditorReleaseReason);
  }
}
