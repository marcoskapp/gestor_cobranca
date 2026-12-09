import { HttpErrorResponse } from '@angular/common/http';
import { Component, DOCUMENT, OnInit, computed, effect, inject, input, output, signal } from '@angular/core';
import { finalize } from 'rxjs';
import { Icon } from '../../../shared/components/icon/icon';
import { FileDownloadService } from '../../../shared/data/file-download';
import { AppDatePipe } from '../../../shared/pipes/date-time.pipe';
import { ProposalsApi } from '../data/agreement.api';
import { TERM_LINK_DISPATCH_LABELS, TERM_LINK_REASON_LABELS, TERM_LINK_REVOKE_LABELS } from '../data/agreement.labels';
import { SentTermLink, TermDelivery, TermLinkChannelOption, TermLinkStatus } from '../data/agreement.models';

/** Termo que o devedor conheceu antes do aceite: vai no aceite (o servidor confere com o termo atual). */
export interface TermAccessValue {
  termVersion: string;
  termDelivery: TermDelivery;
}

/** Recusa do aceite porque o devedor não conheceu o termo atual (termo mudou ou link sem valor). */
export function termConflict(error: unknown): boolean {
  if (!(error instanceof HttpErrorResponse) || error.status !== 409) {
    return false;
  }
  const code = (error.error as { code?: unknown } | null)?.code;
  return code === 'proposal.term_changed' || code === 'proposal.term_link_required';
}

const CHANNEL_LABELS: Record<string, string> = { EMAIL: 'E-mail', WHATSAPP: 'WhatsApp' };

/**
 * Acesso do devedor ao termo completo antes do aceite (decisão do responsável: sempre, em todos os canais).
 * O atendente apresenta o termo (baixa a prévia e lê ou mostra ao devedor) ou envia o link de leitura por
 * e-mail ou WhatsApp. O resumo do termo apresentado volta no aceite; se o termo mudar no meio, o servidor
 * recusa o aceite e o atendente apresenta o termo de novo (`invalidate`).
 */
