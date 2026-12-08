package br.com.gestorcobranca.creditorportal.web;

import br.com.gestorcobranca.creditorportal.application.port.in.CreditorInstructionsPortalUseCases;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorInstructionsPortalUseCases.DocumentContent;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorInstructionsPortalUseCases.OpenCommand;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorInstructionsPortalUseCases.RequestDetail;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorInstructionsPortalUseCases.RequestItem;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorInstructionsPortalUseCases.SuspendCommand;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorInstructionsPortalUseCases.Upload;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.paging.PageResponse;
import br.com.gestorcobranca.shared.storage.StorageKeys;
import br.com.gestorcobranca.shared.web.ApiPaths;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.core.io.InputStreamResource;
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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Instruções à assessoria e "Meus pedidos" no portal do credor (Portal 3, ADR 0018). Só o ator {@code CREDITOR}; ler
 * exige a visão geral do portal (no caso de uso); enviar exige {@code CREDITOR_REQUEST_SEND} e suspender
 * {@code CREDITOR_TITLE_SUSPEND} antes de gastar o limite. Envio e suspensão contam no limite por pessoa e minuto antes
 * de qualquer checagem (SEG-F01); {@code Idempotency-Key} obrigatória. Pedido ou título de outro credor → 404.
 */
@RestController
@RequestMapping(ApiPaths.CREDITOR)
@PreAuthorize("hasAuthority('ACTOR_CREDITOR')")
class CreditorInstructionPortalController {

    private static final java.util.regex.Pattern IDEMPOTENCY_KEY =
            java.util.regex.Pattern.compile("[A-Za-z0-9._:-]{8,80}");

    private final CreditorInstructionsPortalUseCases instructions;
    private final CreditorUploadLimiter uploadLimiter;
    private final CreditorReadLimiter readLimiter;

    CreditorInstructionPortalController(CreditorInstructionsPortalUseCases instructions,
                                        CreditorUploadLimiter uploadLimiter, CreditorReadLimiter readLimiter) {
        this.instructions = instructions;
        this.uploadLimiter = uploadLimiter;
        this.readLimiter = readLimiter;
    }

