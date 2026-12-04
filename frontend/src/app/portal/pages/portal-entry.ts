import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, ElementRef, OnInit, computed, inject, input, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router } from '@angular/router';
import { PortalApi, portalMessage, retryAfterSeconds } from '../data/portal.api';
import { CHANNEL_LABELS, KNOWLEDGE_LABELS } from '../data/portal.labels';
import { ChallengeView, PortalChannel } from '../data/portal.models';
import { PortalFlow, maskDocument, validDocument } from '../data/portal-flow';
import { PortalSession } from '../data/portal-session';
import { PortalSite } from '../layout/portal-site';
import { Icon } from '../../shared/components/icon/icon';
import { FORM_FIELD } from '../../shared/forms/field';

/** Espera da retomada pelo cookie antes de liberar o formulário (rede lenta). */
const RESTORE_PATIENCE_MS = 8000;

/**
 * Entrada do portal: CPF/CNPJ → código no contato cadastrado (e o dado de conhecimento, se o credor
 * exigir). A mensagem depois do pedido é a mesma exista ou não o documento.
 */
@Component({
  selector: 'app-portal-entry',
  imports: [ReactiveFormsModule, ...FORM_FIELD, Icon],
  template: `
    @if (session.endedReason() === 'expired') {
      <p class="alert alert-info d-flex align-items-start gap-2" role="status"><app-icon name="clock" />
        <span>Sua sessão terminou por segurança. Entre de novo para continuar.</span></p>
    } @else if (session.endedReason() === 'logout') {
      <p class="alert alert-success d-flex align-items-start gap-2" role="status"><app-icon name="check-circle" />
        <span>Você saiu do portal.</span></p>
    }

    <section class="portal-card" [attr.aria-busy]="restoring()">
      @if (!challenge()) {
        <h1 class="portal-title" #heading tabindex="-1">Consulte e negocie suas dívidas</h1>
        <p class="mb-3 text-body-secondary">Veja o valor atualizado, escolha como pagar e feche o acordo aqui mesmo.</p>
        @if (restoring()) {
          <p class="portal-label py-3 mb-0">Carregando…</p>
        } @else {
        @if (restoreFailed()) {
          <div class="alert alert-warning d-flex flex-column align-items-start gap-2" role="alert">
            <span class="d-flex align-items-start gap-2"><app-icon name="exclamation-circle" />
              <span>A conexão falhou. Se você já estava no portal, tente de novo para continuar sem pedir outro código.</span></span>
            <button class="btn btn-outline-primary portal-btn-outline" type="button" (click)="tryRestore()">Tentar de novo</button>
          </div>
        }
        <form (submit)="$event.preventDefault(); requestCode()" novalidate>
          <app-field class="portal-field" label="CPF ou CNPJ" hint="Pontos, barra e traço são opcionais" error="Confira o CPF ou CNPJ">
            <!-- teclado de texto: o CNPJ pode ter letras (issue #41), que já aparecem em maiúsculas -->
            <input appInput class="form-control-lg" [formControl]="document" inputmode="text" autocapitalize="characters" autocorrect="off" autocomplete="off" spellcheck="false" maxlength="18" (input)="onDocumentInput()" />
          </app-field>
          @if (channels().length > 1) {
            <fieldset class="portal-fieldset">
              <legend>Onde você quer receber o código?</legend>
              @for (c of channels(); track c) {
                <div class="form-check portal-radio">
                  <input class="form-check-input portal-check" type="radio" name="portal-channel" [id]="'portal-channel-' + c" [value]="c" [formControl]="channel" />
                  <label class="form-check-label" [for]="'portal-channel-' + c">{{ channelLabels[c] }}</label>
                </div>
              }
            </fieldset>
          } @else {
            <p class="portal-label">Vamos enviar um código para o seu {{ channelLabels[channels()[0]] }} cadastrado.</p>
          }
          @if (error()) {
            <p class="alert alert-danger d-flex align-items-start gap-2" role="alert"><app-icon name="exclamation-circle" /><span>{{ error() }}</span></p>
          }
          <div class="portal-actions">
            <button class="btn btn-primary portal-btn" type="submit" [disabled]="busy()">Receber código</button>
          </div>
        </form>
        }
      } @else {
        <h1 class="portal-title" #heading tabindex="-1">Digite o código</h1>
        <p class="mb-3 text-body-secondary" role="status">
          Se o documento estiver cadastrado, você vai receber um código de {{ challenge()!.codeLength }} números
          pelo {{ channelLabels[challenge()!.channel] }}. Ele vale por alguns minutos.
        </p>
        <form (submit)="$event.preventDefault(); verify()" novalidate>
          <app-field class="portal-field" label="Código recebido">
            <input appInput class="form-control-lg" [formControl]="code" inputmode="numeric" autocomplete="one-time-code" maxlength="6" />
          </app-field>
          @if (knowledge(); as k) {
            <app-field class="portal-field" [label]="k.label" [hint]="k.hint">
              <input appInput class="form-control-lg" [formControl]="answer" autocomplete="off" maxlength="20" />
            </app-field>
          }
          @if (error()) {
            <p class="alert alert-danger d-flex align-items-start gap-2" role="alert"><app-icon name="exclamation-circle" /><span>{{ error() }}</span></p>
          }
          <div class="portal-actions">
            <button class="btn btn-link portal-btn-link" type="button" (click)="restart()">Usar outro documento</button>
            <button class="btn btn-outline-primary portal-btn-outline" type="button" (click)="requestCode()" [disabled]="busy()">Reenviar código</button>
            <button class="btn btn-primary portal-btn" type="submit" [disabled]="busy()">Entrar</button>
          </div>
        </form>
      }
    </section>
  `,
  styles: `
    .portal-fieldset { margin: 8px 0 0; padding: 0; border: 0; }
    .portal-fieldset legend { margin-bottom: 4px; font-size: 1rem; font-weight: 500; }
    .portal-radio { display: flex; align-items: center; gap: 8px; min-height: 44px; margin: 0; }
  `,
})
export class PortalEntry implements OnInit {
  readonly slug = input.required<string>();

