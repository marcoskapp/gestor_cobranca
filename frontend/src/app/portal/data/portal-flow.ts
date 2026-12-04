import { Injectable, inject } from '@angular/core';
import { Router } from '@angular/router';
import { toApiError } from '../../core/http/problem';
import { PortalApi } from './portal.api';
import { SessionGrant } from './portal.models';
import { PortalSession } from './portal-session';
import { formatDocument, isValidDocument } from '../../shared/validation/document';

/** Passos comuns do fluxo do devedor: após entrar, o aviso de privacidade (se pendente) e as dívidas. */
@Injectable({ providedIn: 'root' })
export class PortalFlow {
  private readonly api = inject(PortalApi);
  private readonly session = inject(PortalSession);
  private readonly router = inject(Router);

  enter(slug: string, grant: SessionGrant): void {
    this.session.start(slug, grant);
    this.continue(slug);
  }

  /** Sessão já em memória (entrou ou foi retomada pelo cookie): segue para o aviso de privacidade ou as dívidas. */
  continue(slug: string): void {
    this.api.session().subscribe({
      next: (s) => void this.router.navigate(['/portal', slug, s.privacyAcknowledged ? 'dividas' : 'privacidade']),
      error: () => void this.router.navigate(['/portal', slug, 'privacidade']),
    });
  }

  /** Erro de aviso pendente leva à tela do aviso; devolve verdadeiro se tratou. */
  handlePrivacy(slug: string, error: unknown): boolean {
    if (toApiError(error).code === 'portal.privacy_ack_required') {
      void this.router.navigate(['/portal', slug, 'privacidade']);
      return true;
    }
    return false;
  }
}

/**
 * Máscara de CPF (11 dígitos) ou CNPJ (14 caracteres, numérico ou com letras — issue #41) enquanto digita, em
 * maiúsculas. Mesma regra do restante do sistema (`shared/validation/document`): texto com outro caractere segue como
 * está e a validação acusa.
 */
export function maskDocument(value: string): string {
  return formatDocument(value);
}

/** CPF ou CNPJ (numérico ou alfanumérico) com dígitos verificadores corretos. */
export function validDocument(value: string): boolean {
  return isValidDocument(value);
}
