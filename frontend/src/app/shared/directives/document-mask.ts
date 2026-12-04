import { Directive, ElementRef, inject, input } from '@angular/core';
import { NgControl } from '@angular/forms';
import { DocumentType, formatDocument } from '../validation/document';

/**
 * Máscara de CPF/CNPJ enquanto o usuário digita (`<input appDocumentMask="CNPJ">`). O valor do
 * controle fica formatado, com as letras do CNPJ alfanumérico em maiúsculas; o backend normaliza
 * (`Document.parse`). Teclado de texto com maiúsculas automáticas, porque o CNPJ pode ter letras
 * (issue #41); campo só de CPF (`appDocumentMask="CPF"`) continua com o teclado numérico.
 */
@Directive({
  selector: 'input[appDocumentMask]',
  host: {
    autocomplete: 'off',
    spellcheck: 'false',
    autocorrect: 'off',
    '[attr.inputmode]': "type() === 'CPF' ? 'numeric' : 'text'",
    '[attr.autocapitalize]': "type() === 'CPF' ? 'off' : 'characters'",
    '(input)': 'onInput()',
  },
})
export class DocumentMask {
  readonly type = input<DocumentType | '' | undefined>(undefined, { alias: 'appDocumentMask' });
  private readonly element = inject<ElementRef<HTMLInputElement>>(ElementRef);
  private readonly control = inject(NgControl, { optional: true, self: true });

  protected onInput(): void {
    const el = this.element.nativeElement;
    const formatted = formatDocument(el.value, this.type() || undefined);
    if (formatted !== el.value) {
      el.value = formatted;
      this.control?.control?.setValue(formatted, { emitEvent: true });
    }
  }
}
