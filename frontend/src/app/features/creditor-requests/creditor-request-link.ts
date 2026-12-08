import { Component, computed, inject, input } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { of } from 'rxjs';
import { AuthService } from '../../core/auth/auth.service';
import { CreditorInstructionsApi } from './creditor-instructions.api';
import { CREDITOR_REQUESTS_PERMISSIONS } from './creditor-requests.permissions';

/**
 * Link "Ver o pedido" para a ficha de um pedido do credor (Portal 3), mostrado só para quem abre o pedido: o servidor
 * responde pela regra de quem vê cada tema (`/openable`, sem registrar abertura). Sem nenhuma permissão da central, nem
 * pergunta; erro ou pedido fora do que a pessoa vê → o link não aparece (nunca "acesso negado").
 */
@Component({
  selector: 'app-creditor-request-link',
  imports: [RouterLink],
  template: `
    @if (openable()) {
      <a [routerLink]="['/pedidos-dos-credores', requestId()]">{{ label() }}</a>
    }
  `,
})
export class CreditorRequestLink {
  readonly requestId = input.required<string>();
  readonly label = input('Ver o pedido');
  private readonly api = inject(CreditorInstructionsApi);
  private readonly allowed = inject(AuthService).hasAnyPermission(CREDITOR_REQUESTS_PERMISSIONS.instructions);
  private readonly check = rxResource({
    params: () => (this.allowed && this.requestId() ? this.requestId() : undefined),
    stream: ({ params }) => (params ? this.api.openable(params) : of(false)),
  });
  protected readonly openable = computed(() => this.check.hasValue() && this.check.value() === true);
}
