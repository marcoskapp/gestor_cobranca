import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { DocumentMask } from './document-mask';

@Component({
  imports: [DocumentMask, ReactiveFormsModule],
  template: `
    <input id="any" [formControl]="any" appDocumentMask />
    <input id="cnpj" [formControl]="cnpj" appDocumentMask="CNPJ" />
    <input id="cpf" [formControl]="cpf" appDocumentMask="CPF" />
  `,
})
class Host {
  readonly any = new FormControl('', { nonNullable: true });
  readonly cnpj = new FormControl('', { nonNullable: true });
  readonly cpf = new FormControl('', { nonNullable: true });
}

function setup() {
  const fixture = TestBed.createComponent(Host);
  fixture.detectChanges();
  const el = fixture.nativeElement as HTMLElement;
  const input = (id: string) => el.querySelector<HTMLInputElement>(`#${id}`)!;
  const type = (id: string, value: string) => {
    input(id).value = value;
    input(id).dispatchEvent(new Event('input'));
  };
  return { fixture, input, type };
}

describe('DocumentMask', () => {
  it('campo de CPF ou CNPJ abre o teclado de texto com maiúsculas; campo só de CPF, o numérico (issue #41)', () => {
    const { input } = setup();
    expect(input('any').getAttribute('inputmode')).toBe('text');
    expect(input('any').getAttribute('autocapitalize')).toBe('characters');
    expect(input('cnpj').getAttribute('inputmode')).toBe('text');
    expect(input('cpf').getAttribute('inputmode')).toBe('numeric');
    expect(input('cpf').getAttribute('autocapitalize')).toBe('off');
    for (const id of ['any', 'cnpj', 'cpf']) {
      expect(input(id).getAttribute('autocorrect'), id).toBe('off');
      expect(input(id).getAttribute('spellcheck'), id).toBe('false');
    }
  });

  it('aplica a máscara com as letras do CNPJ em maiúsculas e atualiza o controle', () => {
    const { fixture, input, type } = setup();
    type('any', '12abc34501de35');
    expect(input('any').value).toBe('12.ABC.345/01DE-35');
    expect(fixture.componentInstance.any.value).toBe('12.ABC.345/01DE-35');
    type('cnpj', '93t7b46950s490');
    expect(fixture.componentInstance.cnpj.value).toBe('93.T7B.469/50S4-90');
    type('cpf', '52998224725');
    expect(fixture.componentInstance.cpf.value).toBe('529.982.247-25');
  });

  it('letra num campo só de CPF fica como digitada, sem a máscara alterar o controle', () => {
    const { fixture, input, type } = setup();
    type('cpf', '529a');
    expect(input('cpf').value).toBe('529a');
    // o controle recebe só o texto digitado (do próprio campo), nunca uma versão sem a letra
    expect(fixture.componentInstance.cpf.value).toBe('529a');
  });
});
