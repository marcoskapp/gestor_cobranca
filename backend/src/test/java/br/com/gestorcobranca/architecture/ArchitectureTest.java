package br.com.gestorcobranca.architecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static org.assertj.core.api.Assertions.assertThat;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Regras de camadas da arquitetura hexagonal (docs/arquitetura/visao-geral.md §3), válidas para todos os
 * módulos.
 */
class ArchitectureTest {

    private static final String ROOT = "br.com.gestorcobranca";
    private static JavaClasses classes;

    @BeforeAll
    static void importClasses() {
        classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages(ROOT);
    }

    @Test
    void domainIsIndependentOfOuterLayersAndFrameworksExceptJpa() {
        ArchRule rule = noClasses().that().resideInAPackage(ROOT + ".(*).domain..")
                .and().resideOutsideOfPackage(ROOT + ".shared..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "..application..", "..infrastructure..", "..web..",
                        "org.springframework.web..", "org.springframework.jdbc..",
                        "org.springframework.data.jpa..", "org.springframework.stereotype..",
                        "org.springframework.transaction..");
        rule.check(classes);
    }

    @Test
    void applicationDoesNotDependOnInfrastructureOrWeb() {
        noClasses().that().resideInAPackage(ROOT + ".(*).application..")
                .should().dependOnClassesThat().resideInAnyPackage(ROOT + ".(*).infrastructure..", ROOT + ".(*).web..")
                .check(classes);
    }

    @Test
    void webOnlyTalksToUseCases() {
        noClasses().that().resideInAPackage(ROOT + ".(*).web..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        ROOT + ".(*).domain.repository..", ROOT + ".(*).infrastructure..",
                        ROOT + ".(*).application.service..", "org.springframework.data.jpa..")
                .check(classes);
    }

    /**
     * Método {@code default} numa interface de caso de uso roda no objeto-alvo, não no proxy do Spring: a chamada
     * interna que ele faz ao método implementado escapa do {@code @Transactional} (e de qualquer outro aspecto) da
     * classe de serviço. Overloads de conveniência ficam no chamador ou na implementação, nunca na porta.
     */
    @Test
    void useCasePortsHaveNoDefaultMethods() {
        methods().that().areDeclaredInClassesThat().resideInAPackage(ROOT + ".(*).application.port.in..")
                .and().areDeclaredInClassesThat().areInterfaces()
                .and().doNotHaveModifier(JavaModifier.STATIC)
                .and().doNotHaveModifier(JavaModifier.SYNTHETIC)
                .should().haveModifier(JavaModifier.ABSTRACT)
                .because("default em porta de caso de uso escapa do proxy transacional (decisão 848)")
                .allowEmptyShould(true)
                .check(classes);
    }

    /**
     * O envio a pedido do devedor fica fora dos limites de frequência da cobrança (decisões 1082 e 1083): só o portal,
     * que atende ao pedido feito naquele instante (código de acesso, confirmação do pedido de atendimento), chama.
     */
    @Test
    void onlyThePortalSendsOnDebtorRequest() {
        String port = ROOT + ".communication.application.port.in.MessageUseCases";
        String command = port + "$SendMessageCommand";
        noClasses().that().resideOutsideOfPackages(ROOT + ".portal..", ROOT + ".communication..")
                .should().callMethod(port, "sendOnDebtorRequest", command)
                .orShould().callMethod(port, "sendAccessCode", command)
                .because("mensagem a pedido do devedor não pode virar cobrança sem limites (decisões 1082 e 1083)")
                .check(classes);
    }

    /**
     * Só o communication (mensagem com a categoria gravada) e o próprio compliance escolhem a categoria do contato: os
     * demais módulos usam o construtor sem categoria (cobrança). Decisões 792, 1081 e 1083.
     */
    @Test
    void onlyCommunicationChoosesTheContactCategory() {
        noClasses().that().resideOutsideOfPackages(ROOT + ".communication..", ROOT + ".compliance..")
                .should().callConstructor(ROOT + ".compliance.application.port.in.ContactGate$ContactRequest",
                        "java.util.UUID", "java.util.UUID", "java.lang.String", "java.lang.String", "java.time.Instant",
                        "java.lang.String", "java.lang.String", "java.util.UUID", "java.lang.String")
                .because("categoria fora da cobrança dispensa limites ou horário (decisões 792, 1081 e 1083)")
                .check(classes);
    }

    /**
     * Portal do credor (ADR 0011): a web e a porta do {@code creditorportal} respondem só com os records do próprio módulo (lista
     * de campos permitidos) — nunca com os de {@code port/in} dos módulos donos, para que um campo novo lá não chegue ao
     * credor sem decisão.
     */
    @Test
    void creditorPortalWebAnswersOnlyWithItsOwnRecords() {
        noClasses().that().resideInAnyPackage(ROOT + ".creditorportal.web..", ROOT + ".creditorportal.application.port.in..")
                .should().dependOnClassesThat(JavaClass.Predicates.resideInAPackage(ROOT + ".(*).application.port.in..")
                        .and(JavaClass.Predicates.resideOutsideOfPackage(ROOT + ".creditorportal..")))
                .because("a resposta ao credor é uma lista de campos permitidos (ADR 0011)")
                .check(classes);
    }

    /**
     * A nova verificação do MFA só vale na ação do portal do credor (a carga do sandbox chama a API HTTP do portal, que
     * a usa do jeito normal). As portas do credor dos módulos donos
     * ({@code <modulo> :: creditor}) já são protegidas pelo {@code ModularityTest}.
     */
    @Test
    void onlyTheCreditorPortalUsesCreditorOnlyUseCases() {
        noClasses().that().resideOutsideOfPackages(ROOT + ".creditorportal..", ROOT + ".identity..")
                .should().dependOnClassesThat().haveFullyQualifiedName(
                        ROOT + ".identity.application.port.in.creditor.CreditorStepUp")
                .because("a nova verificação do MFA só vale na ação do portal do credor (ADR 0011)")
                .check(classes);
    }

    /**
     * Portas da pessoa do credor ({@code <modulo>.application.port.in.creditor}, ADR 0011): fora do módulo dono, só o
     * {@code creditorportal} as usa (a carga do sandbox age como credor só pela API HTTP do portal, fatia 8) — nenhum outro módulo lê dados com o
     * credor do ator. Complementa o {@code ModularityTest} (que confere as interfaces declaradas) também para o código
     * do próprio pacote raiz de um módulo que venha a declará-las por engano.
     */
    @Test
    void creditorPortsAreUsedOnlyByTheCreditorPortalAndTheirOwners() {
        java.util.Set<String> owners = classes.stream().map(JavaClass::getPackageName)
                .filter(p -> p.matches(java.util.regex.Pattern.quote(ROOT) + "\\.[a-z]+\\.application\\.port\\.in\\.creditor"))
                .map(p -> p.substring(ROOT.length() + 1, p.indexOf('.', ROOT.length() + 1)))
                .collect(java.util.stream.Collectors.toSet());
        assertThat(owners)
                .containsExactlyInAnyOrder("identity", "settlement", "collection", "payment", "analytics", "creditorrequest",
                        "debt", "negotiation", "legal");
        for (String owner : owners) {
            noClasses().that().resideOutsideOfPackages(ROOT + ".creditorportal..", ROOT + "." + owner + "..")
                    .should().dependOnClassesThat().resideInAPackage(ROOT + "." + owner + ".application.port.in.creditor..")
                    .because("as portas do credor tiram o credor do ator e só servem ao portal do credor (ADR 0011)")
                    .check(classes);
        }
    }

