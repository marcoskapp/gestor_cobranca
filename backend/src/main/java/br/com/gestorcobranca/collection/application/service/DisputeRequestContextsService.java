package br.com.gestorcobranca.collection.application.service;

import br.com.gestorcobranca.collection.application.CollectionProperties;
import br.com.gestorcobranca.collection.application.port.in.requests.DisputeRequestContexts;
import br.com.gestorcobranca.collection.domain.model.Dispute;
import br.com.gestorcobranca.collection.domain.model.DisputeAssignmentMode;
import br.com.gestorcobranca.collection.domain.model.DisputeDocumentQuarantine;
import br.com.gestorcobranca.collection.domain.model.DisputeEvidence;
import br.com.gestorcobranca.collection.domain.repository.DisputeDocumentQuarantineRepository;
import br.com.gestorcobranca.collection.domain.repository.DisputeEvidenceRepository;
import br.com.gestorcobranca.collection.domain.repository.DisputeRepository;
import br.com.gestorcobranca.shared.audit.AuditEntry;
import br.com.gestorcobranca.shared.audit.AuditTrail;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import br.com.gestorcobranca.shared.domain.ConflictException;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.security.AccessScope;
import br.com.gestorcobranca.shared.security.Actor;
import br.com.gestorcobranca.shared.security.CurrentActor;
import br.com.gestorcobranca.shared.security.Permission;
import br.com.gestorcobranca.shared.storage.FileCategory;
import br.com.gestorcobranca.shared.storage.FileSignatures;
import br.com.gestorcobranca.shared.storage.FileStorage;
import br.com.gestorcobranca.shared.storage.FileStorage.StoredFile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Contexto da contestação para as mensagens do credor (fase C2, ADR 0016). Reaproveita as regras do collection — a do
 * portal do credor ({@link CreditorDisputeAccess}, decisão 1423) e a da assessoria ({@link DisputeAccess}) — sem
 * duplicá-las no {@code creditorrequest}, e faz a juntada do documento da mensagem como evidência com a conferência
 * refeita aqui (SEG-20261205-74): o collection nunca recebe chave de armazenamento de outro módulo, só o conteúdo e o
 * SHA-256 esperado.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
class DisputeRequestContextsService implements DisputeRequestContexts {

    private final CreditorDisputeAccess creditorAccess;
    private final DisputeAccess disputeAccess;
    private final DisputeAssignments assignments;
    private final DisputeRepository disputes;
    private final DisputeEvidenceRepository evidences;
    private final DisputeDocumentQuarantineRepository quarantine;
    private final FileStorage fileStorage;
    private final DisputeFileCleanup fileCleanup;
    private final AuditTrail auditTrail;
    private final AccessScope accessScope;
    private final CurrentActor currentActor;
    private final CollectionProperties properties;

    DisputeRequestContextsService(CreditorDisputeAccess creditorAccess, DisputeAccess disputeAccess,
                                  DisputeAssignments assignments, DisputeRepository disputes,
                                  DisputeEvidenceRepository evidences, DisputeDocumentQuarantineRepository quarantine,
                                  FileStorage fileStorage, DisputeFileCleanup fileCleanup, AuditTrail auditTrail,
                                  AccessScope accessScope, CurrentActor currentActor, CollectionProperties properties) {
        this.creditorAccess = creditorAccess;
        this.disputeAccess = disputeAccess;
        this.assignments = assignments;
        this.disputes = disputes;
        this.evidences = evidences;
        this.quarantine = quarantine;
        this.fileStorage = fileStorage;
        this.fileCleanup = fileCleanup;
        this.auditTrail = auditTrail;
        this.accessScope = accessScope;
        this.currentActor = currentActor;
        this.properties = properties;
    }

    @Override
    public DisputeMessagingContext forCreditorRead(UUID disputeId) {
        UUID creditorId = creditorAccess.creditor(Permission.CREDITOR_PORTAL_OVERVIEW);
        return context(creditorAccess.load(disputeId, creditorId));
    }

    @Override
    public DisputeMessagingContext forCreditorPost(UUID disputeId) {
        UUID creditorId = creditorAccess.creditor(Permission.CREDITOR_DISPUTE_RESPOND);
        Dispute d = creditorAccess.loadForShare(disputeId, creditorId);
        // só depois de confirmada a visibilidade: encerrada → 409
        Guard.requireState(d.getStatus().isOpen(), "dispute.not_open", "A contestação já foi encerrada");
        return context(d);
    }

    @Override
    public DisputeMessagingContext forAgencyRead(UUID disputeId) {
        Actor actor = agencyActor();
        Dispute d = disputeAccess.visible(disputeId);
        if (!actor.bypassesStaffRules() && !actor.has(Permission.DISPUTE_MANAGE)) {
            accessScope.requirePermission(Permission.DISPUTE_WORK);
        }
        return context(d);
    }

    @Override
    public DisputeMessagingContext forAgencyWork(UUID disputeId) {
        return context(work(disputeId));
    }

    @Override
    public Set<UUID> openDisputesAssignedToCurrentUser() {
        Actor actor = agencyActor();
        return actor.isUser() ? disputes.findOpenIdsByAssignee(actor.id()) : Set.of();
    }

