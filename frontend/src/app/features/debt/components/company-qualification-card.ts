import { Component, computed, inject, input, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { AuthService } from '../../../core/auth/auth.service';
import { Permission } from '../../../core/auth/permission';
import { NotificationService } from '../../../core/notification/notification.service';
import { ConfigLink } from '../../../shared/components/config-link/config-link';
import { Icon } from '../../../shared/components/icon/icon';
import { Skeleton } from '../../../shared/components/skeleton/skeleton';
import { DialogService } from '../../../shared/dialog/dialog.service';
import { AppDatePipe } from '../../../shared/pipes/date-time.pipe';
import {
  CompanyQualificationApi,
  QUALIFICATION_REASON_LABELS,
  QUALIFICATION_STATUS,
  VERIFICATION_KIND_LABELS,
  VERIFICATION_RESULT_LABELS,
  VERIFICATION_RESULT_TONES,
  VERIFICATION_SOURCE_LABELS,
  VERIFICATION_VALIDITY_DAYS,
  VerificationKind,
  VerificationView,
  reputationText,
} from '../data/company-qualification';
import { InsolvencyActions } from '../data/insolvency-actions';
import { CompanyVerificationDialog, CompanyVerificationDialogData } from './company-verification-dialog';

/** Tela de configuração da base legal (Compliance). */
export const COMPANY_QUALIFICATION_SETTINGS_ROUTE = '/compliance/verificacao-de-empresas';

/**
 * Bloco "Situação da empresa" da ficha do devedor PJ (qualificação F1, docs/negocio/qualificacao-devedor-pj.md §4):
 * resumo por regra fixa com o motivo, as cinco verificações (resultado, fonte e data), o histórico recolhível e o
 * registro de uma verificação nova (geral ou por linha, com o tipo já escolhido). Só para empresa e só com `DEBTOR_QUALIFY_VIEW` — sem a permissão, nada é
 * consultado nem exibido. Recuperação judicial ou falência não é registrada aqui: o atalho abre o registro do processo
 * (`InsolvencyActions`, o mesmo do aviso da ficha), e o bloco recarrega quando o processo muda.
 *
 * ```html
 * <app-company-qualification-card [debtorId]="d.id" [personType]="d.personType" [company]="{ name: d.name, maskedDocument: d.maskedDocument }" />
 * ```
 */
@Component({
  selector: 'app-company-qualification-card',
  imports: [Icon, Skeleton, AppDatePipe, ConfigLink],
  template: `
    @if (allowed() && (loading() || failed() || view()?.company)) {
      <section class="app-card cq" aria-labelledby="cq-title" data-tour="debtor-company-qualification">
        <div class="cq-head">
          <h2 class="app-card__title mb-0" id="cq-title">Situação da empresa</h2>
          @if (view()?.canRecord) {
            <button class="btn btn-sm btn-outline-primary d-inline-flex align-items-center gap-1" type="button" (click)="record()">
              <app-icon name="plus-lg" /> Registrar verificação
            </button>
          }
        </div>

        @if (loading()) {
          <div aria-busy="true" aria-label="Carregando a situação da empresa"><app-skeleton variant="lines" [rows]="3" /></div>
        } @else if (failed()) {
          <div class="alert alert-light d-flex gap-2 align-items-center mt-3 mb-0" role="alert">
            <app-icon name="exclamation-triangle" />
            <span class="flex-grow-1">Não foi possível carregar a situação da empresa.</span>
            <button class="btn btn-sm btn-outline-secondary" type="button" (click)="retry()">Tentar novamente</button>
          </div>
        } @else if (view(); as v) {
          @let status = statuses[v.summary.status];
          <p class="cq-summary" role="status">
            <span class="app-status" [class]="'app-status--' + status.tone"><app-icon class="app-status__icon" [name]="status.icon" />{{ status.label }}</span>
            @if (reasons(); as r) {
              <span class="cq-reasons">{{ r }}</span>
            } @else if (v.summary.status === 'NOT_VERIFIED') {
              <span class="cq-reasons">Nenhuma verificação registrada.{{ v.canRecord ? ' Use "Registrar verificação" depois de consultar uma fonte pública.' : '' }}</span>
            } @else if (v.summary.status === 'PARTIAL') {
              <span class="cq-reasons">Há verificações, mas sem CNPJ ativo com endereço ou telefone que confere.</span>
            }
            @if (v.summary.stale) {
              <span class="app-status app-status--warning"><app-icon class="app-status__icon" name="hourglass-split" />Verificação vencida (mais de {{ validity }} dias)</span>
            }
          </p>

          @if (!v.enabled && (canManage() || canQualify())) {
            <p class="cq-note app-muted">
              @if (canManage()) {
                A verificação de empresas ainda não foi habilitada: registre a base legal para liberar o registro.
                <app-config-link [route]="settingsRoute" label="Registrar a base legal" [permissions]="managePermissions" />
              } @else {
                A assessoria ainda não habilitou a verificação de empresas. Fale com a área de Compliance.
              }
            </p>
          }

          <!-- sem linhas (ex.: devedor anonimizado, verificações apagadas): fica só o resumo "Não verificada" -->
          @if (v.checks.length) {
          <ul class="cq-checks" aria-label="Verificações da empresa">
            @for (c of v.checks; track c.kind) {
              <li class="cq-check">
                <span class="cq-kind">{{ kindLabels[c.kind] }}</span>
                @if (v.canRecord) {
                  <button
                    class="btn btn-sm btn-outline-secondary cq-row-action"
                    type="button"
                    [attr.aria-label]="'Registrar verificação: ' + kindLabels[c.kind]"
                    (click)="record(c.kind)"
                  >
                    Registrar
                  </button>
                }
                @if (c.latest; as l) {
                  <span class="cq-detail">
                    <span class="app-status" [class]="'app-status--' + tones[l.result]">{{ resultLabels[l.result] }}</span>
                    @if (reputation(l); as rep) {
                      <span>{{ rep }}</span>
                    }
                    <span class="app-muted">{{ sourceLabels[l.source] }} · {{ l.verifiedOn | appDate: 'date' }}</span>
                    @if (l.stale) {
                      <span class="app-status app-status--warning">Vencida</span>
                    }
                    @if (l.note) {
                      <span class="cq-text">{{ l.note }}</span>
                    }
                  </span>
                } @else {
                  <span class="cq-detail app-muted">Não verificado</span>
                }
              </li>
            }
          </ul>
          }

          @if (v.canRegisterInsolvency && !v.insolvencyActive && insolvencyShortcut()) {
            <p class="cq-note">
              Encontrou recuperação judicial ou falência?
              <button class="btn btn-link btn-sm p-0 align-baseline" type="button" (click)="registerInsolvency()">Registrar o processo</button>
            </p>
          }

          @if (v.history.length) {
            <button
              class="btn btn-link btn-sm px-0 d-inline-flex align-items-center gap-1"
              type="button"
              [attr.aria-expanded]="historyOpen()"
              aria-controls="cq-history"
              (click)="historyOpen.set(!historyOpen())"
            >
              <app-icon [name]="historyOpen() ? 'chevron-up' : 'chevron-down'" />
              Histórico de verificações ({{ v.history.length }})
            </button>
            @if (historyOpen()) {
              <ol class="cq-history" id="cq-history" aria-label="Histórico de verificações, da mais recente para a mais antiga">
                @for (h of v.history; track h.id) {
                  <li>
                    <strong>{{ h.verifiedOn | appDate: 'date' }}</strong> · {{ kindLabels[h.kind] }}: {{ resultLabels[h.result] }}
                    @if (reputation(h); as rep) {
                      ({{ rep }})
                    }
                    <span class="app-muted"> · {{ sourceLabels[h.source] }} · registrada em {{ h.recordedAt | appDate }}</span>
                    @if (h.note) {
                      <div class="cq-text">{{ h.note }}</div>
                    }
                  </li>
                }
              </ol>
            }
          }
        }
      </section>
    }
  `,
  styles: `
    :host { display: block; }
    .cq-head {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: 8px;
    }
    .cq-summary {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 4px 12px;
      margin: 12px 0;
    }
    .cq-reasons { font-size: var(--app-text-sm); }
    .cq-note { margin: 0 0 12px; font-size: var(--app-text-sm); }
    .cq-checks {
      margin: 0 0 8px;
      padding: 0;
      list-style: none;
    }
    .cq-check {
      display: grid;
      grid-template-columns: minmax(140px, 180px) 1fr;
      grid-template-areas: 'kind detail';
      gap: 4px 16px;
      padding: 8px 0;
      border-top: 1px solid var(--bs-border-color-translucent);
    }
    .cq-kind { grid-area: kind; font-weight: var(--app-font-weight-medium, 500); }
    .cq-check:has(.cq-row-action) {
      grid-template-columns: minmax(140px, 180px) 1fr auto;
      grid-template-areas: 'kind detail action';
    }
    .cq-row-action { grid-area: action; align-self: start; }
    .cq-detail {
      grid-area: detail;
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 4px 12px;
      min-width: 0;
      font-size: var(--app-text-sm);
    }
    .cq-text {
      flex-basis: 100%;
      overflow-wrap: anywhere;
      color: var(--bs-secondary-color);
    }
    .cq-history {
      margin: 4px 0 0;
      padding-left: 20px;
      font-size: var(--app-text-sm);
    }
    .cq-history li + li { margin-top: 6px; }
    @media (max-width: 575.98px) {
      .cq-check,
      .cq-check:has(.cq-row-action) {
        grid-template-columns: 1fr auto;
        grid-template-areas: 'kind action' 'detail detail';
      }
    }
  `,
})
export class CompanyQualificationCard {
  readonly debtorId = input.required<string>();
  readonly personType = input<string | null | undefined>(null);
  /** Razão social e documento mascarado (como a ficha mostra), exibidos no topo do formulário de registro. */
  readonly company = input<{ name: string; maskedDocument: string | null } | null>(null);
  /** Atalho para o registro do processo de recuperação judicial ou falência (fora do painel da estação, como o aviso). */
  readonly insolvencyShortcut = input(true);

  private readonly api = inject(CompanyQualificationApi);
  private readonly auth = inject(AuthService);
  private readonly dialog = inject(DialogService);
  private readonly notifications = inject(NotificationService);
  private readonly insolvency = inject(InsolvencyActions);

  protected readonly statuses = QUALIFICATION_STATUS;
  protected readonly kindLabels = VERIFICATION_KIND_LABELS;
  protected readonly resultLabels = VERIFICATION_RESULT_LABELS;
  protected readonly sourceLabels = VERIFICATION_SOURCE_LABELS;
  protected readonly tones = VERIFICATION_RESULT_TONES;
  protected readonly validity = VERIFICATION_VALIDITY_DAYS;
  protected readonly settingsRoute = COMPANY_QUALIFICATION_SETTINGS_ROUTE;
  protected readonly managePermissions = [Permission.DEBTOR_QUALIFY_MANAGE];
  protected readonly reputation = reputationText;
  protected readonly historyOpen = signal(false);

  protected readonly allowed = computed(() => this.personType() === 'COMPANY' && this.auth.hasPermission(Permission.DEBTOR_QUALIFY_VIEW));
  protected readonly canManage = computed(() => this.auth.hasPermission(Permission.DEBTOR_QUALIFY_MANAGE));
  /** Aviso de "não habilitada" só para quem registraria (sem a permissão, nada a fazer). */
  protected readonly canQualify = computed(() => this.auth.hasPermission(Permission.DEBTOR_QUALIFY));

  private readonly resource = rxResource({
    // recarrega também quando o marcador de insolvência muda (o resumo lê o marcador)
    params: () => (this.allowed() ? { id: this.debtorId(), r: this.insolvency.revision() } : undefined),
    stream: ({ params }) => this.api.ofDebtor(params.id),
  });
  protected readonly view = computed(() => (this.resource.hasValue() ? this.resource.value() : null));
  protected readonly loading = computed(() => this.resource.isLoading() && !this.view());
  protected readonly failed = computed(() => !!this.resource.error() && !this.resource.isLoading());
  protected readonly reasons = computed(() => (this.view()?.summary.reasons ?? []).map((r) => QUALIFICATION_REASON_LABELS[r]).join(' · '));

  /** Recarrega mantendo o que está na tela (sem piscar o carregamento depois de registrar). */
  protected retry(): void {
    this.resource.reload();
  }

  protected record(kind?: VerificationKind): void {
    const company = this.company();
    this.dialog
      .open<CompanyVerificationDialog, CompanyVerificationDialogData, VerificationView>(CompanyVerificationDialog, {
        data: {
          debtorId: this.debtorId(),
          ...(kind ? { kind } : {}),
          ...(company ? { companyName: company.name, maskedDocument: company.maskedDocument } : {}),
        },
        size: 'lg',
      })
      .afterClosed()
      .subscribe((saved) => {
        if (saved) {
          this.notifications.success('Verificação registrada.');
          this.retry();
        }
      });
  }

  protected registerInsolvency(): void {
    this.insolvency.register(this.debtorId()).subscribe();
  }
}
