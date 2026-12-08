package br.com.gestorcobranca.creditorrequest.web;

import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorInstructionDeskUseCases;
import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorInstructionDeskUseCases.InstructionQuery;
import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorInstructionDeskUseCases.InstructionRow;
import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorInstructionDeskUseCases.InstructionView;
import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorRequestDeskUseCases.DocumentContent;
import br.com.gestorcobranca.shared.paging.PageQuery;
import br.com.gestorcobranca.shared.paging.PageResponse;
import br.com.gestorcobranca.shared.storage.StorageKeys;
import br.com.gestorcobranca.shared.web.ApiPaths;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Instruções do credor na assessoria (Portal 3, ADR 0018): a central "Pedidos dos credores", a ficha e as ações. Ao
 * lado das rotas da contestação (C2) em {@code /creditor-requests}, num caminho próprio ({@code /instructions}) porque
 * a regra de acesso é outra: aqui o {@code RequestRouting} decide no caso de uso; o {@code @PreAuthorize} só barra
 * quem não tem nenhuma permissão de pedido. Respostas com o texto do credor sem cache.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/creditor-requests/instructions")
@PreAuthorize(CreditorInstructionController.ANY)
class CreditorInstructionController {

    static final String ANY = "hasAnyAuthority('CASE_WORK', 'CASE_MANAGE', 'DEBT_TITLE_MANAGE', 'PORTFOLIO_MANAGE', "
            + "'VULNERABILITY_SENSITIVE_VIEW', 'CREDITOR_REQUEST_MANAGE')";

    private final CreditorInstructionDeskUseCases desk;

    CreditorInstructionController(CreditorInstructionDeskUseCases desk) {
        this.desk = desk;
    }

    @GetMapping
    PageResponse<InstructionRow> search(@RequestParam(required = false) String theme,
                                        @RequestParam(required = false) String location,
                                        @RequestParam(required = false) String situation,
                                        @RequestParam(required = false) UUID creditorId,
                                        @RequestParam(defaultValue = "false") boolean mine,
                                        @RequestParam(defaultValue = "false") boolean overdue,
                                        @RequestParam(required = false) Integer page,
                                        @RequestParam(required = false) Integer size) {
        return desk.search(new InstructionQuery(theme, location, situation, creditorId, mine, overdue),
                PageQuery.of(page, size));
    }

    @GetMapping("/{requestId}")
    ResponseEntity<InstructionView> detail(@PathVariable UUID requestId) {
        return noStore(desk.detail(requestId));
    }

    @PostMapping("/{requestId}/take")
    ResponseEntity<InstructionView> take(@PathVariable UUID requestId) {
        return noStore(desk.take(requestId));
    }

    @PostMapping("/{requestId}/acknowledge")
    ResponseEntity<InstructionView> acknowledge(@PathVariable UUID requestId) {
        return noStore(desk.acknowledge(requestId));
    }

    @PostMapping(path = "/{requestId}/complete", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<InstructionView> complete(@PathVariable UUID requestId,
                                             @Valid @RequestBody CompleteRequest request) {
        return noStore(desk.complete(requestId, request.effectReference(), request.answer()));
    }

    @PostMapping(path = "/{requestId}/decline", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<InstructionView> decline(@PathVariable UUID requestId, @Valid @RequestBody DeclineRequest request) {
        return noStore(desk.decline(requestId, request.reason()));
    }

    /** 200 com a ficha; 204 quando a reclassificação tirou o pedido da visão de quem reclassificou (decisão 1954). */
    @PostMapping(path = "/{requestId}/reclassify", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<InstructionView> reclassify(@PathVariable UUID requestId,
                                               @Valid @RequestBody ReclassifyRequest request) {
        return desk.reclassify(requestId, request.theme()).map(CreditorInstructionController::noStore)
                .orElseGet(() -> ResponseEntity.noContent().header(HttpHeaders.CACHE_CONTROL, "no-store").build());
    }

    /** O link para a ficha do pedido leva a algum lugar para este usuário (decisão 1953); nunca diz se o pedido existe. */
    @GetMapping("/{requestId}/openable")
    ResponseEntity<Openable> openable(@PathVariable UUID requestId) {
        return noStore(new Openable(desk.openable(requestId)));
    }

    @PostMapping(path = "/{requestId}/replies", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<InstructionView> reply(@PathVariable UUID requestId, @Valid @RequestBody ReplyRequest request) {
        return noStore(desk.reply(requestId, request.text(), Boolean.TRUE.equals(request.question())));
    }

    @GetMapping("/{requestId}/documents/{documentId}/content")
    ResponseEntity<InputStreamResource> download(@PathVariable UUID requestId, @PathVariable UUID documentId) {
        DocumentContent file = desk.openDocument(requestId, documentId);
        String name = file.fileName() == null ? "documento" : StorageKeys.sanitize(file.fileName());
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(name, StandardCharsets.UTF_8).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header("X-Content-SHA256", file.sha256())
                .header("X-Content-Not-Scanned", String.valueOf(file.notScanned()))
                .contentType(MediaType.parseMediaType(file.contentType()))
                .contentLength(file.size())
                .body(new InputStreamResource(file.content()));
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store").body(body);
    }

    record CompleteRequest(@Size(max = 80) String effectReference, @Size(max = 8000) String answer) {
    }

    record DeclineRequest(@NotNull @Size(max = 8000) String reason) {
    }

    record ReclassifyRequest(@NotNull @Size(max = 30) String theme) {
    }

    record ReplyRequest(@NotNull @Size(max = 8000) String text, Boolean question) {
    }

    record Openable(boolean openable) {
    }
}
