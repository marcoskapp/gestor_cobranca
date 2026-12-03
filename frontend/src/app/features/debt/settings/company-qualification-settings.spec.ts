import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { button, render, setup, text } from '../../../../testing/component-harness';
import { provideBootstrapDefaults } from '../../../core/config/bootstrap.config';
import { provideBootstrapComponentDefaults } from '../../../core/config/bootstrap-components.config';
import { NAVIGATION } from '../../../core/layout/navigation';
import { ConfirmService } from '../../../shared/components/confirm-dialog/confirm.service';
import { DIALOG_DATA, DialogRef } from '../../../shared/dialog/dialog-ref';
import { DialogService } from '../../../shared/dialog/dialog.service';
import { COMPLIANCE_ROUTES } from '../../compliance/compliance.routes';
import { CompanyQualificationSettings } from '../data/company-qualification';
import { CompanyQualificationLegalBasisDialog } from './company-qualification-legal-basis-dialog';
import { CompanyQualificationSettingsPage } from './company-qualification-settings';

const URL = '/api/v1/company-qualification/settings';
const MANAGE = ['DEBTOR_QUALIFY_MANAGE'];

function settings(overrides: Partial<CompanyQualificationSettings> = {}): CompanyQualificationSettings {
  return { enabled: true, legalBasis: 'LEGITIMATE_INTEREST', legalBasisReference: 'LIA-2026-07', registeredAt: '2026-12-01T12:00:00Z', ...overrides };
}
const disabled = settings({ enabled: false, legalBasis: null, legalBasisReference: null, registeredAt: null });

describe('rota e menu da verificação de empresas', () => {
  it('só com DEBTOR_QUALIFY_MANAGE, em Compliance', () => {
    const route = COMPLIANCE_ROUTES.find((r) => r.path === 'verificacao-de-empresas')!;
    expect(route.data?.['permissions']).toEqual(['DEBTOR_QUALIFY_MANAGE']);
    const section = NAVIGATION.find((s) => s.items.some((i) => i.route === '/compliance/verificacao-de-empresas'))!;
    expect(section.key).toBe('compliance');
    expect(section.items.find((i) => i.route === '/compliance/verificacao-de-empresas')!.permissions).toEqual(['DEBTOR_QUALIFY_MANAGE']);
  });
});

describe('CompanyQualificationSettingsPage', () => {
  const open = vi.fn();
  const confirm = { confirm: vi.fn() };
  afterEach(() => vi.clearAllMocks());

  it('sem base legal: explica o que ela habilita e registra pelo formulário', async () => {
    const h = setup(CompanyQualificationSettingsPage, MANAGE, 'u-1', [{ provide: DialogService, useValue: { open } }]);
    const f = await render(CompanyQualificationSettingsPage, h.http, (url) => (url === URL ? disabled : undefined));
    expect(text(f)).toContain('Verificação desabilitada.');
    expect(text(f)).toContain('Nada entra no score.');
    expect(button(f, 'Desligar')).toBeUndefined();
    open.mockReturnValue({ afterClosed: () => of(settings()) });
    button(f, 'Registrar base legal')!.click();
    expect(open).toHaveBeenCalledWith(CompanyQualificationLegalBasisDialog, { data: { current: disabled } });
    f.detectChanges();
    expect(text(f)).toContain('Verificação habilitada');
    expect(text(f)).toContain('Legítimo interesse (LGPD, art. 7º, IX)');
    expect(text(f)).toContain('LIA-2026-07');
    expect(h.notifications.success).toContain('Base legal registrada: a verificação de empresas está habilitada.');
  });

  it('desligar pede confirmação e chama o servidor', async () => {
    confirm.confirm.mockReturnValue(of(''));
    const h = setup(CompanyQualificationSettingsPage, MANAGE, 'u-1', [{ provide: ConfirmService, useValue: confirm }]);
    const f = await render(CompanyQualificationSettingsPage, h.http, (url) => (url === URL ? settings() : undefined));
    button(f, 'Desligar')!.click();
    expect(confirm.confirm.mock.calls[0][0]).toMatchObject({ destructive: true });
    h.http.expectOne({ method: 'DELETE', url: `${URL}/legal-basis` }).flush(disabled);
    f.detectChanges();
    expect(text(f)).toContain('Verificação desabilitada.');
    expect(h.notifications.success).toContain('Verificação de empresas desligada.');
  });

  it('falha ao carregar: mensagem com nova tentativa', async () => {
    const h = setup(CompanyQualificationSettingsPage, MANAGE);
    const f = TestBed.createComponent(CompanyQualificationSettingsPage);
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
    h.http.expectOne(URL).flush({}, { status: 500, statusText: 'Erro' });
    await new Promise((r) => setTimeout(r, 0));
    f.detectChanges();
    expect(text(f)).toContain('Não foi possível carregar a configuração.');
    expect(button(f, 'Tentar novamente')).toBeDefined();
  });
});

