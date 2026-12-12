import { TestBed } from '@angular/core/testing';
import { render, setup, tick } from '../../../../testing/component-harness';
import { DIALOG_DATA, DialogRef } from '../../../shared/dialog/dialog-ref';
import { QueueForm } from './queue-form';

describe('QueueForm — atalho para o prazo do selo "Novo"', () => {
  const providers = [
    { provide: DIALOG_DATA, useValue: null },
    { provide: DialogRef, useValue: { close: () => undefined } },
  ];
  const settingsLink = (el: HTMLElement) => el.querySelector('a[href="/organizacao/configuracoes#contatos-recebidos"]');

  it('com DEBTOR_MANAGE (a permissão da seção), a chave "Só devedores com contato novo" leva à seção Contatos recebidos', async () => {
    const { http } = setup(QueueForm, ['QUEUE_MANAGE', 'DEBTOR_MANAGE'], 'u-1', providers);
    const fixture = await render(QueueForm, http, () => []);
    const el = fixture.nativeElement as HTMLElement;
    expect(settingsLink(el)?.textContent).toContain('Ajustar o prazo do selo “Novo”');
    // o atalho fica fora da descrição da chave lida pelo leitor de tela
    expect(el.querySelector('#queue-new-contact-hint')?.textContent).not.toContain('Ajustar');
  });

  it('sem DEBTOR_MANAGE, o atalho não aparece', async () => {
    const { http } = setup(QueueForm, ['QUEUE_MANAGE'], 'u-1', providers);
    const fixture = await render(QueueForm, http, () => []);
    expect(settingsLink(fixture.nativeElement as HTMLElement)).toBeNull();
  });
});

describe('QueueForm — critério "Situação da empresa"', () => {
  const providers = [
    { provide: DIALOG_DATA, useValue: null },
    { provide: DialogRef, useValue: { close: () => undefined } },
  ];

  it('sem DEBTOR_QUALIFY_VIEW, o campo não aparece e a disponibilidade não é consultada', async () => {
    const { http } = setup(QueueForm, ['QUEUE_MANAGE'], 'u-1', providers);
    const urls: string[] = [];
    const fixture = await render(QueueForm, http, (url) => {
      urls.push(url);
      return [];
    });
    expect((fixture.nativeElement as HTMLElement).querySelector('[data-tour="queue-company-status"]')).toBeNull();
    expect(urls.some((u) => u.includes('company-criterion'))).toBe(false);
  });

  it('com DEBTOR_QUALIFY_VIEW, mostra as situações e avisa enquanto o critério ainda não vale', async () => {
    const { http } = setup(QueueForm, ['QUEUE_MANAGE', 'DEBTOR_QUALIFY_VIEW'], 'u-1', providers);
    const fixture = await render(QueueForm, http, (url) =>
      url.endsWith('/company-criterion') ? { availability: 'PENDING_RECONCILIATION' } : [],
    );
    const el = fixture.nativeElement as HTMLElement;
    const group = el.querySelector('[data-tour="queue-company-status"]');
    expect(group?.querySelector('legend')?.textContent).toContain('Situação da empresa');
    expect(Array.from(group?.querySelectorAll('label') ?? []).map((l) => l.textContent?.trim())).toEqual([
      'Com alerta',
      'Verificação parcial',
      'Não verificada',
      'Verificada',
    ]);
    expect(group?.querySelector('#queue-company-notice')?.textContent).toContain('conferência diária');
  });

  it('a situação da empresa com pessoa física é recusada antes de enviar', async () => {
    const { http } = setup(QueueForm, ['QUEUE_MANAGE', 'DEBTOR_QUALIFY_VIEW'], 'u-1', providers);
    const fixture = await render(QueueForm, http, (url) => (url.endsWith('/company-criterion') ? { availability: 'AVAILABLE' } : []));
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('#queue-company-notice')).toBeNull();
    (el.querySelector('#queue-company-ALERT') as HTMLInputElement).click();
    const select = el.querySelector('select[formcontrolname="personType"]') as HTMLSelectElement;
    select.value = 'INDIVIDUAL';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    expect(el.textContent).toContain('A situação da empresa vale só para pessoa jurídica');
  });

  it('sem base legal, o aviso leva à tela da base legal (só com DEBTOR_QUALIFY_MANAGE)', async () => {
    const { http } = setup(QueueForm, ['QUEUE_MANAGE', 'DEBTOR_QUALIFY_VIEW', 'DEBTOR_QUALIFY_MANAGE'], 'u-1', providers);
    const fixture = await render(QueueForm, http, (url) => (url.endsWith('/company-criterion') ? { availability: 'NO_LEGAL_BASIS' } : []));
    const notice = (fixture.nativeElement as HTMLElement).querySelector('#queue-company-notice');
    expect(notice?.textContent).toContain('base legal registrada');
    expect(notice?.querySelector('a[href="/compliance/verificacao-de-empresas"]')?.textContent).toContain('Registrar a base legal');
  });

  it('falha ao consultar a disponibilidade avisa em vez de calar', async () => {
    const { http } = setup(QueueForm, ['QUEUE_MANAGE', 'DEBTOR_QUALIFY_VIEW'], 'u-1', providers);
    const fixture = TestBed.createComponent(QueueForm);
    for (let i = 0; i < 4; i++) {
      fixture.detectChanges();
      await tick();
      for (const req of http.match((r) => r.method === 'GET')) {
        if (req.request.url.endsWith('/company-criterion')) {
          req.flush({ title: 'erro' }, { status: 500, statusText: 'Server Error' });
        } else {
          req.flush([]);
        }
      }
    }
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('#queue-company-notice')?.textContent).toContain(
      'Não foi possível confirmar',
    );
  });
});
