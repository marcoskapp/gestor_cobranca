import { DecimalPipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { NgbInputDatepicker } from '@ng-bootstrap/ng-bootstrap';
import { finalize } from 'rxjs';
import { ApiError, toApiError, userMessage } from '../../core/http/problem';
import { Icon } from '../../shared/components/icon/icon';
import { DIALOG_DATA, DialogRef } from '../../shared/dialog/dialog-ref';
import { DIALOG_DIRECTIVES } from '../../shared/dialog/dialog.directives';
import { FORM_FIELD } from '../../shared/forms/field';
import { toDateStruct, toLocalDate } from '../../shared/models/dates';
import { AppDatePipe } from '../../shared/pipes/date-time.pipe';
import { CreditorDisputesApi } from '../data/creditor-disputes.api';
import { CreditorDisputeDetail, CreditorReturnReportOutcome, RETURN_REPORT_NOTE_MAX } from '../data/creditor.models';

export interface ReturnReportDialogData {
  detail: CreditorDisputeDetail;
  /** Hoje (yyyy-MM-dd); padrão: a data local. */
  today?: string;
}

export type ReturnReportResult = CreditorDisputeDetail | { reload: true; message: string };

/** Conflitos em que a declaração não cabe mais (a espera mudou): o diálogo fecha e a ficha recarrega. */
const RELOAD_CONFLICTS = new Set(['dispute.return_not_awaiting', 'dispute.not_open', 'concurrent_modification', 'data_integrity']);

/** yyyy-MM-dd para dd/mm/aaaa (mensagem de erro do campo). */
function brDate(iso: string): string {
  const [y, m, d] = iso.slice(0, 10).split('-');
  return `${d}/${m}/${y}`;
}

function reportMessage(error: ApiError): string {
  if (error.status === 404) {
    return 'Esta contestação não está mais disponível. Volte à lista de contestações.';
  }
  if (error.status === 409 && RELOAD_CONFLICTS.has(error.code ?? '')) {
    return 'A devolução mudou enquanto você informava (por exemplo, a assessoria já registrou o recebimento ou mudou o prazo). Atualizamos a página abaixo.';
  }
  if (error.status === 429) {
    return 'Muitos envios em pouco tempo. Aguarde um minuto e tente de novo.';
  }
  if (error.status === 422) {
    return error.detail ?? 'Confira os dados e tente de novo.';
  }
  return userMessage(error);
}

/**
 * Informar se recebeu o produto devolvido (fase C1). A informação não muda a contestação: a assessoria confere e
 * confirma (ou não, com o motivo). "Não recebi" só depois do prazo da devolução. Uma nova informação substitui a anterior
 * ainda não confirmada.
 */
@Component({
  selector: 'app-creditor-return-report-dialog',
  imports: [DecimalPipe, ReactiveFormsModule, NgbInputDatepicker, AppDatePipe, Icon, ...DIALOG_DIRECTIVES, ...FORM_FIELD],
  host: { class: 'd-flex flex-column overflow-hidden' },
  template: `
    <div class="modal-header">
      <h2 appDialogTitle class="h5 mb-0">Informar recebimento · protocolo {{ data.detail.dispute.protocol }}</h2>
      <button type="button" class="btn-close" aria-label="Cancelar" appDialogClose></button>
    </div>
    <form class="d-flex flex-column overflow-hidden" [formGroup]="form" (ngSubmit)="submit()" novalidate>
      <div class="modal-body">
        <p class="app-dialog-message">
          A assessoria confere a sua informação e confirma o recebimento. Até lá, nada muda na contestação.
        </p>
        @if (open; as o) {
          <div class="alert alert-info d-flex gap-2" role="note">
            <app-icon name="info-circle" />
            <span>Já há uma informação {{ o.mine ? 'sua' : 'do seu time' }} aguardando a assessoria. Este envio a substitui.</span>
          </div>
        }
        <fieldset class="mb-3" [attr.aria-describedby]="choiceMissing() ? 'rr-outcome-error' : 'rr-outcome-hint'">
          <legend class="form-label fs-6">O produto devolvido chegou?</legend>
          <div class="form-check">
            <input class="form-check-input" type="radio" id="rr-received" formControlName="outcome" value="RECEIVED" />
            <label class="form-check-label" for="rr-received">Recebi o produto</label>
          </div>
          <div class="form-check">
            @if (canSayNotReceived) {
              <input class="form-check-input" type="radio" id="rr-not" formControlName="outcome" value="NOT_RECEIVED" />
            } @else {
              <!-- antes do prazo a opção não existe no formulário: rádio nativo desabilitado, fora do controle reativo -->
              <input class="form-check-input" type="radio" id="rr-not" disabled aria-describedby="rr-outcome-hint" />
            }
            <label class="form-check-label" for="rr-not">Não recebi</label>
          </div>
          <div class="form-text" id="rr-outcome-hint">
            @if (canSayNotReceived) {
              O prazo da devolução venceu em {{ dueDate | appDate: 'date' }}.
            } @else {
              "Não recebi" fica disponível depois do prazo da devolução ({{ dueDate | appDate: 'date' }}).
            }
          </div>
          @if (choiceMissing()) {
            <div class="invalid-feedback d-block" id="rr-outcome-error" role="alert">Escolha se recebeu o produto.</div>
          }
        </fieldset>
        @if (outcome() === 'RECEIVED') {
          <app-field class="mb-3" label="Recebido em" [error]="dateError">
            <div class="input-group">
              <input appInput ngbDatepicker #on="ngbDatepicker" formControlName="reportedOn" placeholder="dd/mm/aaaa"
                     [minDate]="minDate" [maxDate]="maxDate" required />
              <button type="button" class="btn btn-outline-secondary" (click)="on.toggle()" aria-label="Abrir calendário">
                <app-icon name="calendar-event" />
              </button>
            </div>
          </app-field>
        }
        <app-field label="Observação" [hintEnd]="(form.controls.note.value.length | number) + ' / ' + (noteMax | number)"
                   hint="Opcional. Ex.: estado do produto. Sem dados além do necessário.">
          <textarea appInput formControlName="note" rows="3" [maxlength]="noteMax"></textarea>
        </app-field>
        @if (error()) {
          <div class="alert alert-danger d-flex align-items-start gap-2 mt-3" role="alert"><app-icon name="exclamation-circle" /><span>{{ error() }}</span></div>
        }
      </div>
      <div class="modal-footer">
        <button class="btn btn-link" type="button" appDialogClose>Cancelar</button>
        <button class="btn btn-primary" type="submit" [disabled]="busy()">Enviar informação</button>
      </div>
    </form>
  `,
})
export class CreditorReturnReportDialog {
  protected readonly data = inject<ReturnReportDialogData>(DIALOG_DATA);
  private readonly ref = inject<DialogRef<ReturnReportResult>>(DialogRef);
  private readonly api = inject(CreditorDisputesApi);
  private readonly today = this.data.today ?? toLocalDate(new Date())!;
  /** A mesma em todas as tentativas deste envio: a repetição não grava duas vezes. */
  private readonly idempotencyKey = globalThis.crypto.randomUUID();
  protected readonly noteMax = RETURN_REPORT_NOTE_MAX;
  protected readonly dueDate = this.data.detail.productReturn?.dueDate ?? '';
  /** Mesma regra do servidor: "não recebi" só depois do prazo. */
  protected readonly canSayNotReceived = !!this.dueDate && this.today > this.dueDate;
  protected readonly maxDate = toDateStruct(this.today);
  /** Início da espera: o recebimento não pode ser anterior (mesma regra do servidor). */
  /** Início da espera vindo do servidor (no fuso do negócio): o diálogo só abre com a devolução aguardando. */
  private readonly awaitedOn = this.data.detail.productReturn!.awaitedOn;
  protected readonly minDate = toDateStruct(this.awaitedOn);
  protected readonly dateError = `Informe uma data entre ${brDate(this.awaitedOn)} e hoje.`;
  /** Informação ainda aberta: este envio a substitui; o que ela disse já vem escolhido. */
  protected readonly open = this.data.detail.productReturn?.report?.status === 'OPEN' ? this.data.detail.productReturn.report : null;
  private readonly prefill: CreditorReturnReportOutcome | null =
    this.open && (this.open.outcome === 'RECEIVED' || this.canSayNotReceived) ? this.open.outcome : null;
  protected readonly form = new FormGroup({
    outcome: new FormControl<CreditorReturnReportOutcome | null>(this.prefill, [Validators.required]),
    reportedOn: new FormControl<string | null>(this.open?.reportedOn ?? this.today),
    note: new FormControl('', { nonNullable: true, validators: [Validators.maxLength(RETURN_REPORT_NOTE_MAX)] }),
  });
  protected readonly outcome = toSignal(this.form.controls.outcome.valueChanges, { initialValue: this.prefill });
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly choiceMissing = signal(false);

  protected submit(): void {
    const { outcome, reportedOn, note } = this.form.getRawValue();
    this.choiceMissing.set(outcome === null);
    const badDate = outcome === 'RECEIVED'
      && (!reportedOn || reportedOn > this.today || reportedOn < this.awaitedOn);
    if (badDate) {
      this.form.controls.reportedOn.setErrors({ range: true });
    }
    if (outcome === null || badDate || (outcome === 'NOT_RECEIVED' && !this.canSayNotReceived) || this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    if (this.busy()) {
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    this.api
      .reportReturn(this.data.detail.dispute.id,
        { outcome, reportedOn: outcome === 'RECEIVED' ? reportedOn : null, note: note.trim() || null }, this.idempotencyKey)
      .pipe(finalize(() => this.busy.set(false)))
      .subscribe({
        next: (detail) => this.ref.close(detail),
        error: (err: unknown) => {
          const e = toApiError(err);
          if (e.status === 404 || (e.status === 409 && RELOAD_CONFLICTS.has(e.code ?? ''))) {
            this.ref.close({ reload: true, message: reportMessage(e) });
            return;
          }
          this.error.set(reportMessage(e));
        },
      });
  }
}
