package br.com.gestorcobranca.creditorrequest.domain.service;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Optional;

/**
 * Tetos das mensagens do credor (fase C2; premissas a revisar pelo responsável, decisão 1887). Por mensagem: texto
 * obrigatório e até {@value #DOCUMENTS_PER_MESSAGE} documentos de até 10 MB. Por dia (no fuso do negócio, contados no
 * banco sob trava, nunca em memória): {@value #MESSAGES_PER_DISPUTE_DAY} mensagens e
 * {@value #DOCUMENTS_PER_DISPUTE_DAY} documentos por contestação; por credor, {@value #MESSAGES_PER_CREDITOR_DAY}
 * mensagens e 500 MB (SEG-20261205-73). Por conversa, {@value #DOCUMENTS_PER_CONVERSATION} documentos no total.
 */
public final class MessageLimits {

    public static final int DOCUMENTS_PER_MESSAGE = 5;
    public static final long DOCUMENT_MAX_BYTES = 10L * 1024 * 1024;
    public static final int MESSAGES_PER_DISPUTE_DAY = 20;
    public static final int DOCUMENTS_PER_DISPUTE_DAY = 10;
    public static final int DOCUMENTS_PER_CONVERSATION = 50;
    public static final int MESSAGES_PER_CREDITOR_DAY = 200;
    public static final long BYTES_PER_CREDITOR_DAY = 500L * 1024 * 1024;

    private MessageLimits() {
    }

    /** Uso já contado no banco (hoje, no fuso do negócio) e o tamanho do envio. */
    public record Usage(long disputeMessagesToday, long disputeDocumentsToday, long conversationDocuments,
                        long creditorMessagesToday, long creditorBytesToday) {
    }

    /** Teto que o envio estouraria (o código vai para a métrica e o evento), ou vazio. */
    public static Optional<String> exceeded(Usage usage, int documents, long bytes) {
        if (usage.disputeMessagesToday() + 1 > MESSAGES_PER_DISPUTE_DAY) {
            return Optional.of("dispute_messages");
        }
        if (documents > 0 && usage.disputeDocumentsToday() + documents > DOCUMENTS_PER_DISPUTE_DAY) {
            return Optional.of("dispute_documents");
        }
        if (documents > 0 && usage.conversationDocuments() + documents > DOCUMENTS_PER_CONVERSATION) {
            return Optional.of("conversation_documents");
        }
        if (usage.creditorMessagesToday() + 1 > MESSAGES_PER_CREDITOR_DAY) {
            return Optional.of("creditor_messages");
        }
        if (bytes > 0 && usage.creditorBytesToday() + bytes > BYTES_PER_CREDITOR_DAY) {
            return Optional.of("creditor_bytes");
        }
        return Optional.empty();
    }

    /** Início do dia do negócio que contém {@code now}. */
    public static Instant startOfDay(Instant now, ZoneId zone) {
        return now.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant();
    }

    /** Segundos até a meia-noite do fuso (o {@code Retry-After} da recusa por teto diário; ao menos 1). */
    public static long secondsUntilMidnight(Instant now, ZoneId zone) {
        ZonedDateTime next = now.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone);
        return Math.max(1, Duration.between(now, next.toInstant()).toSeconds());
    }
}
