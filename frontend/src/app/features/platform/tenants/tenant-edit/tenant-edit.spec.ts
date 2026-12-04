import { ComponentFixture } from '@angular/core/testing';
import { button, render, setup, text, tick } from '../../../../../testing/component-harness';
import { DIALOG_DATA, DialogRef } from '../../../../shared/dialog/dialog-ref';
import { TenantView } from '../../../organization/data/organization.models';
import { TenantRegistration } from '../../data/platform.api';
import { TenantEdit } from './tenant-edit';

const tenant: TenantView = {
  id: 't-1',
  slug: 'horizonte',
  legalName: 'Horizonte Cobranças Ltda',
  tradeName: 'Horizonte',
  cnpj: '11222333000181',
  status: 'ACTIVE',
  platform: false,
  contactWindowStart: '08:00:00',
  contactWindowEnd: '20:00:00',
  contactOnSaturday: true,
  contactOnSunday: false,
  version: 7,
};

describe('TenantEdit', () => {
  const closed: unknown[] = [];

  function open(registration: TenantRegistration) {
    closed.length = 0;
    const harness = setup(TenantEdit, ['TENANT_MANAGE'], 'u-1', [
      { provide: DIALOG_DATA, useValue: tenant },
      { provide: DialogRef, useValue: { close: (v: unknown) => closed.push(v) } },
    ]);
    return { harness, fixture: render(TenantEdit, harness.http, () => registration) };
  }

  const input = (f: ComponentFixture<unknown>, name: string) =>
    (f.nativeElement as HTMLElement).querySelector<HTMLInputElement | HTMLTextAreaElement>(`[formControlName="${name}"]`)!;

  function type(f: ComponentFixture<unknown>, name: string, value: string): void {
    const el = input(f, name);
    el.value = value;
    el.dispatchEvent(new Event('input'));
    f.detectChanges();
  }

  it('vem preenchido; identificador bloqueado depois do primeiro uso; salva com a versão lida e o motivo', async () => {
    const { harness, fixture: pending } = open({ tenant, slugEditable: false });
    const fixture = await pending;
    expect(input(fixture, 'legalName').value).toBe('Horizonte Cobranças Ltda');
    expect(input(fixture, 'cnpj').value).toBe('11.222.333/0001-81');
    expect((input(fixture, 'slug') as HTMLInputElement).disabled).toBe(true);
    expect(text(fixture)).toContain('Não pode mais ser trocado');

    type(fixture, 'legalName', 'Horizonte Cobranças S.A.');
    type(fixture, 'reason', 'Razão social mudou na Junta Comercial');
    button(fixture, 'Salvar')!.click();
    const req = harness.http.expectOne('/api/v1/platform/tenants/t-1');
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({
      version: 7,
      slug: 'horizonte',
      legalName: 'Horizonte Cobranças S.A.',
      tradeName: 'Horizonte',
      cnpj: '11.222.333/0001-81',
      reason: 'Razão social mudou na Junta Comercial',
    });
    req.flush({ ...tenant, legalName: 'Horizonte Cobranças S.A.', version: 8 });
    await tick();
    expect(closed).toHaveLength(1);
    expect(harness.notifications.success[0]).toContain('avisados por e-mail');
  });

  it('CNPJ alterado pede a confirmação de que é a mesma empresa antes de enviar', async () => {
    const { harness, fixture: pending } = open({ tenant, slugEditable: true });
    const fixture = await pending;
    expect((input(fixture, 'slug') as HTMLInputElement).disabled).toBe(false);
    type(fixture, 'cnpj', '45.997.418/0001-53');
    type(fixture, 'reason', 'CNPJ digitado errado no provisionamento');
    button(fixture, 'Salvar')!.click();
    fixture.detectChanges();
    harness.http.expectNone('/api/v1/platform/tenants/t-1');
    expect(text(fixture)).toContain('Confirme para corrigir o CNPJ.');

    const confirm = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>('#tenant-edit-cnpj-confirm')!;
    confirm.click();
    fixture.detectChanges();
    button(fixture, 'Salvar')!.click();
    harness.http.expectOne('/api/v1/platform/tenants/t-1').flush({ ...tenant, cnpj: '45997418000153', version: 8 });
  });

  it('sem alteração não envia; conflito de versão oferece recarregar o cadastro', async () => {
    const { harness, fixture: pending } = open({ tenant, slugEditable: false });
    const fixture = await pending;
    type(fixture, 'reason', 'conferência');
    button(fixture, 'Salvar')!.click();
    fixture.detectChanges();
    harness.http.expectNone('/api/v1/platform/tenants/t-1');
    expect(text(fixture)).toContain('Nenhuma alteração para salvar.');

    type(fixture, 'tradeName', 'Horizonte Recuperação');
    button(fixture, 'Salvar')!.click();
    harness.http.expectOne((r) => r.method === 'PUT').flush(
      { code: 'tenant.stale', detail: 'O cadastro da assessoria foi alterado por outra pessoa.' },
      { status: 409, statusText: 'Conflict' },
    );
    fixture.detectChanges();
    expect(text(fixture)).toContain('O cadastro mudou enquanto você editava.');
    button(fixture, 'Recarregar')!.click();
    fixture.detectChanges();
    await tick();
    harness.http.expectOne((r) => r.method === 'GET').flush({ tenant: { ...tenant, tradeName: 'Outro', version: 8 }, slugEditable: false });
    await tick();
    fixture.detectChanges();
    expect(input(fixture, 'tradeName').value).toBe('Outro');
    // o motivo digitado é mantido
    expect(input(fixture, 'reason').value).toBe('conferência');
  });
});
