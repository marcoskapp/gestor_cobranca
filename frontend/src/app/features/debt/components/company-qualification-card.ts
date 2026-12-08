import { Component, computed, inject, input, signal } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';
import { finalize } from 'rxjs';
import { toApiError, userMessage } from '../../../core/http/problem';
import { AuthService } from '../../../core/auth/auth.service';
import { Permission } from '../../../core/auth/permission';
import { NotificationService } from '../../../core/notification/notification.service';
import { ConfigLink } from '../../../shared/components/config-link/config-link';
import { Icon } from '../../../shared/components/icon/icon';
import { Skeleton } from '../../../shared/components/skeleton/skeleton';
import { DialogService } from '../../../shared/dialog/dialog.service';
import { AppDatePipe } from '../../../shared/pipes/date-time.pipe';
import {
  COMPANY_QUALIFICATION_ERROR_LABELS,
  CompanyQualificationApi,
  LEGAL_NATURE_LABELS,
  RegistryAlertView,
  alertGuidance,
  alertSituationLabel,
  SPECIAL_STATUS_LABELS,
  cnaeText,
  legalNatureText,
  monthLabel,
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
import { RegistryAlertDismissDialog, RegistryAlertDismissDialogData } from './registry-alert-dismiss-dialog';

/** Tela de configuração da base legal (Compliance). */
export const COMPANY_QUALIFICATION_SETTINGS_ROUTE = '/compliance/verificacao-de-empresas';

/**
 * Bloco "Situação da empresa" da ficha do devedor PJ (qualificação, docs/negocio/qualificacao-devedor-pj.md §4):
 * resumo por regra fixa com o motivo, as cinco verificações (resultado, fonte e data), o histórico recolhível, o
 * registro de uma verificação nova (geral ou por linha, com o tipo já escolhido) e a consulta à base da Receita (F2.2:
 * situação, situação especial, natureza, abertura e CNAE; MEI só com situação e natureza). Só para empresa e só com `DEBTOR_QUALIFY_VIEW` — sem a permissão, nada é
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
  // o próprio elemento é o cartão (como em `app-related-records`): assim o bloco seguinte recebe o espaço da regra
  // global `.app-card + …`. Sem conteúdo fica um bloco vazio (nunca `display: none`): a margem que ele recebe do cartão
  // anterior atravessa o bloco vazio, e o bloco seguinte continua separado (o `+` não pula elemento oculto)
  host: {
    // vazio, sem âncora do tour (o passo é pulado, como quando o cartão não existia)
    '[attr.data-tour]': "shown() ? 'debtor-company-qualification' : null",
    '[class.app-card]': 'shown()',
    '[attr.role]': "shown() ? 'region' : null",
    '[attr.aria-labelledby]': "shown() ? 'cq-title' : null",
  },
  template: `
    @if (shown()) {
        <div class="cq-head">
          <h2 class="app-card__title mb-0" id="cq-title">Situação da empresa</h2>
          <div class="cq-actions">
            @if (view()?.registryCheck && view()?.registryMonth && canQualify()) {
              <span class="app-muted small">Consultada na base da Receita de {{ month(view()!.registryMonth!) }}</span>
            }
            @if (view()?.canCheckRegistry) {
              <button
                class="btn btn-sm btn-outline-primary d-inline-flex align-items-center gap-1"
                type="button"
                [disabled]="checking()"
                [attr.aria-busy]="checking()"
                (click)="checkRegistry()"
              >
                <app-icon name="search" /> {{ checking() ? 'Consultando…' : 'Consultar a Receita' }}
              </button>
            }
            @if (view()?.canRecord) {
              <button class="btn btn-sm btn-outline-primary d-inline-flex align-items-center gap-1" type="button" (click)="record()">
                <app-icon name="plus-lg" /> Registrar verificação
              </button>
            }
          </div>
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

          @for (a of v.alerts; track a.id) {
            <div class="alert d-flex gap-2 align-items-start cq-alert" [class.alert-warning]="!a.branchOnly" [class.alert-light]="a.branchOnly" role="note">
              <app-icon [name]="a.branchOnly ? 'info-circle' : 'exclamation-triangle'" />
              <div class="flex-grow-1">
                <strong>{{ alertLabel(a) }}</strong><span class="app-muted"> (base de {{ month(a.referenceMonth) }})</span>
                <div>{{ guidance(a, { dismiss: v.canDismissAlerts, register: v.canRegisterInsolvency && insolvencyShortcut() }) }}</div>
                <div class="cq-alert-actions">
                  @if (a.kind === 'INSOLVENCY' && v.canRegisterInsolvency && insolvencyShortcut()) {
                    <button class="btn btn-sm btn-outline-primary" type="button" (click)="registerInsolvency()">Registrar o processo</button>
                  }
                  @if (v.canDismissAlerts) {
                    <button class="btn btn-sm btn-outline-secondary" type="button" (click)="dismiss(a)">Dispensar com motivo</button>
                  }
                </div>
              </div>
            </div>
          }

          @if (v.summary.naturalPerson) {
            <p class="cq-note app-muted">
              @if (v.registryCheck?.registry?.legalNature === null) {
                Natureza jurídica não identificada na Receita: tratada como empresário individual. Só a situação cadastral é considerada.
              } @else {
                Empresário individual ou MEI, segundo a Receita: só a situação cadastral é considerada.
              }
            </p>
          }

          @if (v.summary.divergent && v.registryCheck; as rc) {
            @let manual = manualRegistration();
            <p class="cq-note" role="note">
              <app-icon name="exclamation-triangle" /> A Receita (base de {{ month(rc.registry!.referenceMonth) }}) indica
              <strong>{{ resultLabels[rc.result] }}</strong>@if (manual) {; o registro manual de {{ manual.verifiedOn | appDate: 'date' }} diz <strong>{{ resultLabels[manual.result] }}</strong>}.
              As duas contam no resumo.
              @if (v.canRecord) {
                Se o registro manual estiver desatualizado,
                <button class="btn btn-link btn-sm p-0 align-baseline" type="button" (click)="record('REGISTRATION_STATUS')">registre a situação de novo</button>.
              }
            </p>
          }

          @if (v.enabled && !v.registryMonth && canQualify()) {
            <p class="cq-note app-muted">A base da Receita ainda não está disponível; a consulta aparece quando ela for carregada.</p>
          }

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
                    <span class="app-muted">{{ sourceText(l) }}</span>
                    @if (l.registry; as rg) {
                      @if (rg.specialStatus) {
                        <span class="app-status app-status--warning">{{ specialLabels[rg.specialStatus] }}</span>
                      }
                      @if (details(l); as d) {
                        <span class="app-muted">{{ d }}</span>
                      }
                    }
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
                    <span class="app-muted"> · {{ sourceText(h) }} · registrada em {{ h.recordedAt | appDate }}</span>
                    @if (h.registry?.discarded) {
                      <span class="app-status app-status--neutral" title="A Receita voltou a usar a base do mês anterior; esta consulta não entra no resumo.">Desconsiderada (a Receita voltou ao mês anterior)</span>
                    }
                    @if (h.note) {
                      <div class="cq-text">{{ h.note }}</div>
                    }
                  </li>
                }
              </ol>
            }
          }
        }
    }
  `,
  styles: `
    :host {
      display: block;
    }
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
    .cq-actions { display: flex; flex-wrap: wrap; gap: 8px; }
    .cq-alert { font-size: var(--app-text-sm); }
    .cq-alert-actions { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 8px; }
    .cq-alert-actions:empty { display: none; }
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
  protected readonly checking = signal(false);
  protected readonly specialLabels = SPECIAL_STATUS_LABELS;
  protected readonly month = monthLabel;
  protected readonly alertLabel = alertSituationLabel;
  protected readonly guidance = alertGuidance;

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
  protected readonly shown = computed(() => this.allowed() && (this.loading() || this.failed() || !!this.view()?.company));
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

  private readonly datePipe = new AppDatePipe();

  /** Fonte e data como a pessoa entende: a consulta à Receita diz o mês da base, não a data técnica. */
  protected sourceText(v: VerificationView): string {
    if (v.registry) {
      return `Base da Receita de ${monthLabel(v.registry.referenceMonth)}`;
    }
    return `${this.sourceLabels[v.source]} · ${this.datePipe.transform(v.verifiedOn, 'date')}`;
  }

  /** A situação manual que vale (na divergência, é ela que está na linha da situação cadastral). */
  protected manualRegistration(): VerificationView | null {
    const latest = this.view()?.checks.find((c) => c.kind === 'REGISTRATION_STATUS')?.latest ?? null;
    return latest && latest.origin === 'MANUAL' ? latest : null;
  }

  /** Abertura, CNAE e natureza da Receita (pessoa natural: só a natureza). */
  protected details(v: VerificationView): string | null {
    const r = v.registry;
    if (!r) {
      return null;
    }
    const parts: string[] = [];
    if (r.openedOn) {
      parts.push(`aberta em ${this.datePipe.transform(r.openedOn, 'date')}`);
    }
    const cnae = cnaeText(r.mainCnae);
    if (cnae) {
      parts.push(`atividade principal (CNAE ${cnae})`);
    }
    if (r.legalNature !== null) {
      parts.push(LEGAL_NATURE_LABELS[r.legalNature] ?? `natureza jurídica ${legalNatureText(r.legalNature)}`);
    }
    return parts.length ? parts.join(' · ') : null;
  }

  protected checkRegistry(): void {
    this.checking.set(true);
    this.api
      .checkRegistry(this.debtorId())
      .pipe(finalize(() => this.checking.set(false)))
      .subscribe({
        next: (r) => {
          const month = monthLabel(r.referenceMonth);
          if (r.outcome === 'NOT_FOUND') {
            this.notifications.info(`CNPJ não encontrado na base da Receita de ${month}. Nada foi registrado.`);
          } else if (r.outcome === 'ALREADY_VERIFIED') {
            this.notifications.info(`Já consultado na base da Receita de ${month}.`);
          } else {
            const v = r.verification;
            const special = v?.registry?.specialStatus ? ` · ${SPECIAL_STATUS_LABELS[v.registry.specialStatus]}` : '';
            this.notifications.success(v ? `Receita (base de ${month}): ${this.resultLabels[v.result]}${special}.` : `Situação consultada na base da Receita de ${month}.`);
          }
          this.retry();
        },
        error: (err: unknown) => {
          const e = toApiError(err);
          this.notifications.error((e.code && COMPANY_QUALIFICATION_ERROR_LABELS[e.code]) || userMessage(e));
        },
      });
  }

  protected dismiss(alert: RegistryAlertView): void {
    this.dialog
      .open<RegistryAlertDismissDialog, RegistryAlertDismissDialogData, RegistryAlertView>(RegistryAlertDismissDialog, { data: { alert } })
      .afterClosed()
      .subscribe((saved) => {
        if (saved) {
          this.notifications.success('Alerta dispensado.');
          this.retry();
        }
      });
  }

  protected registerInsolvency(): void {
    this.insolvency.register(this.debtorId()).subscribe();
  }
}