    /**
     * Ficha "Devedor" do portal do credor (ADR 0020; SEG-20261208-12): o devedor interno nunca sai do servidor — nenhum
     * record da web nem da porta do {@code creditorportal} tem componente com o devedor ({@code debtorId}), nem
     * aninhado.
     */
    @Test
    void creditorPortalResponsesNeverCarryTheDebtorId() {
        java.util.List<String> offenders = new java.util.ArrayList<>();
        classes.stream().filter(c -> c.getPackageName().startsWith(ROOT + ".creditorportal.web")
                        || c.getPackageName().startsWith(ROOT + ".creditorportal.application.port.in"))
                .map(JavaClass::reflect).filter(Class::isRecord)
                .forEach(type -> {
                    for (java.lang.reflect.RecordComponent rc : type.getRecordComponents()) {
                        if (rc.getName().toLowerCase(java.util.Locale.ROOT).replace("_", "").contains("debtorid")) {
                            offenders.add(type.getName() + "#" + rc.getName());
                        }
                    }
                });
        org.assertj.core.api.Assertions.assertThat(offenders)
                .as("o devedor interno nunca vai ao credor (ADR 0020)").isEmpty();
    }

    /**
     * As leituras das portas {@code :: creditor} da ficha "Devedor" (ADR 0020; SEG-20261208-15) nunca leem coluna
     * criptografada, texto livre (observação, nota, descrição) nem o texto do motivo — a lista branca começa no SQL do
     * dono.
     */
    @Test
    void debtorAnalysisReadersNeverReadFreeTextOrEncryptedColumns() throws IllegalAccessException {
        java.util.List<String> readers = new java.util.ArrayList<>();
        java.util.List<String> offenders = new java.util.ArrayList<>();
        java.util.regex.Pattern forbidden = java.util.regex.Pattern.compile(
                "_encrypted|\\bnotes?\\b|_note\\b|description|status_reason|stage_reason|referral_note|\\bname\\b"
                        + "|external_id\\b"
                        // todo texto de motivo (status_reason, release_reason…); closed_reason é código fechado (check no
                        // banco) do pedido encerrado, lido só para a situação do pedido
                        + "|\\b(?!closed_reason\\b)\\w*reason\\b");
        for (JavaClass c : classes) {
            if (!c.getSimpleName().matches("JdbcCreditorDebtor\\w*Reader|JdbcCreditorLegalReader")) {
                continue;
            }
            readers.add(c.getSimpleName());
            for (java.lang.reflect.Field f : c.reflect().getDeclaredFields()) {
                if (f.getType() != String.class || !java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                    continue;
                }
                f.setAccessible(true);
                String sql = (String) f.get(null);
                java.util.regex.Matcher m = forbidden.matcher(sql == null ? "" : sql);
                while (m.find()) {
                    offenders.add(c.getSimpleName() + "." + f.getName() + ": " + m.group());
                }
            }
        }
        org.assertj.core.api.Assertions.assertThat(readers).contains("JdbcCreditorDebtorReader",
                "JdbcCreditorDebtorCaseReader", "JdbcCreditorDebtorAgreementReader", "JdbcCreditorDebtorPaymentReader",
                "JdbcCreditorDebtorRequestReader", "JdbcCreditorLegalReader");
        org.assertj.core.api.Assertions.assertThat(offenders)
                .as("a ficha do devedor lê só códigos, dias, ids e valores (ADR 0020)").isEmpty();
    }

    /**
     * O contexto de mensagens da contestação ({@code collection :: requests}, ADR 0016) só serve ao módulo de mensagens
     * do credor: entrega a conversa já com a regra de acesso da contestação e a juntada de documento como evidência.
     */
    @Test
    void onlyCreditorRequestUsesDisputeRequestContexts() {
        noClasses().that().resideOutsideOfPackages(ROOT + ".collection..", ROOT + ".creditorrequest..")
                .should().dependOnClassesThat().resideInAPackage(ROOT + ".collection.application.port.in.requests..")
                .because("o contexto de mensagens da contestação só serve ao creditorrequest (ADR 0016)")
                .check(classes);
    }

    /**
     * O contexto do título para os pedidos do credor ({@code debt :: requests}, Portal 3, ADR 0018) só serve ao
     * {@code creditorrequest}: entrega o título com a regra de acesso do debt e a referência lida na hora.
     */
    @Test
    void onlyCreditorRequestUsesTitleRequestContexts() {
        noClasses().that().resideOutsideOfPackages(ROOT + ".debt..", ROOT + ".creditorrequest..")
                .should().dependOnClassesThat().resideInAPackage(ROOT + ".debt.application.port.in.requests..")
                .because("o contexto do título para os pedidos só serve ao creditorrequest (ADR 0018)")
                .check(classes);
    }

    /**
     * A suspensão do título a pedido do credor no portal (origem {@code CREDITOR_PORTAL}) só é gravada pelo comando do
     * credor no debt, que consome o comprovante do MFA (Portal 3, SEG-20261205-68); o {@code suspend} genérico recusa o
     * ator {@code CREDITOR} (403).
     */
    @Test
    void onlyTheCreditorCommandSuspendsAtTheCreditorRequest() {
        String service = ROOT + ".debt.application.service.DebtTitleService";
        noClasses().that().doNotHaveFullyQualifiedName(ROOT + ".debt.application.service.CreditorTitleCommandService")
                .and().doNotHaveFullyQualifiedName(service)
                .should().callMethodWhere(com.tngtech.archunit.base.DescribedPredicate.describe(
                        "DebtTitleService.suspendAtCreditorPortalRequest",
                        (com.tngtech.archunit.core.domain.JavaMethodCall call) -> call.getTargetOwner().getFullName()
                                .equals(service) && call.getName().equals("suspendAtCreditorPortalRequest")))
                .because("a suspensão pelo credor exige o MFA consumido no dono (ADR 0018)")
                .check(classes);
        // a transição do domínio com origem CREDITOR_PORTAL só pelo caso de uso acima (AQ-05)
        noClasses().that().doNotHaveFullyQualifiedName(service)
                .and().doNotHaveFullyQualifiedName(ROOT + ".debt.domain.model.DebtTitle")
                .should().callMethodWhere(com.tngtech.archunit.base.DescribedPredicate.describe(
                        "DebtTitle.suspendAtCreditorRequest",
                        (com.tngtech.archunit.core.domain.JavaMethodCall call) -> call.getTargetOwner().getFullName()
                                .equals(ROOT + ".debt.domain.model.DebtTitle")
                                && call.getName().equals("suspendAtCreditorRequest")))
                .because("a suspensão pelo credor exige o MFA consumido no dono (ADR 0018)")
                .check(classes);
    }

