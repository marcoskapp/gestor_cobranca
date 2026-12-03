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
  COMPANY_QUALIFICATION_ERROR_LABELS,
  COMPANY_QUALIFICATION_LEGAL_BASIS_LABELS,
  CompanyQualificationApi,
  CompanyQualificationLegalBasis,
  CompanyQualificationSettings,
  LEGAL_BASIS_REFERENCE_MAX,
} from '../data/company-qualification';

export interface CompanyQualificationLegalBasisDialogData {
  current: CompanyQualificationSettings;
}

const BASES: readonly CompanyQualificationLegalBasis[] = ['CREDIT_PROTECTION', 'LEGITIMATE_INTEREST'];

const HINTS: Record<CompanyQualificationLegalBasis, string> = {
  CREDIT_PROTECTION: 'Opcional: referência do parecer ou registro interno que fundamenta o uso para proteção do crédito.',
  LEGITIMATE_INTEREST: 'Obrigatória: referência da avaliação de legítimo interesse aprovada pelo encarregado de dados (roteiro abaixo).',
};

/** Roteiro da avaliação de legítimo interesse (docs/negocio/qualificacao-devedor-pj.md §8). */
export const LEGITIMATE_INTEREST_GUIDE: readonly { title: string; text: string }[] = [
  { title: 'Finalidade', text: 'cobrar a pessoa certa e não gastar contato com empresa inexistente.' },
  { title: 'Necessidade', text: 'só as verificações da ficha; nada de rede social de pessoa, nada de busca por nome.' },
  { title: 'Expectativa do titular', text: 'dado cadastral e comercial que a própria empresa torna público para negociar.' },
  {
    title: 'Salvaguardas',
    text: 'revisão humana de toda sugestão, fora do score, credor só com o total da carteira, prazo de guarda e eliminação na anonimização.',
  },
];

/**
 * Registro (ou troca) da base legal da finalidade "qualificação do devedor" (LGPD art. 7º, IX ou X). Sem ela, o
 * registro de verificações da empresa fica oculto; o registro é auditado com o valor anterior.
 */
@Component({
  selector: 'app-company-qualification-legal-basis-dialog',
  imports: [Icon, ReactiveFormsModule, ...FORM_FIELD, ...DIALOG_DIRECTIVES],
  template: `
    <div class="modal-header">
      <h2 appDialogTitle class="h5 mb-0">{{ data.current.enabled ? 'Alterar a base legal' : 'Registrar a base legal' }}</h2>
      <button type="button" class="btn-close" aria-label="Cancelar" appDialogClose></button>
    </div>
    <form class="d-flex flex-column overflow-hidden" [formGroup]="form" (ngSubmit)="send()" novalidate>
      <div class="modal-body">
        <p class="app-dialog-message">Registre o fundamento legal aprovado pelo encarregado de dados (DPO) para verificar a situação pública das empresas devedoras.</p>
        @if (error()) {
          <div class="alert alert-danger d-flex gap-2 align-items-start" role="alert"><app-icon name="exclamation-circle" /><span>{{ error() }}</span></div>
        }
        <fieldset class="mb-3">
          <legend class="form-label">Base legal</legend>
          @for (b of bases; track b) {
            <div class="form-check">
              <input class="form-check-input" type="radio" [id]="'cqlb-' + b" [value]="b" formControlName="legalBasis" />
              <label class="form-check-label" [for]="'cqlb-' + b">{{ labels[b] }}</label>
            </div>
          }
        </fieldset>
        <app-field
          [label]="basis() === 'LEGITIMATE_INTEREST' ? 'Referência da avaliação' : 'Referência (opcional)'"
          [hint]="hint()"
          [hintEnd]="referenceLength() + ' / ' + referenceMax"
          [error]="referenceError()"
        >
          <textarea appInput formControlName="reference" rows="3" [attr.maxlength]="referenceMax" [required]="basis() === 'LEGITIMATE_INTEREST'"></textarea>
        </app-field>
        @if (basis() === 'LEGITIMATE_INTEREST') {
          <details class="mt-2">
            <summary>Roteiro da avaliação de legítimo interesse</summary>
            <ol class="mt-2 mb-0 small">
              @for (step of guide; track step.title) {
                <li><strong>{{ step.title }}:</strong> {{ step.text }}</li>
              }
            </ol>
          </details>
        }
      </div>
      <div class="modal-footer">
        <button class="btn btn-link" type="button" appDialogClose ngbAutofocus>Cancelar</button>
        <button type="submit" class="btn btn-primary" [disabled]="sending()">{{ data.current.enabled ? 'Salvar base legal' : 'Registrar e habilitar' }}</button>
      </div>
    </form>
  `,
})
export class CompanyQualificationLegalBasisDialog {
  protected readonly data = inject<CompanyQualificationLegalBasisDialogData>(DIALOG_DATA);
  private readonly ref = inject<DialogRef<CompanyQualificationSettings>>(DialogRef);
  private readonly api = inject(CompanyQualificationApi);
  protected readonly bases = BASES;
  protected readonly labels = COMPANY_QUALIFICATION_LEGAL_BASIS_LABELS;
  protected readonly guide = LEGITIMATE_INTEREST_GUIDE;
  protected readonly referenceMax = LEGAL_BASIS_REFERENCE_MAX;
  protected readonly sending = signal(false);
  protected readonly error = signal<string | null>(null);

  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly form = this.fb.group({
    legalBasis: this.fb.control<CompanyQualificationLegalBasis>(this.data.current.legalBasis ?? 'CREDIT_PROTECTION', [Validators.required]),
    reference: [this.data.current.legalBasisReference ?? '', [Validators.maxLength(LEGAL_BASIS_REFERENCE_MAX)]],
  });
  protected readonly basis = toSignal(this.form.controls.legalBasis.valueChanges, { initialValue: this.form.controls.legalBasis.value });
  private readonly reference = toSignal(this.form.controls.reference.valueChanges, { initialValue: this.form.controls.reference.value });
  private readonly referenceStatus = toSignal(this.form.controls.reference.statusChanges, { initialValue: this.form.controls.reference.status });
  protected readonly hint = computed(() => HINTS[this.basis()]);
  protected readonly referenceLength = computed(() => this.reference().length);
  /** Mensagem do campo (pelo `app-field`, ligada ao controle por `aria-describedby`). */
  protected readonly referenceError = computed(() => {
    this.referenceStatus();
    return this.form.controls.reference.hasError('maxlength')
      ? `Até ${LEGAL_BASIS_REFERENCE_MAX} caracteres.`
      : 'Informe a referência da avaliação de legítimo interesse.';
  });

  constructor() {
    this.syncReference(this.form.controls.legalBasis.value);
    this.form.controls.legalBasis.valueChanges.subscribe((basis) => this.syncReference(basis));
  }

  /** Referência obrigatória (não vazia) só para legítimo interesse, como no servidor. */
  private syncReference(basis: CompanyQualificationLegalBasis): void {
    const reference = this.form.controls.reference;
    reference.setValidators([
      Validators.maxLength(LEGAL_BASIS_REFERENCE_MAX),
      ...(basis === 'LEGITIMATE_INTEREST' ? [Validators.required, AppValidators.notBlank] : []),
    ]);
    reference.updateValueAndValidity();
  }

  protected send(): void {
    if (this.form.invalid || this.sending()) {
      this.form.markAllAsTouched();
      return;
    }
    const v = this.form.getRawValue();
    this.sending.set(true);
    this.error.set(null);
    this.api
      .registerLegalBasis({ legalBasis: v.legalBasis, reference: v.reference.trim() || null })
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
