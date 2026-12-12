package br.com.gestorcobranca.creditorrequest.web;

import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorRequestDeskUseCases;
import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorRequestDeskUseCases.DeskConversation;
import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorRequestDeskUseCases.DocumentContent;
import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorRequestDeskUseCases.DocumentUpload;
import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorRequestDeskUseCases.QueueItem;
import br.com.gestorcobranca.creditorrequest.application.port.in.CreditorRequestDeskUseCases.RequestQuery;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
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
    static final int MAX_DOCUMENTS = 5;
    static final long MAX_DOCUMENT_BYTES = 10L * 1024 * 1024;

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

    /**
     * Resposta da assessoria (decisão 1893 revista). Partes: {@code message} (JSON com o texto) e {@code files} (até 5
     * PDF, PNG ou JPEG de até 10 MB cada; tipo conferido pelo conteúdo, quarentena antes de chegar ao credor).
     * {@code Idempotency-Key} obrigatória. O corpo inteiro é limitado antes da leitura ({@link ReplySizeFilter}).
     */
    @PostMapping(path = "/{requestId}/replies", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<DeskConversation> reply(@PathVariable UUID requestId,
                                           @RequestHeader(name = "Idempotency-Key", required = false)
                                           String idempotencyKey,
                                           @Valid @RequestPart("message") ReplyRequest request,
                                           @RequestPart(name = "files", required = false) List<MultipartFile> files) {
        List<MultipartFile> parts = files == null ? List.of() : files.stream().filter(Objects::nonNull).toList();
        if (parts.size() > MAX_DOCUMENTS) {
            throw new BusinessRuleException("creditor_request.too_many_documents",
                    "No máximo %d documentos por mensagem".formatted(MAX_DOCUMENTS));
        }
        if (parts.stream().anyMatch(MultipartFile::isEmpty)) {
            throw new BusinessRuleException("creditor_request.document_empty", "Um dos documentos está vazio");
        }
        if (parts.stream().anyMatch(f -> f.getSize() > MAX_DOCUMENT_BYTES)) {
            throw new BusinessRuleException("creditor_request.document_too_large", "Cada documento pode ter até 10 MB");
        }
        List<DocumentUpload> uploads = new ArrayList<>();
        for (MultipartFile f : parts) {
            try {
                uploads.add(new DocumentUpload(f.getOriginalFilename(), f.getContentType(), f.getSize(),
                        f.getInputStream()));
            } catch (IOException e) {
                throw new UncheckedIOException("Falha ao ler o arquivo enviado", e);
            }
        }
        return noStore(desk.reply(requestId, request.text(), uploads, idempotencyKey));
    }

    @PostMapping("/{requestId}/documents/{documentId}/attach")
    ResponseEntity<DeskConversation> attach(@PathVariable UUID requestId, @PathVariable UUID documentId) {
        return noStore(desk.attachAsEvidence(requestId, documentId));
    }

    @GetMapping("/{requestId}/documents/{documentId}/content")
    ResponseEntity<InputStreamResource> download(@PathVariable UUID requestId, @PathVariable UUID documentId) {
        DocumentContent file = desk.openDocument(requestId, documentId);
        String name = downloadName(file.fileName(), file.contentType());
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

    /** Nome do anexo saneado; sem o nome original (esquecido na anonimização), um nome neutro com a extensão do tipo. */
    static String downloadName(String fileName, String contentType) {
        String name = fileName == null ? "" : StorageKeys.sanitize(fileName);
        if (!name.isBlank()) {
            return name;
        }
        return switch (contentType == null ? "" : contentType) {
            case "application/pdf" -> "documento.pdf";
            case "image/png" -> "documento.png";
            case "image/jpeg" -> "documento.jpg";
            default -> "documento";
        };
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store").body(body);
    }

    record ReplyRequest(@NotNull @Size(max = 8000) String text) {
    }
}
