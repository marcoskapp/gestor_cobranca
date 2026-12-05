import { Component, computed, effect, input } from '@angular/core';
import { AbstractControl, FormControl, FormGroup, ReactiveFormsModule, ValidationErrors } from '@angular/forms';
import { NgbInputDatepicker } from '@ng-bootstrap/ng-bootstrap';
import { Icon } from '../../../shared/components/icon/icon';
import { FORM_FIELD } from '../../../shared/forms/field';
import { MoneyInput } from '../../../shared/forms/money-input';
import { toDateStruct } from '../../../shared/models/dates';
import { COMMERCIAL_OUTCOMES_BY_POSITION, COMMERCIAL_OUTCOME_LABELS } from '../data/collection.labels';
import { CommercialOutcome, CommercialOutcomeFields, CreditorPosition } from '../data/collection.models';
import { addDays, zonedNow } from '../data/collection.rules';

/** Prazo máximo para a devolução (mesma regra do servidor: `DisputeCreditorResponse.RETURN_DUE_MAX_DAYS`). */
const RETURN_DUE_MAX_DAYS = 365;

export type CommercialOutcomeGroup = FormGroup<{
  commercialOutcome: FormControl<CommercialOutcome | ''>;
  outcomeAmount: FormControl<number | null>;
  returnDueDate: FormControl<string | null>;
}>;

/** O abatimento exige o valor. */
function discountNeedsAmount(group: AbstractControl): ValidationErrors | null {
  const v = (group as CommercialOutcomeGroup).getRawValue();
  return v.commercialOutcome === 'DISCOUNT' && !v.outcomeAmount ? { discountAmount: true } : null;
}

export function commercialOutcomeGroup(): CommercialOutcomeGroup {
  return new FormGroup(
    {
      commercialOutcome: new FormControl<CommercialOutcome | ''>('', { nonNullable: true }),
      outcomeAmount: new FormControl<number | null>(null),
      returnDueDate: new FormControl<string | null>(null),
    },
    { validators: [discountNeedsAmount] },
  );
}

/** Só os campos que combinam com o desfecho escolhido e com a posição (o resto vai nulo). */
export function toCommercialOutcome(group: CommercialOutcomeGroup, position: CreditorPosition | ''): CommercialOutcomeFields {
  const v = group.getRawValue();
  const outcome = v.commercialOutcome && position && COMMERCIAL_OUTCOMES_BY_POSITION[position].includes(v.commercialOutcome)
    ? v.commercialOutcome
    : null;
  return {
    commercialOutcome: outcome,
    outcomeAmount: outcome === 'DISCOUNT' ? v.outcomeAmount : null,
    returnDueDate: outcome === 'RETURN_ACCEPTED' ? v.returnDueDate || null : null,
  };
}

/**
 * Desfecho comercial do credor numa contestação de produto ou serviço (aceitou a devolução, troca ou conserto,
 * abatimento, cancelamento ou recusa). Opcional; as opções seguem a posição escolhida. Registrar o desfecho não
 * resolve a contestação: o analista decide depois, e o cancelamento ou ajuste dos títulos segue o fluxo de sempre.
 */
@Component({
  selector: 'app-commercial-outcome-fields',
  imports: [ReactiveFormsModule, NgbInputDatepicker, Icon, MoneyInput, ...FORM_FIELD],
  template: `
    @if (options().length) {
      <fieldset class="row g-3 mb-3" [formGroup]="group()">
        <legend class="visually-hidden">Desfecho comercial</legend>
        <app-field class="col-sm-6" label="Desfecho" hint="O que o credor decidiu sobre o produto. Não resolve a contestação.">
          <select appInput formControlName="commercialOutcome">
            <option value="">Não informado</option>
            @for (o of options(); track o.value) {
              <option [ngValue]="o.value">{{ o.label }}</option>
            }
          </select>
        </app-field>
        @if (outcome() === 'DISCOUNT') {
          <app-field class="col-sm-6" label="Valor do abatimento">
            <div class="input-group">
              <span class="input-group-text" aria-hidden="true">R$</span>
              <input appInput appMoney formControlName="outcomeAmount" required [min]="0.01"
                     [class.is-invalid]="group().hasError('discountAmount') && group().controls.outcomeAmount.touched" />
            </div>
          </app-field>
        }
        @if (outcome() === 'RETURN_ACCEPTED') {
          <app-field class="col-sm-6" label="Devolver até" hint="Prazo combinado com o credor para a devolução (opcional).">
            <div class="input-group">
              <input appInput ngbDatepicker #due="ngbDatepicker" formControlName="returnDueDate" placeholder="dd/mm/aaaa"
                     [minDate]="tomorrow" [maxDate]="maxDue" />
              <button type="button" class="btn btn-outline-secondary" (click)="due.toggle()" aria-label="Abrir calendário">
                <app-icon name="calendar-event" />
              </button>
            </div>
          </app-field>
        }
      </fieldset>
    }
  `,
})
export class CommercialOutcomeFieldset {
  readonly group = input.required<CommercialOutcomeGroup>();
  readonly position = input<CreditorPosition | ''>('');

  protected readonly options = computed(() => {
    const position = this.position();
    return (position ? COMMERCIAL_OUTCOMES_BY_POSITION[position] : []).map((value) => ({ value, label: COMMERCIAL_OUTCOME_LABELS[value] }));
  });
  constructor() {
    // posição trocada: o desfecho que não combina mais sai (com o valor e o prazo), em vez de ficar escondido
    effect(() => {
      const allowed = this.options().map((o) => o.value);
      const c = this.group().controls;
      if (c.commercialOutcome.value && !allowed.includes(c.commercialOutcome.value)) {
        c.commercialOutcome.setValue('');
        c.outcomeAmount.setValue(null);
        c.returnDueDate.setValue(null);
      }
    });
  }

  protected readonly tomorrow = toDateStruct(addDays(zonedNow().date, 1));
  protected readonly maxDue = toDateStruct(addDays(zonedNow().date, RETURN_DUE_MAX_DAYS));
  /** Lido no template: a mudança do select (evento do próprio componente) já marca a view para atualizar. */
  protected outcome(): CommercialOutcome | '' {
    return this.group().controls.commercialOutcome.value;
  }
}
