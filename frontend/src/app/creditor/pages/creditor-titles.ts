import { Component, DestroyRef, computed, effect, inject, linkedSignal, signal, untracked } from '@angular/core';
import { rxResource, takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Subscription, finalize, merge } from 'rxjs';
import { toApiError } from '../../core/http/problem';
import { Amount } from '../../shared/components/amount/amount';
import { CellDef } from '../../shared/components/data-table/cell-def';
import { DataTable, TableColumn } from '../../shared/components/data-table/data-table';
import { EmptyState } from '../../shared/components/empty-state/empty-state';
import { Icon } from '../../shared/components/icon/icon';
import { PageHeader } from '../../shared/components/page-header/page-header';
import { StatusChip } from '../../shared/components/status-chip/status-chip';
import { syncFormWithUrl, urlParam } from '../../shared/data/url-state';
import { FORM_FIELD } from '../../shared/forms/field';
import { AppDatePipe } from '../../shared/pipes/date-time.pipe';
import { AppValidators } from '../../shared/validation/validators';
import { CreditorTitleSearchMemory } from '../data/creditor-title-search';
import { CreditorTour } from '../data/creditor-tour';
import { CreditorTitlesApi } from '../data/creditor-titles.api';
import { CreditorSession } from '../data/creditor-session';
import {
  CreditorPermission,
  CreditorTitleListItem,
  CreditorTitleSearchResult,
  CreditorTitleSituationCode,
  CreditorTitleSource,
} from '../data/creditor.models';
import { TITLE_SITUATION_FILTERS, TITLE_SITUATION_LABELS, titleSituationDetail, titleSourcesText } from '../data/title-situation';

/** Mesmo limite do servidor para o termo da busca. */
export const TITLE_TERM_MAX = 80;
const RATE_LIMITED = 'Muitas buscas em pouco tempo. Aguarde um minuto e tente de novo.';

interface SearchQuery {
  term: string;
  portfolioId: string | null;
  situation: CreditorTitleSituationCode | null;
}

/**
 * Consulta de títulos no portal do credor: busca exata pelo número do título ou do contrato, com filtro de carteira e
 * de situação (na URL: `carteira`, `situacao`). O termo nunca vai na URL — pode ser um CPF/CNPJ usado como número no
 * credor —: vai no corpo do `POST` e fica só na memória da aba, para o "voltar" da ficha refazer a mesma busca.
 * Mais resultados pelo cursor ("Mostrar mais").
 */
