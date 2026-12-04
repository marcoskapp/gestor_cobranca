package br.com.gestorcobranca.companyregistry.application.port.out;

import java.io.InputStream;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

/**
 * Fonte dos arquivos da base do CNPJ: a Receita Federal (WebDAV, HTTPS, host fixo) ou a fonte fictícia do sandbox.
 * As falhas são {@link SourceException} com código fechado.
 */
public interface CompanyRegistrySource {

    /** Meses publicados, já validados (formato {@code AAAA-MM}). */
    List<YearMonth> releases();

    /** Arquivos do mês pelo nome, só os da lista fechada (Empresas e Estabelecimentos). */
    Map<String, RemoteFile> files(YearMonth month);

    /** Abre o arquivo para leitura em fluxo; o chamador fecha. */
    Download open(YearMonth month, String name);

    record RemoteFile(String name, long size, String etag) {
    }

    /** Conteúdo e o que a origem informou dele no momento do download. */
    record Download(InputStream body, long size, String etag) implements AutoCloseable {
        @Override
        public void close() throws java.io.IOException {
            body.close();
        }
    }

    /** Falha da fonte: {@code code} é um dos {@code RefreshFailure} (nunca a URL, o token ou o conteúdo). */
    class SourceException extends RuntimeException {
        private final String code;

        public SourceException(String code, String message, Throwable cause) {
            super(message, cause);
            this.code = code;
        }

        public String code() {
            return code;
        }
    }
}