    /**
     * O {@code creditorrequest} nunca serve a API do portal do credor: os endpoints do credor ficam só no
     * {@code creditorportal.web} (lista de campos permitidos e limites do portal, ADR 0011/0016).
     */
    @Test
    void creditorRequestNeverServesTheCreditorApi() {
        java.util.List<String> offenders = new ArrayList<>();
        for (JavaClass c : classes) {
            if (!c.getPackageName().startsWith(ROOT + ".creditorrequest")) {
                continue;
            }
            Class<?> type = c.reflect();
            // caminho efetivo = prefixo da classe + caminho do método (um "/api" na classe e "/creditor/..." no
            // método também conta) (AQ-06)
            java.util.List<String> prefixes = paths(type);
            if (prefixes.isEmpty()) {
                prefixes = java.util.List.of("");
            }
            for (String prefix : prefixes) {
                if (prefix.startsWith(br.com.gestorcobranca.shared.web.ApiPaths.CREDITOR)) {
                    offenders.add(c.getName() + " " + prefix);
                }
                for (java.lang.reflect.Method method : type.getDeclaredMethods()) {
                    for (String path : paths(method)) {
                        String full = (prefix + "/" + path).replaceAll("/{2,}", "/");
                        if (full.startsWith(br.com.gestorcobranca.shared.web.ApiPaths.CREDITOR)) {
                            offenders.add(c.getName() + "#" + method.getName() + " " + full);
                        }
                    }
                }
            }
        }
        assertThat(offenders)
                .as("o creditorrequest nunca expõe /api/creditor (ADR 0016)").isEmpty();
    }

    private static java.util.List<String> paths(java.lang.reflect.AnnotatedElement element) {
        org.springframework.web.bind.annotation.RequestMapping mapping = org.springframework.core.annotation
                .AnnotatedElementUtils.findMergedAnnotation(element,
                        org.springframework.web.bind.annotation.RequestMapping.class);
        if (mapping == null) {
            return java.util.List.of();
        }
        // ApiPaths.CREDITOR é constante: o compilador grava o valor na anotação
        java.util.List<String> all = java.util.stream.Stream.concat(java.util.Arrays.stream(mapping.path()),
                java.util.Arrays.stream(mapping.value())).distinct().toList();
        return all.isEmpty() ? java.util.List.of("") : all;
    }

    /**
     * R-27: os caminhos de IA (assistente, chat de suporte, {@code shared.ai} e o caminho de IA da importação) nunca
     * dependem das mensagens do credor — o texto do credor não vira contexto de modelo sem decisão (ADR 0016).
     */
    @Test
    void aiPathsNeverDependOnCreditorRequests() {
        noClasses().that().resideInAnyPackage(ROOT + ".assistant..", ROOT + ".helpdesk..", ROOT + ".shared.ai..",
                        ROOT + ".ingestion..")
                .should().dependOnClassesThat().resideInAPackage(ROOT + ".creditorrequest..")
                .because("o texto do credor não entra em contexto de IA (R-27, ADR 0016)")
                .check(classes);
    }

    /**
     * Nenhum endpoint do portal do credor recebe o credor do cliente (RS-06): o credor vem sempre do ator. Confere os
     * parâmetros dos métodos mapeados (nome, {@code @RequestParam}, {@code @PathVariable}, {@code @RequestHeader},
     * {@code @RequestPart}) e os componentes dos records de requisição do próprio módulo.
     */
    @Test
    void creditorPortalEndpointsNeverTakeACreditorId() {
        java.util.List<String> offenders = new ArrayList<>();
        classes.stream().filter(c -> c.getPackageName().startsWith(ROOT + ".creditorportal.web")).forEach(c -> {
            for (java.lang.reflect.Method m : c.reflect().getDeclaredMethods()) {
                if (!isMapped(m)) {
                    continue;
                }
                for (java.lang.reflect.Parameter p : m.getParameters()) {
                    java.util.List<String> names = new java.util.ArrayList<>(java.util.List.of(p.getName()));
                    for (java.lang.annotation.Annotation a : p.getAnnotations()) {
                        names.addAll(bindingNames(a));
                    }
                    if (p.getType().isRecord() && p.getType().getPackageName().startsWith(ROOT + ".creditorportal")) {
                        for (java.lang.reflect.RecordComponent rc : p.getType().getRecordComponents()) {
                            names.add(rc.getName());
                        }
                    }
                    names.stream().filter(n -> n.toLowerCase(java.util.Locale.ROOT).replace("_", "").contains("creditorid"))
                            .forEach(n -> offenders.add(c.getSimpleName() + "#" + m.getName() + "(" + n + ")"));
                }
            }
        });
        assertThat(offenders)
                .as("o credor vem do ator, nunca do cliente (RS-06)").isEmpty();
    }

    private static boolean isMapped(java.lang.reflect.Method m) {
        return java.util.Arrays.stream(m.getAnnotations()).anyMatch(a -> a.annotationType()
                .isAnnotationPresent(org.springframework.web.bind.annotation.RequestMapping.class)
                || a.annotationType() == org.springframework.web.bind.annotation.RequestMapping.class);
    }

    private static java.util.List<String> bindingNames(java.lang.annotation.Annotation a) {
        java.util.List<String> names = new ArrayList<>();
        for (String attribute : new String[]{"value", "name"}) {
            try {
                Object v = a.annotationType().getMethod(attribute).invoke(a);
                if (v instanceof String s && !s.isEmpty()) {
                    names.add(s);
                }
            } catch (ReflectiveOperationException ignored) {
                // anotação sem o atributo
            }
        }
        return names;
    }

    /**
     * Marca própria do credor (RS-143): só a assessoria a escreve, pela web interna ({@code /api/v1}) — nenhuma rota do
     * portal do credor ({@code /api/creditor/v1}) nem da API pública chega à porta de administração da marca; a marca do
     * portal do devedor só passa do portal ao identity ({@code identity :: spi}). Fora do identity, só a carga fictícia
     * do sandbox usa a administração (como o gestor faria pela tela).
     */
    @Test
    void creditorBrandIsWrittenOnlyByTheInternalWeb() {
        noClasses().that().resideOutsideOfPackages(ROOT + ".identity..", ROOT + ".sandbox..")
                .should().dependOnClassesThat().areAssignableTo(
                        br.com.gestorcobranca.identity.application.port.in.CreditorPortalSiteAdministration.class)
                .because("a marca do credor só é escrita pela tela interna da assessoria (RS-143)")
                .check(classes);
        noClasses().that().resideInAPackage(ROOT + ".identity.web..")
                .and().doNotHaveSimpleName("CreditorPortalSiteController")
                .should().dependOnClassesThat().areAssignableTo(
                        br.com.gestorcobranca.identity.application.port.in.CreditorPortalSiteAdministration.class)
                .check(classes);
        // a marca do portal do devedor só é lida pelo identity, pela porta que o portal implementa (identity :: spi)
        noClasses().that().resideOutsideOfPackages(ROOT + ".identity..", ROOT + ".portal..")
                .should().dependOnClassesThat().resideInAPackage(ROOT + ".identity.application.port.spi..")
                .check(classes);
        // a rota interna da marca fica sob /api/v1 (nunca sob o prefixo do portal do credor nem da API pública)
        String[] mapping = classes.get(ROOT + ".identity.web.CreditorPortalSiteController").reflect()
                .getAnnotation(org.springframework.web.bind.annotation.RequestMapping.class).value();
        assertThat(mapping).singleElement().asString()
                .startsWith(br.com.gestorcobranca.shared.web.ApiPaths.V1 + "/creditors/");
    }

