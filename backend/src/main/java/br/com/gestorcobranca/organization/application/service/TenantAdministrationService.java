package br.com.gestorcobranca.organization.application.service;

import br.com.gestorcobranca.organization.application.port.in.TenantAdministration;
import br.com.gestorcobranca.organization.application.port.in.TenantView;
import br.com.gestorcobranca.organization.application.port.spi.TenantUsage;
import br.com.gestorcobranca.organization.domain.model.Tenant;
import br.com.gestorcobranca.organization.domain.repository.TenantRepository;
import br.com.gestorcobranca.shared.audit.AuditEntry;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import br.com.gestorcobranca.shared.domain.ConflictException;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.domain.Ids;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.events.organization.TenantRegistrationCorrected;
import br.com.gestorcobranca.shared.logging.access.AccessEvent;
import br.com.gestorcobranca.shared.logging.access.AccessEventType;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.security.ScopeAccessDeniedException;
import br.com.gestorcobranca.shared.tenancy.TenantSwitch;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@Transactional
class TenantAdministrationService implements TenantAdministration {

    private static final Logger LOG = LoggerFactory.getLogger(TenantAdministrationService.class);
    /** Processo do ator de sistema que grava, na trilha da assessoria, o que a plataforma fez nela. */
    static final String PLATFORM_PROCESS = "organization.platform_tenant_admin";
    private static final String SLUG_CONSTRAINT = "uk_tenant_slug";
    private static final String CNPJ_CONSTRAINT = "uk_tenant_cnpj";

    private final TenantRepository tenants;
    private final CurrentActor currentActor;
    private final AccessScope accessScope;
    private final AuditTrail auditTrail;
    private final TenantSwitch tenantSwitch;
    private final TenantUsage tenantUsage;
    private final AccessLogger accessLogger;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    TenantAdministrationService(TenantRepository tenants, CurrentActor currentActor, AccessScope accessScope,
                                AuditTrail auditTrail, TenantSwitch tenantSwitch, TenantUsage tenantUsage,
                                AccessLogger accessLogger, ApplicationEventPublisher events, Clock clock) {
        this.tenants = tenants;
        this.currentActor = currentActor;
        this.accessScope = accessScope;
        this.auditTrail = auditTrail;
        this.tenantSwitch = tenantSwitch;
        this.tenantUsage = tenantUsage;
        this.accessLogger = accessLogger;
        this.events = events;
        this.clock = clock;
    }

    @Override
    public TenantView createTenant(CreateTenantCommand command) {
        accessScope.requirePermission(Permission.TENANT_MANAGE);
        String slug = Tenant.normalizeSlug(command.slug());
        if (slug != null && tenants.existsBySlug(slug)) {
            throw slugTaken();
        }
        Tenant candidate = new Tenant(slug, command.legalName(), command.tradeName(), command.cnpj(), false);
        if (tenants.existsByCnpj(candidate.getCnpj())) {
            throw cnpjTaken();
        }
        Tenant tenant = persist(candidate);
        auditTrail.record(AuditEntry.of("tenant.created", "tenant", tenant.getId())
                .created("slug", tenant.getSlug())
                .created("legalName", tenant.getLegalName())
                .created("cnpj", tenant.getCnpj()));
        return view(tenant);
    }