@Component({
  selector: 'app-term-access',
  imports: [Icon, AppDatePipe],
  template: `
    <fieldset class="mb-3">
      <legend class="form-label fs-6 fw-semibold mb-1">Termo completo ao devedor</legend>
      <p class="form-text mt-0 mb-2">O devedor precisa conhecer o termo antes de aceitar. Escolha como ele teve acesso.</p>
      @if (missing() && !value()) {
        <p class="text-danger mb-2" role="alert">Apresente o termo ao devedor ou envie o link de leitura antes de registrar o aceite.</p>
      }
      <div class="form-check">
        <input class="form-check-input" type="radio" [name]="name" [id]="name + '-agent'" [checked]="mode() === 'PRESENTED_BY_AGENT'" (change)="choose('PRESENTED_BY_AGENT')" />
        <label class="form-check-label" [for]="name + '-agent'">Apresentei o termo durante o atendimento</label>
      </div>
      <div class="form-check mb-2">
        <input class="form-check-input" type="radio" [name]="name" [id]="name + '-link'" [checked]="mode() === 'READING_LINK'" (change)="choose('READING_LINK')" />
        <label class="form-check-label" [for]="name + '-link'">Enviar o link de leitura ao devedor</label>
      </div>

      <div class="border rounded p-3">
        @if (mode() === 'PRESENTED_BY_AGENT') {
          <div class="d-flex flex-wrap align-items-center gap-2">
            <button type="button" class="btn btn-outline-primary btn-sm d-inline-flex align-items-center gap-2" (click)="openPreview()" [disabled]="loadingPreview()">
              @if (loadingPreview()) {
                <span class="spinner-border spinner-border-sm" aria-hidden="true"></span>
              } @else {
                <app-icon name="file-earmark-pdf" />
              }
              Baixar o termo para apresentar
            </button>
            @if (presentedVersion()) {
              <span class="text-success d-inline-flex align-items-center gap-1" role="status"><app-icon name="check-circle" /> Termo baixado. Leia ou mostre ao devedor antes de registrar.</span>
            } @else {
              <span class="form-text m-0">Baixe o termo e leia ou mostre ao devedor.</span>
            }
          </div>
        } @else {
          @if (status(); as s) {
            <p class="mb-2" role="status">
              @if (linkValid()) {
                <app-icon name="check-circle" class="text-success" />
                Link enviado{{ s.channel ? ' por ' + channelLabel(s.channel) : '' }} em {{ s.dispatchedAt | appDate }}
                ({{ dispatchLabel(s.dispatchStatus) }}); vale até {{ s.expiresAt | appDate }}.
                {{ s.openCount ? 'O devedor abriu o termo ' + s.openCount + (s.openCount === 1 ? ' vez' : ' vezes') + ', a última em ' + (s.lastOpenedAt | appDate) + '.' : 'O devedor ainda não abriu o termo.' }}
              } @else {
                <app-icon name="exclamation-triangle" class="text-warning" />
                O último link não vale mais{{ s.revokeReason ? ': ' + revokeLabel(s.revokeReason) : '' }}. Envie um novo.
              }
            </p>
          }
          @if (sendBlocked().length) {
            <p class="text-danger mb-2" role="alert">O link não foi enviado: {{ sendBlocked().join('; ') }}.</p>
          }
          @if (loadingChannels()) {
            <p class="mb-0"><span class="spinner-border spinner-border-sm" aria-hidden="true"></span> Conferindo os canais…</p>
          } @else if (channelsError()) {
            <p class="text-danger mb-0">
              Não foi possível conferir os canais.
              <button type="button" class="btn btn-link p-0 align-baseline" (click)="loadChannels()">Tentar de novo</button>
            </p>
          } @else {
            <div class="d-flex flex-column gap-1 mb-2" role="radiogroup" aria-label="Canal do link">
              @for (c of channels(); track c.channel) {
                <div class="form-check">
                  <input class="form-check-input" type="radio" [name]="name + '-channel'" [id]="name + '-' + c.channel" [disabled]="!c.allowed" [checked]="selected() === c.channel" (change)="selected.set(c.channel)" />
                  <label class="form-check-label" [for]="name + '-' + c.channel">
                    {{ channelLabel(c.channel) }}{{ c.maskedContact ? ' — ' + c.maskedContact : '' }}
                    @if (!c.allowed) {
                      <span class="d-block form-text m-0">Indisponível: {{ reasons(c) }}{{ c.nextAllowedAt ? '. Liberado a partir de ' + (c.nextAllowedAt | appDate) : '' }}.</span>
                    }
                  </label>
                </div>
              } @empty {
                <p class="mb-0">Nenhum canal disponível.</p>
              }
            </div>
            @if (anyAllowed()) {
              <div class="d-flex flex-wrap gap-2">
                <button type="button" class="btn btn-outline-primary btn-sm d-inline-flex align-items-center gap-2" (click)="send()" [disabled]="sending() || !selected()">
                  @if (sending()) {
                    <span class="spinner-border spinner-border-sm" aria-hidden="true"></span>
                  } @else {
                    <app-icon name="send" />
                  }
                  {{ linkValid() ? 'Enviar um novo link' : 'Enviar o link' }}
                </button>
                @if (status()) {
                  <button type="button" class="btn btn-link btn-sm" (click)="loadStatus()">Atualizar situação</button>
                }
              </div>
            } @else {
              <p class="mb-0">Sem canal disponível agora: apresente o termo durante o atendimento.</p>
            }
          }
        }
      </div>
    </fieldset>
  `,
})
export class TermAccess implements OnInit {
  readonly proposalId = input.required<string>();
  /** Termo apresentado ao devedor (`null` enquanto ele não teve acesso ao termo atual). */
  readonly changed = output<TermAccessValue | null>();

  private readonly api = inject(ProposalsApi);
  private readonly document = inject(DOCUMENT);
  /** A pessoa tentou registrar o aceite sem o termo apresentado. */
  protected readonly missing = signal(false);
  private readonly files = inject(FileDownloadService);
  private static seq = 0;
  protected readonly name = `term-access-${++TermAccess.seq}`;

  protected readonly mode = signal<TermDelivery>('PRESENTED_BY_AGENT');
  protected readonly presentedVersion = signal<string | null>(null);
  protected readonly loadingPreview = signal(false);

  protected readonly status = signal<TermLinkStatus | null>(null);
  protected readonly channels = signal<TermLinkChannelOption[]>([]);
  protected readonly channelsLoaded = signal(false);
  protected readonly loadingChannels = signal(false);
  protected readonly channelsError = signal(false);
  protected readonly selected = signal<string | null>(null);
  protected readonly sending = signal(false);
  protected readonly sendBlocked = signal<string[]>([]);