    @Override
    public UUID attachCreditorMessageDocument(UUID disputeId, CreditorMessageDocument document) {
        Guard.require(document != null && document.sourceDocumentId() != null && document.content() != null
                && document.sha256() != null, "dispute.creditor_document_invalid", "Documento inválido");
        Dispute d = work(disputeId);
        Optional<DisputeEvidence> existing = evidences.findByCreditorMessageDocumentId(document.sourceDocumentId());
        if (existing.isPresent()) {
            Guard.requireState(existing.get().getDisputeId().equals(d.getId()), "dispute.creditor_document_other",
                    "O documento já foi juntado a outra contestação");
            return existing.get().getId();
        }
        d.requireOpenForEvidence();
        long inUse = evidences.countByDisputeId(d.getId())
                + quarantine.countByDisputeIdAndStatus(d.getId(), DisputeDocumentQuarantine.Status.PENDING);
        if (inUse >= DisputeEvidence.MAX_PER_DISPUTE) {
            throw new ConflictException("dispute.evidence_limit", "Limite de %d evidências por contestação"
                    .formatted(DisputeEvidence.MAX_PER_DISPUTE));
        }
        long max = properties.disputes().apiMaxDocumentBytes();
        byte[] bytes;
        try {
            bytes = document.content().readNBytes(Math.toIntExact(max) + 1);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException("Falha ao ler o documento da mensagem", e);
        }
        Guard.require(bytes.length > 0 && bytes.length <= max, "dispute.evidence_too_large",
                "Documento vazio ou acima do tamanho máximo");
        // conferência refeita no dono da evidência: tipo pelo conteúdo, conteúdo ativo e o SHA-256 da chegada
        String detected = FileSignatures.detect(bytes, Math.min(bytes.length, FileSignatures.HEADER_BYTES)).orElse(null);
        Guard.requireState(detected != null && detected.equals(document.contentType()),
                "dispute.creditor_document_changed", "O documento não confere com o recebido. Peça ao credor que envie de novo");
        if ("application/pdf".equals(detected)) {
            switch (br.com.gestorcobranca.shared.storage.PdfActiveContent.inspect(bytes)) {
                case ACTIVE_CONTENT -> throw new BusinessRuleException("dispute.evidence_pdf_active_content",
                        "O PDF contém JavaScript ou conteúdo ativo e foi recusado por segurança");
                case UNREADABLE -> throw new BusinessRuleException("dispute.evidence_pdf_unreadable",
                        "Não foi possível abrir o PDF para conferir");
                case SAFE -> {
                    // segue
                }
            }
        }
        Guard.requireState(sha256(bytes).equals(document.sha256()), "dispute.creditor_document_changed",
                "O documento não confere com o recebido. Peça ao credor que envie de novo");
        // nome neutro na chave e na evidência: o nome original nunca chega ao collection (SEG-20261205-78)
        String neutralName = neutralName(detected);
        StoredFile stored = fileStorage.store(FileCategory.EVIDENCE, neutralName, detected,
                new ByteArrayInputStream(bytes), bytes.length);
        fileCleanup.deleteOnRollback(stored.key());
        Guard.requireState(stored.sha256().equals(document.sha256()), "dispute.creditor_document_changed",
                "O documento não confere com o recebido. Peça ao credor que envie de novo");
        DisputeEvidence evidence = evidences.save(DisputeEvidence.fromCreditorMessage(d, stored.key(),
                neutralName, detected, stored.size(), stored.sha256(), document.sourceDocumentId()));
        // juntada muda a contestação: a versão sobe (como toda evidência nova; quem edita ao mesmo tempo recebe 409)
        disputes.forceVersionIncrement(d);
        // só ids, SHA-256 e tamanho: o nome do arquivo do credor pode trazer dado pessoal
        auditTrail.record(AuditEntry.of("dispute.creditor_document_attached", "dispute", d.getId())
                .creditor(d.getCreditorId())
                .created("evidenceId", evidence.getId())
                .created("sha256", evidence.getSha256())
                .meta("size", evidence.getSize())
                .meta("creditorMessageDocumentId", document.sourceDocumentId()));
        return evidence.getId();
    }

    // ------------------------------------------------------------------ apoio

    /** Escopo de comando, regra do responsável e "pegar para mim" automático (como toda ação na contestação). */
    private Dispute work(UUID disputeId) {
        agencyActor();
        Dispute d = disputeAccess.forCommand(disputeId);
        if (disputeAccess.requireWork(d) && d.getStatus().isOpen()) {
            assignments.change(d, currentActor.actorId(), DisputeAssignmentMode.TAKE,
                    "Assumida ao trabalhar a contestação");
        }
        return d;
    }

    /** Só usuário da assessoria (ou o sistema): a pessoa do credor, o devedor e integrações nunca passam por aqui. */
    private Actor agencyActor() {
        Actor actor = currentActor.get();
        if (!actor.isUser() && !actor.isSystem()) {
            throw accessScope.denyActorType(CreditorDisputeAccess.RESOURCE);
        }
        return actor;
    }

    private static DisputeMessagingContext context(Dispute d) {
        return new DisputeMessagingContext(d.getId(), d.getCreditorId(), d.getCaseId(), d.getDebtorId(),
                DisputeTexts.protocol(d.getId()), d.getStatus().isOpen());
    }

    static String neutralName(String contentType) {
        return switch (contentType) {
            case "application/pdf" -> "documento-do-credor.pdf";
            case "image/png" -> "documento-do-credor.png";
            default -> "documento-do-credor.jpg";
        };
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