    /**
     * Opção D do MFA no sandbox (fatia 8, RS-80/81): o segredo do autenticador da pessoa do credor só nasce no fluxo de
     * ativação do próprio identity — ninguém mais inicia a ativação com um segredo escolhido de fora.
     */
    @Test
    void onlyTheCreditorIdentityServicesStartTheActivation() {
        noClasses().that().resideOutsideOfPackage(ROOT + ".identity.application.service.creditor..")
                .should().callMethodWhere(callTo(br.com.gestorcobranca.identity.domain.model.creditor.CreditorUser.class,
                        "startActivation"))
                .because("o segredo do autenticador do credor só é gerado na ativação do identity (opção D, RS-80)")
                .check(classes);
    }

    /** Nenhuma parte do identity conhece o sandbox (a carga fictícia usa as portas e a API, nunca o contrário). */
    @Test
    void identityNeverDependsOnTheSandbox() {
        noClasses().that().resideInAPackage(ROOT + ".identity..")
                .should().dependOnClassesThat().resideInAPackage(ROOT + ".sandbox..")
                .because("nenhum atalho de MFA ou de sessão do credor para a carga fictícia (RS-81)")
                .check(classes);
    }

    /**
     * Nenhuma porta da pessoa do credor recebe um segredo de MFA de fora (RS-81): nem parâmetro nem componente de record
     * de comando com "secret" no nome.
     */
    @Test
    void creditorIdentityPortsNeverTakeASecret() {
        java.util.List<String> offenders = new ArrayList<>();
        classes.stream().filter(c -> c.getPackageName().equals(ROOT + ".identity.application.port.in.creditor"))
                .filter(JavaClass::isInterface).forEach(c -> {
                    for (java.lang.reflect.Method m : c.reflect().getDeclaredMethods()) {
                        for (java.lang.reflect.Parameter p : m.getParameters()) {
                            java.util.List<String> names = new java.util.ArrayList<>(java.util.List.of(p.getName()));
                            if (p.getType().isRecord()) {
                                for (java.lang.reflect.RecordComponent rc : p.getType().getRecordComponents()) {
                                    names.add(rc.getName());
                                }
                            }
                            names.stream().filter(n -> n.toLowerCase(java.util.Locale.ROOT).contains("secret"))
                                    .forEach(n -> offenders.add(c.getSimpleName() + "#" + m.getName() + "(" + n + ")"));
                        }
                    }
                });
        assertThat(offenders)
                .as("o segredo do autenticador nunca vem de fora (opção D)").isEmpty();
    }

    /**
     * O ator do credor nasce só da sessão real, no resolvedor do token (RS-83): nem a carga do sandbox nem outro
     * código monta {@code Actor.creditor(...)}.
     */
    @Test
    void onlyTheCreditorTokenResolverBuildsTheCreditorActor() {
        noClasses().that().doNotHaveFullyQualifiedName(ROOT + ".identity.infrastructure.security.CreditorTokenResolver")
                .should().callMethodWhere(callTo(br.com.gestorcobranca.shared.security.Actor.class, "creditor"))
                .because("o ator do credor vem sempre de uma sessão real conferida a cada requisição (RS-83)")
                .check(classes);
    }

    @Test
    void onlyIdentitySecurityReferencesTheCreditorActorType() {
        // fecha o construtor canônico do record Actor: new Actor(CREDITOR, ...) fora da sessão real (RS-83)
        noClasses().that().resideOutsideOfPackages(ROOT + ".shared.security..", ROOT + ".identity.infrastructure..")
                .should().accessFieldWhere(com.tngtech.archunit.base.DescribedPredicate.describe("ActorType.CREDITOR",
                        (com.tngtech.archunit.core.domain.JavaFieldAccess access) ->
                                access.getTargetOwner().isEquivalentTo(br.com.gestorcobranca.shared.security.Actor.ActorType.class)
                                        && access.getName().equals("CREDITOR")
                                        // tabela sintética de um switch sobre o enum (Classe$1.<clinit>): só lê o valor
                                        && !(access.getOrigin().getName().equals("<clinit>")
                                                && access.getOriginOwner().getName().matches(".*\\$\\d+"))))
                .because("o ator do credor só nasce da sessão real conferida a cada requisição (RS-83)")
                .check(classes);
    }

    /** Chamada a qualquer sobrecarga do método {@code name} declarado em {@code owner}. */
    private static com.tngtech.archunit.base.DescribedPredicate<com.tngtech.archunit.core.domain.JavaMethodCall> callTo(
            Class<?> owner, String name) {
        return com.tngtech.archunit.base.DescribedPredicate.describe(owner.getSimpleName() + "." + name,
                call -> call.getTargetOwner().isEquivalentTo(owner) && call.getName().equals(name));
    }

    /** O comprovante da nova verificação do MFA só é emitido e conferido pelo identity (SEG-F07, decisão 1436). */
    @Test
    void onlyIdentityImplementsStepUpProofs() {
        classes().that().implement(ROOT + ".shared.security.StepUpProofs")
                .should().resideInAPackage(ROOT + ".identity..")
                .because("um comprovante emitido fora do identity dispensaria a verificação do código")
                .check(classes);
    }

    @Test
    void onlyIdentityImplementsStaffStepUp() {
        classes().that().implement(ROOT + ".shared.security.StaffStepUp")
                .should().resideInAPackage(ROOT + ".identity..")
                .because("a nova verificação do MFA do usuário interno confere o autenticador guardado no identity (ADR 0019)")
                .check(classes);
    }

    @Test
    void onlyOrganizationImplementsPlatformActorGuard() {
        classes().that().implement(ROOT + ".shared.security.PlatformActorGuard")
                .should().resideInAPackage(ROOT + ".organization..")
                .because("o organization é o dono de tenant.platform (ADR 0019)")
                .check(classes);
    }

    /** A leitura de acordos para a alocação (sem {@code AGREEMENT_VIEW} para a pessoa do credor) é só do payment. */
    @Test
    void onlyPaymentUsesAgreementAllocationQueries() {
        noClasses().that().resideOutsideOfPackages(ROOT + ".payment..", ROOT + ".negotiation..")
                .should().dependOnClassesThat().resideInAPackage(ROOT + ".negotiation.application.port.in.allocation..")
                .because("a projeção do acordo para a alocação nunca é exibida (decisão 1435, SEG-H01)")
                .check(classes);
    }

