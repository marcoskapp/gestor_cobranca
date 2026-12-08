import { Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { map } from 'rxjs';
import { AuthService } from '../../core/auth/auth.service';
import { PageHeader } from '../../shared/components/page-header/page-header';
import { CreditorInstructionsList } from './creditor-instructions-list';
import { CreditorRequestsPage } from './creditor-requests-page';
import { CREDITOR_REQUESTS_PERMISSIONS } from './creditor-requests.permissions';

/** Tema da conversa da contestação (fase C2): a central mostra a fila das mensagens nas contestações. */
export const DISPUTE_MESSAGE_THEME = 'DISPUTE_MESSAGE';

/**
 * Central "Pedidos dos credores" (Portal 3): as instruções que as pessoas dos credores enviaram pelo portal, por tema,
 * local e situação, e — com `?tema=DISPUTE_MESSAGE` — as mensagens nas contestações (fase C2). Cada um vê só os temas em
 * que age ou acompanha (o servidor decide; "Situação do devedor" só o Compliance). Filtros na URL (`tema`, `local`,
 * `situacao`, `credor`, `minhas`, `vencidas`); "Minhas pendências" já gera esses parâmetros.
 */
@Component({
  selector: 'app-creditor-requests-central',
  imports: [RouterLink, CreditorInstructionsList, CreditorRequestsPage, PageHeader],
  template: `
    <app-page-header title="Pedidos dos credores"
                     subtitle="Instruções e mensagens que os credores enviaram pelo portal. Cada pedido mostra o prazo e o que fazer." />
    @if (canInstructions() && canDisputeMessages()) {
      <nav class="nav nav-tabs mb-3 app-scroll-x" aria-label="Tipo de pedido">
        <a class="nav-link" [routerLink]="[]" [queryParams]="{}" [class.active]="!disputeMessages()"
           [attr.aria-current]="!disputeMessages() ? 'page' : null">Instruções</a>
        <a class="nav-link" [routerLink]="[]" [queryParams]="{ tema: disputeTheme }" [class.active]="disputeMessages()"
           [attr.aria-current]="disputeMessages() ? 'page' : null">Mensagens nas contestações</a>
      </nav>
    }
    @if (disputeMessages()) {
      <app-creditor-requests-page [embedded]="true" />
    } @else {
      <app-creditor-instructions-list />
    }
  `,
})
export class CreditorRequestsCentral {
  private readonly auth = inject(AuthService);
  private readonly route = inject(ActivatedRoute);
  protected readonly disputeTheme = DISPUTE_MESSAGE_THEME;
  protected readonly canInstructions = computed(() => this.auth.hasAnyPermission(CREDITOR_REQUESTS_PERMISSIONS.instructions));
  protected readonly canDisputeMessages = computed(() => this.auth.hasAnyPermission(CREDITOR_REQUESTS_PERMISSIONS.disputeMessages));
  private readonly theme = toSignal(this.route.queryParamMap.pipe(map((q) => q.get('tema'))),
    { initialValue: this.route.snapshot.queryParamMap.get('tema') });
  /** Fila das mensagens nas contestações: pedida na URL, ou a única que a pessoa pode ver. */
  protected readonly disputeMessages = computed(() =>
    this.canDisputeMessages() && (this.theme() === DISPUTE_MESSAGE_THEME || !this.canInstructions()));
}
