import { Clipboard } from '@angular/cdk/clipboard';
import { Component, DestroyRef, ElementRef, Injector, afterNextRender, computed, effect, inject, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Observable, finalize, switchMap } from 'rxjs';
import { toApiError, userMessage } from '../../../../core/http/problem';
import { NotificationService } from '../../../../core/notification/notification.service';
import { Icon } from '../../../../shared/components/icon/icon';
import { ConfirmService } from '../../../../shared/components/confirm-dialog/confirm.service';
import { DIALOG_DATA, DialogRef } from '../../../../shared/dialog/dialog-ref';
import { DIALOG_DIRECTIVES } from '../../../../shared/dialog/dialog.directives';
import { FORM_FIELD } from '../../../../shared/forms/field';
import { contrastWithWhite } from '../../../portal-admin/data/portal-admin.api';
import { CreditorPortalApi, CreditorPortalSiteView } from '../../data/creditor-portal.api';

export interface CreditorPortalSettingsData {
  creditorId: string;
  creditorName: string;
}

/** Mesmo formato do servidor (`BrandingRules.slug`). */
const SLUG = /^[a-z0-9]+(-[a-z0-9]+)*$/;
const COLOR = /^#[0-9A-F]{6}$/;
const LOGO_TYPES = ['image/png', 'image/jpeg', 'image/webp'];
const MAX_LOGO_BYTES = 256 * 1024;
const NEUTRAL_PRIMARY = '#1F4E79';
const NEUTRAL_ACCENT = '#0E7C66';

/** Mensagens dos recusados mais comuns (o resto usa o texto do servidor). */
const ERRORS: Record<string, string> = {
  'creditor_portal.site_unavailable': 'Endereço indisponível. Escolha outro.',
  'creditor_portal.site_required': 'Salve o endereço antes.',
  'creditor_portal.debtor_brand_unavailable': 'O portal do devedor deste credor não tem marca para copiar.',
  'creditor_portal.logo_dimensions': 'Logotipo grande demais: até 2048 × 2048 pixels.',
  'creditor_portal.logo_invalid': 'Arquivo de imagem inválido. Envie outro PNG, JPEG ou WebP.',
  'portal.logo_type_invalid': 'Logotipo em PNG, JPEG ou WebP.',
  'portal.logo_too_large': 'Logotipo até 256 KB.',
};

/**
 * "Configurações do portal" do credor (popup da seção Portal do credor, só com `CREDITOR_PORTAL_MANAGE`): o endereço
 * próprio `/credor/<assessoria>/<endereço>` e a marca do credor nele — cores e logotipo —, com a prévia da entrada e da
 * moldura. O contraste segue a regra do servidor (primária ≥ 4,5:1 e destaque ≥ 3:1 com o branco) e é avisado antes de
 * salvar. O endereço da assessoria continua valendo, com a marca neutra.
 * <p>
 * Confirmações: trocar o endereço já salvo (quem entra pelo antigo deixa de entrar), substituir a marca atual pela do
 * portal do devedor e fechar com alterações não salvas (aberto com `disableClose`: Esc e o "x" passam por aqui).
 */