    /** A criação da retenção após estorno (sem permissão própria, na transação do estorno) é só do payment (AQ-02). */
    @Test
    void onlyPaymentPlacesReversalHolds() {
        noClasses().that().resideOutsideOfPackages(ROOT + ".payment..", ROOT + ".debt..")
                .should().dependOnClassesThat().resideInAPackage(ROOT + ".debt.application.port.in.reversalhold..")
                .because("a retenção só nasce na transação do estorno de pagamento recebido pelo credor (H07 parte 3)")
                .check(classes);
    }

    /**
     * A referência de exibição dos títulos ({@code debt :: references}, ADR 0013) é só do settlement, para o arquivo de
     * baixas e a ficha do demonstrativo no portal do credor (exceção à decisão 5 do settlement).
     */
    @Test
    void onlySettlementReadsTitleDisplayReferences() {
        noClasses().that().resideOutsideOfPackages(ROOT + ".settlement..", ROOT + ".debt..")
                .should().dependOnClassesThat().resideInAPackage(ROOT + ".debt.application.port.in.references..")
                .because("a referência do título só sai do debt para o arquivo de baixas do credor (ADR 0013)")
                .check(classes);
    }

    /**
     * O documento completo do devedor para o termo de acordo ({@code debt :: terms}) é só do negotiation, e só quando
     * o modelo do credor pede a identificação completa (decisão do responsável de 08/12/2026).
     */
    @Test
    void onlyNegotiationReadsAgreementTermDocuments() {
        noClasses().that().resideOutsideOfPackages(ROOT + ".negotiation..", ROOT + ".debt..")
                .should().dependOnClassesThat().resideInAPackage(ROOT + ".debt.application.port.in.terms..")
                .because("o documento completo do devedor só sai do debt para o termo de acordo")
                .check(classes);
    }

    /**
     * O arquivo de baixas e a ficha do demonstrativo (RS-130) nunca leem a referência do título gravada no recebimento
     * (pode ter o CPF do titular depois da anonimização): só a de exibição do debt. Nem reaproveitam a exportação do
     * demonstrativo, que a lê.
     */
    @Test
    void reconciliationNeverReadsRawTitleReference() {
        noClasses().that().resideInAPackage(ROOT + ".settlement.application.service.reconciliation..")
                .or().haveFullyQualifiedName(ROOT + ".settlement.infrastructure.persistence.JdbcReconciliationMovements")
                .should().callMethod(ROOT + ".settlement.domain.model.Receipt", "getTitleReference")
                .orShould().callMethod(ROOT + ".settlement.application.port.out.SettlementSources$ComponentShare",
                        "titleReference")
                .orShould().dependOnClassesThat().haveFullyQualifiedName(
                        ROOT + ".settlement.application.service.SettlementExportService")
                .because("a referência do título no arquivo de baixas vem só de debt :: references (RS-130)")
                .check(classes);
    }

    /**
     * O arquivo de baixas é gerado na hora e não guardado (RS-134), e nunca vira um arquivo do demonstrativo: não muda
     * os arquivos nem os hashes vistos no aceite (RS-137).
     */
    @Test
    void reconciliationFileIsNotASettlementExport() {
        noClasses().that().resideInAPackage(ROOT + ".settlement.application.service.reconciliation..")
                .should().dependOnClassesThat().haveFullyQualifiedName(ROOT + ".settlement.domain.model.SettlementExport")
                .orShould().dependOnClassesThat().haveFullyQualifiedName(ROOT + ".shared.storage.FileStorage")
                .orShould().dependOnClassesThat().haveFullyQualifiedName(
                        ROOT + ".settlement.domain.repository.SettlementStatementRepository")
                .because("o arquivo de baixas não é guardado nem entra nos arquivos do demonstrativo (RS-134, RS-137)")
                .check(classes);
    }

    @Test
    void springDataRepositoriesLiveInPersistence() {
        classes().that().areAssignableTo(org.springframework.data.repository.Repository.class)
                .should().resideInAPackage("..infrastructure.persistence..")
                .check(classes);
    }

    @Test
    void controllersLiveInWebPackage() {
        classes().that().areAnnotatedWith(org.springframework.web.bind.annotation.RestController.class)
                .should().resideInAPackage("..web..")
                .check(classes);
    }

    @Test
    void noFieldInjection() {
        noClasses().should().dependOnClassesThat().haveFullyQualifiedName("javax.inject.Inject")
                .check(classes);
        com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_USE_FIELD_INJECTION
                .allowEmptyShould(true)
                .check(classes);
    }

    @Test
    void noStandardStreamsOrJavaUtilLogging() {
        com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_ACCESS_STANDARD_STREAMS.check(classes);
        com.tngtech.archunit.library.GeneralCodingRules.NO_CLASSES_SHOULD_USE_JAVA_UTIL_LOGGING.check(classes);
    }

    /**
     * Toda eliminação do titular passa pelo portão único do compliance (SEG-20261124-D01h, decisão 1481): é ele que
     * abre o aviso ao credor (LGPD art. 18 §6º) na mesma transação e, depois, confere as pendências que impedem a
     * eliminação. Outra classe chamando o debt anonimizaria sem aviso.
     */
    @Test
    void onlyErasureGateAnonymizesDebtors() {
        noClasses().that().doNotHaveFullyQualifiedName(ROOT + ".compliance.application.service.ErasureGate")
                .should().callMethod(ROOT + ".debt.application.port.in.DebtorUseCases", "anonymize",
                        "java.util.UUID", "java.lang.String")
                .because("a eliminação sem o portão não avisa o credor (decisão 1481)")
                .check(classes);
    }

    /**
     * A recusa do titular eliminado a pedido (decisão 1471): só o compliance implementa a SPI; no debt, só a criação do
     * devedor e a consulta da carga a usam; na carga, só o processador consulta o bloco. A consulta não tem permissão
     * própria e nunca pode virar caminho de enumeração de documentos (SEG-20261126-E06).
     */
    @Test
    void erasedSubjectsAreCheckedOnlyByTheirOwners() {
        String spi = ROOT + ".debt.application.port.spi.ErasedSubjects";
        classes().that().implement(spi)
                .should().resideInAPackage(ROOT + ".compliance..")
                .because("o dono do pedido do titular é o compliance")
                .check(classes);
        noClasses().that().resideInAPackage(ROOT + ".debt..")
                .and().doNotHaveFullyQualifiedName(ROOT + ".debt.application.service.DebtorRegistry")
                .and().doNotHaveFullyQualifiedName(ROOT + ".debt.application.service.AnonymizedSubjectQueryService")
                .should().dependOnClassesThat().haveFullyQualifiedName(spi)
                .because("a recusa vale na criação do devedor e na carga, e em nenhum outro lugar (decisão 1471)")
                .check(classes);
        noClasses().that().resideOutsideOfPackages(ROOT + ".debt..", ROOT + ".compliance..")
                .should().dependOnClassesThat().haveFullyQualifiedName(spi)
                .because("só o debt consulta e só o compliance implementa (decisão 1471)")
                .check(classes);
        noClasses().that().doNotHaveFullyQualifiedName(ROOT + ".ingestion.application.service.ImportBatchProcessor")
                .and().doNotHaveFullyQualifiedName(ROOT + ".ingestion.application.service.ImportBatchProcessor$SliceRun")
                .should().callMethod(ROOT + ".debt.application.port.in.AnonymizedSubjectQueries", "erasedSubjectsAmong",
                        "java.util.UUID", "java.util.UUID", "java.util.Map")
                .because("só a recusa por bloco da carga consulta documentos em lote (SEG-20261126-E06)")
                .check(classes);
    }

