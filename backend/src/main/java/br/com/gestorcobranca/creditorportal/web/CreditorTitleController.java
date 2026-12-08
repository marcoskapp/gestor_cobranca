package br.com.gestorcobranca.creditorportal.web;

import br.com.gestorcobranca.creditorportal.application.port.in.CreditorTitlesUseCases;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorTitlesUseCases.DebtorName;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorTitlesUseCases.Portfolio;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorTitlesUseCases.TitleDetail;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorTitlesUseCases.TitleList;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorTitlesUseCases.TitleSearchQuery;
import br.com.gestorcobranca.shared.web.ApiPaths;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Consulta de títulos do portal do credor (Portal 2, ADR 0017). Só o ator {@code CREDITOR}; permissão e credor
 * conferidos nas portas dos donos. O termo vai no corpo do POST (nunca na URL: fora do log de acesso, do histórico do
 * navegador e de proxies); toda resposta é {@code no-store}; limite por pessoa e minuto (429 com {@code Retry-After}).
 * "Mostrar nome" é POST (efeito: gasta a cota e registra a leitura) e tem, além do limite por minuto, a cota diária.
 */
@RestController
@RequestMapping(ApiPaths.CREDITOR + "/titles")
@PreAuthorize("hasAuthority('ACTOR_CREDITOR')")
class CreditorTitleController {

    private final CreditorTitlesUseCases titles;
    private final CreditorReadLimiter limiter;

    CreditorTitleController(CreditorTitlesUseCases titles, CreditorReadLimiter limiter) {
        this.titles = titles;
        this.limiter = limiter;
    }

    @PostMapping(path = "/search", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<TitleList> search(@Valid @RequestBody SearchRequest request, HttpServletResponse http) {
        limiter.acquire("title_search", CreditorReadLimiter.READ_LIMIT_PER_MINUTE, http);
        return noStore(titles.search(new TitleSearchQuery(request.term(), request.portfolioId(), request.situation(),
                request.cursor())));
    }

    @GetMapping("/portfolios")
    ResponseEntity<List<Portfolio>> portfolios(HttpServletResponse http) {
        limiter.acquire("title_portfolios", CreditorReadLimiter.READ_LIMIT_PER_MINUTE, http);
        return noStore(titles.portfolios());
    }

    @GetMapping("/{titleId}")
    ResponseEntity<TitleDetail> title(@PathVariable UUID titleId, HttpServletResponse http) {
        limiter.acquire("title_detail", CreditorReadLimiter.TITLE_DETAIL_LIMIT_PER_MINUTE, http);
        return noStore(titles.title(titleId));
    }

    @PostMapping("/{titleId}/debtor-name")
    ResponseEntity<DebtorName> debtorName(@PathVariable UUID titleId, HttpServletResponse http) {
        limiter.acquire("debtor_name", CreditorReadLimiter.READ_LIMIT_PER_MINUTE, http);
        return noStore(titles.debtorName(titleId));
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    /**
     * @param term      número do título ou do contrato no credor (exato)
     * @param situation código da situação (filtro sobre a página)
     * @param cursor    devolvido pela página anterior
     */
    record SearchRequest(@NotBlank @Size(max = 80) String term, UUID portfolioId,
                         @Size(max = 30) String situation, @Size(max = 200) String cursor) {
    }
}
