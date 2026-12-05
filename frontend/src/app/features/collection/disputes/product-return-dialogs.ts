import { Component, effect, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { NgbInputDatepicker } from '@ng-bootstrap/ng-bootstrap';
import { finalize } from 'rxjs';
import { toApiError, userMessage } from '../../../core/http/problem';
import { NotificationService } from '../../../core/notification/notification.service';
import { Icon } from '../../../shared/components/icon/icon';
import { DIALOG_DATA, DialogRef } from '../../../shared/dialog/dialog-ref';
import { DIALOG_DIRECTIVES } from '../../../shared/dialog/dialog.directives';
import { FORM_FIELD } from '../../../shared/forms/field';
import { toDateStruct } from '../../../shared/models/dates';
import { AppDatePipe } from '../../../shared/pipes/date-time.pipe';
import { DisputesApi } from '../data/collection.api';
import { DisputeView } from '../data/collection.models';
import { addDays, zonedNow } from '../data/collection.rules';
import { RETURN_MAX_DAYS } from './dispute.rules';

export interface AwaitReturnData {
  dispute: DisputeView;
  /** Prazo sugerido: o informado pelo credor no aceite ou o padrão. */
  suggestedDueDate: string;
  /** O prazo veio da resposta do credor. */
  fromCreditor: boolean;
}

/**
 * Aguardar a devolução do produto (ou prorrogar o prazo) depois do aceite do credor (decisão 1860). A cobrança continua
 * parada; vencido o prazo, o sistema só avisa e uma pessoa confirma se houve devolução.
 */
@Component({
  selector: 'app-await-return-dialog',
  imports: [ReactiveFormsModule, NgbInputDatepicker, Icon, AppDatePipe, ...DIALOG_DIRECTIVES, ...FORM_FIELD],
  host: { class: 'd-flex flex-column overflow-hidden' },
  template: `
    <div class="modal-header">
      <h2 appDialogTitle class="h5 mb-0">{{ extending ? 'Prorrogar prazo da devolução' : 'Aguardar devolução do produto' }}</h2>
      <button type="button" class="btn-close" aria-label="Fechar" appDialogClose></button>
    </div>
    <form class="d-flex flex-column overflow-hidden" [formGroup]="form" (ngSubmit)="save()" novalidate>
      <div class="modal-body">
        @if (error()) {
          <div class="alert alert-danger d-flex gap-2" role="alert"><app-icon name="exclamation-circle" /><span>{{ error() }}</span></div>
        }
        <p class="app-dialog-message">
          A contestação continua aberta e a cobrança, parada. Se o prazo vencer, a contestação aparece para a supervisão e
          você confirma se o produto foi devolvido.
        </p>
        <app-field label="Devolver até" [hint]="hint" error="Escolha uma data entre amanhã e 90 dias.">
          <div class="input-group">
            <input appInput ngbDatepicker #due="ngbDatepicker" formControlName="dueDate" placeholder="dd/mm/aaaa"
                   [minDate]="minDate" [maxDate]="maxDate" required />
            <button type="button" class="btn btn-outline-secondary" (click)="due.toggle()" aria-label="Abrir calendário">
              <app-icon name="calendar-event" />
            </button>
          </div>
        </app-field>
        @if (extending && data.dispute.productReturn; as r) {
          <p class="app-muted mt-2 mb-0">Prazo atual: {{ r.dueDate | appDate: 'date' }}.</p>
        }
      </div>
      <div class="modal-footer">
        <button type="button" class="btn btn-link" appDialogClose>Cancelar</button>
        <button type="submit" class="btn btn-primary" [disabled]="busy()">{{ extending ? 'Prorrogar' : 'Aguardar devolução' }}</button>
      </div>
    </form>
  `,
})
export class AwaitReturnDialog {
  protected readonly data = inject<AwaitReturnData>(DIALOG_DATA);
  private readonly ref = inject<DialogRef<DisputeView>>(DialogRef);
  private readonly api = inject(DisputesApi);
  private readonly notifications = inject(NotificationService);
  private readonly today = zonedNow().date;
  protected readonly extending = this.data.dispute.productReturn?.status === 'AWAITING';
  protected readonly minDate = toDateStruct(addDays(this.today, 1));
  protected readonly maxDate = toDateStruct(addDays(this.today, RETURN_MAX_DAYS));
  protected readonly hint = this.data.fromCreditor && !this.extending ? 'Prazo informado pelo credor no aceite.' : 'Até 90 dias a partir de hoje.';
  protected readonly form = new FormGroup({
    dueDate: new FormControl<string | null>(this.data.suggestedDueDate, [Validators.required]),
  });
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  protected save(): void {
    const control = this.form.controls.dueDate;
    const value = control.value;
    if (!value || value <= this.today || value > addDays(this.today, RETURN_MAX_DAYS)) {
      control.setErrors({ range: true });
      control.markAsTouched();
      return;
    }
    this.busy.set(true);
    this.api
      .awaitReturn(this.data.dispute.id, value)
      .pipe(finalize(() => this.busy.set(false)))
      .subscribe({
        next: (d) => {
          this.notifications.success(this.extending ? 'Prazo da devolução prorrogado.' : 'Aguardando a devolução do produto.');
          this.ref.close(d);
        },
        error: (e) => this.error.set(userMessage(toApiError(e))),
      });
  }
}

export interface CloseReturnData {
  dispute: DisputeView;
}

/**
 * Registrar se o produto foi devolvido (decisão 1861): encerra a espera; a contestação continua aberta para a resolução
 * (procedente com cancelamento ou ajuste do título, ou improcedente com a retomada da cobrança).
 */
@Component({
  selector: 'app-close-return-dialog',
  imports: [ReactiveFormsModule, NgbInputDatepicker, Icon, ...DIALOG_DIRECTIVES, ...FORM_FIELD],
  host: { class: 'd-flex flex-column overflow-hidden' },
  template: `
    <div class="modal-header">
      <h2 appDialogTitle class="h5 mb-0">Registrar devolução</h2>
      <button type="button" class="btn-close" aria-label="Fechar" appDialogClose></button>
    </div>
    <form class="d-flex flex-column overflow-hidden" [formGroup]="form" (ngSubmit)="save()" novalidate>
      <div class="modal-body">
        @if (error()) {
          <div class="alert alert-danger d-flex gap-2" role="alert"><app-icon name="exclamation-circle" /><span>{{ error() }}</span></div>
        }
        <fieldset class="mb-3" [attr.aria-describedby]="choiceMissing() ? 'return-received-error' : null">
          <legend class="form-label fs-6">O credor recebeu o produto?</legend>
          <div class="form-check">
            <input class="form-check-input" type="radio" id="return-received" formControlName="received" [value]="true" />
            <label class="form-check-label" for="return-received">Sim, o produto foi devolvido</label>
          </div>
          <div class="form-check">
            <input class="form-check-input" type="radio" id="return-not" formControlName="received" [value]="false" />
            <label class="form-check-label" for="return-not">Não, o produto não foi devolvido</label>
          </div>
          @if (choiceMissing()) {
            <div class="invalid-feedback d-block" id="return-received-error" role="alert">Escolha se o produto foi devolvido.</div>
          }
        </fieldset>
        @if (received() === true) {
          <app-field label="Recebido pelo credor em" error="Informe a data (até hoje).">
            <div class="input-group">
              <input appInput ngbDatepicker #on="ngbDatepicker" formControlName="receivedOn" placeholder="dd/mm/aaaa" [maxDate]="maxDate" required />
              <button type="button" class="btn btn-outline-secondary" (click)="on.toggle()" aria-label="Abrir calendário">
                <app-icon name="calendar-event" />
              </button>
            </div>
          </app-field>
        }
        <p class="app-muted mt-3 mb-0">
          Depois, resolva a contestação: procedente para cancelar ou ajustar o título, ou improcedente para retomar a cobrança.
        </p>
      </div>
      <div class="modal-footer">
        <button type="button" class="btn btn-link" appDialogClose>Cancelar</button>
        <button type="submit" class="btn btn-primary" [disabled]="busy()">Registrar</button>
      </div>
    </form>
  `,
})
export class CloseReturnDialog {
  protected readonly data = inject<CloseReturnData>(DIALOG_DATA);
  private readonly ref = inject<DialogRef<DisputeView>>(DialogRef);
  private readonly api = inject(DisputesApi);
  private readonly notifications = inject(NotificationService);
  private readonly today = zonedNow().date;
  protected readonly maxDate = toDateStruct(this.today);
  protected readonly form = new FormGroup({
    received: new FormControl<boolean | null>(null, [Validators.required]),
    receivedOn: new FormControl<string | null>(this.today),
  });
  protected readonly received = toSignal(this.form.controls.received.valueChanges, { initialValue: null });
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly choiceMissing = signal(false);

  constructor() {
    // a mensagem some assim que a pessoa escolhe
    effect(() => {
      if (this.received() !== null) {
        this.choiceMissing.set(false);
      }
    });
  }

  protected save(): void {
    const { received, receivedOn } = this.form.getRawValue();
    this.choiceMissing.set(received === null);
    if (received === null || (received && (!receivedOn || receivedOn > this.today))) {
      if (received && (!receivedOn || receivedOn > this.today)) {
        this.form.controls.receivedOn.setErrors({ range: true });
      }
      this.form.markAllAsTouched();
      return;
    }
    this.busy.set(true);
    this.api
      .closeReturn(this.data.dispute.id, received, received ? receivedOn : null)
      .pipe(finalize(() => this.busy.set(false)))
      .subscribe({
        next: (d) => {
          this.notifications.success('Devolução registrada. Agora resolva a contestação.');
          this.ref.close(d);
        },
        error: (e) => this.error.set(userMessage(toApiError(e))),
      });
  }
}
