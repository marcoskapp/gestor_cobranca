/**
 * Mesmas regras de `shared.domain.Document` do backend: CPF (11 dígitos) e CNPJ numérico ou alfanumérico (issue #41:
 * 12 caracteres `[0-9A-Z]` e 2 dígitos verificadores), com dígitos verificadores. Toda regra de documento do frontend
 * vem daqui (inclusive o portal do devedor).
 */

export type DocumentType = 'CPF' | 'CNPJ';

/**
 * O texto tem algo além de dígitos e dos separadores da máscara (`. - /` e espaço) — letra inclusive. Quem tira só os
 * dígitos de um texto (`onlyDigits`) confere isto antes: letra nunca é descartada em silêncio (issue #41), porque um
 * CNPJ alfanumérico sem as letras pode virar o CPF ou CNPJ de outra pessoa.
 */
export function hasNonMaskCharacters(value: string | null | undefined): boolean {
  // \s do JavaScript j\u00E1 cobre NBSP, \p{Zs}, U+2028/2029 e o BOM (mesmo conjunto de Document.DOCUMENT_INPUT)
  return /[^0-9.\-/\s]/.test(value ?? '');
}

export function onlyDigits(value: string | null | undefined): string {
  return (value ?? '').replace(/\D/g, '');
}

/**
 * Forma canônica de um documento digitado (mesmas regras de `Document.parse` no backend, issue #41): largura total e
 * outras formas compatíveis viram ASCII (NFKC), os separadores da máscara (`. - /` e qualquer espaço) saem e as letras
 * a–z vão para maiúsculas. Nada mais é removido nem trocado: rótulo, letra de outro alfabeto ou pontuação estranha
 * continuam no texto e o tornam inválido (nunca descartados).
 */
export function normalizeDocument(value: string | null | undefined): string {
  // \s do JavaScript cobre NBSP, \p{Zs}, U+2028/2029 e o BOM (mesmo conjunto de Document.DOCUMENT_INPUT)
  return (value ?? '')
    .normalize('NFKC')
    .replace(/[.\-/\s]/g, '')
    .replace(/[a-z]/g, (c) => c.toUpperCase());
}

/**
 * CNPJ com letras: cada separador opcional só na sua posição da máscara (`XX.XXX.XXX/XXXX-NN`), como no backend
 * (SEG-20261204-14) — um rótulo com espaço ou pontuação antes de um CPF ("CPF 529…", "CIC 529…") nunca vira CNPJ.
 */
const MASKED_ALPHANUMERIC_CNPJ = /^[0-9A-Za-z]{2}[.\s]?[0-9A-Za-z]{3}[.\s]?[0-9A-Za-z]{3}[/\s]?[0-9A-Za-z]{4}[-\s]?[0-9]{2}$/;

/** Texto com letra fora da gramática da máscara não é documento (nunca é compactado em um). */
function lettersOutOfPlace(value: string | null | undefined): boolean {
  const text = (value ?? '').normalize('NFKC').trim();
  return /[A-Za-z]/.test(text) && !MASKED_ALPHANUMERIC_CNPJ.test(text);
}

/** CPF canônico: 11 dígitos. */
const CPF_FORM = /^\d{11}$/;
/** CNPJ canônico: 12 caracteres `[0-9A-Z]` (numérico ou alfanumérico) e 2 dígitos verificadores. */
const CNPJ_FORM = /^[0-9A-Z]{12}\d{2}$/;

export function isValidCpf(value: string): boolean {
  const cpf = normalizeDocument(value);
  if (!CPF_FORM.test(cpf) || new Set(cpf).size === 1) {
    return false;
  }
  return cpfDigit(cpf, 9, 10) === Number(cpf[9]) && cpfDigit(cpf, 10, 11) === Number(cpf[10]);
}

/** CNPJ numérico ou alfanumérico, com os dígitos verificadores pelo módulo 11 sobre (código ASCII − 48). */
export function isValidCnpj(value: string): boolean {
  if (lettersOutOfPlace(value)) {
    return false;
  }
  const cnpj = normalizeDocument(value);
  if (!CNPJ_FORM.test(cnpj) || new Set(cnpj).size === 1 || isLabeledCpf(cnpj)) {
    return false;
  }
  return cnpjDigitsMatch(cnpj);
}

/**
 * Forma canônica que é um CPF válido com o rótulo "CPF" colado ("CPF 529.982.247-25" vira `CPF52998224725`): tem a
 * forma de CNPJ alfanumérico e às vezes passa no dígito verificador do CNPJ, mas nunca é CNPJ (mesma regra de
 * `Document.parse` no backend).
 */
