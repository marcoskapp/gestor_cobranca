package br.com.gestorcobranca.portal.web;

import br.com.gestorcobranca.portal.application.port.in.PortalSelfServiceUseCases.TermPreviewCommand;
import br.com.gestorcobranca.portal.application.port.in.PortalSelfServiceUseCases.TermPreviewFile;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import java.nio.charset.StandardCharsets;
import br.com.gestorcobranca.portal.application.port.in.PortalAccessUseCases.SessionGrant;
import br.com.gestorcobranca.portal.application.port.in.PortalSelfServiceUseCases;
import br.com.gestorcobranca.portal.application.port.in.PortalSelfServiceUseCases.AcceptCommand;
import br.com.gestorcobranca.portal.application.port.in.PortalSelfServiceUseCases.AcceptanceResult;
import br.com.gestorcobranca.portal.application.port.in.PortalSelfServiceUseCases.AgreementDetail;
import br.com.gestorcobranca.portal.application.port.in.PortalSelfServiceUseCases.AgreementSummary;
import br.com.gestorcobranca.portal.application.port.in.PortalSelfServiceUseCases.DebtsView;
import br.com.gestorcobranca.portal.application.port.in.PortalSelfServiceUseCases.DeclareRepresentativeCommand;
import br.com.gestorcobranca.portal.application.port.in.PortalSelfServiceUseCases.RepresentativeView;
import br.com.gestorcobranca.portal.application.port.in.PortalSelfServiceUseCases.OffersView;
import br.com.gestorcobranca.portal.application.port.in.PortalSelfServiceUseCases.ProductClaimCommand;
import br.com.gestorcobranca.portal.application.port.in.PortalSelfServiceUseCases.PixView;
import br.com.gestorcobranca.portal.application.port.in.PortalSelfServiceUseCases.ServiceRequestCommand;
import br.com.gestorcobranca.portal.application.port.in.PortalSelfServiceUseCases.ServiceRequestView;
import br.com.gestorcobranca.portal.application.port.in.PortalSelfServiceUseCases.SimulateCommand;
import br.com.gestorcobranca.portal.application.port.in.PortalSelfServiceUseCases.TermFile;
import br.com.gestorcobranca.portal.application.port.in.PortalSessionUseCases;
import br.com.gestorcobranca.portal.application.port.in.PortalSessionUseCases.SessionView;
import br.com.gestorcobranca.shared.web.ApiPaths;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Pattern;

/**
 * API do devedor autenticado no portal ({@code /api/portal/v1/me}, token do portal, ator
 * {@code DEBTOR}). Nenhum endpoint recebe o id do devedor: é sempre o da sessão.
 */
@RestController
@RequestMapping(ApiPaths.PORTAL + "/me")
@PreAuthorize("hasAuthority('ACTOR_DEBTOR')")
class PortalSelfServiceController {

    private final PortalSessionUseCases session;
    private final PortalSelfServiceUseCases selfService;
    private final PortalRefreshCookie refreshCookie;

    PortalSelfServiceController(PortalSessionUseCases session, PortalSelfServiceUseCases selfService,
                                PortalRefreshCookie refreshCookie) {
        this.session = session;
        this.selfService = selfService;
        this.refreshCookie = refreshCookie;
    }

    record PrivacyRequest(@Min(1) int noticeVersion) {
    }

    record SimulateRequest(@Min(1) @Max(12) int installments, @DecimalMin("0.01") BigDecimal downPayment,
                           LocalDate firstDueDate) {
    }

    record AcceptRequest(@NotNull UUID simulationId, @Min(0) @Max(99) int level, @Min(1) @Max(12) int installments,
                         @DecimalMin("0.01") BigDecimal downPayment, LocalDate firstDueDate, boolean termsAccepted,
                         @Size(max = 20) String preferredChannel,
                         @NotBlank @Pattern(regexp = "[0-9a-f]{64}") String termVersion) {
    }

    record TermPreviewRequest(@NotNull UUID simulationId, @Min(0) @Max(99) int level,
                              @Min(1) @Max(12) int installments, @DecimalMin("0.01") BigDecimal downPayment,
                              LocalDate firstDueDate) {
    }

    record RepresentativeRequest(@NotBlank @Size(max = 20) String cpf, @NotBlank @Size(max = 200) String name) {
    }

    record ServiceRequestBody(@NotBlank @Size(max = 20) String reason, @NotBlank @Size(max = 20) String preferredChannel,
                              UUID portfolioId, @Size(max = 500) String note, @Size(max = 20) String disputeType,
                              @Valid ProductClaimBody product) {
    }

    record ProductClaimBody(@Size(max = 60) String invoiceNumber, LocalDate receivedOn,
                            @Size(max = 20) @Pattern(regexp = "RETURN|EXCHANGE|REPAIR|DISCOUNT") String request,
                            @Positive
                            @Digits(integer = 13, fraction = 2) BigDecimal amount) {
    }

    @GetMapping("/session")
    ResponseEntity<SessionView> current() {
        return noStore(session.current());
    }

