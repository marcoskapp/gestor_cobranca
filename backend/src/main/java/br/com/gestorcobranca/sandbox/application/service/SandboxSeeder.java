package br.com.gestorcobranca.sandbox.application.service;

import br.com.gestorcobranca.sandbox.application.SandboxProperties;
import br.com.gestorcobranca.sandbox.application.SandboxSeedComponent;
import br.com.gestorcobranca.sandbox.domain.model.DemoCatalog;
import br.com.gestorcobranca.sandbox.domain.model.DemoCatalog.TenantSpec;
import br.com.gestorcobranca.shared.config.TimeConfig;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;

import java.time.Duration;
import java.time.LocalDate;
import java.util.function.Consumer;

/**
 * Orquestra a carga de dados fictícios do sandbox, numa thread própria iniciada quando a aplicação fica no ar (os jobs
 * e consumidores de eventos já estão rodando: a carga depende deles, como a operação real). A prontidão do sandbox
 * ({@code /actuator/health/readiness}) só fica UP quando a carga termina.
 * <p>
 * Ordem: administrador da plataforma → para cada assessoria: provisionamento → administrador → credores, contratos e
 * carteiras → usuários de todos os perfis → configuração operacional → canais e provedores simulados → metas →
 * condições das integrações → tokens de integração (ponto de extensão) → histórico de 12 meses (só a {@code aurora})
 * → carga das carteiras → importação PDF de demonstração (PDFs fictícios e mapa salvo do 1º credor) → cenários
 * operacionais e jurídicos → réguas → portal do credor (liberação, demonstrativos, convites) → credor B2B do histórico
 * (conciliação, demonstrativos mês a mês e repasses, contestações, jurídico) → portal do credor (ativação e ações das
 * pessoas do credor pela API do portal) → distribuição, demonstrativo e painéis → custos operacionais (margem). Cada etapa
 * confere o que já existe: subir de novo não duplica nada.
 * <p>
 * Assessoria com histórico (decisão 1351): provisionamento, credores, configuração e canais rodam com o relógio de
 * demonstração no primeiro dia do histórico (vigências, políticas e plano de comissão valem desde então); usuários,
 * senhas, tokens, carteiras e cenários do presente, no tempo real. O relógio sempre volta ao presente ao fim de cada
 * etapa e da carga (inclusive em falha).
 * <p>
 * Ativação: perfil {@code sandbox} e {@code app.sandbox.seed.enabled=true} ({@code SandboxSeedGuard} recusa outras
 * combinações).
 */
@SandboxSeedComponent
class SandboxSeeder {

    private static final Logger LOG = LoggerFactory.getLogger(SandboxSeeder.class);

    private final IdentitySeeder identity;
    private final OrganizationSeeder organization;
    private final ConfigurationSeeder configuration;
    private final ChannelSeeder channels;
    private final IntegrationTokensSeeder integrationTokens;
    private final PortfolioLoadSeeder portfolioLoad;
    private final PdfImportDemoSeeder pdfImportDemo;
    private final OperationSeeder operations;
    private final ConformitySeeder conformity;
    private final LegalSeeder legal;
    private final CampaignSeeder campaigns;
    private final CostingSeeder costing;
    private final HistorySeeder history;
    private final CreditorPortalSeeder creditorPortal;
    private final B2bCreditorSeeder b2bCreditor;
    private final SandboxProperties properties;
    private final SeedStatus status;
    private final SeedRuntime rt;
    private final MeterRegistry meters;

    SandboxSeeder(IdentitySeeder identity, OrganizationSeeder organization, ConfigurationSeeder configuration,
                  ChannelSeeder channels, IntegrationTokensSeeder integrationTokens, PortfolioLoadSeeder portfolioLoad,
                  PdfImportDemoSeeder pdfImportDemo, OperationSeeder operations, ConformitySeeder conformity,
                  LegalSeeder legal, CampaignSeeder campaigns, CostingSeeder costing, HistorySeeder history,
                  CreditorPortalSeeder creditorPortal, B2bCreditorSeeder b2bCreditor, SandboxProperties properties,
                  SeedStatus status, SeedRuntime rt, MeterRegistry meters) {
        this.identity = identity;
        this.organization = organization;
        this.configuration = configuration;
        this.channels = channels;
        this.integrationTokens = integrationTokens;
        this.portfolioLoad = portfolioLoad;
        this.pdfImportDemo = pdfImportDemo;
        this.operations = operations;
        this.conformity = conformity;
        this.legal = legal;
        this.campaigns = campaigns;
        this.costing = costing;
        this.history = history;
        this.creditorPortal = creditorPortal;
        this.b2bCreditor = b2bCreditor;
        this.properties = properties;
        this.status = status;
        this.rt = rt;
        this.meters = meters;
    }

