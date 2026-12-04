import { Injectable, inject } from '@angular/core';
import { Observable, catchError, forkJoin, map, of } from 'rxjs';
import { EntitySource } from '../../../shared/components/entity-picker/entity-picker';
import { NameSource } from '../../../shared/data/name-map';
import { Option } from '../../../shared/models/lookup';
import { isValidCnpj, isValidCpf, isValidDocument, looksLikeAlphanumericCnpjInput, normalizeDocument, onlyDigits } from '../../../shared/validation/document';
import { DebtorsApi } from './debt.api';
import { DebtorView } from './debt.models';

/** Só dígitos e pontuação de CPF/CNPJ: é um documento (completo ou não), nunca um trecho de nome. */
const DOCUMENT_LIKE = /^[\d.\-/\s]+$/;

/** Busca com cara de CNPJ alfanumérico (completo ou não) que não é um CNPJ válido: não consulta e explica. */
export const ALPHANUMERIC_CNPJ_INCOMPLETE = 'CNPJ incompleto ou inválido: confira letras e números. Se for nome, separe as palavras com espaço.';

/**
 * Texto de busca que é documento com letras (CNPJ alfanumérico, issue #41): a forma canônica, quando completo e válido,
 * para consultar por `POST /debtors/lookup` como o numérico; `'invalid'` quando parece CNPJ com letras mas está
 * incompleto ou com dígito verificador errado (nunca vai como nome na URL, decisão 1776); `null` para outro texto.
 */
export function alphanumericDocumentTerm(term: string): string | 'invalid' | null {
  if (isValidCnpj(term) && /[A-Z]/.test(normalizeDocument(term))) {
    return normalizeDocument(term);
  }
  return looksLikeAlphanumericCnpjInput(term) || spacedAlphanumericCnpj(term) ? 'invalid' : null;
}

/**
 * CNPJ com letras digitado com espaços entre os grupos ("12 ABC 345 01DE 36"): só letras, números, separadores da
 * máscara e espaços, e a forma compacta tem o formato do CNPJ alfanumérico. Nunca vai como nome na URL.
 */
function spacedAlphanumericCnpj(term: string): boolean {
  return /^[0-9A-Za-z.\-/\s]+$/.test(term.normalize('NFKC')) && /^(?=.*[A-Z])[0-9A-Z]{12}\d{2}$/.test(normalizeDocument(term));
}

/** Dica do seletor de devedor: a busca por documento só funciona com o número completo (decisão 854). */
export const DEBTOR_SEARCH_PLACEHOLDER = 'Informe o CPF/CNPJ completo ou o nome';

/**
 * Fonte de devedores para seletores. Texto com cara de documento (inclusive CNPJ com letras) só consulta quando é um
 * CPF/CNPJ completo e válido, por `POST /debtors/lookup` (documento fora da URL); parcial ou com dígito
 * verificador errado não consulta nada (nem parcial vai para a URL, que fica em logs de proxy e no
 * histórico) e o seletor explica por que não há resultados (`emptyReason`). Qualquer outro texto é
 * buscado por trecho do nome.
 */
@Injectable({ providedIn: 'root' })
export class DebtorLookup implements EntitySource {
  private readonly api = inject(DebtorsApi);
  readonly placeholder = DEBTOR_SEARCH_PLACEHOLDER;

  search(q: string): Observable<Option[]> {
    const term = q.trim();
    const alphanumeric = alphanumericDocumentTerm(term);
    if (alphanumeric !== null) {
      // CNPJ com letras: o completo e válido vai no corpo do POST, em maiúsculas; o resto não consulta (issue #41)
      return alphanumeric === 'invalid' ? of<Option[]>([]) : this.byDocument(alphanumeric);
    }
    if (term && DOCUMENT_LIKE.test(term)) {
      const digits = onlyDigits(term);
      return isValidDocument(digits) ? this.byDocument(digits) : of<Option[]>([]);
    }
    return this.api.search({ q: term || null }, { page: 0, size: 20 }).pipe(map((page) => page.content.map(debtorOption)));
  }

  private byDocument(document: string): Observable<Option[]> {
    return this.api.lookup(document).pipe(
      map((debtor) => [debtorOption(debtor)]),
      catchError(() => of<Option[]>([])),
    );
  }

  /** Documento incompleto ou com dígito verificador errado não é consultado: diz por quê. */
  emptyReason(q: string): string | null {
    const term = q.trim();
    const alphanumeric = alphanumericDocumentTerm(term);
    if (alphanumeric !== null) {
      return alphanumeric === 'invalid' ? ALPHANUMERIC_CNPJ_INCOMPLETE : null;
    }
    if (!term || !DOCUMENT_LIKE.test(term)) {
      return null;
    }
    const digits = onlyDigits(term);
    if (digits.length < 11) {
      return 'CPF/CNPJ incompleto: a busca por documento precisa dele completo (11 números do CPF ou 14 caracteres do CNPJ).';
    }
    if (digits.length === 11) {
      return isValidCpf(digits) ? null : 'CPF inválido: confira os números. Se for CNPJ, informe os 14 caracteres, com as letras.';
    }
    if (digits.length < 14) {
      return 'CNPJ incompleto: informe os 14 caracteres, com letras e números.';
    }
    if (digits.length === 14) {
      return isValidCnpj(digits) ? null : 'CNPJ inválido: confira letras e números.';
    }
    return 'Documento com caracteres a mais: o CPF tem 11 números e o CNPJ, 14 caracteres.';
  }

  resolve(ids: string[]): Observable<Option[]> {
    return ids.length
      ? forkJoin(
          ids.map((id) =>
            this.api.get(id).pipe(
              map(debtorOption),
              catchError(() => of<Option>({ value: id, label: 'Devedor indisponível' })),
            ),
          ),
        )
      : of<Option[]>([]);
  }
}

export function debtorOption(d: DebtorView): Option {
  return { value: d.id, label: d.maskedDocument ? `${d.name} (${d.maskedDocument})` : d.name };
}

/** Ids por chamada de `GET /debtors/names` (o servidor aceita até 200). */
export const DEBTOR_NAMES_BATCH = 100;

/**
 * Nomes de devedores para tabelas e telas operacionais (sem documento: a coluna de documento,
 * quando existe, é separada). Uma chamada em lote por página (`GET /debtors/names`), aceita também
 * para quem trabalha casos ou a caixa de entrada sem consultar o cadastro de devedores.
 */
@Injectable({ providedIn: 'root' })
export class DebtorNames implements NameSource {
  private readonly api = inject(DebtorsApi);
  readonly batchSize = DEBTOR_NAMES_BATCH;

  resolve(ids: string[]): Observable<Option[]> {
    return ids.length ? this.api.names(ids).pipe(map((list) => list.map((d): Option => ({ value: d.id, label: d.name })))) : of<Option[]>([]);
  }
}