    @PostMapping("/session/refresh")
    ResponseEntity<SessionGrant> refresh() {
        return noStore(session.refresh());
    }

    /**
     * Saída: encerra a sessão (o que apaga o token de renovação no servidor) e apaga o cookie no caminho do portal da
     * sessão — o endereço vem do servidor, nunca da requisição. O {@code Set-Cookie} vale mesmo fora do caminho do cookie.
     */
    @PostMapping("/session/logout")
    ResponseEntity<Void> logout() {
        String slug = session.logout();
        ResponseEntity.HeadersBuilder<?> builder = ResponseEntity.noContent();
        refreshCookie.clear(slug).ifPresent(c -> builder.header(HttpHeaders.SET_COOKIE, c));
        return builder.build();
    }

    @PostMapping("/session/privacy")
    ResponseEntity<SessionView> acknowledgePrivacy(@Valid @RequestBody PrivacyRequest body) {
        return noStore(session.acknowledgePrivacy(body.noticeVersion()));
    }

    @GetMapping("/debts")
    ResponseEntity<DebtsView> debts() {
        return noStore(selfService.debts());
    }

    @GetMapping("/portfolios/{portfolioId}/offers")
    ResponseEntity<OffersView> offers(@PathVariable UUID portfolioId) {
        return noStore(selfService.offers(portfolioId));
    }

    @PostMapping("/portfolios/{portfolioId}/simulations")
    ResponseEntity<OffersView> simulate(@PathVariable UUID portfolioId, @Valid @RequestBody SimulateRequest body) {
        return noStore(selfService.simulate(portfolioId, new SimulateCommand(body.installments(), body.downPayment(),
                body.firstDueDate())));
    }

    @PostMapping("/agreements")
    ResponseEntity<AcceptanceResult> accept(@Valid @RequestBody AcceptRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(selfService.accept(new AcceptCommand(body.simulationId(), body.level(), body.installments(),
                        body.downPayment(), body.firstDueDate(), body.termsAccepted(), body.preferredChannel(),
                        body.termVersion())));
    }

    /** Termo completo da condição escolhida (prévia), antes do "Li e aceito"; X-Term-Version vai no aceite. */
    @PostMapping("/agreements/term-preview")
    ResponseEntity<byte[]> termPreview(@Valid @RequestBody TermPreviewRequest body) {
        TermPreviewFile file = selfService.previewTerm(new TermPreviewCommand(body.simulationId(), body.level(),
                body.installments(), body.downPayment(), body.firstDueDate()));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline()
                        .filename(file.fileName(), StandardCharsets.UTF_8).build().toString())
                .header("X-Term-Version", file.termVersion())
                .contentType(MediaType.APPLICATION_PDF)
                .body(file.content());
    }

    /** Quem negocia pela empresa (devedor pessoa jurídica). */
    @GetMapping("/representative")
    ResponseEntity<RepresentativeView> representative() {
        return noStore(selfService.representative());
    }

    /** CPF e nome de quem negocia pela empresa: mesma resposta quando confere e quando não confere. */
    @PostMapping("/representative")
    ResponseEntity<RepresentativeView> declareRepresentative(@Valid @RequestBody RepresentativeRequest body) {
        return noStore(selfService.declareRepresentative(new DeclareRepresentativeCommand(body.cpf(), body.name())));
    }

    @GetMapping("/agreements")
    ResponseEntity<List<AgreementSummary>> agreements() {
        return noStore(selfService.agreements());
    }

    @GetMapping("/agreements/{agreementId}")
    ResponseEntity<AgreementDetail> agreement(@PathVariable UUID agreementId) {
        return noStore(selfService.agreement(agreementId));
    }

    @PostMapping("/agreements/{agreementId}/installments/{installmentId}/pix")
    ResponseEntity<PixView> pix(@PathVariable UUID agreementId, @PathVariable UUID installmentId) {
        return noStore(selfService.pix(agreementId, installmentId));
    }

    @GetMapping("/agreements/{agreementId}/term")
    ResponseEntity<InputStreamResource> term(@PathVariable UUID agreementId) {
        TermFile term = selfService.term(agreementId);
        ResponseEntity.BodyBuilder response = ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(term.fileName(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-SHA256", term.sha256());
        if (term.size() >= 0) {
            response.contentLength(term.size());
        }
        return response.body(new InputStreamResource(term.content()));
    }

    @PostMapping("/service-requests")
    ResponseEntity<ServiceRequestView> requestService(@Valid @RequestBody ServiceRequestBody body) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(selfService.requestService(new ServiceRequestCommand(body.reason(), body.preferredChannel(),
                        body.portfolioId(), body.note(), body.disputeType(),
                        body.product() == null ? null : new ProductClaimCommand(body.product().invoiceNumber(),
                                body.product().receivedOn(), body.product().request(), body.product().amount()))));
    }

    @GetMapping("/service-requests")
    ResponseEntity<List<ServiceRequestView>> serviceRequests() {
        return noStore(selfService.serviceRequests());
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