@Component({
  selector: 'app-creditor-titles',
  imports: [ReactiveFormsModule, RouterLink, ...FORM_FIELD, Amount, AppDatePipe, CellDef, DataTable, EmptyState, Icon, PageHeader, StatusChip],
  template: `
    <app-page-header title="Títulos"
                     subtitle="Consulte a situação de um título na cobrança: acordo, pagamentos, contestações e demonstrativos.">
      <button class="btn btn-outline-secondary" type="button" (click)="tour.start()">
        <app-icon name="signpost" /> Conhecer a tela
      </button>
    </app-page-header>

    <form class="app-filters" [formGroup]="form" role="search" aria-label="Buscar títulos" (ngSubmit)="submit()" data-tour="creditor-titles-search">
      <app-field class="app-filters__wide" label="Número do título ou do contrato"
                 hint="Como vem na sua carga. A busca é pelo número exato."
                 [error]="form.controls.term.hasError('maxlength') ? 'Use até 80 caracteres.' : 'Informe o número do título ou do contrato.'">
        <input appInput formControlName="term" [maxlength]="termMax" autocomplete="off" spellcheck="false" required />
      </app-field>
      <app-field label="Carteira">
        <select appInput formControlName="portfolio">
          <option value="">Todas</option>
          @for (p of portfolios.value() ?? []; track p.id) {
            <option [value]="p.id">{{ p.name }}</option>
          }
        </select>
      </app-field>
      <app-field label="Situação">
        <select appInput formControlName="situation">
          <option value="">Todas</option>
          @for (s of situations; track s) {
            <option [value]="s">{{ situationLabels[s] }}</option>
          }
        </select>
      </app-field>
      <div class="app-filters__actions">
        <button class="btn btn-primary" type="submit"><app-icon name="search" /> Buscar</button>
      </div>
    </form>
    @if (portfolios.error()) {
      <p class="app-muted">Não foi possível carregar as carteiras agora: a busca vale para todas.</p>
    }

    @if (!query()) {
      <section class="app-card">
        <app-empty-state icon="search" title="Busque pelo número do título ou do contrato."
                         message="A ficha mostra a situação na cobrança, o acordo, os pagamentos e as contestações do título." />
      </section>
    } @else if (rateLimited()) {
      <div class="alert alert-warning d-flex flex-wrap align-items-center gap-2" role="alert">
        <app-icon name="exclamation-triangle" /><span class="flex-grow-1">{{ rateLimitedText }}</span>
        <button class="btn btn-outline-secondary btn-sm" type="button" (click)="first.reload()">Tentar novamente</button>
      </div>
    } @else {
      @if (unavailable().length) {
        <div class="alert alert-warning d-flex align-items-start gap-2" role="note">
          <app-icon name="exclamation-triangle" />
          <span>Não foi possível consultar {{ sourcesText(unavailable()) }} agora: a situação afetada aparece como
            "Indisponível agora". Tente de novo em alguns minutos.</span>
        </div>
      }
      <p class="visually-hidden" role="status">{{ resultText() }}</p>
      <p class="app-muted mb-2">Resultado para o número <strong>{{ query()?.term }}</strong></p>
      <app-data-table
        caption="Títulos encontrados"
        [rows]="rows()"
        [columns]="columns"
        [loading]="first.isLoading()"
        [failed]="!!first.error()"
        (retry)="first.reload()"
        [rowKey]="rowKey"
        emptyIcon="card-list"
        [emptyMessage]="emptyMessage()"
        [emptyHint]="emptyHint()"
        data-tour="creditor-titles-list"
      >
        <ng-template appCell="title" [appCellOf]="rows()" let-t>
          <a [routerLink]="[t.titleId]">{{ t.reference }}</a>
          @if (canSeeDebtor() && !t.masked) {
            <a class="app-subline-link" [routerLink]="[t.titleId, 'devedor']">Ver tudo deste devedor<span class="visually-hidden"> (título {{ t.reference }})</span></a>
          }
          @if (t.masked) {
            <span class="app-subline fst-italic">Dados do titular eliminados</span>
          }
          @if (t.contractReference) {
            <span class="app-subline">Contrato {{ t.contractReference }}</span>
          }
          @if (t.documentMasked) {
            <span class="app-subline">Documento {{ t.documentMasked }}</span>
          }
        </ng-template>
        <ng-template appCell="situation" [appCellOf]="rows()" let-t>
          <app-status-chip domain="creditorTitle" [status]="t.situation.code" />
          @if (situationDetail(t); as detail) {
            <span class="app-subline">{{ detail }}</span>
          }
        </ng-template>
        <ng-template appCell="dueDate" [appCellOf]="rows()" let-t>{{ t.dueDate | appDate: 'date' }}</ng-template>
        <ng-template appCell="openBalance" [appCellOf]="rows()" let-t><app-amount [value]="t.openBalance" /></ng-template>
        <ng-template appCell="portfolio" [appCellOf]="rows()" let-t>{{ t.portfolio.name }}</ng-template>
      </app-data-table>
      @if (nextCursor() && !first.isLoading() && !first.error()) {
        <div class="d-flex flex-wrap align-items-center gap-2 mt-2">
          <button class="btn btn-outline-secondary btn-sm" type="button" (click)="loadMore()" [disabled]="loadingMore()">
            Mostrar mais<span class="visually-hidden"> títulos</span>
          </button>
        </div>
      }
      <div aria-live="polite">
        @if (moreError(); as e) {
          <div class="alert alert-warning mt-2 mb-0">{{ e }}</div>
        }
      </div>
    }
  `,
})
export class CreditorTitles {
  private readonly api = inject(CreditorTitlesApi);
  private readonly memory = inject(CreditorTitleSearchMemory);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly tour = inject(CreditorTour);
  /** Ficha "Devedor" (ADR 0020): o link só aparece com a permissão (o servidor confere de novo). */
  private readonly session = inject(CreditorSession);
  protected readonly canSeeDebtor = computed(() => this.session.has(CreditorPermission.DEBTOR_ANALYSIS_VIEW));
  protected readonly termMax = TITLE_TERM_MAX;
  protected readonly situations = TITLE_SITUATION_FILTERS;
  protected readonly situationLabels = TITLE_SITUATION_LABELS;
  protected readonly sourcesText = titleSourcesText;
  protected readonly rateLimitedText = RATE_LIMITED;
  protected readonly rowKey = (t: CreditorTitleListItem) => t.titleId;

