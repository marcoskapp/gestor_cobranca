import { Injectable, effect, inject, untracked } from '@angular/core';
import { CreditorSession } from './creditor-session';

/** Aba, "só os que eu enviei" e página da lista "Meus pedidos" (os mesmos parâmetros da URL dela). */
export type CreditorRequestListParams = Record<string, string>;

/**
 * Último estado da lista "Meus pedidos", para o "voltar" da ficha do pedido e da "Nova instrução" reabrir a mesma aba,
 * o mesmo filtro e a mesma página (como a `CreditorTitleSearchMemory` da consulta de títulos). Só ids de aba e
 * números, nunca dado pessoal; fica na memória da aba e vale para a pessoa da sessão (some na troca de pessoa).
 */
@Injectable({ providedIn: 'root' })
export class CreditorRequestListMemory {
  private readonly session = inject(CreditorSession);
  private state: { params: CreditorRequestListParams; userId: string } | null = null;

  constructor() {
    effect(() => {
      const user = this.session.me()?.userId ?? null;
      untracked(() => {
        if (this.state && this.state.userId !== user) {
          this.state = null;
        }
      });
    });
  }

  remember(params: CreditorRequestListParams): void {
    const user = this.session.me()?.userId;
    this.state = user ? { params: { ...params }, userId: user } : null;
  }

  /** Parâmetros da lista para o link de volta (nulo sem lista visitada nesta sessão). */
  backParams(): CreditorRequestListParams | null {
    const user = this.session.me()?.userId;
    return user && this.state && this.state.userId === user ? { ...this.state.params } : null;
  }
}
