import { describe, expect, it } from 'vitest';
import { findScreen } from '../../core/onboarding/content/screens';
import { creditorScreenUrl } from './creditor-tour';

describe('creditorScreenUrl', () => {
  it('tira o endereço do credor e acha a mesma tela do endereço neutro', () => {
    expect(creditorScreenUrl('/credor/aurora/marca-x/prestacao-de-contas')).toBe('/credor/aurora/prestacao-de-contas');
    expect(findScreen(creditorScreenUrl('/credor/aurora/marca-x/prestacao-de-contas'))?.key).toBe('creditor.statements');
    expect(findScreen(creditorScreenUrl('/credor/aurora/marca-x/prestacao-de-contas/s1?mov-linha=m1'))?.key)
      .toBe('creditor.statement');
  });

  it('mantém o endereço neutro', () => {
    expect(creditorScreenUrl('/credor/aurora/prestacao-de-contas')).toBe('/credor/aurora/prestacao-de-contas');
    expect(findScreen(creditorScreenUrl('/credor/aurora/prestacao-de-contas'))?.key).toBe('creditor.statements');
  });
});
