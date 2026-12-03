package br.com.gestorcobranca.shared.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;

/**
 * Revalidação de arquivo servido pela aplicação ({@code If-None-Match} × ETag forte do SHA-256). O controller confere
 * <b>antes</b> de devolver o corpo e, no 304, fecha o arquivo já aberto no armazenamento — o Spring não escreve o corpo
 * do 304 e um {@code InputStreamResource} nunca lido deixaria a conexão do S3 presa (RC-01, decisão 1717).
 */
public final class ConditionalGet {

    private static final Logger LOG = LoggerFactory.getLogger(ConditionalGet.class);

    private ConditionalGet() {
    }

    /** O cabeçalho {@code If-None-Match} (lista, {@code W/} ou {@code *}) cobre o ETag {@code "<sha256>"}? */
    public static boolean notModified(String ifNoneMatch, String sha256) {
        if (ifNoneMatch == null || ifNoneMatch.isBlank() || sha256 == null) {
            return false;
        }
        for (String raw : ifNoneMatch.split(",")) {
            String tag = raw.strip();
            if (tag.equals("*")) {
                return true;
            }
            if (tag.startsWith("W/")) {
                tag = tag.substring(2);
            }
            if (tag.length() >= 2 && tag.startsWith("\"") && tag.endsWith("\"")) {
                tag = tag.substring(1, tag.length() - 1);
            }
            if (tag.equals(sha256)) {
                return true;
            }
        }
        return false;
    }

    /** Fecha o arquivo que não será enviado; falha ao fechar só vai para o log técnico. */
    public static void close(InputStream content) {
        try (content) {
            // nada a ler: só fechar
        } catch (IOException e) {
            LOG.atWarn().addKeyValue("operation", "conditional_get_close").log("Falha ao fechar o arquivo não enviado");
        }
    }
}
