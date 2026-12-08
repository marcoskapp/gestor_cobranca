package br.com.gestorcobranca.creditorportal.domain.service;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Junção da linha do tempo da ficha "Devedor" (ADR 0020), função pura: cada fonte entrega até {@code página + 1} itens
 * depois da mesma posição, na ordem dia desc, {@code kindRank} asc, id desc (o id comparado como no PostgreSQL — bytes sem
 * sinal, a mesma ordem do texto hexadecimal); a junção ordena tudo, entrega a página e, se sobrou item em alguma fonte,
 * a posição do último entregue como cursor opaco. Como cada tipo tem um dono só e cada dono um {@code kindRank} próprio,
 * a ordem é total e a paginação é estável (nada repetido nem pulado entre páginas).
 */
public final class DebtorTimelineMerge {

    /** Ordem da linha do tempo. */
    public static final Comparator<Key> ORDER = Comparator.comparing(Key::occurredOn).reversed()
            .thenComparingInt(Key::kindRank)
            .thenComparing((Key k) -> k.itemId().toString(), Comparator.reverseOrder());

    private static final Pattern RAW = Pattern.compile("v1\\|(\\d{4}-\\d{2}-\\d{2})\\|(\\d{1,4})\\|([0-9a-f-]{36})");

    private DebtorTimelineMerge() {
    }

    /** Posição de um item. */
    public interface Key {

        LocalDate occurredOn();

        int kindRank();

        UUID itemId();
    }

    /** @param next posição do último item entregue quando há mais itens; senão nula */
    public record Page<T extends Key>(List<T> items, Position next) {
    }

    public record Position(LocalDate occurredOn, int kindRank, UUID itemId) implements Key {

        /** Cursor opaco (base64url de {@code v1|dia|tipo|id}). */
        public String encode() {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(
                    ("v1|" + occurredOn + "|" + kindRank + "|" + itemId).getBytes(StandardCharsets.US_ASCII));
        }

        /** @throws IllegalArgumentException cursor malformado */
        public static Position decode(String cursor) {
            if (cursor == null || cursor.isBlank() || cursor.length() > 120) {
                throw new IllegalArgumentException("cursor inválido");
            }
            try {
                String raw = new String(Base64.getUrlDecoder().decode(cursor.strip()), StandardCharsets.US_ASCII);
                var m = RAW.matcher(raw);
                if (!m.matches()) {
                    throw new IllegalArgumentException("cursor inválido");
                }
                return new Position(LocalDate.parse(m.group(1)), Integer.parseInt(m.group(2)),
                        UUID.fromString(m.group(3)));
            } catch (DateTimeParseException e) {
                throw new IllegalArgumentException("cursor inválido", e);
            }
        }
    }

    /**
     * Junta as fontes e corta a página.
     *
     * @param sources  itens de cada fonte (cada uma já depois da posição e com no máximo {@code pageSize + 1} itens)
     * @param pageSize itens por página
     */
    public static <T extends Key> Page<T> merge(Collection<? extends List<? extends T>> sources, int pageSize) {
        if (pageSize < 1) {
            throw new IllegalArgumentException("pageSize");
        }
        List<T> all = new ArrayList<>();
        sources.forEach(all::addAll);
        all.sort(ORDER);
        if (all.size() <= pageSize) {
            return new Page<>(List.copyOf(all), null);
        }
        List<T> page = List.copyOf(all.subList(0, pageSize));
        T last = page.getLast();
        return new Page<>(page, new Position(last.occurredOn(), last.kindRank(), last.itemId()));
    }
}