    /**
     * A trava do devedor da linha "pago/cancelado" segura a trava até o fim da transação de quem chama (decisão 1624):
     * só a gravação da linha da carga, que nunca grava devedor depois dela (senão, deadlock entre cargas, decisão 1602).
     */
    @Test
    void reportedTitleLockIsTakenOnlyByTheRowWriter() {
        noClasses().that().doNotHaveFullyQualifiedName(ROOT + ".ingestion.application.service.RowWriter")
                .should().callMethod(ROOT + ".debt.application.port.in.DebtIngestionPort", "lockReportedTitle",
                        "java.util.UUID", "java.util.UUID")
                .because("a trava compartilhada do devedor só vale na linha que não grava (decisões 1602 e 1624)")
                .check(classes);
    }

    /**
     * As chaves dos títulos de todos os devedores anonimizados do credor num período só servem à reconferência no
     * encerramento do lote da carga (SEG-20261130-05, decisão 1625).
     */
    @Test
    void anonymizedKeysSinceAreReadOnlyByTheSubjectRecheck() {
        noClasses().that().doNotHaveFullyQualifiedName(ROOT + ".ingestion.application.service.SubjectRecheck")
                .should().callMethod(ROOT + ".debt.application.port.in.AnonymizedSubjectQueries", "anonymizedKeysSince",
                        "java.util.UUID", "java.time.Instant")
                .because("a lista de chaves do credor é só para casar com as linhas do lote que se encerra (decisão 1625)")
                .check(classes);
    }

    /**
     * Identificador do título e do contrato trocado na anonimização (decisão 1476): só o {@code ExternalIdAnonymizer}
     * troca; tela e view nunca leem o valor gravado (pode ser {@code anon:}); a chave HMAC só é calculada pelo debt e pela
     * gravação das linhas da carga.
     */
    @Test
    void anonymizedExternalIdsHaveOneWriterAndAreNeverShown() {
        String anonymizer = ROOT + ".debt.application.service.ExternalIdAnonymizer";
        for (String entity : List.of(ROOT + ".debt.domain.model.DebtTitle", ROOT + ".debt.domain.model.OriginContract")) {
            noClasses().that().doNotHaveFullyQualifiedName(anonymizer)
                    .should().callMethod(entity, "anonymizeExternalId", "java.lang.String", "java.lang.String")
                    .because("a troca do identificador acontece só na anonimização e no preenchimento (decisão 1476)")
                    .check(classes);
            // lista de quem pode ler o valor gravado (busca, troca, referências conservadas e auditoria da criação):
            // qualquer outro leitor (tela, view, exportação, texto) usa displayExternalId()
            noClasses().that().doNotHaveFullyQualifiedName(ROOT + ".debt.application.service.ExternalIdLookup")
                    .and().doNotHaveFullyQualifiedName(anonymizer)
                    .and().doNotHaveFullyQualifiedName(ROOT + ".debt.application.service.AnonymizedSubjectQueryService")
                    .and().doNotHaveFullyQualifiedName(ROOT + ".debt.application.service.DebtIngestionService")
                    .should().callMethod(entity, "getExternalId")
                    .because("telas e views mostram displayExternalId(): o valor gravado pode ser anon: (decisão 1476)")
                    .check(classes);
        }
        noClasses().that().resideOutsideOfPackages(ROOT + ".debt..", ROOT + ".shared..")
                .and().doNotHaveFullyQualifiedName(ROOT + ".ingestion.application.service.ImportRowTitleKeys")
                .and().doNotHaveFullyQualifiedName(ROOT + ".ingestion.application.service.RowTitleKeyBackfillJob")
                .should().callMethod(ROOT + ".shared.crypto.ExternalIdDigest", "key", "java.util.UUID",
                        ROOT + ".shared.crypto.ExternalIdDigest$Kind", "java.util.UUID", "java.lang.String")
                .orShould().callMethod(ROOT + ".shared.crypto.ExternalIdDigest", "anonymized", "java.util.UUID",
                        ROOT + ".shared.crypto.ExternalIdDigest$Kind", "java.util.UUID", "java.lang.String")
                .orShould().callMethod(ROOT + ".shared.crypto.ExternalIdDigest", "candidates", "java.util.UUID",
                        ROOT + ".shared.crypto.ExternalIdDigest$Kind", "java.util.UUID", "java.lang.String")
                .because("a chave HMAC do identificador fica no debt e na gravação das linhas da carga (decisão 1476)")
                .check(classes);
    }

    /** Evidência do pedido de novo arquivo (decisões 1497 e 1623): o ingestion implementa, só o aviso ao credor consulta. */
    @Test
    void newFileRequestsAreReadOnlyByTheCreditorNotice() {
        String spi = ROOT + ".compliance.application.port.spi.NewFileRequests";
        classes().that().implement(spi)
                .should().resideInAPackage(ROOT + ".ingestion..")
                .because("o dono do lote e do pedido de novo arquivo é o ingestion")
                .check(classes);
        noClasses().that().doNotHaveFullyQualifiedName(ROOT + ".compliance.application.service.CreditorErasureNoticeService")
                .and().doNotHaveFullyQualifiedName(ROOT + ".ingestion.application.service.NoticeFileRequestsProvider")
                .and().resideOutsideOfPackage(ROOT + ".compliance.application.port.spi")
                .should().dependOnClassesThat().haveFullyQualifiedName(spi)
                .because("só o aviso ao credor lê a evidência (a porta não confere permissão: o chamador já conferiu)")
                .check(classes);
    }

    /** O aviso ao credor só nasce no portão da eliminação, na transação da anonimização (decisão 1481). */
    @Test
    void onlyErasureGateOpensCreditorErasureNotices() {
        String notice = ROOT + ".compliance.domain.model.CreditorErasureNotice";
        noClasses().that().doNotHaveFullyQualifiedName(ROOT + ".compliance.application.service.ErasureGate")
                .should().callMethod(ROOT + ".compliance.application.service.CreditorErasureNoticeService", "openFor",
                        "java.util.UUID", notice + "$Origin", "java.util.UUID", "java.time.Instant")
                .because("aviso aberto fora do portão poderia existir sem a anonimização (decisão 1481)")
                .check(classes);
        noClasses().that().doNotHaveFullyQualifiedName(ROOT + ".compliance.application.service.CreditorErasureNoticeService")
                .should().callConstructor(notice, "java.util.UUID", "java.util.UUID", notice + "$Origin",
                        "java.util.UUID", "java.time.Instant", "java.util.List")
                .because("só o serviço do aviso, chamado pelo portão, cria o aviso (decisão 1481)")
                .check(classes);
    }

