import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { ConfirmService } from '../../../../shared/components/confirm-dialog/confirm.service';
import { DIALOG_DATA, DialogRef } from '../../../../shared/dialog/dialog-ref';
import { CreditorPortalSiteView } from '../../data/creditor-portal.api';
import { CreditorPortalSettings } from './creditor-portal-settings';

const BASE = '/api/v1/creditors/c1/portal/site';

function site(overrides: Partial<CreditorPortalSiteView> = {}): CreditorPortalSiteView {
  return { configured: false, slug: null, suggestedSlug: 'banco-horizonte-7k2p', primaryColor: null, accentColor: null, hasLogo: false,
    logoSha256: null, address: null, neutralAddress: 'https://app.test/credor/aurora/entrar', portalEnabled: true,
    debtorBrandAvailable: false, minPrimaryContrast: 4.5, minAccentContrast: 3, ...overrides };
}

/** Popup "Configurações do portal" do credor: endereço sugerido, contraste antes de salvar e marca do devedor. */
describe('configurações do portal do credor (popup)', () => {
  let http: HttpTestingController;
  let confirm: { confirm: ReturnType<typeof vi.fn> };
  let ref: DialogRef;

  beforeEach(() => {
    confirm = { confirm: vi.fn(() => of('')) };
    ref = new DialogRef();
    vi.spyOn(ref, 'close');
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(),
        { provide: DIALOG_DATA, useValue: { creditorId: 'c1', creditorName: 'Banco Horizonte' } },
        { provide: DialogRef, useValue: ref }, { provide: ConfirmService, useValue: confirm }],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function open(view: CreditorPortalSiteView): { root: HTMLElement; detect: () => void } {
    const fixture = TestBed.createComponent(CreditorPortalSettings);
    fixture.detectChanges();
    http.expectOne(BASE).flush(view);
    fixture.detectChanges();
    return { root: fixture.nativeElement as HTMLElement, detect: () => fixture.detectChanges() };
  }

  function type(root: HTMLElement, selector: string, value: string): void {
    const input = root.querySelector<HTMLInputElement>(selector)!;
    input.value = value;
    input.dispatchEvent(new Event('input'));
  }

  it('primeiro cadastro: endereço sugerido, aviso de que revela o credor e sem "Usar a marca do portal do devedor"', () => {
    const { root } = open(site());
    expect(root.querySelector<HTMLInputElement>('input[formcontrolname="slug"]')!.value).toBe('banco-horizonte-7k2p');
    expect(root.textContent).toContain('O endereço revela o credor a quem o conhecer');
    expect(root.textContent).toContain('https://app.test/credor/aurora/');
    expect(root.textContent).not.toContain('Usar a marca do portal do devedor');
  });

  it('contraste insuficiente é avisado antes de salvar (a mesma regra do servidor) e nada é enviado', () => {
    const { root, detect } = open(site());
    root.querySelector<HTMLInputElement>('#cps-colors')!.click();
    detect();
    type(root, 'input[formcontrolname="primaryColor"]', '#FFFF00');
    root.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    detect();
    expect(root.textContent).toContain('A cor primária precisa de contraste de pelo menos 4,5:1');
    http.expectNone({ method: 'PUT', url: BASE });
  });

  it('salva o endereço e as cores', () => {
    const { root, detect } = open(site());
    root.querySelector<HTMLInputElement>('#cps-colors')!.click();
    detect();
    root.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    const put = http.expectOne({ method: 'PUT', url: BASE });
    expect(put.request.body).toEqual({ slug: 'banco-horizonte-7k2p', primaryColor: '#1F4E79', accentColor: '#0E7C66' });
    put.flush(site({ configured: true, slug: 'banco-horizonte-7k2p', primaryColor: '#1F4E79', accentColor: '#0E7C66',
      address: 'https://app.test/credor/aurora/banco-horizonte-7k2p/entrar' }));
    detect();
    const open_ = root.querySelector<HTMLAnchorElement>('a[target="_blank"]')!;
    expect(open_.getAttribute('href')).toBe('https://app.test/credor/aurora/banco-horizonte-7k2p/entrar');
    expect(open_.getAttribute('rel')).toBe('noopener');
  });

  it('"Usar a marca do portal do devedor" sem endereço salvo: salva o endereço e depois copia no servidor', () => {
    const { root, detect } = open(site({ debtorBrandAvailable: true }));
    const button = [...root.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.includes('Usar a marca'))!;
    button.click();
    http.expectOne({ method: 'PUT', url: BASE }).flush(site({ configured: true, slug: 'banco-horizonte-7k2p', debtorBrandAvailable: true }));
    http.expectOne({ method: 'POST', url: `${BASE}/copy-debtor-brand` }).flush(site({ configured: true, slug: 'banco-horizonte-7k2p',
      primaryColor: '#123456', accentColor: '#0E7C66', debtorBrandAvailable: true }));
    detect();
    expect(root.querySelector<HTMLInputElement>('input[formcontrolname="primaryColor"]')!.value).toBe('#123456');
  });

  it('endereço indisponível: o campo fica inválido com a mensagem genérica, sem dizer por quê', () => {
    const { root, detect } = open(site());
    root.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    http.expectOne({ method: 'PUT', url: BASE }).flush({ code: 'creditor_portal.site_unavailable', detail: 'Endereço indisponível' },
      { status: 409, statusText: 'Conflict' });
    detect();
    const input = root.querySelector<HTMLInputElement>('input[formcontrolname="slug"]')!;
    expect(input.classList).toContain('is-invalid');
    expect(root.textContent).toContain('Endereço indisponível. Escolha outro.');
  });

  it('trocar o endereço já salvo pede confirmação antes de enviar', () => {
    const { root, detect } = open(site({ configured: true, slug: 'banco-antigo', address: 'https://app.test/credor/aurora/banco-antigo/entrar' }));
    confirm.confirm.mockReturnValue(of());
    type(root, 'input[formcontrolname="slug"]', 'banco-novo');
    root.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    detect();
    expect(confirm.confirm).toHaveBeenCalledWith(expect.objectContaining({ title: 'Trocar o endereço do credor?', confirmLabel: 'Trocar endereço' }));
    http.expectNone({ method: 'PUT', url: BASE });
  });

  it('enviar o logotipo não desfaz as cores editadas e ainda não salvas', () => {
    const { root, detect } = open(site({ configured: true, slug: 'banco-a', primaryColor: '#1F4E79', accentColor: '#0E7C66' }));
    type(root, 'input[formcontrolname="primaryColor"]', '#123456');
    const input = root.querySelector<HTMLInputElement>('input[type="file"]')!;
    const file = new File([new Uint8Array([0x89, 0x50, 0x4e, 0x47])], 'logo.png', { type: 'image/png' });
    Object.defineProperty(input, 'files', { value: [file] });
    input.dispatchEvent(new Event('change'));
    http.expectOne({ method: 'PUT', url: `${BASE}/logo` }).flush(site({ configured: true, slug: 'banco-a', primaryColor: '#1F4E79',
      accentColor: '#0E7C66', hasLogo: true, logoSha256: 'abc' }));
    detect();
    http.expectOne({ method: 'GET', url: `${BASE}/logo` }).flush(new Blob([]));
    detect();
    expect(root.querySelector<HTMLInputElement>('input[formcontrolname="primaryColor"]')!.value).toBe('#123456');
  });

  it('erro do logotipo aparece junto do logotipo', () => {
    const { root, detect } = open(site({ configured: true, slug: 'banco-a' }));
    const input = root.querySelector<HTMLInputElement>('input[type="file"]')!;
    const file = new File([new Uint8Array([1])], 'logo.png', { type: 'image/png' });
    Object.defineProperty(input, 'files', { value: [file] });
    input.dispatchEvent(new Event('change'));
    http.expectOne({ method: 'PUT', url: `${BASE}/logo` }).flush({ code: 'creditor_portal.logo_dimensions', detail: 'x' },
      { status: 422, statusText: 'Unprocessable' });
    detect();
    const alert = root.querySelector('.cps-logo + .alert-danger');
    expect(alert?.textContent).toContain('até 2048 × 2048 pixels');
  });

  it('substituir a marca atual pela do portal do devedor pede confirmação', () => {
    const { root } = open(site({ configured: true, slug: 'banco-a', hasLogo: true, logoSha256: 'abc', debtorBrandAvailable: true }));
    http.expectOne(`${BASE}/logo`).flush(new Blob([]));
    confirm.confirm.mockReturnValue(of());
    [...root.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.includes('Usar a marca'))!.click();
    expect(confirm.confirm).toHaveBeenCalledWith(expect.objectContaining({ title: 'Substituir a marca do portal do credor?' }));
    http.expectNone({ method: 'POST', url: `${BASE}/copy-debtor-brand` });
  });

  it('fechar com alterações não salvas pede confirmação; sem alterações, fecha direto', () => {
    const { root } = open(site({ configured: true, slug: 'banco-a' }));
    const close = () => [...root.querySelectorAll<HTMLButtonElement>('.modal-footer button')].find((b) => b.textContent?.includes('Fechar'))!.click();
    close();
    expect(confirm.confirm).not.toHaveBeenCalled();
    expect(ref.close).toHaveBeenCalledTimes(1);
    type(root, 'input[formcontrolname="slug"]', 'banco-b');
    close();
    expect(confirm.confirm).toHaveBeenCalledWith(expect.objectContaining({ title: 'Descartar as alterações?' }));
    expect(ref.close).toHaveBeenCalledTimes(2);
  });
});
