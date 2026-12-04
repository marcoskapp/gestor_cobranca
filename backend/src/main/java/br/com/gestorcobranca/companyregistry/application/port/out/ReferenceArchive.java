package br.com.gestorcobranca.companyregistry.application.port.out;

import java.io.InputStream;
import java.util.Optional;

/**
 * Guarda dos zips da Receita por 70 dias (decisão 1770) fora do prefixo de tenants: {@code reference/companyregistry/}
 * no bucket da aplicação (ou no disco, em local e sandbox). Não usa a {@code FileStorage}, que só lê arquivos do tenant
 * do ator.
 */
public interface ReferenceArchive {

    /** Arquivo já guardado, com o tamanho, o SHA-256 e o ETag da origem gravados no upload. */
    Optional<ArchivedFile> find(String key);

    /**
     * Grava em fluxo, calculando o SHA-256; recusa se o conteúdo não tiver exatamente {@code expectedSize} bytes.
     */
    ArchivedFile store(String key, InputStream content, long expectedSize, String sourceEtag);

    /** Abre o arquivo para leitura; o chamador fecha. */
    InputStream open(String key);

    record ArchivedFile(long size, String sha256, String sourceEtag) {
    }
}
