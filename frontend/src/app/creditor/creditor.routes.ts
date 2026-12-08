import { inject } from '@angular/core';
import { CanActivateFn, Router, Routes, UrlTree } from '@angular/router';
import { map } from 'rxjs';
import { provideBootstrapComponentDefaults } from '../core/config/bootstrap-components.config';
import { addressOf, creditorBase, creditorSiteMatch } from './data/creditor-address';
import { CreditorSession } from './data/creditor-session';
import { CreditorPermission } from './data/creditor.models';

/**
 * Telas da pessoa do credor exigem a sessão do portal do credor desta assessoria <b>e</b> deste endereço. Sem ela na
 * memória (recarregou a página), tenta renovar pelo cookie; sem sessão, volta à entrada. Sessão de outro credor (ou do
 * credor com endereço próprio no endereço neutro) vai para o mesmo caminho no endereço do credor da sessão — os dados
 * nunca aparecem com a marca de outro credor (RS-148). Com `permission`, a tela também exige a permissão do portal —
 * sem ela, volta ao Início (o menu já esconde o item).
 */
export function creditorAccessGuard(permission?: string): CanActivateFn {
  return (route, state) => {
    const { tenant, site } = addressOf(route);
    const session = inject(CreditorSession);
    const router = inject(Router);
    const decide = (): boolean | UrlTree => {
      const me = session.me();
      if (!me || me.tenantSlug !== tenant) {
        return router.createUrlTree([...creditorBase(tenant, site), 'entrar']);
      }
      if ((me.siteSlug ?? null) !== (site ?? null)) {
        return sameScreenAt(router, state.url, creditorBase(tenant, site), creditorBase(tenant, me.siteSlug));
      }
      return !permission || me.permissions.includes(permission) ? true : router.createUrlTree([...creditorBase(tenant, site), 'inicio']);
    };
    if (session.isActiveForTenant(tenant)) {
      return decide();
    }
    return session.restore().pipe(
      map((outcome) => (outcome === 'renewed' && session.isActiveForTenant(tenant) ? decide() : router.createUrlTree([...creditorBase(tenant, site), 'entrar']))),
    );
  };
}

/** A mesma tela (caminho depois do endereço, filtros e âncora) em outro endereço do portal. */
function sameScreenAt(router: Router, url: string, from: string[], to: string[]): UrlTree {
  const tree = router.parseUrl(url);
  const segments = tree.root.children['primary']?.segments.map((s) => s.path) ?? [];
  const rest = segments.slice(from.length);
  return router.createUrlTree([...to, ...rest], { queryParams: tree.queryParams, fragment: tree.fragment ?? undefined });
}

export const creditorSessionGuard: CanActivateFn = creditorAccessGuard();

/**
 * Páginas do portal do credor, iguais no endereço da assessoria e no do credor. O primeiro segmento de cada uma está
 * em `creditor-site-reserved.json` (nunca vira endereço de credor — o spec confere).
 */
