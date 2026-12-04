import { FormControl, FormGroup } from '@angular/forms';
import {
  displayDocument,
  documentType,
  formatDocument,
  isValidCnpj,
  isValidCpf,
  isValidDocument,
  looksLikeAlphanumericCnpj,
  looksLikeAlphanumericCnpjInput,
  maskDocument,
  normalizeDocument,
} from './document';
import { errorMessage } from './error-messages';
import { AppValidators } from './validators';
import { safeReturnUrl } from '../../core/auth/return-url';
import { tokenLifetimeMs, renewalDelayMs } from '../../core/auth/token-lifetime';
import { fakeJwt } from '../../../testing/auth-fixtures';

describe('documentos (mesmas regras de shared.domain.Document)', () => {
  it('rótulo com espaço ou pontuação antes do número nunca vira CNPJ com letras (SEG-20261204-14)', () => {
    for (const label of ['CPF ', 'CIC ', 'DOC ', 'NIT ', 'C.P.F. ']) {
      expect(isValidCnpj(label + '529.982.247-25')).toBe(false);
    }
    for (const ok of ['12 ABC 345 0001 88', '12.abc.345/0001-88', '12ABC345000188']) {
      expect(isValidCnpj(ok)).toBe(true);
    }
  });

  it('reconhece CNPJ alfanumérico como documento, com o mesmo critério do backend (issue #41)', () => {
    expect(looksLikeAlphanumericCnpj('12ABC34501DE35')).toBe(true);
    expect(looksLikeAlphanumericCnpj(' 12abc34501de35 ')).toBe(true);
    // pontuação completa: reconhecido mesmo com o dígito verificador errado
    expect(looksLikeAlphanumericCnpj('12.ABC.345/01DE-36')).toBe(true);
    // sem pontuação e com DV errado, só números ou nome: não é CNPJ alfanumérico
    expect(looksLikeAlphanumericCnpj('12ABC34501DE36')).toBe(false);
    expect(looksLikeAlphanumericCnpj('11222333000181')).toBe(false);
    expect(looksLikeAlphanumericCnpj('Maria da Silva')).toBe(false);
    // barra presente: reconhecido mesmo com DV errado
    expect(looksLikeAlphanumericCnpj('12ABC345/01DE-36')).toBe(true);
  });

  it('na busca, pedaço de CNPJ com letras nunca vira busca por nome (decisão 1776)', () => {
    expect(looksLikeAlphanumericCnpjInput('12ABC34501DE')).toBe(true);
    expect(looksLikeAlphanumericCnpjInput('12ABC34501DE36')).toBe(true);
    expect(looksLikeAlphanumericCnpjInput('Loja 24h')).toBe(false);
    expect(looksLikeAlphanumericCnpjInput('3M')).toBe(false);
    expect(looksLikeAlphanumericCnpjInput('Maria')).toBe(false);
  });

  it('não descarta letras: CNPJ alfanumérico nunca vira outro documento (issue #41)', () => {
    // CNPJ alfanumérico fictício cujos dígitos, sem as letras, formariam um CPF válido
    expect(isValidCpf('93T7B46950S490')).toBe(false);
    expect(isValidCnpj('93T7B46950S490')).toBe(true);
    expect(documentType('93T7B46950S490')).toBe('CNPJ');
    expect(formatDocument('93T7B46950S490')).toBe('93.T7B.469/50S4-90');
    expect(normalizeDocument('93T7B46950S490')).toBe('93T7B46950S490');
    // espaço estreito (U+202F) e BOM (U+FEFF) aceitos como no backend
    expect(isValidCpf(String.fromCharCode(0xfeff) + '529.982.247' + String.fromCharCode(0x202f) + '25')).toBe(true);
    expect(formatDocument('529.982.247-25\u00A0')).toBe('529.982.247-25');
  });

  it('valida CPF pelos dígitos verificadores', () => {
    expect(isValidCpf('529.982.247-25')).toBe(true);
    expect(isValidCpf('52998224726')).toBe(false);
    expect(isValidCpf('111.111.111-11')).toBe(false);
    expect(isValidCpf('123')).toBe(false);
  });

  it('valida CNPJ pelos dígitos verificadores', () => {
    expect(isValidCnpj('11.222.333/0001-81')).toBe(true);
    expect(isValidCnpj('11222333000182')).toBe(false);
    expect(isValidCnpj('00000000000000')).toBe(false);
  });

  it('formata e mascara', () => {
    expect(formatDocument('52998224725')).toBe('529.982.247-25');
    expect(formatDocument('11222333000181')).toBe('11.222.333/0001-81');
    expect(formatDocument('1122233', 'CNPJ')).toBe('11.222.33');
    expect(maskDocument('52998224725')).toBe('***.982.247-**');
    expect(maskDocument('11222333000181')).toBe('**.222.333/0001-**');
  });

  it('aceita CNPJ alfanumérico com o dígito verificador pelo código ASCII − 48 (issue #41)', () => {
    for (const cnpj of ['12ABC34501DE35', 'AGZ20E5X000177', '93T7B46950S490', '12IBC34501DI43']) {
      expect(isValidCnpj(cnpj), cnpj).toBe(true);
      expect(isValidDocument(cnpj), cnpj).toBe(true);
    }
    // com máscara, minúsculas e largura total: mesma forma canônica do backend
    expect(isValidCnpj('12.ABC.345/01DE-35')).toBe(true);
    expect(isValidCnpj('12.abc.345/01de-35')).toBe(true);
    expect(isValidCnpj('１２ＡＢＣ３４５０１ＤＥ３５')).toBe(true);
    expect(normalizeDocument(' 12.abc.345/01de-35 ')).toBe('12ABC34501DE35');
    // dígito verificador errado ou letra nas 2 últimas posições
    expect(isValidCnpj('12ABC34501DE36')).toBe(false);
    expect(isValidCnpj('12ABC34501DE3A')).toBe(false);
    expect(documentType('12ABC34501DE3A')).toBeNull();
    // outro caractere nunca é descartado: rótulo, letra de outro alfabeto, pontuação estranha
    expect(isValidCnpj('CNPJ 12ABC34501DE35')).toBe(false);
    expect(isValidCnpj('12ÁBC34501DE35')).toBe(false);
    expect(isValidCnpj('12ΑBC34501DE35')).toBe(false); // alfa grego
    expect(isValidCnpj('12ABC34501DE#35')).toBe(false);
    expect(isValidCnpj('AAAAAAAAAAAAAA')).toBe(false);
    // CPF continua só com dígitos
    expect(isValidCpf('529.982.247-2A')).toBe(false);
    expect(documentType('5299822472A')).toBeNull();
  });

  it('formata e mascara o CNPJ alfanumérico em maiúsculas, sem perder letras', () => {
    expect(formatDocument('12abc34501de35')).toBe('12.ABC.345/01DE-35');
    expect(formatDocument('12.ABC.345/01DE-35')).toBe('12.ABC.345/01DE-35');
    // enquanto digita: a letra já define o tipo CNPJ
    expect(formatDocument('12a')).toBe('12.A');
    expect(formatDocument('12ABC3450')).toBe('12.ABC.345/0');
    expect(formatDocument('ag', 'CNPJ')).toBe('AG');
    // campo só de CPF: letra fica como digitada, para a validação explicar
    expect(formatDocument('529a', 'CPF')).toBe('529a');
    // caractere fora da máscara ou letra além de 14 caracteres: o texto segue como está
    expect(formatDocument('12ÁBC')).toBe('12ÁBC');
    expect(formatDocument('12ABC34501DE35X')).toBe('12ABC34501DE35X');
    expect(maskDocument('12ABC34501DE35')).toBe('**.ABC.345/01DE-**');
    expect(maskDocument('agz20e5x000177')).toBe('**.Z20.E5X/0001-**');
    expect(maskDocument('12ABC34501DE3A')).toBe('12ABC34501DE3A');
    expect(displayDocument('12IBC34501DI43')).toBe('12.IBC.345/01DI-43');
    expect(displayDocument('52998224725')).toBe('529.982.247-25');
    expect(displayDocument('texto')).toBe('texto');
  });

  it('CPF válido com o rótulo "CPF" colado nunca vira CNPJ alfanumérico (paridade com Document.parse)', () => {
    // procura um CPF válido cujo "CPF" + número passe no dígito verificador do CNPJ (sem fixar um CPF que pareça real)
    const cpfDv = (base: string, len: number) => {
      let sum = 0;
      for (let i = 0; i < len; i++) {
        sum += Number(base[i]) * (len + 1 - i);
      }
      const mod = (sum * 10) % 11;
      return mod === 10 ? 0 : mod;
    };
    const cnpjDvOk = (c: string) => {
      const d = (w: number[]) => {
        const r = w.reduce((acc, x, i) => acc + x * (c.charCodeAt(i) - 48), 0) % 11;
        return r < 2 ? 0 : 11 - r;
      };
      return d([5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2]) === Number(c[12]) && d([6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2]) === Number(c[13]);
    };
    let labeled: string | null = null;
    // os casos se concentram em algumas faixas de número: percorre o espaço todo em saltos
    for (let n = 1; n < 1_000_000_000 && !labeled; n += 7919) {
      const base = String(n).padStart(9, '0');
      const first = cpfDv(base, 9);
      const cpf = base + first + cpfDv(base + first, 10);
      if (isValidCpf(cpf) && cnpjDvOk('CPF' + cpf)) {
        labeled = cpf;
      }
    }
    expect(labeled).not.toBeNull();
    const cpf = labeled!;
    expect(isValidCnpj('CPF' + cpf)).toBe(false);
    expect(isValidCnpj('cpf ' + cpf)).toBe(false);
    expect(isValidDocument('CPF ' + cpf)).toBe(false);
    expect(documentType('CPF' + cpf)).toBeNull();
    expect(looksLikeAlphanumericCnpj('CPF' + cpf)).toBe(false);
  });

  it('CPF em largura total é aceito (NFKC antes de tudo)', () => {
    expect(isValidCpf('５２９９８２２４７２５')).toBe(true);
    expect(documentType('５２９．９８２．２４７－２５')).toBe('CPF');
  });

  it('validador de documento explica letras sem jargão', () => {
    const any = new FormControl('12.ABC.345/01DE-35', [AppValidators.document()]);
    expect(any.valid).toBe(true);
    any.setValue('12ABC34501DE36');
    expect(errorMessage(any.errors)).toBe('CNPJ inválido: confira letras e números.');
    any.setValue('12ABC34501DE3A');
    expect(errorMessage(any.errors)).toBe('CNPJ inválido: confira letras e números.');
    any.setValue('529.982.247-24');
    expect(errorMessage(any.errors)).toBe('CPF/CNPJ inválido: verifique os dígitos.');
    any.setValue('CPF: 529.982.247-25');
    expect(errorMessage(any.errors)).toBe('Use só letras, números, ponto, barra e traço.');
    const cnpj = new FormControl('93T7B46950S490', [AppValidators.document('CNPJ')]);
    expect(cnpj.valid).toBe(true);
    const cpf = new FormControl('93T7B46950S490', [AppValidators.document('CPF')]);
    expect(errorMessage(cpf.errors)).toBe('CPF tem só números: apague as letras.');
  });

  it('validador de documento', () => {
    const control = new FormControl('11.222.333/0001-80', [AppValidators.document('CNPJ')]);
    expect(control.hasError('document')).toBe(true);
    control.setValue('11.222.333/0001-81');
    expect(control.valid).toBe(true);
  });
});

