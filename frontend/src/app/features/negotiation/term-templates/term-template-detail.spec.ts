import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { fakeUser } from '../../../../testing/auth-fixtures';
import { AuthService } from '../../../core/auth/auth.service';
import { provideAppLocale } from '../../../core/config/app-locale';
import { provideBootstrapDefaults } from '../../../core/config/bootstrap.config';
import { provideBootstrapComponentDefaults } from '../../../core/config/bootstrap-components.config';
import { TermTemplateView } from '../data/term-template.models';
import { TermTemplateDetail } from './term-template-detail';

const tick = () => new Promise((r) => setTimeout(r, 0));
const BASE = '/api/v1/negotiation/term-templates';

function template(over: Partial<TermTemplateView> = {}): TermTemplateView {
  return {
    id: 't-2',
    creditorId: 'c-1',
    version: 2,
    status: 'DRAFT',
    effectiveFrom: null,
    effectiveTo: null,
    effectiveNow: false,
    title: null,
    preamble: 'Abertura do credor {{credor_nome}}.',
    clauses: null,
    forum: null,
    signingCity: 'São Paulo',
    debtorDocument: 'MASKED',
    contentSha256: 'b'.repeat(64),
    draftedByMe: false,
    canPublish: true,
    publishedAt: null,
    legalReviewNote: null,
    retiredAt: null,
    createdAt: '2026-12-09T10:00:00Z',
    updatedAt: null,
    ...over,
  };
}

describe('TermTemplateDetail', () => {
  let http: HttpTestingController;
  const permissions = signal<string[]>([]);

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [TermTemplateDetail],
      providers: [
        provideAppLocale(),
        provideBootstrapDefaults(),
        provideBootstrapComponentDefaults(),
        provideRouter([{ path: '**', children: [] }]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: AuthService,
          useValue: {
            user: signal(fakeUser()),
            hasPermission: (p: string) => permissions().includes(p),
            hasAnyPermission: (ps: readonly string[]) => ps.some((p) => permissions().includes(p)),
          },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function render(versions: TermTemplateView[]): Promise<ComponentFixture<TermTemplateDetail>> {
    const fixture = TestBed.createComponent(TermTemplateDetail);
    fixture.componentRef.setInput('id', 'c-1');
    for (let i = 0; i < 4; i++) {
      fixture.detectChanges();
      await tick();
      for (const req of http.match(() => true)) {
        const url = req.request.url;
        if (url === BASE) req.flush(versions);
        else if (url === `${BASE}/variables`) req.flush([{ key: 'credor_nome', description: 'Nome do credor' }]);
        else if (url === '/api/v1/creditors/c-1') req.flush({ id: 'c-1', legalName: 'Banco Horizonte S.A.', tradeName: 'Horizonte' });
        else throw new Error(`requisição inesperada ${url}`);
      }
    }
    fixture.detectChanges();
    return fixture;
  }

  const publishButton = (el: HTMLElement) =>
    [...el.querySelectorAll<HTMLButtonElement>('app-page-header button')].find((b) => b.textContent?.trim() === 'Publicar');

  it('quem pode publicar vê "Publicar" habilitado', async () => {
    permissions.set(['AGREEMENT_TERM_TEMPLATE_PUBLISH']);
    const el = (await render([template()])).nativeElement as HTMLElement;
    const button = publishButton(el);
    expect(button).toBeTruthy();
    expect(button!.getAttribute('aria-disabled')).toBeNull();
    expect(el.querySelector('app-disabled-action')).toBeNull();
  });

  it('quem redigiu e tem a permissão vê "Publicar" desabilitado com o motivo (quatro olhos)', async () => {
    permissions.set(['AGREEMENT_TERM_TEMPLATE_MANAGE', 'AGREEMENT_TERM_TEMPLATE_PUBLISH']);
    const el = (await render([template({ draftedByMe: true, canPublish: false })])).nativeElement as HTMLElement;
    const action = el.querySelector('app-disabled-action');
    expect(action).toBeTruthy();
    expect(action!.querySelector('button')!.getAttribute('aria-disabled')).toBe('true');
    expect(action!.textContent).toContain('Quem redigiu ou alterou esta versão não pode publicá-la');
  });

  it('sem a permissão de publicar, "Publicar" fica oculto; o editor e os campos aparecem para quem redige', async () => {
    permissions.set(['AGREEMENT_TERM_TEMPLATE_MANAGE']);
    const el = (await render([template({ draftedByMe: true, canPublish: false })])).nativeElement as HTMLElement;
    expect(publishButton(el)).toBeUndefined();
    expect(el.querySelector('app-disabled-action')).toBeNull();
    expect((el.querySelector('textarea[formcontrolname="preamble"]') as HTMLTextAreaElement).value).toBe('Abertura do credor {{credor_nome}}.');
    expect(el.textContent).toContain('{{credor_nome}}');
  });

  it('insere o campo no texto de destino e marca alterações não salvas', async () => {
    permissions.set(['AGREEMENT_TERM_TEMPLATE_MANAGE']);
    const fixture = await render([template()]);
    const el = fixture.nativeElement as HTMLElement;
    const clauses = el.querySelector('textarea[formcontrolname="clauses"]') as HTMLTextAreaElement;
    clauses.dispatchEvent(new Event('focus'));
    const insert = [...el.querySelectorAll<HTMLButtonElement>('.td-variables button')][0];
    insert.click();
    fixture.detectChanges();
    expect(clauses.value).toBe('{{credor_nome}}');
    expect(el.textContent).toContain('Alterações não salvas');
    expect([...el.querySelectorAll('app-page-header button')].some((b) => b.textContent?.includes('Salvar rascunho'))).toBe(true);
  });

  it('sem versões: padrão da plataforma, com "Criar rascunho" só para quem redige', async () => {
    permissions.set(['AGREEMENT_TERM_TEMPLATE_PUBLISH']);
    const el = (await render([])).nativeElement as HTMLElement;
    expect(el.textContent).toContain('Este credor usa o padrão da plataforma.');
    expect(el.textContent).toContain('Prévia do padrão');
    expect(el.textContent).not.toContain('Criar rascunho');
  });
});
