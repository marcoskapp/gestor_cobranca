import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { AbstractControl, FormBuilder, ReactiveFormsModule, ValidationErrors, Validators } from '@angular/forms';
import { NgbInputDatepicker } from '@ng-bootstrap/ng-bootstrap';
import { finalize } from 'rxjs';
import { toApiError, userMessage } from '../../core/http/problem';
import { Icon } from '../../shared/components/icon/icon';
import { DialogRef } from '../../shared/dialog/dialog-ref';
import { DIALOG_DIRECTIVES } from '../../shared/dialog/dialog.directives';
import { FORM_FIELD } from '../../shared/forms/field';
import { fromLocalDate, isoDate, toDateStruct, toLocalDate } from '../../shared/models/dates';
import { CreditorSession } from '../data/creditor-session';
import { CreditorStatementsApi } from '../data/creditor-statements.api';
import { RECONCILIATION_COLUMNS, RECONCILIATION_FORMAT, RECONCILIATION_LAYOUT_VERSION } from '../data/reconciliation-layout';

/** Período máximo de um arquivo (o servidor recusa acima: `reconciliation.period_too_long`). */
export const RECONCILIATION_MAX_DAYS = 366;
/** Sem arquivo anterior neste navegador, o período padrão são os últimos 30 dias. */
const DEFAULT_DAYS = 30;
const STORAGE_PREFIX = 'gc.credor.arquivo-de-baixas.';

/** Arquivo baixado e conferido, para o aviso da tela. */
export interface ReconciliationDownloaded {
  fileName: string;
  sha256: string;
}

function addDays(iso: string, days: number): string {
  const d = fromLocalDate(iso)!;
  d.setDate(d.getDate() + days);
  return toLocalDate(d)!;
}

/** Dias entre as duas datas (`AAAA-MM-DD`), sem fuso: 0 quando são o mesmo dia. */
function daysBetween(from: string, to: string): number {
  const [a, b] = [from, to].map((v) => {
    const [y, m, d] = v.split('-').map(Number);
    return Date.UTC(y, m - 1, d);
  });
  return Math.round((b - a) / 86_400_000);
}

/** Fim do último arquivo baixado neste navegador por este credor (só a data; nunca dado pessoal). */
export function lastReconciliationEnd(creditorId: string): string | null {
  try {
    return isoDate(globalThis.localStorage?.getItem(STORAGE_PREFIX + creditorId));
  } catch {
    return null; // armazenamento bloqueado (janela privada, política do navegador): usa o padrão
  }
}

function rememberReconciliationEnd(creditorId: string, to: string): void {
  try {
    globalThis.localStorage?.setItem(STORAGE_PREFIX + creditorId, to);
  } catch {
    // sem armazenamento, o próximo arquivo volta ao padrão dos últimos 30 dias
  }
}

/**
 * Período padrão: desde o último arquivo baixado neste navegador (a partir do último dia dele, para não perder o que
 * ficou disponível depois do download; as linhas repetidas têm o mesmo `id_movimento`) ou os últimos 30 dias; até hoje.
 */
export function defaultReconciliationPeriod(today: string, lastEnd: string | null): { from: string; to: string } {
  const earliest = addDays(today, -(RECONCILIATION_MAX_DAYS - 1));
  if (lastEnd && lastEnd <= today) {
    return { from: lastEnd < earliest ? earliest : lastEnd, to: today };
  }
  return { from: addDays(today, -(DEFAULT_DAYS - 1)), to: today };
}