    @EventListener(ApplicationReadyEvent.class)
    void start() {
        Thread.ofPlatform().name("sandbox-seed").daemon(true).start(this::run);
    }

    void run() {
        long started = System.nanoTime();
        status.started(rt.realNow());
        LOG.warn("Carga de dados FICTÍCIOS do sandbox iniciada (perfil sandbox; nunca usar em produção)");
        try {
            step("administrador da plataforma", null, t -> identity.activatePlatformAdmin());
            LocalDate today = LocalDate.now(rt.clock().withZone(TimeConfig.BUSINESS_ZONE));
            for (TenantSpec spec : DemoCatalog.tenants()) {
                TenantSeed seed = new TenantSeed(spec, today, properties.b2bCreditor());
                // com histórico, a configuração nasce no primeiro dia dele (relógio de demonstração); usuários,
                // senhas, tokens e as carteiras do presente ficam no tempo real
                step("provisionamento", seed, inThePast(identity::provisionTenant, 0));
                step("administrador da assessoria", seed, identity::prepareAdmin);
                step("credores, contratos e carteiras", seed, inThePast(organization::seed, 5));
                step("usuários de demonstração", seed, identity::seedUsers);
                step("configuração operacional", seed, inThePast(configuration::seed, 10));
                step("canais e provedores simulados", seed, inThePast(channels::seed, 15));
                step("metas dos negociadores", seed, configuration::goals);
                step("condições de cobrança das integrações", seed, configuration::integrationPricing);
                step("tokens de integração", seed, integrationTokens::seed);
                step("histórico de 12 meses", seed, history::seed);
                step("carga das carteiras", seed, portfolioLoad::seed);
                step("importação PDF de demonstração", seed, pdfImportDemo::seed);
                step("cenários operacionais", seed, operations::seed);
                step("vulnerabilidade e reclamações", seed, conformity::seed);
                step("fluxo jurídico", seed, legal::seed);
                step("réguas de cobrança", seed, campaigns::seed);
                // portal do credor (fatia 8): antes do demonstrativo e dos painéis, que conferem o que já existe; as
                // ações das pessoas do credor só no tempo real, pela API do portal com sessão real
                step("portal do credor (liberação e prestação de contas)", seed, creditorPortal::prepare);
                // credor B2B do histórico: conciliação e demonstrativos mês a mês (relógio de demonstração), o último
                // enviado pelo portal (portal já liberado) e os cenários do presente (contestações, jurídico)
                step("credor B2B (prestação de contas e cenários)", seed, b2bCreditor::seed);
                step("portal do credor (pessoas e ações)", seed, creditorPortal::act);
                step("distribuição, prestação de contas e painéis", seed, operations::finish);
                step("custos operacionais e margem", seed, costing::seed);
            }
            status.completed(rt.realNow());
            record("completed", started);
            LOG.atInfo().addKeyValue("durationMs", Duration.ofNanos(System.nanoTime() - started).toMillis())
                    .addKeyValue("warnings", status.warnings().size())
                    .log("Carga do sandbox concluída");
        } catch (RuntimeException e) {
            status.failed(rt.realNow(), e.getClass().getSimpleName() + ": " + e.getMessage());
            record("failed", started);
            LOG.error("Carga do sandbox falhou na etapa '{}'", status.phase(), e);
        } finally {
            // nunca deixa o relógio da aplicação deslocado
            rt.abortTravel();
        }
    }

    /**
     * Etapa executada com o relógio de demonstração no primeiro dia do histórico (mais {@code minutes}) quando a
     * assessoria tem histórico; senão, no tempo real.
     */
    private Consumer<TenantSeed> inThePast(Consumer<TenantSeed> action, int minutes) {
        return seed -> {
            if (seed.hasHistory()) {
                rt.inThePast(seed.historyOrigin().plusMinutes(minutes), () -> action.accept(seed));
            } else {
                action.accept(seed);
            }
        };
    }

    private void step(String name, TenantSeed seed, Consumer<TenantSeed> action) {
        String phase = seed == null ? name : seed.spec.slug() + ": " + name;
        status.phase(phase);
        long started = System.nanoTime();
        action.accept(seed);
        long millis = Duration.ofNanos(System.nanoTime() - started).toMillis();
        Timer.builder("sandbox.seed.step").tag("step", name).register(meters)
                .record(Duration.ofMillis(millis));
        LOG.atInfo().addKeyValue("step", name).addKeyValue("tenant", seed == null ? "plataforma" : seed.spec.slug())
                .addKeyValue("durationMs", millis).log("Etapa da carga do sandbox concluída");
    }

    private void record(String outcome, long startedNanos) {
        Timer.builder("sandbox.seed.duration").tag("outcome", outcome).register(meters)
                .record(Duration.ofNanos(System.nanoTime() - startedNanos));
    }
}