  protected readonly linkValid = computed(() => {
    const s = this.status();
    return !!s && s.usable && s.delivered;
  });
  protected readonly anyAllowed = computed(() => this.channels().some((c) => c.allowed));

  protected readonly value = computed<TermAccessValue | null>(() => {
    if (this.mode() === 'PRESENTED_BY_AGENT') {
      const v = this.presentedVersion();
      return v ? { termVersion: v, termDelivery: 'PRESENTED_BY_AGENT' } : null;
    }
    const s = this.status();
    return s && this.linkValid() ? { termVersion: s.termVersion, termDelivery: 'READING_LINK' } : null;
  });

  constructor() {
    effect(() => this.changed.emit(this.value()));
  }

  ngOnInit(): void {
    // link já enviado nesta proposta (ex.: em outro atendimento): já começa por ele
    this.api.termLink(this.proposalId()).subscribe({
      next: (s) => {
        this.status.set(s);
        if (s && s.usable && s.delivered) {
          this.choose('READING_LINK');
        }
      },
      error: () => undefined,
    });
  }

  /** Chamado pelo diálogo quando a pessoa tenta registrar o aceite sem o termo apresentado. */
  requireTerm(): void {
    this.missing.set(true);
    this.document.getElementById(this.name + (this.mode() === 'READING_LINK' ? '-link' : '-agent'))?.focus();
  }

  /** O termo mudou ou o link deixou de valer (409 no aceite): o devedor precisa conhecer o termo atual. */
  invalidate(): void {
    this.presentedVersion.set(null);
    this.loadStatus();
  }

  protected choose(mode: TermDelivery): void {
    this.mode.set(mode);
    if (mode === 'READING_LINK' && !this.channelsLoaded()) {
      this.loadChannels();
    }
  }

  protected openPreview(): void {
    this.loadingPreview.set(true);
    this.api
      .termPreview(this.proposalId())
      .pipe(finalize(() => this.loadingPreview.set(false)))
      .subscribe({
        next: (file) => {
          this.files.saveBlob(file.blob, file.fileName);
          this.presentedVersion.set(file.termVersion || null);
        },
        error: () => undefined,
      });
  }

  protected loadChannels(): void {
    this.loadingChannels.set(true);
    this.channelsError.set(false);
    this.api
      .termLinkChannels(this.proposalId())
      .pipe(finalize(() => this.loadingChannels.set(false)))
      .subscribe({
        next: (list) => {
          this.channels.set(list);
          this.channelsLoaded.set(true);
          const current = list.find((c) => c.channel === this.selected() && c.allowed) ?? list.find((c) => c.allowed);
          this.selected.set(current?.channel ?? null);
        },
        error: () => this.channelsError.set(true),
      });
  }

  protected loadStatus(): void {
    this.api.termLink(this.proposalId()).subscribe({ next: (s) => this.status.set(s), error: () => undefined });
  }

  protected send(): void {
    const option = this.channels().find((c) => c.channel === this.selected() && c.allowed);
    if (!option || this.sending()) {
      return;
    }
    this.sending.set(true);
    this.sendBlocked.set([]);
    this.api
      .sendTermLink(this.proposalId(), option.channel, option.contactId)
      .pipe(finalize(() => this.sending.set(false)))
      .subscribe({
        next: (sent: SentTermLink) => {
          if (sent.messageStatus === 'FAILED') {
            this.sendBlocked.set(sent.blockReasons.length ? sent.blockReasons.map((r) => TERM_LINK_REASON_LABELS[r] ?? 'motivo não informado') : ['o canal recusou a mensagem']);
          }
          this.loadStatus();
        },
        error: () => undefined,
      });
  }

  protected channelLabel(channel: string): string {
    return CHANNEL_LABELS[channel] ?? channel;
  }

  protected dispatchLabel(status: string | null): string {
    return (status && TERM_LINK_DISPATCH_LABELS[status]) || 'enviado';
  }

  protected revokeLabel(reason: string): string {
    return TERM_LINK_REVOKE_LABELS[reason] ?? 'expirou';
  }

  protected reasons(c: TermLinkChannelOption): string {
    const labels = c.reasons.map((r) => TERM_LINK_REASON_LABELS[r]).filter((l): l is string => !!l);
    return labels.length ? labels.join(', ') : 'canal indisponível agora';
  }
}