/** Mensagem da recusa com o próximo passo (sem códigos internos). */
export function reconciliationMessage(err: unknown): string {
  const error = toApiError(err);
  switch (error.code) {
    case 'reconciliation.too_large':
      return 'O período tem movimentos demais para um arquivo só. Escolha um período menor (por exemplo, um mês) e baixe em partes.';
    case 'reconciliation.period_too_long':
      return `Escolha um período de até ${RECONCILIATION_MAX_DAYS} dias.`;
    case 'reconciliation.period_invalid':
      return 'A data inicial precisa ser igual ou anterior à final.';
    case 'reconciliation.period_required':
      return 'Informe as duas datas do período.';
    default:
      break;
  }
  if (error.status === 429) {
    const retry = Number(err instanceof HttpErrorResponse ? err.headers?.get('Retry-After') : NaN);
    const wait = Number.isFinite(retry) && retry > 0 ? `${Math.ceil(retry)} segundos` : 'um minuto';
    return `Muitos arquivos pedidos em pouco tempo, ou outro arquivo ainda está sendo gerado. Aguarde ${wait} e tente de novo.`;
  }
  if (error.status === 422) {
    return error.detail ?? 'Não foi possível gerar o arquivo. Confira o período e tente de novo.';
  }
  if (error.status === 403) {
    return 'Seu perfil não baixa o arquivo de baixas. Quem baixa pelo credor são os perfis Financeiro e Gestão de recuperação.';
  }
  return userMessage(error);
}

function periodValidator(group: AbstractControl): ValidationErrors | null {
  const from = isoDate(group.get('from')?.value);
  const to = isoDate(group.get('to')?.value);
  if (!from || !to) {
    return null;
  }
  if (from > to) {
    return { order: true };
  }
  return daysBetween(from, to) >= RECONCILIATION_MAX_DAYS ? { tooLong: true } : null;
}

/**
 * Arquivo de baixas: o credor escolhe o período e baixa a planilha para dar baixa no próprio sistema. O arquivo é
 * gerado na hora e só é salvo se o código de integridade conferir (cabeçalho obrigatório). O período padrão vem do
 * último arquivo baixado neste navegador.
 */