  /** Termo fora da URL (sem codec): só carteira e situação são gravadas. */
  protected readonly form = syncFormWithUrl(inject(FormBuilder).nonNullable.group({
    term: ['', [AppValidators.notBlank, Validators.maxLength(TITLE_TERM_MAX)]],
    portfolio: '',
    situation: '' as CreditorTitleSituationCode | '',
  }), {
    portfolio: urlParam.id('carteira'),
    situation: urlParam.choice<CreditorTitleSituationCode | ''>('situacao', ['', ...TITLE_SITUATION_FILTERS]),
  });
  private readonly portfolio = toSignal(this.form.controls.portfolio.valueChanges, { initialValue: this.form.controls.portfolio.value });
  private readonly situation = toSignal(this.form.controls.situation.valueChanges, { initialValue: this.form.controls.situation.value });
  /** Termo enviado (o que se digita só vale depois de "Buscar"). */
  private readonly term = signal('');

  protected readonly portfolios = rxResource({ stream: () => this.api.portfolios() });
  protected readonly query = computed<SearchQuery | null>(() => {
    const term = this.term();
    return term ? { term, portfolioId: this.portfolio() || null, situation: this.situation() || null } : null;
  });
  protected readonly first = rxResource({
    params: () => this.query() ?? undefined,
    stream: ({ params }) => this.api.search({ ...params, cursor: null }),
  });
  /** Primeira página (sem lançar quando a busca falhou). */
  private readonly firstPage = computed(() => (this.first.hasValue() ? this.first.value() : undefined));
  /** Páginas seguintes ("Mostrar mais"): recomeçam a cada nova busca. */
  private readonly more = linkedSignal<CreditorTitleSearchResult | undefined, CreditorTitleSearchResult[]>({
    source: () => this.firstPage(),
    computation: () => [],
  });
  protected readonly loadingMore = signal(false);
  /** Pedido de "Mostrar mais" em andamento: cancelado quando a primeira página muda (outra busca ou filtro). */
  private moreRequest: Subscription | null = null;
  protected readonly moreError = linkedSignal<CreditorTitleSearchResult | undefined, string | null>({
    source: () => this.firstPage(),
    computation: () => null,
  });

  protected readonly rows = computed(() => {
    const first = this.firstPage();
    return first ? [...first.items, ...this.more().flatMap((p) => p.items)] : [];
  });
  protected readonly nextCursor = computed(() => (this.more().at(-1) ?? this.firstPage())?.nextCursor ?? null);
  protected readonly unavailable = computed(() => {
    const pages = [this.firstPage(), ...this.more()].filter((p): p is CreditorTitleSearchResult => !!p);
    return [...new Set(pages.flatMap((p) => p.unavailable))] as CreditorTitleSource[];
  });
  protected readonly rateLimited = computed(() => toApiError(this.first.error()).status === 429);
  /** Com mais resultados pelo cursor, o vazio é só desta parte: o filtro de situação vale sobre cada página. */
  protected readonly emptyMessage = computed(() => {
    if (this.nextCursor()) {
      return 'Nenhum título desta situação nos primeiros resultados.';
    }
    return this.situation() ? 'Nenhum título com este número nesta situação.' : 'Nenhum título com este número.';
  });
  protected readonly emptyHint = computed(() => {
    if (this.nextCursor()) {
      return 'Use Mostrar mais para ver os próximos.';
    }
    return this.situation() || this.portfolio()
      ? 'Escolha Todas na carteira e na situação para ampliar a busca.'
      : 'Confira o número do título ou do contrato como ele vem na sua carga.';
  });
  protected readonly resultText = computed(() => {
    if (!this.firstPage() || this.first.isLoading()) {
      return '';
    }
    const n = this.rows().length;
    if (n === 0) {
      // o anúncio é o mesmo texto do vazio visível
      return `${this.emptyMessage()} ${this.emptyHint()}`;
    }
    return n === 1 ? '1 título encontrado.' : `${n} títulos encontrados.`;
  });

