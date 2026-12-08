package br.com.gestorcobranca.sandbox.application.service;

import br.com.gestorcobranca.collection.application.port.in.CaseUseCases;
import br.com.gestorcobranca.collection.application.port.in.CaseUseCases.CaseView;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.CreditorRequestCommand;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.CreditorResponseCommand;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.DisputeView;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.OpenDisputeCommand;
import br.com.gestorcobranca.collection.application.port.in.DisputeUseCases.ResolveCommand;
import br.com.gestorcobranca.debt.application.port.in.DebtorUseCases;
import br.com.gestorcobranca.debt.application.port.in.InsolvencyUseCases;
import br.com.gestorcobranca.debt.application.port.in.InsolvencyUseCases.RegisterProceedingCommand;
import br.com.gestorcobranca.negotiation.application.port.in.AgreementUseCases;
import br.com.gestorcobranca.payment.application.port.in.PaymentUseCases;
import br.com.gestorcobranca.payment.application.port.in.PaymentUseCases.PaymentFilter;
import br.com.gestorcobranca.payment.application.port.in.PaymentUseCases.PaymentView;
import br.com.gestorcobranca.payment.application.port.in.ReconciliationUseCases;
import br.com.gestorcobranca.payment.application.port.in.ReconciliationUseCases.StatementImportView;
import br.com.gestorcobranca.payment.application.port.in.ReconciliationUseCases.StatementUpload;
import br.com.gestorcobranca.sandbox.application.SandboxSeedComponent;
import br.com.gestorcobranca.sandbox.domain.model.DemoHistory;
import br.com.gestorcobranca.sandbox.domain.model.DemoPortfolioData.Debt;
import br.com.gestorcobranca.sandbox.domain.service.CnjNumbers;
import br.com.gestorcobranca.sandbox.domain.service.DemoPdfBytes;
import br.com.gestorcobranca.settlement.application.port.in.SettlementExportUseCases;
import br.com.gestorcobranca.settlement.application.port.in.SettlementStatementUseCases;
import br.com.gestorcobranca.settlement.application.port.in.SettlementStatementUseCases.CreateStatementCommand;
import br.com.gestorcobranca.settlement.application.port.in.SettlementStatementUseCases.SendCommand;
import br.com.gestorcobranca.settlement.application.port.in.SettlementStatementUseCases.StatementFilter;
import br.com.gestorcobranca.settlement.application.port.in.SettlementStatementUseCases.StatementView;
import br.com.gestorcobranca.settlement.application.port.in.TransferUseCases;
import br.com.gestorcobranca.settlement.application.port.in.TransferUseCases.TransferCommand;
import br.com.gestorcobranca.shared.config.TimeConfig;
import br.com.gestorcobranca.shared.paging.PageQuery;
import br.com.gestorcobranca.shared.security.Actor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Credor B2B do histórico ({@link DemoHistory#B2B_PREFIX}): indústria fictícia que vende só a empresas, base do roteiro
 * da apresentação comercial. Completa o que o histórico de 12 meses já registrou (carteiras, acordos e pagamentos) com:
 * <ul>
 *   <li><strong>prestação de contas mês a mês</strong>, com o relógio de demonstração: o financeiro importa o extrato da
 *   conta de recebimento (CSV genérico, concilia os pagamentos do mês pela referência), calcula e revisa o demonstrativo,
 *   o gestor aprova (segregação), o financeiro gera CSV e PDF e envia por e-mail; o aceite do credor chega por e-mail e
 *   é registrado pela assessoria (um mês contestado e aceito depois da conferência); o repasse é registrado com o
 *   comprovante no dia 10. O demonstrativo do mês passado é enviado hoje pelo <strong>portal do credor</strong> e fica
 *   aguardando o aceite (para a demonstração ao vivo);</li>
 *   <li><strong>cenários do presente</strong>: contestação de valor aguardando o credor no portal, contestação de
 *   mercadoria com defeito respondida pelo credor e julgada improcedente, contestação "já pagou" em análise, execução
 *   de duplicatas ajuizada, caso em análise no jurídico e devedor em recuperação judicial (cobrança suspensa).</li>
 * </ul>
 * Só na assessoria com histórico. Idempotente: a cadeia de demonstrativos não se repete se o credor já tiver algum, e
 * cada cenário confere o que já existe. O log técnico leva só contagens.
 */
@SandboxSeedComponent
class B2bCreditorSeeder {

    private static final Logger LOG = LoggerFactory.getLogger(B2bCreditorSeeder.class);
    private static final byte[] TRANSFER_RECEIPT = DemoPdfBytes.of("Comprovante ficticio de repasse ao credor - sandbox");
    private static final Set<String> IMPORT_FINISHED = Set.of("PROCESSED", "FAILED", "CANCELLED");
    /** Mês do histórico (índice) cujo demonstrativo o credor contesta e aceita depois da conferência. */
    private static final int CONTESTED_MONTH = 7;

    private final SettlementStatementUseCases statements;
    private final SettlementExportUseCases exports;
    private final TransferUseCases transfers;
    private final PaymentUseCases payments;
    private final ReconciliationUseCases reconciliation;
    private final DisputeUseCases disputes;
    private final CaseUseCases cases;
    private final DebtorUseCases debtors;
    private final AgreementUseCases agreements;
    private final InsolvencyUseCases insolvency;
    private final LegalSeeder legal;
    private final SeedRuntime rt;

    B2bCreditorSeeder(SettlementStatementUseCases statements, SettlementExportUseCases exports,
                      TransferUseCases transfers, PaymentUseCases payments, ReconciliationUseCases reconciliation,
                      DisputeUseCases disputes, CaseUseCases cases, DebtorUseCases debtors, AgreementUseCases agreements,
                      InsolvencyUseCases insolvency, LegalSeeder legal, SeedRuntime rt) {
        this.statements = statements;
        this.exports = exports;
        this.transfers = transfers;
        this.payments = payments;
        this.reconciliation = reconciliation;
        this.disputes = disputes;
        this.cases = cases;
        this.debtors = debtors;
        this.agreements = agreements;
        this.insolvency = insolvency;
        this.legal = legal;
        this.rt = rt;
    }

    void seed(TenantSeed seed) {
        if (!seed.creditors.containsKey(DemoHistory.B2B_PREFIX)) {
            return; // assessoria sem histórico
        }
        long started = System.nanoTime();
        int[] months = {0};
        rt.optional("credor B2B: prestação de contas mês a mês", () -> months[0] = settlementHistory(seed));
        Deque<Target> free = new ArrayDeque<>(freeCases(seed));
        rt.optional("credor B2B: contestação de valor aguardando o credor", () -> disputeAwaitingCreditor(seed, free));
        rt.optional("credor B2B: contestação de mercadoria improcedente", () -> disputeRejected(seed, free));
        rt.optional("credor B2B: contestação \"já pagou\" em análise", () -> disputeUnderReview(seed, free));
        rt.optional("credor B2B: execução de duplicatas ajuizada e caso em análise", () -> legalCases(seed, free));
        rt.optional("credor B2B: recuperação judicial", () -> judicialRecovery(seed, free));
        LOG.atInfo().addKeyValue("step", "b2b_creditor").addKeyValue("tenant", seed.spec.slug())
                .addKeyValue("statementMonths", months[0]).addKeyValue("freeCases", free.size())
                .addKeyValue("durationMs", java.time.Duration.ofNanos(System.nanoTime() - started).toMillis())
                .log("Credor B2B do sandbox preparado");
    }

    // ===================================================================================== prestação de contas

    /**
     * Cadeia contígua de demonstrativos; numa carga anterior (completa ou interrompida) retoma do mês seguinte ao último
     * demonstrativo. Um demonstrativo que tenha ficado no meio do ciclo numa carga interrompida não é concluído aqui:
     * a criação do seguinte é recusada e vira aviso (conclua pela tela ou rode {@code reset.sh}).
     *
     * @return meses com demonstrativo registrado agora
     */
    private int settlementHistory(TenantSeed seed) {
        UUID creditorId = seed.creditorId(DemoHistory.B2B_PREFIX);
        Actor financeiro = seed.actor("financeiro");
        YearMonth first = YearMonth.from(seed.historyStart);
        YearMonth lastClosed = YearMonth.from(seed.today).minusMonths(1);
        YearMonth from = rt.as(financeiro, () -> statements.search(new StatementFilter(creditorId, null),
                        PageQuery.of(0, 50))).content().stream()
                .filter(v -> !"CANCELLED".equals(v.status()))
                .map(v -> YearMonth.from(v.periodEnd()).plusMonths(1))
                .max(Comparator.naturalOrder())
                .orElse(first);
        if (from.isAfter(lastClosed)) {
            return 0;
        }
        int count = 0;
        for (YearMonth month = from; month.isBefore(lastClosed); month = month.plusMonths(1)) {
            YearMonth m = month;
            int index = (int) java.time.temporal.ChronoUnit.MONTHS.between(first, month);
            LocalDate closing = businessDay(m.plusMonths(1), 3);
            rt.inThePast(closing.atTime(LocalTime.of(9, 0)), () -> importBankStatement(seed, creditorId, m));
            UUID[] id = new UUID[1];
            rt.inThePast(closing.atTime(LocalTime.of(10, 30)), () -> id[0] = closeAndSend(seed, creditorId, m, "EMAIL",
                    "E-mail ao financeiro do credor"));
            LocalDate answer = businessDay(m.plusMonths(1), 8);
            if (index == CONTESTED_MONTH) {
                rt.inThePast(businessDay(m.plusMonths(1), 6).atTime(LocalTime.of(16, 0)), () -> rt.as(financeiro,
                        () -> statements.contest(id[0], "Credor pediu a conferência de dois recebimentos de duplicatas "
                                + "pagas em cartório (resposta por e-mail, fictícia)")));
                answer = businessDay(m.plusMonths(1), 10);
            }
            rt.inThePast(answer.atTime(LocalTime.of(15, 0)), () -> rt.as(financeiro, () -> statements.acknowledge(id[0],
                    index == CONTESTED_MONTH
                            ? "Conferência enviada com os comprovantes do cartório; credor aceitou por e-mail (fictício)"
                            : "Aceite do credor recebido por e-mail (fictício)")));
            LocalDate transferDay = nextBusinessDay(answer.isAfter(m.plusMonths(1).atDay(10)) ? answer.plusDays(1)
                    : m.plusMonths(1).atDay(10));
            rt.inThePast(transferDay.atTime(LocalTime.of(11, 0)), () -> transfer(seed, id[0], transferDay));
            count++;
        }
        // mês passado: enviado hoje pelo portal do credor, aguardando o aceite (demonstração ao vivo)
        importBankStatement(seed, creditorId, lastClosed);
        closeAndSend(seed, creditorId, lastClosed, "PORTAL", null);
        return count + 1;
    }

    /**
     * Extrato fictício da conta de recebimento com os pagamentos do mês ainda não conciliados: cada linha leva o id do
     * pagamento em {@code referencia}, com o mesmo valor e a data do pagamento (regra 4 do layout do extrato), e a
     * importação concilia cada um, como na operação. A referência informada no histórico ({@code SBX-HIST-} + 8
     * caracteres do id da parcela) se repete entre pagamentos e não serve para casar.
     */
    private void importBankStatement(TenantSeed seed, UUID creditorId, YearMonth month) {
        Actor financeiro = seed.actor("financeiro");
        Instant from = month.atDay(1).atStartOfDay(TimeConfig.BUSINESS_ZONE).toInstant();
        Instant to = month.plusMonths(1).atDay(1).atStartOfDay(TimeConfig.BUSINESS_ZONE).toInstant(); // exclusivo
        List<PaymentView> pending = new ArrayList<>();
        for (int page = 0; ; page++) {
            int p = page;
            List<PaymentView> content = rt.as(financeiro, () -> payments.search(new PaymentFilter(creditorId, null,
                    "CONFIRMED", null, null, from, to, null), PageQuery.of(p, 200))).content();
            content.stream().filter(v -> v.reconciledAt() == null).forEach(pending::add);
            if (content.size() < 200) {
                break;
            }
        }
        if (pending.isEmpty()) {
            return;
        }
        StringBuilder csv = new StringBuilder("data;valor;tipo;id_transacao;referencia;descricao\n");
        for (PaymentView v : pending) {
            LocalDate day = v.paidAt().atZone(TimeConfig.BUSINESS_ZONE).toLocalDate();
            csv.append(day).append(';').append(v.amount().toPlainString().replace('.', ',')).append(";C;;")
                    .append(v.id()).append(';')
                    .append("PIX".equals(v.method()) ? "PIX RECEBIDO" : "TED RECEBIDA").append(" (FICTICIO)\n");
        }
        byte[] bytes = csv.toString().getBytes(StandardCharsets.UTF_8);
        String name = "extrato-conta-recebimento-b2b-" + month + ".csv";
        StatementImportView started = rt.as(financeiro, () -> reconciliation.importStatement(new StatementUpload(
                "CSV_GENERIC", creditorId, name, "text/csv", bytes.length, new ByteArrayInputStream(bytes))));
        rt.await("conciliação do extrato " + month + " do credor B2B", () -> IMPORT_FINISHED.contains(
                rt.as(financeiro, () -> reconciliation.getImport(started.id())).status()));
        StatementImportView done = rt.as(financeiro, () -> reconciliation.getImport(started.id()));
        if (!"PROCESSED".equals(done.status()) || done.reconciledLines() < pending.size()) {
            // só contagens e códigos: nada do devedor nem do pagamento
            rt.warn("credor B2B: extrato " + month + " conciliou " + done.reconciledLines() + " de " + pending.size()
                    + " pagamentos (" + done.status() + (done.failureCode() == null ? "" : ", " + done.failureCode())
                    + ")");
        }
    }

    /** Calculado e revisado pelo financeiro, aprovado pelo gestor (segregação), CSV e PDF gerados e enviado. */
    private UUID closeAndSend(TenantSeed seed, UUID creditorId, YearMonth month, String channel, String reference) {
        Actor financeiro = seed.actor("financeiro");
        UUID id = rt.as(financeiro, () -> statements.create(new CreateStatementCommand(creditorId, month.atDay(1),
                month.atEndOfMonth()))).id();
        rt.as(financeiro, () -> statements.calculate(id));
        rt.as(financeiro, () -> statements.review(id));
        rt.as(seed.actor("gestor"), () -> statements.approve(id));
        UUID csv = rt.as(financeiro, () -> exports.export(id, "CSV")).id();
        UUID pdf = rt.as(financeiro, () -> exports.export(id, "PDF")).id();
        rt.as(financeiro, () -> statements.send(id, new SendCommand(channel, reference, List.of(csv, pdf))));
        return id;
    }

    /** Repasse do líquido ao credor, com o comprovante (só quando o líquido é a favor do credor). */
    private void transfer(TenantSeed seed, UUID statementId, LocalDate day) {
        Actor financeiro = seed.actor("financeiro");
        StatementView view = rt.as(financeiro, () -> statements.get(statementId));
        BigDecimal net = view.totals() == null ? null : view.totals().outstanding();
        if (net == null || net.signum() <= 0) {
            return;
        }
        rt.as(financeiro, () -> transfers.register(new TransferCommand(statementId, net, day,
                        "TED-SBX-" + DemoHistory.B2B_PREFIX + "-" + view.sequenceNumber(),
                        "Repasse do demonstrativo " + view.sequenceNumber() + " (fictício)"),
                new TransferUseCases.EvidenceUpload("comprovante-repasse-ficticio.pdf", "application/pdf",
                        TRANSFER_RECEIPT.length, new ByteArrayInputStream(TRANSFER_RECEIPT)),
                "sandbox-" + seed.spec.slug() + "-b2b-repasse-" + statementId));
    }

    /** {@code n}-ésimo dia útil (segunda a sexta) do mês. */
    static LocalDate businessDay(YearMonth month, int n) {
        LocalDate day = month.atDay(1);
        int counted = 0;
        while (true) {
            if (day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY && ++counted == n) {
                return day;
            }
            day = day.plusDays(1);
        }
    }

    private static LocalDate nextBusinessDay(LocalDate day) {
        LocalDate d = day;
        while (d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY) {
            d = d.plusDays(1);
        }
        return d;
    }

    // ===================================================================================== cenários do presente

    /** Caso ativo do credor B2B, sem acordo em vigor, contestação nem processo de insolvência. */
    private record Target(String ref, String portfolioCode, int index, UUID debtorId, CaseView collectionCase) {
    }

    /**
     * Casos livres, das carteiras mais recentes para as mais antigas (as recentes foram menos trabalhadas no histórico) e,
     * em cada carteira, dos maiores saldos para os menores (tíquete alto chama atenção na demonstração).
     */
    private List<Target> freeCases(TenantSeed seed) {
        UUID creditorId = seed.creditorId(DemoHistory.B2B_PREFIX);
        List<Target> list = new ArrayList<>();
        List<Map.Entry<String, List<Debt>>> portfolios = seed.data.historyByPortfolio().entrySet().stream()
                .filter(e -> e.getKey().startsWith(DemoHistory.B2B_PREFIX + "-")).toList();
        for (int p = portfolios.size() - 1; p >= 0; p--) {
            String code = portfolios.get(p).getKey();
            UUID portfolioId = seed.portfolios.get(code);
            if (portfolioId == null) {
                continue;
            }
            List<Debt> debts = portfolios.get(p).getValue();
            List<Target> inPortfolio = new ArrayList<>();
            for (int i = 0; i < debts.size(); i++) {
                Debt debt = debts.get(i);
                int index = i;
                rt.system(seed.tenantId, () -> debtors.findByDocument(debt.debtor().document())
                                .flatMap(d -> cases.findActive(d.id(), portfolioId)
                                        .map(c -> new Target(code + "-" + (index + 1), code, index, d.id(), c))))
                        .filter(t -> rt.system(seed.tenantId, () -> agreements.activeFor(creditorId, t.debtorId()))
                                .isEmpty())
                        .filter(t -> t.collectionCase().disputedTitles() == 0)
                        .filter(t -> !rt.as(seed.actor("gestor"), () -> insolvency.isUnderInsolvency(t.debtorId())))
                        .ifPresent(inPortfolio::add);
            }
            inPortfolio.sort((a, b) -> b.collectionCase().openBalance().compareTo(a.collectionCase().openBalance()));
            list.addAll(inPortfolio);
        }
        return list;
    }

    private Optional<Target> next(Deque<Target> free) {
        return Optional.ofNullable(free.pollFirst());
    }

    /** Já existe contestação com esta descrição no credor B2B (carga anterior)? */
    private boolean disputeExists(TenantSeed seed, String marker) {
        UUID creditorId = seed.creditorId(DemoHistory.B2B_PREFIX);
        return rt.as(seed.actor("supervisor"), () -> disputes.search(new DisputeUseCases.DisputeQuery(creditorId, Set.of(), Set.of(), Set.of(), null,
                false, false, null, null, null, false, false, false, false),
                PageQuery.of(0, 200))).content().stream().anyMatch(d -> d.description() != null
                && d.description().startsWith(marker));
    }

    private DisputeView open(TenantSeed seed, Target t, String type, String description) {
        UUID title = rt.system(seed.tenantId, () -> cases.sheet(t.collectionCase().id())).titles().getFirst().titleId();
        return rt.as(seed.actor("supervisor"), () -> disputes.open(t.collectionCase().id(), new OpenDisputeCommand(
                Set.of(title), type, "DEBTOR", description + " (cenário fictício)", null, null)));
    }

    private UUID requestCreditor(TenantSeed seed, UUID disputeId) {
        Actor supervisor = seed.actor("supervisor");
        var draft = rt.as(supervisor, () -> disputes.draftCreditorRequest(disputeId));
        return rt.as(supervisor, () -> disputes.requestCreditor(disputeId, new CreditorRequestCommand(draft.subject(),
                draft.body(), null, Set.of(), Set.of(), false))).id();
    }

    /** Valor contestado: o pedido ao credor fica aguardando — o Jurídico do credor responde no portal, ao vivo. */
    private void disputeAwaitingCreditor(TenantSeed seed, Deque<Target> free) {
        String marker = "Cliente contesta juros e multa de duplicatas";
        if (disputeExists(seed, marker)) {
            return;
        }
        next(free).ifPresent(t -> {
            DisputeView d = open(seed, t, "WRONG_AMOUNT", marker
                    + ": alega prorrogação de vencimento combinada com o vendedor do credor");
            requestCreditor(seed, d.id());
        });
    }

    /** Mercadoria com defeito: o credor envia canhotos e laudo; a assessoria julga improcedente e a cobrança volta. */
    private void disputeRejected(TenantSeed seed, Deque<Target> free) {
        String marker = "Revenda alega lote de conexões com defeito";
        if (disputeExists(seed, marker)) {
            return;
        }
        next(free).ifPresent(t -> {
            DisputeView d = open(seed, t, "PRODUCT_OR_SERVICE", marker + " e pede abatimento da duplicata");
            Actor supervisor = seed.actor("supervisor");
            rt.as(supervisor, () -> disputes.startReview(d.id()));
            UUID request = requestCreditor(seed, d.id());
            rt.as(supervisor, () -> disputes.registerCreditorResponse(d.id(), new CreditorResponseCommand(
                    "CONFIRMS_DEBT", "Credor enviou os canhotos de entrega assinados e o laudo técnico do lote, sem "
                    + "defeito de fabricação (fictício)", request, null), List.of()));
            rt.as(supervisor, () -> disputes.resolve(d.id(), new ResolveCommand("REJECTED",
                    "Entrega e qualidade comprovadas pelo credor; cobrança retomada (cenário fictício)", null)));
        });
    }

    /** "Já pagou": em análise pela assessoria (cobrança bloqueada no título contestado). */
    private void disputeUnderReview(TenantSeed seed, Deque<Target> free) {
        String marker = "Revenda afirma ter pago a duplicata no cartório de protesto";
        if (disputeExists(seed, marker)) {
            return;
        }
        next(free).ifPresent(t -> {
            DisputeView d = open(seed, t, "ALREADY_PAID", marker);
            rt.as(seed.actor("supervisor"), () -> disputes.startReview(d.id()));
        });
    }

    /**
     * Execução das duplicatas (do encaminhamento ao processo citado, atribuído ao escritório parceiro) e outro caso
     * aceito para análise de viabilidade.
     */
    private void legalCases(TenantSeed seed, Deque<Target> free) {
        if (matterExists(seed)) {
            return;
        }
        next(free).ifPresent(t -> legal.fileLawsuit(seed, t.collectionCase(), 300 + t.index(), seed.today, "CREDITOR",
                true, LegalSeeder.LawsuitStory.TRADE_BILL));
        next(free).ifPresent(t -> legal.referForReview(seed, t.collectionCase(),
                "Duplicatas de valor alto vencidas há mais de 1 ano; credor pediu avaliação jurídica"));
    }

    /** Jurídico já trabalhado numa carga anterior (o ajuizamento e a análise nascem juntos em {@link #legalCases}). */
    private boolean matterExists(TenantSeed seed) {
        return activeB2bCases(seed).stream().anyMatch(c -> legal.openMatter(seed, c).isPresent());
    }

    /** Casos ativos de todas as carteiras do credor B2B. */
    private List<CaseView> activeB2bCases(TenantSeed seed) {
        return seed.data.historyByPortfolio().entrySet().stream()
                .filter(e -> e.getKey().startsWith(DemoHistory.B2B_PREFIX + "-"))
                .filter(e -> seed.portfolios.containsKey(e.getKey()))
                .flatMap(e -> {
                    UUID portfolioId = seed.portfolios.get(e.getKey());
                    return e.getValue().stream().map(d -> rt.system(seed.tenantId, () -> debtors.findByDocument(
                            d.debtor().document()).flatMap(x -> cases.findActive(x.id(), portfolioId))));
                })
                .flatMap(Optional::stream)
                .toList();
    }

    /** Recuperação judicial informada pela empresa devedora: atenção especial e cobrança suspensa. */
    private void judicialRecovery(TenantSeed seed, Deque<Target> free) {
        Actor gestor = seed.actor("gestor");
        if (activeB2bCases(seed).stream().anyMatch(c -> rt.as(gestor, () -> insolvency.isUnderInsolvency(c.debtorId())))) {
            return;
        }
        next(free).ifPresent(t -> {
            String cnj = CnjNumbers.format(Math.floorMod(seed.spec.seed() * 53 + t.index(), 9_000_000L) + 1_000_000L,
                    seed.today.getYear(), 8, 26, 100);
            rt.as(seed.actor("gestor"), () -> insolvency.register(new RegisterProceedingCommand(t.debtorId(),
                    "JUDICIAL_RECOVERY", cnj, "2ª Vara de Falências e Recuperações Judiciais (fictícia)",
                    seed.today.minusDays(9), "Informado pelo departamento financeiro da empresa no atendimento (fictício)")));
        });
    }
}
