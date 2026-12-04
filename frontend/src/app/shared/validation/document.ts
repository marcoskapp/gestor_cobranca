/** Mesmas regras de `shared.domain.Document` do backend (CPF/CNPJ com dígitos verificadores). */

export type DocumentType = 'CPF' | 'CNPJ';

/**
 * O texto tem algo além de dígitos e dos separadores da máscara (`. - /` e espaço). Letra nunca é descartada em silêncio
 * (issue #41): um CNPJ alfanumérico sem as letras pode virar o CPF ou CNPJ de outra pessoa. Quem recebe esse texto o
 * mantém como está, para o servidor recusar.
 */
export function hasNonMaskCharacters(value: string | null | undefined): boolean {
  // \s do JavaScript j\u00E1 cobre NBSP, \p{Zs}, U+2028/2029 e o BOM (mesmo conjunto de Document.DOCUMENT_INPUT)
  return /[^0-9.\-/\s]/.test(value ?? '');
}

export function onlyDigits(value: string | null | undefined): string {
  return (value ?? '').replace(/\D/g, '');
}

export function isValidCpf(value: string): boolean {
  if (hasNonMaskCharacters(value)) {
    return false;
  }
  const cpf = onlyDigits(value);
  if (cpf.length !== 11 || new Set(cpf).size === 1) {
    return false;
  }
  return cpfDigit(cpf, 9, 10) === Number(cpf[9]) && cpfDigit(cpf, 10, 11) === Number(cpf[10]);
}

export function isValidCnpj(value: string): boolean {
  if (hasNonMaskCharacters(value)) {
    return false;
  }
  const cnpj = onlyDigits(value);
  if (cnpj.length !== 14 || new Set(cnpj).size === 1) {
    return false;
  }
  const w1 = [5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2];
  const w2 = [6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2];
  return cnpjDigit(cnpj, w1) === Number(cnpj[12]) && cnpjDigit(cnpj, w2) === Number(cnpj[13]);
}

/** Tipo inferido pelo número de dígitos, como `Document.parse` no backend. */
export function documentType(value: string): DocumentType | null {
  if (hasNonMaskCharacters(value)) {
    return null;
  }
  const digits = onlyDigits(value);
  if (digits.length === 11) {
    return 'CPF';
  }
  if (digits.length === 14) {
    return 'CNPJ';
  }
  return null;
}

export function isValidDocument(value: string): boolean {
  const type = documentType(value);
  return type === 'CPF' ? isValidCpf(value) : type === 'CNPJ' ? isValidCnpj(value) : false;
}

/** Aplica a máscara progressivamente enquanto o usuário digita. */
export function formatDocument(value: string | null | undefined, type?: DocumentType): string {
  if (hasNonMaskCharacters(value)) {
    // com letra, o texto segue como está: a validação acusa e o servidor recusa (nunca vira outro documento)
    return value ?? '';
  }
  const digits = onlyDigits(value);
  const kind = type ?? (digits.length > 11 ? 'CNPJ' : 'CPF');
  if (kind === 'CPF') {
    return applyPattern(digits.slice(0, 11), '###.###.###-##');
  }
  return applyPattern(digits.slice(0, 14), '##.###.###/####-##');
}

/** Forma mascarada para exibição: ***.456.789-** / **.345.678/0001-** */
export function maskDocument(value: string | null | undefined): string {
  const digits = onlyDigits(value);
  if (digits.length === 11) {
    return `***.${digits.slice(3, 6)}.${digits.slice(6, 9)}-**`;
  }
  if (digits.length === 14) {
    return `**.${digits.slice(2, 5)}.${digits.slice(5, 8)}/${digits.slice(8, 12)}-**`;
  }
  return value ?? '';
}

function applyPattern(digits: string, pattern: string): string {
  let result = '';
  let index = 0;
  for (const char of pattern) {
    if (index >= digits.length) {
      break;
    }
    result += char === '#' ? digits[index++] : char;
  }
  return result;
}

function cpfDigit(cpf: string, length: number, startWeight: number): number {
  let sum = 0;
  for (let i = 0; i < length; i++) {
    sum += Number(cpf[i]) * (startWeight - i);
  }
  const mod = (sum * 10) % 11;
  return mod === 10 ? 0 : mod;
}

function cnpjDigit(cnpj: string, weights: number[]): number {
  const sum = weights.reduce((acc, weight, i) => acc + Number(cnpj[i]) * weight, 0);
  const mod = sum % 11;
  return mod < 2 ? 0 : 11 - mod;
}

const ALPHANUMERIC_CNPJ = /^([0-9A-Za-z]{2})(\.?)([0-9A-Za-z]{3})(\.?)([0-9A-Za-z]{3})(\/?)([0-9A-Za-z]{4})(-?)([0-9]{2})$/;

/**
 * O texto inteiro parece um CNPJ alfanumérico (mesmo critério de `DocumentPatterns` no backend, issue #41): 12
 * caracteres alfanuméricos com ao menos uma letra e 2 dígitos, com a pontuação completa da máscara ou com o dígito
 * verificador conferido (módulo 11 sobre o código ASCII − 48). Texto assim é documento: nunca vai como nome na URL.
 */
export function looksLikeAlphanumericCnpj(value: string | null | undefined): boolean {
  const m = ALPHANUMERIC_CNPJ.exec((value ?? '').normalize('NFKC').trim());
  if (!m || !/[A-Za-z]/.test(m[0])) {
    return false;
  }
  // a barra entre os grupos de 8 e 4 caracteres é própria do CNPJ (mesma regra do backend)
  const slashed = !!m[6];
  const canonical = (m[1] + m[3] + m[5] + m[7] + m[9]).toUpperCase();
  return slashed || alphanumericCnpjDigitsMatch(canonical);
}

/** Pedaço de CNPJ com letras sendo digitado: sem espaço, só caracteres da máscara, com letra e ao menos 2 dígitos. */
const ALPHANUMERIC_CNPJ_INPUT = /^[0-9A-Za-z.\-/]{8,18}$/;

/**
 * Texto de busca que pode ser CNPJ com letras, completo ou não (inclusive com dígito verificador errado): nunca vai como
 * nome na URL (decisão 1776). Mais amplo que `looksLikeAlphanumericCnpj`, porque aqui recusar por engano só impede a
 * busca por nome de um termo sem espaço com letras e dígitos (ex.: "R2D2-Store").
 */
export function looksLikeAlphanumericCnpjInput(value: string | null | undefined): boolean {
  const term = (value ?? '').normalize('NFKC').trim();
  return (
    looksLikeAlphanumericCnpj(term) ||
    (ALPHANUMERIC_CNPJ_INPUT.test(term) && /[A-Za-z]/.test(term) && (term.match(/\d/g)?.length ?? 0) >= 2)
  );
}

function alphanumericCnpjDigitsMatch(cnpj: string): boolean {
  const digit = (weights: number[]) => {
    const sum = weights.reduce((acc, w, i) => acc + w * (cnpj.charCodeAt(i) - 48), 0);
    const r = sum % 11;
    return r < 2 ? 0 : 11 - r;
  };
  const w1 = [5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2];
  const w2 = [6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2];
  return digit(w1) === Number(cnpj[12]) && digit(w2) === Number(cnpj[13]);
}
