import { Component, input } from '@angular/core';
import { AppDatePipe } from '../../pipes/date-time.pipe';
import { Icon } from '../icon/icon';

/**
 * Linha do tempo da aplicação (docs/tecnico/desenho/ux.md): lista ordenada (`<ol>`) de fatos, cada um com o dia em
 * `<time datetime>`, um ícone decorativo (`aria-hidden`) e o texto projetado. O leitor de tela lê "lista, N itens" e,
 * em cada item, a data e o texto — o ícone nunca é a única informação.
 *
 * ```html
 * <app-timeline label="Fatos de dezembro de 2026">
 *   <li app-timeline-item date="2026-12-08" icon="cash-coin">Pagamento recebido pela assessoria</li>
 * </app-timeline>
 * ```
 *
 * Hoje usada na ficha "Devedor" do portal do credor (ADR 0020); o histórico do processo jurídico, a ficha do caso e a
 * do acordo ainda têm a própria (migração registrada em docs/negocio/portal-credor-evolucao.md).
 */
@Component({
  selector: 'app-timeline',
  template: `
    <ol class="app-timeline" [attr.aria-label]="label()">
      <ng-content />
    </ol>
  `,
  styles: `
    .app-timeline {
      list-style: none;
      margin: 0;
      padding: 0;
    }
  `,
})
export class Timeline {
  /** Nome da lista para o leitor de tela (ex.: o mês do grupo). */
  readonly label = input<string | null>(null);
}

/** Item da linha do tempo: o elemento é o próprio `<li>` (lista válida para o leitor de tela). */
@Component({
  // eslint-disable-next-line @angular-eslint/component-selector -- o item precisa ser o próprio <li> da lista
  selector: 'li[app-timeline-item]',
  imports: [AppDatePipe, Icon],
  host: { class: 'app-timeline__item', tabindex: '-1' },
  template: `
    <span class="app-timeline__marker"><app-icon [name]="icon()" /></span>
    <div class="app-timeline__body">
      <time class="app-timeline__date" [attr.datetime]="date()">{{ date() | appDate: 'date' }}</time>
      <div class="app-timeline__text"><ng-content /></div>
    </div>
  `,
  styles: `
    :host {
      display: flex;
      gap: var(--app-space-3);
      position: relative;
      padding-bottom: var(--app-space-3);
    }
    :host:focus-visible {
      outline: var(--app-focus-ring);
      outline-offset: 2px;
    }
    :host:not(:last-child)::before {
      content: '';
      position: absolute;
      left: 0.9rem;
      top: 2rem;
      bottom: 0;
      border-left: var(--bs-border-width) solid var(--app-border);
    }
    .app-timeline__marker {
      flex: 0 0 auto;
      display: inline-flex;
      align-items: center;
      justify-content: center;
      width: 1.8rem;
      height: 1.8rem;
      border-radius: 50%;
      background: var(--bs-tertiary-bg);
      color: var(--bs-secondary-color);
    }
    .app-timeline__body {
      min-width: 0;
      flex: 1 1 auto;
    }
    .app-timeline__date {
      display: block;
      font-size: var(--app-text-sm);
      color: var(--bs-secondary-color);
    }
  `,
})
export class TimelineItem {
  /** Dia do fato (ISO `yyyy-mm-dd`). */
  readonly date = input.required<string>();
  /** Ícone decorativo do tipo de fato (nome do sprite). */
  readonly icon = input.required<string>();
}
