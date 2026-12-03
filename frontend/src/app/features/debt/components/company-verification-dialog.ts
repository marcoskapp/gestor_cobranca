import { Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { AbstractControl, FormBuilder, ReactiveFormsModule, ValidationErrors, Validators } from '@angular/forms';
import { NgbInputDatepicker } from '@ng-bootstrap/ng-bootstrap';
import { finalize } from 'rxjs';
import { toApiError, userMessage } from '../../../core/http/problem';
import { DocumentDisplay } from '../../../shared/components/document-display/document-display';
import { Icon } from '../../../shared/components/icon/icon';
import { DIALOG_DATA, DialogRef } from '../../../shared/dialog/dialog-ref';
import { DIALOG_DIRECTIVES } from '../../../shared/dialog/dialog.directives';
import { FORM_FIELD } from '../../../shared/forms/field';
import { toDateStruct, toLocalDate } from '../../../shared/models/dates';
import {
  COMPANY_QUALIFICATION_ERROR_LABELS,
  CompanyQualificationApi,
  VERIFICATION_COMBINATIONS,
  VERIFICATION_KINDS,
  VERIFICATION_KIND_LABELS,
  VERIFICATION_NOTE_MAX,
  VERIFICATION_RESULT_LABELS,
  VERIFICATION_SOURCE_LABELS,
  VERIFICATION_VALIDITY_DAYS,
  VerificationKind,
  VerificationResult,
  VerificationSource,
  VerificationView,
  daysBefore,
} from '../data/company-qualification';

export interface CompanyVerificationDialogData {
  debtorId: string;
  /** Tipo já escolhido (linha da verificação na ficha); sem ele, começa pela situação cadastral. */
  kind?: VerificationKind;
  /** Razão social e CNPJ mascarado da ficha (o documento nunca vem em claro). */
  companyName?: string;
  maskedDocument?: string | null;
  /** Hoje (`yyyy-MM-dd`); os testes fixam a data. */
  today?: string;
}

/** Fonte única do tipo: já vem escolhida (ex.: reputação só no Reclame Aqui). */
function onlySource(kind: VerificationKind): VerificationSource | null {
  const sources = VERIFICATION_COMBINATIONS[kind].sources;
  return sources.length === 1 ? sources[0] : null;
}

/**
 * Registro de uma verificação pública da empresa devedora (qualificação PJ, F1): tipo → fonte e resultado filtrados
 * pelas combinações aceitas; data da consulta (hoje, até 180 dias atrás); nota e volume de reclamações só para a
 * reputação registrada; observação curta, sem dado de pessoa física. A pessoa consulta a fonte no próprio navegador:
 * o sistema não acessa nenhuma página.
 */
@Component({
  selector: 'app-company-verification-dialog',
  imports: [Icon, DocumentDisplay, ReactiveFormsModule, NgbInputDatepicker, ...FORM_FIELD, ...DIALOG_DIRECTIVES],
  template: `
    <div class="modal-header">
      <h2 appDialogTitle class="h5 mb-0">Registrar verificação da empresa</h2>
      <button type="button" class="btn-close" aria-label="Cancelar" appDialogClose></button>
    </div>
    <form class="d-flex flex-column overflow-hidden" [formGroup]="form" (ngSubmit)="send()" novalidate>
      <div class="modal-body">
        @if (data.companyName) {
          <dl class="app-definition-list cvd-company">
            <dt>Empresa</dt>
            <dd>{{ data.companyName }}</dd>
            <dt>CNPJ</dt>
            <dd><app-document [value]="data.maskedDocument" [showKind]="false" /></dd>
          </dl>
        }
        <p class="app-dialog-message">
          Consulte a fonte no seu navegador e registre o que encontrou. Fica na ficha com a fonte e a data, e vale por {{ validity }} dias.
        </p>
        @if (error()) {
          <div class="alert alert-danger d-flex gap-2 align-items-start" role="alert"><app-icon name="exclamation-circle" /><span>{{ error() }}</span></div>
        }
        <div class="app-form-grid">
          <app-field label="O que foi verificado">
            <select appInput formControlName="kind" ngbAutofocus>
              @for (k of kinds; track k) {
                <option [ngValue]="k">{{ kindLabels[k] }}</option>
              }
            </select>
          </app-field>
          <app-field label="Fonte" error="Escolha a fonte consultada.">
            <select appInput formControlName="source" required>
              @if (sources().length > 1) {
                <option [ngValue]="null" disabled>Escolha a fonte</option>
              }
              @for (s of sources(); track s) {
                <option [ngValue]="s">{{ sourceLabels[s] }}</option>
              }
            </select>
          </app-field>
          <app-field label="Resultado" error="Escolha o resultado.">
            <select appInput formControlName="result" required>
              <option [ngValue]="null" disabled>Escolha o resultado</option>
              @for (r of results(); track r) {
                <option [ngValue]="r">{{ resultLabels[r] }}</option>
              }
            </select>
          </app-field>
          <app-field label="Data da consulta" [hint]="'Até ' + validity + ' dias atrás.'" [error]="'Informe uma data entre ' + minLabel + ' e hoje.'">
            <div class="input-group">
              <input appInput ngbDatepicker #picker="ngbDatepicker" formControlName="verifiedOn" [minDate]="minStruct" [maxDate]="maxStruct" placeholder="dd/mm/aaaa" autocomplete="off" required />
              <button type="button" class="btn btn-outline-secondary" aria-label="Abrir calendário" (click)="picker.toggle()">
                <app-icon name="calendar-event" />
              </button>
            </div>
          </app-field>
          @if (reputation()) {
            <app-field label="Nota" hint="De 0 a 10, com uma casa decimal, como aparece na fonte (ex.: 7,5)." error="Informe a nota de 0 a 10 com até uma casa decimal (ex.: 7,5).">
              <input appInput type="text" formControlName="reputationScore" inputmode="decimal" autocomplete="off" required />
            </app-field>
            <app-field label="Reclamações" hint="Total de reclamações mostrado na fonte." error="Informe um número inteiro, zero ou mais.">
              <input appInput type="number" formControlName="complaintCount" min="0" step="1" inputmode="numeric" required />
            </app-field>
          }
          <app-field
            class="app-span-all"
            label="Observação (opcional)"
            hint="Curta e sem dado de pessoa física (nome, CPF, telefone ou perfil pessoal)."
            [hintEnd]="noteLength() + ' / ' + noteMax"
            [error]="'Até ' + noteMax + ' caracteres.'"
          >
            <textarea appInput formControlName="note" rows="2" [attr.maxlength]="noteMax"></textarea>
          </app-field>
        </div>
      </div>
      <div class="modal-footer">
        <button class="btn btn-link" type="button" appDialogClose>Cancelar</button>
        <button type="submit" class="btn btn-primary" [disabled]="sending()">Registrar verificação</button>
      </div>
    </form>
  `,
  styles: `
    .cvd-company {
      margin: 0 0 12px;
      padding: 8px 12px;
      border-radius: var(--bs-border-radius);
      background: var(--bs-tertiary-bg);
    }
  `,
})
export class CompanyVerificationDialog {
  protected readonly data = inject<CompanyVerificationDialogData>(DIALOG_DATA);
  private readonly ref = inject<DialogRef<VerificationView>>(DialogRef);
  private readonly api = inject(CompanyQualificationApi);

  protected readonly kinds = VERIFICATION_KINDS;
  protected readonly kindLabels = VERIFICATION_KIND_LABELS;
  protected readonly sourceLabels = VERIFICATION_SOURCE_LABELS;
  protected readonly resultLabels = VERIFICATION_RESULT_LABELS;
  protected readonly validity = VERIFICATION_VALIDITY_DAYS;
  protected readonly noteMax = VERIFICATION_NOTE_MAX;

  private readonly today = this.data.today ?? toLocalDate(new Date())!;
  private readonly minDate = daysBefore(this.today, VERIFICATION_VALIDITY_DAYS);
  protected readonly minStruct = toDateStruct(this.minDate);
  protected readonly maxStruct = toDateStruct(this.today);
  protected readonly minLabel = this.minDate.split('-').reverse().join('/');

  protected readonly sending = signal(false);
  protected readonly error = signal<string | null>(null);

  private readonly fb = inject(FormBuilder);
  private readonly initialKind: VerificationKind = this.data.kind ?? 'REGISTRATION_STATUS';
  protected readonly form = this.fb.group({
    kind: this.fb.nonNullable.control<VerificationKind>(this.initialKind),
    source: this.fb.control<VerificationSource | null>(onlySource(this.initialKind), Validators.required),
    result: this.fb.control<VerificationResult | null>(null, Validators.required),
    verifiedOn: this.fb.control<string | null>(this.today, [Validators.required, (c: AbstractControl) => this.dateInRange(c)]),
    /** Texto como digitado ("7,5"); convertido por `parseScore`. */
    reputationScore: this.fb.control<string | null>(null),
    complaintCount: this.fb.control<number | null>(null),
    note: this.fb.nonNullable.control('', Validators.maxLength(VERIFICATION_NOTE_MAX)),
  });

  private readonly kind = toSignal(this.form.controls.kind.valueChanges, { initialValue: this.initialKind });
  private readonly result = toSignal(this.form.controls.result.valueChanges, { initialValue: null });
  private readonly note = toSignal(this.form.controls.note.valueChanges, { initialValue: '' });
  protected readonly sources = computed(() => VERIFICATION_COMBINATIONS[this.kind()].sources);
  protected readonly results = computed(() => VERIFICATION_COMBINATIONS[this.kind()].results);
  protected readonly reputation = computed(() => this.kind() === 'REPUTATION' && this.result() === 'RECORDED');
  protected readonly noteLength = computed(() => this.note().length);

  constructor() {
    // trocar o tipo limpa o que não vale para ele (fonte única já vem escolhida)
    this.form.controls.kind.valueChanges.subscribe((kind) => {
      const { sources, results } = VERIFICATION_COMBINATIONS[kind];
      const source = this.form.controls.source.value;
      this.form.controls.source.setValue(source && sources.includes(source) ? source : onlySource(kind));
      const result = this.form.controls.result.value;
      if (result && !results.includes(result)) {
        this.form.controls.result.setValue(null);
      }
    });
    // nota e volume só para a reputação registrada
    this.form.controls.result.valueChanges.subscribe(() => this.syncReputation());
    this.form.controls.kind.valueChanges.subscribe(() => this.syncReputation());
  }

  private syncReputation(): void {
    const score = this.form.controls.reputationScore;
    const count = this.form.controls.complaintCount;
    if (this.form.controls.kind.value === 'REPUTATION' && this.form.controls.result.value === 'RECORDED') {
      score.setValidators([Validators.required, scoreValid]);
      count.setValidators([Validators.required, Validators.min(0), Validators.pattern(/^\d+$/)]);
    } else {
      score.clearValidators();
      count.clearValidators();
      score.setValue(null, { emitEvent: false });
      count.setValue(null, { emitEvent: false });
    }
    score.updateValueAndValidity({ emitEvent: false });
    count.updateValueAndValidity({ emitEvent: false });
  }

  private dateInRange(c: AbstractControl): ValidationErrors | null {
    const v = c.value as string | null;
    if (!v) {
      return null;
    }
    return v < this.minDate || v > this.today ? { range: true } : null;
  }

  protected send(): void {
    if (this.form.invalid || this.sending()) {
      this.form.markAllAsTouched();
      return;
    }
    const v = this.form.getRawValue();
    const reputation = v.kind === 'REPUTATION' && v.result === 'RECORDED';
    this.sending.set(true);
    this.error.set(null);
    this.api
      .record(this.data.debtorId, {
        kind: v.kind,
        source: v.source!,
        result: v.result!,
        verifiedOn: v.verifiedOn!,
        note: v.note.trim() || null,
        reputationScore: reputation ? parseScore(v.reputationScore) : null,
        complaintCount: reputation ? Number(v.complaintCount) : null,
      })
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

/**
 * Nota digitada com vírgula ou ponto decimal ("7,5" ou "7.5"), de 0 a 10 e com no máximo uma casa; `null` quando
 * inválida ou vazia.
 */
export function parseScore(value: string | number | null | undefined): number | null {
  if (value === null || value === undefined) {
    return null;
  }
  const text = String(value).trim().replace(',', '.');
  if (!/^\d{1,2}(\.\d)?$/.test(text)) {
    return null;
  }
  const n = Number(text);
  return n >= 0 && n <= 10 ? n : null;
}

function scoreValid(c: AbstractControl): ValidationErrors | null {
  const v = c.value as string | null;
  if (v === null || v === undefined || String(v).trim() === '') {
    return null;
  }
  return parseScore(v) === null ? { score: true } : null;
}