@Component({
  selector: 'app-creditor-portal-settings',
  imports: [ReactiveFormsModule, Icon, ...DIALOG_DIRECTIVES, ...FORM_FIELD],
  host: { '(keydown.escape)': 'requestClose($event)' },
  template: `
    <div class="modal-header">
      <h2 appDialogTitle class="h5 mb-0">Configurações do portal</h2>
      <button type="button" class="btn-close" aria-label="Fechar" (click)="requestClose()"></button>
    </div>
    <div class="modal-body">
      @if (loading()) {
        <p class="app-muted" role="status">Carregando as configurações do portal…</p>
      } @else if (loadError()) {
        <div class="alert alert-danger d-flex align-items-center gap-2" role="alert">
          <app-icon name="exclamation-circle" /><span>Não foi possível carregar as configurações do portal.</span>
          <button class="btn btn-sm btn-outline-secondary ms-auto" type="button" (click)="load()">Tentar novamente</button>
        </div>
      } @else if (view(); as v) {
        <p class="app-muted">
          Endereço próprio de <strong>{{ data.creditorName }}</strong>, com as cores e o logotipo do credor na entrada, na
          ativação, na troca de senha, nos e-mails e no portal. O endereço da assessoria continua valendo, sem a marca.
        </p>
        @if (!v.portalEnabled) {
          <p class="alert alert-info d-flex gap-2" role="note">
            <app-icon name="info-circle" /><span>O portal está desativado: o endereço mostra a marca neutra até você liberar o portal.</span>
          </p>
        }
        <form [formGroup]="form" (ngSubmit)="save()" novalidate id="cps-form" class="app-form-grid">
          <app-field class="app-span-all" label="Endereço"
                     [error]="slugUnavailable() ? 'Endereço indisponível. Escolha outro.' : '3 a 60 letras minúsculas, números e hífens.'"
                     hint="Letras minúsculas, números e hífens. Ao trocar, ninguém entra mais pelo endereço antigo. O endereço revela o credor a quem o conhecer: evite nomes que o credor não queira expor.">
            <div class="input-group">
              <span class="input-group-text cps-prefix" aria-hidden="true"><bdi dir="ltr">{{ prefix() }}</bdi></span>
              <input appInput #slugInput formControlName="slug" maxlength="60" autocomplete="off" spellcheck="false" required />
            </div>
          </app-field>

          <div class="app-span-all form-check mt-2">
            <input class="form-check-input" type="checkbox" id="cps-colors" formControlName="useColors" />
            <label class="form-check-label" for="cps-colors">Usar cores próprias</label>
          </div>
          @if (form.controls.useColors.value) {
            <app-field label="Cor primária" [hint]="primaryHint()" error="Cor no formato #RRGGBB.">
              <div class="input-group">
                <input type="color" class="form-control form-control-color" [value]="colorOr(form.controls.primaryColor.value, neutralPrimary)"
                       (input)="pick('primaryColor', $event)" aria-label="Escolher a cor primária" />
                <input appInput formControlName="primaryColor" maxlength="7" autocomplete="off" spellcheck="false" (blur)="upper('primaryColor')" />
              </div>
            </app-field>
            <app-field label="Cor de destaque" [hint]="accentHint()" error="Cor no formato #RRGGBB.">
              <div class="input-group">
                <input type="color" class="form-control form-control-color" [value]="colorOr(form.controls.accentColor.value, neutralAccent)"
                       (input)="pick('accentColor', $event)" aria-label="Escolher a cor de destaque" />
                <input appInput formControlName="accentColor" maxlength="7" autocomplete="off" spellcheck="false" (blur)="upper('accentColor')" />
              </div>
            </app-field>
          }
        </form>

        @if (problems().length) {
          <div class="alert alert-warning mt-2" role="alert">
            @for (p of problems(); track p) {
              <div>{{ p }}</div>
            }
          </div>
        }

        <h3 class="h6 mt-3">Logotipo</h3>
        <div class="cps-logo">
          @if (logoPreview()) {
            <img [src]="logoPreview()" alt="Logotipo atual do credor" class="cps-logo__img" />
          } @else {
            <span class="app-muted">Sem logotipo (o portal mostra as iniciais).</span>
          }
          <input #logoFile type="file" accept="image/png,image/jpeg,image/webp" class="d-none" (change)="onLogo($event)" />
          <button class="btn btn-outline-primary" type="button" (click)="logoFile.click()" [disabled]="busy()">
            <app-icon name="upload" /> Enviar logotipo
          </button>
          @if (v.hasLogo) {
            <button class="btn btn-link" type="button" (click)="removeLogo()" [disabled]="busy()">Remover logotipo</button>
          }
        </div>
        @if (logoError(); as e) {
          <p class="alert alert-danger d-flex gap-2 mt-2 mb-0" role="alert"><app-icon name="exclamation-circle" /><span>{{ e }}</span></p>
        }
        <p class="form-text mt-1">PNG, JPEG ou WebP, até 256 KB e 2048 × 2048 pixels. Os dados ocultos da imagem são removidos.</p>
        @if (v.debtorBrandAvailable) {
          <button class="btn btn-outline-secondary" type="button" (click)="copyDebtorBrand()" [disabled]="busy()">
            <app-icon name="palette" /> Usar a marca do portal do devedor
          </button>
          <p class="form-text mt-1">Copia as cores e o logotipo do portal do devedor deste credor. Depois da cópia, mudar a marca de um portal não altera o outro.</p>
        }

        <!-- só a prévia: nada aqui é clicável; o portal de verdade abre em "Abrir o portal" -->
        <figure class="cps-preview mt-3" [style.--preview-primary]="previewPrimary()" [style.--preview-accent]="previewAccent()"
                data-testid="creditor-brand-preview">
          <div class="cps-preview__sample" aria-hidden="true">
            <div class="cps-preview__bar">
              @if (logoPreview()) {
                <img [src]="logoPreview()" alt="" class="cps-preview__logo" />
              } @else {
                <span class="cps-preview__monogram">{{ initials() }}</span>
              }
              <span class="cps-preview__name">{{ data.creditorName }}<small>Portal do credor</small></span>
            </div>
            <div class="cps-preview__card">
              <span class="cps-preview__title">Entrar</span>
              <span class="cps-preview__input"></span>
              <span class="cps-preview__input"></span>
              <span class="cps-preview__button">Continuar</span>
            </div>
          </div>
          <figcaption class="cps-preview__caption">
            <app-icon name="eye" /><span>Prévia da entrada e da moldura do portal (não clicável).</span>
          </figcaption>
        </figure>

        @if (v.address; as address) {
          <div class="cps-address">
            <span class="app-mono text-break">{{ address }}</span>
            <span class="cps-address__actions">
              <a class="btn btn-sm btn-outline-secondary" [href]="address" target="_blank" rel="noopener">
                <app-icon name="box-arrow-up-right" /> Abrir o portal<span class="visually-hidden"> (abre em nova aba)</span>
              </a>
              <button class="btn btn-sm btn-outline-secondary" type="button" (click)="copyAddress(address)">
                <app-icon [name]="copied() ? 'clipboard-check' : 'copy'" /> {{ copied() ? 'Copiado' : 'Copiar endereço' }}
              </button>
            </span>
          </div>
        }
        @if (error(); as e) {
          <p class="alert alert-danger d-flex gap-2 mt-3 mb-0" role="alert"><app-icon name="exclamation-circle" /><span>{{ e }}</span></p>
        }
      }
    </div>
    <div class="modal-footer">
      <button class="btn btn-link" type="button" (click)="requestClose()">Fechar</button>
      @if (view()) {
        <button class="btn btn-primary" type="submit" form="cps-form" [disabled]="busy()">Salvar</button>
      }
    </div>
  `,
  styles: `
    .cps-prefix {
      max-width: 55%;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
      direction: rtl;
    }
    .cps-logo {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 12px;
    }
    .cps-logo__img {
      max-height: 48px;
      max-width: 200px;
    }
    .cps-preview {
      margin-bottom: 0;
      padding: 12px;
      border: 1px dashed var(--bs-border-color);
      border-radius: var(--bs-border-radius);
    }
    .cps-preview__sample {
      display: grid;
      gap: 12px;
      cursor: default;
      user-select: none;
      background: var(--bs-tertiary-bg);
      border-radius: var(--bs-border-radius);
      overflow: hidden;
    }
    .cps-preview__bar {
      display: flex;
      align-items: center;
      gap: 10px;
      padding: 8px 12px;
      background: var(--bs-body-bg);
      border-bottom: 3px solid var(--preview-accent);
    }
    .cps-preview__logo {
      max-height: 32px;
      max-width: 120px;
    }
    .cps-preview__monogram {
      display: inline-grid;
      place-items: center;
      width: 32px;
      height: 32px;
      border-radius: 8px;
      background: var(--preview-primary);
      color: #fff;
      font-weight: 600;
    }
    .cps-preview__name {
      display: flex;
      flex-direction: column;
      font-weight: 600;
      small {
        font-weight: 400;
        color: var(--bs-secondary-color);
      }
    }
    .cps-preview__card {
      display: grid;
      gap: 8px;
      width: min(280px, 100% - 24px);
      margin: 0 auto 12px;
      padding: 12px;
      background: var(--bs-body-bg);
      border-radius: var(--bs-border-radius);
    }
    .cps-preview__title {
      font-weight: 600;
    }
    .cps-preview__input {
      height: 28px;
      border: 1px solid var(--bs-border-color);
      border-radius: var(--bs-border-radius-sm);
    }
    .cps-preview__button {
      padding: 6px 12px;
      border-radius: var(--bs-border-radius);
      background: var(--preview-primary);
      color: #fff;
      text-align: center;
      font-weight: 500;
    }
    .cps-preview__caption {
      display: flex;
      align-items: flex-start;
      gap: 6px;
      margin-top: 8px;
      font-size: var(--app-text-sm);
      color: var(--bs-secondary-color);
    }
    .cps-address {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 8px 12px;
      margin-top: 16px;
    }
    .cps-address__actions {
      display: flex;
      flex-wrap: wrap;
      gap: 8px;
    }
  `,
})
export class CreditorPortalSettings {
  protected readonly data = inject(DIALOG_DATA) as CreditorPortalSettingsData;
  private readonly api = inject(CreditorPortalApi);
  private readonly notifications = inject(NotificationService);
  private readonly clipboard = inject(Clipboard);
  private readonly confirm = inject(ConfirmService);
  private readonly dialogRef = inject(DialogRef);
  private readonly injector = inject(Injector);
  private readonly slugInput = viewChild<ElementRef<HTMLInputElement>>('slugInput');