  constructor() {
    const last = this.memory.read();
    if (last) {
      this.form.controls.term.setValue(last.term);
      this.term.set(last.term);
    }
    // trocar carteira ou situação com outro número válido no campo busca esse número (não o anterior, já buscado)
    merge(this.form.controls.portfolio.valueChanges, this.form.controls.situation.valueChanges)
      .pipe(takeUntilDestroyed())
      .subscribe(() => {
        const control = this.form.controls.term;
        const typed = control.value.trim();
        if (!this.term()) {
          return;
        }
        if (control.invalid) {
          // o filtro vale para a busca já feita; o campo inválido mostra o erro em vez de ser ignorado em silêncio
          control.markAsTouched();
        } else if (typed && typed !== this.term()) {
          this.term.set(typed);
        }
      });
    // outra busca (ou filtro) descarta o "Mostrar mais" pendente da anterior
    effect(() => {
      this.firstPage();
      untracked(() => this.moreRequest?.unsubscribe());
    });
    // a última busca (termo e filtros) fica na memória da aba para o "voltar" da ficha
    effect(() => {
      const q = this.query();
      if (q) {
        this.memory.remember({ term: q.term, portfolio: q.portfolioId ?? '', situation: q.situation ?? '' });
      }
    });
  }

  protected submit(): void {
    const control = this.form.controls.term;
    if (control.invalid) {
      control.markAsTouched();
      return;
    }
    const term = control.value.trim();
    if (term === this.term()) {
      this.first.reload();
    } else {
      this.term.set(term);
    }
  }

  protected loadMore(): void {
    const q = this.query();
    const cursor = this.nextCursor();
    if (!q || !cursor || this.loadingMore()) {
      return;
    }
    // a página só vale para a busca em que foi pedida: outra busca no meio do caminho a descarta
    const origin = this.firstPage();
    this.loadingMore.set(true);
    this.moreError.set(null);
    this.moreRequest = this.api.search({ ...q, cursor })
      .pipe(finalize(() => this.loadingMore.set(false)), takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (page) => {
          if (this.firstPage() === origin) {
            this.more.update((pages) => [...pages, page]);
          }
        },
        error: (err: unknown) => {
          if (this.firstPage() === origin) {
            this.moreError.set(toApiError(err).status === 429
              ? RATE_LIMITED
              : 'Não foi possível carregar mais títulos. Tente de novo.');
          }
        },
      });
  }

  /**
   * Segunda linha da situação, só quando acrescenta algo ao selo (motivo, parcelas pagas, acordo em outra situação);
   * detalhe e acordo juntos aparecem os dois ("Suspenso: o devedor contestou · Em acordo").
   */
  protected situationDetail(t: CreditorTitleListItem): string | null {
    const detail = titleSituationDetail(t.situation);
    const agreement = t.underAgreement && t.situation.code !== 'IN_AGREEMENT' && t.situation.code !== 'UNAVAILABLE';
    if (detail && agreement) {
      return `${detail} · Em acordo`;
    }
    return detail ?? (agreement ? 'Em acordo' : null);
  }

  protected readonly columns: TableColumn[] = [
    { key: 'title', header: 'Título', mobile: 'title' },
    { key: 'situation', header: 'Situação', mobile: 'badge' },
    { key: 'dueDate', header: 'Vencimento' },
    { key: 'openBalance', header: 'Saldo em aberto', align: 'end' },
    { key: 'portfolio', header: 'Carteira' },
  ];
}
