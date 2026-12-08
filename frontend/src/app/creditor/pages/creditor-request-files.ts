import { CREDITOR_REQUEST_LIMITS, CreditorRequestDocument } from '../data/creditor-requests.models';

export const REQUEST_FILES_ACCEPT = '.pdf,.png,.jpg,.jpeg,application/pdf,image/png,image/jpeg';
const ALLOWED_NAME = /\.(pdf|png|jpe?g)$/i;
const ALLOWED_MIME = ['application/pdf', 'image/png', 'image/jpeg'];

/** Resultado da escolha de arquivos: a lista nova, o aviso dos recusados e se algo entrou. */
export interface PickedFiles {
  files: File[];
  error: string | null;
  changed: boolean;
}

/**
 * Junta os arquivos escolhidos aos já anexados com as regras do servidor (PDF, PNG ou JPEG com conteúdo, até 10 MB e
 * até 5 por envio). O servidor confere de novo e passa cada um pela verificação de segurança.
 */
export function pickRequestFiles(current: readonly File[], list: FileList | null): PickedFiles {
  const picked = Array.from(list ?? []).filter((f) => !current.some((c) => c.name === f.name && c.size === f.size));
  const invalid = picked.filter((f) => f.size === 0 || (!ALLOWED_NAME.test(f.name) && !ALLOWED_MIME.includes(f.type)));
  const valid = picked.filter((f) => !invalid.includes(f));
  const tooLarge = valid.filter((f) => f.size > CREDITOR_REQUEST_LIMITS.fileBytes);
  const accepted = valid.filter((f) => f.size <= CREDITOR_REQUEST_LIMITS.fileBytes);
  const room = CREDITOR_REQUEST_LIMITS.files - current.length;
  const messages: string[] = [];
  if (invalid.length) {
    messages.push(`${invalid.map((f) => f.name).join(', ')}: só PDF, PNG ou JPEG com conteúdo, não anexado.`);
  }
  if (tooLarge.length) {
    messages.push(`${tooLarge.map((f) => f.name).join(', ')}: maior que 10 MB, não anexado.`);
  }
  if (accepted.length > room) {
    messages.push(`No máximo ${CREDITOR_REQUEST_LIMITS.files} documentos por envio.`);
  }
  const added = accepted.slice(0, Math.max(room, 0));
  return { files: [...current, ...added], error: messages.length ? messages.join(' ') : null, changed: added.length > 0 };
}

/** Situação do documento na voz do credor. */
export function requestFileStatus(f: CreditorRequestDocument): string {
  switch (f.status) {
    case 'IN_VERIFICATION':
      return 'em verificação de segurança';
    case 'AVAILABLE':
      return f.notScanned ? 'disponível (sem verificação de vírus)' : 'disponível';
    case 'REJECTED':
      return 'recusado pela verificação de segurança';
    default:
      return 'indisponível';
  }
}
