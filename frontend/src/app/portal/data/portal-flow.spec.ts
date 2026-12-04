import { maskDocument, validDocument } from './portal-flow';

describe('documento do devedor no portal', () => {
  it('mascara CPF e CNPJ enquanto digita', () => {
    expect(maskDocument('52998224725')).toBe('529.982.247-25');
    expect(maskDocument('529982')).toBe('529.982');
    expect(maskDocument('11444777000161')).toBe('11.444.777/0001-61');
    // com letra o texto fica como está (issue #41): nunca descartar letras
    expect(maskDocument('abc529')).toBe('abc529');
  });

  it('nunca transforma CNPJ alfanumérico em outro documento (issue #41)', () => {
    // CNPJ alfanumérico fictício cujos dígitos, sem as letras, formariam um CPF válido
    expect(maskDocument('93T7B46950S490')).toBe('93T7B46950S490');
    expect(validDocument('93T7B46950S490')).toBe(false);
    expect(validDocument('12.ABC.345/01DE-35')).toBe(false);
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
