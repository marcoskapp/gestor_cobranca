package br.com.gestorcobranca.negotiation.web;

import br.com.gestorcobranca.negotiation.application.TermReadingLinkProperties;
import br.com.gestorcobranca.negotiation.application.port.in.TermReadingLinkUseCases;
import br.com.gestorcobranca.negotiation.application.port.in.TermReadingLinkUseCases.ReadingFile;
import br.com.gestorcobranca.shared.web.ApiPaths;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Leitura pública (sem login) do termo de acordo pelo link enviado ao devedor. O token chega no corpo do POST (a
 * página {@code /termo} o lê do fragmento da URL, que não vai a servidores nem a logs de acesso). Limites por
 * instância: acessos por IP e minuto e leituras simultâneas do arquivo (recomenda-se também regra de taxa no AWS WAF).
 * A recusa por limite entra no log de acesso uma vez por IP e minuto. O PDF é lido (com teto de tamanho) enquanto a
 * vaga de leitura está reservada e escrito na resposta depois de liberá-la, para um cliente lento não ocupar a vaga.
 * Resposta sem cache, sem indexação e como anexo, com nome neutro.
 */
@RestController
class TermReadingLinkController {

    static final String PATH = ApiPaths.V1 + "/term-links/open";
    /** Teto do PDF servido (o termo gerado tem poucas centenas de KB). */
    static final int MAX_FILE_BYTES = 2 * 1024 * 1024;

    private final TermReadingLinkUseCases links;
    private final int limitPerMinute;
    private final Semaphore concurrent;
    private final Clock clock;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    TermReadingLinkController(TermReadingLinkUseCases links, TermReadingLinkProperties properties, Clock clock) {
        this.links = links;
        this.limitPerMinute = properties.requestsPerMinute();
        this.concurrent = new Semaphore(properties.maxConcurrent());
        this.clock = clock;
    }

    record OpenRequest(String token) {
    }

    @PostMapping(PATH)
    void open(@RequestBody(required = false) OpenRequest body, HttpServletRequest request,
              HttpServletResponse response) throws IOException {
        String ip = request.getRemoteAddr();
        Window window = window(ip);
        if (window.count().incrementAndGet() > limitPerMinute || !concurrent.tryAcquire()) {
            if (window.refusalLogged().compareAndSet(false, true)) {
                links.rateLimited(ip);
            }
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Muitas tentativas; aguarde um minuto");
        }
        ReadingFile file;
        byte[] content;
        try {
            file = links.open(body == null ? null : body.token(), ip);
            try (InputStream in = file.content()) {
                content = in.readNBytes(MAX_FILE_BYTES + 1);
            }
        } finally {
            concurrent.release();
        }
        if (content.length > MAX_FILE_BYTES) {
            throw new IllegalStateException("PDF do link de leitura acima do teto de " + MAX_FILE_BYTES + " bytes");
        }
        response.setStatus(HttpStatus.OK.value());
        response.setContentType("application/pdf");
        response.setContentLength(content.length);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setHeader(HttpHeaders.PRAGMA, "no-cache");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Robots-Tag", "noindex, nofollow");
        response.setHeader("Content-Security-Policy", "sandbox; default-src 'none'");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                .filename(file.fileName(), StandardCharsets.UTF_8).build().toString());
        response.getOutputStream().write(content);
    }

    private Window window(String ip) {
        long minute = Instant.now(clock).getEpochSecond() / 60;
        return windows.compute(String.valueOf(ip), (k, current) -> current == null || current.minute() != minute
                ? new Window(minute, new AtomicInteger(), new AtomicBoolean()) : current);
    }

    @Scheduled(fixedDelay = 60_000)
    void evictOldWindows() {
        long minute = Instant.now(clock).getEpochSecond() / 60;
        windows.entrySet().removeIf(e -> e.getValue().minute() < minute);
    }

    private record Window(long minute, AtomicInteger count, AtomicBoolean refusalLogged) {
    }
}
