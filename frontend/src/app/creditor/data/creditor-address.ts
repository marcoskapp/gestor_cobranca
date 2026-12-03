import { Signal, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, ActivatedRouteSnapshot, CanMatchFn } from '@angular/router';
import { combineLatest, map } from 'rxjs';
import RESERVED from '../creditor-site-reserved.json';

/**
 * Primeiros segmentos das rotas do portal do credor: nunca viram endereço de credor (`/credor/<assessoria>/<credor>`).
 * Fonte única com o servidor (o teste Java lê o mesmo arquivo) — rota nova no portal entra no JSON (o spec confere).
 */
export const CREDITOR_RESERVED_SEGMENTS: ReadonlySet<string> = new Set<string>(RESERVED);

/** Mesmo formato do endereço no servidor (`BrandingRules.slug`): minúsculas, números e hífens, 3 a 60 caracteres. */
const SITE_SLUG = /^[a-z0-9]+(-[a-z0-9]+)*$/;

/** O segmento pode ser o endereço de um credor (formato válido e fora das rotas do portal). */
export function isSiteSegment(segment: string | null | undefined): boolean {
  return !!segment && segment.length >= 3 && segment.length <= 60 && SITE_SLUG.test(segment) && !CREDITOR_RESERVED_SEGMENTS.has(segment);
}

/** `/credor/:slug/:site/...` só casa quando o segmento não é uma página do portal (ex.: `entrar`). */
export const creditorSiteMatch: CanMatchFn = (_route, segments) => isSiteSegment(segments[0]?.path);

/** Começo do caminho do portal: `/credor/<assessoria>` (marca neutra) ou `/credor/<assessoria>/<credor>`. */
export function creditorBase(tenant: string, site: string | null | undefined): string[] {
  return site ? ['/credor', tenant, site] : ['/credor', tenant];
}

/** Assessoria e credor do endereço, lidos de qualquer rota sob `/credor`. */
export function addressOf(route: ActivatedRouteSnapshot): { tenant: string; site: string | null } {
  let tenant = '';
  let site: string | null = null;
  for (const r of route.pathFromRoot) {
    tenant = r.paramMap.get('slug') ?? tenant;
    site = r.paramMap.get('site') ?? site;
  }
  return { tenant, site };
}

/** Cor da marca reconferida antes de virar variável CSS (RS-152): fora de `#RRGGBB` maiúsculo, marca neutra. */
const COLOR = /^#[0-9A-F]{6}$/;
export function brandColor(value: string | null | undefined): string | null {
  return typeof value === 'string' && COLOR.test(value) ? value : null;
}

/** Endereço corrente do portal do credor: assessoria, credor (nulo no endereço neutro) e os caminhos no mesmo endereço. */
export interface CreditorAddress {
  readonly tenant: Signal<string>;
  readonly site: Signal<string | null>;
  base(): string[];
  path(...segments: string[]): string[];
}

/**
 * Lê o endereço da rota de quem chama (moldura ou tela), juntando os parâmetros de todas as rotas acima dela — vale no
 * endereço neutro e no do credor, sem provedor próprio. Chamar no contexto de injeção.
 */
export function injectCreditorAddress(route: ActivatedRoute = inject(ActivatedRoute)): CreditorAddress {
  const read = () => addressOf(route.snapshot);
  const params = combineLatest(route.pathFromRoot.map((r) => r.paramMap)).pipe(map(() => read()));
  const current = toSignal(params, { initialValue: read() });
  const tenant = computed(() => current().tenant);
  const site = computed(() => current().site);
  return {
    tenant,
    site,
    base: () => creditorBase(tenant(), site()),
    path: (...segments: string[]) => [...creditorBase(tenant(), site()), ...segments],
  };
}
