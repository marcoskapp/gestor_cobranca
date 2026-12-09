import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { NgbDateAdapter, NgbInputDatepicker } from '@ng-bootstrap/ng-bootstrap';
import { finalize } from 'rxjs';
import { toApiError } from '../../../core/http/problem';
import { EntityPicker } from '../../../shared/components/entity-picker/entity-picker';
import { Icon } from '../../../shared/components/icon/icon';
import { DIALOG_DATA, DialogRef } from '../../../shared/dialog/dialog-ref';
import { DIALOG_DIRECTIVES } from '../../../shared/dialog/dialog.directives';
import { FORM_FIELD } from '../../../shared/forms/field';
import { AppValidators } from '../../../shared/validation/validators';
import { CreditorLookup } from '../../organization/data/organization.lookups';
import { TermTemplatesApi } from '../data/term-template.api';
import { TermTemplateView } from '../data/term-template.models';
import { REVIEW_NOTE_MAX, counterText, termTemplateError } from '../data/term-template.rules';

export interface PublishTermDialogData {
  /** Versão exibida e revisada: o SHA-256 dela vai na publicação. */
  template: TermTemplateView;
  creditorName: string;
  /** Versão vigente hoje (ex.: "v2"), para o resumo do impacto; nula = padrão da plataforma. */
  current: string | null;
  /** Hoje ("yyyy-MM-dd"): a vigência nunca é retroativa. */
  today: string;
}

/** Resultado da publicação: a versão publicada, ou o aviso de que o texto mudou desde a revisão (409). */
export type PublishTermDialogResult = { published: TermTemplateView } | { changed: string };

/**
 * Publicação do modelo: início da vigência e nota da revisão jurídica. Envia o `contentSha256` da versão que a
 * pessoa está vendo; se o texto mudou desde então, o servidor recusa e a tela recarrega a versão.
 */
@Component({
  selector: 'app-publish-term-dialog',
  imports: [Icon, NgbInputDatepicker, ...FORM_FIELD, ...DIALOG_DIRECTIVES, ReactiveFormsModule],
  template: `
    <div class="modal-header">
      <h2 appDialogTitle class="h5 mb-0">Publicar versão {{ data.template.version }}</h2>
      <button type="button" class="btn-close" aria-label="Fechar" appDialogClose></button>
    </div>
    <form class="d-flex flex-column overflow-hidden" [formGroup]="form" (ngSubmit)="publish()" novalidate>
      <div class="modal-body">
        @if (error()) {
          <div class="alert alert-danger d-flex gap-2 align-items-start" role="alert"><app-icon name="exclamation-circle" /><span>{{ error() }}</span></div>
        }
        <p class="app-dialog-message">
          Depois de publicada, a versão não muda mais. Os termos emitidos a partir do início da vigência usam este texto; os já aceitos
          continuam com a versão da época.
        </p>
        <dl class="app-definition-list bg-body-tertiary rounded p-3 mb-3">
          <dt>Credor</dt>
          <dd>{{ data.creditorName }}</dd>
          <dt>Versão</dt>
          <dd>v{{ data.template.version }} (o texto que você está vendo)</dd>
          <dt>Modelo atual</dt>
          <dd>{{ data.current ?? 'Padrão da plataforma' }}</dd>
        </dl>
        <div class="app-form-grid">
          <app-field label="Vigente a partir de" hint="Hoje ou uma data futura">
            <div class="input-group">
              <input appInput ngbDatepicker #picker="ngbDatepicker" placeholder="dd/mm/aaaa" formControlName="effectiveFrom" [minDate]="min" required ngbAutofocus />
              <button type="button" class="btn btn-outline-secondary" (click)="picker.toggle()" aria-label="Abrir calendário"><app-icon name="calendar-event" /></button>
            </div>
          </app-field>
          <app-field class="app-span-all" label="Revisão jurídica" hint="Quem revisou, quando e o que foi conferido" [hintEnd]="counter()">
            <textarea appInput formControlName="reviewNote" rows="3" [maxlength]="noteMax" required></textarea>
          </app-field>
        </div>
      </div>
      <div class="modal-footer">
        <button class="btn btn-link" type="button" appDialogClose>Cancelar</button>
        <button class="btn btn-primary" type="submit" [disabled]="saving()">Publicar</button>
      </div>
    </form>
  `,
})
export class PublishTermDialog {
  protected readonly data = inject<PublishTermDialogData>(DIALOG_DATA);
  private readonly ref = inject<DialogRef<PublishTermDialogResult>>(DialogRef);
  private readonly api = inject(TermTemplatesApi);
  protected readonly min = inject<NgbDateAdapter<string>>(NgbDateAdapter).fromModel(this.data.today)!;
  protected readonly noteMax = REVIEW_NOTE_MAX;
  protected readonly saving = signal(false);
  protected readonly error = signal<string | null>(null);