    /** O ingestion lê só o id do aviso ao credor (porta mínima); remessa e registro são da equipe do titular. */
    @Test
    void ingestionUsesOnlyTheMinimalCreditorNoticePort() {
        noClasses().that().resideInAPackage(ROOT + ".ingestion..")
                .should().dependOnClassesThat().haveFullyQualifiedName(
                        ROOT + ".compliance.application.port.in.CreditorErasureNoticeUseCases")
                .because("o ingestion não registra nem monta o aviso ao credor (parecer AQ-04 da fatia 3b)")
                .check(classes);
    }

    /**
     * A base do CNPJ só é consultada pelo debt, com o documento de um devedor já carregado sob escopo (ADR 0014;
     * SEG-20261204-49): nenhum outro módulo vira oráculo de situação cadastral.
     */
    @Test
    void onlyDebtLooksUpTheCompanyRegistry() {
        noClasses().that().resideOutsideOfPackages(ROOT + ".companyregistry..", ROOT + ".debt..")
                .should().dependOnClassesThat().resideInAPackage(ROOT + ".companyregistry.application.port.in..")
                .because("só o debt consulta a base do CNPJ (ADR 0014 §4)")
                .check(classes);
    }

    /**
     * O score não usa a qualificação do devedor PJ nem a base do CNPJ (decisão 1761; SEG-20261207-17 R8): situação da
     * empresa é insumo de revisão humana, não variável de modelo. Pelas classes aqui e pelo texto das consultas e
     * migrations do scoring em {@link #scoringSourcesNeverCiteTheCompanyQualification()}.
     */
    @Test
    void scoringNeverReadsTheCompanyQualification() {
        noClasses().that().resideInAPackage(ROOT + ".scoring..")
                .should().dependOnClassesThat().resideInAPackage(ROOT + ".companyregistry..")
                .orShould().dependOnClassesThat().haveSimpleNameContaining("CompanyQualification")
                .orShould().dependOnClassesThat().haveSimpleNameContaining("CompanyRegistry")
                .orShould().dependOnClassesThat().haveSimpleNameStartingWith("CompanyAlert")
                .orShould().dependOnClassesThat().haveSimpleNameContaining("CompanyAttempts")
                .orShould().dependOnClassesThat().haveSimpleNameContaining("CompanyTitleReturn")
                .orShould().dependOnClassesThat().haveSimpleNameContaining("CompanyReturnRaw")
                .orShould().dependOnClassesThat().haveSimpleNameContaining("QualificationChanged")
                .because("situação da empresa não entra no score (decisão 1761)")
                .check(classes);
    }

    @Test
    void scoringSourcesNeverCiteTheCompanyQualification() throws IOException {
        List<String> forbidden = List.of("company_registry_alert", "company_verification", "companyregistry.",
                "src_company_", "company_qualification", "debtor_company_status", "company_statuses",
                "DebtorQualificationChanged", "CompanyQualificationAvailability", "CompanyStatus");
        List<Path> roots = List.of(Path.of("src/main/java/br/com/gestorcobranca/scoring"),
                Path.of("src/main/resources/db/migration/scoring"));
        List<String> hits = new ArrayList<>();
        for (Path root : roots) {
            assertThat(root).isDirectory();
            try (var files = Files.walk(root)) {
                for (Path file : files.filter(Files::isRegularFile).toList()) {
                    String text = Files.readString(file);
                    forbidden.stream().filter(text::contains).forEach(f -> hits.add(file + " cita " + f));
                }
            }
        }
        assertThat(hits).isEmpty();
    }

    /**
     * O estado guardado da qualificação só é gravado pelo {@code CompanyQualificationStates}, sempre pelo calculador
     * (fonte única do resumo; ADR 0021, SEG-20261207-26/-30): nenhum outro serviço usa os repositórios do estado, nem
     * lê ou grava as tabelas por SQL.
     */
    @Test
    void onlyTheQualificationStatesWriteTheStoredState() throws IOException {
        String persistence = ROOT + ".debt.infrastructure.persistence.";
        noClasses().that().doNotHaveFullyQualifiedName(ROOT + ".debt.application.service.CompanyQualificationStates")
                .and().doNotHaveFullyQualifiedName(persistence + "CompanyQualificationStateJpaRepository")
                .and().doNotHaveFullyQualifiedName(persistence + "CompanyQualificationTransitionJpaRepository")
                .should().dependOnClassesThat().haveFullyQualifiedName(
                        ROOT + ".debt.domain.repository.CompanyQualificationStateRepository")
                .orShould().dependOnClassesThat().haveFullyQualifiedName(
                        ROOT + ".debt.domain.repository.CompanyQualificationTransitionRepository")
                .because("o resumo guardado vem só do CompanyQualificationCalculator (ADR 0021)")
                .check(classes);
        // nem por SQL: as tabelas só aparecem no dono, nas entidades, nos dois repositórios e na migration (SEG-20261209-02);
        // a view do analytics sobre o estado entra como exceção nomeada na etapa dos indicadores
        List<String> allowed = List.of("debt/application/service/CompanyQualificationStates.java",
                "debt/domain/model/CompanyQualificationState.java",
                "debt/domain/model/CompanyQualificationTransition.java",
                "debt/infrastructure/persistence/CompanyQualificationStateJpaRepository.java",
                "debt/infrastructure/persistence/CompanyQualificationTransitionJpaRepository.java",
                "debt/V0335__debt_company_qualification_state.sql");
        List<String> hits = new ArrayList<>();
        for (Path root : List.of(Path.of("src/main/java/br/com/gestorcobranca"),
                Path.of("src/main/resources/db/migration"))) {
            try (var files = Files.walk(root)) {
                for (Path file : files.filter(Files::isRegularFile).toList()) {
                    String path = file.toString().replace('\\', '/');
                    String text = Files.readString(file);
                    if (allowed.stream().noneMatch(path::endsWith) && (text.contains("company_qualification_state")
                            || text.contains("company_qualification_transition"))) {
                        hits.add(path);
                    }
                }
            }
        }
        assertThat(hits).as("SQL sobre o estado guardado fora do dono").isEmpty();
    }

