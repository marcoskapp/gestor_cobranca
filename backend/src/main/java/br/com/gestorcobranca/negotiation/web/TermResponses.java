package br.com.gestorcobranca.negotiation.web;

import br.com.gestorcobranca.negotiation.application.port.in.ProposalUseCases.TermContent;
import br.com.gestorcobranca.negotiation.application.port.in.AgreementTermPreviewUseCases.TermPreview;
import br.com.gestorcobranca.negotiation.application.port.in.AgreementTermTemplateUseCases.PreviewFile;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.nio.charset.StandardCharsets;

/** Resposta de download do termo de acordo (PDF, sem cache, com o SHA-256 em cabeçalho). */
final class TermResponses {

    /** Resumo do termo da prévia, a devolver no aceite. */
    static final String TERM_VERSION_HEADER = "X-Term-Version";
    static final String TERM_MODEL_HEADER = "X-Term-Model";

    private TermResponses() {
    }

    /** Prévia do termo (PDF em memória, sem cache, com o resumo a devolver no aceite). */
    static ResponseEntity<byte[]> preview(TermPreview preview) {
        return pdf(preview.fileName(), preview.content())
                .header(TERM_VERSION_HEADER, preview.termVersion())
                .header(TERM_MODEL_HEADER, preview.model())
                .body(preview.content());
    }

    /** PDF gerado em memória (prévia do modelo). */
    static ResponseEntity<byte[]> file(PreviewFile file) {
        return pdf(file.fileName(), file.content()).body(file.content());
    }

    private static ResponseEntity.BodyBuilder pdf(String fileName, byte[] content) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline()
                        .filename(fileName, StandardCharsets.UTF_8).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .contentType(MediaType.APPLICATION_PDF)
                .contentLength(content.length);
    }

    static ResponseEntity<InputStreamResource> of(TermContent term) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(term.fileName(), StandardCharsets.UTF_8).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header("X-Content-SHA256", term.sha256())
                .contentType(MediaType.APPLICATION_PDF);
        if (term.size() >= 0) {
            builder.contentLength(term.size());
        }
        return builder.body(new InputStreamResource(term.content()));
    }
}
