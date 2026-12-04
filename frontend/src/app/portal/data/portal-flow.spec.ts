import { maskDocument, validDocument } from './portal-flow';

describe('documento do devedor no portal', () => {
  it('mascara CPF e CNPJ enquanto digita', () => {
    expect(maskDocument('52998224725')).toBe('529.982.247-25');
    expect(maskDocument('529982')).toBe('529.982');
    expect(maskDocument('11444777000161')).toBe('11.444.777/0001-61');
    // com letra, é CNPJ: máscara em maiúsculas, sem descartar letras (issue #41)
    expect(maskDocument('abc529')).toBe('AB.C52.9');
    expect(maskDocument('12abc34501de35')).toBe('12.ABC.345/01DE-35');
    // outro caractere: o texto fica como está e a validação acusa
    expect(maskDocument('CNPJ: 12')).toBe('CNPJ: 12');
  });

  it('aceita CNPJ alfanumérico e nunca o transforma em outro documento (issue #41)', () => {
    // CNPJ alfanumérico fictício cujos dígitos, sem as letras, formariam um CPF válido
    expect(maskDocument('93T7B46950S490')).toBe('93.T7B.469/50S4-90');
    expect(validDocument('93T7B46950S490')).toBe(true);
    expect(validDocument('12.ABC.345/01DE-35')).toBe(true);
    expect(validDocument('12.abc.345/01de-35')).toBe(true);
    expect(validDocument('AGZ20E5X000177')).toBe(true);
    expect(validDocument('12ABC34501DE36')).toBe(false);
    expect(validDocument('12ABC34501DE3A')).toBe(false);
  });

  it('confere os dígitos verificadores', () => {
    expect(validDocument('529.982.247-25')).toBe(true);
    expect(validDocument('529.982.247-24')).toBe(false);
    expect(validDocument('111.111.111-11')).toBe(false);
    expect(validDocument('11.444.777/0001-61')).toBe(true);
    expect(validDocument('11.444.777/0001-62')).toBe(false);
    expect(validDocument('123')).toBe(false);
  });
});
