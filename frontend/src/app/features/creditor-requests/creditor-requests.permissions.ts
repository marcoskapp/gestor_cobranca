import { Permission } from '../../core/auth/permission';

/**
 * Permissões da central "Pedidos dos credores" (espelham o `@PreAuthorize` do `CreditorInstructionController` e do
 * `CreditorRequestController`). Quem vê cada tema é decidido no servidor pelo roteamento por tema e local.
 */
export const CREDITOR_REQUESTS_PERMISSIONS = {
  /** Instruções (Portal 3): qualquer permissão que age ou acompanha algum tema. */
  instructions: [
    Permission.CASE_WORK,
    Permission.CASE_MANAGE,
    Permission.DEBT_TITLE_MANAGE,
    Permission.PORTFOLIO_MANAGE,
    Permission.VULNERABILITY_SENSITIVE_VIEW,
    Permission.CREDITOR_REQUEST_MANAGE,
  ],
  /** Mensagens nas contestações (fase C2): os mesmos perfis das contestações. */
  disputeMessages: [Permission.DISPUTE_MANAGE, Permission.DISPUTE_WORK],
  /** A central (qualquer um dos dois). */
  central: [
    Permission.CASE_WORK,
    Permission.CASE_MANAGE,
    Permission.DEBT_TITLE_MANAGE,
    Permission.PORTFOLIO_MANAGE,
    Permission.VULNERABILITY_SENSITIVE_VIEW,
    Permission.CREDITOR_REQUEST_MANAGE,
    Permission.DISPUTE_MANAGE,
    Permission.DISPUTE_WORK,
  ],
} as const;
