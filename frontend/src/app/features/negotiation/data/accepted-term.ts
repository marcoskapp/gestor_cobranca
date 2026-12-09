import { AcceptanceView } from './agreement.models';

/**
 * Termo aceito com o documento completo do devedor (modelo do credor) só é baixado por quem vê dados sem máscara
 * (decisão do responsável de 09/12/2026); o servidor confere de novo e registra a leitura.
 */
export function canDownloadAcceptedTerm(acceptance: AcceptanceView | null | undefined, seesUnmasked: boolean): boolean {
  return !acceptance?.termFullDocument || seesUnmasked;
}

export const FULL_DOCUMENT_TERM_NOTE =
  'Este termo traz o CPF/CNPJ completo do devedor. Só quem vê dados sem máscara pode baixá-lo; se precisar dele, peça a essa pessoa ou a quem administra os perfis.';

export const FULL_DOCUMENT_TERM_SHORT = 'Termo com CPF/CNPJ completo: baixar exige ver dados sem máscara.';