  private readonly api = inject(PortalApi);
  private readonly flow = inject(PortalFlow);
  private readonly router = inject(Router);
  private readonly site = inject(PortalSite).site;
  protected readonly session = inject(PortalSession);
  private readonly heading = viewChild<ElementRef<HTMLElement>>('heading');

  protected readonly channelLabels = CHANNEL_LABELS;
  protected readonly document = new FormControl('', {
    nonNullable: true,
    validators: [Validators.required, (c) => (validDocument(c.value ?? '') ? null : { document: true })],
  });
  protected readonly channel = new FormControl<PortalChannel>('WHATSAPP', { nonNullable: true });
  protected readonly code = new FormControl('', { nonNullable: true });
  protected readonly answer = new FormControl('', { nonNullable: true });
  protected readonly challenge = signal<ChallengeView | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  /** Tentando retomar a sessão pelo cookie (recarregou a página ou voltou à entrada) antes de pedir um código. */
  protected readonly restoring = signal(false);
  /** A retomada não teve resposta (rede, servidor, demora): o formulário aparece com a opção de tentar de novo. */
  protected readonly restoreFailed = signal(false);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly channels = computed<PortalChannel[]>(() => this.site()?.otpChannels ?? ['WHATSAPP']);
  protected readonly knowledge = computed(() => {
    const type = this.challenge()?.knowledgeChallenge;
    return type && type !== 'NONE' ? KNOWLEDGE_LABELS[type] : null;
  });

  ngOnInit(): void {
    if (this.session.activeFor(this.slug())) {
      void this.router.navigate(['/portal', this.slug(), 'dividas']);
      return;
    }
    this.channel.setValue(this.channels()[0]);
    // acabou de sair ou a sessão terminou: não retoma (o cookie já foi apagado ou recusado)
    if (this.session.endedReason() === null) {
      this.tryRestore();
    }
  }

