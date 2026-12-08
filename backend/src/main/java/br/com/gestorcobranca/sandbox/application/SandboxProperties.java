package br.com.gestorcobranca.sandbox.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.time.Duration;

/**
 * Parâmetros do sandbox de demonstração ({@code app.sandbox.*}, definidos em {@code application-sandbox.yml}).
 *
 * @param seed        carga de dados fictícios
 * @param b2bCreditor nome e marca do credor B2B de demonstração só na máquina de quem demonstra (arquivo {@code .env}
 *                    do sandbox, fora do Git); vazio = o credor fictício do catálogo
 */
@ConfigurationProperties(prefix = "app.sandbox")
public record SandboxProperties(Seed seed, B2bCreditor b2bCreditor) {

    public SandboxProperties {
        seed = seed == null ? new Seed(false, null, null, null, null, null, null, null, null, null) : seed;
        b2bCreditor = b2bCreditor == null ? new B2bCreditor(null, null, null, null, null) : b2bCreditor;
    }

    /**
     * Troca local do nome e da marca do credor B2B do histórico ({@code DemoHistory.B2B_PREFIX}), para uma
     * apresentação comercial com o nome do cliente. Nunca versionado: vem do {@code .env} do sandbox. Campo em branco
     * mantém o valor fictício do catálogo. Vale na criação do credor (troca depois exige {@code reset.sh}), exceto a
     * marca do portal, regravada a cada subida.
     *
     * @param legalName    razão social exibida
     * @param tradeName    nome fantasia exibido (também nos e-mails fictícios {@code <nome>.exemplo.test})
     * @param siteSlug     endereço próprio no portal do credor ({@code /credor/<assessoria>/<slug>})
     * @param primaryColor cor principal do portal ({@code #RRGGBB})
     * @param accentColor  cor de destaque do portal ({@code #RRGGBB})
     */
    public record B2bCreditor(String legalName, String tradeName, String siteSlug, String primaryColor,
                              String accentColor) {

        public B2bCreditor {
            legalName = blankToNull(legalName);
            tradeName = blankToNull(tradeName);
            siteSlug = blankToNull(siteSlug);
            primaryColor = blankToNull(primaryColor);
            accentColor = blankToNull(accentColor);
        }

        private static String blankToNull(String value) {
            return value == null || value.isBlank() ? null : value.trim();
        }
    }

    /**
     * @param enabled            liga a carga (exige também o perfil {@code sandbox})
     * @param demoPassword       senha de demonstração de todos os usuários (passa pela política de senha normal)
     * @param mailpitApiUrl      API do Mailpit, onde a carga lê os links de ativação enviados por e-mail
     * @param platformAdminEmail administrador da plataforma criado pelo bootstrap ({@code APP_BOOTSTRAP_*})
     * @param activationTimeout  espera máxima pelo e-mail de ativação de cada usuário
     * @param stepTimeout        espera máxima por processamentos assíncronos (importação, jobs, eventos)
     * @param tokensFile         arquivo (volume exclusivo do sandbox, permissão 600) com os segredos dos tokens de
     *                           demonstração da API pública, exibidos só na emissão
     * @param pdfDir             pasta (volume exclusivo do sandbox) com os PDFs fictícios de demonstração da
     *                           Importação PDF, copiados para a máquina pelo {@code scripts/sandbox/pdfs.sh}
     * @param creditorMfaFile    arquivo (volume exclusivo do sandbox, permissão 600) com o segredo do autenticador de
     *                           cada pessoa do credor de demonstração, gerado pelo próprio fluxo de ativação (decisão
     *                           da opção D); lido pelo {@code scripts/sandbox/credor-codigo.sh} e pelo {@code audit.sh}
     * @param creditorPortalUrl  endereço da própria aplicação onde a carga chama a API HTTP do portal do credor como a
     *                           pessoa do credor (ativação, login e ações); também é a {@code Origin} enviada
     */
    public record Seed(boolean enabled, String demoPassword, URI mailpitApiUrl, String platformAdminEmail,
                       Duration activationTimeout, Duration stepTimeout, java.nio.file.Path tokensFile,
                       java.nio.file.Path pdfDir, java.nio.file.Path creditorMfaFile, URI creditorPortalUrl) {

        public Seed {
            activationTimeout = activationTimeout == null ? Duration.ofMinutes(2) : activationTimeout;
            stepTimeout = stepTimeout == null ? Duration.ofMinutes(5) : stepTimeout;
        }

        @Override
        public String toString() {
            return "Seed[enabled=%s, mailpitApiUrl=%s, platformAdminEmail=%s, demoPassword=***]"
                    .formatted(enabled, mailpitApiUrl, platformAdminEmail);
        }
    }
}
