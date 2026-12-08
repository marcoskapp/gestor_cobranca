package br.com.gestorcobranca.creditorportal.domain.service;

import br.com.gestorcobranca.creditorportal.domain.service.DebtorTimelineMerge.Page;
import br.com.gestorcobranca.creditorportal.domain.service.DebtorTimelineMerge.Position;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Junção da linha do tempo da ficha "Devedor" (ADR 0020): ordem total (dia desc, tipo asc, id desc com o id comparado
 * como no PostgreSQL), página cortada com cursor só quando sobra item, e paginação estável — ler todas as páginas
 * simulando as fontes (cada uma devolvendo até página + 1 depois da posição) dá exatamente o conjunto, sem repetir nem
 * pular.
 */
class DebtorTimelineMergeTest {

    record Item(LocalDate occurredOn, int kindRank, UUID itemId, String source) implements DebtorTimelineMerge.Key {
    }

    private static final LocalDate DAY = LocalDate.of(2026, 12, 8);

    @Test
    void ordenaPorDiaDescTipoAscEIdDescComoNoPostgres() {
        UUID low = UUID.fromString("00000000-0000-0000-0000-000000000001");
        // bit de sinal ligado: o compareTo do Java poria antes; o PostgreSQL (bytes sem sinal) põe depois
        UUID high = UUID.fromString("f0000000-0000-0000-0000-000000000000");
        Item a = new Item(DAY, 110, low, "debt");
        Item b = new Item(DAY, 110, high, "debt");
        Item c = new Item(DAY, 210, low, "collection");
        Item d = new Item(DAY.minusDays(1), 100, high, "debt");
        Page<Item> page = DebtorTimelineMerge.merge(List.of(List.of(d, a), List.of(c, b)), 10);
        assertThat(page.items()).containsExactly(b, a, c, d);
        assertThat(page.next()).isNull();
    }

    @Test
    void cortaAPaginaEDevolveAPosicaoDoUltimoSoQuandoSobraItem() {
        List<Item> source = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            source.add(new Item(DAY.minusDays(i), 110, UUID.randomUUID(), "debt"));
        }
        Page<Item> exact = DebtorTimelineMerge.merge(List.of(source.subList(0, 3)), 3);
        assertThat(exact.items()).hasSize(3);
        assertThat(exact.next()).isNull();
        Page<Item> more = DebtorTimelineMerge.merge(List.of(source), 3);
        assertThat(more.items()).hasSize(3);
        Item last = more.items().getLast();
        assertThat(more.next()).isEqualTo(new Position(last.occurredOn(), last.kindRank(), last.itemId()));
    }

    @Test
    void paginacaoEstavelEntreVariasFontesComEmpatesNoDia() {
        Random random = new Random(42);
        List<List<Item>> sources = new ArrayList<>();
        int[] ranks = {110, 120, 210, 310, 320, 410, 510, 610};
        for (int s = 0; s < 6; s++) {
            List<Item> items = new ArrayList<>();
            for (int i = 0; i < 40; i++) {
                items.add(new Item(DAY.minusDays(random.nextInt(10)), ranks[random.nextInt(ranks.length)],
                        UUID.randomUUID(), "s" + s));
            }
            items.sort(DebtorTimelineMerge.ORDER);
            sources.add(items);
        }
        int pageSize = 30;
        Set<UUID> seen = new HashSet<>();
        List<Item> read = new ArrayList<>();
        Position after = null;
        int pages = 0;
        do {
            Position cursor = after;
            List<List<Item>> slices = sources.stream().map(items -> items.stream()
                    .filter(i -> cursor == null || DebtorTimelineMerge.ORDER.compare(i, cursor) > 0)
                    .limit(pageSize + 1).toList()).toList();
            Page<Item> page = DebtorTimelineMerge.merge(slices, pageSize);
            page.items().forEach(i -> assertThat(seen.add(i.itemId())).as("item repetido").isTrue());
            read.addAll(page.items());
            // o cursor vai e volta pelo texto opaco
            after = page.next() == null ? null : Position.decode(page.next().encode());
            pages++;
        } while (after != null && pages < 100);
        List<Item> all = sources.stream().flatMap(List::stream).sorted(DebtorTimelineMerge.ORDER).toList();
        assertThat(read).containsExactlyElementsOf(all);
        assertThat(pages).isEqualTo((all.size() + pageSize - 1) / pageSize);
        assertThat(read).isSortedAccordingTo(Comparator.comparing((Item i) -> i, DebtorTimelineMerge.ORDER));
    }

    @Test
    void cursorMalformadoERecusado() {
        assertThatThrownBy(() -> Position.decode("nada")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Position.decode("")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Position.decode("x".repeat(200))).isInstanceOf(IllegalArgumentException.class);
        String forged = java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString("v1|2026-13-40|110|00000000-0000-0000-0000-000000000001".getBytes());
        assertThatThrownBy(() -> Position.decode(forged)).isInstanceOf(IllegalArgumentException.class);
        Position p = new Position(DAY, 510, UUID.randomUUID());
        assertThat(Position.decode(p.encode())).isEqualTo(p);
    }
}
