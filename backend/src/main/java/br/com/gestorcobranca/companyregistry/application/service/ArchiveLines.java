package br.com.gestorcobranca.companyregistry.application.service;

import br.com.gestorcobranca.companyregistry.domain.model.RefreshFailure;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;

/**
 * Leitura em fluxo de um zip da Receita, linha a linha ({@code companyregistry.md} §4; SEG-20261204-46):
 * <ul>
 *   <li>exatamente uma entrada de arquivo comum, sem diretório nem {@code ..} (conferido ao fim por
 *       {@link #finish()});</li>
 *   <li>teto descompactado e razão de compressão medida com os bytes comprimidos contados no fluxo de origem (sem
 *       confiar no cabeçalho);</li>
 *   <li>linha de até {@link #MAX_LINE_BYTES}: além disso, o resto é descartado até o próximo LF sem acumular memória e
 *       a linha volta como {@link #OVERLONG};</li>
 *   <li>SHA-256 calculado sobre os mesmos bytes que alimentam a leitura (o arquivo inteiro, drenado ao fim).</li>
 * </ul>
 * As falhas são {@link LimitException} com código fechado; nenhuma mensagem carrega conteúdo do arquivo.
 */
final class ArchiveLines implements AutoCloseable {

    /** Tamanho máximo de uma linha (bytes, sem o LF). */
    static final int MAX_LINE_BYTES = 4096;
    /** Marca de linha longa demais (descartada). */
    static final String OVERLONG = "\u0000overlong";

    /** Folga da razão de compressão no começo do arquivo (cabeçalhos e primeiro bloco). */
    private static final long RATIO_GRACE_BYTES = 1024 * 1024;
    private static final int BUFFER = 64 * 1024;

    private final DigestInputStream digest;
    private final CountingInputStream compressed;
    private final ZipInputStream zip;
    private final long maxUncompressed;
    private final int maxRatio;
    private final byte[] buffer = new byte[BUFFER];
    private final byte[] line = new byte[MAX_LINE_BYTES];
    private int position;
    private int limit;
    private long uncompressed;
    private boolean entryEnded;

    ArchiveLines(InputStream source, long maxUncompressed, int maxRatio) {
        try {
            this.digest = new DigestInputStream(source, MessageDigest.getInstance("SHA-256"));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        this.compressed = new CountingInputStream(digest);
        this.zip = new ZipInputStream(compressed, StandardCharsets.ISO_8859_1);
        this.maxUncompressed = maxUncompressed;
        this.maxRatio = maxRatio;
        ZipEntry entry = nextEntry();
        if (entry == null || entry.isDirectory() || unsafeName(entry.getName())) {
            throw new LimitException(RefreshFailure.ZIP_INVALID);
        }
    }

    /** Próxima linha (ISO-8859-1, sem LF nem CR final), {@link #OVERLONG} ou {@code null} no fim da entrada. */
    String next() {
        int length = 0;
        boolean overlong = false;
        while (true) {
            if (position == limit && !fill()) {
                if (length == 0 && !overlong) {
                    return null;
                }
                break;
            }
            byte b = buffer[position++];
            if (b == '\n') {
                break;
            }
            if (length < MAX_LINE_BYTES) {
                line[length++] = b;
            } else {
                overlong = true;
            }
        }
        if (overlong) {
            return OVERLONG;
        }
        if (length > 0 && line[length - 1] == '\r') {
            length--;
        }
        return new String(line, 0, length, StandardCharsets.ISO_8859_1);
    }

    /** Bytes descompactados lidos até aqui. */
    long uncompressedBytes() {
        return uncompressed;
    }

    /**
     * Confere que não há outra entrada, drena o arquivo para completar o hash e devolve o SHA-256 (hex minúsculo).
     */
    String finish() {
        while (fill()) {
            position = limit;
        }
        if (nextEntry() != null) {
            throw new LimitException(RefreshFailure.ZIP_INVALID);
        }
        try {
            byte[] drain = new byte[BUFFER];
            while (compressed.read(drain) >= 0) {
                // drena o diretório central do zip para o hash cobrir o arquivo inteiro
            }
        } catch (IOException e) {
            throw new LimitException(RefreshFailure.ARCHIVE_ERROR);
        }
        return HexFormat.of().formatHex(digest.getMessageDigest().digest());
    }

    @Override
    public void close() {
        try {
            zip.close();
        } catch (IOException ignored) {
            // leitura já encerrada; nada a liberar além do fluxo
        }
    }

    private boolean fill() {
        if (entryEnded) {
            return false;
        }
        int read;
        try {
            read = zip.read(buffer, 0, BUFFER);
        } catch (ZipException e) {
            throw new LimitException(RefreshFailure.ZIP_INVALID);
        } catch (IOException e) {
            throw new LimitException(RefreshFailure.ARCHIVE_ERROR);
        }
        if (read < 0) {
            entryEnded = true;
            return false;
        }
        uncompressed += read;
        if (uncompressed > maxUncompressed) {
            throw new LimitException(RefreshFailure.ZIP_LIMIT);
        }
        if (uncompressed > RATIO_GRACE_BYTES && uncompressed > (long) maxRatio * Math.max(compressed.count(), 1)) {
            throw new LimitException(RefreshFailure.ZIP_LIMIT);
        }
        position = 0;
        limit = read;
        return true;
    }

    private ZipEntry nextEntry() {
        try {
            return zip.getNextEntry();
        } catch (ZipException e) {
            throw new LimitException(RefreshFailure.ZIP_INVALID);
        } catch (IOException e) {
            throw new LimitException(RefreshFailure.ARCHIVE_ERROR);
        }
    }

    private static boolean unsafeName(String name) {
        return name == null || name.isEmpty() || name.startsWith("/") || name.startsWith("\\") || name.contains("..")
                || name.contains("/") || name.contains("\\");
    }

    /** Falha de leitura do zip com código fechado. */
    static final class LimitException extends RuntimeException {
        private final RefreshFailure failure;

        LimitException(RefreshFailure failure) {
            super("Arquivo da base do CNPJ recusado (" + failure + ")", null, false, false);
            this.failure = failure;
        }

        RefreshFailure failure() {
            return failure;
        }
    }

    /** Conta os bytes comprimidos efetivamente lidos da origem. */
    private static final class CountingInputStream extends FilterInputStream {
        private long count;

        CountingInputStream(InputStream in) {
            super(in);
        }

        long count() {
            return count;
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b >= 0) {
                count++;
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) {
                count += n;
            }
            return n;
        }

        /** Pula lendo: o hash precisa ver todos os bytes (o {@code skip} do fluxo de hash não os conta). */
        @Override
        public long skip(long n) throws IOException {
            byte[] scratch = new byte[(int) Math.min(n, 8192)];
            long skipped = 0;
            while (skipped < n) {
                int read = read(scratch, 0, (int) Math.min(scratch.length, n - skipped));
                if (read < 0) {
                    break;
                }
                skipped += read;
            }
            return skipped;
        }
    }
}
