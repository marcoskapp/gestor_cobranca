import { Component, computed, effect, inject, signal } from '@angular/core';
import { Title } from '@angular/platform-browser';
import { rxResource, toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { NgbDropdown, NgbDropdownItem, NgbDropdownMenu, NgbDropdownToggle, NgbTooltip } from '@ng-bootstrap/ng-bootstrap';
import { Observable, filter, map } from 'rxjs';
import { toApiError } from '../../core/http/problem';
import { ThemeService } from '../../core/preferences/theme.service';
import { Icon } from '../../shared/components/icon/icon';
import { CreditorApi } from '../data/creditor.api';
import { CreditorAwaitingState } from '../data/creditor-awaiting';
import { CreditorSession } from '../data/creditor-session';
import { CreditorLinkToken } from '../data/creditor-link-token';
import { CreditorEntry, CreditorPermission } from '../data/creditor.models';
import { brandColor, injectCreditorAddress } from '../data/creditor-address';
import { fragmentToken } from '../pages/creditor-errors';

/**
 * Moldura do portal do credor: no endereço da assessoria, a marca neutra (nome da assessoria); no endereço do credor
 * (`/credor/<assessoria>/<credor>`), o logotipo, o nome e as cores do credor. O credor e a pessoa no contexto,
 * navegação curta, tema claro/escuro e "Sair". Não usa o shell, o menu nem a sessão dos usuários internos.
 * <p>
 * As cores entram só como variáveis CSS por binding de estilo, depois de reconferidas (`#RRGGBB`; fora disso, marca
 * neutra — RS-152); nada de folha de estilo montada por texto.
 */
@Component({
  selector: 'app-creditor-layout',
  imports: [NgbDropdown, NgbDropdownItem, NgbDropdownMenu, NgbDropdownToggle, NgbTooltip, Icon, RouterOutlet, RouterLink, RouterLinkActive],
  styleUrl: './creditor-layout.scss',
  host: {
    '[class.cr--branded]': 'branded()',
    '[style.--creditor-primary]': 'primary()',
    '[style.--creditor-accent]': 'accent()',
  },
  template: `
    <a class="app-skip-link" href="#credor-conteudo">Pular para o conteúdo</a>
    <header class="cr__header">
      <div class="cr__bar">
        <a class="cr__brand" [routerLink]="address.path(me() ? 'inicio' : 'entrar')">
          @if (logoUrl(); as logo) {
            <!-- o nome do credor está ao lado, no texto: o logotipo é decorativo para o leitor de tela -->
            <img class="cr__logo" [src]="logo" alt="" (error)="logoFailed.set(brand()?.logoVersion ?? null)" />
          } @else {
            <span class="cr__monogram" aria-hidden="true">{{ initials() }}</span>
          }
          <span class="cr__names">
            <span class="cr__tenant">{{ brandName() }}</span>
            <span class="cr__portal">{{ subtitle() }}</span>
          </span>
        </a>
        <span class="cr__spacer"></span>
        <button class="btn btn-outline-secondary border-0" type="button" (click)="theme.toggleTheme()"
                [attr.aria-label]="theme.effectiveTheme() === 'dark' ? 'Usar tema claro' : 'Usar tema escuro'"
                [ngbTooltip]="theme.effectiveTheme() === 'dark' ? 'Usar tema claro' : 'Usar tema escuro'">
          <app-icon [name]="theme.effectiveTheme() === 'dark' ? 'sun' : 'moon-stars'" />
        </button>
        @if (me(); as m) {
          <div ngbDropdown placement="bottom-end" class="cr__user">
            <button ngbDropdownToggle class="btn btn-link cr__who" type="button" [attr.aria-label]="'Menu de ' + m.name">
              <app-icon name="person" />
              <span class="d-none d-sm-inline">{{ m.name }}</span>
            </button>
            <div ngbDropdownMenu>
              <span class="dropdown-header">{{ m.roleLabel }}</span>
              @if (can(permission.OVERVIEW)) {
                <a ngbDropdownItem [routerLink]="address.path('atividade')">
                  <app-icon name="clock-history" /> Minha atividade
                </a>
              }
              <button ngbDropdownItem type="button" (click)="logout()">
                <app-icon name="box-arrow-right" /> Sair
              </button>
            </div>
          </div>
        }
      </div>
      @if (me()) {
        <nav class="cr__nav app-scroll-x" aria-label="Seções do portal do credor">
          <a [routerLink]="address.path('inicio')" routerLinkActive="cr__nav--active" ariaCurrentWhenActive="page">
            <app-icon name="house" /> Início
          </a>
          @if (can(permission.OVERVIEW)) {
            <a [routerLink]="address.path('titulos')" routerLinkActive="cr__nav--active" ariaCurrentWhenActive="page">
              <app-icon name="card-list" /> Títulos
            </a>
            <a [routerLink]="address.path('prestacao-de-contas')" routerLinkActive="cr__nav--active" ariaCurrentWhenActive="page">
              <app-icon name="file-earmark-text" /> Prestação de contas
            </a>
            <a [routerLink]="address.path('contestacoes')" routerLinkActive="cr__nav--active" ariaCurrentWhenActive="page"
               [attr.aria-label]="disputesLabel()">
              <app-icon name="chat-square-text" /> Contestações
              @if (awaitingDisputes(); as n) {
                <span class="badge rounded-pill text-bg-warning cr__count" aria-hidden="true">{{ n }}</span>
              }
            </a>
            <a [routerLink]="address.path('pagamentos')" routerLinkActive="cr__nav--active" ariaCurrentWhenActive="page">
              <app-icon name="cash-coin" /> Pagamentos informados
            </a>
            <a [routerLink]="address.path('pedidos')" routerLinkActive="cr__nav--active" ariaCurrentWhenActive="page"
               [attr.aria-label]="requestsLabel()">
              <app-icon name="send" /> Meus pedidos
              @if (awaitingRequests(); as n) {
                <span class="badge rounded-pill text-bg-warning cr__count" aria-hidden="true">{{ n }}</span>
              }
            </a>
          }
        </nav>
      }
    </header>
    <main class="cr__main" id="credor-conteudo" tabindex="-1">
      @if (site.error()) {
        <section class="app-card text-center" role="alert">
          @if (siteNotFound()) {
            <h1 class="h4">Endereço não encontrado</h1>
            <p>Confira o link recebido da assessoria.</p>
          } @else {
            <h1 class="h4">Não foi possível abrir o portal</h1>
            <p>Verifique a internet e tente de novo em alguns instantes.</p>
            <button class="btn btn-outline-secondary" type="button" (click)="site.reload()">Tentar novamente</button>
          }
        </section>
      } @else if (site.value()) {
        <router-outlet />
      } @else {
        <p class="app-muted" role="status">Carregando…</p>
      }
    </main>
    <footer class="cr__footer app-muted">
      Acesso pessoal e registrado. Dúvidas sobre o acesso: fale com a assessoria {{ site.value()?.name }}.
    </footer>
  `,
})
export class CreditorLayout {
  protected readonly theme = inject(ThemeService);
  private readonly api = inject(CreditorApi);
  private readonly session = inject(CreditorSession);
  private readonly router = inject(Router);

  private readonly route = inject(ActivatedRoute);
  protected readonly address = injectCreditorAddress(this.route);
  protected readonly site = rxResource({
    params: () => ({ tenant: this.address.tenant(), site: this.address.site() }),
    stream: ({ params }): Observable<CreditorEntry> =>
      params.site
        ? this.api.siteBrand(params.tenant, params.site)
        : this.api.site(params.tenant).pipe(map((s) => ({ name: s.name, brand: null }))),
  });
  protected readonly siteNotFound = computed(() => toApiError(this.site.error()).status === 404);
  protected readonly brand = computed(() => (this.site.hasValue() ? this.site.value()?.brand ?? null : null));
  /** Cores reconferidas: só `#RRGGBB`; com uma delas fora do formato, as duas ficam neutras. */
  protected readonly primary = computed(() => (brandColor(this.brand()?.primaryColor) && brandColor(this.brand()?.accentColor) ? brandColor(this.brand()?.primaryColor) : null));
  protected readonly accent = computed(() => (this.primary() ? brandColor(this.brand()?.accentColor) : null));
  protected readonly branded = computed(() => this.primary() !== null);
  /** Versão do logotipo que falhou ao carregar: uma versão nova (logotipo trocado) tenta de novo. */
  protected readonly logoFailed = signal<string | null>(null);
  protected readonly logoUrl = computed(() => {
    const version = this.brand()?.logoVersion;
    const site = this.address.site();
    return version && site && version !== this.logoFailed() ? this.api.logoUrl(this.address.tenant(), site, version) : null;
  });
  /** Nome na marca: o do credor no endereço dele; o da assessoria no endereço neutro. */
  protected readonly brandName = computed(() => this.brand()?.creditorName || (this.site.hasValue() ? this.site.value()?.name : '') || '');
  protected readonly subtitle = computed(() => {
    const tenantName = this.site.hasValue() ? this.site.value()?.name : '';
    if (this.brand()?.creditorName) {
      return `Portal do credor · ${tenantName}`;
    }
    return `Portal do credor${this.me() ? ' · ' + this.me()!.creditorName : ''}`;
  });
  /** Só a sessão desta assessoria e deste endereço (o cookie de renovação não distingue assessorias nem credores). */
  protected readonly me = computed(() => {
    const m = this.session.me();
    return m && this.session.isActiveFor(this.address.tenant(), this.address.site()) ? m : null;
  });
  protected readonly permission = CreditorPermission;

  /**
   * Contador do item "Contestações": as que aguardam a posição do credor, de `GET /awaiting` (sem cache, pelo mesmo
   * filtro da aba "Aguardando você"), lido uma vez por navegação e compartilhado com o Início. Sem a visão geral,
   * nenhuma chamada sai.
   */
  private readonly awaiting = inject(CreditorAwaitingState).resource;
  protected readonly awaitingDisputes = computed(() => (this.awaiting.hasValue() ? this.awaiting.value()!.counts.disputes : 0));
  protected readonly disputesLabel = computed(() => {
    const n = this.awaitingDisputes();
    if (!n) {
      return null;
    }
    const who = this.can(CreditorPermission.DISPUTE_RESPOND) ? 'aguardando você' : 'aguardando o seu time';
    return `Contestações, ${n} ${who}`;
  });
  /** Contador do item "Meus pedidos": pedidos com pergunta da assessoria aguardando resposta (aba "Aguardando você"). */
  protected readonly awaitingRequests = computed(() =>
    this.awaiting.hasValue() ? (this.awaiting.value()!.counts.requests ?? 0) : 0);
  protected readonly requestsLabel = computed(() => {
    const n = this.awaitingRequests();
    if (!n) {
      return null;
    }
    const who = this.can(CreditorPermission.REQUEST_SEND) ? 'aguardando você' : 'aguardando o seu time';
    return `Meus pedidos, ${n} ${who}`;
  });
  protected can(permission: string): boolean {
    return this.me()?.permissions.includes(permission) ?? false;
  }
  protected readonly initials = computed(() =>
    this.brandName()
      .split(/\s+/)
      .filter(Boolean)
      .slice(0, 2)
      .map((w) => w[0]?.toUpperCase())
      .join(''),
  );

  private readonly title = inject(Title);
  private readonly pageTitle = toSignal(
    this.router.events.pipe(
      filter((e) => e instanceof NavigationEnd),
      map(() => deepestTitle(this.route)),
    ),
    { initialValue: deepestTitle(this.route) },
  );

  constructor() {
    // título da aba com a marca da assessoria (o credor não vê o nome do sistema)
    effect(() => {
      const brand = this.brandName();
      const page = this.pageTitle();
      if (brand) {
        this.title.setTitle(page ? `${page} · ${brand}` : brand);
      }
    });
    // o token do link (convite, nova senha) sai da barra de endereços antes de qualquer carregamento e fica só em memória
    const link = inject(CreditorLinkToken);
    const token = fragmentToken(window.location.hash.replace(/^#/, ''));
    if (token) {
      link.keep(token);
      history.replaceState(history.state, '', window.location.pathname + window.location.search);
    }
  }

  protected logout(): void {
    const entry = this.address.path('entrar');
    this.api.logout().subscribe({ complete: () => this.leave(entry), error: () => this.leave(entry) });
  }

  private leave(entry: string[]): void {
    this.session.clear('logout');
    void this.router.navigate(entry);
  }
}

function deepestTitle(route: ActivatedRoute): string | null {
  let current: ActivatedRoute | null = route;
  let title: string | null = null;
  while (current) {
    const t = current.snapshot?.routeConfig?.title;
    if (typeof t === 'string') {
      title = t;
    }
    current = current.firstChild;
  }
  return title;
}