@Component({
  selector: 'app-creditor-reconciliation-dialog',
  imports: [ReactiveFormsModule, NgbInputDatepicker, ...DIALOG_DIRECTIVES, ...FORM_FIELD, Icon],
  template: `
    <div class="modal-header">
      <h2 appDialogTitle class="h5 mb-0">Arquivo de baixas</h2>
      <button type="button" class="btn-close" aria-label="Fechar" appDialogClose></button>
    </div>
    <form class="d-flex flex-column overflow-hidden" [formGroup]="form" (ngSubmit)="submit()" novalidate>
      <div class="modal-body">
        <p class="app-dialog-message">
          Planilha para dar baixa no seu sistema, uma linha por título: pagamentos confirmados, estornos e descontos. Cada
          linha entra no dia em que ficou disponível: o que foi pago diretamente a você entra no dia do registro; o que a
          assessoria recebeu entra depois de confirmado (e conciliado no banco, quando a sua carteira exige). Por isso um
          pagamento pode sair num arquivo de período posterior ao dia em que foi pago.
        </p>
        <p class="app-dialog-message">
          A última coluna traz o número do demonstrativo em que o valor já foi incluído. Em branco, o pagamento está
          confirmado, mas ainda vai entrar no próximo demonstrativo.
        </p>
        <div class="app-form-grid mb-2">
          <app-field label="De" error="Informe uma data válida, até hoje.">
            <div class="input-group">
              <input appInput ngbAutofocus ngbDatepicker #fromPicker="ngbDatepicker" placeholder="dd/mm/aaaa" formControlName="from"
                     [maxDate]="maxDate" required />
              <button type="button" class="btn btn-outline-secondary" (click)="fromPicker.toggle()" aria-label="Abrir calendário da data inicial">
                <app-icon name="calendar-event" />
              </button>
            </div>
          </app-field>
          <app-field label="Até" error="Informe uma data válida, até hoje.">
            <div class="input-group">
              <input appInput ngbDatepicker #toPicker="ngbDatepicker" placeholder="dd/mm/aaaa" formControlName="to" [maxDate]="maxDate" required />
              <button type="button" class="btn btn-outline-secondary" (click)="toPicker.toggle()" aria-label="Abrir calendário da data final">
                <app-icon name="calendar-event" />
              </button>
            </div>
          </app-field>
        </div>
        <p class="form-text mt-0">{{ periodHint }}</p>
        <div aria-live="polite">
          @if (form.errors?.['order']) {
            <div class="invalid-feedback d-block">A data inicial precisa ser igual ou anterior à final.</div>
          } @else if (form.errors?.['tooLong']) {
            <div class="invalid-feedback d-block">Escolha um período de até {{ maxDays }} dias.</div>
          }
        </div>

        <details class="crd-layout mt-3">
          <summary>Colunas do arquivo (layout versão {{ layoutVersion }})</summary>
          <p class="app-muted mt-2">{{ format }}</p>
          <dl class="crd-layout__list">
            @for (c of columns; track c.name) {
              <dt>{{ c.name }}</dt>
              <dd>{{ c.description }}</dd>
            }
          </dl>
        </details>

        <div aria-live="polite">
          @if (error(); as e) {
            <div class="alert alert-danger d-flex align-items-start gap-2 mt-3 mb-0"><app-icon name="exclamation-circle" /><span>{{ e }}</span></div>
          }
        </div>
      </div>
      <div class="modal-footer">
        <button class="btn btn-link" type="button" appDialogClose>Cancelar</button>
        <button class="btn btn-primary" type="submit" [disabled]="busy()" [attr.aria-busy]="busy()">
          <app-icon name="download" /> {{ busy() ? 'Gerando…' : 'Baixar arquivo' }}
        </button>
      </div>
    </form>
  `,
  styles: `
    .crd-layout summary {
      color: var(--bs-link-color);
      cursor: pointer;
    }
    .crd-layout__list {
      display: grid;
      grid-template-columns: minmax(0, auto) minmax(0, 1fr);
      gap: var(--app-space-1) var(--app-space-3);
      margin: 0;
      font-size: var(--app-text-xs);
    }
    .crd-layout__list dt {
      font-family: var(--bs-font-monospace);
      font-weight: var(--bs-body-font-weight);
      word-break: break-all;
    }
    .crd-layout__list dd {
      margin: 0;
    }
  `,
})
export class CreditorReconciliationDialog {
  private readonly ref = inject<DialogRef<ReconciliationDownloaded>>(DialogRef);
  private readonly api = inject(CreditorStatementsApi);
  private readonly creditorId = inject(CreditorSession).me()?.creditorId ?? '';
  private readonly today = toLocalDate(new Date())!;
  private readonly lastEnd = lastReconciliationEnd(this.creditorId);
  private readonly initial = defaultReconciliationPeriod(this.today, this.lastEnd);
  protected readonly maxDate = toDateStruct(this.today);
  protected readonly maxDays = RECONCILIATION_MAX_DAYS;
  protected readonly layoutVersion = RECONCILIATION_LAYOUT_VERSION;
  protected readonly format = RECONCILIATION_FORMAT;
  protected readonly columns = RECONCILIATION_COLUMNS;
  protected readonly periodHint = this.lastEnd
    ? 'O período começa no último dia do arquivo que você baixou neste navegador. O que já estava no arquivo anterior vem com o mesmo código de movimento, para o seu sistema não dar a baixa duas vezes.'
    : `Sem arquivo anterior neste navegador: últimos ${DEFAULT_DAYS} dias. O período usa o dia em que cada linha ficou disponível.`;
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly form = inject(FormBuilder).nonNullable.group(
    {
      from: [this.initial.from as string | null, [Validators.required]],
      to: [this.initial.to as string | null, [Validators.required]],
    },
    { validators: periodValidator },
  );

  protected submit(): void {
    const from = isoDate(this.form.controls.from.value);
    const to = isoDate(this.form.controls.to.value);
    if (this.form.invalid || !from || !to || to > this.today) {
      this.form.markAllAsTouched();
      return;
    }
    if (this.busy()) {
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    this.api
      .reconciliationFile(from, to)
      .pipe(finalize(() => this.busy.set(false)))
      .subscribe({
        next: (result) => {
          if (!result.verified) {
            this.error.set('O arquivo recebido não confere com o código de integridade e não foi salvo. Tente de novo; se continuar, avise a assessoria.');
            return;
          }
          rememberReconciliationEnd(this.creditorId, to);
          this.ref.close({ fileName: result.fileName!, sha256: result.sha256! });
        },
        error: (err: unknown) => this.error.set(reconciliationMessage(err)),
      });
  }
}
