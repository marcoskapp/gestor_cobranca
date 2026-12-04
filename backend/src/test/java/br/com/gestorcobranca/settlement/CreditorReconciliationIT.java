package br.com.gestorcobranca.settlement;

import br.com.gestorcobranca.creditorportal.application.port.in.CreditorStatementUseCases;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorStatementUseCases.FileContent;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorStatementUseCases.Movement;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorStatementUseCases.MovementPage;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorStatementUseCases.ReconciliationFile;
import br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort.DebtorRecord;
import br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort.ImportSummary;
import br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort.TitleRecord;
import br.com.gestorcobranca.debt.application.port.in.references.TitleDisplayReferences;
import br.com.gestorcobranca.settlement.application.port.in.CommissionRuleUseCases.RuleSetCommand;
import br.com.gestorcobranca.settlement.application.port.in.CommissionRuleUseCases.RuleSetView;
import br.com.gestorcobranca.settlement.application.port.in.SettlementExportUseCases.ExportView;
import br.com.gestorcobranca.settlement.application.port.in.SettlementStatementUseCases.CreateStatementCommand;
import br.com.gestorcobranca.settlement.application.port.in.SettlementStatementUseCases.SendCommand;
import br.com.gestorcobranca.settlement.application.port.in.SettlementStatementUseCases.StatementView;
import br.com.gestorcobranca.settlement.application.port.in.creditor.CreditorSettlementUseCases;
import br.com.gestorcobranca.settlement.domain.model.rules.CommissionRules;
import br.com.gestorcobranca.settlement.domain.model.rules.CommissionRules.HonorariumPolicy;
import br.com.gestorcobranca.settlement.domain.model.rules.HonorariumOwnership;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.Ids;
import br.com.gestorcobranca.shared.domain.ResourceNotFoundException;
import br.com.gestorcobranca.shared.events.payment.PaymentConfirmed;
import br.com.gestorcobranca.shared.events.payment.PaymentReversed;
import br.com.gestorcobranca.shared.jobs.JobContext;
import br.com.gestorcobranca.shared.jobs.JobHandler;
import br.com.gestorcobranca.shared.json.JsonCodec;
import br.com.gestorcobranca.shared.paging.PageQuery;
import br.com.gestorcobranca.shared.logging.business.BusinessEventTypes;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.ActorAuthentication;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.security.ScopeAccessDeniedException;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Transparência da prestação de contas e arquivo de baixas do portal do credor (02/12/2026, ADR 0013, RS-125..141):
 * linhas movimento × título gravadas no lançamento (avulso decomposto, estorno rateado), disponibilidade pela regra da
 * carteira, arquivo só para Financeiro e Gestão de recuperação (RS-138), só do credor do ator (RS-125), referência do
 * título só pela forma de exibição do debt — mascarada depois da anonimização do titular, nunca o CPF (RS-130) —,
 * sem guardar nada (RS-134), com {@code DATA_EXPORTED} (RS-139); ficha do demonstrativo com 404 + {@code SCOPE_DENIED}
 * fora do credor e soma igual aos totais.
 */
class CreditorReconciliationIT extends SettlementTestSupport {

    /** CPF fictício (válido) usado como identificador do título no credor. */
    private static final String HOLDER_CPF = "11144477735";

    @Autowired
    CreditorStatementUseCases portal;
    @Autowired
    CreditorSettlementUseCases creditorSettlement;
    @Autowired
    List<JobHandler<?>> jobHandlers;
    @Autowired
    TitleDisplayReferences titleReferences;
    @Autowired
    JsonCodec jsonCodec;
    @Autowired
    tools.jackson.databind.json.JsonMapper json;

    private final UUID creditorUser = Ids.newId();

