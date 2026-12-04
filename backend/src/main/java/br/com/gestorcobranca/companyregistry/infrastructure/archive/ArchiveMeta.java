package br.com.gestorcobranca.companyregistry.infrastructure.archive;

import br.com.gestorcobranca.companyregistry.application.port.out.ReferenceArchive.ArchivedFile;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ficha de um zip guardado ({@code <chave>.meta}): tamanho, SHA-256 e ETag da origem, gravada depois do upload
 * completo (o hash só é conhecido no fim do fluxo). Formato fixo de uma linha; ETag já saneado pela fonte.
 */
final class ArchiveMeta {

    static final String SUFFIX = ".meta";
    private static final Pattern LINE = Pattern.compile("^size=(\\d{1,19});sha256=([0-9a-f]{64});etag=([A-Za-z0-9\"\\-:/]{1,128})$");

    private ArchiveMeta() {
    }

    static byte[] write(ArchivedFile file) {
        return ("size=" + file.size() + ";sha256=" + file.sha256() + ";etag=" + file.sourceEtag())
                .getBytes(StandardCharsets.UTF_8);
    }

    static Optional<ArchivedFile> read(byte[] content) {
        Matcher m = LINE.matcher(new String(content, StandardCharsets.UTF_8).strip());
        if (!m.matches()) {
            return Optional.empty();
        }
        return Optional.of(new ArchivedFile(Long.parseLong(m.group(1)), m.group(2), m.group(3)));
    }
}