    /**
     * O que a qualificação entrega ao titular (verificações e resumo guardado) sai só pelo pedido de acesso do
     * compliance: consumidor novo do resumo (fila, segmento, portal) ganha porta própria, com a permissão de ver a
     * qualificação exigida no servidor (SEG-20261207-29/-31, SEG-20261209-03).
     */
    @Test
    void onlyTheDataSubjectExportReadsTheQualificationForTheDataSubject() {
        String useCases = ROOT + ".debt.application.port.in.CompanyQualificationUseCases";
        noClasses().that().resideOutsideOfPackage(ROOT + ".debt..")
                .and().doNotHaveFullyQualifiedName(ROOT + ".compliance.application.service.DataSubjectExportBuilder")
                .should().callMethodWhere(com.tngtech.archunit.base.DescribedPredicate.describe(
                        "CompanyQualificationUseCases.forDataSubject/storedStateForDataSubject",
                        (com.tngtech.archunit.core.domain.JavaMethodCall call) -> call.getTargetOwner()
                                .isAssignableTo(useCases) && (call.getName().equals("forDataSubject")
                                || call.getName().equals("storedStateForDataSubject"))))
                .because("o resumo da empresa só sai pelo pedido do titular ou por porta com a permissão (SEG-29/31)")
                .check(classes);
    }

    /**
     * Critério de fila pela situação da empresa (F2.3c-2; SEG-20261209-09/-10): a porta do debt só é lida pelo
     * roteamento do collection (e pelo aviso de disponibilidade da fila); o resumo copiado no caso só é lido pelo
     * roteamento (nunca vai para {@code CaseView}, eventos, analytics, IA ou API pública); os eventos só circulam entre
     * debt e collection.
     */
    @Test
    void theCompanyStatusOnlyFeedsTheQueueRouting() {
        String collection = ROOT + ".collection.application.service.";
        noClasses().that().resideOutsideOfPackage(ROOT + ".debt..")
                .and().doNotHaveFullyQualifiedName(collection + "CaseSynchronizer")
                .and().doNotHaveFullyQualifiedName(collection + "QueueService")
                .should().dependOnClassesThat().haveFullyQualifiedName(
                        ROOT + ".debt.application.port.in.CompanyQualificationSegmentationQueries")
                .because("o resumo da qualificação só decide a fila do caso (SEG-20261209-10)")
                .check(classes);
        noClasses().that().doNotHaveFullyQualifiedName(ROOT + ".collection.domain.model.CollectionCase")
                .and().doNotHaveFullyQualifiedName(ROOT + ".collection.domain.model.CollectionQueue")
                .should().callMethodWhere(callTo(br.com.gestorcobranca.collection.domain.model.CollectionCase.class,
                        "getDebtorCompanyStatus"))
                .because("a cópia do resumo no caso só serve ao roteamento (SEG-20261209-09)")
                .check(classes);
        noClasses().that().resideOutsideOfPackages(ROOT + ".debt..", ROOT + ".collection..",
                        ROOT + ".shared.events..")
                .should().dependOnClassesThat().haveFullyQualifiedName(
                        ROOT + ".shared.events.debt.DebtorQualificationChanged")
                .orShould().dependOnClassesThat().haveFullyQualifiedName(
                        ROOT + ".shared.events.debt.CompanyQualificationAvailabilityChanged")
                .because("os avisos da qualificação só levam o critério de fila ao collection (SEG-20261207-31)")
                .check(classes);
        noClasses().that().doNotHaveFullyQualifiedName(collection + "CaseSynchronizer")
                .and().doNotHaveFullyQualifiedName(collection + "CaseSweepJob")
                .and().doNotHaveFullyQualifiedName(collection + "CollectionReactions")
                .should().callMethodWhere(com.tngtech.archunit.base.DescribedPredicate.describe(
                        "releitura do resumo no CaseSynchronizer",
                        (com.tngtech.archunit.core.domain.JavaMethodCall call) ->
                                call.getTargetOwner().getFullName().equals(collection + "CaseSynchronizer")
                                        && call.getName().startsWith("companyStatus")))
                .because("a releitura do resumo só alimenta o roteamento (SEG-20261209-18)")
                .check(classes);
    }

    @Test
    void theCompanyStatusColumnStaysInTheCollectionCase() throws IOException {
        List<String> allowed = List.of("collection/domain/model/CollectionCase.java",
                "collection/V0619__collection_company_status_criterion.sql");
        List<String> hits = new ArrayList<>();
        for (Path root : List.of(Path.of("src/main/java/br/com/gestorcobranca"),
                Path.of("src/main/resources/db/migration"))) {
            try (var files = Files.walk(root)) {
                for (Path file : files.filter(Files::isRegularFile).toList()) {
                    String path = file.toString().replace('\\', '/');
                    if (allowed.stream().noneMatch(path::endsWith)
                            && Files.readString(file).contains("debtor_company_status")) {
                        hits.add(path);
                    }
                }
            }
        }
        assertThat(hits).as("a cópia do resumo fora do caso (views, contratos, SQL de outros módulos)").isEmpty();
    }

    /** A operação da plataforma sobre a base do CNPJ só entra pela tela, com guarda e MFA (ADR 0019). */
    @Test
    void onlyTheCompanyRegistryWebRequestsPlatformOperations() {
        noClasses().that().resideOutsideOfPackages(ROOT + ".companyregistry.web..",
                        ROOT + ".companyregistry.application..")
                .should().dependOnClassesThat().haveFullyQualifiedName(
                        ROOT + ".companyregistry.application.port.in.CompanyRegistryOperations")
                .because("liberar, voltar e tentar de novo só pela tela da plataforma (ADR 0019)")
                .check(classes);
    }

    /**
     * Dentro do debt, só a qualificação consulta a base do CNPJ (SEG-20261204-55): o serviço da ficha, o componente que
     * grava a verificação automática e o job da carteira, sempre com o documento de um devedor carregado sob escopo. O
     * {@code RegistryScopes} só lê o mês ativo e as cargas descartadas (nenhum CNPJ; F2.3c-1).
     */
    @Test
    void onlyTheQualificationLooksUpTheCompanyRegistryInsideDebt() {
        noClasses().that().resideInAPackage(ROOT + ".debt..")
                .and().doNotHaveSimpleName("CompanyQualificationService")
                .and().doNotHaveSimpleName("CompanyRegistryVerifier")
                .and().doNotHaveSimpleName("CompanyRegistryCheckJob")
                .and().doNotHaveSimpleName("RegistryScopes")
                .should().dependOnClassesThat().resideInAPackage(ROOT + ".companyregistry.application.port.in..")
                .because("a consulta à base do CNPJ fica restrita à qualificação (SEG-20261204-55)")
                .check(classes);
    }

    /**
     * A fonte da Receita confia só na cadeia pública da JVM: nenhum TrustManager, HostnameVerifier ou SSLContext próprio
     * no módulo (a validação do nome no TLS é o que neutraliza troca de DNS; SEG-20261204-44).
     */
    @Test
    void companyRegistryNeverRelaxesTls() {
        noClasses().that().resideInAPackage(ROOT + ".companyregistry..")
                .should().dependOnClassesThat().haveFullyQualifiedName("javax.net.ssl.X509TrustManager")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("javax.net.ssl.TrustManager")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("javax.net.ssl.HostnameVerifier")
                .orShould().dependOnClassesThat().haveFullyQualifiedName("javax.net.ssl.SSLContext")
                .because("a fonte da Receita usa só a validação padrão de certificado e nome (SEG-20261204-44)")
                .check(classes);
    }
}
