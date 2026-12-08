import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { FormControl } from '@angular/forms';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { provideAppLocale } from '../../core/config/app-locale';
import { PortalAdminApi, PortalConfigurationView } from './data/portal-admin.api';
import { PortalConfigEdit } from './portal-config-edit';

function config(overrides: Partial<PortalConfigurationView> = {}): PortalConfigurationView {
  return {
    id: 'cfg-1', creditorId: 'cred-1', slug: 'tigre', enabled: true, displayName: 'Tigre', primaryColor: '#1D4E89',
    accentColor: '#0B6E4F', hasLogo: false, logoSha256: null, portfolioIds: [], otpChannels: ['EMAIL'],
    knowledgeChallenge: 'NONE', linkValidityHours: 48, privacyNoticeVersion: 1, privacyNoticeText: 'Aviso de privacidade fictício.',
    supportText: null, publicUrl: '/portal/tigre', updatedAt: '2026-12-08T11:47:37Z', version: 0,
    ...overrides,
  };
}

describe('PortalConfigEdit — aviso de portal ativo sem carteira', () => {
  let fixture: ComponentFixture<PortalConfigEdit>;

  async function render(view: PortalConfigurationView): Promise<void> {
    TestBed.configureTestingModule({
      providers: [
        provideAppLocale(),
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: PortalAdminApi,
          useValue: {
            get: () => of(view),
            funnel: () => of(undefined),
            sessions: () => of({ content: [], page: 0, size: 10, totalElements: 0, totalPages: 0 }),
          },
        },
      ],
    });
    fixture = TestBed.createComponent(PortalConfigEdit);
    fixture.componentRef.setInput('id', view.id);
    await settle();
  }

  /** Deixa o effect de carga rodar e responde as consultas dos seletores (nomes de credor e carteiras). */
  async function settle(): Promise<void> {
    const http = TestBed.inject(HttpTestingController);
    for (let i = 0; i < 3; i++) {
      fixture.detectChanges();
      await fixture.whenStable();
      http.match(() => true).forEach((r) => r.flush([]));
    }
    fixture.detectChanges();
  }

  function warning(): HTMLElement | null {
    return (fixture.nativeElement as HTMLElement).querySelector('[data-testid="no-portfolio-warning"]');
  }

  function enabledSwitch(): HTMLInputElement {
    return (fixture.nativeElement as HTMLElement).querySelector('#portal-enabled') as HTMLInputElement;
  }

  function portfolioControl(): FormControl<string[]> {
    return (fixture.componentInstance as unknown as { portfolioControl: FormControl<string[]> }).portfolioControl;
  }

  afterEach(() => {
    // nenhuma consulta além das já respondidas (pega consulta extra ou em laço)
    TestBed.inject(HttpTestingController).verify();
    fixture?.destroy();
  });

  it('avisa quando o portal ativo não tem carteira e liga o aviso ao switch', async () => {
    await render(config());
    expect(warning()?.textContent).toContain('Sem carteira habilitada, nenhum devedor consegue entrar');
    expect(warning()?.closest('[role="status"]')).not.toBeNull();
    expect(enabledSwitch().getAttribute('aria-describedby')).toBe('no-portfolio-warning');
  });

  it('não avisa quando o portal ativo tem carteira habilitada', async () => {
    await render(config({ portfolioIds: ['port-1'] }));
    expect(warning()).toBeNull();
    expect(enabledSwitch().hasAttribute('aria-describedby')).toBe(false);
  });

  it('não avisa quando o portal está inativo, e avisa ao ativar pelo switch', async () => {
    await render(config({ enabled: false }));
    expect(warning()).toBeNull();

    enabledSwitch().click();
    await settle();
    expect(warning()).not.toBeNull();
    expect(enabledSwitch().getAttribute('aria-describedby')).toBe('no-portfolio-warning');
  });

  it('o aviso some ao escolher uma carteira', async () => {
    await render(config());
    const region = warning()?.closest('[role="status"]');
    expect(region).toBeTruthy();

    portfolioControl().setValue(['port-1']);
    await settle();
    expect(warning()).toBeNull();
    expect(enabledSwitch().hasAttribute('aria-describedby')).toBe(false);
    // a mesma região de status continua na tela para anunciar o aviso quando ele voltar
    expect(region?.isConnected).toBe(true);
  });
});
