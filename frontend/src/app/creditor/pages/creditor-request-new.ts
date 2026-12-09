import { DecimalPipe } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { rxResource, takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { catchError, debounceTime, distinctUntilChanged, finalize, map, of, startWith, switchMap } from 'rxjs';
import { toApiError } from '../../core/http/problem';
import { Icon } from '../../shared/components/icon/icon';
import { PageHeader } from '../../shared/components/page-header/page-header';
import { FORM_FIELD } from '../../shared/forms/field';
import { AppValidators } from '../../shared/validation/validators';
import { injectCreditorAddress } from '../data/creditor-address';
import { CreditorRequestsApi } from '../data/creditor-requests.api';
import {
  CREDITOR_REQUEST_LIMITS,
  CREDITOR_REQUEST_LOCATION_LABELS,
  CREDITOR_REQUEST_THEME_HINTS,
  CREDITOR_REQUEST_THEME_LABELS,
  CreditorRequestItem,
  CreditorRequestLocation,
  CreditorRequestTheme,
} from '../data/creditor-requests.models';
import { CreditorRequestListMemory } from '../data/creditor-request-list-memory';
import { CreditorSession } from '../data/creditor-session';
import { CreditorTitlesApi } from '../data/creditor-titles.api';
import { CreditorPermission } from '../data/creditor.models';
import { suspendableNow } from '../data/title-situation';
import { requestSendMessage } from './creditor-request-detail';
import { pickRequestFiles, REQUEST_FILES_ACCEPT } from './creditor-request-files';

const THEMES: readonly CreditorRequestTheme[] = ['INFORMATION', 'RESUME', 'SUSPEND', 'DEBTOR_SITUATION', 'OTHER'];

/** Onde cada tema pode valer (o servidor confere de novo; a suspensão do título ou do caso é na ficha do título). */
export function locationsFor(theme: CreditorRequestTheme, withTitle: boolean): CreditorRequestLocation[] {
  const onTitle: CreditorRequestLocation[] = withTitle ? ['TITLE', 'CASE'] : [];
  switch (theme) {
    case 'SUSPEND':
      return ['PORTFOLIO', 'CREDITOR'];
    case 'DEBTOR_SITUATION':
      return onTitle;
    default:
      return [...onTitle, 'PORTFOLIO', 'CREDITOR'];
  }
}

/** Pedido de suspensão aberto a partir de um título: o alcance (carteira ou credor) não vem pré-escolhido. */
export function suspendFromTitle(theme: CreditorRequestTheme, withTitle: boolean): boolean {
  return theme === 'SUSPEND' && withTitle;
}

/**
 * "Nova instrução" no portal do credor (Portal 3): o assunto em lista fechada com o efeito explicado, onde vale (o
 * título e o devedor naquela carteira vêm preenchidos quando a pessoa chega pela ficha do título, `?titulo=`), o texto
 * e até 5 documentos. Avisa quando já há um pedido em aberto com o mesmo assunto e local. A suspensão na hora do título
 * ou do devedor fica na ficha do título (com o código do autenticador); aqui, suspender a carteira ou o credor inteiro é
 * um pedido que a assessoria analisa.
 */
@Component({
  selector: 'app-creditor-request-new',
  imports: [DecimalPipe, ReactiveFormsModule, RouterLink, Icon, PageHeader, ...FORM_FIELD],
  template: `
    <nav aria-label="Trilha">
      <ol class="breadcrumb">
        <li class="breadcrumb-item"><a [routerLink]="address.path('pedidos')" [queryParams]="backParams">Meus pedidos</a></li>
        <li class="breadcrumb-item active" aria-current="page">Nova instrução</li>
      </ol>
    </nav>
    <app-page-header title="Nova instrução" subtitle="Escreva à assessoria sobre um título, um devedor, uma carteira ou todas." />

    <form class="app-card" [formGroup]="form" (ngSubmit)="submit()" novalidate data-tour="creditor-request-form">
      <fieldset class="mb-3">
        <legend class="app-card__title">Assunto</legend>
        @for (t of themes; track t) {
          <div class="form-check mb-2">
            <input class="form-check-input" type="radio" [id]="'crn-theme-' + t" formControlName="theme" [value]="t"
                   [attr.aria-describedby]="'crn-theme-hint-' + t" />
            <label class="form-check-label" [for]="'crn-theme-' + t"><strong>{{ themeLabels[t] }}</strong></label>
            <div class="form-text" [id]="'crn-theme-hint-' + t">{{ themeHints[t] }}</div>
          </div>
        }
      </fieldset>

      <div aria-live="polite">
        @if (theme() === 'SUSPEND' && titleId()) {
          <div class="alert alert-info d-flex align-items-start gap-2" role="note" data-testid="crn-suspend-note">
            <app-icon name="info-circle" />
            <span>
              @switch (suspendGuidance()) {
                @case ('HERE') {
                  Para suspender na hora a cobrança deste título ou do devedor, use "Suspender cobrança" na
                  <a [routerLink]="address.path('titulos', titleId()!)">ficha do título</a>.
                }
                @case ('NOT_NOW') {
                  A cobrança deste título não pode ser suspensa na hora agora (veja a situação na
                  <a [routerLink]="address.path('titulos', titleId()!)">ficha do título</a>).
                }
                @default {
                  Quem suspende na hora a cobrança de um título ou do devedor é a Gestão de recuperação do seu time:
                  peça a ela.
                }
              }
              Para avisar a assessoria sobre este título, use
              <button type="button" class="btn btn-link p-0 align-baseline" (click)="switchTheme('INFORMATION')">Informação</button>
              ou, se for falecimento, recuperação judicial, superendividamento ou vulnerabilidade,
              <button type="button" class="btn btn-link p-0 align-baseline" (click)="switchTheme('DEBTOR_SITUATION')">Situação do devedor</button>,
              que vai só para a equipe de conformidade. Aqui, o pedido de suspensão vale só para uma carteira inteira
              ou para todas as carteiras.
            </span>
          </div>
        }
      </div>

      @if (locations().length) {
        <app-field label="Vale para" error="Escolha para o que a instrução vale." [hint]="locationHint()">
          <select appInput formControlName="location" required>
            <option value="" disabled>Escolha…</option>
            @for (l of locations(); track l) {
              <option [value]="l">{{ locationText(l) }}</option>
            }
          </select>
        </app-field>
      } @else {
        <p class="alert alert-secondary mt-2" role="note">
          Este assunto vale para um título. Abra a <a [routerLink]="address.path('titulos')">lista de títulos</a>, escolha o
          título e use "Enviar instrução" na ficha dele.
        </p>
      }
      @if (location() === 'PORTFOLIO') {
        @if (portfolios.error()) {
          <div class="alert alert-danger d-flex flex-wrap align-items-center gap-2 mt-3 mb-0" role="alert">
            <app-icon name="exclamation-circle" /><span class="flex-grow-1">Não foi possível carregar as carteiras.</span>
            <button class="btn btn-sm btn-outline-secondary" type="button" (click)="portfolios.reload()">Tentar novamente</button>
          </div>
        } @else {
          <app-field class="mt-3" label="Carteira" error="Escolha a carteira.">
            <select appInput formControlName="portfolioId" required>
              <option value="" disabled>{{ portfolios.isLoading() ? 'Carregando…' : 'Escolha…' }}</option>
              @for (p of portfolios.value() ?? []; track p.id) {
                <option [value]="p.id">{{ p.name }}</option>
              }
            </select>
          </app-field>
        }
      }
      @if (location() === 'PORTFOLIO' || location() === 'CREDITOR') {
        <p class="app-muted small mt-2 mb-0">Não informe dados de devedores aqui. Para um devedor, use a ficha do título.</p>
      }
      @if (theme() === 'DEBTOR_SITUATION') {
        <p class="alert alert-warning mt-3 mb-0" role="note">
          Esta informação vai só para a equipe de conformidade da assessoria, que trata dados sensíveis. Escreva só o
          necessário (por exemplo, "o devedor faleceu" ou "pediu recuperação judicial").
        </p>
      }

      <div aria-live="polite">
        @if (similar(); as s) {
          <p class="alert alert-warning d-flex align-items-start gap-2 mt-3 mb-0" role="note">
            <app-icon name="exclamation-triangle" />
            <span>Já há um pedido em aberto com este assunto e local:
              <a [routerLink]="address.path('pedidos', s.id)">pedido {{ s.protocol }}</a>. Se for o mesmo assunto, escreva nele.</span>
          </p>
        }
      </div>

      <app-field class="mt-3" label="Mensagem" error="Escreva a instrução."
                 [hintEnd]="(form.controls.text.value.length | number) + ' / ' + (limits.text | number)">
        <textarea appInput formControlName="text" rows="5" [maxlength]="limits.text" required></textarea>
      </app-field>
      <input #file type="file" multiple [accept]="accept" (change)="pick(file.files); file.value = ''" hidden aria-label="Escolher documentos" />
      <div class="d-flex flex-wrap align-items-center gap-2 mt-2">
        <button type="button" class="btn btn-outline-primary" (click)="file.click()" [disabled]="files().length >= limits.files">
          <app-icon name="paperclip" /> Anexar documentos
        </button>
        <span class="form-text m-0">Opcional. Até {{ limits.files }} arquivos PDF, PNG ou JPEG, de até 10 MB cada.</span>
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
      </div>
      <div class="d-flex justify-content-end gap-2 mt-3">
        <a class="btn btn-link" [routerLink]="titleId() ? address.path('titulos', titleId()!) : address.path('pedidos')"
           [queryParams]="titleId() ? null : backParams">Cancelar</a>
        <button class="btn btn-primary" type="submit" [disabled]="busy() || !locations().length"><app-icon name="send" /> Enviar instrução</button>
      </div>
    </form>
  `,
})
export class CreditorRequestNew {
  private readonly api = inject(CreditorRequestsApi);
  private readonly titlesApi = inject(CreditorTitlesApi);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  protected readonly address = injectCreditorAddress(this.route);
  protected readonly themes = THEMES;
  protected readonly themeLabels = CREDITOR_REQUEST_THEME_LABELS;
  protected readonly themeHints = CREDITOR_REQUEST_THEME_HINTS;
  protected readonly limits = CREDITOR_REQUEST_LIMITS;
  protected readonly accept = REQUEST_FILES_ACCEPT;
  /** Volta à lista "Meus pedidos" na mesma aba, filtro e página. */
  protected readonly backParams = inject(CreditorRequestListMemory).backParams();
  private readonly session = inject(CreditorSession);
  /** Título de origem (a ficha do título); o servidor confere que é do credor. */
  protected readonly titleId = signal<string | null>(this.route.snapshot.queryParamMap.get('titulo'));
  /** Veio da ficha "Devedor" (`?origem=devedor`): "Vale para" começa no devedor do título, não no título (decisão 2026). */
  private readonly fromDebtor = this.route.snapshot.queryParamMap.get('origem') === 'devedor';
  protected readonly title = rxResource({
    params: () => this.titleId() ?? undefined,
    stream: ({ params }) => this.titlesApi.get(params),
  });
  protected readonly portfolios = rxResource({ stream: () => this.titlesApi.portfolios() });
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly form = this.fb.group({
    theme: [this.initialTheme(), Validators.required],
    location: ['' as CreditorRequestLocation | '', Validators.required],
    portfolioId: [''],
    text: ['', [AppValidators.notBlank, Validators.maxLength(CREDITOR_REQUEST_LIMITS.text)]],
  });
  protected readonly theme = toSignal(this.form.controls.theme.valueChanges, { initialValue: this.form.controls.theme.value });
  protected readonly location = toSignal(this.form.controls.location.valueChanges, { initialValue: this.form.controls.location.value });
  protected readonly locations = computed(() => locationsFor(this.theme(), !!this.titleId()));
  protected readonly locationHint = computed(() => this.theme() === 'SUSPEND'
    ? 'Uma carteira inteira ou todas as carteiras. A suspensão de um título ou do devedor fica na ficha do título.'
    : 'Um título, o devedor do título nesta carteira, uma carteira inteira ou todas as carteiras.');
  /**
   * Orientação da suspensão vinda de um título, pela mesma regra da ficha (decisão 2001): só a Gestão de recuperação
   * suspende na hora (decisão 1936) e só quando a situação do título permite; o servidor decide de novo.
   */
  protected readonly suspendGuidance = computed<'HERE' | 'NOT_NOW' | 'ASK_MANAGEMENT'>(() => {
    if (!this.session.has(CreditorPermission.TITLE_SUSPEND)) {
      return 'ASK_MANAGEMENT';
    }
    const t = this.title.value();
    return t && !suspendableNow(t) ? 'NOT_NOW' : 'HERE';
  });
  protected readonly files = signal<File[]>([]);
  protected readonly fileError = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly similar = signal<CreditorRequestItem | null>(null);
  /** A mesma chave em todas as tentativas do mesmo envio; nova quando o conteúdo muda. */
  private idempotencyKey = globalThis.crypto.randomUUID();

  constructor() {
    this.form.controls.theme.valueChanges.pipe(startWith(this.form.controls.theme.value), takeUntilDestroyed()).subscribe((t) => {
      const options = locationsFor(t, !!this.titleId());
      if (!options.includes(this.form.controls.location.value as CreditorRequestLocation)) {
        // vindo da ficha do título, suspender só vale para a carteira inteira ou o credor: nunca escolhe por conta própria
        // um alcance maior do que o título (a pessoa escolhe de propósito)
        this.form.controls.location.setValue(suspendFromTitle(t, !!this.titleId()) ? '' : this.defaultLocation(options));
      }
    });
    this.form.controls.location.valueChanges.pipe(startWith(this.form.controls.location.value), takeUntilDestroyed()).subscribe((l) => {
      const portfolio = this.form.controls.portfolioId;
      portfolio.setValidators(l === 'PORTFOLIO' ? Validators.required : null);
      portfolio.updateValueAndValidity({ emitEvent: false });
    });
    this.form.valueChanges.pipe(takeUntilDestroyed()).subscribe(() => {
      this.idempotencyKey = globalThis.crypto.randomUUID();
    });
    this.form.valueChanges.pipe(
      startWith(null),
      map(() => this.form.getRawValue()),
      map((v) => ({ theme: v.theme, location: v.location, portfolioId: v.portfolioId })),
      // só tema, local e carteira contam: digitar o texto não consulta de novo (RC-08)
      distinctUntilChanged((a, b) => a.theme === b.theme && a.location === b.location && a.portfolioId === b.portfolioId),
      debounceTime(300),
      switchMap((v) => !v.location || (v.location === 'PORTFOLIO' && !v.portfolioId)
        ? of(null)
        : this.api.similar(v.theme, v.location as CreditorRequestLocation,
          v.location === 'TITLE' || v.location === 'CASE' ? this.titleId() : null,
          v.location === 'PORTFOLIO' ? v.portfolioId : null).pipe(catchError(() => of(null)))),
      takeUntilDestroyed(),
    ).subscribe((s) => this.similar.set(s));
  }

  /** Troca o assunto pela orientação da suspensão; o foco vai ao assunto escolhido (a nota some). */
  protected switchTheme(theme: CreditorRequestTheme): void {
    this.form.controls.theme.setValue(theme);
    queueMicrotask(() => document.getElementById('crn-theme-' + theme)?.focus());
  }

  private defaultLocation(options: readonly CreditorRequestLocation[]): CreditorRequestLocation | '' {
    return this.fromDebtor && this.titleId() && options.includes('CASE') ? 'CASE' : options[0] ?? '';
  }

  private initialTheme(): CreditorRequestTheme {
    const t = this.route.snapshot.queryParamMap.get('tema');
    return (THEMES as readonly string[]).includes(t ?? '') ? (t as CreditorRequestTheme) : 'INFORMATION';
  }

  protected locationText(l: CreditorRequestLocation): string {
    const reference = this.title.value()?.reference;
    if (l === 'TITLE') {
      return reference ? `Título ${reference}` : 'Este título';
    }
    if (l === 'CASE') {
      return reference ? `Devedor do título ${reference}, nesta carteira` : 'Devedor deste título, nesta carteira';
    }
    return CREDITOR_REQUEST_LOCATION_LABELS[l];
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

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    if (this.busy()) {
      return;
    }
    const v = this.form.getRawValue();
    const location = v.location as CreditorRequestLocation;
    this.busy.set(true);
    this.error.set(null);
    this.api
      .open({
        theme: v.theme,
        location,
        titleId: location === 'TITLE' || location === 'CASE' ? this.titleId() : null,
        portfolioId: location === 'PORTFOLIO' ? v.portfolioId : null,
        text: v.text.trim(),
      }, this.files(), this.idempotencyKey)
      .pipe(finalize(() => this.busy.set(false)))
      .subscribe({
        next: (created) => void this.router.navigate(this.address.path('pedidos', created.item.id), { state: { sent: true } }),
        error: (err: unknown) => {
          const e = toApiError(err);
          this.error.set(requestSendMessage(e));
          if (e.status === 409) {
            this.idempotencyKey = globalThis.crypto.randomUUID();
          }
        },
      });
  }
}
