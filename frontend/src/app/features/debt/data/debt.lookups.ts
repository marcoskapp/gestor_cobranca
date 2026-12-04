import { Injectable, inject } from '@angular/core';
import { Observable, catchError, forkJoin, map, of } from 'rxjs';
import { EntitySource } from '../../../shared/components/entity-picker/entity-picker';
import { NameSource } from '../../../shared/data/name-map';
import { Option } from '../../../shared/models/lookup';
import { isValidCnpj, isValidCpf, isValidDocument, looksLikeAlphanumericCnpjInput, onlyDigits } from '../../../shared/validation/document';
import { DebtorsApi } from './debt.api';
import { DebtorView } from './debt.models';

/** Só dígitos e pontuação de CPF/CNPJ: é um documento (completo ou não), nunca um trecho de nome. */
const DOCUMENT_LIKE = /^[\d.\-/\s]+$/;

/** Dica do seletor de devedor: a busca por documento só funciona com o número completo (decisão 854). */
export const DEBTOR_SEARCH_PLACEHOLDER = 'Informe o CPF/CNPJ completo ou o nome';

/**
 * Fonte de devedores para seletores. Texto com cara de documento só consulta quando é um CPF/CNPJ
 * completo e válido, por `POST /debtors/lookup` (documento fora da URL); parcial ou com dígito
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
    if (looksLikeAlphanumericCnpjInput(term)) {
      // CNPJ com letras: nunca vai como nome na URL (issue #41); o cadastro só o aceita depois da fatia C
      return of<Option[]>([]);
    }
    if (term && DOCUMENT_LIKE.test(term)) {
      const digits = onlyDigits(term);
      return isValidDocument(digits)
        ? this.api.lookup(digits).pipe(
            map((debtor) => [debtorOption(debtor)]),
            catchError(() => of<Option[]>([])),
          )
        : of<Option[]>([]);
    }
    return this.api.search({ q: term || null }, { page: 0, size: 20 }).pipe(map((page) => page.content.map(debtorOption)));
  }

  /** Documento incompleto ou com dígito verificador errado não é consultado: diz por quê. */
  emptyReason(q: string): string | null {
    const term = q.trim();
    if (looksLikeAlphanumericCnpjInput(term)) {
      return 'CNPJ com letras ainda não é aceito pelo sistema.';
    }
    if (!term || !DOCUMENT_LIKE.test(term)) {
      return null;
    }
    const digits = onlyDigits(term);
    if (digits.length < 11) {
      return 'CPF/CNPJ incompleto: a busca por documento precisa do número completo (11 dígitos do CPF ou 14 do CNPJ).';
    }
    if (digits.length === 11) {
      return isValidCpf(digits) ? null : 'CPF inválido: confira os dígitos. Se for CNPJ, informe os 14 dígitos.';
    }
    if (digits.length < 14) {
      return 'CNPJ incompleto: informe os 14 dígitos.';
    }
    if (digits.length === 14) {
      return isValidCnpj(digits) ? null : 'CNPJ inválido: confira os dígitos.';
    }
    return 'Número com dígitos a mais: o CPF tem 11 dígitos e o CNPJ, 14.';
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