  protected readonly neutralPrimary = NEUTRAL_PRIMARY;
  protected readonly neutralAccent = NEUTRAL_ACCENT;
  protected readonly loading = signal(true);
  protected readonly loadError = signal(false);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  /** Erro do envio do logotipo, mostrado logo abaixo do bloco do logotipo. */
  protected readonly logoError = signal<string | null>(null);
  /** O servidor recusou o endereço (em uso, aposentado ou reservado): o campo fica inválido com a mensagem genérica. */
  protected readonly slugUnavailable = signal(false);
  protected readonly copied = signal(false);
  protected readonly view = signal<CreditorPortalSiteView | null>(null);
  protected readonly logoPreview = signal<string | null>(null);
  /** Avisos de contraste do último "Salvar" (a mesma regra do servidor). */
  protected readonly problems = signal<string[]>([]);

  protected readonly form = inject(FormBuilder).nonNullable.group({
    slug: ['', [Validators.required, Validators.minLength(3), Validators.maxLength(60), Validators.pattern(SLUG)]],
    useColors: [false],
    primaryColor: [NEUTRAL_PRIMARY, [Validators.pattern(COLOR)]],
    accentColor: [NEUTRAL_ACCENT, [Validators.pattern(COLOR)]],
  });
  private readonly value = toSignal(this.form.valueChanges, { initialValue: this.form.getRawValue() });

