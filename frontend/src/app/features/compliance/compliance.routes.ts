import { Routes } from '@angular/router';
import { permissionGuard } from '../../core/auth/auth.guards';
import { Permission } from '../../core/auth/permission';

const restrictions = [Permission.CONTACT_RESTRICTION_MANAGE];
/** Solicitações de titulares, bases legais e operadores (mesma permissão; reaproveitada pelos atalhos de configuração). */
export const DATA_SUBJECT_PERMISSIONS: readonly string[] = [Permission.DATA_SUBJECT_REQUEST_MANAGE];
const dataSubject = DATA_SUBJECT_PERMISSIONS;
const vulnerability = [Permission.VULNERABILITY_REGISTER, Permission.VULNERABILITY_MANAGE];
const complaints = [Permission.COMPLAINT_REGISTER, Permission.COMPLAINT_MANAGE];

/** `/compliance`: permissões espelham o `@PreAuthorize` dos controllers do módulo. */
export const COMPLIANCE_ROUTES: Routes = [
  { path: '', pathMatch: 'full', redirectTo: 'restricoes' },
  {
    path: 'restricoes',
    title: 'Restrições de contato',
    canActivate: [permissionGuard],
    data: { permissions: restrictions },
    loadComponent: () => import('./restrictions/restriction-list/restriction-list').then((m) => m.RestrictionList),
  },
  {
    path: 'politica-de-contato',
    title: 'Política de contato',
    canActivate: [permissionGuard],
    data: { permissions: restrictions },
    loadComponent: () => import('./policies/contact-policy').then((m) => m.ContactPolicyPage),
  },
  {
    path: 'feriados',
    title: 'Feriados',
    canActivate: [permissionGuard],
    data: { permissions: restrictions },
    loadComponent: () => import('./holidays/holiday-list').then((m) => m.HolidayList),
  },
  {
    path: 'bases-legais',
    title: 'Bases legais',
    canActivate: [permissionGuard],
    data: { permissions: dataSubject },
    loadComponent: () => import('./legal-bases/legal-basis-list').then((m) => m.LegalBasisList),
  },
  {
    // base legal da qualificação do devedor PJ (o caso de uso é do módulo de dívida; a configuração é de conformidade)
    path: 'verificacao-de-empresas',
    title: 'Verificação de empresas devedoras',
    canActivate: [permissionGuard],
    data: { permissions: [Permission.DEBTOR_QUALIFY_MANAGE] },
    loadComponent: () => import('../debt/settings/company-qualification-settings').then((m) => m.CompanyQualificationSettingsPage),
  },
  {
    path: 'operadores',
    title: 'Operadores e suboperadores',
    canActivate: [permissionGuard],
    data: { permissions: dataSubject },
    loadComponent: () => import('./processors/processor-list').then((m) => m.ProcessorList),
  },
  {
    path: 'solicitacoes-titulares',
    title: 'Solicitações de titulares',
    canActivate: [permissionGuard],
    data: { permissions: dataSubject },
    loadComponent: () => import('./requests/request-list/request-list').then((m) => m.RequestList),
  },
  {
    path: 'solicitacoes-titulares/:id',
    title: 'Solicitação do titular',
    canActivate: [permissionGuard],
    data: { permissions: dataSubject },
    loadComponent: () => import('./requests/request-detail/request-detail').then((m) => m.RequestDetail),
  },
  {
    path: 'avisos-credores',
    title: 'Avisos aos credores',
    canActivate: [permissionGuard],
    data: { permissions: dataSubject, allCreditors: true },
    loadComponent: () => import('./erasure-notices/erasure-notice-list').then((m) => m.ErasureNoticeList),
  },
  {
    path: 'avisos-credores/:id',
    title: 'Aviso ao credor',
    canActivate: [permissionGuard],
    data: { permissions: dataSubject, allCreditors: true },
    loadComponent: () => import('./erasure-notices/erasure-notice-detail').then((m) => m.ErasureNoticeDetail),
  },
  {
    path: 'vulnerabilidade',
    title: 'Vulnerabilidade e superendividamento',
    canActivate: [permissionGuard],
    data: { permissions: vulnerability },
    loadComponent: () => import('./vulnerability/vulnerability-page').then((m) => m.VulnerabilityPage),
  },
  {
    path: 'reclamacoes',
    title: 'Reclamações',
    canActivate: [permissionGuard],
    data: { permissions: complaints },
    loadComponent: () => import('./complaints/complaint-list').then((m) => m.ComplaintList),
  },
  {
    path: 'reclamacoes/configuracao',
    title: 'Prazos e indicador de reclamações',
    canActivate: [permissionGuard],
    data: { permissions: [Permission.COMPLAINT_MANAGE] },
    loadComponent: () => import('./complaints/complaint-config').then((m) => m.ComplaintConfigPage),
  },
  {
    path: 'reclamacoes/:id',
    title: 'Reclamação',
    canActivate: [permissionGuard],
    data: { permissions: complaints },
    loadComponent: () => import('./complaints/complaint-detail').then((m) => m.ComplaintDetailPage),
  },
  {
    path: 'retencao',
    title: 'Retenção de dados',
    canActivate: [permissionGuard],
    data: { permissions: [Permission.RETENTION_MANAGE] },
    loadComponent: () => import('./retention/retention').then((m) => m.RetentionPage),
  },
];
