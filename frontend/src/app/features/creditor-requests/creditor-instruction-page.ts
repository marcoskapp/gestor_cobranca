import { Component, computed, inject, signal } from '@angular/core';
import { rxResource, toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { Observable, finalize, map } from 'rxjs';
import { recordLabel } from '../../core/layout/breadcrumbs/breadcrumbs';
import { NavigationHistory } from '../../core/layout/breadcrumbs/navigation-history';
import { NotificationService } from '../../core/notification/notification.service';
import { ConfirmService } from '../../shared/components/confirm-dialog/confirm.service';
import { Permission } from '../../core/auth/permission';
import { toApiError, userMessage } from '../../core/http/problem';
import { ConfigLink } from '../../shared/components/config-link/config-link';
import { EmptyState } from '../../shared/components/empty-state/empty-state';
import { Icon } from '../../shared/components/icon/icon';
import { Skeleton } from '../../shared/components/skeleton/skeleton';
import { StatusChip } from '../../shared/components/status-chip/status-chip';
import { nameMap } from '../../shared/data/name-map';
import { FORM_FIELD } from '../../shared/forms/field';
import { AppDatePipe } from '../../shared/pipes/date-time.pipe';
import { AppValidators } from '../../shared/validation/validators';
import { CreditorNames } from '../organization/data/organization.lookups';
import { CreditorInstructionsApi } from './creditor-instructions.api';
import {
  INSTRUCTION_EFFECT_LABELS,
  INSTRUCTION_LOCATION_LABELS,
  INSTRUCTION_REASON_LABELS,
  INSTRUCTION_THEME_LABELS,
  InstructionAction,
  InstructionTheme,
  InstructionView,
  RECLASSIFY_THEMES,
  instructionSystemText,
} from './creditor-instructions.models';
import { DESK_DOCUMENT_STATUS_LABELS, DeskDocument } from './creditor-requests.models';

const TEXT_MAX = 4000;

/**
 * Ficha do pedido do credor na assessoria (Portal 3): o que o credor pediu, onde vale, o prazo, a conversa (com os
 * registros do sistema e os documentos já verificados) e só as ações que o servidor libera para a pessoa (assumir,
 * "Ciente", concluir, recusar, responder, reclassificar). A retomada da cobrança suspensa pelo credor é feita na ficha
 * do título ou do caso (atalho), com o motivo da retomada — o credor vê no pedido. A abertura fica registrada.
 */
@Component({
  selector: 'app-creditor-instruction-page',
  imports: [ReactiveFormsModule, RouterLink, AppDatePipe, ConfigLink, EmptyState, Icon, Skeleton, StatusChip, ...FORM_FIELD],
  template: `
    @if (detail.isLoading() && !current()) {
      <app-skeleton variant="card" />
    } @else if (detail.error() && !current()) {
      <section class="app-card">
        <app-empty-state tone="error" icon="exclamation-circle"
                         [title]="notFound() ? 'Pedido não encontrado.' : 'Não foi possível abrir o pedido.'"
                         [message]="notFound() ? 'Ele pode ser de um tema que você não trata. Volte à central.' : 'Verifique a conexão e tente de novo.'">
          @if (notFound()) {
            <a class="btn btn-outline-secondary" [routerLink]="history.linkTo('/pedidos-dos-credores')">Voltar à central</a>
          } @else {
            <button class="btn btn-outline-secondary" type="button" (click)="detail.reload()">Tentar novamente</button>
          }
        </app-empty-state>
      </section>
    }
    @if (current(); as v) {
      <header class="app-page-header" data-tour="page-header">
        <div class="app-page-header__text">
          <div class="d-flex flex-wrap align-items-center gap-2">
            <h1 class="app-page-header__title">Pedido {{ v.row.protocol }}</h1>
            <app-status-chip domain="creditorInstruction" [status]="v.row.situation" />
            @if (v.row.toAcknowledge) {
              <span class="badge rounded-pill text-bg-warning">Sem "Ciente"</span>
            }
          </div>
          <p class="app-page-header__subtitle">{{ themeLabels[v.row.routedTheme] }} · {{ creditors.name(v.row.creditorId) }}</p>
        </div>
        <div class="app-page-header__actions d-flex flex-wrap gap-2" data-tour="creditor-instruction-actions">
          @if (has(v, 'TAKE')) {
            <button class="btn btn-primary" type="button" (click)="run(api.take(v.row.id), 'Pedido assumido.')" [disabled]="busy()">
              <app-icon name="person-check" /> Assumir
            </button>
          }
          @if (has(v, 'ACKNOWLEDGE')) {
            <button class="btn btn-primary" type="button" (click)="run(api.acknowledge(v.row.id), 'Marcado como Ciente. O credor vê no pedido.')" [disabled]="busy()">
              <app-icon name="check-lg" /> Ciente
            </button>
          }
        </div>
      </header>
      @if (readOnly(v)) {
        <p class="alert alert-secondary" role="note">Você acompanha este pedido; quem age é a área do tema.</p>
      }

      <section class="app-card" aria-labelledby="cip-resumo">
        <h2 class="app-card__title" id="cip-resumo">Resumo</h2>
        <dl class="app-definition-list">
          <dt>Credor</dt>
          <dd>{{ creditors.name(v.row.creditorId) }}</dd>
          <dt>Assunto</dt>
          <dd>
            {{ themeLabels[v.row.routedTheme] }}
            @if (v.row.routedTheme !== v.row.theme) {
              <span class="app-subline">O credor escolheu "{{ themeLabels[v.row.theme] }}".</span>
            }
          </dd>
          <dt>O que fazer</dt>
          <dd>{{ effectLabels[v.row.effect] }}</dd>
          <dt>Onde vale</dt>
          <dd>
            {{ locationLabels[v.row.location] }}{{ v.row.titleReference ? ' ' + v.row.titleReference : '' }}
            @if (v.row.titleId) {
              <app-config-link [route]="'/titulos/' + v.row.titleId" label="Abrir o título" [permissions]="titlePermissions" />
            }
            @if (v.row.caseId) {
              <app-config-link [route]="'/cobranca/casos/' + v.row.caseId" label="Abrir o caso" [permissions]="casePermissions" />
            }
          </dd>
          @if (v.reasonCode) {
            <dt>Motivo do credor</dt>
            <dd>{{ reasonLabels[v.reasonCode] ?? 'Outro motivo do credor' }}</dd>
          }
          <dt>Recebido em</dt>
          <dd>{{ v.row.openedAt | appDate }}</dd>
          @if (v.row.agencyDueOn && (v.row.situation === 'RECEIVED' || v.row.situation === 'IN_ANALYSIS')) {
            <dt>Responder até</dt>
            <dd [class.cip-late]="v.row.overdue">{{ v.row.agencyDueOn | appDate: 'date' }}{{ v.row.overdue ? ' (vencido)' : '' }}</dd>
          }
          @if (v.assigneeName) {
            <dt>Responsável</dt>
            <dd>{{ v.assigneeName }}</dd>
          }
          @if (v.acknowledgedAt) {
            <dt>Ciente</dt>
            <dd>{{ v.acknowledgedAt | appDate }}{{ v.acknowledgedByName ? ' · ' + v.acknowledgedByName : '' }}</dd>
          }
          @if (v.effectReference) {
            <dt>Referência da mudança</dt>
            <dd>{{ v.effectReference }}</dd>
          }
        </dl>
        @if (v.row.effect === 'IMMEDIATE') {
          <p class="alert mb-0 mt-3" [class.alert-warning]="v.creditorHoldActive" [class.alert-secondary]="!v.creditorHoldActive" role="note">
            @if (v.creditorHoldActive) {
              @if (has(v, 'RESUME_TITLE')) {
                A cobrança do título está suspensa a pedido do credor. Para retomar, abra o título, use "Reativar" e escolha o
                motivo: o credor vê a retomada neste pedido.
              } @else if (has(v, 'RESUME_CASE')) {
                A cobrança do devedor nesta carteira está suspensa a pedido do credor. Para retomar, abra o caso, use
                "Retomar cobrança suspensa pelo credor" e escolha o motivo: o credor vê a retomada neste pedido.
              } @else {
                A cobrança está suspensa a pedido do credor até a assessoria retomar.
              }
            } @else {
              A cobrança suspensa por este pedido já foi retomada.
            }
          </p>
        }
      </section>

      <section class="app-card" aria-labelledby="cip-conversa">
        <h2 class="app-card__title" id="cip-conversa">Conversa com o credor</h2>
        <ol class="list-unstyled mb-0" aria-label="Mensagens do pedido">
          @for (m of v.messages; track m.id) {
            <li class="cip-item" [class.cip-item--agency]="m.authorType === 'USER'">
              @if (m.authorType === 'SYSTEM') {
                <p class="app-subline mb-0"><app-icon name="info-circle" /> {{ m.sentAt | appDate }} · {{ systemText(m.systemCode) }}</p>
              } @else {
                <p class="app-subline mb-1">
                  <strong>{{ m.authorType === 'CREDITOR' ? 'Credor' : (m.authorName ?? 'Assessoria') }}</strong> · {{ m.sentAt | appDate }}
                </p>
                @if (m.text !== null) {
                  <p class="cip-text mb-1">{{ m.text }}</p>
                } @else {
                  <p class="app-muted mb-1">Texto removido (prazo de guarda vencido ou dados do devedor eliminados).</p>
                }
                @for (f of m.documents; track f.id) {
                  <div class="d-flex flex-wrap align-items-center justify-content-between gap-2">
                    <span class="text-break"><app-icon name="file-earmark-text" /> {{ f.fileName ?? 'Documento removido' }}
                      <span class="app-muted">· {{ documentStatus[f.status] }}</span></span>
                    @if (f.status === 'AVAILABLE') {
                      <button class="btn btn-sm btn-outline-secondary" type="button" (click)="download(v, f)"
                              [attr.aria-label]="'Baixar ' + (f.fileName ?? 'documento')"><app-icon name="download" /> Baixar</button>
                    }
                  </div>
                }
              }
            </li>
          } @empty {
            <li class="app-muted">Nenhuma mensagem.</li>
          }
        </ol>
        @if (has(v, 'REPLY')) {
          <form class="mt-3" [formGroup]="replyForm" (ngSubmit)="reply(v)" novalidate>
            <app-field label="Mensagem ao credor" error="Escreva a mensagem." hint="O credor lê no portal, em Meus pedidos.">
              <textarea appInput formControlName="text" rows="3" [maxlength]="textMax" required></textarea>
            </app-field>
            <div class="d-flex flex-wrap align-items-center justify-content-between gap-2 mt-2">
              <div class="form-check">
                <input class="form-check-input" type="checkbox" id="cip-question" formControlName="question" />
                <label class="form-check-label" for="cip-question">É uma pergunta (aguarda a resposta do credor)</label>
              </div>
              <button class="btn btn-outline-primary" type="submit" [disabled]="busy()"><app-icon name="send" /> Enviar ao credor</button>
            </div>
          </form>
        }
      </section>

      @if (has(v, 'COMPLETE') || has(v, 'DECLINE') || has(v, 'RECLASSIFY')) {
        <section class="app-card" aria-labelledby="cip-decidir">
          <h2 class="app-card__title" id="cip-decidir">Decidir</h2>
          @if (has(v, 'COMPLETE')) {
            <form [formGroup]="completeForm" (ngSubmit)="complete(v)" novalidate class="mb-3">
              <div class="app-form-grid">
                <app-field label="Referência da mudança (opcional)" hint="Ex.: número da alteração feita. Sem dado de devedor.">
                  <input appInput formControlName="effectReference" maxlength="80" autocomplete="off" />
                </app-field>
                <app-field label="Resposta ao credor (opcional)">
                  <textarea appInput formControlName="answer" rows="2" [maxlength]="textMax"></textarea>
                </app-field>
              </div>
              <button class="btn btn-success mt-2" type="submit" [disabled]="busy()"><app-icon name="check2-circle" /> Concluir</button>
            </form>
          }
          @if (has(v, 'DECLINE')) {
            <form [formGroup]="declineForm" (ngSubmit)="decline(v)" novalidate class="mb-3">
              <app-field label="Motivo da recusa" error="Escreva o motivo: o credor vê no pedido.">
                <textarea appInput formControlName="reason" rows="2" [maxlength]="textMax" required></textarea>
              </app-field>
              <button class="btn btn-outline-danger mt-2" type="submit" [disabled]="busy()"><app-icon name="x-circle" /> Recusar</button>
            </form>
          }
          @if (has(v, 'RECLASSIFY')) {
            <form [formGroup]="reclassifyForm" (ngSubmit)="reclassify(v)" novalidate class="d-flex flex-wrap align-items-end gap-2">
              <app-field label="Tratar como" error="Escolha o tema.">
                <select appInput formControlName="theme" required>
                  <option value="" disabled>Escolha…</option>
                  @for (t of reclassifyThemes(v); track t) {
                    <option [value]="t">{{ themeLabels[t] }}</option>
                  }
                </select>
              </app-field>
              <button class="btn btn-outline-secondary" type="submit" [disabled]="busy()"><app-icon name="arrow-left-right" /> Reclassificar</button>
            </form>
          }
        </section>
      }
    }
  `,
  styles: `
    .cip-item {
      padding: var(--app-space-2) 0;
    }
    .cip-item + .cip-item {
      border-top: var(--bs-border-width) solid var(--app-border);
    }
    .cip-item--agency {
      padding-left: var(--app-space-3);
      border-left: 3px solid var(--app-border);
    }
    .cip-text {
      white-space: pre-wrap;
      overflow-wrap: anywhere;
    }
    .cip-late {
      font-weight: var(--app-weight-semibold);
      color: var(--app-danger-fg);
    }
  `,
})
export class CreditorInstructionPage {
  protected readonly api = inject(CreditorInstructionsApi);
  private readonly route = inject(ActivatedRoute);
  protected readonly themeLabels = INSTRUCTION_THEME_LABELS;
  protected readonly locationLabels = INSTRUCTION_LOCATION_LABELS;
  protected readonly effectLabels = INSTRUCTION_EFFECT_LABELS;
  protected readonly reasonLabels = INSTRUCTION_REASON_LABELS;
  // nas instruções a anonimização do devedor também apaga (só a contestação mantém a conversa, decisão 1892 revista)
  protected readonly documentStatus = { ...DESK_DOCUMENT_STATUS_LABELS, REMOVED: 'removido (dados do devedor eliminados ou prazo de guarda vencido)' };
  protected readonly systemText = instructionSystemText;
  protected readonly textMax = TEXT_MAX;
  protected readonly titlePermissions = [Permission.DEBTOR_VIEW, Permission.CASE_VIEW];
  protected readonly casePermissions = [Permission.CASE_VIEW];
  private readonly id = toSignal(this.route.paramMap.pipe(map((p) => p.get('id') ?? '')), { initialValue: '' });
  protected readonly detail = rxResource({ params: () => this.id() || undefined, stream: ({ params }) => this.api.get(params) });
  private readonly updated = signal<InstructionView | null>(null);
  protected readonly current = computed(() => {
    const u = this.updated();
    return u && u.row.id === this.id() ? u : (this.detail.value() ?? null);
  });
  protected readonly notFound = computed(() => {
    const status = toApiError(this.detail.error()).status;
    return status === 404 || status === 403;
  });
  protected readonly creditors = nameMap(inject(CreditorNames), () => {
    const c = this.current();
    return c ? [c.row.creditorId] : [];
  });
  protected readonly busy = signal(false);
  /** O link "Voltar à central" e a trilha voltam com os filtros de lá (ux.md §16). */
  protected readonly history = inject(NavigationHistory);
  private readonly router = inject(Router);
  private readonly confirm = inject(ConfirmService);
  private readonly notifications = inject(NotificationService);
  protected readonly crumb = recordLabel(() => {
    const c = this.current();
    return c ? `Pedido ${c.row.protocol}` : null;
  });
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly replyForm = this.fb.group({
    text: ['', [AppValidators.notBlank, Validators.maxLength(TEXT_MAX)]],
    question: [false],
  });
  protected readonly completeForm = this.fb.group({
    effectReference: ['', Validators.maxLength(80)],
    answer: ['', Validators.maxLength(TEXT_MAX)],
  });
  protected readonly declineForm = this.fb.group({
    reason: ['', [AppValidators.notBlank, Validators.maxLength(TEXT_MAX)]],
  });
  protected readonly reclassifyForm = this.fb.group({
    theme: ['' as InstructionTheme | '', Validators.required],
  });

  protected has(v: InstructionView, action: InstructionAction): boolean {
    return v.actions.includes(action);
  }

  protected readOnly(v: InstructionView): boolean {
    return v.row.readOnly && !v.actions.length;
  }

  protected reclassifyThemes(v: InstructionView): InstructionTheme[] {
    return RECLASSIFY_THEMES.filter((t) => t !== v.row.routedTheme);
  }

  protected reply(v: InstructionView): void {
    if (this.replyForm.invalid) {
      this.replyForm.markAllAsTouched();
      return;
    }
    const value = this.replyForm.getRawValue();
    this.run(this.api.reply(v.row.id, value.text.trim(), value.question), value.question
      ? 'Pergunta enviada. O pedido fica aguardando o credor.' : 'Mensagem enviada ao credor.', () => this.replyForm.reset());
  }

  /** Concluir encerra o pedido (não reabre): confirma antes, com o que o credor vai ver. */
  protected complete(v: InstructionView): void {
    const value = this.completeForm.getRawValue();
    const reference = value.effectReference.trim();
    const answer = value.answer.trim();
    this.confirm.confirm({
      title: 'Concluir o pedido',
      message: 'O pedido fica concluído e o credor vê a conclusão no portal. Depois de concluído, ele não pode ser reaberto.',
      confirmLabel: 'Concluir',
      details: [
        { label: 'Pedido', value: v.row.protocol },
        { label: 'Credor', value: this.creditors.name(v.row.creditorId) },
        { label: 'Referência da mudança', value: reference || 'Sem referência' },
        { label: 'Resposta ao credor', value: answer ? 'Vai junto, na conversa' : 'Sem resposta escrita' },
      ],
    }).subscribe(() => this.run(this.api.complete(v.row.id, reference || null, answer || null),
      'Pedido concluído. O credor vê no portal.', () => this.completeForm.reset()));
  }

  /** Recusar encerra o pedido e manda o motivo ao credor: confirma antes. */
  protected decline(v: InstructionView): void {
    if (this.declineForm.invalid) {
      this.declineForm.markAllAsTouched();
      return;
    }
    const reason = this.declineForm.getRawValue().reason.trim();
    this.confirm.confirm({
      title: 'Recusar o pedido',
      message: 'O pedido fica recusado e o credor lê o motivo no portal. Depois de recusado, ele não pode ser reaberto.',
      confirmLabel: 'Recusar',
      destructive: true,
      details: [
        { label: 'Pedido', value: v.row.protocol },
        { label: 'Credor', value: this.creditors.name(v.row.creditorId) },
        { label: 'Motivo enviado ao credor', value: reason.length > 160 ? reason.slice(0, 157) + '…' : reason },
      ],
    }).subscribe(() => this.run(this.api.decline(v.row.id, reason),
      'Pedido recusado. O credor vê o motivo no portal.', () => this.declineForm.reset()));
  }

  protected reclassify(v: InstructionView): void {
    if (this.reclassifyForm.invalid) {
      this.reclassifyForm.markAllAsTouched();
      return;
    }
    this.run(this.api.reclassify(v.row.id, this.reclassifyForm.getRawValue().theme as InstructionTheme),
      'Pedido reclassificado.', () => this.reclassifyForm.reset());
  }

  /**
   * Retorno das ações em notificação (padrão do projeto). Sem ficha na resposta (204 da reclassificação), quem agiu
   * deixou de ver o pedido: volta à central com o aviso.
   */
  protected run(call: Observable<InstructionView | null>, ok: string, after?: () => void): void {
    if (this.busy()) {
      return;
    }
    this.busy.set(true);
    call.pipe(finalize(() => this.busy.set(false))).subscribe({
      next: (view) => {
        after?.();
        if (!view) {
          this.notifications.success('Pedido reclassificado e encaminhado à área do novo tema.');
          void this.router.navigateByUrl(this.history.linkTo('/pedidos-dos-credores'));
          return;
        }
        this.updated.set(view);
        this.notifications.success(ok);
      },
      error: (err: unknown) => {
        const e = toApiError(err);
        this.notifications.error(e.status === 409 || e.status === 422 ? (e.detail ?? userMessage(e)) : userMessage(e));
        if (e.status === 409) {
          this.updated.set(null);
          this.detail.reload();
        }
      },
    });
  }

  protected download(v: InstructionView, f: DeskDocument): void {
    this.api.download(v.row.id, f).subscribe({
      error: () => this.notifications.error('Não foi possível baixar o documento. Tente de novo.'),
    });
  }
}
