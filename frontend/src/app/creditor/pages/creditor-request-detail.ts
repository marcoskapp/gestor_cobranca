import { DecimalPipe } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { rxResource, takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { finalize, map } from 'rxjs';
import { ApiError, toApiError, userMessage } from '../../core/http/problem';
import { EmptyState } from '../../shared/components/empty-state/empty-state';
import { Icon } from '../../shared/components/icon/icon';
import { Skeleton } from '../../shared/components/skeleton/skeleton';
import { StatusChip } from '../../shared/components/status-chip/status-chip';
import { FORM_FIELD } from '../../shared/forms/field';
import { AppDatePipe } from '../../shared/pipes/date-time.pipe';
import { AppValidators } from '../../shared/validation/validators';
import { injectCreditorAddress } from '../data/creditor-address';
import { CreditorRequestsApi } from '../data/creditor-requests.api';
import {
  CREDITOR_REQUEST_LIMITS,
  CREDITOR_REQUEST_LOCATION_LABELS,
  CREDITOR_REQUEST_THEME_LABELS,
  CREDITOR_SUSPENSION_REASON_LABELS,
  CreditorRequestAuthor,
  CreditorRequestDetail,
  CreditorRequestDocument,
  creditorSystemText,
} from '../data/creditor-requests.models';
import { CreditorRequestListMemory } from '../data/creditor-request-list-memory';
import { CreditorSession } from '../data/creditor-session';
import { CreditorPermission } from '../data/creditor.models';
import { pickRequestFiles, REQUEST_FILES_ACCEPT, requestFileStatus } from './creditor-request-files';

const AUTHORS: Record<CreditorRequestAuthor, string> = {
  YOU: 'Você',
  TEAM: 'Seu time',
  AGENCY: 'Assessoria',
  SYSTEM: 'Sistema',
};

/** Texto da recusa do envio pelo `code` estável do servidor. */
export function requestSendMessage(error: ApiError): string {
  switch (error.code) {
    case 'creditor_request.daily_limit':
      return 'O limite diário de mensagens ou documentos foi atingido. Tente de novo amanhã ou fale com a assessoria por outro canal.';
    case 'creditor_request.busy':
    case 'case.busy':
    case 'title.busy':
      return 'Muitos envios ao mesmo tempo. Aguarde alguns segundos e tente de novo.';
    case 'creditor_request.closed':
      return 'O pedido foi encerrado enquanto você escrevia: a conversa ficou só para leitura.';
    case 'idempotency.key_reused':
      return 'O conteúdo mudou depois de uma tentativa anterior. Confira o texto e os documentos e envie de novo.';
  }
  if (error.status === 429) {
    return 'Muitos envios em pouco tempo. Aguarde um minuto e tente de novo.';
  }
  if (error.status === 404) {
    return 'Este pedido não está mais disponível. Volte a "Meus pedidos".';
  }
  if (error.status === 409 || error.status === 422 || error.status === 400) {
    return error.detail ?? 'Não foi possível enviar. Confira o texto e os documentos e tente de novo.';
  }
  return userMessage(error);
}

/**
 * Ficha do pedido no portal do credor (Portal 3): o que foi pedido, onde vale, a situação, o prazo da assessoria e a
 * conversa (mensagens, registros do sistema e documentos). Quando a assessoria pergunta, quem pode enviar responde aqui.
 * O texto é exibido só por interpolação, com as quebras de linha preservadas.
 */
@Component({
  selector: 'app-creditor-request-detail',
  imports: [DecimalPipe, ReactiveFormsModule, RouterLink, AppDatePipe, EmptyState, Icon, Skeleton, StatusChip, ...FORM_FIELD],
  template: `
    <nav aria-label="Trilha">
      <ol class="breadcrumb">
        <li class="breadcrumb-item"><a [routerLink]="address.path('pedidos')" [queryParams]="backParams">Meus pedidos</a></li>
        <li class="breadcrumb-item active" aria-current="page">{{ current() ? 'Pedido ' + current()!.item.protocol : 'Pedido' }}</li>
      </ol>
    </nav>
    @if (detail.isLoading() && !current()) {
      <app-skeleton variant="card" />
    } @else if (detail.error() && !current()) {
      <section class="app-card">
        @if (notFound()) {
          <app-empty-state tone="error" icon="send" title="Pedido não encontrado."
                           message="Confira o link recebido ou volte à lista de pedidos.">
            <a class="btn btn-outline-secondary" [routerLink]="address.path('pedidos')" [queryParams]="backParams">Voltar a Meus pedidos</a>
          </app-empty-state>
        } @else {
          <app-empty-state tone="error" icon="exclamation-circle" title="Não foi possível abrir o pedido."
                           message="Verifique sua conexão e tente de novo. Se continuar, avise a assessoria.">
            <button class="btn btn-outline-secondary" type="button" (click)="detail.reload()">Tentar novamente</button>
          </app-empty-state>
        }
      </section>
    }
    @if (current(); as d) {
      <header class="app-page-header" data-tour="page-header">
        <div class="app-page-header__text">
          <div class="d-flex flex-wrap align-items-center gap-2">
            <h1 class="app-page-header__title">Pedido {{ d.item.protocol }}</h1>
            <app-status-chip domain="creditorRequest" [status]="d.item.situation" />
          </div>
          <p class="app-page-header__subtitle">{{ themeLabels[d.item.theme] }} · {{ where(d) }}</p>
        </div>
      </header>
      @if (justSent()) {
        <div class="alert alert-success d-flex align-items-start gap-2" role="status">
          <app-icon name="check-circle" /><span>Instrução enviada. A assessoria responde aqui, nesta conversa.</span>
        </div>
      }

      <section class="app-card" aria-labelledby="crd-resumo">
        <h2 class="app-card__title" id="crd-resumo">Resumo</h2>
        <dl class="app-definition-list">
          <dt>Assunto</dt>
          <dd>{{ themeLabels[d.item.theme] }}</dd>
          <dt>Onde vale</dt>
          <dd>
            {{ where(d) }}
            @if (d.item.titleId && !d.item.unavailable) {
              <a class="ms-2" [routerLink]="address.path('titulos', d.item.titleId)">Abrir o título</a>
              @if (canSeeDebtor()) {
                <a class="ms-2" [routerLink]="address.path('titulos', d.item.titleId, 'devedor')">Ver tudo deste devedor</a>
              }
            }
          </dd>
          @if (d.reasonCode) {
            <dt>Motivo</dt>
            <dd>{{ reasonLabels[d.reasonCode] }}</dd>
          }
          <dt>Enviado em</dt>
          <dd>{{ d.item.openedAt | appDate }}{{ d.item.sentByYou ? '' : ' (pelo seu time)' }}</dd>
          @if (d.item.agencyRespondsBy && (d.item.situation === 'RECEIVED' || d.item.situation === 'IN_ANALYSIS')) {
            <dt>A assessoria responde até</dt>
            <dd>{{ d.item.agencyRespondsBy | appDate: 'date' }}</dd>
          }
        </dl>
        @if (d.item.effect === 'IMMEDIATE') {
          <p class="alert mb-0 mt-3" [class.alert-info]="!d.resumed" [class.alert-secondary]="d.resumed" role="note">
            {{ d.resumed
              ? 'A assessoria retomou a cobrança suspensa por este pedido. O motivo está na conversa abaixo.'
              : 'A suspensão valeu na hora. A assessoria foi avisada e confirma a leitura aqui.' }}
          </p>
        }
        @if (d.item.theme === 'DEBTOR_SITUATION') {
          <p class="app-muted small mb-0 mt-3">Este pedido vai só para a equipe de conformidade da assessoria.</p>
        }
      </section>

      <section class="app-card" aria-labelledby="crd-conversa" data-tour="creditor-request-conversation">
        <h2 class="app-card__title" id="crd-conversa">Conversa com a assessoria</h2>
        @if (d.item.awaitingYou) {
          <p class="alert alert-warning d-flex align-items-start gap-2" role="note">
            <app-icon name="exclamation-circle" />
            <span>A assessoria fez uma pergunta{{ d.item.youRespondBy ? ' e aguarda a sua resposta até ' + (d.item.youRespondBy | appDate: 'date') : '' }}.</span>
          </p>
        }
        <ol class="list-unstyled mb-0" aria-label="Mensagens do pedido">
          @for (m of d.messages; track m.id) {
            <li class="crd-item" [class.crd-item--agency]="m.author === 'AGENCY'">
              @if (m.author === 'SYSTEM') {
                <p class="app-subline mb-0"><app-icon name="info-circle" /> {{ m.sentAt | appDate }} · {{ systemText(m.systemCode) }}</p>
              } @else {
                <p class="app-subline mb-1"><strong>{{ authors[m.author] }}</strong> · {{ m.sentAt | appDate }}</p>
                @if (m.text !== null) {
                  <p class="crd-text mb-1">{{ m.text }}</p>
                } @else {
                  <p class="app-muted mb-1">Texto removido (prazo de guarda vencido ou dados do devedor eliminados).</p>
                }
                @for (f of m.documents; track f.id) {
                  <div class="crd-file">
                    <span class="text-break">
                      <app-icon name="file-earmark-text" /> {{ f.fileName ?? 'Documento removido' }}
                      <span class="app-muted">· {{ f.size / 1048576 | number: '1.1-1' }} MB · {{ fileStatus(f) }}</span>
                    </span>
                    @if (f.status === 'AVAILABLE') {
                      <button class="btn btn-sm btn-outline-secondary" type="button" (click)="download(d, f)"
                              [disabled]="downloading() === f.id" [attr.aria-label]="'Baixar ' + (f.fileName ?? 'documento')">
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
            <li class="app-muted">Nenhuma mensagem ainda.</li>
          }
        </ol>

        @if (d.canReply && canSend()) {
          <form class="mt-3" [formGroup]="form" (ngSubmit)="send(d)" novalidate>
            <app-field label="Nova mensagem" [hintEnd]="(form.controls.text.value.length | number) + ' / ' + (limits.text | number)"
                       hint="Vai para a assessoria, que responde aqui." error="Escreva a mensagem.">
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
                <div class="alert alert-success mt-3 mb-0" role="status">Mensagem enviada.</div>
              }
            </div>
            <div class="d-flex justify-content-end mt-3">
              <button class="btn btn-primary" type="submit" [disabled]="busy()"><app-icon name="send" /> Enviar mensagem</button>
            </div>
          </form>
        } @else if (d.item.situation === 'DONE' || d.item.situation === 'DECLINED' || d.item.situation === 'CLOSED') {
          <p class="app-muted mt-3 mb-0">O pedido foi finalizado: a conversa fica só para leitura. Para outro assunto, envie uma nova instrução.</p>
        }
      </section>
    }
  `,
  styles: `
    .crd-item {
      padding: var(--app-space-2) 0;
    }
    .crd-item + .crd-item {
      border-top: var(--bs-border-width) solid var(--app-border);
    }
    .crd-item--agency {
      padding-left: var(--app-space-3);
      border-left: 3px solid var(--app-border);
    }
    .crd-text {
      white-space: pre-wrap;
      overflow-wrap: anywhere;
    }
    .crd-file {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: var(--app-space-2);
      padding: var(--app-space-1) 0;
    }
  `,
})
export class CreditorRequestDetailPage {
  private readonly api = inject(CreditorRequestsApi);
  private readonly route = inject(ActivatedRoute);
  private readonly session = inject(CreditorSession);
  protected readonly address = injectCreditorAddress(this.route);
  /** Volta à lista na mesma aba, filtro e página (memória da aba do navegador). */
  protected readonly backParams = inject(CreditorRequestListMemory).backParams();
  /** Recém-criado pela "Nova instrução" (estado da navegação `sent`): confirma o envio e diz onde vem a resposta. */
  protected readonly justSent = signal(
    !!(inject(Router).currentNavigation()?.extras.state?.['sent'] ?? globalThis.history?.state?.['sent']));
  protected readonly themeLabels = CREDITOR_REQUEST_THEME_LABELS;
  protected readonly reasonLabels = CREDITOR_SUSPENSION_REASON_LABELS;
  protected readonly authors = AUTHORS;
  protected readonly limits = CREDITOR_REQUEST_LIMITS;
  protected readonly accept = REQUEST_FILES_ACCEPT;
  protected readonly systemText = creditorSystemText;
  protected readonly fileStatus = requestFileStatus;
  private readonly id = toSignal(this.route.paramMap.pipe(map((p) => p.get('requestId') ?? '')), { initialValue: '' });
  protected readonly detail = rxResource({ params: () => this.id() || undefined, stream: ({ params }) => this.api.get(params) });
  private readonly updated = signal<CreditorRequestDetail | null>(null);
  protected readonly current = computed(() => {
    const u = this.updated();
    return u && u.item.id === this.id() ? u : (this.detail.value() ?? null);
  });
  protected readonly notFound = computed(() => toApiError(this.detail.error()).status === 404);
  protected readonly canSend = computed(() => this.session.me()?.permissions.includes(CreditorPermission.REQUEST_SEND) ?? false);
  /** Ficha "Devedor" (ADR 0020), pelo título do pedido: só com a permissão. */
  protected readonly canSeeDebtor = computed(() => this.session.me()?.permissions.includes(CreditorPermission.DEBTOR_ANALYSIS_VIEW) ?? false);
  protected readonly files = signal<File[]>([]);
  protected readonly fileError = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly sent = signal(false);
  protected readonly downloading = signal<string | null>(null);
  protected readonly downloadMessage = signal<{ id: string; ok: boolean; text: string } | null>(null);
  protected readonly form = inject(FormBuilder).nonNullable.group({
    text: ['', [AppValidators.notBlank, Validators.maxLength(CREDITOR_REQUEST_LIMITS.text)]],
  });
  /** A mesma chave em todas as tentativas do mesmo envio; nova quando o texto ou os arquivos mudam. */
  private idempotencyKey = globalThis.crypto.randomUUID();

  constructor() {
    this.form.controls.text.valueChanges.pipe(takeUntilDestroyed()).subscribe(() => {
      this.idempotencyKey = globalThis.crypto.randomUUID();
      this.sent.set(false);
    });
  }

  protected where(d: CreditorRequestDetail): string {
    const i = d.item;
    if (i.location === 'TITLE' || i.location === 'CASE') {
      const title = i.unavailable || !i.reference ? 'título indisponível' : `título ${i.reference}`;
      return i.location === 'TITLE' ? `No ${title}` : `Devedor do ${title}, nesta carteira`;
    }
    return CREDITOR_REQUEST_LOCATION_LABELS[i.location];
  }

  protected pick(list: FileList | null): void {
    const result = pickRequestFiles(this.files(), list);
    this.files.set(result.files);
    this.fileError.set(result.error);
    if (result.changed) {
      this.idempotencyKey = globalThis.crypto.randomUUID();
    }
  }

  protected remove(index: number): void {
    this.files.update((c) => c.filter((_, i) => i !== index));
    this.fileError.set(null);
    this.idempotencyKey = globalThis.crypto.randomUUID();
  }

  protected send(d: CreditorRequestDetail): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    if (this.busy()) {
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    this.api
      .reply(d.item.id, this.form.getRawValue().text.trim(), this.files(), this.idempotencyKey)
      .pipe(finalize(() => this.busy.set(false)))
      .subscribe({
        next: (detail) => {
          this.updated.set(detail);
          this.form.reset({ text: '' }, { emitEvent: false });
          this.files.set([]);
          this.idempotencyKey = globalThis.crypto.randomUUID();
          this.sent.set(true);
        },
        error: (err: unknown) => {
          const e = toApiError(err);
          this.error.set(requestSendMessage(e));
          if (e.status === 409) {
            this.idempotencyKey = globalThis.crypto.randomUUID();
            this.updated.set(null);
            this.detail.reload();
          }
        },
      });
  }

  protected download(d: CreditorRequestDetail, f: CreditorRequestDocument): void {
    this.downloading.set(f.id);
    this.downloadMessage.set(null);
    this.api
      .download(d.item.id, f)
      .pipe(finalize(() => this.downloading.set(null)))
      .subscribe({
        next: ({ verified }) => this.downloadMessage.set(verified
          ? { id: f.id, ok: true, text: `${f.fileName ?? 'Documento'} baixado. O código de integridade confere.` }
          : { id: f.id, ok: false, text: 'O arquivo recebido não confere com o código de integridade e não foi salvo. Tente de novo; se continuar, avise a assessoria.' }),
        error: () => this.downloadMessage.set({ id: f.id, ok: false,
          text: 'Não foi possível baixar o documento. Tente de novo; se continuar, avise a assessoria.' }),
      });
  }
}