  /** Começo do endereço (o que vem antes do campo): `<base>/credor/<assessoria>/`. */
  protected readonly prefix = computed(() => (this.view()?.neutralAddress ?? '').replace(/entrar$/, ''));
  protected readonly previewPrimary = computed(() => this.colorOr(this.value().useColors ? this.value().primaryColor : null, NEUTRAL_PRIMARY));
  protected readonly previewAccent = computed(() => this.colorOr(this.value().useColors ? this.value().accentColor : null, NEUTRAL_ACCENT));
  protected readonly primaryHint = computed(() => this.contrastHint(this.value().primaryColor, this.minPrimary(), 'com texto branco'));
  protected readonly accentHint = computed(() => this.contrastHint(this.value().accentColor, this.minAccent(), 'sobre o fundo branco'));
  protected readonly initials = computed(() =>
    this.data.creditorName.split(/\s+/).filter(Boolean).slice(0, 2).map((w) => w[0]?.toUpperCase()).join(''),
  );
  private readonly minPrimary = computed(() => this.view()?.minPrimaryContrast ?? 4.5);
  private readonly minAccent = computed(() => this.view()?.minAccentContrast ?? 3);

  constructor() {
    this.load();
    this.form.controls.slug.valueChanges.pipe(takeUntilDestroyed()).subscribe(() => this.slugUnavailable.set(false));
    // prévia do logotipo atual: relida quando o arquivo muda (o endereço local é liberado ao trocar e ao fechar)
    effect(() => {
      const v = this.view();
      this.loadLogo(v?.hasLogo ? v.logoSha256 : null);
    });
    inject(DestroyRef).onDestroy(() => this.revokePreview());
  }

