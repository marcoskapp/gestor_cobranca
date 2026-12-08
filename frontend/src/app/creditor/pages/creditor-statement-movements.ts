import { Component, DestroyRef, ElementRef, Injector, afterNextRender, computed, effect, inject, linkedSignal, signal, untracked } from '@angular/core';
import { rxResource, takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { ActivatedRoute, ParamMap, Router, RouterLink } from '@angular/router';
import { map } from 'rxjs';
import { Amount, formatAmount } from '../../shared/components/amount/amount';
import { CellDef } from '../../shared/components/data-table/cell-def';
import { DataTable, TableColumn, TablePage } from '../../shared/components/data-table/data-table';
import { StatusChip } from '../../shared/components/status-chip/status-chip';
import { readPageParams } from '../../shared/data/paged-query';
import { injectUrlStateWriter, isUrlStateNavigation, syncFormWithUrl, urlParam } from '../../shared/data/url-state';
import { FORM_FIELD } from '../../shared/forms/field';
import { DEFAULT_PAGE_SIZE, PageRequest, clampPageSize } from '../../shared/models/page';
import { AppDatePipe } from '../../shared/pipes/date-time.pipe';
import { describeStatus } from '../../shared/status/status';
import { injectCreditorAddress } from '../data/creditor-address';
import { CreditorSession } from '../data/creditor-session';
import { CreditorStatementsApi } from '../data/creditor-statements.api';
import {
  CREDITOR_MOVEMENT_KIND_LABELS,
  CREDITOR_PAYMENT_METHOD_LABELS,
  CreditorMovement,
  CreditorMovementComponents,
  CreditorMovementKind,
  CreditorMovementPage,
  CreditorMovementTotals,
  CreditorPermission,
} from '../data/creditor.models';

/** Filtro de tipo na URL (`?tipo=estornos`), em português; vazio = todos. */
const KIND_PARAMS = {
  pagamentos: 'PAYMENT',
  estornos: 'REVERSAL',
  descontos: 'DISCOUNT',
  'estornos-de-desconto': 'DISCOUNT_REVERSAL',
} as const satisfies Record<string, CreditorMovementKind>;
type KindParam = keyof typeof KIND_PARAMS;
const KIND_OPTIONS = Object.entries(KIND_PARAMS).map(([value, kind]) => ({ value: value as KindParam, label: CREDITOR_MOVEMENT_KIND_LABELS[kind] }));

/** Parâmetros da lista na URL (tabela secundária da ficha: prefixo `mov-`). */
const PREFIX = 'mov-';
const LINE_PARAM = 'mov-linha';
const ID = /^[0-9A-Za-z-]{1,64}$/;

const PERCENT = new Intl.NumberFormat('pt-BR', { maximumFractionDigits: 2 });

/** Componentes do valor, na ordem do demonstrativo. */
const COMPONENT_LABELS: readonly [keyof CreditorMovementComponents, string][] = [
  ['principal', 'Principal'],
  ['interest', 'Juros'],
  ['fine', 'Multa'],
  ['fees', 'Encargos (inclui a correção monetária)'],
  ['honorarium', 'Honorários'],
];

/** "Acordo de R$ 1.200,00 em 6 parcelas" (sem acordo: nulo); as parcelas pagas ficam na coluna de situação. */
export function agreementText(m: CreditorMovement): string | null {
  if (!m.agreementId) {
    return null;
  }
  const parts = ['Acordo'];
  if (m.agreementAmount !== null) {
    parts.push(`de ${formatAmount(m.agreementAmount)}`);
  }
  if (m.agreementInstallmentCount) {
    parts.push(`em ${m.agreementInstallmentCount} ${m.agreementInstallmentCount === 1 ? 'parcela' : 'parcelas'}`);
  }
  return parts.join(' ');
}

/**
 * Parcelas do acordo desta linha, sobre o total quando conhecido: "parcela 4 de 6", "parcelas 3 e 4 de 6", "parcela 2"
 * (sem acordo ou sem parcelas: nulo). Vale também no estorno e no desconto, que não trazem a situação do acordo. Não diz
 * quantas faltam: um pagamento pode quitar uma parcela fora de ordem, e a situação do acordo ao lado já diz se ele
 * segue em andamento.
 */
export function installmentProgressText(m: CreditorMovement): string | null {
  const numbers = [...m.installmentNumbers].sort((a, b) => a - b);
  if (!m.agreementId || !numbers.length) {
    return null;
  }
  const list = numbers.length === 1 ? String(numbers[0]) : `${numbers.slice(0, -1).join(', ')} e ${numbers.at(-1)}`;
  const total = m.agreementInstallmentCount ? ` de ${m.agreementInstallmentCount}` : '';
  return `${numbers.length === 1 ? 'parcela' : 'parcelas'} ${list}${total}`;
}

/** "10% · regra do contrato «PADRAO»" (percentual com até 2 casas). */
export function commissionText(m: CreditorMovement): string | null {
  const parts: string[] = [];
  if (m.commissionRate !== null && m.commissionRate !== undefined) {
    parts.push(`${PERCENT.format(Number(m.commissionRate))}%`);
  }
  if (m.commissionRule) {
    parts.push(`regra do contrato «${m.commissionRule}»`);
  }
  return parts.length ? parts.join(' · ') : null;
}

/** Linha de conferência: as somas do demonstrativo por tipo (estorno de desconto só quando houver). */
export function totalsText(t: CreditorMovementTotals): string {
  const parts = [`Pagamentos ${formatAmount(t.payments)}`, `Estornos ${formatAmount(t.reversals)}`, `Descontos ${formatAmount(t.discounts)}`];
  if (Number(t.discountReversals) !== 0) {
    parts.push(`Estornos de desconto ${formatAmount(t.discountReversals)}`);
  }
  return `${parts.join(' · ')}. Pagamentos e estornos somam o Recuperado acima.`;
}

/** Desconto e estorno do desconto não passam pela apuração: honorários, comissão e repasse não se aplicam. */
function isDiscount(m: CreditorMovement): boolean {
  return m.kind === 'DISCOUNT' || m.kind === 'DISCOUNT_REVERSAL';
}

/** Pedido da lista: página e, quando há, o movimento que a página tem de conter (`focus`). */
interface MovementRequest extends PageRequest {
  focus: string | null;
}

function lineParam(params: ParamMap): string | null {
  const raw = params.get(LINE_PARAM);
  return raw && ID.test(raw) ? raw : null;
}

/**
 * "O que entrou neste demonstrativo": cada pagamento, estorno e desconto do demonstrativo, por título, com o acordo, a
 * data, o meio, quem recebeu, o valor (com a divisão e o código do movimento em "Divisão e código"), os honorários, a
 * comissão e o efeito no repasse, e a linha de conferência com as somas por tipo. O demonstrativo vem da rota da ficha
 * (`:id`). Tipo, página e a linha em destaque ficam na URL (`tipo`, `mov-pagina`, `mov-tamanho`, `mov-linha`): com
 * `mov-linha`, a lista abre na página que contém a linha (o servidor acha a página pelo `focus`). O estorno leva ao
 * movimento estornado — nesta lista (limpando o filtro de tipo) ou na ficha do demonstrativo em que ele foi prestado.
 */
@Component({
  selector: 'app-creditor-statement-movements',
  imports: [ReactiveFormsModule, RouterLink, ...FORM_FIELD, Amount, AppDatePipe, CellDef, DataTable, StatusChip],
  template: `
    <section aria-labelledby="csm-titulo" data-tour="creditor-statement-movements">
      <h2 class="app-section-title" id="csm-titulo">O que entrou neste demonstrativo</h2>
      <p class="app-muted">
        Cada pagamento, estorno e desconto do período, por título, com a divisão do valor, os honorários, a comissão e o
        efeito no repasse. Inclui as parcelas pagas de acordos que ainda estão em andamento.@if (canExport()) { As mesmas linhas saem no arquivo de baixas.}
      </p>
      <form class="app-filters" [formGroup]="filters" role="search" aria-label="Filtrar o que entrou no demonstrativo">
        <app-field label="Tipo">
          <select appInput formControlName="kind">
            <option value="">Todos</option>
            @for (o of kindOptions; track o.value) {
              <option [value]="o.value">{{ o.label }}</option>
            }
          </select>
        </app-field>
      </form>
      @if (totals(); as t) {
        <p class="csm-totals" data-testid="movement-totals">{{ totalsLine(t) }}</p>
      }
      <div aria-live="polite">
        @if (notFound()) {
          <p class="app-muted">A linha indicada não está neste demonstrativo.</p>
        }
      </div>
      <app-data-table
        caption="Pagamentos, estornos e descontos do demonstrativo, por título"
        [rows]="rows()"
        [columns]="columns"
        [loading]="movements.isLoading()"
        [failed]="movements.status() === 'error'"
        [page]="tablePage()"
        [activeRow]="highlighted()"
        (pageChange)="setPage($event)"
        (retry)="movements.reload()"
        emptyIcon="receipt"
        [emptyMessage]="kind() ? 'Nenhum movimento deste tipo neste demonstrativo.' : 'Nenhum pagamento entrou neste demonstrativo.'"
        [emptyHint]="kind() ? 'Escolha Todos no tipo para ver o resto.' : 'Os valores acima vêm só de ajustes, tarifas ou despesas do período.'"
      >
        <ng-template appCell="title" [appCellOf]="rows()" let-m>
          <a class="fw-semibold" [routerLink]="address.path('titulos', m.titleId)">{{ m.titleReference ?? 'Abrir o título' }}</a>
          @if (m.referenceMasked) {
            <span class="app-subline fst-italic">Dados do titular eliminados</span>
          }
          @if (m.contractReference) {
            <span class="app-subline">Contrato {{ m.contractReference }}</span>
          }
          @if (agreement(m); as a) {
            <span class="app-subline">{{ a }}</span>
          }
        </ng-template>
        <ng-template appCell="kind" [appCellOf]="rows()" let-m>
          <app-status-chip domain="creditorMovement" [status]="m.kind" />
          @if (m.reversesId) {
            <span class="app-subline">
              @if (m.reversedStatementId && m.reversedStatementId !== statementId()) {
                <a [routerLink]="['..', m.reversedStatementId]" [queryParams]="{ 'mov-linha': m.reversesId }">
                  {{ reversedLabel(m) }} (demonstrativo nº {{ m.reversedStatementSequence }})
                </a>
              } @else {
                <button type="button" class="btn btn-link btn-sm p-0 align-baseline text-start" (click)="showReversed(m.reversesId)">
                  {{ reversedLabel(m) }}{{ kind() ? ' (mostra todos os tipos)' : '' }}
                </button>
              }
            </span>
          }
        </ng-template>
        <ng-template appCell="date" [appCellOf]="rows()" let-m>
          {{ m.occurredOn | appDate: 'date' }}
          @if (m.paidOn && m.paidOn !== m.occurredOn) {
            <span class="app-subline">Pago em {{ m.paidOn | appDate: 'date' }}</span>
          }
          <span class="app-subline">{{ method(m) }} · {{ m.receivedBy === 'CREDITOR' ? 'Recebido diretamente por você' : 'Recebido pela assessoria' }}</span>
        </ng-template>
        <ng-template appCell="total" [appCellOf]="rows()" let-m>
          <app-amount [value]="m.total" [signed]="m.total < 0" />
          @if (!m.components) {
            <span class="app-subline">Valor total (sem divisão)</span>
          }
          <span class="app-subline">
            <button type="button" class="btn btn-link btn-sm p-0 align-baseline" (click)="toggle(m.id)"
                    [attr.aria-expanded]="isOpen(m.id)" [attr.aria-controls]="'csm-det-' + m.id">
              {{ isOpen(m.id) ? 'Ocultar a divisão' : 'Divisão e código' }}<span class="visually-hidden"> de {{ m.titleReference ?? 'título sem número' }}</span>
            </button>
          </span>
          <dl class="csm-details" [id]="'csm-det-' + m.id" [hidden]="!isOpen(m.id)">
            @if (m.components; as c) {
              @for (part of componentLabels; track part[0]) {
                <dt>{{ part[1] }}</dt>
                <dd><app-amount [value]="c[part[0]]" /></dd>
              }
            }
            <dt>Código do movimento</dt>
            <dd class="csm-code">{{ m.id }}</dd>
          </dl>
        </ng-template>
        <ng-template appCell="fees" [appCellOf]="rows()" let-m>
          @if (isDiscount(m)) {
            <span aria-hidden="true">—</span><span class="visually-hidden">não se aplica</span>
          } @else if (m.agencyHonorarium === null && m.commission === null) {
            <span class="app-muted">Em apuração</span>
          } @else {
            <span class="app-subline">Honorários: <app-amount [value]="m.agencyHonorarium" /></span>
            @if (m.creditorHonorarium) {
              <span class="app-subline">Repassado a você: <app-amount [value]="m.creditorHonorarium" /></span>
            }
            <span class="app-subline">Comissão: <app-amount [value]="m.commission" /></span>
            @if (commission(m); as text) {
              <span class="app-subline">{{ text }}</span>
            }
            @if (m.fixedFee) {
              <span class="app-subline">Tarifa: <app-amount [value]="m.fixedFee" /></span>
            }
          }
        </ng-template>
        <ng-template appCell="transfer" [appCellOf]="rows()" let-m>
          @if (isDiscount(m)) {
            <span aria-hidden="true">—</span><span class="visually-hidden">não se aplica</span>
          } @else if (m.transferEffect === null) {
            <span class="app-muted">Em apuração</span>
          } @else {
            <app-amount [value]="m.transferEffect" [signed]="true" />
          }
        </ng-template>
        <ng-template appCell="situation" [appCellOf]="rows()" let-m>
          @if (m.agreementStatusAfter) {
            <app-status-chip domain="creditorAgreement" [status]="m.agreementStatusAfter" />
          } @else if (m.titleStatusAfter) {
            <app-status-chip domain="title" [status]="m.titleStatusAfter" />
            <span class="app-subline">Situação do título</span>
          }
          <!-- também no estorno, que não traz a situação do acordo: quais parcelas a linha desfaz -->
          @if (installmentProgress(m); as progress) {
            <span class="app-subline">{{ progress }}</span>
          }
          @if (m.currentTitleStatus) {
            <span class="app-subline">Título hoje: {{ titleStatus(m.currentTitleStatus) }}</span>
          }
        </ng-template>
      </app-data-table>
    </section>
  `,
  styles: `
    /* bloco entre dois cartões da ficha: o cartão seguinte fica à mesma distância (ux.md §4, leiaute de cartões) */
    :host {
      display: block;
      margin-bottom: var(--app-gap);
    }
    .csm-totals {
      font-size: var(--app-text-sm, inherit);
    }
    .csm-details {
      display: grid;
      grid-template-columns: auto auto;
      gap: 0 var(--app-space-3);
      margin: var(--app-space-2) 0 0;
      font-size: var(--app-text-xs);
      text-align: start;
    }
    .csm-details[hidden] {
      display: none;
    }
    .csm-details dt {
      font-weight: var(--bs-body-font-weight);
      color: var(--bs-secondary-color);
    }
    .csm-details dd {
      margin: 0;
      text-align: end;
    }
    .csm-code {
      font-family: var(--bs-font-monospace);
      word-break: break-all;
    }
  `,
})
export class CreditorStatementMovements {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  protected readonly address = injectCreditorAddress(this.route);
  /** Demonstrativo aberto na ficha (o `:id` da rota; lido na criação, antes da primeira consulta). */
  protected readonly statementId = toSignal(this.route.paramMap.pipe(map((p) => p.get('id') ?? '')), {
    initialValue: this.route.snapshot.paramMap.get('id') ?? '',
  });

  private readonly api = inject(CreditorStatementsApi);
  private readonly session = inject(CreditorSession);
  private readonly writer = injectUrlStateWriter();
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  protected readonly kindOptions = KIND_OPTIONS;
  protected readonly componentLabels = COMPONENT_LABELS;
  /** "As mesmas linhas saem no arquivo de baixas" só para quem baixa o arquivo. */
  protected readonly canExport = computed(() => this.session.has(CreditorPermission.RECONCILIATION_EXPORT));
  protected readonly filters = syncFormWithUrl(inject(FormBuilder).nonNullable.group({ kind: '' as KindParam | '' }),
    { kind: urlParam.choice<KindParam | ''>('tipo', ['', ...(Object.keys(KIND_PARAMS) as KindParam[])]) });
  private readonly kindParam = toSignal(this.filters.controls.kind.valueChanges, { initialValue: this.filters.controls.kind.value });
  protected readonly kind = computed<CreditorMovementKind | null>(() => {
    const k = this.kindParam();
    return k ? KIND_PARAMS[k] : null;
  });

  /** Página pedida e o movimento a achar (da URL ao abrir; depois, da página escolhida ou do link do estorno). */
  private readonly request = linkedSignal<{ id: string; kind: CreditorMovementKind | null }, MovementRequest>({
    source: () => ({ id: this.statementId(), kind: this.kind() }),
    computation: (source, previous) => {
      if (!previous || previous.source.id !== source.id) {
        // ao abrir (ou ao ir para outro demonstrativo pelo link do estorno): página e linha vêm da URL
        const params = this.route.snapshot.queryParamMap;
        return { ...readPageParams(params, PREFIX, DEFAULT_PAGE_SIZE), focus: lineParam(params) };
      }
      // filtro novo: primeira página, sem destaque — salvo o pedido de foco em curso (estorno, UX-01)
      const focus = this.pendingFocus;
      this.pendingFocus = null;
      return { page: 0, size: previous.value.size, focus };
    },
  });
  /** Foco pedido junto com a limpeza do filtro (UX-01): sobrevive à troca do filtro. */
  private pendingFocus: string | null = null;

  protected readonly movements = rxResource({
    params: () => ({ id: this.statementId(), kind: this.kind(), request: this.request() }),
    stream: ({ params }) => this.api.movements(params.id, params.kind, params.request, params.request.focus),
  });
  /** Última página recebida (mantida durante a recarga). */
  private readonly data = linkedSignal<CreditorMovementPage | undefined, CreditorMovementPage | null>({
    source: () => (this.movements.hasValue() ? this.movements.value() : undefined),
    computation: (value, previous) => value ?? (this.movements.status() === 'error' ? null : (previous?.value ?? null)),
  });
  protected readonly rows = computed(() => this.data()?.content ?? []);
  protected readonly totals = computed(() => this.data()?.totals ?? null);
  protected readonly tablePage = computed<TablePage>(() => {
    const d = this.data();
    const r = this.request();
    return { index: d?.page ?? r.page, size: d?.size ?? r.size, total: d?.totalElements ?? 0 };
  });
  /** Linha em destaque (`mov-linha`): o movimento achado pelo `focus`, enquanto estiver na página. */
  private readonly line = signal<string | null>(null);
  protected readonly highlighted = computed(() => {
    const id = this.line();
    return id && this.rows().some((r) => r.id === id) ? id : null;
  });
  /** O movimento pedido não é deste demonstrativo (o servidor ignorou o `focus`). */
  protected readonly notFound = signal(false);
  /** Linhas com "Divisão e código" aberto. */
  private readonly open = signal<ReadonlySet<string>>(new Set());

  protected readonly columns: TableColumn[] = [
    { key: 'title', header: 'Título', mobile: 'title' },
    { key: 'kind', header: 'Tipo', mobile: 'badge' },
    { key: 'date', header: 'Data e meio', mobile: 'meta' },
    { key: 'total', header: 'Valor', align: 'end', mobile: 'meta' },
    { key: 'transfer', header: 'Efeito no repasse', align: 'end', mobile: 'meta' },
    { key: 'fees', header: 'Honorários e comissão', align: 'end' },
    { key: 'situation', header: 'Situação logo depois' },
  ];

  constructor() {
    // resposta com `focus`: a página devolvida passa a ser a da tela, a linha achada fica em destaque e recebe o foco
    effect(() => {
      const d = this.data();
      const r = untracked(this.request);
      if (!d || !this.movements.hasValue()) {
        return;
      }
      untracked(() => {
        if (r.focus) {
          this.line.set(d.focusId);
          this.notFound.set(!d.focusId);
          if (d.focusId) {
            this.focusLine();
          }
        }
        this.writer.write({
          [PREFIX + 'pagina']: d.page > 0 ? String(d.page + 1) : null,
          [PREFIX + 'tamanho']: d.size !== DEFAULT_PAGE_SIZE ? String(d.size) : null,
          [LINE_PARAM]: this.line(),
        });
      });
    });

    // filtro trocado pela pessoa: sai o destaque (o link do estorno troca o filtro com o foco pendente)
    this.filters.controls.kind.valueChanges.pipe(takeUntilDestroyed()).subscribe(() => {
      if (!this.pendingFocus) {
        this.line.set(null);
        this.notFound.set(false);
      }
    });

    // link externo para a mesma ficha (outra página ou linha); as gravações desta tela e o "voltar" já trazem o estado
    const subscription = this.route.queryParamMap.subscribe((params) => {
      if (isUrlStateNavigation(this.router)) {
        return;
      }
      const next = { ...readPageParams(params, PREFIX, DEFAULT_PAGE_SIZE), focus: lineParam(params) };
      const current = untracked(this.request);
      const shown = untracked(this.line);
      if (next.page === current.page && next.size === current.size && next.focus === (current.focus ?? shown)) {
        return;
      }
      this.request.set(next);
    });
    inject(DestroyRef).onDestroy(() => subscription.unsubscribe());
  }

  protected readonly agreement = agreementText;
  protected readonly installmentProgress = installmentProgressText;
  protected readonly commission = commissionText;
  protected readonly totalsLine = totalsText;
  protected readonly isDiscount = isDiscount;
  protected method(m: CreditorMovement): string {
    return m.method ? CREDITOR_PAYMENT_METHOD_LABELS[m.method] : 'Meio não informado';
  }
  protected titleStatus(status: string): string {
    return describeStatus('title', status).label.toLowerCase();
  }
  protected reversedLabel(m: CreditorMovement): string {
    return m.kind === 'DISCOUNT_REVERSAL' ? 'Ver o desconto estornado' : 'Ver o pagamento estornado';
  }

  protected setPage(p: PageRequest): void {
    this.line.set(null);
    this.notFound.set(false);
    this.request.set({ page: Math.max(p.page, 0), size: clampPageSize(p.size), focus: null });
  }

  protected isOpen(id: string): boolean {
    return this.open().has(id);
  }

  protected toggle(id: string): void {
    this.open.update((set) => {
      const next = new Set(set);
      if (!next.delete(id)) {
        next.add(id);
      }
      return next;
    });
  }

  /**
   * Vai até o movimento estornado deste demonstrativo: com filtro de tipo, limpa o filtro (o estornado é de outro tipo);
   * o servidor devolve a página que o contém, e a linha fica em destaque e recebe o foco.
   */
  protected showReversed(id: string): void {
    this.notFound.set(false);
    if (this.filters.controls.kind.value) {
      this.pendingFocus = id;
      this.filters.controls.kind.setValue('');
      return;
    }
    if (this.highlighted() === id) {
      this.focusLine();
      return;
    }
    this.request.update((r) => ({ ...r, focus: id }));
  }

  private focusLine(): void {
    afterNextRender(
      () => {
        const row = this.host.nativeElement.querySelector<HTMLElement>('[aria-current="true"]');
        row?.scrollIntoView?.({ block: 'center' });
        row?.focus({ preventScroll: true });
      },
      { injector: this.injector },
    );
  }
}
