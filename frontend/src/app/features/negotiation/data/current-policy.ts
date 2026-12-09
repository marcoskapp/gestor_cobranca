import { PolicyView } from './negotiation.models';

/**
 * Versão que representa a política do credor nos atalhos de outras telas (ficha do credor, portal de
 * autonegociação): a vigente hoje; sem ela, a próxima publicada; depois o rascunho; por fim, a última versão.
 * A vigência inclui o último dia (`effectiveTo`), como no servidor (`CollectionPolicy`).
 */
export function currentPolicy(policies: readonly PolicyView[], today: string): PolicyView | null {
  const byVersion = [...policies].sort((a, b) => b.version - a.version);
  return (
    byVersion.find((p) => inForce(p, today)) ??
    byVersion.find((p) => upcoming(p, today)) ??
    byVersion.find((p) => p.status === 'DRAFT') ??
    byVersion[0] ??
    null
  );
}

/** Situação da versão escolhida por `currentPolicy`, em texto curto para o atalho. */
export function currentPolicyHint(policy: PolicyView, today: string): string {
  if (inForce(policy, today)) {
    return 'Vigente';
  }
  if (upcoming(policy, today)) {
    return 'Publicada, com vigência a começar';
  }
  return policy.status === 'DRAFT' ? 'Rascunho, ainda não publicada' : 'Sem vigência';
}

function published(p: PolicyView): boolean {
  return p.status === 'PUBLISHED' && !p.retiredAt && p.effectiveFrom !== null;
}

function inForce(p: PolicyView, today: string): boolean {
  return published(p) && p.effectiveFrom! <= today && (p.effectiveTo === null || p.effectiveTo >= today);
}

function upcoming(p: PolicyView, today: string): boolean {
  return published(p) && p.effectiveFrom! > today;
}