  protected load(): void {
    this.loading.set(true);
    this.loadError.set(false);
    this.api
      .site(this.data.creditorId)
      .pipe(finalize(() => this.loading.set(false)))
      .subscribe({
        next: (v) => this.apply(v),
        error: () => this.loadError.set(true),
      });
  }

  protected save(): void {
    if (!this.ready()) {
      return;
    }
    const saved = this.view()?.slug;
    const slug = this.request().slug;
    const send = () => this.run(this.api.saveSite(this.data.creditorId, this.request()), 'Configurações do portal salvas.', 'apply');
    if (saved && saved !== slug) {
      this.confirm
        .confirm({
          title: 'Trocar o endereço do credor?',
          message: 'Quem entra pelo endereço antigo não consegue mais entrar por ele. Envie o novo endereço às pessoas do credor. '
            + 'Os convites já enviados continuam valendo.',
          confirmLabel: 'Trocar endereço',
          details: [{ label: 'Endereço antigo', value: saved }, { label: 'Endereço novo', value: slug }],
        })
        .subscribe(() => send());
      return;
    }
    send();
  }

  /** Fechar (x, "Fechar" ou Esc): com alterações não salvas, confirma antes de descartar. */
  protected requestClose(event?: Event): void {
    event?.stopPropagation();
    if (!this.form.dirty) {
      this.dialogRef.close();
      return;
    }
    this.confirm
      .confirm({
        title: 'Descartar as alterações?',
        message: 'As cores e o endereço editados não foram salvos.',
        confirmLabel: 'Descartar',
        destructive: true,
      })
      .subscribe(() => this.dialogRef.close());
  }

  protected onLogo(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = '';
    if (!file) {
      return;
    }
    this.logoError.set(null);
    if (!LOGO_TYPES.includes(file.type)) {
      this.logoError.set(ERRORS['portal.logo_type_invalid']!);
      return;
    }
    if (file.size > MAX_LOGO_BYTES) {
      this.logoError.set(ERRORS['portal.logo_too_large']!);
      return;
    }
    // as ações do logotipo não reiniciam o formulário: cores e endereço editados e não salvos continuam na tela
    this.afterSite(() => this.api.uploadSiteLogo(this.data.creditorId, file), 'Logotipo atualizado.', 'view', true);
  }

  protected removeLogo(): void {
    this.run(this.api.removeSiteLogo(this.data.creditorId), 'Logotipo removido.', 'view', true);
  }

  protected copyDebtorBrand(): void {
    const v = this.view();
    const copy = () => this.afterSite(() => this.api.copyDebtorBrand(this.data.creditorId), 'Marca do portal do devedor copiada.', 'apply');
    if (v && (v.hasLogo || v.primaryColor)) {
      this.confirm
        .confirm({
          title: 'Substituir a marca do portal do credor?',
          message: 'As cores e o logotipo atuais dão lugar aos do portal do devedor. O logotipo atual é apagado.',
          confirmLabel: 'Substituir marca',
        })
        .subscribe(() => copy());
      return;
    }
    copy();
  }

  protected copyAddress(address: string): void {
    this.copied.set(this.clipboard.copy(address));
  }

  protected pick(control: 'primaryColor' | 'accentColor', event: Event): void {
    this.form.controls[control].setValue((event.target as HTMLInputElement).value.toUpperCase());
    this.form.controls[control].markAsTouched();
  }

  protected upper(control: 'primaryColor' | 'accentColor'): void {
    const c = this.form.controls[control];
    const v = c.value.trim().toUpperCase();
    if (v !== c.value) {
      c.setValue(v);
    }
  }

  protected colorOr(value: string | null | undefined, fallback: string): string {
    return value && COLOR.test(value.toUpperCase()) ? value.toUpperCase() : fallback;
  }

  // ------------------------------------------------------------------

  /** Sem endereço salvo, logotipo e cópia da marca do devedor salvam antes o endereço e as cores. */
  private afterSite(action: () => Observable<CreditorPortalSiteView>, message: string, mode: 'apply' | 'view', logo = false): void {
    if (this.view()?.configured) {
      this.run(action(), message, mode, logo);
      return;
    }
    if (!this.ready()) {
      return;
    }
    // o endereço e as cores acabaram de ser salvos com o que está na tela: o formulário fica sem alterações
    this.run(this.api.saveSite(this.data.creditorId, this.request()).pipe(switchMap(() => action())), message, 'apply', logo);
  }

