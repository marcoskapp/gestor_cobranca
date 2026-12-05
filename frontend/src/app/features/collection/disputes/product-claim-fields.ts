import { Component, input } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { NgbInputDatepicker } from '@ng-bootstrap/ng-bootstrap';
import { Icon } from '../../../shared/components/icon/icon';
import { FORM_FIELD } from '../../../shared/forms/field';
import { MoneyInput } from '../../../shared/forms/money-input';
import { toDateStruct } from '../../../shared/models/dates';
import { AppValidators } from '../../../shared/validation/validators';
import { PRODUCT_REQUEST_LABELS } from '../data/collection.labels';
import { ProductClaimView, ProductRequest } from '../data/collection.models';
import { zonedNow } from '../data/collection.rules';

/** Mesmo formato aceito pelo servidor (`ProductClaim`): letras, números, ponto, barra, hífen e espaço. */
const INVOICE_PATTERN = /^[A-Za-z0-9./ -]{1,60}$/;

export type ProductClaimGroup = FormGroup<{
  request: FormControl<ProductRequest | ''>;
  invoiceNumber: FormControl<string>;
  receivedOn: FormControl<string | null>;
  affectedAmount: FormControl<number | null>;
}>;

/** Algum dado do produto além do pedido foi preenchido. */
function hasOtherData(group: ProductClaimGroup): boolean {
  const v = group.getRawValue();
  return !!v.invoiceNumber.trim() || !!v.receivedOn || v.affectedAmount !== null;
}

/**
 * Grupo de campos da alegação de produto ou serviço, já preenchido com o que o sistema sabe.
 *
 * @param requestAlways pedido sempre obrigatório (ex.: "Informar dados do produto"); sem ele, o pedido só é exigido
 *                      quando outro dado é preenchido — na abertura, os dados podem vir depois (decisão 1851)
 */
export function productClaimGroup(current?: ProductClaimView | null, requestAlways = true): ProductClaimGroup {
  const group: ProductClaimGroup = new FormGroup({
    request: new FormControl<ProductRequest | ''>(current?.request ?? '', { nonNullable: true }),
    invoiceNumber: new FormControl(current?.invoiceNumber ?? '', { nonNullable: true, validators: [Validators.pattern(INVOICE_PATTERN)] }),
    receivedOn: new FormControl<string | null>(current?.receivedOn ?? null),
    affectedAmount: new FormControl<number | null>(current?.affectedAmount ?? null),
  });
  group.controls.request.addValidators((c) => (requestAlways || hasOtherData(group) ? AppValidators.notBlank(c) : null));
  if (!requestAlways) {
    group.valueChanges.subscribe(() => group.controls.request.updateValueAndValidity({ emitEvent: false }));
  }
  return group;
}

/** Os dados da alegação, ou nulo quando nada foi informado. */
export function toProductClaim(group: ProductClaimGroup): ProductClaimView | null {
  const v = group.getRawValue();
  if (!v.request) {
    return null;
  }
  return {
    request: v.request as ProductRequest,
    invoiceNumber: v.invoiceNumber.trim() || null,
    receivedOn: v.receivedOn || null,
    affectedAmount: v.affectedAmount,
  };
}

/**
 * Campos da alegação de produto ou serviço com problema (devolução, troca, conserto ou abatimento): o que o
 * devedor pede, nota fiscal, recebimento e valor afetado. Vão no pedido ao credor; o relato continua na descrição.
 */
@Component({
  selector: 'app-product-claim-fields',
  imports: [ReactiveFormsModule, NgbInputDatepicker, Icon, MoneyInput, ...FORM_FIELD],
  template: `
    <fieldset class="row g-3" [formGroup]="group()">
      <legend class="visually-hidden">Produto ou serviço</legend>
      <app-field class="col-sm-6" label="O devedor pede" [hint]="requestRequired() ? '' : 'Pode ser informado depois.'"
                 error="Informe o que o devedor pede.">
        <select appInput formControlName="request" [required]="requestRequired()">
          <option value="" disabled>Selecione</option>
          @for (r of requests; track r.value) {
            <option [ngValue]="r.value">{{ r.label }}</option>
          }
        </select>
      </app-field>
      <app-field class="col-sm-6" label="Nota fiscal" hint="Número da nota do produto ou serviço, se o devedor informou."
                 error="Use letras, números, ponto, barra ou hífen (até 60).">
        <input appInput formControlName="invoiceNumber" maxlength="60" autocomplete="off" />
      </app-field>
      <app-field class="col-sm-6" label="Recebido em" hint="Data em que o devedor recebeu o produto ou o serviço.">
        <div class="input-group">
          <input appInput ngbDatepicker #received="ngbDatepicker" formControlName="receivedOn" placeholder="dd/mm/aaaa" [maxDate]="today" />
          <button type="button" class="btn btn-outline-secondary" (click)="received.toggle()" aria-label="Abrir calendário">
            <app-icon name="calendar-event" />
          </button>
        </div>
      </app-field>
      <app-field class="col-sm-6" label="Valor afetado" hint="Parte da compra com problema, se o devedor informou.">
        <div class="input-group">
          <span class="input-group-text" aria-hidden="true">R$</span>
          <input appInput appMoney formControlName="affectedAmount" [min]="0.01" />
        </div>
      </app-field>
    </fieldset>
  `,
})
export class ProductClaimFields {
  readonly group = input.required<ProductClaimGroup>();
  /** Pedido obrigatório (falso na abertura: os dados podem vir depois). */
  readonly requestRequired = input(true);
  protected readonly requests = Object.entries(PRODUCT_REQUEST_LABELS).map(([value, label]) => ({ value: value as ProductRequest, label }));
  protected readonly today = toDateStruct(zonedNow().date);
}