  private readonly fb = inject(FormBuilder);
  protected readonly form = this.fb.group({
    effectiveFrom: this.fb.control<string | null>(this.data.today, [Validators.required]),
    reviewNote: this.fb.nonNullable.control('', [AppValidators.notBlank, Validators.maxLength(REVIEW_NOTE_MAX)]),
  });
  protected readonly counter = signal(counterText('', REVIEW_NOTE_MAX));

  constructor() {
    this.form.controls.reviewNote.valueChanges.subscribe((v) => this.counter.set(counterText(v, REVIEW_NOTE_MAX)));
  }

  protected publish(): void {
    const { effectiveFrom, reviewNote } = this.form.getRawValue();
    if (effectiveFrom && effectiveFrom < this.data.today) {
      this.form.controls.effectiveFrom.setErrors({ ngbDate: { minDate: this.min } });
    }
    if (this.form.invalid || !effectiveFrom || this.saving()) {
      this.form.markAllAsTouched();
      return;
    }
    this.saving.set(true);
    this.error.set(null);
    this.api
      .publish(this.data.template.id, { effectiveFrom, reviewedSha256: this.data.template.contentSha256, reviewNote: reviewNote.trim() })
      .pipe(finalize(() => this.saving.set(false)))
      .subscribe({
        next: (published) => this.ref.close({ published }),
        error: (err: unknown) => {
          const api = toApiError(err);
          const problem = termTemplateError(api);
          if (api.code === 'term_template.changed_since_review') {
            this.ref.close({ changed: problem.message });
          } else {
            this.error.set(problem.message);
          }
        },
      });
  }
}

/** Escolha do credor para abrir (ou começar) o modelo do termo. */
@Component({
  selector: 'app-term-creditor-dialog',
  imports: [...DIALOG_DIRECTIVES, ReactiveFormsModule, EntityPicker],
  template: `
    <div class="modal-header">
      <h2 appDialogTitle class="h5 mb-0" tabindex="-1" ngbAutofocus>Modelo do termo de um credor</h2>
      <button type="button" class="btn-close" aria-label="Fechar" appDialogClose></button>
    </div>
    <form class="d-flex flex-column overflow-hidden" (ngSubmit)="open()" novalidate>
      <div class="modal-body">
        <p class="app-dialog-message">Sem modelo próprio, o credor usa o padrão da plataforma. Escolha o credor para ver a prévia e começar o rascunho.</p>
        <app-entity-picker [control]="creditor" [source]="creditors" label="Credor" [single]="true" />
        @if (creditor.touched && creditor.invalid) {
          <div class="invalid-feedback d-block" role="alert">Escolha o credor.</div>
        }
      </div>
      <div class="modal-footer">
        <button class="btn btn-link" type="button" appDialogClose>Cancelar</button>
        <button class="btn btn-primary" type="submit">Abrir</button>
      </div>
    </form>
  `,
})
export class TermCreditorDialog {
  private readonly ref = inject<DialogRef<string>>(DialogRef);
  protected readonly creditors = inject(CreditorLookup);
  protected readonly creditor = inject(FormBuilder).nonNullable.control<string[]>([], [AppValidators.notBlank]);

  protected open(): void {
    if (this.creditor.invalid) {
      this.creditor.markAsTouched();
      return;
    }
    this.ref.close(this.creditor.value[0]);
  }
}
