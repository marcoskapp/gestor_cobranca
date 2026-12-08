import { Routes } from '@angular/router';
import { permissionGuard } from '../../core/auth/auth.guards';
import { CREDITOR_REQUESTS_PERMISSIONS } from './creditor-requests.permissions';

/** `/pedidos-dos-credores`: central das instruções e mensagens dos credores (Portal 3) e a ficha do pedido. */
export const CREDITOR_REQUESTS_ROUTES: Routes = [
  {
    path: '',
    title: 'Pedidos dos credores',
    canActivate: [permissionGuard],
    data: { permissions: CREDITOR_REQUESTS_PERMISSIONS.central },
    loadComponent: () => import('./creditor-requests-central').then((m) => m.CreditorRequestsCentral),
  },
  {
    path: ':id',
    title: 'Pedido do credor',
    canActivate: [permissionGuard],
    data: { permissions: CREDITOR_REQUESTS_PERMISSIONS.instructions },
    loadComponent: () => import('./creditor-instruction-page').then((m) => m.CreditorInstructionPage),
  },
];
