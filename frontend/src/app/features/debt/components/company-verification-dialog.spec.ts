import { TestBed } from '@angular/core/testing';
import { button, setup, text } from '../../../../testing/component-harness';
import { provideBootstrapDefaults } from '../../../core/config/bootstrap.config';
import { provideBootstrapComponentDefaults } from '../../../core/config/bootstrap-components.config';
import { DIALOG_DATA, DialogRef } from '../../../shared/dialog/dialog-ref';
import { CompanyVerificationDialog, CompanyVerificationDialogData, parseScore } from './company-verification-dialog';

const URL = '/api/v1/debtors/d-1/company-qualification/verifications';

describe('CompanyVerificationDialog (registrar verificação da empresa)', () => {
  const close = vi.fn();
  afterEach(() => vi.clearAllMocks());

  function open(data: Partial<CompanyVerificationDialogData> = {}) {
    const h = setup(CompanyVerificationDialog, ['DEBTOR_QUALIFY'], 'u-1', [
      provideBootstrapDefaults(),
      provideBootstrapComponentDefaults(),
      { provide: DIALOG_DATA, useValue: { debtorId: 'd-1', today: '2026-12-02', ...data } },
      { provide: DialogRef, useValue: { close } },
    ]);
    const f = TestBed.createComponent(CompanyVerificationDialog);
    f.detectChanges();
    return { h, f, form: f.componentInstance['form'] };
  }

  const options = (el: HTMLElement, index: number) =>
    [...el.querySelectorAll('select')[index].querySelectorAll('option')].filter((o) => !o.disabled).map((o) => o.textContent?.trim());

  it('nota aceita vírgula ou ponto, de 0 a 10 com uma casa', () => {
    expect(parseScore('7,5')).toBe(7.5);
    expect(parseScore(' 8 ')).toBe(8);
    expect(parseScore('0,0')).toBe(0);
    expect(parseScore('10')).toBe(10);
    expect(parseScore('10,1')).toBeNull();
    expect(parseScore('7,55')).toBeNull();
    expect(parseScore('abc')).toBeNull();
    expect(parseScore('')).toBeNull();
  });

  it('mostra a empresa no topo com o CNPJ mascarado da ficha', () => {
    const { f } = open({ companyName: 'Comercial Aurora Ltda', maskedDocument: '12.***.***/0001-**' });
    const el = f.nativeElement as HTMLElement;
    expect(text(f)).toContain('Comercial Aurora Ltda');
    expect(el.querySelector('app-document')?.textContent).toContain('12.***.***/0001-**');
  });

  it('data de hoje já preenchida; fontes e resultados filtrados pelo tipo', () => {
    const { f, form } = open();
    const el = f.nativeElement as HTMLElement;
    expect(form.controls.verifiedOn.value).toBe('2026-12-02');
    expect(options(el, 1)).toEqual(['Receita Federal (comprovante do CNPJ)', 'Junta comercial']);
    expect(options(el, 2)).toEqual(['Ativa', 'Baixada', 'Inapta', 'Suspensa', 'Nula']);
    expect(text(f)).toContain('sem dado de pessoa física');

    form.patchValue({ source: 'RECEITA_FEDERAL', result: 'ACTIVE' });
    form.controls.kind.setValue('COMMERCIAL_PRESENCE');
    f.detectChanges();
    expect(options(el, 1)).toEqual(['Perfil da Empresa no Google', 'Site da empresa', 'Página da empresa em rede social']);
    expect(options(el, 2)).toEqual(['Encontrada', 'Fechada permanentemente', 'Não encontrado']);
    // o que não vale para o tipo novo é limpo
    expect(form.controls.source.value).toBeNull();
    expect(form.controls.result.value).toBeNull();
  });

  it('reputação: fonte única já escolhida; nota e volume só quando registrada, obrigatórios', () => {
    const { h, f, form } = open({ kind: 'REPUTATION' });
    expect(form.controls.source.value).toBe('RECLAME_AQUI');
    expect(text(f)).not.toContain('Reclamações');
    form.controls.result.setValue('RECORDED');
    f.detectChanges();
    expect(text(f)).toContain('Nota');
    expect(text(f)).toContain('Reclamações');
    button(f, 'Registrar verificação')!.click();
    h.http.expectNone(URL);
    form.patchValue({ reputationScore: '7,55', complaintCount: 3 });
    expect(form.controls.reputationScore.valid).toBe(false);
    form.patchValue({ reputationScore: '10,5' });
    expect(form.controls.reputationScore.valid).toBe(false);
    form.patchValue({ reputationScore: '7.5' });
    expect(form.controls.reputationScore.valid).toBe(true);
    // vírgula decimal, como o usuário digita
    form.patchValue({ reputationScore: '7,5', note: '  Página oficial da empresa  ' });
    button(f, 'Registrar verificação')!.click();
    const req = h.http.expectOne({ method: 'POST', url: URL });
    expect(req.request.body).toEqual({
      kind: 'REPUTATION',
      source: 'RECLAME_AQUI',
      result: 'RECORDED',
      verifiedOn: '2026-12-02',
      note: 'Página oficial da empresa',
      reputationScore: 7.5,
      complaintCount: 3,
    });
    req.flush({ id: 'v-9' });
    expect(close).toHaveBeenCalledWith({ id: 'v-9' });
  });

  it('data fora dos últimos 180 dias é recusada; erro do servidor em texto, sem código', () => {
    const { h, f, form } = open();
    form.patchValue({ source: 'RECEITA_FEDERAL', result: 'CLOSED', verifiedOn: '2026-06-04' });
    expect(form.controls.verifiedOn.valid).toBe(false);
    form.patchValue({ verifiedOn: '2026-12-03' });
    expect(form.controls.verifiedOn.valid).toBe(false);
    form.patchValue({ verifiedOn: '2026-06-05' });
    expect(form.controls.verifiedOn.valid).toBe(true);
    button(f, 'Registrar verificação')!.click();
    const req = h.http.expectOne({ method: 'POST', url: URL });
    expect(req.request.body).toMatchObject({ note: null, reputationScore: null, complaintCount: null });
    req.flush({ code: 'company_qualification.disabled' }, { status: 409, statusText: 'Conflict' });
    f.detectChanges();
    expect(text(f)).toContain('A assessoria ainda não habilitou a verificação de empresas.');
    expect(text(f)).not.toContain('company_qualification');
    expect(close).not.toHaveBeenCalled();
  });
});