    @Test
    void movementsPerTitleAvailabilityFileScopeAndAnonymizedReference() throws Exception {
        provision("baixas");
        // regras do contrato B: 10%, honorários do credor, sem exigência de conciliação
        CommissionRules rules = new CommissionRules(new BigDecimal("10"), List.of(), null,
                new HonorariumPolicy(HonorariumOwnership.CREDITOR, null), false);
        RuleSetView draft = asFinance2(() -> ruleSets.createDraft(new RuleSetCommand(contractB, rules, null)));
        asFinance1(() -> ruleSets.publish(draft.id(), LocalDate.of(2026, 1, 1)));

        // segundo titular, com o CPF como identificador do título no credor (como algumas cargas trazem)
        UUID holder = system(() -> ingestion.upsertDebtor(new DebtorRecord("111.444.777-35", "Titular Fictício",
                LocalDate.of(1990, 1, 1), List.of(), null)).id());
        UUID batch = Ids.newId();
        // o contrato de origem também traz o CPF (para conferir que sai mascarado depois da eliminação)
        UUID titleCpf = system(() -> ingestion.upsertTitle(new TitleRecord(creditorB, portfolioB, holder, HOLDER_CPF,
                new br.com.gestorcobranca.debt.application.port.in.DebtIngestionPort.ContractRecord("CT-" + HOLDER_CPF,
                        "Cartão", LocalDate.of(2025, 1, 10), new BigDecimal("200.00")),
                1, today.minusDays(15), new BigDecimal("200.00"), null, null), batch).id());
        system(() -> {
            ingestion.completeImport(new ImportSummary(batch, creditorB, portfolioB, 1, 0, 1));
            return null;
        });

        // pagamentos avulsos decompostos e um estorno parcial
        Instant paidAt = Instant.now().minus(2, ChronoUnit.DAYS);
        UUID allocation1 = Ids.newId();
        UUID allocation2 = Ids.newId();
        publish(new PaymentConfirmed(Ids.newId(), tenant, Instant.now(), allocation1, debtor, creditorB, portfolioB,
                null, new BigDecimal("300.00"), paidAt, "PROVIDER", "PIX", List.of(new PaymentConfirmed.Allocation(
                titleB, null, new BigDecimal("300.00"), "B-1/1", 18, new BigDecimal("20.00"),
                new PaymentConfirmed.Components(new BigDecimal("250.00"), new BigDecimal("20.00"),
                        new BigDecimal("10.00"), BigDecimal.ZERO, new BigDecimal("20.00")), "OPEN")),
                PaymentConfirmed.RECEIVED_BY_AGENCY));
        publish(new PaymentConfirmed(Ids.newId(), tenant, Instant.now(), allocation2, holder, creditorB, portfolioB,
                null, new BigDecimal("200.00"), paidAt, "PROVIDER", "BOLETO", List.of(new PaymentConfirmed.Allocation(
                titleCpf, null, new BigDecimal("200.00"), HOLDER_CPF + "/1", 13, BigDecimal.ZERO,
                new PaymentConfirmed.Components(new BigDecimal("200.00"), null, null, null, null), "SETTLED")),
                PaymentConfirmed.RECEIVED_BY_AGENCY));
        awaitTrue("pagamentos apurados", () -> count("select count(*) from settlement.receipt where allocation_id in "
                + "(?, ?) and rating_status = 'RATED'", allocation1, allocation2) == 2);
        publish(new PaymentReversed(Ids.newId(), tenant, Instant.now().minus(1, ChronoUnit.DAYS), Ids.newId(),
                allocation1, debtor, creditorB, portfolioB, null, new BigDecimal("100.00"), "CHARGEBACK"));
        awaitTrue("estorno apurado e disponível", () -> count("select count(*) from settlement.receipt_availability a "
                + "join settlement.receipt r on r.id = a.receipt_id where r.allocation_id = ? and a.basis = 'REVERSAL'",
                allocation1) == 1);
        assertThat(count("select count(*) from settlement.receipt_availability a join settlement.receipt r "
                + "on r.id = a.receipt_id where r.allocation_id in (?, ?) and a.basis = 'NOT_REQUIRED'",
                allocation1, allocation2)).isEqualTo(2);
        assertThat(count("select count(*) from settlement.receipt_line where principal = 250.00 and interest = 20.00 "
                + "and fine = 10.00 and honorarium = 20.00 and title_status_after = 'OPEN' and kind = 'PAYMENT'"))
                .isEqualTo(1);
        // linhas e disponibilidade são só inclusão
        assertThatThrownBy(() -> system(() -> jdbcTemplate.update("update settlement.receipt_line set total = 1")))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);
        assertThatThrownBy(() -> system(() -> jdbcTemplate.update("delete from settlement.receipt_availability")))
                .isInstanceOf(org.springframework.dao.DataAccessException.class);

        // titular eliminado: o debt troca o identificador pela forma anonimizada (decisão 1476)
        system(() -> jdbcTemplate.update("update debt.debtor set status = 'ANONYMIZED', document_encrypted = null, "
                + "document_hash = null, document_root_hash = null, anonymized_at = now() where id = ?", holder));
        runHandler("debt.external-id-anonymization");

