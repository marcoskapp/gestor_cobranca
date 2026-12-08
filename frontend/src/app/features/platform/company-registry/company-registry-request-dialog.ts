import { AfterViewInit, Component, ElementRef, computed, inject, signal, viewChild } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { AbstractControl, FormBuilder, ReactiveFormsModule, ValidationErrors, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { finalize } from 'rxjs';
import { toApiError, userMessage } from '../../../core/http/problem';
import { Icon } from '../../../shared/components/icon/icon';
import { DIALOG_DATA, DialogRef } from '../../../shared/dialog/dialog-ref';
import { DIALOG_DIRECTIVES } from '../../../shared/dialog/dialog.directives';
import { FORM_FIELD } from '../../../shared/forms/field';
import { CompanyRegistryApi } from '../data/company-registry.api';
import { CompanyRegistryAction, CompanyRegistryMonthView, CompanyRegistryRequestView } from '../data/company-registry.models';
import { COMPANY_REGISTRY_ERRORS, JUSTIFICATION_MAX, JUSTIFICATION_MIN, formatCount, monthProblem, shortMonth } from './company-registry.labels';

export interface CompanyRegistryRequestDialogData {
  month: CompanyRegistryMonthView;
  action: CompanyRegistryAction;
  /** Janela da carga (horário de Brasília), para dizer quando o pedido é aplicado. */
  windowStart: string;
  windowEnd: string;
  /** Mês que volta a valer em "voltar ao mês anterior" ("10/2026"), ou nulo. */
  previousMonth?: string | null;
  /** Estabelecimentos carregados no mês em uso, para comparar com o mês recusado. */
  activeLoaded?: number | null;
}

/** Justificativa sem os espaços das pontas, entre 20 e 500 caracteres (o servidor confere de novo). */
export function justificationProblem(value: string): string | null {
  const length = value.trim().length;
  if (length === 0) {
    return 'Informe a justificativa.';
  }
  if (length < JUSTIFICATION_MIN) {
    const missing = JUSTIFICATION_MIN - length;
    return `Escreva ao menos ${JUSTIFICATION_MIN} caracteres (falta${missing > 1 ? 'm' : ''} ${missing}).`;
  }
  if (length > JUSTIFICATION_MAX) {
    return `Até ${JUSTIFICATION_MAX} caracteres.`;
  }
  return null;
}

function justificationValidator(control: AbstractControl<string>): ValidationErrors | null {
  return justificationProblem(control.value ?? '') ? { justification: true } : null;
}

/** Erros em que a tela mudou no servidor: o diálogo só fecha, e a tela recarrega. */
const RELOAD_CODES = new Set([
  'company_registry.stale',
  'company_registry.busy',
  'company_registry.action_unavailable',
  'company_registry.job_disabled',
]);

const TITLES: Record<CompanyRegistryAction, string> = {
  RELEASE: 'Liberar o mês recusado',
  ROLLBACK: 'Voltar ao mês anterior',
  RETRY: 'Tentar de novo',
};

const CONFIRM: Record<CompanyRegistryAction, string> = {
  RELEASE: 'Pedir a liberação',
  ROLLBACK: 'Descartar e voltar',
  RETRY: 'Pedir nova tentativa',
};

/**
 * Pedido de operação sobre um mês da base do CNPJ (liberar, voltar ao anterior ou tentar de novo), com justificativa
 * e o código atual do autenticador. O pedido é aplicado pela carga, que confere tudo de novo; os outros
 * administradores da plataforma são avisados por e-mail. Mês mudado (`company_registry.stale`): a tela recarrega ao
 * fechar (`stale`).
 */
@Component({
  selector: 'app-company-registry-request-dialog',
  imports: [ReactiveFormsModule, RouterLink, ...DIALOG_DIRECTIVES, ...FORM_FIELD, Icon],
  template: `
    <div class="modal-header">
      <h2 appDialogTitle class="h5 mb-0" tabindex="-1" [attr.ngbAutofocus]="irreversible ? null : ''">{{ title }} — {{ month }}</h2>
      <button type="button" class="btn-close" aria-label="Fechar" appDialogClose></button>
    </div>
    <form [formGroup]="form" (ngSubmit)="send()" novalidate>
      <div class="modal-body">
        <dl class="row small mb-3">
          @if (problem) {
            <dt class="col-sm-4">Motivo</dt>
            <dd class="col-sm-8">{{ problem }}</dd>
          }
          <dt class="col-sm-4">Estabelecimentos</dt>
          <dd class="col-sm-8">
            {{ n(data.month.counts.loaded) }} carregados · {{ n(data.month.counts.active) }} ativos
            @if (data.action === 'RELEASE' && data.activeLoaded) { <span class="app-muted">(mês em uso: {{ n(data.activeLoaded) }} carregados)</span> }
          </dd>
        </dl>
        <div class="alert d-flex gap-2 align-items-start" [class.alert-warning]="data.action !== 'RETRY'" [class.alert-info]="data.action === 'RETRY'" [attr.role]="irreversible ? 'alert' : 'note'">
          <app-icon [name]="data.action === 'RETRY' ? 'arrow-repeat' : 'exclamation-triangle'" />
          <span>
            @switch (data.action) {
              @case ('RELEASE') {
                O mês {{ month }}, recusado na conferência automática, passa a valer para as consultas das assessorias. A liberação
                só vale dentro dos limites que nem a plataforma ultrapassa: a carga confere de novo antes de aplicar.
              }
              @case ('ROLLBACK') {
                O mês {{ month }} é descartado de vez e o mês {{ data.previousMonth ?? 'anterior' }} volta a valer para as consultas das
                assessorias. As verificações das assessorias que vieram de {{ month }} deixam de valer. Se a Receita publicar
                {{ month }} de novo, ele entra como uma carga nova.
              }
              @case ('RETRY') {
                O mês {{ month }} volta a andar a partir do passo que {{ data.month.status === 'REJECTED' ? 'o recusou' : 'falhou' }}.
                O mês em uso continua valendo até o novo terminar e passar na conferência.
              }
            }
          </span>
        </div>
        <p class="app-muted cr-small">
          A carga aplica o pedido em até 1 minuto. Fora da janela de {{ data.windowStart }} a {{ data.windowEnd }} (horário de
          Brasília), o trabalho pesado de carregar de novo fica para a próxima janela. O pedido vale por 24 horas.
        </p>
        @if (error()) {
          <div class="alert alert-danger d-flex gap-2 align-items-start" role="alert">
            <app-icon name="exclamation-circle" />
            <span>
              {{ error() }}
              @if (mfaRequired()) {
                <a routerLink="/conta/mfa" target="_blank" rel="noopener">Ativar no perfil<span class="visually-hidden"> (abre em nova aba)</span></a>
              }
            </span>
          </div>
        }
        <app-field label="Justificativa" hint="Fica na auditoria da plataforma. Não escreva dado de pessoa." [hintEnd]="length() + ' / ' + max" [error]="justificationError()">
          <textarea appInput formControlName="justification" rows="3" [attr.maxlength]="max" required [attr.readonly]="stale() ? true : null"></textarea>
        </app-field>
        <app-field class="mt-3" label="Código do autenticador" error="Digite os 6 dígitos." hint="O código de 6 dígitos do aplicativo autenticador.">
          <input appInput formControlName="code" inputmode="numeric" autocomplete="one-time-code" maxlength="6" required (input)="onlyDigits()" [attr.readonly]="stale() ? true : null" />
        </app-field>
        <p class="d-flex gap-2 align-items-start app-muted cr-small mt-3 mb-0">
          <app-icon name="envelope" />
          <span>Os outros administradores da plataforma recebem um e-mail com o pedido.</span>
        </p>
      </div>
      <div class="modal-footer">
        @if (stale()) {
          <button class="btn btn-primary" type="button" appDialogClose>Fechar e atualizar</button>
        } @else {
          <button #cancel class="btn btn-link" type="button" appDialogClose>Cancelar</button>
          <button class="btn" [class.btn-danger]="data.action === 'ROLLBACK'" [class.btn-primary]="data.action !== 'ROLLBACK'" type="submit" [disabled]="sending()">
            {{ confirm }}
          </button>
        }
      </div>
    </form>
  `,
  styles: `
    .cr-small {
      font-size: var(--app-text-sm);
    }
  `,
})
export class CompanyRegistryRequestDialog implements AfterViewInit {
  protected readonly data = inject<CompanyRegistryRequestDialogData>(DIALOG_DATA);
  private readonly ref = inject<DialogRef<CompanyRegistryRequestView>>(DialogRef);
  private readonly api = inject(CompanyRegistryApi);
  private readonly fb = inject(FormBuilder).nonNullable;

  protected readonly title = TITLES[this.data.action];
  protected readonly confirm = CONFIRM[this.data.action];
  protected readonly month = shortMonth(this.data.month.referenceMonth);
  protected readonly max = JUSTIFICATION_MAX;
  protected readonly problem = monthProblem(this.data.month);
  protected readonly n = formatCount;
  /** "Voltar ao mês anterior" descarta o mês de vez: aviso como alerta e foco inicial em "Cancelar". */
  protected readonly irreversible = this.data.action === 'ROLLBACK';
  private readonly cancelButton = viewChild<ElementRef<HTMLButtonElement>>('cancel');
  protected readonly sending = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly mfaRequired = signal(false);
  /** O mês mudou no servidor: quem abriu recarrega a tela ao fechar. */
  readonly stale = signal(false);

  protected readonly form = this.fb.group({
    justification: ['', [justificationValidator]],
    code: ['', [Validators.required, Validators.pattern(/^\d{6}$/)]],
  });
  private readonly justification = toSignal(this.form.controls.justification.valueChanges, { initialValue: '' });
  protected readonly length = computed(() => this.justification().trim().length);
  protected readonly justificationError = computed(() => justificationProblem(this.justification()) ?? undefined);

  ngAfterViewInit(): void {
    if (this.irreversible) {
      // depois do autofoco do modal, que fica no título nas outras ações
      queueMicrotask(() => this.cancelButton()?.nativeElement.focus());
    }
  }

  protected onlyDigits(): void {
    const c = this.form.controls.code;
    const digits = c.value.replace(/\D/g, '').slice(0, 6);
    if (digits !== c.value) {
      c.setValue(digits);
    }
  }

  protected send(): void {
    if (this.stale() || this.sending()) {
      return;
    }
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    const v = this.form.getRawValue();
    this.sending.set(true);
    this.error.set(null);
    this.mfaRequired.set(false);
    this.api
      .request({
        snapshotId: this.data.month.id,
        action: this.data.action,
        expectedUpdatedAt: this.data.month.updatedAt,
        justification: v.justification.trim(),
        code: v.code,
      })
      .pipe(finalize(() => this.sending.set(false)))
      .subscribe({
        next: (request) => this.ref.close(request),
        error: (err: unknown) => {
          const e = toApiError(err);
          // o código usado não vale de novo: limpa o campo para o próximo
          this.form.controls.code.setValue('');
          this.form.controls.code.markAsUntouched();
          this.stale.set(RELOAD_CODES.has(e.code ?? ''));
          this.mfaRequired.set(e.code === 'staff_step_up.mfa_required');
          this.error.set((e.code && COMPANY_REGISTRY_ERRORS[e.code]) || userMessage(e));
        },
      });
  }
}