describe('política de senha (PasswordPolicy)', () => {
  const validator = AppValidators.password(() => ({ name: 'Maria Silva', email: 'maria.op@teste.com' }));
  const check = (value: string) => validator(new FormControl(value));

  it('exige 12 caracteres e 3 tipos', () => {
    expect(check('Curta#1')).toEqual({ passwordTooShort: { min: 12 } });
    expect(check('somenteminusculas')).toEqual({ passwordWeak: true });
    expect(check('Cobranca#2026x')).toBeNull();
  });

  it('rejeita repetição e dados pessoais', () => {
    expect(check('Aa1Aa1Aa1Aa1')).toEqual({ passwordCommon: true });
    expect(check('Silva#2026abc')).toEqual({ passwordPersonal: { source: 'nome' } });
    expect(check('xMaria.op#2026')).toEqual({ passwordPersonal: { source: 'e-mail' } });
  });

  it('notBlank rejeita apenas espaços', () => {
    expect(AppValidators.notBlank(new FormControl('   '))).toEqual({ required: true });
    expect(AppValidators.notBlank(new FormControl('a'))).toBeNull();
  });
});

describe('rota de retorno', () => {
  it('aceita apenas caminhos internos', () => {
    expect(safeReturnUrl('/admin/usuarios?page=1')).toBe('/admin/usuarios?page=1');
    expect(safeReturnUrl('https://evil.example')).toBe('/');
    expect(safeReturnUrl('//evil.example')).toBe('/');
    expect(safeReturnUrl('/\\evil.example')).toBe('/');
    expect(safeReturnUrl('/login/mfa')).toBe('/');
    expect(safeReturnUrl(null)).toBe('/');
  });
});

