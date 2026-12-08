import { Component, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { finalize } from 'rxjs';
import { ApiError, toApiError, userMessage } from '../../core/http/problem';
import { Icon } from '../../shared/components/icon/icon';
import { DIALOG_DATA, DialogRef } from '../../shared/dialog/dialog-ref';
import { DIALOG_DIRECTIVES } from '../../shared/dialog/dialog.directives';
import { FORM_FIELD } from '../../shared/forms/field';
import { CreditorRequestsApi } from '../data/creditor-requests.api';
import {
  CREDITOR_REQUEST_LIMITS,
  CREDITOR_SUSPENSION_REASON_LABELS,
  CreditorRequestDetail,
  CreditorSuspensionReason,
  CreditorSuspensionTarget,
} from '../data/creditor-requests.models';

/** Dados do diálogo: o título da ficha (já conferido pelo servidor) e se há acordo em vigor nele. */
export interface CreditorSuspendDialogData {
  titleId: string;
  reference: string;
  agreementInForce: boolean;
  /** O título já está suspenso (pela assessoria ou pela carga): só a cobrança do devedor nesta carteira pode ser suspensa. */
  titleSuspended?: boolean;
}

/** Motivo que é dado sensível (LGPD art. 11): sem observação livre; o relato vai pela instrução "Situação do devedor". */
export const SENSITIVE_REASON: CreditorSuspensionReason = 'DEBTOR_SITUATION';

/** Texto da recusa pelo `code` estável do servidor. */
export function suspendMessage(error: ApiError): string {
  switch (error.code) {
    case 'creditor_request.daily_limit':
      return 'Você atingiu o limite diário de suspensões pelo portal. Envie uma instrução ou fale com a assessoria.';
    case 'creditor_step_up.invalid':
    case 'creditor_step_up.proof_invalid':
      return error.detail ?? 'Código do autenticador inválido. Digite o código atual do aplicativo.';
    case 'idempotency.key_reused':
      return 'A suspensão mudou depois de uma tentativa anterior. Confira e confirme de novo.';
    case 'creditor_request.sensitive_note':
      return 'Com o motivo "situação do devedor", não escreva a observação aqui: depois de suspender, conte o que houve pela instrução "Situação do devedor".';
    case 'creditor_request.busy':
    case 'case.busy':
    case 'title.busy':
      return 'Outra ação sobre este título ou devedor está em andamento. Aguarde alguns segundos e tente de novo.';
  }
  if (error.status === 429) {
    return 'Muitas tentativas em pouco tempo. Aguarde um minuto e tente de novo.';
  }
  if (error.status === 404) {
    return 'Este título não está mais disponível. Atualize a página.';
  }
  if (error.status === 409 || error.status === 422 || error.status === 400) {
    return error.detail ?? 'Não foi possível suspender. Atualize a página e confira a situação do título.';
  }
  return userMessage(error);
}

/**
 * "Suspender cobrança" na ficha do título (Portal 3): só o título ou o devedor nesta carteira (o caso ativo), o motivo
 * em lista fechada, um texto opcional (vai só para a conversa do pedido) e o código do autenticador. Vale na hora; a
 * assessoria é avisada e pode retomar com motivo, que aparece no pedido.
 */
@Component({
  selector: 'app-creditor-suspend-dialog',
  imports: [ReactiveFormsModule, ...DIALOG_DIRECTIVES, ...FORM_FIELD, Icon],
  template: `
    <div class="modal-header">
      <h2 appDialogTitle class="h5 mb-0">Suspender cobrança</h2>
      <button type="button" class="btn-close" aria-label="Cancelar" appDialogClose></button>
    </div>
    <form class="d-flex flex-column overflow-hidden" [formGroup]="form" (ngSubmit)="submit()" novalidate>
      <div class="modal-body">
        <p class="app-dialog-message">
          @if (target() === 'CASE') {
            A cobrança deste devedor nesta carteira para na hora: ele sai da fila de contato e das réguas de mensagens.
          } @else {
            A cobrança deste título para na hora. Outros títulos do devedor nesta carteira continuam em cobrança.
          }
          A assessoria é avisada e confirma a leitura no pedido, em "Meus pedidos".
        </p>
        @if (data.agreementInForce) {
          <div class="alert alert-warning d-flex align-items-start gap-2" role="note">
            <app-icon name="exclamation-triangle" />
            <span>Este título está num acordo em vigor. As parcelas continuam devidas: a suspensão não cancela o acordo.</span>
          </div>
        }
        <fieldset class="mb-3">
          <legend class="form-label">O que suspender</legend>
          <div class="form-check">
            <input class="form-check-input" type="radio" id="csd-title" formControlName="target" value="TITLE"
                   [attr.ngbAutofocus]="data.titleSuspended ? null : ''" [attr.disabled]="data.titleSuspended ? '' : null"
                   [attr.aria-describedby]="data.titleSuspended ? 'csd-title-hint' : null" />
            <label class="form-check-label" for="csd-title">Só o título {{ data.reference }}</label>
            @if (data.titleSuspended) {
              <div class="form-text" id="csd-title-hint">Indisponível: a cobrança deste título já está suspensa.</div>
            }
          </div>
          <div class="form-check">
            <input class="form-check-input" type="radio" id="csd-case" formControlName="target" value="CASE"
                   aria-describedby="csd-case-hint" [attr.ngbAutofocus]="data.titleSuspended ? '' : null" />
            <label class="form-check-label" for="csd-case">Toda a cobrança deste devedor nesta carteira</label>
            <div class="form-text" id="csd-case-hint">Para todos os títulos dele nesta carteira, inclusive os que chegarem depois.</div>
          </div>
        </fieldset>
        <app-field label="Motivo" error="Escolha o motivo.">
          <select appInput formControlName="reasonCode" required>
            <option value="" disabled>Escolha…</option>
            @for (r of reasons; track r[0]) {
              <option [value]="r[0]">{{ r[1] }}</option>
            }
          </select>
        </app-field>
        @if (reason() === sensitiveReason) {
          <p class="alert alert-info d-flex align-items-start gap-2 mt-3 mb-0" role="note">
            <app-icon name="info-circle" />
            <span>A situação do devedor é dado sensível: não escreva os detalhes aqui. Depois de suspender, você pode contar o
              que houve pela instrução "Situação do devedor", que vai só à equipe de conformidade da assessoria.</span>
          </p>
        } @else {
          <app-field class="mt-3" label="Observação (opcional)" hint="Vai só para a conversa do pedido com a assessoria.">
            <textarea appInput formControlName="note" rows="2" [maxlength]="limits.text"></textarea>
          </app-field>
        }
        <app-field class="mt-3" label="Código do autenticador" error="Digite os 6 dígitos." hint="O código de 6 dígitos do aplicativo autenticador.">
          <input appInput formControlName="code" inputmode="numeric" autocomplete="one-time-code" maxlength="6" required (input)="onlyDigits()" />
        </app-field>
        @if (error()) {
          <div class="alert alert-danger d-flex align-items-start gap-2 mt-3" role="alert"><app-icon name="exclamation-circle" /><span>{{ error() }}</span></div>
        }
      </div>
      <div class="modal-footer">
        <button class="btn btn-link" type="button" appDialogClose>Cancelar</button>
        <button class="btn btn-danger" type="submit" [disabled]="busy()">Suspender agora</button>
      </div>
    </form>
  `,
})
export class CreditorSuspendDialog {
  private readonly ref = inject<DialogRef<CreditorRequestDetail>>(DialogRef);
  private readonly api = inject(CreditorRequestsApi);
  protected readonly data = inject<CreditorSuspendDialogData>(DIALOG_DATA);
  protected readonly limits = CREDITOR_REQUEST_LIMITS;
  protected readonly reasons = Object.entries(CREDITOR_SUSPENSION_REASON_LABELS) as [CreditorSuspensionReason, string][];
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  /** Uma chave por diálogo: reenviar depois de um erro de rede não suspende de novo. */
  private idempotencyKey = globalThis.crypto.randomUUID();
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly sensitiveReason = SENSITIVE_REASON;
  protected readonly form = this.fb.group({
    // título já suspenso: só a cobrança do devedor (a opção do título fica desabilitada, com o motivo)
    target: [(this.data.titleSuspended ? 'CASE' : 'TITLE') as CreditorSuspensionTarget],
    reasonCode: ['' as CreditorSuspensionReason | '', Validators.required],
    note: ['', Validators.maxLength(CREDITOR_REQUEST_LIMITS.text)],
    code: ['', [Validators.required, Validators.pattern(/^\d{6}$/)]],
  });

  protected readonly target = toSignal(this.form.controls.target.valueChanges, { initialValue: this.form.controls.target.value });
  protected readonly reason = toSignal(this.form.controls.reasonCode.valueChanges, { initialValue: this.form.controls.reasonCode.value });

  constructor() {
    // motivo sensível: a observação some e é limpa (SEG-20261207-66; o servidor também recusa)
    this.form.controls.reasonCode.valueChanges.subscribe((r) => {
      if (r === SENSITIVE_REASON && this.form.controls.note.value) {
        this.form.controls.note.setValue('');
      }
    });
    // outro alvo, motivo ou observação é outra suspensão (a chave antiga seria recusada como reutilizada)
    for (const c of [this.form.controls.target, this.form.controls.reasonCode, this.form.controls.note]) {
      c.valueChanges.subscribe(() => (this.idempotencyKey = globalThis.crypto.randomUUID()));
    }
  }

  protected onlyDigits(): void {
    const c = this.form.controls.code;
    const digits = c.value.replace(/\D/g, '').slice(0, 6);
    if (digits !== c.value) {
      c.setValue(digits);
    }
  }

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    if (this.busy()) {
      return;
    }
    const v = this.form.getRawValue();
    this.busy.set(true);
    this.error.set(null);
    this.api
      .suspend(v.target, this.data.titleId, { reasonCode: v.reasonCode as CreditorSuspensionReason,
        note: v.reasonCode === SENSITIVE_REASON ? null : v.note.trim() || null, code: v.code }, this.idempotencyKey)
      .pipe(finalize(() => this.busy.set(false)))
      .subscribe({
        next: (saved) => this.ref.close(saved),
        error: (err: unknown) => {
          this.error.set(suspendMessage(toApiError(err)));
          this.form.controls.code.reset('');
        },
      });
  }
}