  /**
   * Retoma pelo cookie antes de pedir código (recarregar não gasta código nem mensagem — decisão 1683). Depois de 8 s
   * sem resposta, libera o formulário sem abortar o pedido: abortar perderia o cookie novo e o anterior seria lido como
   * reuso (sessão revogada). Se a retomada chegar depois e a pessoa ainda não pediu código, segue normalmente.
   */
  protected tryRestore(): void {
    this.restoring.set(true);
    this.restoreFailed.set(false);
    const slow = setTimeout(() => {
      if (this.restoring()) {
        this.restoring.set(false);
        this.restoreFailed.set(true);
      }
    }, RESTORE_PATIENCE_MS);
    this.destroyRef.onDestroy(() => clearTimeout(slow));
    this.session
      .restore(this.slug())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((outcome) => {
        clearTimeout(slow);
        if (outcome === 'renewed') {
          if (!this.challenge() && !this.busy()) {
            this.flow.continue(this.slug());
          }
          return;
        }
        this.restoring.set(false);
        this.restoreFailed.set(outcome === 'unavailable');
      });
  }

  protected onDocumentInput(): void {
    this.document.setValue(maskDocument(this.document.value), { emitEvent: false });
  }

  protected requestCode(): void {
    this.document.markAsTouched();
    if (this.document.invalid || this.busy()) {
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    this.api.requestCode(this.slug(), this.document.value, this.channel.value).subscribe({
      next: (challenge) => {
        this.busy.set(false);
        this.code.reset();
        this.challenge.set(challenge);
        this.focusHeading();
      },
      error: (e: unknown) => {
        this.busy.set(false);
        this.error.set(lockMessage(e) ?? portalMessage(e));
      },
    });
  }

  protected verify(): void {
    const challenge = this.challenge();
    if (!challenge || this.busy()) {
      return;
    }
    if (!/^\d{6}$/.test(this.code.value)) {
      this.error.set('Digite os 6 números do código.');
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    this.api.verify(this.slug(), challenge.challengeId, this.code.value, this.knowledge() ? this.answer.value : null)
      .subscribe({
        next: (grant) => this.flow.enter(this.slug(), grant),
        error: (e: unknown) => {
          this.busy.set(false);
          this.error.set(lockMessage(e) ?? portalMessage(e));
        },
      });
  }

  protected restart(): void {
    this.challenge.set(null);
    this.error.set(null);
    this.focusHeading();
  }

  private focusHeading(): void {
    setTimeout(() => this.heading()?.nativeElement.focus());
  }
}

/**
 * Bloqueio (progressivo ou teto diário de códigos): quando tentar de novo, em linguagem simples. O teto diário vem
 * marcado pelo servidor (`reason`); o progressivo, em minutos até uma hora, depois pelo horário de liberação.
 */
export function lockMessage(error: unknown, now: Date = new Date()): string | null {
  const seconds = retryAfterSeconds(error);
  if (seconds === null) {
    return null;
  }
  const reason = error instanceof HttpErrorResponse ? (error.error as { reason?: string } | null)?.reason : undefined;
  if (reason === 'DAILY_CODE_CAP') {
    return 'Muitos pedidos de código hoje. Por segurança, peça um novo código a partir de amanhã.';
  }
  if (seconds < 3600) {
    const minutes = Math.max(1, Math.ceil(seconds / 60));
    return `Muitas tentativas seguidas. Por segurança, tente de novo em ${minutes} minuto${minutes > 1 ? 's' : ''}.`;
  }
  const release = new Date(now.getTime() + seconds * 1000);
  const time = new Intl.DateTimeFormat('pt-BR', { hour: '2-digit', minute: '2-digit' }).format(release);
  const sameDay = release.toDateString() === now.toDateString();
  return `Muitas tentativas seguidas. Por segurança, tente de novo ${sameDay ? '' : 'amanhã, '}a partir das ${time}.`;
}
