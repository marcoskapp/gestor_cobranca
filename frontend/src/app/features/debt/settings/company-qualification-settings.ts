import { Component, inject, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { finalize } from 'rxjs';
import { toApiError, userMessage } from '../../../core/http/problem';
import { NotificationService } from '../../../core/notification/notification.service';
import { ConfirmService } from '../../../shared/components/confirm-dialog/confirm.service';
import { EmptyState } from '../../../shared/components/empty-state/empty-state';
import { Icon } from '../../../shared/components/icon/icon';
import { PageHeader } from '../../../shared/components/page-header/page-header';
import { Skeleton } from '../../../shared/components/skeleton/skeleton';
import { valueOr } from '../../../shared/data/resource-value';
import { DialogService } from '../../../shared/dialog/dialog.service';
import { AppDatePipe } from '../../../shared/pipes/date-time.pipe';
import {
  COMPANY_QUALIFICATION_ERROR_LABELS,
  COMPANY_QUALIFICATION_LEGAL_BASIS_LABELS,
  CompanyQualificationApi,
  CompanyQualificationSettings,
} from '../data/company-qualification';
import { CompanyQualificationLegalBasisDialog, CompanyQualificationLegalBasisDialogData } from './company-qualification-legal-basis-dialog';

/**
 * Base legal da verificação de empresas devedoras (qualificação do devedor PJ, docs/negocio/qualificacao-devedor-pj.md
 * §8): registrar, trocar ou desligar. Sem base legal, ninguém registra verificação nova; as já registradas continuam
 * visíveis na ficha. Rota e menu exigem `DEBTOR_QUALIFY_MANAGE` (Compliance e Administrador).
 */
@Component({
  selector: 'app-company-qualification-settings',
  imports: [Icon, AppDatePipe, EmptyState, PageHeader, Skeleton],
  template: `
    <app-page-header title="Verificação de empresas devedoras" subtitle="Base legal para registrar a situação pública das empresas devedoras." />
    @if (resource.isLoading() && !settings()) {
      <app-skeleton variant="card" [rows]="4" />
    } @else if (resource.status() === 'error') {
      <app-empty-state icon="cloud-slash" tone="error" title="Não foi possível carregar a configuração." message="Verifique a conexão e tente novamente.">
        <button class="btn btn-outline-primary" type="button" (click)="resource.reload()">Tentar novamente</button>
      </app-empty-state>
    } @else if (settings(); as s) {
      <section class="app-card cqs-card" aria-labelledby="cqs-legal" data-tour="company-qualification-legal-basis">
        <div class="cqs-head">
          <h2 class="app-card__title mb-0" id="cqs-legal">Base legal do tratamento</h2>
          <div class="d-flex flex-wrap gap-2">
            @if (s.enabled) {
              <button class="btn btn-outline-danger" type="button" (click)="disable()" [disabled]="busy()">Desligar</button>
            }
            <button class="btn d-inline-flex align-items-center gap-2" type="button" [class.btn-primary]="!s.enabled" [class.btn-outline-primary]="s.enabled" (click)="legalBasis(s)" [disabled]="busy()">
              <app-icon name="shield-check" />
              {{ s.enabled ? 'Alterar base legal' : 'Registrar base legal' }}
            </button>
          </div>
        </div>
        <p class="cqs-text">
          Com a base legal registrada, quem tem permissão registra na ficha do devedor pessoa jurídica o que consultou em fontes públicas
          (situação do CNPJ, endereço, telefone comercial, presença comercial e reputação), com fonte e data. Nada entra no score.
        </p>
        @if (error()) {
          <div class="alert alert-danger d-flex gap-2 align-items-start" role="alert"><app-icon name="exclamation-circle" /><span>{{ error() }}</span></div>
        }
        @if (s.enabled) {
          <dl class="app-definition-list mb-0">
            <dt>Situação</dt>
            <dd><span class="app-status app-status--success"><app-icon class="app-status__icon" name="check-circle" />Verificação habilitada</span></dd>
            <dt>Base legal</dt>
            <dd>{{ s.legalBasis ? labels[s.legalBasis] : '—' }}</dd>
            <dt>Referência</dt>
            <dd class="cqs-break">{{ s.legalBasisReference || '—' }}</dd>
            <dt>Registrada</dt>
            <dd>{{ s.registeredAt | appDate }}</dd>
          </dl>
        } @else {
          <div class="alert alert-warning d-flex gap-2 align-items-start mb-0" role="status">
            <app-icon name="exclamation-triangle" />
            <span>
              <strong>Verificação desabilitada.</strong> O registro de verificações fica oculto na ficha do devedor até a assessoria registrar a base
              legal (proteção do crédito ou legítimo interesse, com a avaliação aprovada). As verificações já registradas continuam visíveis.
            </span>
          </div>
        }
      </section>
    }
  `,
  styles: `
    .cqs-card { max-width: 960px; }
    .cqs-head {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: 8px;
    }
    .cqs-text {
      margin: 12px 0;
      font-size: var(--app-text-sm);
    }
    .cqs-break { overflow-wrap: anywhere; }
  `,
})
export class CompanyQualificationSettingsPage {
  private readonly api = inject(CompanyQualificationApi);
  private readonly confirm = inject(ConfirmService);
  private readonly dialog = inject(DialogService);
  private readonly notifications = inject(NotificationService);
  protected readonly labels = COMPANY_QUALIFICATION_LEGAL_BASIS_LABELS;
  protected readonly resource = rxResource({ stream: () => this.api.settings() });
  protected readonly settings = valueOr<CompanyQualificationSettings | undefined>(this.resource, undefined);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  protected legalBasis(s: CompanyQualificationSettings): void {
    this.dialog
      .open<CompanyQualificationLegalBasisDialog, CompanyQualificationLegalBasisDialogData, CompanyQualificationSettings>(
        CompanyQualificationLegalBasisDialog,
        { data: { current: s } },
      )
      .afterClosed()
      .subscribe((saved) => {
        if (saved) {
          this.notifications.success(s.enabled ? 'Base legal atualizada.' : 'Base legal registrada: a verificação de empresas está habilitada.');
          this.error.set(null);
          this.resource.set(saved);
        }
      });
  }

  protected disable(): void {
    this.confirm
      .confirm({
        title: 'Desligar a verificação de empresas',
        message: 'Ninguém poderá registrar verificação nova até a base legal ser registrada de novo. As verificações já registradas continuam visíveis na ficha.',
        confirmLabel: 'Desligar',
        destructive: true,
      })
      .subscribe(() => {
        this.busy.set(true);
        this.error.set(null);
        this.api
          .removeLegalBasis()
          .pipe(finalize(() => this.busy.set(false)))
          .subscribe({
            next: (saved) => {
              this.notifications.success('Verificação de empresas desligada.');
              this.resource.set(saved);
            },
            error: (err: unknown) => {
              const e = toApiError(err);
              this.error.set((e.code && COMPANY_QUALIFICATION_ERROR_LABELS[e.code]) || userMessage(e));
            },
          });
      });
  }
}
