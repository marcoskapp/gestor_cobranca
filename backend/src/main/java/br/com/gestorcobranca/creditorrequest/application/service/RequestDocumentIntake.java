package br.com.gestorcobranca.creditorrequest.application.service;

import br.com.gestorcobranca.creditorrequest.application.port.in.creditor.CreditorRequestUseCases.DocumentUpload;
import br.com.gestorcobranca.creditorrequest.domain.model.CreditorRequest;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestDocument;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestMessage;
import br.com.gestorcobranca.creditorrequest.domain.repository.RequestDocumentRepository;
import br.com.gestorcobranca.creditorrequest.domain.service.MessageLimits;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.jobs.JobQueue;
import br.com.gestorcobranca.shared.logging.business.BusinessEventLogger;
import br.com.gestorcobranca.shared.logging.business.BusinessEventTypes;
import br.com.gestorcobranca.shared.storage.FileCategory;
import br.com.gestorcobranca.shared.storage.FileSignatures;
import br.com.gestorcobranca.shared.storage.FileStorage;
import br.com.gestorcobranca.shared.storage.FileStorage.StoredFile;
import br.com.gestorcobranca.shared.storage.PdfActiveContent;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * Entrada dos documentos das mensagens do credor (fase C2, reaproveitada pelas instruções do Portal 3): conferência
 * antes de qualquer gravação (tamanho lido, tipo pelo conteúdo, PDF sem conteúdo ativo), gravação na quarentena com nome
 * neutro fora das travas e, já sob a trava, o registro com o job de verificação na mesma transação.
 */
@Component
class RequestDocumentIntake {

    private final RequestDocumentRepository documents;
    private final FileStorage fileStorage;
    private final CreditorRequestFileCleanup fileCleanup;
    private final JobQueue jobQueue;
    private final BusinessEventLogger businessEvents;

    RequestDocumentIntake(RequestDocumentRepository documents, FileStorage fileStorage,
                          CreditorRequestFileCleanup fileCleanup, JobQueue jobQueue,
                          BusinessEventLogger businessEvents) {
        this.documents = documents;
        this.fileStorage = fileStorage;
        this.fileCleanup = fileCleanup;
        this.jobQueue = jobQueue;
        this.businessEvents = businessEvents;
    }

    /** Documento conferido antes de qualquer gravação: tamanho lido (não o declarado), tipo pelo conteúdo, PDF sem ativo. */
    List<Checked> check(List<DocumentUpload> uploads) {
        List<DocumentUpload> all = uploads == null ? List.of() : uploads;
        Guard.require(all.size() <= MessageLimits.DOCUMENTS_PER_MESSAGE, "creditor_request.too_many_documents",
                "No máximo %d documentos por mensagem".formatted(MessageLimits.DOCUMENTS_PER_MESSAGE));
        List<Checked> checked = new ArrayList<>();
        for (DocumentUpload upload : all) {
            Guard.require(upload != null && upload.content() != null, "creditor_request.document_empty",
                    "Um dos documentos está vazio");
            byte[] bytes;
            try {
                bytes = upload.content().readNBytes(Math.toIntExact(MessageLimits.DOCUMENT_MAX_BYTES) + 1);
            } catch (IOException e) {
                throw new UncheckedIOException("Falha ao ler o documento enviado", e);
            }
            Guard.require(bytes.length > 0, "creditor_request.document_empty", "Um dos documentos está vazio");
            Guard.require(bytes.length <= MessageLimits.DOCUMENT_MAX_BYTES, "creditor_request.document_too_large",
                    "Cada documento pode ter até 10 MB");
            String type = FileSignatures.detect(bytes, Math.min(bytes.length, FileSignatures.HEADER_BYTES))
                    .orElseThrow(() -> new BusinessRuleException("creditor_request.document_type_invalid",
                            "Os documentos devem ser PDF, PNG ou JPEG (conferido pelo conteúdo do arquivo)"));
            if ("application/pdf".equals(type)) {
                switch (PdfActiveContent.inspect(bytes)) {
                    case ACTIVE_CONTENT -> throw new BusinessRuleException("creditor_request.document_pdf_active_content",
                            "Um PDF contém JavaScript ou conteúdo ativo e foi recusado por segurança. Gere o arquivo de novo sem scripts (por exemplo, \"imprimir como PDF\")");
                    case UNREADABLE -> throw new BusinessRuleException("creditor_request.document_pdf_unreadable",
                            "Não foi possível abrir um dos PDFs para conferir (protegido por senha ou corrompido). Envie o arquivo sem senha");
                    case SAFE -> {
                        // segue
                    }
                }
            }
            checked.add(new Checked(upload.fileName(), type, bytes, sha256(bytes)));
        }
        return checked;
    }

    /**
     * Grava na quarentena ANTES das travas (decisão 1898), com nome neutro na chave (o nome original, que pode ter nome
     * ou CPF, fica só cifrado no banco); o arquivo sai se a transação for desfeita.
     */
    List<StoredFile> store(List<Checked> files) {
        List<StoredFile> stored = new ArrayList<>();
        for (Checked file : files) {
            StoredFile s = fileStorage.store(FileCategory.QUARANTINE, neutralName(file.contentType()),
                    file.contentType(), new ByteArrayInputStream(file.bytes()), file.bytes().length);
            fileCleanup.deleteOnRollback(s.key());
            stored.add(s);
            Guard.requireState(s.sha256().equals(file.sha256()), "creditor_request.document_changed",
                    "O documento mudou durante o envio. Tente de novo");
        }
        return stored;
    }

    /** Envio recusado ou repetido: os arquivos já gravados saem depois do commit. */
    void discard(List<StoredFile> stored) {
        stored.forEach(s -> fileCleanup.deleteAfterCommit(s.key()));
    }

    /** Registra os documentos da mensagem e agenda a verificação de cada um, na transação do envio. @return ids */
    List<UUID> register(CreditorRequest request, RequestMessage message, List<Checked> files,
                        List<StoredFile> stored) {
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < files.size(); i++) {
            Checked file = files.get(i);
            StoredFile s = stored.get(i);
            RequestDocument doc = documents.save(new RequestDocument(request, message, s.key(), file.fileName(),
                    file.contentType(), s.size(), s.sha256()));
            jobQueue.enqueue(CreditorRequestDocumentScanJob.TYPE,
                    new CreditorRequestDocumentScanJob.Payload(doc.getId()), null,
                    "creditor_request_document_scan:" + doc.getId());
            ids.add(doc.getId());
            businessEvents.log(CreditorRequestEvents.base(BusinessEventTypes.CREDITOR_REQUEST_DOCUMENT_QUARANTINED,
                    request).attr("contentType", doc.getContentType()).attr("size", doc.getSize()));
        }
        return ids;
    }

    static long bytes(List<Checked> files) {
        return files.stream().mapToLong(f -> f.bytes().length).sum();
    }

    static String neutralName(String contentType) {
        return switch (contentType) {
            case "application/pdf" -> "documento.pdf";
            case "image/png" -> "documento.png";
            default -> "documento.jpg";
        };
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    record Checked(String fileName, String contentType, byte[] bytes, String sha256) {
    }
}