describe('CompanyQualificationLegalBasisDialog', () => {
  const close = vi.fn();
  afterEach(() => vi.clearAllMocks());

  function openDialog(current: CompanyQualificationSettings) {
    const h = setup(CompanyQualificationLegalBasisDialog, MANAGE, 'u-1', [
      provideBootstrapDefaults(),
      provideBootstrapComponentDefaults(),
      { provide: DIALOG_DATA, useValue: { current } },
      { provide: DialogRef, useValue: { close } },
    ]);
    const f = TestBed.createComponent(CompanyQualificationLegalBasisDialog);
    f.detectChanges();
    return { h, f, form: f.componentInstance['form'] };
  }

  it('proteção do crédito: referência opcional', () => {
    const { h, f } = openDialog(disabled);
    button(f, 'Registrar e habilitar')!.click();
    const req = h.http.expectOne({ method: 'PUT', url: `${URL}/legal-basis` });
    expect(req.request.body).toEqual({ legalBasis: 'CREDIT_PROTECTION', reference: null });
    req.flush(settings({ legalBasis: 'CREDIT_PROTECTION', legalBasisReference: null }));
    expect(close).toHaveBeenCalled();
  });

  it('legítimo interesse: exige a referência e mostra o roteiro da avaliação', () => {
    const { h, f, form } = openDialog(disabled);
    form.controls.legalBasis.setValue('LEGITIMATE_INTEREST');
    f.detectChanges();
    expect(text(f)).toContain('Roteiro da avaliação de legítimo interesse');
    expect(text(f)).toContain('Expectativa do titular');
    button(f, 'Registrar e habilitar')!.click();
    f.detectChanges();
    h.http.expectNone(`${URL}/legal-basis`);
    // a mensagem vem do próprio campo, ligada ao controle (sem aviso solto)
    const textarea = (f.nativeElement as HTMLElement).querySelector('textarea')!;
    const errorId = textarea.getAttribute('aria-describedby')!;
    expect((f.nativeElement as HTMLElement).querySelector('#' + errorId)?.textContent).toContain('Informe a referência da avaliação de legítimo interesse.');
    expect((f.nativeElement as HTMLElement).querySelector('.invalid-feedback[role="alert"]')).toBeNull();
    // só espaços não vale; sem mínimo de caracteres, como no servidor
    form.controls.reference.setValue('   ');
    expect(form.controls.reference.valid).toBe(false);
    form.controls.reference.setValue('A1');
    expect(form.controls.reference.valid).toBe(true);
    // proteção do crédito: volta a ser opcional
    form.controls.legalBasis.setValue('CREDIT_PROTECTION');
    form.controls.reference.setValue('');
    expect(form.controls.reference.valid).toBe(true);
    form.controls.legalBasis.setValue('LEGITIMATE_INTEREST');
    form.controls.reference.setValue('  LIA-2026-07  ');
    button(f, 'Registrar e habilitar')!.click();
    const req = h.http.expectOne({ method: 'PUT', url: `${URL}/legal-basis` });
    expect(req.request.body).toEqual({ legalBasis: 'LEGITIMATE_INTEREST', reference: 'LIA-2026-07' });
    req.flush(settings());
    expect(close).toHaveBeenCalledWith(settings());
  });
});