function isLabeledCpf(canonical: string): boolean {
  const m = /^CPF(\d{11})$/.exec(canonical);
  return !!m && isValidCpf(m[1]);
}

/** Tipo inferido pela forma canônica, como `Document.parse` no backend: 11 dígitos é CPF; 14 caracteres, CNPJ. */
export function documentType(value: string): DocumentType | null {
  if (lettersOutOfPlace(value)) {
    return null;
  }
  const canonical = normalizeDocument(value);
  if (CPF_FORM.test(canonical)) {
    return 'CPF';
  }
  if (CNPJ_FORM.test(canonical) && !isLabeledCpf(canonical)) {
    return 'CNPJ';
  }
  return null;
}

export function isValidDocument(value: string): boolean {
  const type = documentType(value);
  return type === 'CPF' ? isValidCpf(value) : type === 'CNPJ' ? isValidCnpj(value) : false;
}

/** A forma canônica tem letra (A–Z): só pode ser CNPJ alfanumérico. */
export function hasDocumentLetters(value: string | null | undefined): boolean {
  return /[A-Z]/.test(normalizeDocument(value));
}

/**
 * Aplica a máscara progressivamente enquanto o usuário digita, em maiúsculas: `###.###.###-##` (CPF, só dígitos) ou
 * `XX.XXX.XXX/XXXX-NN` (CNPJ, com letras nas 12 primeiras posições). Com letra, o tipo é CNPJ. Texto com caractere
 * fora de `[0-9A-Za-z]` e dos separadores segue como está (a validação acusa e o servidor recusa) — e com letra também
 * não se corta o que passar de 14 caracteres: nada é descartado em silêncio (issue #41).
 */
export function formatDocument(value: string | null | undefined, type?: DocumentType): string {
  const canonical = normalizeDocument(value);
  if (/[^0-9A-Z]/.test(canonical)) {
    return value ?? '';
  }
  const letters = /[A-Z]/.test(canonical);
  const kind = type ?? (letters || canonical.length > 11 ? 'CNPJ' : 'CPF');
  if (kind === 'CPF') {
    // CPF tem só números: com letra, o texto segue como está e a validação explica
    return letters ? (value ?? '') : applyPattern(canonical.slice(0, 11), '###.###.###-##');
  }
  if (letters && canonical.length > 14) {
    return value ?? '';
  }
  return applyPattern(canonical.slice(0, 14), '##.###.###/####-##');
}

/**
 * Forma mascarada para exibição: ***.456.789-** / **.345.678/0001-** — no CNPJ alfanumérico as letras ficam nas mesmas
 * posições (12ABC34501DE35 vira **.ABC.345/01DE-**), como `Document.masked()` no backend. Outro texto segue como está.
 */
export function maskDocument(value: string | null | undefined): string {
  const canonical = normalizeDocument(value);
  if (CPF_FORM.test(canonical)) {
    return `***.${canonical.slice(3, 6)}.${canonical.slice(6, 9)}-**`;
  }
  if (CNPJ_FORM.test(canonical)) {
    return `**.${canonical.slice(2, 5)}.${canonical.slice(5, 8)}/${canonical.slice(8, 12)}-**`;
  }
  return value ?? '';
}

/**
 * Forma completa formatada para exibição de um documento já conhecido (CPF ou CNPJ, numérico ou alfanumérico); outro
 * texto segue como está.
 */
export function displayDocument(value: string | null | undefined): string {
  const type = documentType(value ?? '');
  return type ? formatDocument(value, type) : (value ?? '');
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
  if (isLabeledCpf(canonical)) {
    return false;
  }
  return slashed || cnpjDigitsMatch(canonical);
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

/**
 * Dígitos verificadores do CNPJ (numérico ou alfanumérico, em maiúsculas): módulo 11 sobre (código ASCII − 48) com os
 * pesos do CNPJ — num dígito, o código − 48 é o próprio dígito; "A" vale 17.
 */
function cnpjDigitsMatch(cnpj: string): boolean {
  const digit = (weights: number[]) => {
    const sum = weights.reduce((acc, w, i) => acc + w * (cnpj.charCodeAt(i) - 48), 0);
    const r = sum % 11;
    return r < 2 ? 0 : 11 - r;
  };
  const w1 = [5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2];
  const w2 = [6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2];
  return digit(w1) === Number(cnpj[12]) && digit(w2) === Number(cnpj[13]);
}