  /** Formulário válido e contraste suficiente (a mesma regra do servidor, avisada antes de enviar). */
  private ready(): boolean {
    this.upper('primaryColor');
    this.upper('accentColor');
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      this.problems.set([]);
      return false;
    }
    const v = this.form.getRawValue();
    const problems: string[] = [];
    if (v.useColors) {
      const primary = contrastWithWhite(v.primaryColor);
      const accent = contrastWithWhite(v.accentColor);
      if (primary === null || primary < this.minPrimary()) {
        problems.push(`A cor primária precisa de contraste de pelo menos ${format(this.minPrimary())}:1 com texto branco.`);
      }
      if (accent === null || accent < this.minAccent()) {
        problems.push(`A cor de destaque precisa de contraste de pelo menos ${format(this.minAccent())}:1 com o fundo branco.`);
      }
    }
    this.problems.set(problems);
    return problems.length === 0;
  }

  private request() {
    const v = this.form.getRawValue();
    return {
      slug: v.slug.trim(),
      primaryColor: v.useColors ? v.primaryColor : null,
      accentColor: v.useColors ? v.accentColor : null,
    };
  }

  /**
   * `apply`: o formulário passa a refletir o que foi salvo (Salvar, cópia da marca do devedor); `view`: só a situação
   * (logotipo), sem desfazer o que a pessoa editou e ainda não salvou.
   */
  private run(request: Observable<CreditorPortalSiteView>, message: string, mode: 'apply' | 'view', logo = false): void {
    this.error.set(null);
    this.logoError.set(null);
    this.busy.set(true);
    request.pipe(finalize(() => this.busy.set(false))).subscribe({
      next: (v) => {
        if (mode === 'apply') {
          this.apply(v);
        } else {
          this.view.set(v);
        }
        this.notifications.success(message);
      },
      error: (err: unknown) => {
        const e = toApiError(err);
        if (e.code === 'creditor_portal.site_unavailable') {
          this.slugUnavailable.set(true);
          this.form.controls.slug.setErrors({ unavailable: true });
          this.form.controls.slug.markAsTouched();
          afterNextRender(() => this.slugInput()?.nativeElement.focus(), { injector: this.injector });
          return;
        }
        const text = e.status === 413 ? ERRORS['portal.logo_too_large']! : (e.code && ERRORS[e.code]) || userMessage(e);
        (logo ? this.logoError : this.error).set(text);
      },
    });
  }

  private apply(v: CreditorPortalSiteView): void {
    this.view.set(v);
    const colors = !!v.primaryColor && !!v.accentColor;
    this.form.reset({
      slug: v.slug ?? v.suggestedSlug,
      useColors: colors,
      primaryColor: v.primaryColor ?? NEUTRAL_PRIMARY,
      accentColor: v.accentColor ?? NEUTRAL_ACCENT,
    });
    this.problems.set([]);
  }

  private contrastHint(color: string | undefined, min: number, against: string): string {
    const ratio = contrastWithWhite((color ?? '').toUpperCase());
    if (ratio === null) {
      return `Cor no formato #RRGGBB, legível ${against}.`;
    }
    return ratio >= min
      ? `Legível ${against} (contraste ${format(ratio)}:1).`
      : `Pouco legível ${against}: escolha uma cor mais escura.`;
  }

  private loadedSha: string | null = null;

  private loadLogo(sha: string | null): void {
    if (sha === this.loadedSha) {
      return;
    }
    this.loadedSha = sha;
    this.revokePreview();
    if (!sha) {
      return;
    }
    this.api.siteLogo(this.data.creditorId).subscribe({
      next: (blob) => this.logoPreview.set(URL.createObjectURL(blob)),
      error: () => undefined,
    });
  }

  private revokePreview(): void {
    const url = this.logoPreview();
    if (url) {
      URL.revokeObjectURL(url);
      this.logoPreview.set(null);
    }
  }
}

function format(n: number): string {
  return n.toLocaleString('pt-BR', { maximumFractionDigits: 2 });
}
