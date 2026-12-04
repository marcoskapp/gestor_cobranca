package br.com.gestorcobranca.organization.domain.model;

import br.com.gestorcobranca.shared.domain.BaseEntity;
import br.com.gestorcobranca.shared.domain.Guard;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import br.com.gestorcobranca.shared.domain.Document;

import java.time.LocalTime;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Assessoria de cobrança contratante da plataforma. É a raiz do isolamento multi-tenant: todos
 * os dados operacionais referenciam um tenant. A própria tabela não tem RLS, pois precisa ser
 * consultada antes da autenticação (resolução do tenant no login); o acesso é controlado pelos
 * casos de uso.
 */
@Entity
@Table(name = "tenant", schema = "organization")
public class Tenant extends BaseEntity {

    private static final Pattern SLUG = Pattern.compile("[a-z0-9](?:[a-z0-9-]{1,48}[a-z0-9])");
    /**
     * Identificadores que nenhuma assessoria usa: o da plataforma e palavras que se confundem com rotas e áreas do
     * sistema (o identificador aparece no login e no endereço do portal do credor, {@code /credor/<identificador>}).
     */
    static final Set<String> RESERVED_SLUGS = Set.of("plataforma", "admin", "api", "app", "credor", "credores",
            "entrar", "login", "portal", "suporte", "www");

    @Column(name = "slug", nullable = false, unique = true, length = 50)
    private String slug;

    @Column(name = "legal_name", nullable = false, length = 200)
    private String legalName;

    @Column(name = "trade_name", nullable = false, length = 200)
    private String tradeName;

    @Column(name = "cnpj", nullable = false, length = 14)
    private String cnpj;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private TenantStatus status;

    /** Operador da plataforma SaaS (único tenant com permissão TENANT_MANAGE). */
    @Column(name = "platform", nullable = false)
    private boolean platform;

    /** Janela padrão de contato com devedores (limites de horário por canal podem ser mais restritos). */
    @Column(name = "contact_window_start", nullable = false)
    private LocalTime contactWindowStart;

    @Column(name = "contact_window_end", nullable = false)
    private LocalTime contactWindowEnd;

    @Column(name = "contact_on_saturday", nullable = false)
    private boolean contactOnSaturday;

    @Column(name = "contact_on_sunday", nullable = false)
    private boolean contactOnSunday;

    protected Tenant() {
    }

    public Tenant(String slug, String legalName, String tradeName, String cnpj, boolean platform) {
        this.platform = platform;
        this.slug = requireSlug(slug);
        this.legalName = requireText(legalName, "tenant.legal_name_required");
        this.tradeName = requireText(tradeName, "tenant.trade_name_required");
        this.cnpj = requireCnpj(cnpj);
        this.status = TenantStatus.ACTIVE;
        this.contactWindowStart = LocalTime.of(8, 0);
        this.contactWindowEnd = LocalTime.of(20, 0);
        this.contactOnSaturday = true;
        this.contactOnSunday = false;
    }

    public void rename(String legalName, String tradeName) {
        this.legalName = requireText(legalName, "tenant.legal_name_required");
        this.tradeName = requireText(tradeName, "tenant.trade_name_required");
    }

    /**
     * Correção do cadastro pela plataforma (razão social, nome fantasia e CNPJ). O CNPJ é corrigido, não trocado de
     * titular: a troca da empresa contratante segue o processo contratual, fora do sistema. O cadastro do tenant da
     * plataforma não muda por aqui (vem da configuração da instalação).
     */
    public void correctRegistration(String legalName, String tradeName, String cnpj) {
        Guard.requireState(!platform, "tenant.platform_immutable",
                "O cadastro da plataforma vem da configuração da instalação");
        rename(legalName, tradeName);
        this.cnpj = requireCnpj(cnpj);
    }

    /**
     * Troca do identificador de acesso. Só a plataforma troca, e só antes do primeiro uso da assessoria — quem chama
     * confere o uso; o domínio garante o formato, os reservados e que a plataforma mantém o seu.
     */
    public void changeSlug(String newSlug) {
        Guard.requireState(!platform, "tenant.platform_immutable",
                "O cadastro da plataforma vem da configuração da instalação");
        this.slug = requireSlug(newSlug);
    }

    /** Forma canônica do identificador digitado (sem espaços nas pontas, minúsculas). */
    public static String normalizeSlug(String slug) {
        return slug == null ? null : slug.trim().toLowerCase(java.util.Locale.ROOT);
    }

    /** Forma canônica do CNPJ digitado (só os dígitos, validados como CNPJ). */
    public static String normalizeCnpj(String cnpj) {
        return requireCnpj(cnpj);
    }

    public void defineContactWindow(LocalTime start, LocalTime end, boolean saturday, boolean sunday) {
        Guard.require(start != null && end != null && start.isBefore(end), "tenant.contact_window_invalid",
                "Início da janela de contato deve ser anterior ao fim");
        this.contactWindowStart = start;
        this.contactWindowEnd = end;
        this.contactOnSaturday = saturday;
        this.contactOnSunday = sunday;
    }

    public void suspend() {
        Guard.requireState(!platform, "tenant.platform_immutable", "O tenant da plataforma não pode ser suspenso");
        this.status = TenantStatus.SUSPENDED;
    }

    public void reactivate() {
        this.status = TenantStatus.ACTIVE;
    }

    public boolean isActive() {
        return status == TenantStatus.ACTIVE;
    }

    private String requireSlug(String value) {
        Guard.require(value != null && SLUG.matcher(value).matches(), "tenant.slug_invalid",
                "Identificador deve ter 3 a 50 caracteres: letras minúsculas, números e hífen");
        Guard.require(platform || !RESERVED_SLUGS.contains(value), "tenant.slug_reserved",
                "Este identificador é reservado pelo sistema; escolha outro");
        return value;
    }

    /**
     * Só CNPJ: CPF também é recusado, mesmo válido — a assessoria é sempre pessoa jurídica. A leitura do texto é a de
     * {@link Document#parse} (regra única de entrada de documento: letra ou caractere fora da máscara é recusado, nunca
     * descartado; o CNPJ alfanumérico da issue #41 chega aqui pelo mesmo caminho).
     */
    private static String requireCnpj(String value) {
        Guard.require(value != null && !value.isBlank(), "document.required", "CNPJ obrigatório");
        Document document = Document.parse(value);
        Guard.require(document.type() == Document.DocumentType.CNPJ, "document.invalid", "Informe o CNPJ da assessoria");
        return document.number();
    }

    private static String requireText(String value, String code) {
        Guard.require(value != null && !value.isBlank(), code, "Campo obrigatório");
        return value.trim();
    }

    public String getSlug() {
        return slug;
    }

    public String getLegalName() {
        return legalName;
    }

    public String getTradeName() {
        return tradeName;
    }

    public String getCnpj() {
        return cnpj;
    }

    public TenantStatus getStatus() {
        return status;
    }

    public boolean isPlatform() {
        return platform;
    }

    public LocalTime getContactWindowStart() {
        return contactWindowStart;
    }

    public LocalTime getContactWindowEnd() {
        return contactWindowEnd;
    }

    public boolean isContactOnSaturday() {
        return contactOnSaturday;
    }

    public boolean isContactOnSunday() {
        return contactOnSunday;
    }
}
