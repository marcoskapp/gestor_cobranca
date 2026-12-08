package br.com.gestorcobranca.creditorportal.application.service;

import br.com.gestorcobranca.collection.application.port.in.creditor.CreditorCaseQueries;
import br.com.gestorcobranca.collection.application.port.in.creditor.CreditorDebtorCaseQueries;
import br.com.gestorcobranca.collection.application.port.in.creditor.CreditorDebtorCaseQueries.CaseEvent;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorDebtorAnalysisUseCases.DebtorTimeline;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorDebtorAnalysisUseCases.TimelineFilter;
import br.com.gestorcobranca.creditorportal.application.port.out.UsageQuotas;
import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorDebtorRequestQueries;
import br.com.gestorcobranca.debt.application.port.in.creditor.CreditorDebtorQueries;
import br.com.gestorcobranca.debt.application.port.in.creditor.CreditorDebtorQueries.DebtorAnchor;
import br.com.gestorcobranca.identity.domain.model.creditor.CreditorRole;
import br.com.gestorcobranca.legal.application.port.in.creditor.CreditorLegalQueries;
import br.com.gestorcobranca.negotiation.application.port.in.creditor.CreditorAgreementQueries;
import br.com.gestorcobranca.negotiation.application.port.in.creditor.CreditorDebtorAgreementQueries;
import br.com.gestorcobranca.negotiation.application.port.in.creditor.CreditorDebtorAgreementQueries.AgreementEvent;
import br.com.gestorcobranca.payment.application.port.in.creditor.CreditorDebtorPaymentQueries;
import br.com.gestorcobranca.shared.crypto.BlindIndex;
import br.com.gestorcobranca.shared.crypto.CryptoProperties;
import br.com.gestorcobranca.shared.crypto.FieldEncryptor;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.ConflictException;
import br.com.gestorcobranca.shared.logging.access.AccessLogger;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.security.ScopeAccessDeniedException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Ficha "Devedor" (ADR 0020) sem banco: devolução das duas vagas, orçamento esgotado no meio, fontes auxiliares fora do
 * ar, passe vencido, período inválido, corte antigo, cursor cifrado e amarrado à âncora (SEG-20261208-21) e a visão
 * geral exigida antes da cota.
 */
class CreditorDebtorAnalysisServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 8);
    private static final String K1 = Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes());
    private static final String BLIND = Base64.getEncoder().encodeToString("blind-index-key-with-32-bytes!!!".getBytes());
    private static final CryptoProperties CRYPTO = new CryptoProperties(Map.of("k1", K1), "k1", BLIND);

    private final CreditorDebtorQueries debtors = mock(CreditorDebtorQueries.class);
    private final CreditorDebtorCaseQueries debtorCases = mock(CreditorDebtorCaseQueries.class);
    private final CreditorDebtorAgreementQueries debtorAgreements = mock(CreditorDebtorAgreementQueries.class);
    private final CreditorDebtorPaymentQueries payments = mock(CreditorDebtorPaymentQueries.class);
    private final CreditorDebtorRequestQueries requests = mock(CreditorDebtorRequestQueries.class);
    private final CreditorLegalQueries legal = mock(CreditorLegalQueries.class);
    private final UsageQuotas quotas = mock(UsageQuotas.class);
    private final CurrentActor currentActor = mock(CurrentActor.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final BlindIndex blindIndex = new BlindIndex(CRYPTO);
    private final UUID creditorId = UUID.randomUUID();
    private final Actor actor = Actor.creditor(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), creditorId,
            CreditorRole.GESTOR.permissions());
    private final UUID titleId = UUID.randomUUID();
    private final UUID debtorId = UUID.randomUUID();
    private final AtomicLong nanos = new AtomicLong();
    private final FieldEncryptor encryptor = new FieldEncryptor(CRYPTO, meters);
    private final CreditorDebtorAnalysisService service = new CreditorDebtorAnalysisService(debtors,
            mock(CreditorCaseQueries.class), debtorCases, mock(CreditorAgreementQueries.class), debtorAgreements,
            payments, requests, legal, quotas, new AccessScope(currentActor, mock(AccessLogger.class)),
            mock(AccessLogger.class), currentActor, new CreditorPortalMetrics(meters), blindIndex,
            encryptor, Clock.fixed(Instant.parse("2026-12-08T15:00:00Z"), ZoneOffset.UTC),
            transactions, 50, 300, Duration.ofSeconds(4));

    @BeforeEach
    void setUp() {
        when(currentActor.get()).thenReturn(actor);
        when(transactions.getTransaction(any())).thenAnswer(i -> new SimpleTransactionStatus());
        when(debtors.anchor(titleId)).thenReturn(Optional.of(anchor(null)));
        when(quotas.consume(any(), any(), any(), any(), anyInt())).thenReturn(Optional.of(1));
        when(quotas.consumeForCreditor(any(), any(), any(), any(), anyInt())).thenReturn(Optional.of(1));
        service.useNanoTime(nanos::get);
    }

    private DebtorAnchor anchor(LocalDate visibleUntil) {
        return new DebtorAnchor(debtorId, false, false, "***.982.247-**", visibleUntil, "T-60/1", false);
    }

    private String view(LocalDate day) {
        return blindIndex.of(actor.tenantId(), CreditorDebtorAnalysisService.VIEW_PURPOSE,
                actor.id() + "|" + titleId + "|" + day);
    }

    private static TimelineFilter filter(Set<String> types, String period, LocalDate from, LocalDate to, UUID portfolio) {
        return new TimelineFilter(types, period, from, to, portfolio);
    }

    @Test
    void falhaNaLeituraDosTitulosDevolveAsDuasVagas() {
        when(debtors.titles(debtorId, null)).thenThrow(new QueryTimeoutException("statement timeout"));

        assertThatThrownBy(() -> service.open(titleId)).isInstanceOf(QueryTimeoutException.class);

        verify(quotas).refund(actor.tenantId(), actor.id(), CreditorDebtorAnalysisService.QUOTA, TODAY);
        verify(quotas).refundForCreditor(actor.tenantId(), creditorId, CreditorDebtorAnalysisService.QUOTA, TODAY);
    }

    @Test
    void semAVisaoGeralDoPortalNaoAbreNemGastaCota() {
        Set<Permission> withoutOverview = EnumSet.copyOf(CreditorRole.GESTOR.permissions());
        withoutOverview.remove(Permission.CREDITOR_PORTAL_OVERVIEW);
        when(currentActor.get()).thenReturn(Actor.creditor(actor.tenantId(), actor.id(), UUID.randomUUID(), creditorId,
                withoutOverview));

        assertThatThrownBy(() -> service.open(titleId)).isInstanceOf(ScopeAccessDeniedException.class);

        verify(quotas, never()).consume(any(), any(), any(), any(), anyInt());
        verify(debtors, never()).anchor(any());
    }

    @Test
    void orcamentoEsgotadoNoMeioDeixaAsFontesSeguintesIndisponiveisESemCursor() {
        // títulos: uma página cheia (31 fatos → haveria cursor); o collection gasta o orçamento inteiro
        when(debtors.timeline(eq(debtorId), any())).thenReturn(IntStream.range(0, 31)
                .mapToObj(i -> new CreditorDebtorQueries.TitleEvent(TODAY.minusDays(i), 110, UUID.randomUUID(),
                        "TITLE_RECEIVED", UUID.randomUUID(), "T-" + i, false, null)).toList());
        when(debtorCases.timeline(eq(debtorId), any())).thenAnswer(i -> {
            nanos.addAndGet(Duration.ofSeconds(5).toNanos());
            return List.of();
        });

        DebtorTimeline page = service.timeline(titleId, view(TODAY), null, null);

        assertThat(page.unavailable()).containsExactlyInAnyOrder("AGREEMENTS", "PAYMENTS", "REQUESTS", "LEGAL");
        assertThat(page.nextCursor()).isNull();
        assertThat(page.items()).hasSize(30);
        verify(debtorAgreements, never()).timeline(any(), any());
        verify(legal, never()).timeline(any(), any());
        assertThat(meters.get("creditor_portal.debtor_timeline.budget_exhausted").counter().count()).isEqualTo(1.0);
    }

    @Test
    void titulosDaCarteiraForaDoArDeixamSoOsPedidosIndisponiveis() {
        UUID portfolio = UUID.randomUUID();
        when(debtors.titleIdsIn(debtorId, portfolio)).thenThrow(new QueryTimeoutException("statement timeout"));

        DebtorTimeline page = service.timeline(titleId, view(TODAY), filter(Set.of("REQUESTS", "LEGAL"), null, null,
                null, portfolio), null);

        assertThat(page.unavailable()).containsExactly("REQUESTS");
        verify(requests, never()).timeline(any(), any());
        verify(legal).timeline(eq(debtorId), any());
        assertThat(meters.get("creditor_portal.sources.unavailable").tag("source", "debtor_portfolio_titles").counter()
                .count()).isEqualTo(1.0);
    }

    @Test
    void passeDoDiaAnteriorOuDeOutroTituloVence() {
        assertThatThrownBy(() -> service.timeline(titleId, view(TODAY.minusDays(1)), null, null))
                .isInstanceOf(ConflictException.class).extracting("code")
                .isEqualTo("creditor_portal.debtor_view_expired");
        assertThatThrownBy(() -> service.titles(titleId, null, null)).isInstanceOf(ConflictException.class);
        verify(debtors, never()).anchor(any());
    }

    @Test
    void periodoPersonalizadoInvalido() {
        assertThatThrownBy(() -> service.timeline(titleId, view(TODAY), filter(null, "CUSTOM", TODAY.minusDays(1),
                TODAY.minusDays(5), null), null)).isInstanceOf(BusinessRuleException.class).extracting("code")
                .isEqualTo("debtor_timeline.period_order");
        assertThatThrownBy(() -> service.timeline(titleId, view(TODAY), filter(null, "CUSTOM", TODAY.minusDays(1),
                TODAY.plusDays(1), null), null)).isInstanceOf(BusinessRuleException.class).extracting("code")
                .isEqualTo("debtor_timeline.period_future");
        assertThatThrownBy(() -> service.timeline(titleId, view(TODAY), filter(null, "CUSTOM", null, null, null), null))
                .isInstanceOf(BusinessRuleException.class).extracting("code").isEqualTo("debtor_timeline.from_required");
    }

    @Test
    void inicioDepoisDoCorteAntigoDevolvePaginaVaziaSemLerAsFontes() {
        LocalDate cut = TODAY.minusDays(400);
        when(debtors.anchor(titleId)).thenReturn(Optional.of(anchor(cut)));

        DebtorTimeline page = service.timeline(titleId, view(TODAY), filter(null, "CUSTOM", TODAY.minusDays(30), null,
                null), null);

        assertThat(page.items()).isEmpty();
        assertThat(page.until()).isEqualTo(cut);
        verify(debtors, never()).timeline(any(), any());
        verify(debtorCases, never()).timeline(any(), any());
    }

    @Test
    void periodoPadraoComCorteSaoOsDozeMesesAntesDaDevolucao() {
        LocalDate cut = TODAY.minusDays(400);
        when(debtors.anchor(titleId)).thenReturn(Optional.of(anchor(cut)));

        DebtorTimeline page = service.timeline(titleId, view(TODAY), null, null);

        assertThat(page.until()).isEqualTo(cut);
        assertThat(page.from()).isEqualTo(cut.minusMonths(12));
    }

    @Test
    void referenciasForaDoArDeixamOItemSemAReferenciaMasComOLink() {
        UUID agreementTitle = UUID.randomUUID();
        when(debtorAgreements.timeline(eq(debtorId), any())).thenReturn(List.of(new AgreementEvent(TODAY, 310,
                UUID.randomUUID(), "AGREEMENT_FORMALIZED", agreementTitle, new BigDecimal("600.00"), null, 6)));
        when(debtors.references(eq(debtorId), any())).thenThrow(new QueryTimeoutException("statement timeout"));

        DebtorTimeline page = service.timeline(titleId, view(TODAY), filter(Set.of("AGREEMENTS"), null, null, null,
                null), null);

        assertThat(page.items()).singleElement().satisfies(i -> {
            assertThat(i.titleId()).isEqualTo(agreementTitle);
            assertThat(i.reference()).isNull();
        });
        assertThat(page.unavailable()).isEmpty();
        assertThat(meters.get("creditor_portal.sources.unavailable").tag("source", "debtor_references").counter()
                .count()).isEqualTo(1.0);
    }

    @Test
    void cursorCifradoSoValeParaAMesmaPessoaEOMesmoTitulo() {
        UUID dispute = UUID.randomUUID();
        when(debtorCases.timeline(eq(debtorId), any())).thenReturn(IntStream.range(0, 31)
                .mapToObj(i -> new CaseEvent(TODAY.minusDays(i), 220, UUID.randomUUID(), "DISPUTE_OPENED",
                        i == 29 ? dispute : null, null)).toList());

        DebtorTimeline first = service.timeline(titleId, view(TODAY), filter(Set.of("DISPUTES"), null, null, null,
                null), null);
        String cursor = first.nextCursor();
        assertThat(cursor).isNotNull();
        assertThat(new String(Base64.getUrlDecoder().decode(cursor))).doesNotContain(dispute.toString())
                .doesNotContain("v1|");
        // o mesmo cursor de volta segue a leitura
        assertThat(service.timeline(titleId, view(TODAY), filter(Set.of("DISPUTES"), null, null, null, null), cursor))
                .isNotNull();

        UUID otherTitle = UUID.randomUUID();
        when(debtors.anchor(otherTitle)).thenReturn(Optional.of(anchor(null)));
        String otherView = blindIndex.of(actor.tenantId(), CreditorDebtorAnalysisService.VIEW_PURPOSE,
                actor.id() + "|" + otherTitle + "|" + TODAY);
        assertThatThrownBy(() -> service.timeline(otherTitle, otherView, null, cursor))
                .isInstanceOf(BusinessRuleException.class).extracting("code").isEqualTo("debtor_timeline.cursor_invalid");
        String plain = CreditorDebtorAnalysisServiceTest.plainCursor();
        assertThatThrownBy(() -> service.timeline(titleId, view(TODAY), null, plain))
                .isInstanceOf(BusinessRuleException.class).extracting("code").isEqualTo("debtor_timeline.cursor_invalid");
    }

    /**
     * Cursor com o conteúdo certo cifrado no formato legado de campo ({@code k1:}, AAD só com a chave): o token do
     * cursor só abre no formato próprio ({@code FieldEncryptor#open}), nunca no legado, e não conta leitura legada
     * (SEG-20261208-22).
     */
    @Test
    void cursorNoFormatoLegadoDeCampoNaoAbreENaoContaLeituraLegada() throws Exception {
        when(debtorCases.timeline(eq(debtorId), any())).thenReturn(IntStream.range(0, 31)
                .mapToObj(i -> new CaseEvent(TODAY.minusDays(i), 220, UUID.randomUUID(), "DISPUTE_OPENED", null, null))
                .toList());
        String cursor = service.timeline(titleId, view(TODAY), filter(Set.of("DISPUTES"), null, null, null, null), null)
                .nextCursor();
        String content = encryptor.open(CreditorDebtorAnalysisService.CURSOR_PURPOSE,
                new String(Base64.getUrlDecoder().decode(cursor)));

        javax.crypto.Cipher cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
        byte[] iv = new byte[12];
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE,
                new javax.crypto.spec.SecretKeySpec(Base64.getDecoder().decode(K1), "AES"),
                new javax.crypto.spec.GCMParameterSpec(128, iv));
        cipher.updateAAD("k1".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        byte[] encrypted = cipher.doFinal(content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        byte[] payload = java.nio.ByteBuffer.allocate(12 + encrypted.length).put(iv).put(encrypted).array();
        String legacy = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(("k1:" + Base64.getEncoder().encodeToString(payload)).getBytes());

        assertThatThrownBy(() -> service.timeline(titleId, view(TODAY), filter(Set.of("DISPUTES"), null, null, null,
                null), legacy))
                .isInstanceOf(BusinessRuleException.class).extracting("code").isEqualTo("debtor_timeline.cursor_invalid");
        assertThat(meters.counter("crypto.legacy_format_reads").count()).isZero();
    }

    /** O cursor antigo, só em base64url (sem cifra), não é mais aceito. */
    private static String plainCursor() {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(("v1|" + TODAY + "|220|" + UUID.randomUUID())
                .getBytes());
    }
}
