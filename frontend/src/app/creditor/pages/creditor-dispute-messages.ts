import { Component, computed, inject, input, signal } from '@angular/core';
import { rxResource, takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { DecimalPipe } from '@angular/common';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { finalize } from 'rxjs';
import { ApiError, toApiError, userMessage } from '../../core/http/problem';
import { EmptyState } from '../../shared/components/empty-state/empty-state';
import { Icon } from '../../shared/components/icon/icon';
import { Skeleton } from '../../shared/components/skeleton/skeleton';
import { FORM_FIELD } from '../../shared/forms/field';
import { AppDatePipe } from '../../shared/pipes/date-time.pipe';
import { AppValidators } from '../../shared/validation/validators';
import { CreditorDisputesApi } from '../data/creditor-disputes.api';
import { CreditorSession } from '../data/creditor-session';
import {
  CreditorDisputeMessage,
  CreditorDisputeMessages,
  CreditorMessageAuthor,
  CreditorMessageDocument,
  CreditorPermission,
} from '../data/creditor.models';

/** Limites da mensagem (os mesmos do servidor; decisão 1885). */
export const DISPUTE_MESSAGE_LIMITS = { files: 5, fileBytes: 10 * 1024 * 1024, text: 4000 } as const;
const ACCEPT = '.pdf,.png,.jpg,.jpeg,application/pdf,image/png,image/jpeg';
const ALLOWED_NAME = /\.(pdf|png|jpe?g)$/i;
const ALLOWED_MIME = ['application/pdf', 'image/png', 'image/jpeg'];

export const CREDITOR_MESSAGE_AUTHORS: Record<CreditorMessageAuthor, string> = {
  YOU: 'Você',
  TEAM: 'Seu time',
  AGENCY: 'Assessoria',
};

/** Texto da recusa do envio pelo `code` estável do servidor (o teto diário pode ser da contestação ou do credor). */
export function sendMessage(error: ApiError): string {
  switch (error.code) {
    case 'creditor_request.daily_limit':
      return 'O limite diário de mensagens ou documentos foi atingido. Tente de novo amanhã ou fale com a assessoria por outro canal.';
    case 'creditor_request.busy':
      return 'Muitos envios ao mesmo tempo. Aguarde alguns segundos e tente de novo.';
    case 'dispute.not_open':
    case 'creditor_request.closed':
      return 'A contestação foi encerrada enquanto você escrevia: a conversa ficou só para leitura.';
    case 'idempotency.key_reused':
      return 'A mensagem mudou depois de uma tentativa anterior. Confira o texto e os documentos e clique em "Enviar mensagem" de novo.';
    case 'creditor_request.debtor_anonymized':
      return 'Os dados do devedor desta contestação foram eliminados: a conversa ficou só para leitura.';
  }
  if (error.status === 429) {
    return 'Muitos envios em pouco tempo. Aguarde um minuto e tente de novo.';
  }
  if (error.status === 404) {
    return 'Esta contestação não está mais disponível. Volte à lista de contestações.';
  }
  if (error.status === 409 || error.status === 422 || error.status === 400) {
    return error.detail ?? 'Não foi possível enviar a mensagem. Confira o texto e os documentos e tente de novo.';
  }
  return userMessage(error);
}

/**
 * Mensagens da contestação com a assessoria (fase C2): a conversa, o "a assessoria responde até" e, para quem responde
 * pelo credor, o envio de texto e até 5 documentos. Carrega à parte da ficha (uma falha aqui não derruba a ficha). O
 * texto é exibido só por interpolação, com as quebras de linha preservadas (nada de HTML, links automáticos ou markdown).
 */
@Component({
  selector: 'app-creditor-dispute-messages',
  imports: [DecimalPipe, ReactiveFormsModule, AppDatePipe, EmptyState, Icon, Skeleton, ...FORM_FIELD],
  template: `
    <section class="app-card" aria-labelledby="cdm-title" data-tour="creditor-dispute-messages">
      <h2 class="app-card__title" id="cdm-title">Mensagens à assessoria</h2>
      @if (conversation.isLoading() && !current()) {
        <app-skeleton variant="lines" />
      } @else if (conversation.error() && !current()) {
        <app-empty-state tone="error" icon="exclamation-circle" title="Não foi possível carregar as mensagens."
                         message="O restante da contestação continua disponível. Tente de novo em instantes.">
          <button class="btn btn-outline-secondary" type="button" (click)="conversation.reload()">Tentar novamente</button>
        </app-empty-state>
      } @else if (current(); as c) {
        @if (c.awaitingAgency && c.agencyDueOn) {
          <p class="app-subline" [class.cdm-late]="c.agencyOverdue">
            <app-icon name="hourglass-split" /> A assessoria responde até {{ c.agencyDueOn | appDate: 'date' }}{{ c.agencyOverdue ? ' (prazo vencido)' : '' }}.
          </p>
        }
        <ol class="list-unstyled mb-0" aria-label="Conversa com a assessoria">
          @for (m of c.messages; track m.id) {
            <li class="cdm-item" [class.cdm-item--agency]="m.author === 'AGENCY'">
              @if (m.kind === 'FORMAL_REQUEST_SENT') {
                <p class="app-subline mb-0">
                  <app-icon name="envelope" /> {{ m.sentAt | appDate }} · A assessoria fez um pedido formal: veja em "Pedidos da assessoria".
                </p>
              } @else {
                <p class="app-subline mb-1"><strong>{{ authorLabel(m) }}</strong> · {{ m.sentAt | appDate }}</p>
                @if (m.text !== null) {
                  <p class="cdm-text mb-1">{{ m.text }}</p>
                } @else {
                  <p class="app-muted mb-1">Texto removido: o prazo de guarda das mensagens venceu.</p>
                }
                @if (hasLockedFiles(m)) {
                  <p class="app-muted small mb-1">Só os perfis Gestão de recuperação e Jurídico baixam os documentos da assessoria.</p>
                }
                @for (f of m.documents; track f.id) {
                  <div class="cdm-file">
                    <span class="text-break">
                      <app-icon name="file-earmark-text" /> {{ fileLabel(f) }}
                      <span class="app-muted">· {{ f.size / 1048576 | number: '1.1-1' }} MB · {{ statusText(f) }}</span>
                    </span>
                    @if (f.status === 'AVAILABLE' && f.downloadable) {
                      <button class="btn btn-sm btn-outline-secondary" type="button" (click)="download(f)"
                              [disabled]="downloading() === f.id" [attr.aria-label]="'Baixar ' + fileLabel(f)">
                        <app-icon name="download" /> Baixar
                      </button>
                    }
                  </div>
                  @if (downloadMessage(); as dm) {
                    @if (dm.id === f.id) {
                      <div class="alert mb-2" [class.alert-success]="dm.ok" [class.alert-danger]="!dm.ok" role="status">{{ dm.text }}</div>
                    }
                  }
                }
              }
            </li>
          } @empty {
            <li class="app-muted">Nenhuma mensagem ainda. {{ composer() ? 'Escreva abaixo para falar com a assessoria sobre esta contestação.' : '' }}</li>
          }
        </ol>

        @if (c.readOnly) {
          <div class="alert alert-secondary d-flex align-items-start gap-2 mt-3 mb-0" role="note">
            <app-icon name="info-circle" /><span>A contestação foi encerrada: a conversa fica só para leitura.</span>
          </div>
        } @else if (composer()) {
          <form class="mt-3" [formGroup]="form" (ngSubmit)="send()" novalidate>
            <app-field label="Nova mensagem" [hintEnd]="(form.controls.text.value.length | number) + ' / ' + (limits.text | number)"
                       hint="Vai para a assessoria, que responde aqui. Não muda a contestação nem os prazos dados ao devedor."
                       error="Escreva a mensagem.">
              <textarea appInput formControlName="text" rows="4" [maxlength]="limits.text" required></textarea>
            </app-field>
            <input #file type="file" multiple [accept]="accept" (change)="pick(file.files); file.value = ''" hidden
                   aria-label="Escolher documentos" />
            <div class="d-flex flex-wrap align-items-center gap-2 mt-2">
              <button type="button" class="btn btn-outline-primary" (click)="file.click()" [disabled]="files().length >= limits.files">
                <app-icon name="paperclip" /> Anexar documentos
              </button>
              <span class="form-text m-0">Até {{ limits.files }} arquivos PDF, PNG ou JPEG, de até 10 MB cada.</span>
            </div>
            @if (files().length) {
              <ul class="list-unstyled mt-2 mb-0">
                @for (f of files(); track f; let i = $index) {
                  <li class="d-flex align-items-center gap-2">
                    <app-icon name="file-earmark-text" /><span class="text-break">{{ f.name }}</span>
                    <span class="app-muted">{{ f.size / 1048576 | number: '1.1-1' }} MB</span>
                    <button type="button" class="btn btn-link btn-sm" (click)="remove(i)" [attr.aria-label]="'Remover ' + f.name">Remover</button>
                  </li>
                }
              </ul>
            }
            <div aria-live="polite">
              @if (fileError()) {
                <div class="alert alert-warning mt-3 mb-0">{{ fileError() }}</div>
              }
              @if (error()) {
                <div class="alert alert-danger d-flex align-items-start gap-2 mt-3 mb-0" role="alert">
                  <app-icon name="exclamation-circle" /><span>{{ error() }}</span>
                </div>
              }
              @if (sent()) {
                <div class="alert alert-success mt-3 mb-0" role="status">
                  Mensagem enviada. {{ sentWithFiles() ? 'Os documentos passam por verificação de segurança antes de chegar à assessoria.' : '' }}
                </div>
              }
            </div>
            <div class="d-flex justify-content-end mt-3">
              <button class="btn btn-primary" type="submit" [disabled]="busy()">
                <app-icon name="send" /> Enviar mensagem
              </button>
            </div>
          </form>
        } @else {
          <p class="app-muted mt-3 mb-0">Quem escreve à assessoria pelo credor são os perfis Gestão de recuperação e Jurídico.</p>
        }
      }
    </section>
  `,
  styles: `
    .cdm-item {
      padding: var(--app-space-2) 0;
    }
    .cdm-item + .cdm-item {
      border-top: var(--bs-border-width) solid var(--app-border);
    }
    .cdm-item--agency {
      padding-left: var(--app-space-3);
      border-left: 3px solid var(--app-border);
    }
    .cdm-text {
      white-space: pre-wrap;
      overflow-wrap: anywhere;
    }
    .cdm-file {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: var(--app-space-2);
      padding: var(--app-space-1) 0;
    }
    .cdm-late {
      font-weight: var(--app-weight-semibold);
      color: var(--app-danger-fg);
    }
  `,
})
export class CreditorDisputeMessagesBlock {
  readonly disputeId = input.required<string>();
  private readonly api = inject(CreditorDisputesApi);
  private readonly session = inject(CreditorSession);
  protected readonly limits = DISPUTE_MESSAGE_LIMITS;
  protected readonly accept = ACCEPT;
  protected readonly conversation = rxResource({ params: () => this.disputeId(), stream: ({ params }) => this.api.messages(params) });
  private readonly updated = signal<CreditorDisputeMessages | null>(null);
  protected readonly current = computed(() => this.updated() ?? this.conversation.value() ?? null);
  protected readonly composer = computed(() => this.session.me()?.permissions.includes(CreditorPermission.DISPUTE_RESPOND) ?? false);
  protected readonly files = signal<File[]>([]);
  protected readonly fileError = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly sent = signal(false);
  protected readonly sentWithFiles = signal(false);
  protected readonly downloading = signal<string | null>(null);
  protected readonly downloadMessage = signal<{ id: string; ok: boolean; text: string } | null>(null);
  protected readonly form = inject(FormBuilder).nonNullable.group({
    text: ['', [AppValidators.notBlank, Validators.maxLength(DISPUTE_MESSAGE_LIMITS.text)]],
  });
  /**
   * A mesma chave em todas as tentativas do mesmo envio; nova depois de enviado, em qualquer recusa 409 e sempre que o
   * texto ou os arquivos mudam (outro conteúdo é outro envio: a chave antiga seria recusada como reutilizada).
   */
  private idempotencyKey = globalThis.crypto.randomUUID();
  /** Texto a que a chave atual se refere (tentar de novo com o mesmo texto mantém a chave). */
  private keyText = '';

  constructor() {
    this.form.controls.text.valueChanges.pipe(takeUntilDestroyed()).subscribe((text) => {
      if (text !== this.keyText) {
        this.keyText = text;
        this.renewKey();
        this.sent.set(false); // "Mensagem enviada." não fica sobre um texto novo
      }
    });
  }

  private renewKey(): void {
    this.idempotencyKey = globalThis.crypto.randomUUID();
  }

  /** Autor: "Assessoria · Ana S." quando o nome de quem respondeu é conhecido (decisão 1893 revista). */
  protected authorLabel(m: CreditorDisputeMessage): string {
    const label = CREDITOR_MESSAGE_AUTHORS[m.author];
    return m.author === 'AGENCY' && m.authorName ? `${label} · ${m.authorName}` : label;
  }

  /** Sem o nome original (esquecido na anonimização do devedor ou no prazo de guarda): "Documento". */
  protected hasLockedFiles(m: CreditorDisputeMessage): boolean {
    return m.documents.some((f) => f.status === 'AVAILABLE' && !f.downloadable);
  }

  protected fileLabel(f: CreditorMessageDocument): string {
    return f.fileName ?? (f.status === 'UNAVAILABLE' ? 'Documento removido' : 'Documento');
  }

  protected statusText(f: CreditorMessageDocument): string {
    switch (f.status) {
      case 'IN_VERIFICATION':
        return 'em verificação de segurança';
      case 'AVAILABLE':
        return f.notScanned ? 'disponível (sem verificação de vírus)' : 'disponível';
      case 'REJECTED':
        return 'recusado pela verificação de segurança';
      default:
        return 'indisponível';
    }
  }

  protected pick(list: FileList | null): void {
    const current = this.files();
    const picked = Array.from(list ?? []).filter((f) => !current.some((c) => c.name === f.name && c.size === f.size));
    const invalid = picked.filter((f) => f.size === 0 || (!ALLOWED_NAME.test(f.name) && !ALLOWED_MIME.includes(f.type)));
    const valid = picked.filter((f) => !invalid.includes(f));
    const tooLarge = valid.filter((f) => f.size > DISPUTE_MESSAGE_LIMITS.fileBytes);
    const accepted = valid.filter((f) => f.size <= DISPUTE_MESSAGE_LIMITS.fileBytes);
    const room = DISPUTE_MESSAGE_LIMITS.files - current.length;
    this.files.update((c) => [...c, ...accepted.slice(0, room)]);
    if (accepted.length) {
      this.renewKey();
      this.sent.set(false);
    }
    const messages: string[] = [];
    if (invalid.length) {
      messages.push(`${invalid.map((f) => f.name).join(', ')}: só PDF, PNG ou JPEG com conteúdo, não anexado.`);
    }
    if (tooLarge.length) {
      messages.push(`${tooLarge.map((f) => f.name).join(', ')}: maior que 10 MB, não anexado.`);
    }
    if (accepted.length > room) {
      messages.push(`No máximo ${DISPUTE_MESSAGE_LIMITS.files} documentos por mensagem.`);
    }
    this.fileError.set(messages.length ? messages.join(' ') : null);
  }

  protected remove(index: number): void {
    this.files.update((c) => c.filter((_, i) => i !== index));
    this.fileError.set(null);
    this.renewKey();
  }

  protected send(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    if (this.busy()) {
      return;
    }
    const withFiles = this.files().length > 0;
    this.busy.set(true);
    this.error.set(null);
    this.sent.set(false);
    this.api
      .sendMessage(this.disputeId(), this.form.getRawValue().text.trim(), this.files(), this.idempotencyKey)
      .pipe(finalize(() => this.busy.set(false)))
      .subscribe({
        next: (conversation) => {
          this.updated.set(conversation);
          this.keyText = '';
          this.form.reset({ text: '' }, { emitEvent: false });
          this.files.set([]);
          this.fileError.set(null);
          this.renewKey();
          this.sentWithFiles.set(withFiles);
          this.sent.set(true);
        },
        error: (err: unknown) => {
          const e = toApiError(err);
          this.error.set(sendMessage(e));
          if (e.status === 409) {
            this.renewKey();
            this.updated.set(null);
            this.conversation.reload();
          }
        },
      });
  }

  protected download(f: CreditorMessageDocument): void {
    this.downloading.set(f.id);
    this.downloadMessage.set(null);
    this.api
      .downloadMessageDocument(this.disputeId(), f)
      .pipe(finalize(() => this.downloading.set(null)))
      .subscribe({
        next: ({ verified }) => this.downloadMessage.set(verified
          ? { id: f.id, ok: true, text: `${this.fileLabel(f)} baixado. O código de integridade confere.` }
          : { id: f.id, ok: false, text: 'O arquivo recebido não confere com o código de integridade e não foi salvo. Tente de novo; se continuar, avise a assessoria.' }),
        error: (err: unknown) => this.downloadMessage.set({ id: f.id, ok: false, text: toApiError(err).status === 404
          ? 'Este documento não está mais disponível. Atualize a página.'
          : 'Não foi possível baixar o documento. Tente de novo; se continuar, avise a assessoria.' }),
      });
  }
}