    @Override
    public PlatformTenant ensurePlatformTenant(String cnpj) {
        Optional<Tenant> existing = tenants.findPlatform();
        if (existing.isPresent()) {
            return new PlatformTenant(view(existing.get()), false);
        }
        Tenant platform = tenants.save(new Tenant("plataforma", "Plataforma Gestor de Cobrança", "Plataforma", cnpj, true));
        return new PlatformTenant(view(platform), true);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<TenantView> findBySlug(String slug) {
        if (slug == null || slug.isBlank()) {
            return Optional.empty();
        }
        return tenants.findBySlug(slug.trim().toLowerCase()).map(TenantAdministrationService::view);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<TenantView> findById(UUID tenantId) {
        return tenants.findById(tenantId).map(TenantAdministrationService::view);
    }

    @Override
    @Transactional(readOnly = true)
    public TenantView currentTenant() {
        return view(loadCurrent());
    }

    @Override
    public TenantView updateCurrentTenant(UpdateTenantSettingsCommand command) {
        UUID tenantId = currentActor.tenantId();
        Tenant tenant = tenants.findByIdForUpdate(tenantId)
                .orElseThrow(() -> ResourceNotFoundException.of("tenant", tenantId));
        requireVersion(tenant, command.expectedVersion());
        AuditEntry audit = AuditEntry.of("tenant.settings_updated", "tenant", tenant.getId())
                .change("legalName", tenant.getLegalName(), command.legalName())
                .change("tradeName", tenant.getTradeName(), command.tradeName())
                .change("contactWindowStart", tenant.getContactWindowStart(), command.contactWindowStart())
                .change("contactWindowEnd", tenant.getContactWindowEnd(), command.contactWindowEnd())
                .change("contactOnSaturday", tenant.isContactOnSaturday(), command.contactOnSaturday())
                .change("contactOnSunday", tenant.isContactOnSunday(), command.contactOnSunday());
        tenant.rename(command.legalName(), command.tradeName());
        tenant.defineContactWindow(command.contactWindowStart(), command.contactWindowEnd(),
                command.contactOnSaturday(), command.contactOnSunday());
        tenants.save(tenant);
        auditTrail.record(audit);
        return view(tenant);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TenantView> listTenants() {
        accessScope.requirePermission(Permission.TENANT_MANAGE);
        return tenants.findAll().stream().map(TenantAdministrationService::view).toList();
    }

    @Override
    public TenantView changeTenantStatus(UUID tenantId, boolean active, String reason) {
        Actor actor = requirePlatformActor();
        Tenant tenant = tenants.findByIdForUpdate(tenantId)
                .orElseThrow(() -> ResourceNotFoundException.of("tenant", tenantId));
        String previous = tenant.getStatus().name();
        if (active) {
            tenant.reactivate();
        } else {
            tenant.suspend();
        }
        tenants.save(tenant);
        String next = tenant.getStatus().name();
        // trilha da plataforma: quem, em qual assessoria e por quê
        auditTrail.record(AuditEntry.of("tenant.status_changed", "tenant", tenant.getId())
                .change("status", previous, next)
                .reason(reason)
                .meta("targetTenantId", tenantId));
        // trilha da assessoria: a suspensão ou reativação pela plataforma fica visível para os auditores dela
        if (!tenant.isPlatform() && !previous.equals(next)) {
            tenantSwitch.callAsSystemOf(tenantId, PLATFORM_PROCESS, () -> {
                auditTrail.record(AuditEntry.of("tenant.status_changed_by_platform", "tenant", tenantId)
                        .change("status", previous, next)
                        .reason(reason)
                        .meta("requestedByPlatformUserId", actor.id()));
                return null;
            });
        }
        return view(tenant);
    }

    @Override
    @Transactional(readOnly = true)
    public TenantRegistration registration(UUID tenantId) {
        Actor actor = requirePlatformActor();
        Tenant tenant = target(tenants.findById(tenantId), tenantId);
        boolean slugEditable = !tenantSwitch.callAsSystemOf(tenantId, PLATFORM_PROCESS, () -> tenantUsage.inUse(tenantId));
        accessLogger.log(AccessEvent.of(AccessEventType.PLATFORM_TENANT_DATA_VIEWED, actor, Map.of(
                "resource", "tenant_registration", "targetTenantId", tenantId.toString())));
        return new TenantRegistration(view(tenant), slugEditable);
    }

    @Override
    public TenantView correctRegistration(UUID tenantId, CorrectRegistrationCommand command) {
        Actor actor = requirePlatformActor();
        Guard.require(command.reason() != null && !command.reason().isBlank(), "tenant.reason_required",
                "Informe o motivo da correção");
        Guard.require(command.reason().strip().length() <= 500, "tenant.reason_too_long",
                "O motivo deve ter até 500 caracteres");
        String reason = command.reason().strip();
        Tenant tenant = target(tenants.findByIdForUpdate(tenantId), tenantId);
        requireVersion(tenant, command.expectedVersion());

        String slug = Tenant.normalizeSlug(command.slug());
        String cnpj = Tenant.normalizeCnpj(command.cnpj());
        AuditEntry change = AuditEntry.of("tenant.registration_corrected", "tenant", tenantId)
                .change("slug", tenant.getSlug(), slug)
                .change("legalName", tenant.getLegalName(), command.legalName() == null ? null
                        : command.legalName().trim())
                .change("tradeName", tenant.getTradeName(), command.tradeName() == null ? null
                        : command.tradeName().trim())
                .change("cnpj", tenant.getCnpj(), cnpj);
        List<String> fields = changedFields(change);
        if (fields.isEmpty()) {
            return view(tenant);
        }
        if (fields.contains(TenantRegistrationCorrected.SLUG)) {
            // trocar o identificador depois do primeiro uso quebraria o acesso e os links já enviados (decisão 1800)
            if (tenantSwitch.callAsSystemOf(tenantId, PLATFORM_PROCESS, () -> tenantUsage.inUse(tenantId))) {
                throw new ConflictException("tenant.slug_in_use", "O identificador só pode ser trocado antes do "
                        + "primeiro uso da assessoria: alguém já entrou ou o portal do credor já foi configurado");
            }
            if (tenants.existsBySlug(slug)) {
                throw slugTaken();
            }
            tenant.changeSlug(slug);
        }
        if (fields.contains(TenantRegistrationCorrected.CNPJ) && tenants.existsByCnpj(cnpj)) {
            throw cnpjTaken();
        }
        tenant.correctRegistration(command.legalName(), command.tradeName(), cnpj);
        persist(tenant);

        // trilha da plataforma: quem corrigiu, em qual assessoria e por quê
        auditTrail.record(copy(change, "tenant.registration_corrected").reason(reason).meta("targetTenantId", tenantId));
        // trilha da assessoria: a correção pela plataforma fica visível para os auditores dela
        tenantSwitch.callAsSystemOf(tenantId, PLATFORM_PROCESS, () -> {
            auditTrail.record(copy(change, "tenant.registration_corrected_by_platform").reason(reason)
                    .meta("requestedByPlatformUserId", actor.id()));
            return null;
        });
        events.publishEvent(new TenantRegistrationCorrected(Ids.newId(), tenantId, Instant.now(clock), fields,
                fields.contains(TenantRegistrationCorrected.SLUG) ? tenant.getSlug() : null));
        LOG.atInfo().addKeyValue("targetTenantId", tenantId).addKeyValue("fields", String.join(",", fields))
                .log("Cadastro da assessoria corrigido pela plataforma");
        return view(tenant);
    }

    /** Campos alterados, na ordem do formulário. */
    private static List<String> changedFields(AuditEntry change) {
        List<String> fields = new ArrayList<>();
        Map<String, Object> after = change.after();
        if (after.containsKey("legalName")) {
            fields.add(TenantRegistrationCorrected.LEGAL_NAME);
        }
        if (after.containsKey("tradeName")) {
            fields.add(TenantRegistrationCorrected.TRADE_NAME);
        }
        if (after.containsKey("cnpj")) {
            fields.add(TenantRegistrationCorrected.CNPJ);
        }
        if (after.containsKey("slug")) {
            fields.add(TenantRegistrationCorrected.SLUG);
        }
        return fields;
    }

    private static AuditEntry copy(AuditEntry change, String action) {
        AuditEntry entry = AuditEntry.of(action, change.entityType(), change.entityId());
        change.after().forEach((field, value) -> entry.change(field, change.before().get(field), value));
        return entry;
    }

    /**
     * Operação da plataforma: permissão {@code TENANT_MANAGE} <strong>e</strong> ator do tenant da plataforma (defesa em
     * profundidade: a permissão só existe no perfil da plataforma; fora dele → 403 e {@code ACCESS_DENIED
     * reason=platform_tenant_required}).
     */
    private Actor requirePlatformActor() {
        accessScope.requirePermission(Permission.TENANT_MANAGE);
        Actor actor = currentActor.get();
        boolean platform = tenants.findById(actor.tenantId()).map(Tenant::isPlatform).orElse(false);
        if (!platform) {
            accessLogger.log(AccessEvent.of(AccessEventType.ACCESS_DENIED, actor, Map.of(
                    "permission", Permission.TENANT_MANAGE.name(), "reason", "platform_tenant_required")));
            throw new ScopeAccessDeniedException();
        }
        return actor;
    }

    /** Assessoria alvo: existente e diferente da plataforma (404 nos dois casos). */
    private static Tenant target(Optional<Tenant> found, UUID tenantId) {
        return found.filter(t -> !t.isPlatform()).orElseThrow(() -> ResourceNotFoundException.of("tenant", tenantId));
    }

    private static void requireVersion(Tenant tenant, long expectedVersion) {
        long current = tenant.getVersion() == null ? 0 : tenant.getVersion();
        if (current != expectedVersion) {
            throw new ConflictException("tenant.stale", "O cadastro da assessoria foi alterado por outra pessoa. "
                    + "Recarregue para ver a versão atual e refaça a alteração.");
        }
    }

    /**
     * Grava e traduz a corrida nos índices únicos (a conferência prévia não trava as outras assessorias) para o mesmo 409
     * da conferência, sem que o CNPJ chegue ao log técnico do tratamento genérico de violação de integridade.
     */
    private Tenant persist(Tenant tenant) {
        try {
            return tenants.saveAndFlush(tenant);
        } catch (DataIntegrityViolationException e) {
            String detail = String.valueOf(e.getMostSpecificCause().getMessage());
            if (detail.contains(CNPJ_CONSTRAINT)) {
                throw cnpjTaken();
            }
            if (detail.contains(SLUG_CONSTRAINT)) {
                throw slugTaken();
            }
            throw e;
        }
    }

    private static ConflictException slugTaken() {
        return new ConflictException("tenant.slug_taken", "Identificador de assessoria já utilizado");
    }

    private static ConflictException cnpjTaken() {
        return new ConflictException("tenant.cnpj_taken", "Já existe uma assessoria com este CNPJ");
    }

    private Tenant loadCurrent() {
        UUID tenantId = currentActor.tenantId();
        return tenants.findById(tenantId).orElseThrow(() -> ResourceNotFoundException.of("tenant", tenantId));
    }

    static TenantView view(Tenant t) {
        return new TenantView(t.getId(), t.getSlug(), t.getLegalName(), t.getTradeName(), t.getCnpj(), t.getStatus().name(),
                t.isPlatform(), t.getContactWindowStart(), t.getContactWindowEnd(), t.isContactOnSaturday(),
                t.isContactOnSunday(), t.getVersion() == null ? 0 : t.getVersion());
    }
}
