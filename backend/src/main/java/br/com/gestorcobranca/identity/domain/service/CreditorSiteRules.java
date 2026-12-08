package br.com.gestorcobranca.identity.domain.service;

import br.com.gestorcobranca.shared.branding.BrandingRules;
import br.com.gestorcobranca.shared.domain.ConflictException;

import java.security.SecureRandom;
import java.text.Normalizer;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Endereço do credor no portal do credor ({@code /credor/<assessoria>/<slug>}), regras puras (RS-151):
 * <ul>
 *   <li>formato de {@link BrandingRules#slugFormat} (3–60 caracteres, minúsculas, números e hífens);</li>
 *   <li>reservados = {@link BrandingRules#RESERVED} ∪ o primeiro segmento de toda rota do portal do credor
 *       ({@link #ROUTE_SEGMENTS} — a mesma lista de {@code frontend/src/app/creditor/creditor-site-reserved.json}, conferida
 *       pelo teste Java e pelo spec Angular); reservado responde o mesmo 409 genérico de endereço em uso;</li>
 *   <li>sugestão = nome fantasia normalizado + sufixo aleatório curto (decisão 1701): quem não conhece o sufixo não
 *       adivinha o endereço de um credor pelo nome. Credor pessoa física: {@code credor-xxxx} — o nome de uma pessoa
 *       não vai para o endereço.</li>
 * </ul>
 */
public final class CreditorSiteRules {

    /** Primeiro segmento de toda rota do portal do credor e da sua API pública ({@code sites}, {@code logo}, ...). */
    public static final Set<String> ROUTE_SEGMENTS = Set.of("entrar", "ativar", "esqueci-a-senha", "redefinir-senha",
            "inicio", "prestacao-de-contas", "contestacoes", "pagamentos", "atividade", "titulos", "pedidos", "ajuda",
            "sites", "logo", "auth", "site");

    public static final Set<String> RESERVED;

    static {
        Set<String> all = new HashSet<>(BrandingRules.RESERVED);
        all.addAll(ROUTE_SEGMENTS);
        RESERVED = Set.copyOf(all);
    }

    private static final String SUFFIX_ALPHABET = "abcdefghjkmnpqrstuvwxyz23456789";
    private static final int SUFFIX_LENGTH = 4;
    private static final int MAX_BASE = 60 - SUFFIX_LENGTH - 1;
    private static final SecureRandom RANDOM = new SecureRandom();

    private CreditorSiteRules() {
    }

    /** Formato (422) e reservados (409 genérico, o mesmo de endereço em uso). */
    public static String slug(String raw) {
        String slug = BrandingRules.slugFormat(raw);
        if (RESERVED.contains(slug)) {
            throw unavailable();
        }
        return slug;
    }

    /** O mesmo 409 para reservado, em uso por outro credor ou aposentado por outro credor (sem dizer qual). */
    public static ConflictException unavailable() {
        return new ConflictException("creditor_portal.site_unavailable", "Endereço indisponível. Escolha outro.");
    }

    /** Sugestão de endereço: nome normalizado + "-" + 4 caracteres aleatórios (ex.: {@code banco-horizonte-7k2p}). */
    public static String suggest(String creditorName) {
        String base = Normalizer.normalize(creditorName == null ? "" : creditorName, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("\\([^)]*\\)", " ")
                .replaceAll("\\b(s\\.?a\\.?|ltda\\.?|me|eireli|epp)\\b", " ")
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("(^-+|-+$)", "");
        if (base.length() > MAX_BASE) {
            base = base.substring(0, MAX_BASE).replaceAll("-+$", "");
        }
        if (base.isEmpty()) {
            base = "credor";
        }
        StringBuilder suffix = new StringBuilder(SUFFIX_LENGTH);
        for (int i = 0; i < SUFFIX_LENGTH; i++) {
            suffix.append(SUFFIX_ALPHABET.charAt(RANDOM.nextInt(SUFFIX_ALPHABET.length())));
        }
        return base + "-" + suffix;
    }
}
