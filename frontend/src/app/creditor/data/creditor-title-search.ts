import { Injectable, effect, inject, untracked } from '@angular/core';
import { CreditorSession } from './creditor-session';

/** Última busca de títulos da pessoa: o termo e os filtros (carteira e situação, que também ficam na URL). */
export interface CreditorTitleSearchState {
  term: string;
  portfolio: string;
  situation: string;
}

/**
 * Última busca da consulta de títulos, para o "voltar" da ficha refazer a mesma busca. Fica <b>só na memória da aba</b>
 * — nunca na URL, em `localStorage`/`sessionStorage` ou no servidor —, porque o termo pode ser um CPF/CNPJ usado como
 * número no credor (SEG-20261205-67). Vale para a pessoa da sessão: some na saída, na troca de pessoa e ao recarregar.
 */
@Injectable({ providedIn: 'root' })
export class CreditorTitleSearchMemory {
  private readonly session = inject(CreditorSession);
  private state: (CreditorTitleSearchState & { userId: string }) | null = null;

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

  read(): CreditorTitleSearchState | null {
    const user = this.session.me()?.userId;
    if (!user || !this.state || this.state.userId !== user) {
      return null;
    }
    const { term, portfolio, situation } = this.state;
    return { term, portfolio, situation };
  }

  remember(search: CreditorTitleSearchState): void {
    const user = this.session.me()?.userId;
    this.state = user && search.term ? { ...search, userId: user } : null;
  }

  /** Filtros da última busca, para o link de volta à lista (sem o termo, que nunca vai na URL). */
  backParams(): Record<string, string> | null {
    const s = this.read();
    if (!s) {
      return null;
    }
    const params: Record<string, string> = {};
    if (s.portfolio) {
      params['carteira'] = s.portfolio;
    }
    if (s.situation) {
      params['situacao'] = s.situation;
    }
    return params;
  }
}
