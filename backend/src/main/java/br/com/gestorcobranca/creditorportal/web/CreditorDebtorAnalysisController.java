package br.com.gestorcobranca.creditorportal.web;

import br.com.gestorcobranca.creditorportal.application.port.in.CreditorDebtorAnalysisUseCases;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorDebtorAnalysisUseCases.DebtorAnalysis;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorDebtorAnalysisUseCases.DebtorTimeline;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorDebtorAnalysisUseCases.DebtorTitlePage;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorDebtorAnalysisUseCases.TimelineFilter;
import br.com.gestorcobranca.shared.web.ApiPaths;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;

/**
 * Ficha "Devedor" do portal do credor (ADR 0020), ancorada num título do credor: o devedor nunca aparece na URL nem na
 * resposta (nem id, nem documento em claro, nem nome). Só o ator {@code CREDITOR}; permissão e credor conferidos no
 * caso de uso e nas portas dos donos. Toda resposta é {@code no-store}; limite por pessoa e minuto (429 com
 * {@code Retry-After}). A abertura gasta a cota diária (da pessoa e do credor) e devolve o passe da abertura, que as
 * páginas seguintes mandam no cabeçalho {@value #VIEW_HEADER} (nunca na URL).
 */
@RestController
@Validated
@RequestMapping(ApiPaths.CREDITOR + "/titles")
@PreAuthorize("hasAuthority('ACTOR_CREDITOR')")
class CreditorDebtorAnalysisController {

    static final String VIEW_HEADER = "X-Debtor-View";

    private final CreditorDebtorAnalysisUseCases analysis;
    private final CreditorReadLimiter limiter;

    CreditorDebtorAnalysisController(CreditorDebtorAnalysisUseCases analysis, CreditorReadLimiter limiter) {
        this.analysis = analysis;
        this.limiter = limiter;
    }

    @GetMapping("/{titleId}/debtor")
    ResponseEntity<DebtorAnalysis> open(@PathVariable UUID titleId, HttpServletResponse http) {
        limiter.acquire("debtor_analysis", CreditorReadLimiter.READ_LIMIT_PER_MINUTE, http);
        return noStore(analysis.open(titleId));
    }

    @GetMapping("/{titleId}/debtor/titles")
    ResponseEntity<DebtorTitlePage> titles(@PathVariable UUID titleId,
                                           @RequestHeader(name = VIEW_HEADER, required = false) @Size(max = 128)
                                           String view,
                                           @RequestParam(required = false) @Size(max = 200) String cursor,
                                           HttpServletResponse http) {
        limiter.acquire("debtor_titles", CreditorReadLimiter.TITLE_DETAIL_LIMIT_PER_MINUTE, http);
        return noStore(analysis.titles(titleId, view, cursor));
    }

    /**
     * @param types  tipos de item (TITLES, ATTENDANCE, AGREEMENTS, PAYMENTS, DISPUTES, REQUESTS, LEGAL); vazio = todos
     * @param period LAST_12_MONTHS (padrão), ALL ou CUSTOM
     */
    @GetMapping("/{titleId}/debtor/timeline")
    ResponseEntity<DebtorTimeline> timeline(@PathVariable UUID titleId,
                                            @RequestHeader(name = VIEW_HEADER, required = false) @Size(max = 128)
                                            String view,
                                            @RequestParam(required = false) @Size(max = 7) Set<@Size(max = 20) String> types,
                                            @RequestParam(required = false) @Size(max = 20) String period,
                                            @RequestParam(required = false)
                                            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                            @RequestParam(required = false)
                                            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                            @RequestParam(required = false) UUID portfolioId,
                                            @RequestParam(required = false) @Size(max = 512) String cursor,
                                            HttpServletResponse http) {
        limiter.acquire("debtor_timeline", CreditorReadLimiter.TITLE_DETAIL_LIMIT_PER_MINUTE, http);
        return noStore(analysis.timeline(titleId, view, new TimelineFilter(types, period, from, to, portfolioId),
                cursor));
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