describe('tempo de vida do token', () => {
  it('usa exp - iat do JWT e renova 60 s antes', () => {
    expect(tokenLifetimeMs(fakeJwt(600), null)).toBe(600_000);
    expect(renewalDelayMs(600_000)).toBe(540_000);
    expect(renewalDelayMs(30_000)).toBe(10_000);
  });

  it('recorre a accessTokenExpiresAt quando o token não traz as claims', () => {
    const now = Date.UTC(2026, 0, 1);
    expect(tokenLifetimeMs('opaco', new Date(now + 120_000).toISOString(), now)).toBe(120_000);
    expect(tokenLifetimeMs('opaco', null, now)).toBe(0);
  });
});

describe('intervalo de datas (dateRange)', () => {
  const range = (from: unknown, to: unknown) =>
    new FormGroup({ from: new FormControl(from), to: new FormControl(to) }, { validators: AppValidators.dateRange('from', 'to') });

  it('aceita LocalDate ISO (ngbDatepicker) e Date (Material)', () => {
    expect(range('2026-10-02', '2026-10-01').hasError('dateRange')).toBe(true);
    expect(range('2026-10-01', '2026-10-01').hasError('dateRange')).toBe(false);
    expect(range(new Date(2026, 9, 2), new Date(2026, 9, 1)).hasError('dateRange')).toBe(true);
  });

  it('ignora vazio e texto ainda não reconhecido como data', () => {
    expect(range('2026-10-02', null).hasError('dateRange')).toBe(false);
    expect(range('2026-10-02', '01/10').hasError('dateRange')).toBe(false);
  });
});
