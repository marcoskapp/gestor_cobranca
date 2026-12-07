package br.com.gestorcobranca.creditorrequest.web;

import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorRequestDeskUseCases;
import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorRequestDeskUseCases.DeskConversation;
import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorRequestDeskUseCases.DocumentContent;
import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorRequestDeskUseCases.QueueItem;
import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorRequestDeskUseCases.RequestQuery;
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
 * Mensagens do credor na assessoria (fase C2): conversa na ficha da contestação, resposta, juntada como evidência e a
 * fila "Mensagens dos credores". Nunca serve o portal do credor ({@code ArchitectureTest}). Permissão e escopo são
 * conferidos de novo no caso de uso; respostas com o texto do credor sem cache.
 */
@RestController
@RequestMapping(ApiPaths.V1 + "/creditor-requests")
@PreAuthorize(CreditorRequestController.WORK)
class CreditorRequestController {

    static final String WORK = "hasAuthority('DISPUTE_MANAGE') or hasAuthority('DISPUTE_WORK')";

    private final CreditorRequestDeskUseCases desk;

    CreditorRequestController(CreditorRequestDeskUseCases desk) {
        this.desk = desk;
    }

    @GetMapping
    PageResponse<QueueItem> search(@RequestParam(required = false) String situation,
                                   @RequestParam(required = false) UUID creditorId,
                                   @RequestParam(defaultValue = "false") boolean mine,
                                   @RequestParam(defaultValue = "false") boolean overdue,
                                   @RequestParam(required = false) Integer page,
                                   @RequestParam(required = false) Integer size) {
        return desk.search(new RequestQuery(situation, creditorId, mine, overdue), PageQuery.of(page, size));
    }

    @GetMapping("/disputes/{disputeId}")
    ResponseEntity<DeskConversation> ofDispute(@PathVariable UUID disputeId) {
        return noStore(desk.conversationOfDispute(disputeId));
    }

    @PostMapping(path = "/{requestId}/replies", consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<DeskConversation> reply(@PathVariable UUID requestId, @Valid @RequestBody ReplyRequest request) {
        return noStore(desk.reply(requestId, request.text()));
    }

    @PostMapping("/{requestId}/documents/{documentId}/attach")
    ResponseEntity<DeskConversation> attach(@PathVariable UUID requestId, @PathVariable UUID documentId) {
        return noStore(desk.attachAsEvidence(requestId, documentId));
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
                // liberado sem verificação de vírus (verificação desligada): a tela destaca (RC-10)
                .header("X-Content-Not-Scanned", String.valueOf(file.notScanned()))
                .contentType(MediaType.parseMediaType(file.contentType()))
                .contentLength(file.size())
                .body(new InputStreamResource(file.content()));
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store").body(body);
    }

    record ReplyRequest(@NotNull @Size(max = 8000) String text) {
    }
}