        // referência do contrato do titular eliminado = a forma mascarada gravada no debt; título de outro credor no
        // mesmo lote não volta (RS-127)
        String maskedContract = system(() -> jdbcTemplate.queryForObject("select c.external_id_display "
                + "from debt.origin_contract c join debt.debt_title t on t.origin_contract_id = c.id where t.id = ?",
                String.class, titleCpf));
        assertThat(maskedContract).isNotBlank().doesNotContain(HOLDER_CPF);
        java.util.Map<UUID, TitleDisplayReferences.TitleDisplay> refs = asCreditor(creditorB, Permission.CREDITOR_ONLY,
                () -> titleReferences.displayReferences(creditorB, Set.of(titleCpf, title60)));
        assertThat(refs).containsOnlyKeys(titleCpf);
        assertThat(refs.get(titleCpf).contractReference()).isEqualTo(maskedContract);
        assertThat(refs.get(titleCpf).masked()).isTrue();

        // ---- arquivo de baixas
        long exported = count("select count(*) from shared.access_log where event_type = 'DATA_EXPORTED' "
                + "and tenant_id = ?", tenant);
        long stored = count("select count(*) from settlement.statement_export where tenant_id = ?", tenant);
        long businessEvents = count("select count(*) from shared.business_event where event_type = ? and tenant_id = ?",
                BusinessEventTypes.CREDITOR_RECONCILIATION_EXPORTED, tenant);
        // como na requisição: sem transação externa (o caso de uso abre a própria e grava o evento de negócio)
        ReconciliationFile generated = asCreditorRequest(creditorB, Permission.CREDITOR_ONLY,
                () -> portal.reconciliationFile(today.minusDays(7), today));
        assertThat(count("select count(*) from shared.business_event where event_type = ? and tenant_id = ?",
                BusinessEventTypes.CREDITOR_RECONCILIATION_EXPORTED, tenant)).isEqualTo(businessEvents + 1);
        assertThat(generated.layoutVersion()).isEqualTo(1);
        FileContent file = generated.file();
        byte[] bytes = file.content().readAllBytes();
        String csv = new String(bytes, StandardCharsets.UTF_8);
        assertThat(file.fileName()).isEqualTo("conciliacao-" + today.minusDays(7) + "-a-" + today + ".csv");
        assertThat(file.sha256()).isEqualTo(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(bytes)));
        List<String> lines = csv.lines().toList();
        assertThat(lines.get(1)).startsWith("LAYOUT_V1;CABECALHO;Loja B;");
        assertThat(lines).filteredOn(l -> l.contains(";PAGAMENTO;") && !l.startsWith("TOTAL")).hasSize(2);
        assertThat(lines).filteredOn(l -> l.contains(";ESTORNO;") && !l.startsWith("TOTAL")).singleElement()
                .satisfies(l -> assertThat(l).contains(";-100.00;").contains(";B-1;1;"));
        assertThat(lines).anyMatch(l -> l.contains(";B-1;1;;N;250.00;20.00;10.00;0.00;20.00;300.00;S;"));
        assertThat(lines).anyMatch(l -> l.startsWith("TOTAL;PAGAMENTO;") && l.contains(";500.00;"));
        assertThat(lines).anyMatch(l -> l.startsWith("TOTAL;ESTORNO;") && l.contains(";-100.00;"));
        // RS-130: a referência do titular eliminado sai mascarada; o CPF nunca (nem o gravado no recebimento)
        assertThat(lines).filteredOn(l -> l.contains(";S;200.00;") || l.contains(";S;0.00;0.00;0.00;0.00;"))
                .isNotEmpty();
        assertThat(csv).doesNotContain(HOLDER_CPF).doesNotContain("111.444.777-35").doesNotContain("Titular")
                .doesNotContain("Maria");
        assertThat(count("select count(*) from settlement.receipt where title_reference like ?", HOLDER_CPF + "%"))
                .isEqualTo(1);
        // RS-139 e RS-134: registrado e não guardado
        assertThat(count("select count(*) from shared.access_log where event_type = 'DATA_EXPORTED' and tenant_id = ? "
                + "and details ->> 'resource' = 'reconciliation_file'", tenant)).isEqualTo(exported + 1);
        assertThat(count("select count(*) from shared.business_event where event_type = "
                + "'creditor_portal.reconciliation_exported' and tenant_id = ?", tenant)).isEqualTo(1);
        assertThat(count("select count(*) from settlement.statement_export where tenant_id = ?", tenant))
                .isEqualTo(stored);

        // RS-138: Consulta e Jurídico não baixam (403), sem DATA_EXPORTED; usuário da assessoria também não
        assertThatThrownBy(() -> asCreditor(creditorB, Set.of(Permission.CREDITOR_PORTAL_OVERVIEW,
                Permission.CREDITOR_DISPUTE_RESPOND), () -> portal.reconciliationFile(today.minusDays(7), today)))
                .isInstanceOf(ScopeAccessDeniedException.class);
        assertThatThrownBy(() -> asFinance1(() -> creditorSettlement.reconciliationFile(today.minusDays(7), today)))
                .isInstanceOf(ScopeAccessDeniedException.class);
        assertThat(count("select count(*) from shared.access_log where event_type = 'DATA_EXPORTED' and tenant_id = ? "
                + "and details ->> 'resource' = 'reconciliation_file'", tenant)).isEqualTo(exported + 1);
        // RS-125: o credor A não vê nada do credor B
        String otherCsv = new String(asCreditor(creditorA, Permission.CREDITOR_ONLY,
                () -> portal.reconciliationFile(today.minusDays(7), today)).file().content().readAllBytes(),
                StandardCharsets.UTF_8);
        assertThat(otherCsv).doesNotContain("B-1").doesNotContain(";PAGAMENTO;" + today);
        assertThat(otherCsv.lines().filter(l -> !l.startsWith("TOTAL")).count()).isEqualTo(2);
        // RS-134: período de até 366 dias; invertido, recusado
        assertThatThrownBy(() -> asCreditor(creditorB, Permission.CREDITOR_ONLY,
                () -> portal.reconciliationFile(today.minusDays(400), today)))
                .isInstanceOf(BusinessRuleException.class)
                .hasFieldOrPropertyWithValue("code", "reconciliation.period_too_long");
        assertThatThrownBy(() -> asCreditor(creditorB, Permission.CREDITOR_ONLY,
                () -> portal.reconciliationFile(today, today.minusDays(1))))
                .isInstanceOf(BusinessRuleException.class)
                .hasFieldOrPropertyWithValue("code", "reconciliation.period_invalid");

        // ---- ficha do demonstrativo: o que entrou nele, por movimento × título
        StatementView created = asFinanceB(() -> statements.create(new CreateStatementCommand(creditorB,
                today.minusDays(10), today.minusDays(1))));
        StatementView calculated = asFinanceB(() -> statements.calculate(created.id()));
        asFinanceB(() -> statements.review(created.id()));
        asManager(() -> statements.approve(created.id()));
        ExportView export = asFinanceB(() -> exports.export(created.id(), "CSV"));
        asFinanceB(() -> statements.send(created.id(), new SendCommand("PORTAL", null, List.of(export.id()))));

        MovementPage page = asCreditor(creditorB, Set.of(Permission.CREDITOR_PORTAL_OVERVIEW),
                () -> portal.movements(created.id(), null, null, PageQuery.of(0, 50)));
        // UX-05: totais por tipo do demonstrativo inteiro; pagamentos + estornos = recuperado
        assertThat(page.totals().payments().add(page.totals().reversals()))
                .isEqualByComparingTo(calculated.totals().recovered());
        assertThat(page.totals().payments()).isEqualByComparingTo("500.00");
        assertThat(page.totals().reversals()).isEqualByComparingTo("-100.00");
        assertThat(page.totals().discounts()).isEqualByComparingTo("0.00");
        assertThat(page.totalElements()).isEqualTo(3);
        assertThat(page.content().stream().map(Movement::total).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo(calculated.totals().recovered());
        assertThat(page.content().stream().map(Movement::commission).reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo(calculated.totals().commission());
        assertThat(page.content()).filteredOn(m -> m.titleReference() != null && m.titleReference().equals("B-1/1"))
                .hasSize(2);
        assertThat(page.content()).filteredOn(Movement::referenceMasked).singleElement().satisfies(m -> {
            assertThat(m.titleReference()).doesNotContain(HOLDER_CPF);
            assertThat(m.titleStatusAfter()).isEqualTo("SETTLED");
        });
        Movement reversal = asCreditor(creditorB, Set.of(Permission.CREDITOR_PORTAL_OVERVIEW),
                () -> portal.movements(created.id(), "REVERSAL", null, PageQuery.of(0, 50))).content().getFirst();
        // UX-02: o movimento estornado em foco devolve a página que o contém (páginas de 1 linha)
        MovementPage focused = asCreditor(creditorB, Set.of(Permission.CREDITOR_PORTAL_OVERVIEW),
                () -> portal.movements(created.id(), null, reversal.reversesId(), PageQuery.of(0, 1)));
        assertThat(focused.focusId()).isEqualTo(reversal.reversesId());
        assertThat(focused.content()).singleElement().satisfies(m -> assertThat(m.id()).isEqualTo(reversal.reversesId()));
        // id de fora do demonstrativo: ignorado, sem revelar nada (página pedida, sem foco)
        MovementPage outside = asCreditor(creditorB, Set.of(Permission.CREDITOR_PORTAL_OVERVIEW),
                () -> portal.movements(created.id(), null, Ids.newId(), PageQuery.of(2, 1)));
        assertThat(outside.focusId()).isNull();
        assertThat(outside.page()).isEqualTo(2);
        // id de uma linha real de outro credor: também ignorado (focusId nulo, página pedida, sem revelar nada)
        UUID otherAllocation = Ids.newId();
        publish(new PaymentConfirmed(Ids.newId(), tenant, Instant.now(), otherAllocation, debtor, creditorA, portfolioA,
                null, new BigDecimal("10.00"), paidAt, "PROVIDER", "PIX", List.of(new PaymentConfirmed.Allocation(
                title60, null, new BigDecimal("10.00"), "T-60/1", 60, BigDecimal.ZERO)),
                PaymentConfirmed.RECEIVED_BY_AGENCY));
        awaitTrue("linha do credor A", () -> count("select count(*) from settlement.receipt_line l join settlement.receipt r "
                + "on r.id = l.receipt_id where r.allocation_id = ?", otherAllocation) == 1);
        UUID otherLine = system(() -> jdbcTemplate.queryForObject("select l.id from settlement.receipt_line l "
                + "join settlement.receipt r on r.id = l.receipt_id where r.allocation_id = ?", UUID.class, otherAllocation));
        MovementPage foreign = asCreditor(creditorB, Set.of(Permission.CREDITOR_PORTAL_OVERVIEW),
                () -> portal.movements(created.id(), null, otherLine, PageQuery.of(1, 1)));
        assertThat(foreign.focusId()).isNull();
        assertThat(foreign.page()).isEqualTo(1);
        assertThat(foreign.content()).extracting(Movement::id).doesNotContain(otherLine);
        // SEG-20261202-15: página enorme → vazia, sem estouro
        assertThat(asCreditor(creditorB, Set.of(Permission.CREDITOR_PORTAL_OVERVIEW),
                () -> portal.movements(created.id(), null, null, PageQuery.of(Integer.MAX_VALUE, 200))).content())
                .isEmpty();
        assertThat(reversal.reversesId()).isNotNull();
        assertThat(reversal.total()).isEqualByComparingTo("-100.00");
        assertThat(reversal.components().principal()).isNegative();
        br.com.gestorcobranca.support.JsonContract.assertMatches(json.valueToTree(page),
                "creditor-portal/statement-movements.txt");
        // outro credor: 404 igual e SCOPE_DENIED (RS-125)
        long denied = count("select count(*) from shared.access_log where event_type = 'SCOPE_DENIED' and tenant_id = ?",
                tenant);
        assertThatThrownBy(() -> asCreditor(creditorA, Permission.CREDITOR_ONLY,
                () -> portal.movements(created.id(), null, null, PageQuery.of(0, 50))))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThat(count("select count(*) from shared.access_log where event_type = 'SCOPE_DENIED' and tenant_id = ?",
                tenant)).isEqualTo(denied + 1);
        // o arquivo diz em que demonstrativo cada linha foi prestada
        String after = new String(asCreditor(creditorB, Permission.CREDITOR_ONLY,
                () -> portal.reconciliationFile(today.minusDays(7), today)).file().content().readAllBytes(),
                StandardCharsets.UTF_8);
        assertThat(after.lines().filter(l -> l.contains(";PAGAMENTO;") && !l.startsWith("TOTAL"))
                .allMatch(l -> l.endsWith(";" + created.sequenceNumber()))).isTrue();
    }

    /**
     * Como a requisição do portal: ator no contexto de segurança e <strong>sem</strong> transação externa — o caso de
     * uso abre a própria (uma transação externa de escrita esconderia um {@code readOnly} indevido).
     */
    private <T> T asCreditorRequest(UUID creditorId, Set<Permission> permissions, Supplier<T> action) {
        SecurityContext previous = SecurityContextHolder.getContext();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(ActorAuthentication.of(Actor.creditor(tenant, creditorUser, Ids.newId(), creditorId,
                permissions)));
        SecurityContextHolder.setContext(context);
        try {
            return action.get();
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }

    private <T> T asCreditor(UUID creditorId, Set<Permission> permissions, Supplier<T> action) {
        return tenantExecution.callAs(Actor.creditor(tenant, creditorUser, Ids.newId(), creditorId, permissions), action);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void runHandler(String type) {
        JobHandler handler = jobHandlers.stream().filter(h -> h.type().equals(type)).findFirst().orElseThrow();
        Object payload = jsonCodec.fromJson("{}", handler.payloadType());
        tenantExecution.inTenant(tenant, "job:" + type,
                () -> handler.handle(new JobContext(Ids.newId(), tenant, type, 1), payload));
    }
}
