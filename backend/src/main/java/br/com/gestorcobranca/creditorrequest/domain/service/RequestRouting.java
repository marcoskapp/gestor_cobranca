package br.com.gestorcobranca.creditorrequest.domain.service;

import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.ContextType;
import br.com.gestorcobranca.creditorrequest.domain.model.RequestEnums.Theme;
import br.com.gestorcobranca.shared.security.Permission;

import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Roteamento das instruções do credor (Portal 3, D16; ADR 0018): tema encaminhado × localização → quem age na
 * assessoria. Função pura, fonte única da fila, das pendências e da ficha (nunca três cópias).
 * <ul>
 *   <li>Suspensão imediata do título ou do caso e Informação no título ou caso: o responsável do caso (com
 *       {@code CASE_WORK}) ou quem gerencia casos ({@code CASE_MANAGE});</li>
 *   <li>Retomar cobrança: título → {@code DEBT_TITLE_MANAGE}; caso → {@code CASE_MANAGE}; carteira ou credor →
 *       {@code PORTFOLIO_MANAGE};</li>
 *   <li>Suspender a carteira ou o credor (pedido de mudança de regra) e Informação na carteira ou no credor →
 *       {@code PORTFOLIO_MANAGE};</li>
 *   <li>Situação do devedor → só o Compliance ({@code VULNERABILITY_SENSITIVE_VIEW}, a permissão que já dá acesso a
 *       dado de saúde e vulnerabilidade); nunca {@code CREDITOR_REQUEST_MANAGE} (LGPD art. 11);</li>
 *   <li>Outro → triagem ({@code CREDITOR_REQUEST_MANAGE}).</li>
 * </ul>
 * {@code CREDITOR_REQUEST_MANAGE} também lê todos os pedidos fora dos temas de conformidade (triagem e acompanhamento) e
 * reclassifica entre Retomar, Informação e Outro. A mensagem da contestação (fase C2) segue as regras da contestação.
 */
public final class RequestRouting {

    /** Localizações das instruções (a contestação fica fora). */
    public static final List<ContextType> LOCATIONS = List.of(ContextType.TITLE, ContextType.CASE,
            ContextType.PORTFOLIO, ContextType.CREDITOR);
    /** Temas das instruções (a mensagem da contestação fica fora). */
    public static final List<Theme> THEMES = List.of(Theme.SUSPEND, Theme.RESUME, Theme.INFORMATION,
            Theme.DEBTOR_SITUATION, Theme.OTHER);

    private RequestRouting() {
    }

    /**
     * @param managers     quem age com acesso pleno (qualquer uma)
     * @param assigneeWork permissão com a qual o responsável do caso também age (nula = sem o responsável)
     */
    public record Route(Set<Permission> managers, Permission assigneeWork) {

        public Route {
            managers = managers.isEmpty() ? Set.of() : Set.copyOf(managers);
        }

        /** Age com acesso pleno. */
        public boolean managedBy(Collection<Permission> granted) {
            return granted.stream().anyMatch(managers::contains);
        }

        /** Age só sendo o responsável do caso. */
        public boolean workedByAssigneeWith(Collection<Permission> granted) {
            return assigneeWork != null && granted.contains(assigneeWork);
        }
    }

    /** Par tema × localização válido para instrução (os mesmos {@code check} da V2801). */
    public static boolean valid(Theme theme, ContextType location) {
        if (theme == null || location == null || theme == Theme.DISPUTE_MESSAGE || location == ContextType.DISPUTE) {
            return false;
        }
        return theme != Theme.DEBTOR_SITUATION || location == ContextType.TITLE || location == ContextType.CASE;
    }

    public static Route of(Theme routedTheme, ContextType location) {
        if (!valid(routedTheme, location)) {
            throw new IllegalArgumentException("Tema e localização sem roteamento: " + routedTheme + " × " + location);
        }
        boolean onCase = location == ContextType.TITLE || location == ContextType.CASE;
        return switch (routedTheme) {
            case SUSPEND, INFORMATION -> onCase ? new Route(EnumSet.of(Permission.CASE_MANAGE), Permission.CASE_WORK)
                    : new Route(EnumSet.of(Permission.PORTFOLIO_MANAGE), null);
            case RESUME -> switch (location) {
                case TITLE -> new Route(EnumSet.of(Permission.DEBT_TITLE_MANAGE), null);
                case CASE -> new Route(EnumSet.of(Permission.CASE_MANAGE), null);
                default -> new Route(EnumSet.of(Permission.PORTFOLIO_MANAGE), null);
            };
            case DEBTOR_SITUATION -> new Route(EnumSet.of(Permission.VULNERABILITY_SENSITIVE_VIEW), null);
            case OTHER -> new Route(EnumSet.of(Permission.CREDITOR_REQUEST_MANAGE), null);
            case DISPUTE_MESSAGE -> throw new IllegalArgumentException("Mensagem da contestação");
        };
    }

    /** Chave do par na SQL ({@code routed_theme || ':' || context_type}). */
    public static String key(Theme theme, ContextType location) {
        return theme.name() + ":" + location.name();
    }

    /**
     * O que o ator vê e onde age.
     *
     * @param managed      pares em que age com acesso pleno
     * @param asAssignee   pares em que age só nos pedidos de casos sob sua responsabilidade
     * @param readOnly     pares que só lê (triagem e acompanhamento por {@code CREDITOR_REQUEST_MANAGE})
     */
    public record Visibility(Set<String> managed, Set<String> asAssignee, Set<String> readOnly) {

        public boolean isEmpty() {
            return managed.isEmpty() && asAssignee.isEmpty() && readOnly.isEmpty();
        }

        /** Pares que o ator lê com acesso pleno (age ou só lê). */
        public Set<String> readable() {
            Set<String> all = new LinkedHashSet<>(managed);
            all.addAll(readOnly);
            return all;
        }
    }

    public static Visibility visibility(Collection<Permission> granted) {
        return visibility(granted, THEMES);
    }

    /** Como {@link #visibility(Collection)}, só nos temas indicados (as pendências contam um tema por item). */
    public static Visibility visibility(Collection<Permission> granted, Collection<Theme> themes) {
        Set<String> managed = new LinkedHashSet<>();
        Set<String> asAssignee = new LinkedHashSet<>();
        Set<String> readOnly = new LinkedHashSet<>();
        boolean triage = granted.contains(Permission.CREDITOR_REQUEST_MANAGE);
        for (Theme theme : themes) {
            for (ContextType location : LOCATIONS) {
                if (!valid(theme, location)) {
                    continue;
                }
                Route route = of(theme, location);
                String key = key(theme, location);
                if (route.managedBy(granted)) {
                    managed.add(key);
                } else if (triage && !theme.isConformity()) {
                    readOnly.add(key);
                    if (route.workedByAssigneeWith(granted)) {
                        asAssignee.add(key);
                    }
                } else if (route.workedByAssigneeWith(granted)) {
                    asAssignee.add(key);
                }
            }
        }
        return new Visibility(Set.copyOf(managed), Set.copyOf(asAssignee), Set.copyOf(readOnly));
    }

    /** Pode reclassificar: triagem ou quem age no tema atual. */
    public static boolean canReclassify(Collection<Permission> granted, Theme routedTheme, ContextType location,
                                        boolean caseAssignee) {
        if (!Theme.RECLASSIFIABLE.contains(routedTheme)) {
            return false;
        }
        Route route = of(routedTheme, location);
        return granted.contains(Permission.CREDITOR_REQUEST_MANAGE) || route.managedBy(granted)
                || (caseAssignee && route.workedByAssigneeWith(granted));
    }
}
