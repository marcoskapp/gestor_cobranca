import { Component, DOCUMENT, ElementRef, Injector, afterNextRender, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { rxResource, takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { DecimalPipe } from '@angular/common';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { finalize, of } from 'rxjs';
import { toApiError, userMessage } from '../../core/http/problem';
import { NotificationService } from '../../core/notification/notification.service';
import { ConfirmService } from '../../shared/components/confirm-dialog/confirm.service';
import { EmptyState } from '../../shared/components/empty-state/empty-state';
import { Icon } from '../../shared/components/icon/icon';
import { Skeleton } from '../../shared/components/skeleton/skeleton';
import { FORM_FIELD } from '../../shared/forms/field';
import { AppDatePipe } from '../../shared/pipes/date-time.pipe';
import { AppValidators } from '../../shared/validation/validators';
import { CreditorRequestsApi } from './creditor-requests.api';
import {
  CREDITOR_REPLY_ACCEPT,
  CREDITOR_REPLY_FILES,
  CREDITOR_REPLY_MAX,
  DESK_DOCUMENT_STATUS_LABELS,
  DeskConversation,
  DeskDocument,
  DeskMessage,
} from './creditor-requests.models';

const ALLOWED_NAME = /\.(pdf|png|jpe?g)$/i;
const ALLOWED_MIME = ['application/pdf', 'image/png', 'image/jpeg'];

/**
 * Mensagens do credor na ficha da contestação (fase C2): o que a pessoa do credor escreveu pelo portal, a resposta da
 * assessoria (texto e até 5 documentos, decisão 1893 revista; o credor vê a forma reduzida do nome de quem respondeu) e
 * a juntada de um documento do credor como evidência, com confirmação. Carrega à parte da ficha (uma falha
 * aqui não derruba a página). O texto do credor é exibido só por interpolação, com as quebras de linha preservadas —
 * nada de HTML, links automáticos ou markdown. Responder e juntar seguem quem trabalha a contestação (`workable`).
 * A âncora `#mensagens-do-credor` (fila "Mensagens dos credores" e pendência) rola e foca o título uma vez por link.
 */
const ANCHOR = 'mensagens-do-credor';

@Component({
  selector: 'app-dispute-creditor-messages',
  imports: [DecimalPipe, ReactiveFormsModule, AppDatePipe, EmptyState, Icon, Skeleton, ...FORM_FIELD],
  template: `
    <section class="app-card" aria-labelledby="mensagens-do-credor" data-tour="dispute-creditor-messages">
      <h2 class="app-card__title" id="mensagens-do-credor" tabindex="-1">Mensagens do credor</h2>
      @if (problem(); as p) {
        <div class="alert alert-warning d-flex align-items-start gap-2" role="alert">
          <app-icon name="exclamation-triangle" /><span>{{ p }}</span>
        </div>
      }
      @if (conversation.isLoading() && !current()) {
        <app-skeleton variant="lines" />
      } @else if (conversation.error() && !current()) {
        <app-empty-state tone="error" icon="exclamation-circle" title="Não foi possível carregar as mensagens do credor."
                         message="O restante da contestação continua disponível. Tente de novo em instantes.">
          <button class="btn btn-outline-secondary" type="button" (click)="conversation.reload()">Tentar novamente</button>
        </app-empty-state>
      } @else if (current(); as c) {
        @if (c.awaitingAgency) {
          <p class="app-subline" [class.dcm-late]="c.overdue">
            <app-icon name="hourglass-split" /> Aguardando a assessoria
            @if (c.awaitingAgencySince) {
              desde {{ c.awaitingAgencySince | appDate }}
            }
            @if (c.agencyDueOn) {
              · responder até {{ c.agencyDueOn | appDate: 'date' }}{{ c.overdue ? ' (vencido)' : '' }}
            }
          </p>
        }
        <ol class="list-unstyled mb-0" aria-label="Conversa com o credor">
          @for (m of c.messages; track m.id) {
            <li class="dcm-item" [class.dcm-item--agency]="m.authorType !== 'CREDITOR'">
              @if (m.kind === 'FORMAL_REQUEST_SENT') {
                <p class="app-subline mb-0"><app-icon name="send" /> {{ m.sentAt | appDate }} · Pedido formal enviado ao credor
                  (veja em <button class="btn btn-link p-0 align-baseline" type="button" (click)="goTo('dp-creditor')">Canal com o credor</button>).</p>
              } @else {
                <p class="app-subline mb-1"><strong>{{ author(m) }}</strong> · {{ m.sentAt | appDate }}</p>
                @if (m.text !== null) {
                  <p class="dcm-text mb-1">{{ m.text }}</p>
                } @else {
                  <p class="app-muted mb-1">Texto removido: o prazo de guarda das mensagens venceu.</p>
                }
                @for (f of m.documents; track f.id) {
                  <div class="dcm-file">
                    <span class="text-break">
                      <app-icon name="file-earmark-text" /> {{ fileLabel(f) }}
                      @if (f.evidenceId && f.status === 'REMOVED') {
                        <span class="app-muted">· Juntado como evidência
                          (<button class="btn btn-link p-0 align-baseline" type="button" (click)="goTo('evidencia-' + f.evidenceId)">ver nas evidências</button>)</span>
                      } @else {
                        <span class="app-muted">· {{ f.size / 1048576 | number: '1.1-1' }} MB · {{ f.fromAgency ? agencyStatusText(f) : statusText(f) }}</span>
                        @if (f.evidenceId) {
                          <span class="badge rounded-pill bg-success-subtle text-success-emphasis">juntado como evidência</span>
                        }
                      }
                    </span>
                    @if (f.status === 'AVAILABLE' && c.requestId) {
                      <span class="d-flex gap-2">
                        <button class="btn btn-sm btn-outline-secondary" type="button" (click)="download(c.requestId, f)"
                                [disabled]="downloading() === f.id" [attr.aria-label]="'Baixar ' + fileLabel(f) + ' (acesso registrado)'">
                          <app-icon name="download" /> Baixar
                        </button>
                        @if (!f.evidenceId && !f.fromAgency && workable() && c.open) {
                          <button class="btn btn-sm btn-outline-primary" type="button" (click)="attach(c.requestId, f)" [disabled]="busy()">
                            <app-icon name="paperclip" /> Juntar como evidência
                          </button>
                        }
                      </span>
                    }
                  </div>
                }
              }
            </li>
          } @empty {
            <li class="app-muted">O credor ainda não escreveu pelo portal nesta contestação. Para pedir documentos ou a posição dele, use "Solicitar ao credor"
              (em <button class="btn btn-link p-0 align-baseline" type="button" (click)="goTo('dp-creditor')">Canal com o credor</button>).</li>
          }
        </ol>

        @if (c.requestId && c.open && workable()) {
          <form class="mt-3" [formGroup]="form" (ngSubmit)="reply(c.requestId)" novalidate>
            <div class="alert alert-warning d-flex align-items-start gap-2" role="note">
              <app-icon name="exclamation-triangle" />
              <span>O credor vê esta resposta no portal, com o seu primeiro nome e a inicial do sobrenome, e pode baixar os documentos. Não copie o relato do devedor nem anexe documento de saúde, de outro devedor ou com dados além do necessário. Para pedir documentos com prazo, use "Solicitar ao credor".</span>
            </div>
            <app-field label="Resposta ao credor" [hintEnd]="(form.controls.text.value.length | number) + ' / ' + (max | number)"
                       error="Escreva a resposta.">
              <textarea appInput formControlName="text" rows="3" [maxlength]="max" required></textarea>
            </app-field>
            <input #file type="file" multiple [accept]="accept" (change)="pick(file.files); file.value = ''" hidden
                   aria-label="Escolher documentos para o credor" />
            <div class="d-flex flex-wrap align-items-center gap-2 mt-2">
              <button #attachBtn type="button" class="btn btn-outline-primary" (click)="file.click()" [disabled]="files().length >= fileLimits.files"
                      aria-describedby="dcm-files-hint">
                <app-icon name="paperclip" /> Anexar documentos
              </button>
              <span class="form-text m-0" id="dcm-files-hint">{{ files().length >= fileLimits.files
                ? 'Limite de ' + fileLimits.files + ' documentos atingido: remova um para trocar.'
                : 'Até ' + fileLimits.files + ' arquivos PDF, PNG ou JPEG, de até 10 MB cada.' }}</span>
              <span class="visually-hidden" aria-live="polite">{{ fileStatus() }}</span>
            </div>
            @if (files().length) {
              <ul class="list-unstyled mt-2 mb-0" aria-label="Documentos anexados à resposta">
                @for (f of files(); track f; let i = $index) {
                  <li class="d-flex align-items-center gap-2">
                    <app-icon name="file-earmark-text" /><span class="text-break">{{ f.name }}</span>
                    <span class="app-muted">{{ f.size / 1048576 | number: '1.1-1' }} MB</span>
                    <button type="button" class="btn btn-link btn-sm" (click)="remove(i, attachBtn)" [attr.aria-label]="'Remover ' + f.name">Remover</button>
                  </li>
                }
              </ul>
            }
            <div aria-live="polite">
              @if (fileError()) {
                <div class="alert alert-warning mt-2 mb-0">{{ fileError() }}</div>
              }
            </div>
            <div class="d-flex justify-content-end mt-2">
              <button class="btn btn-primary" type="submit" [disabled]="busy()"><app-icon name="send" /> Responder</button>
            </div>
          </form>
        } @else if (c.requestId && !c.open) {
          <p class="app-muted mt-3 mb-0">A contestação foi encerrada: a conversa fica só para leitura.</p>
        }
      }
    </section>
  `,
  styles: `
    .dcm-item {
      padding: var(--app-space-2) 0;
    }
    .dcm-item + .dcm-item {
      border-top: var(--bs-border-width) solid var(--app-border);
    }
    .dcm-item--agency {
      padding-left: var(--app-space-3);
      border-left: 3px solid var(--app-border);
    }
    .dcm-text {
      white-space: pre-wrap;
      overflow-wrap: anywhere;
    }
    .dcm-file {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: var(--app-space-2);
      padding: var(--app-space-1) 0;
    }
    .dcm-late {
      font-weight: var(--app-weight-semibold);
      color: var(--app-danger-fg);
    }
  `,
})
export class DisputeCreditorMessages {
  readonly disputeId = input.required<string>();
  /** Quem trabalha a contestação agora (o responsável ou quem gerencia). */
  readonly workable = input(false);
  /** Documento juntado como evidência: a ficha recarrega a lista de evidências. */
  readonly changed = output<void>();

  private readonly api = inject(CreditorRequestsApi);
  private readonly confirm = inject(ConfirmService);
  private readonly notifications = inject(NotificationService);
  private readonly document = inject(DOCUMENT);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  /** Fora de uma rota (testes do bloco) não há fragmento. */
  private readonly fragment = toSignal(inject(ActivatedRoute, { optional: true })?.fragment ?? of(null), { initialValue: null });
  private scrolled = false;
  protected readonly max = CREDITOR_REPLY_MAX;
  protected readonly fileLimits = CREDITOR_REPLY_FILES;
  protected readonly accept = CREDITOR_REPLY_ACCEPT;
  protected readonly files = signal<File[]>([]);
  protected readonly fileError = signal<string | null>(null);
  /** Aviso ao leitor de tela quando a lista de anexos muda. */
  protected readonly fileStatus = signal('');
  /**
   * A mesma chave em todas as tentativas do mesmo envio; nova depois de enviado, em qualquer recusa 409 e sempre que o
   * texto ou os arquivos mudam (outro conteúdo é outro envio).
   */
  private idempotencyKey = globalThis.crypto.randomUUID();
  private keyText = '';
  protected readonly conversation = rxResource({ params: () => this.disputeId(), stream: ({ params }) => this.api.ofDispute(params) });
  private readonly updated = signal<DeskConversation | null>(null);
  protected readonly current = computed(() => {
    const u = this.updated();
    return u && u.disputeId === this.disputeId() ? u : (this.conversation.value() ?? null);
  });
  protected readonly busy = signal(false);
  protected readonly downloading = signal<string | null>(null);
  /** Recusa de resposta ou juntada (ex.: a contestação foi encerrada enquanto a página estava aberta). */
  protected readonly problem = signal<string | null>(null);
  protected readonly form = inject(FormBuilder).nonNullable.group({
    text: ['', [AppValidators.notBlank, Validators.maxLength(CREDITOR_REPLY_MAX)]],
  });

  constructor() {
    this.form.controls.text.valueChanges.pipe(takeUntilDestroyed()).subscribe((text) => {
      if (text !== this.keyText) {
        this.keyText = text;
        this.renewKey();
      }
    });
    effect(() => {
      if (this.fragment() === ANCHOR && this.current() && !this.scrolled) {
        this.scrolled = true; // uma vez por link: recarregar a conversa não puxa a página de volta
        untracked(() => afterNextRender(() => {
          const heading = this.host.nativeElement.querySelector<HTMLElement>(`#${ANCHOR}`);
          heading?.scrollIntoView?.({ block: 'start' });
          heading?.focus({ preventScroll: true });
        }, { injector: this.injector }));
      }
    });
  }

  /** Leva a outra seção da ficha (canal com o credor, evidência juntada) e põe o foco nela. */
  protected goTo(id: string): void {
    const target = this.document.getElementById(id);
    if (!target) {
      return;
    }
    if (!target.hasAttribute('tabindex')) {
      target.setAttribute('tabindex', '-1');
    }
    target.scrollIntoView?.({ block: 'start' });
    target.focus({ preventScroll: true });
  }

  protected author(m: DeskMessage): string {
    if (m.authorType === 'CREDITOR') {
      return 'Pessoa do credor (portal)';
    }
    return m.authorName ? `${m.authorName} (assessoria)` : 'Assessoria';
  }

  /** Nome mostrado: sem o nome original (esquecido na anonimização do devedor), "Documento". */
  protected fileLabel(f: DeskDocument): string {
    if (f.fileName) {
      return f.fileName;
    }
    return 'Documento';
  }

  protected pick(list: FileList | null): void {
    const current = this.files();
    const all = Array.from(list ?? []);
    const picked = all.filter((f) => !current.some((c) => c.name === f.name && c.size === f.size));
    const repeated = all.filter((f) => !picked.includes(f));
    const invalid = picked.filter((f) => f.size === 0 || (!ALLOWED_NAME.test(f.name) && !ALLOWED_MIME.includes(f.type)));
    const valid = picked.filter((f) => !invalid.includes(f));
    const tooLarge = valid.filter((f) => f.size > CREDITOR_REPLY_FILES.fileBytes);
    const accepted = valid.filter((f) => f.size <= CREDITOR_REPLY_FILES.fileBytes);
    const room = CREDITOR_REPLY_FILES.files - current.length;
    this.files.update((c) => [...c, ...accepted.slice(0, room)]);
    if (accepted.length) {
      this.renewKey();
    }
    this.fileStatus.set(`${this.files().length} de ${CREDITOR_REPLY_FILES.files} documentos anexados.`);
    const messages: string[] = [];
    if (repeated.length) {
      messages.push(`${repeated.map((f) => f.name).join(', ')}: já anexado.`);
    }
    if (invalid.length) {
      messages.push(`${invalid.map((f) => f.name).join(', ')}: só PDF, PNG ou JPEG com conteúdo, não anexado.`);
    }
    if (tooLarge.length) {
      messages.push(`${tooLarge.map((f) => f.name).join(', ')}: maior que 10 MB, não anexado.`);
    }
    if (accepted.length > room) {
      messages.push(`No máximo ${CREDITOR_REPLY_FILES.files} documentos por resposta.`);
    }
    this.fileError.set(messages.length ? messages.join(' ') : null);
  }

  /** Remove o anexo, avisa o leitor de tela e devolve o foco ao "Anexar documentos" (o botão some com o item). */
  protected remove(index: number, fallback: HTMLElement): void {
    const name = this.files()[index]?.name ?? 'Documento';
    this.files.update((c) => c.filter((_, i) => i !== index));
    this.fileError.set(null);
    this.renewKey();
    this.fileStatus.set(`${name} removido. ${this.files().length} de ${CREDITOR_REPLY_FILES.files} documentos anexados.`);
    setTimeout(() => fallback.focus());
  }

  private renewKey(): void {
    this.idempotencyKey = globalThis.crypto.randomUUID();
  }

  /** Situação do documento enviado pela assessoria, do ponto de vista do credor (com o próximo passo na recusa). */
  protected agencyStatusText(f: DeskDocument): string {
    switch (f.status) {
      case 'PENDING_SCAN': return 'enviado ao credor, em verificação de segurança (o credor baixa depois)';
      case 'AVAILABLE': return f.verdict === 'NOT_SCANNED' ? 'disponível ao credor, sem verificação de vírus' : 'disponível ao credor';
      case 'REJECTED': return 'recusado pela verificação de segurança: não chegou ao credor. Se ainda for preciso, envie outro arquivo';
      case 'FAILED': return 'não liberado ao credor. Envie o arquivo de novo';
      default: return DESK_DOCUMENT_STATUS_LABELS.REMOVED;
    }
  }

  protected statusText(f: DeskDocument): string {
    if (f.status === 'AVAILABLE' && f.verdict === 'NOT_SCANNED') {
      return 'disponível sem verificação de vírus';
    }
    return DESK_DOCUMENT_STATUS_LABELS[f.status];
  }

  protected download(requestId: string, f: DeskDocument): void {
    if (this.downloading()) {
      return;
    }
    this.downloading.set(f.id);
    this.api
      .download(requestId, f)
      .pipe(finalize(() => this.downloading.set(null)))
      // o documento pode ter saído do ar (anonimização, juntada): a conversa recarrega com a situação atual
      .subscribe({ error: () => this.reload() });
  }

  protected reply(requestId: string): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    if (this.busy()) {
      return;
    }
    const files = this.files();
    if (!files.length) {
      this.send(requestId, files);
      return;
    }
    // documento vai para fora da assessoria: confirmação com o que será enviado (envio por engano, SEG-20261211-05)
    this.confirm
      .confirm({
        title: 'Enviar documentos ao credor',
        message: `${files.length === 1 ? 'O documento será enviado' : `Os ${files.length} documentos serão enviados`} ao credor desta contestação, que poderá baixá-${files.length === 1 ? 'lo' : 'los'} depois da verificação de segurança. Confira se não há dados de outro devedor ou além do necessário.`,
        confirmLabel: 'Enviar',
        details: files.map((f, i) => ({ label: `Documento ${i + 1}`,
          value: `${f.name} (${(f.size / 1048576).toLocaleString('pt-BR', { minimumFractionDigits: 1, maximumFractionDigits: 1 })} MB)` })),
      })
      .subscribe(() => this.send(requestId, files));
  }

  private send(requestId: string, files: File[]): void {
    this.busy.set(true);
    this.api
      .reply(requestId, this.form.getRawValue().text.trim(), files, this.idempotencyKey)
      .pipe(finalize(() => this.busy.set(false)))
      .subscribe({
        next: (conversation) => {
          this.problem.set(null);
          this.updated.set(conversation);
          this.keyText = '';
          this.form.reset({ text: '' }, { emitEvent: false });
          this.files.set([]);
          this.fileError.set(null);
          this.renewKey();
          this.notifications.success(files.length
            ? 'Resposta enviada. Os documentos passam pela verificação de segurança antes de chegar ao credor.'
            : 'Resposta enviada ao credor.');
        },
        // o texto digitado e os arquivos ficam no formulário
        error: (err: unknown) => {
          if (toApiError(err).status === 409) {
            this.renewKey();
          }
          this.refused(err, 'A resposta não foi enviada');
        },
      });
  }

  protected attach(requestId: string, f: DeskDocument): void {
    this.confirm
      .confirm({
        title: 'Juntar como evidência',
        message: 'O documento enviado pelo credor passa a fazer parte das evidências da contestação (com o mesmo código de integridade). A juntada não pode ser desfeita.',
        confirmLabel: 'Juntar',
        details: [{ label: 'Documento', value: this.fileLabel(f) }],
      })
      .subscribe(() => {
        this.busy.set(true);
        this.api
          .attach(requestId, f.id)
          .pipe(finalize(() => this.busy.set(false)))
          .subscribe({
            next: (conversation) => {
              this.problem.set(null);
              this.updated.set(conversation);
              this.notifications.success('Documento juntado como evidência.');
              this.changed.emit();
            },
            error: (err: unknown) => this.refused(err, 'O documento não foi juntado'),
          });
      });
  }

  /** Recusa do servidor: mostra o motivo no bloco e, em conflito (409), recarrega a conversa com a situação atual. */
  private refused(err: unknown, what: string): void {
    const error = toApiError(err);
    if (error.code === 'creditor_request.debtor_anonymized' || error.code === 'creditor_request.closed') {
      this.problem.set(`${what}. ${error.detail ?? 'A conversa ficou só para leitura.'}`);
      this.reload();
      return;
    }
    if (error.status === 409) {
      this.problem.set(`${what}: a conversa mudou enquanto a página estava aberta (${error.detail ?? 'situação atualizada'}). Confira abaixo.`);
      this.reload();
      return;
    }
    this.problem.set(`${what}. ${userMessage(error)}`);
  }

  private reload(): void {
    this.updated.set(null);
    this.conversation.reload();
  }
}
