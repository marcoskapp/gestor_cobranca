package br.com.gestorcobranca.creditorportal.web;

import br.com.gestorcobranca.creditorportal.application.port.in.CreditorDisputeMessagesUseCases;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorDisputeMessagesUseCases.MessageDocumentContent;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorDisputeMessagesUseCases.MessageUpload;
import br.com.gestorcobranca.creditorportal.application.port.in.CreditorDisputeMessagesUseCases.MessagesView;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.web.ApiPaths;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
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
import java.util.regex.Pattern;

/**
 * Mensagens da contestação no portal do credor (fase C2, ADR 0016). Só o ator {@code CREDITOR}; ler exige a visão
 * geral do portal (no caso de uso) e enviar exige {@code CREDITOR_DISPUTE_RESPOND} antes de gastar o limite. Contestação
 * de outro credor, inexistente ou sem pedido ao credor → o mesmo 404; encerrada → 409 (só depois de visível).
 */
@RestController
@RequestMapping(ApiPaths.CREDITOR + "/disputes/{disputeId}/messages")
@PreAuthorize("hasAuthority('ACTOR_CREDITOR')")
class CreditorDisputeMessageController {

    /** Leituras da conversa por pessoa e minuto (a tela relê depois de cada envio). */
    static final int READ_LIMIT_PER_MINUTE = CreditorReadLimiter.AWAITING_LIMIT_PER_MINUTE;
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9._:-]{8,80}");

    private final CreditorDisputeMessagesUseCases messages;
    private final CreditorUploadLimiter uploadLimiter;
    private final CreditorReadLimiter readLimiter;

    CreditorDisputeMessageController(CreditorDisputeMessagesUseCases messages, CreditorUploadLimiter uploadLimiter,
                                     CreditorReadLimiter readLimiter) {
        this.messages = messages;
        this.uploadLimiter = uploadLimiter;
        this.readLimiter = readLimiter;
    }

    @GetMapping
    ResponseEntity<MessagesView> list(@PathVariable UUID disputeId, HttpServletResponse http) {
        readLimiter.acquire("dispute_messages", READ_LIMIT_PER_MINUTE, http);
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store").body(messages.messages(disputeId));
    }

    /**
     * Mensagem do credor. Partes: {@code message} (JSON com o texto) e {@code files} (até 5 PDF, PNG ou JPEG de até 10
     * MB cada; o tipo é conferido pelo conteúdo e os documentos passam pela quarentena antes de chegar à assessoria).
     * {@code Idempotency-Key} obrigatória: a repetição devolve a conversa sem gravar de novo.
     */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('ACTOR_CREDITOR') and hasAuthority('CREDITOR_DISPUTE_RESPOND')")
    ResponseEntity<MessagesView> send(@PathVariable UUID disputeId,
                                      @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
                                      @Valid @RequestPart("message") MessageRequest request,
                                      @RequestPart(name = "files", required = false) List<MultipartFile> files,
                                      HttpServletResponse http) {
        // conta a tentativa antes de qualquer checagem: envio recusado também gasta o limite (SEG-F01)
        uploadLimiter.acquire("dispute_message", http);
        if (idempotencyKey == null || !IDEMPOTENCY_KEY.matcher(idempotencyKey).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key obrigatória (8 a 80 caracteres)");
        }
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
        List<MessageUpload> uploads = new ArrayList<>();
        for (MultipartFile f : parts) {
            try {
                uploads.add(new MessageUpload(f.getOriginalFilename(), f.getInputStream()));
            } catch (IOException e) {
                throw new UncheckedIOException("Falha ao ler o arquivo enviado", e);
            }
        }
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(messages.send(disputeId, request.text(), uploads, idempotencyKey));
    }

    /** Download de documento já verificado, com registro no log de acesso; o SHA-256 vai no cabeçalho. */
    @GetMapping("/documents/{documentId}/content")
    ResponseEntity<InputStreamResource> download(@PathVariable UUID disputeId, @PathVariable UUID documentId,
                                                 HttpServletResponse http) {
        readLimiter.acquire("dispute_message_download", CreditorReadLimiter.DOWNLOAD_LIMIT_PER_MINUTE, http);
        MessageDocumentContent file = messages.download(disputeId, documentId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(downloadName(file), StandardCharsets.UTF_8).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header("X-Content-SHA256", file.sha256())
                .contentType(MediaType.parseMediaType(file.contentType()))
                .contentLength(file.size())
                .body(new InputStreamResource(file.content()));
    }

    /**
     * Nome neutro no download do portal, pelo tipo (decisão 2070): o nome original pode trazer nome ou CPF do devedor
     * e não sai da assessoria no arquivo salvo pelo credor.
     */
    static String downloadName(MessageDocumentContent file) {
        String type = file.contentType() == null ? "" : file.contentType();
        return switch (type) {
            case "application/pdf" -> "documento.pdf";
            case "image/png" -> "documento.png";
            case "image/jpeg" -> "documento.jpg";
            default -> "documento";
        };
    }

    /** O texto é conferido no caso de uso (até 4.000 caracteres depois de normalizado). */
    record MessageRequest(@NotNull @Size(max = 8000) String text) {
    }
}
