import { Injectable, inject } from '@angular/core';
import { Router } from '@angular/router';
import { findScreen } from '../../core/onboarding/content/screens';
import { findTour } from '../../core/onboarding/content/tours';
import { loadScreenManual } from '../../core/onboarding/manual/manual-index';
import { composeScreenTour } from '../../core/onboarding/manual/screen-tour';
import { TourEngine } from '../../core/onboarding/tour/tour-engine.service';
import { isSiteSegment } from './creditor-address';

/**
 * Caminho da tela registrada em `screens.ts`: no endereço do credor (`/credor/<assessoria>/<credor>/...`) a tela é a
 * mesma do endereço neutro (`/credor/<assessoria>/...`), onde está registrada.
 */
export function creditorScreenUrl(url: string): string {
  const path = url.split(/[?#]/)[0] ?? '/';
  const parts = path.split('/'); // ['', 'credor', assessoria, credor?, ...]
  return parts[1] === 'credor' && isSiteSegment(parts[3]) ? [...parts.slice(0, 3), ...parts.slice(4)].join('/') : path;
}

/**
 * Tour leve de uma tela do portal do credor ("Conhecer a tela"): o objetivo do manual rápido e os passos do tour da
 * tela, sem gravar o desfecho (o portal não tem o estado de onboarding do app interno). A tela vem do endereço atual,
 * no endereço neutro ou no do credor.
 */
@Injectable({ providedIn: 'root' })
export class CreditorTour {
  private readonly router = inject(Router);
  private readonly engine = inject(TourEngine);

  async start(): Promise<void> {
    const screen = findScreen(creditorScreenUrl(this.router.url));
    const authored = screen?.tourId ? (findTour(screen.tourId) ?? null) : null;
    if (!screen || !authored) {
      return;
    }
    const manual = await loadScreenManual(screen.key).catch(() => undefined);
    const tour = composeScreenTour(screen, manual, authored);
    if (tour) {
      void this.engine.start({ ...tour, transient: true });
    }
  }
}
