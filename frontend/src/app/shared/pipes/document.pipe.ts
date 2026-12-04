import { Pipe, PipeTransform } from '@angular/core';
import { displayDocument, maskDocument } from '../validation/document';

/** Formata CPF/CNPJ. `| document:'masked'` exibe a forma mascarada usada em listagens. */
@Pipe({ name: 'document' })
export class DocumentPipe implements PipeTransform {
  transform(value: string | null | undefined, mode: 'full' | 'masked' = 'full'): string {
    if (!value) {
      return '—';
    }
    if (mode === 'masked') {
      return maskDocument(value);
    }
    // CPF, CNPJ numérico ou alfanumérico (letras nunca descartadas); outro texto segue como está
    return displayDocument(value);
  }
}
