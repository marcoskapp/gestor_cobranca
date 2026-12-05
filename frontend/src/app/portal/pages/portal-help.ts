import { Component, computed, inject, input, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { catchError, of } from 'rxjs';
import { FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { AppDatePipe } from '../../shared/pipes/date-time.pipe';
import { toApiError } from '../../core/http/problem';
import { PortalApi, portalMessage } from '../data/portal.api';
import { CHANNEL_LABELS, DISPUTE_TYPE_LABELS, PRODUCT_REQUEST_LABELS, REASON_LABELS, disputeIntakeText } from '../data/portal.labels';
import { PortalChannel, PortalDisputeType, PortalProductRequest, ServiceReason, ServiceRequestView } from '../data/portal.models';
import { PortalSite } from '../layout/portal-site';
import { Icon } from '../../shared/components/icon/icon';
import { FORM_FIELD } from '../../shared/forms/field';

/**
 * Falar com atendente: o pedido vira conversa na fila humana; o atendente responde pelo canal escolhido. Contestação
 * ("não reconheço a dívida ou o valor") também vira contestação no sistema da assessoria, com o prazo de resposta
 * contando do pedido e a cobrança suspensa até a resposta (I14).
 */
@Component({
  selector: 'app-portal-help',
  imports: [ReactiveFormsModule, ...FORM_FIELD, AppDatePipe, Icon],
  template: `
    <h1 class="portal-title">Falar com um atendente</h1>
    @if (sent(); as s) {
      <section class="portal-card text-center" role="status">
        <app-icon class="portal-big-icon" name="chat-square-dots" />
        <h2 class="portal-title">Pedido recebido</h2>
        <p>Protocolo <strong>{{ s.protocol }}</strong>. Um atendente vai falar com você pelo {{ channelLabels[s.preferredChannel] }}.</p>
        @if (s.reason === 'DISPUTE') {
          <p>Sua contestação foi registrada. Enquanto ela é analisada, a cobrança desta dívida fica suspensa.</p>
        }
        <div class="portal-actions"><button class="btn btn-outline-primary portal-btn-outline" type="button" (click)="sent.set(null)">Fazer outro pedido</button></div>
      </section>
    } @else {
      <section class="portal-card">
        <form (submit)="$event.preventDefault(); send()" novalidate>
          <fieldset class="portal-fieldset">
            <legend>Como podemos ajudar?</legend>
            @for (r of reasons; track r) {
              <div class="form-check portal-radio">
                <input class="form-check-input portal-check" type="radio" name="portal-reason" [id]="'portal-reason-' + r" [value]="r" [formControl]="reason" />
                <label class="form-check-label" [for]="'portal-reason-' + r">
                  <span>{{ reasonLabels[r].label }}</span><br /><span class="portal-label">{{ reasonLabels[r].hint }}</span>
                </label>
              </div>
            }
          </fieldset>
          @if (reason.value === 'DISPUTE') {
            <fieldset class="portal-fieldset" data-tour="portal-dispute">
              <legend>O que aconteceu?</legend>
              @for (t of disputeTypes; track t) {
                <div class="form-check portal-radio">
                  <input class="form-check-input portal-check" type="radio" name="portal-dispute-type" [id]="'portal-dispute-' + t" [value]="t" [formControl]="disputeType" />
                  <label class="form-check-label" [for]="'portal-dispute-' + t">{{ disputeLabels[t] }}</label>
                </div>
              }
            </fieldset>
            @if (disputeType.value === 'PRODUCT_OR_SERVICE') {
              <fieldset class="portal-fieldset" data-tour="portal-dispute-product"
                        [attr.aria-invalid]="productMissing() ? 'true' : null"
                        [attr.aria-describedby]="productMissing() ? 'portal-product-error' : null">
                <legend>O que você quer? <span class="portal-label">(escolha uma)</span></legend>
                @for (r of productRequests; track r) {
                  <div class="form-check portal-radio">
                    <input class="form-check-input portal-check" type="radio" name="portal-product-request" [id]="'portal-product-' + r" [value]="r" [formControl]="productRequest" />
                    <label class="form-check-label" [for]="'portal-product-' + r">{{ productLabels[r] }}</label>
                  </div>
                }
                @if (productMissing()) {
                  <p class="invalid-feedback d-block" id="portal-product-error">Escolha uma opção.</p>
                }
              </fieldset>
              <app-field class="portal-field" label="Número da nota fiscal (opcional)" hint="Está na nota ou no e-mail da compra." error="Use só letras, números, ponto, barra ou hífen.">
                <input appInput class="form-control-lg" [formControl]="invoice" maxlength="60" autocomplete="off" />
              </app-field>
              <app-field class="portal-field" label="Quando você recebeu? (opcional)">
                <input appInput class="form-control-lg" type="date" [formControl]="receivedOn" [max]="today" />
              </app-field>
            }
            @if (portfolios().length > 1) {
              <app-field class="portal-field" label="Qual dívida?">
                <select appInput class="form-select-lg" [formControl]="portfolio">
                  <option value="">Todas as minhas dívidas deste credor</option>
                  @for (p of portfolios(); track p.portfolioId) {
                    <option [value]="p.portfolioId">{{ p.portfolioName || 'Dívida' }}</option>
                  }
                </select>
              </app-field>
            }
          }
          <app-field class="portal-field" [label]="'Mensagem ' + (reason.value === 'OTHER' ? '' : '(opcional)')" [hint]="'Não informe senhas nem dados de cartão. ' + note.value.length + '/500'">
            <textarea appInput class="form-control-lg" [formControl]="note" rows="3" maxlength="500"></textarea>
          </app-field>
          <fieldset class="portal-fieldset">
            <legend>Por onde o atendente deve responder?</legend>
            @for (c of channels(); track c) {
              <div class="form-check portal-radio">
                <input class="form-check-input portal-check" type="radio" name="portal-reply" [id]="'portal-reply-' + c" [value]="c" [formControl]="channel" />
                <label class="form-check-label" [for]="'portal-reply-' + c">{{ channelLabels[c] }}</label>
              </div>
            }
          </fieldset>
          @if (error()) {
            <p class="alert alert-danger d-flex align-items-start gap-2" role="alert"><app-icon name="exclamation-circle" /><span>{{ error() }}</span></p>
          }
          <div class="portal-actions">
            <button class="btn btn-primary portal-btn" type="submit" [disabled]="busy()">Enviar pedido</button>
          </div>
        </form>
      </section>
    }
    @if ((history.value() ?? []).length > 0) {
      <h2 class="portal-help-title">Pedidos anteriores</h2>
      <section class="portal-card"><ul class="portal-list">
        @for (h of history.value()!; track h.id) {
          <li><span>{{ h.reason === 'COMPANY_ACCEPTANCE' ? 'Acordo escolhido no portal (um atendente vai concluir)' : reasonLabels[h.reason].label }}<br /><small>Protocolo {{ h.protocol }}</small>
            @if (intakeText(h); as t) {
              <br /><small>{{ t }}</small>
            }</span>
            <span class="portal-label">{{ h.createdAt | appDate }}</span></li>
        }
      </ul></section>
    }
  `,
  styles: `
    .portal-help-title { margin: 8px 0; font-size: 18px; font-weight: 600; }
    .portal-fieldset { margin: 0 0 12px; padding: 0; border: 0; }
    .portal-fieldset legend { margin-bottom: 4px; font-size: 1rem; font-weight: 600; }
    .portal-radio { display: flex; align-items: center; gap: 8px; min-height: 44px; margin: 0 0 4px; }
  `,
})
export class PortalHelp {
  readonly slug = input.required<string>();
  private readonly api = inject(PortalApi);
  private readonly site = inject(PortalSite).site;

  protected readonly channelLabels = CHANNEL_LABELS;
  protected readonly reasonLabels = REASON_LABELS;
  protected readonly reasons: ServiceReason[] = ['TALK_TO_AGENT', 'CANNOT_AFFORD', 'DISPUTE', 'OTHER'];
  protected readonly channels = computed<PortalChannel[]>(() => this.site()?.otpChannels ?? ['WHATSAPP']);
  protected readonly reason = new FormControl<ServiceReason>('TALK_TO_AGENT', { nonNullable: true });
  protected readonly channel = new FormControl<PortalChannel>('WHATSAPP', { nonNullable: true });
  protected readonly note = new FormControl('', { nonNullable: true });
  protected readonly disputeLabels = DISPUTE_TYPE_LABELS;
  protected readonly disputeTypes: PortalDisputeType[] = ['NOT_RECOGNIZED', 'ALREADY_PAID', 'WRONG_AMOUNT', 'PRODUCT_OR_SERVICE', 'OTHER'];
  protected readonly disputeType = new FormControl<PortalDisputeType>('NOT_RECOGNIZED', { nonNullable: true });
  protected readonly productLabels = PRODUCT_REQUEST_LABELS;
  protected readonly productRequests: PortalProductRequest[] = ['RETURN', 'EXCHANGE', 'REPAIR', 'DISCOUNT'];
  protected readonly productRequest = new FormControl<PortalProductRequest | null>(null);
  protected readonly productMissing = signal(false);
  /** Mesmo formato aceito pelo servidor. */
  protected readonly invoice = new FormControl('', { nonNullable: true, validators: [Validators.pattern(/^[A-Za-z0-9./ -]{0,60}$/)] });
  protected readonly receivedOn = new FormControl('', { nonNullable: true });
  protected readonly today = new Date().toLocaleDateString('sv-SE');
  protected readonly portfolio = new FormControl('', { nonNullable: true });
  private readonly debts = rxResource({ stream: () => this.api.debts().pipe(catchError(() => of(null))) });
  protected readonly portfolios = computed(() => (this.debts.hasValue() ? (this.debts.value()?.portfolios ?? []) : []));
  protected readonly sent = signal<ServiceRequestView | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly history = rxResource({ params: () => this.sent(), stream: () => this.api.serviceRequests() });

  constructor() {
    this.channel.setValue(this.channels()[0]);
    this.productRequest.valueChanges.subscribe(() => this.productMissing.set(false));
  }

  protected intakeText(h: ServiceRequestView): string | null {
    return h.reason === 'DISPUTE' ? disputeIntakeText(h.disputeIntakeStatus) : null;
  }

  protected send(): void {
    if (this.reason.value === 'OTHER' && !this.note.value.trim()) {
      this.error.set('Conte em poucas palavras o que você precisa.');
      return;
    }
    const dispute = this.reason.value === 'DISPUTE';
    const product = dispute && this.disputeType.value === 'PRODUCT_OR_SERVICE';
    if (product && !this.productRequest.value) {
      this.productMissing.set(true);
      document.getElementById('portal-product-RETURN')?.focus();
      return;
    }
    if (product && this.invoice.invalid) {
      this.invoice.markAsTouched();
      this.error.set('Confira o número da nota fiscal: use só letras, números, ponto, barra ou hífen.');
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    this.api
      .requestService({
        reason: this.reason.value,
        preferredChannel: this.channel.value,
        note: this.note.value || null,
        disputeType: dispute ? this.disputeType.value : null,
        product: product
          ? { request: this.productRequest.value!, invoiceNumber: this.invoice.value.trim() || null, receivedOn: this.receivedOn.value || null }
          : null,
        portfolioId: dispute && this.portfolio.value ? this.portfolio.value : null,
      })
      .subscribe({
        next: (r) => {
          this.busy.set(false);
          this.note.reset();
          this.sent.set(r);
        },
        error: (e: unknown) => {
          this.busy.set(false);
          if (toApiError(e).code === 'portfolio.not_found') {
            // a dívida escolhida saiu do portal entre abrir a tela e enviar: volta para "todas" e pede para conferir
            this.portfolio.setValue('');
            this.debts.reload();
            this.error.set('Essa dívida não está mais disponível neste portal. Escolhemos "Todas as minhas dívidas deste credor"; confira e envie de novo.');
            return;
          }
          this.error.set(portalMessage(e, 'Não foi possível enviar o pedido agora.'));
        },
      });
  }
}