    /** Suspende a cobrança do título na hora (confirmação + MFA no corpo). */
    @PostMapping(path = "/titles/{titleId}/suspension", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAuthority('ACTOR_CREDITOR') and hasAuthority('CREDITOR_TITLE_SUSPEND')")
    ResponseEntity<RequestDetail> suspendTitle(@PathVariable UUID titleId,
                                               @RequestHeader(name = "Idempotency-Key", required = false) String key,
                                               @Valid @RequestBody SuspendRequest request, HttpServletResponse http) {
        uploadLimiter.acquire("title_suspension", http);
        requireKey(key);
        return noStore(instructions.suspendTitle(titleId, command(request), key));
    }

    /** Suspende a cobrança do devedor na carteira do título (o caso ativo; o credor nunca recebe o id do caso). */
    @PostMapping(path = "/titles/{titleId}/case-suspension", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasAuthority('ACTOR_CREDITOR') and hasAuthority('CREDITOR_TITLE_SUSPEND')")
    ResponseEntity<RequestDetail> suspendCase(@PathVariable UUID titleId,
                                              @RequestHeader(name = "Idempotency-Key", required = false) String key,
                                              @Valid @RequestBody SuspendRequest request, HttpServletResponse http) {
        uploadLimiter.acquire("case_suspension", http);
        requireKey(key);
        return noStore(instructions.suspendCase(titleId, command(request), key));
    }

    /** @param tab AWAITING_YOU, IN_PROGRESS ou DONE */
    @GetMapping("/requests")
    ResponseEntity<PageResponse<RequestItem>> list(@RequestParam(defaultValue = "IN_PROGRESS") String tab,
                                                   @RequestParam(defaultValue = "false") boolean mine,
                                                   @RequestParam(required = false) Integer page,
                                                   @RequestParam(required = false) Integer size,
                                                   HttpServletResponse http) {
        readLimiter.acquire("requests", CreditorReadLimiter.READ_LIMIT_PER_MINUTE, http);
        return noStore(instructions.list(tab, mine, page, size));
    }

    /** Pedido aberto do mesmo tema e local (aviso de duplicado); 204 se não houver. */
    @GetMapping("/requests/similar")
    ResponseEntity<RequestItem> similar(@RequestParam String theme, @RequestParam String location,
                                        @RequestParam(required = false) UUID titleId,
                                        @RequestParam(required = false) UUID portfolioId, HttpServletResponse http) {
        readLimiter.acquire("requests_similar", CreditorReadLimiter.READ_LIMIT_PER_MINUTE, http);
        return instructions.similarOpen(theme, location, titleId, portfolioId)
                .map(CreditorInstructionPortalController::noStore)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @GetMapping("/requests/{requestId}")
    ResponseEntity<RequestDetail> detail(@PathVariable UUID requestId, HttpServletResponse http) {
        readLimiter.acquire("request_detail", CreditorReadLimiter.AWAITING_LIMIT_PER_MINUTE, http);
        return noStore(instructions.detail(requestId));
    }

    /**
     * Nova instrução. Partes: {@code request} (JSON) e {@code files} (até 5 PDF, PNG ou JPEG de até 10 MB, pela
     * quarentena).
     */
    @PostMapping(path = "/requests", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('ACTOR_CREDITOR') and hasAuthority('CREDITOR_REQUEST_SEND')")
    ResponseEntity<RequestDetail> open(@RequestHeader(name = "Idempotency-Key", required = false) String key,
                                       @Valid @RequestPart("request") OpenRequest request,
                                       @RequestPart(name = "files", required = false) List<MultipartFile> files,
                                       HttpServletResponse http) {
        uploadLimiter.acquire("request_open", http);
        requireKey(key);
        return ResponseEntity.status(HttpStatus.CREATED).header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(instructions.open(new OpenCommand(request.theme(), request.location(), request.titleId(),
                        request.portfolioId(), request.text()), uploads(files), key));
    }

    @PostMapping(path = "/requests/{requestId}/messages", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('ACTOR_CREDITOR') and hasAuthority('CREDITOR_REQUEST_SEND')")
    ResponseEntity<RequestDetail> reply(@PathVariable UUID requestId,
                                        @RequestHeader(name = "Idempotency-Key", required = false) String key,
                                        @Valid @RequestPart("message") MessageRequest request,
                                        @RequestPart(name = "files", required = false) List<MultipartFile> files,
                                        HttpServletResponse http) {
        uploadLimiter.acquire("request_message", http);
        requireKey(key);
        return noStore(instructions.reply(requestId, request.text(), uploads(files), key));
    }

    @GetMapping("/requests/{requestId}/documents/{documentId}/content")
    ResponseEntity<InputStreamResource> download(@PathVariable UUID requestId, @PathVariable UUID documentId,
                                                 HttpServletResponse http) {
        readLimiter.acquire("request_download", CreditorReadLimiter.DOWNLOAD_LIMIT_PER_MINUTE, http);
        DocumentContent file = instructions.download(requestId, documentId);
        String name = file.fileName() == null ? "documento" : StorageKeys.sanitize(file.fileName());
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(name.isBlank() ? "documento" : name, StandardCharsets.UTF_8).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header("X-Content-SHA256", file.sha256())
                .contentType(MediaType.parseMediaType(file.contentType()))
                .contentLength(file.size())
                .body(new InputStreamResource(file.content()));
    }

    private static void requireKey(String key) {
        if (key == null || !IDEMPOTENCY_KEY.matcher(key).matches()) {
            // antes da verificação do código: chave inválida nunca registra MFA_SUCCESS de uma ação que não acontece
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key obrigatória (8 a 80 caracteres)");
        }
    }

    private static SuspendCommand command(SuspendRequest r) {
        return new SuspendCommand(r.reasonCode(), r.note(), r.code());
    }

    private static List<Upload> uploads(List<MultipartFile> files) {
        List<MultipartFile> parts = files == null ? List.of() : files.stream().filter(Objects::nonNull).toList();
        if (parts.size() > CreditorDisputeController.MAX_DOCUMENTS) {
            throw new BusinessRuleException("creditor_request.too_many_documents",
                    "No máximo %d documentos por mensagem".formatted(CreditorDisputeController.MAX_DOCUMENTS));
        }
        if (parts.stream().anyMatch(MultipartFile::isEmpty)) {
            throw new BusinessRuleException("creditor_request.document_empty", "Um dos documentos está vazio");
        }
        if (parts.stream().anyMatch(f -> f.getSize() > CreditorDisputeController.MAX_DOCUMENT_BYTES)) {
            throw new BusinessRuleException("creditor_request.document_too_large", "Cada documento pode ter até 10 MB");
        }
        List<Upload> uploads = new ArrayList<>();
        for (MultipartFile f : parts) {
            try {
                uploads.add(new Upload(f.getOriginalFilename(), f.getInputStream()));
            } catch (IOException e) {
                throw new UncheckedIOException("Falha ao ler o arquivo enviado", e);
            }
        }
        return uploads;
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store").body(body);
    }

    /** O texto é conferido no caso de uso (até 4.000 caracteres depois de normalizado). */
    record SuspendRequest(@NotBlank @Size(max = 30) String reasonCode, @Size(max = 8000) String note,
                          @NotBlank @Pattern(regexp = "\\d{6}") String code) {
    }

    record OpenRequest(@NotBlank @Size(max = 30) String theme, @NotBlank @Size(max = 20) String location,
                       UUID titleId, UUID portfolioId, @NotNull @Size(max = 8000) String text) {
    }

    record MessageRequest(@NotNull @Size(max = 8000) String text) {
    }
}
