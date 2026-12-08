import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { CreditorRequestLink } from './creditor-request-link';

/** "Ver o pedido" só para quem abre o pedido: o servidor responde em `/openable`; sem permissão, nem pergunta. */
describe('link para o pedido do credor', () => {
  let http: HttpTestingController;
  let permissions: string[];

  beforeEach(() => {
    permissions = ['CASE_MANAGE'];
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(),
        { provide: AuthService, useValue: { hasAnyPermission: (ps: readonly string[]) => ps.some((p) => permissions.includes(p)) } }],
    });
    http = TestBed.inject(HttpTestingController);
  });

  async function render(): Promise<{ root: HTMLElement; settle: () => Promise<void> }> {
    const fixture = TestBed.createComponent(CreditorRequestLink);
    fixture.componentRef.setInput('requestId', 'r1');
    fixture.detectChanges();
    const settle = async () => {
      await fixture.whenStable();
      fixture.detectChanges();
    };
    return { root: fixture.nativeElement as HTMLElement, settle };
  }

  it('aparece quando o servidor diz que a pessoa abre o pedido', async () => {
    const { root, settle } = await render();
    http.expectOne('/api/v1/creditor-requests/instructions/r1/openable').flush({ openable: true });
    await settle();
    expect(root.querySelector('a')!.getAttribute('href')).toBe('/pedidos-dos-credores/r1');
    expect(root.textContent).toContain('Ver o pedido');
  });

  it('não aparece quando o pedido é de outra área ou a consulta falha', async () => {
    const first = await render();
    http.expectOne('/api/v1/creditor-requests/instructions/r1/openable').flush({ openable: false });
    await first.settle();
    expect(first.root.querySelector('a')).toBeNull();

    const second = await render();
    http.expectOne('/api/v1/creditor-requests/instructions/r1/openable').flush(null, { status: 500, statusText: 'Erro' });
    await second.settle();
    expect(second.root.querySelector('a')).toBeNull();
  });

  it('sem permissão da central, nem consulta o servidor', async () => {
    permissions = [];
    const { root, settle } = await render();
    await settle();
    http.expectNone('/api/v1/creditor-requests/instructions/r1/openable');
    expect(root.querySelector('a')).toBeNull();
  });
});