export function creditorPages(): Routes {
  return [
    { path: '', pathMatch: 'full', redirectTo: 'inicio' },
    {
      path: 'entrar',
      title: 'Entrar no portal do credor',
      loadComponent: () => import('./pages/creditor-login').then((m) => m.CreditorLogin),
    },
    {
      path: 'ativar',
      title: 'Ativar acesso ao portal do credor',
      loadComponent: () => import('./pages/creditor-activation').then((m) => m.CreditorActivation),
    },
    {
      path: 'esqueci-a-senha',
      title: 'Esqueci a senha',
      loadComponent: () => import('./pages/creditor-forgot-password').then((m) => m.CreditorForgotPassword),
    },
    {
      path: 'redefinir-senha',
      title: 'Redefinir a senha',
      loadComponent: () => import('./pages/creditor-reset-password').then((m) => m.CreditorResetPassword),
    },
    {
      path: 'inicio',
      title: 'Início',
      canActivate: [creditorSessionGuard],
      loadComponent: () => import('./pages/creditor-home').then((m) => m.CreditorHome),
    },
    {
      path: 'prestacao-de-contas',
      title: 'Prestação de contas',
      canActivate: [creditorAccessGuard(CreditorPermission.OVERVIEW)],
      loadComponent: () => import('./pages/creditor-statements').then((m) => m.CreditorStatements),
    },
    {
      path: 'prestacao-de-contas/:id',
      title: 'Demonstrativo',
      canActivate: [creditorAccessGuard(CreditorPermission.OVERVIEW)],
      loadComponent: () => import('./pages/creditor-statement-detail').then((m) => m.CreditorStatementDetailPage),
    },
    {
      path: 'contestacoes',
      title: 'Contestações',
      canActivate: [creditorAccessGuard(CreditorPermission.OVERVIEW)],
      loadComponent: () => import('./pages/creditor-disputes').then((m) => m.CreditorDisputes),
    },
    {
      path: 'contestacoes/:id',
      title: 'Contestação',
      canActivate: [creditorAccessGuard(CreditorPermission.OVERVIEW)],
      loadComponent: () => import('./pages/creditor-dispute-detail').then((m) => m.CreditorDisputeDetailPage),
    },
    {
      path: 'titulos',
      title: 'Títulos',
      canActivate: [creditorAccessGuard(CreditorPermission.OVERVIEW)],
      loadComponent: () => import('./pages/creditor-titles').then((m) => m.CreditorTitles),
    },
    {
      path: 'titulos/:titleId',
      title: 'Título',
      canActivate: [creditorAccessGuard(CreditorPermission.OVERVIEW)],
      loadComponent: () => import('./pages/creditor-title-detail').then((m) => m.CreditorTitleDetailPage),
    },
    {
      // ficha "Devedor" (ADR 0020): ancorada no título, sem o devedor na URL; título da aba fixo (nunca o nome)
      path: 'titulos/:titleId/devedor',
      title: 'Devedor',
      canActivate: [creditorAccessGuard(CreditorPermission.DEBTOR_ANALYSIS_VIEW)],
      loadComponent: () => import('./pages/creditor-debtor').then((m) => m.CreditorDebtorPage),
    },
    {
      path: 'pedidos',
      title: 'Meus pedidos',
      canActivate: [creditorAccessGuard(CreditorPermission.OVERVIEW)],
      loadComponent: () => import('./pages/creditor-requests').then((m) => m.CreditorRequests),
    },
    {
      path: 'pedidos/novo',
      title: 'Nova instrução',
      canActivate: [creditorAccessGuard(CreditorPermission.REQUEST_SEND)],
      loadComponent: () => import('./pages/creditor-request-new').then((m) => m.CreditorRequestNew),
    },
    {
      path: 'pedidos/:requestId',
      title: 'Pedido',
      canActivate: [creditorAccessGuard(CreditorPermission.OVERVIEW)],
      loadComponent: () => import('./pages/creditor-request-detail').then((m) => m.CreditorRequestDetailPage),
    },
    {
      path: 'pagamentos',
      title: 'Pagamentos informados',
      canActivate: [creditorAccessGuard(CreditorPermission.OVERVIEW)],
      loadComponent: () => import('./pages/creditor-payments').then((m) => m.CreditorPayments),
    },
    {
      path: 'atividade',
      title: 'Minha atividade',
      canActivate: [creditorAccessGuard(CreditorPermission.OVERVIEW)],
      loadComponent: () => import('./pages/creditor-activity').then((m) => m.CreditorActivity),
    },
    { path: '**', redirectTo: 'inicio' },
  ];
}

const layout = () => import('./layout/creditor-layout').then((m) => m.CreditorLayout);

/**
 * Portal do credor (ADR 0011): aplicação separada do app interno e do portal do devedor — carregada sob demanda, com
 * moldura própria, sem o shell nem a sessão dos usuários internos. Dois endereços com as mesmas telas:
 * `/credor/<assessoria>/...` (marca neutra da assessoria) e `/credor/<assessoria>/<credor>/...` (marca do credor).
 */
export const CREDITOR_ROUTES: Routes = [
  {
    path: ':slug',
    providers: [provideBootstrapComponentDefaults()],
    children: [
      { path: ':site', canMatch: [creditorSiteMatch], loadComponent: layout, children: creditorPages() },
      { path: '', loadComponent: layout, children: creditorPages() },
    ],
  },
];
