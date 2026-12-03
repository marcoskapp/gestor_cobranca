package br.com.gestorcobranca.settlement.application.service.reconciliation;

import br.com.gestorcobranca.debt.application.port.in.references.TitleDisplayReferences.TitleDisplay;
import br.com.gestorcobranca.settlement.application.port.out.ReconciliationMovements.MovementRow;
import br.com.gestorcobranca.settlement.application.service.reconciliation.MovementReader.MovementLine;
import br.com.gestorcobranca.shared.domain.BusinessRuleException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Layout v1 do arquivo de baixas (docs/negocio/layout-baixas-credor.md): cabeçalho estável (snapshot — coluna nova é
 * nova versão do layout), códigos em português, texto neutralizado contra fórmula (RS-133), totais por tipo e teto de
 * bytes (RS-134).
 */
class ReconciliationFileWriterTest {

    private static final LocalDate FROM = LocalDate.of(2026, 11, 1);
    private static final LocalDate TO = LocalDate.of(2026, 11, 30);

    @Test
    void headerOfLayoutV1IsStable() {
        assertThat(String.join(";", ReconciliationFileWriter.HEADER)).isEqualTo(
                "id_movimento;tipo_movimento;id_movimento_estornado;data_disponivel;data_pagamento;data_movimento;"
                        + "id_titulo;parcela;contrato;referencia_mascarada;valor_principal;valor_juros;valor_multa;"
                        + "valor_encargos;valor_honorarios;valor_total;componentes_disponiveis;honorarios_assessoria;"
                        + "honorarios_credor;meio;recebido_por;acordo_id;acordo_valor;acordo_parcelas;parcelas_pagas;"
                        + "situacao_titulo_apos;situacao_acordo_apos;situacao_titulo_atual;demonstrativo_numero");
        assertThat(ReconciliationFileWriter.LAYOUT_VERSION).isEqualTo(1);
    }

    @Test
    void writesMovementsWithPortugueseCodesTotalsAndNeutralizedText() {
        ReconciliationFileWriter writer = new ReconciliationFileWriter("=Banco A", FROM, TO,
                Instant.parse("2026-12-01T10:00:00Z"), 1_000_000);
        UUID payment = UUID.randomUUID();
        writer.write(line(payment, "PAYMENT", null, "100.00", true, "AGENCY", "SETTLED", 7,
                new TitleDisplay("=HYPERLINK(1)/2", "=HYPERLINK(1)", 2, false, "C-1", "SETTLED")));
        writer.write(line(UUID.randomUUID(), "REVERSAL", payment, "-40.00", false, "CREDITOR", null, null,
                new TitleDisplay("***.982.247-**", "***.982.247-**", null, true, null, "OPEN")));
        writer.write(line(UUID.randomUUID(), "DISCOUNT", null, "15.00", true, "AGENCY", null, null, null));

        String csv = new String(writer.finish(), StandardCharsets.UTF_8);
        List<String> lines = csv.lines().toList();

        assertThat(writer.rows()).isEqualTo(3);
        assertThat(lines.get(0)).startsWith("id_movimento;tipo_movimento;");
        assertThat(lines.get(1)).startsWith("LAYOUT_V1;CABECALHO;'=Banco A;2026-11-01;2026-11-30;2026-12-01T10:00:00Z");
        assertThat(lines.get(2)).contains(";PAGAMENTO;").contains(";'=HYPERLINK(1);2;C-1;N;")
                .contains(";100.00;S;").contains(";ASSESSORIA;").contains(";QUITADO;").endsWith(";7");
        assertThat(lines.get(3)).contains(";ESTORNO;" + payment + ";").contains(";***.982.247-**;;;S;")
                .contains(";-40.00;N;").contains(";CREDOR;").contains(";ABERTO;");
        assertThat(lines.get(4)).contains(";DESCONTO;");
        assertThat(lines).filteredOn(l -> l.startsWith("TOTAL;")).hasSize(4);
        assertThat(lines).anyMatch(l -> l.startsWith("TOTAL;PAGAMENTO;") && l.contains(";100.00;"));
        assertThat(lines).anyMatch(l -> l.startsWith("TOTAL;ESTORNO;") && l.contains(";-40.00;"));
        assertThat(lines).anyMatch(l -> l.startsWith("TOTAL;ESTORNO_DESCONTO;") && l.contains(";0.00;"));
        assertThat(csv).doesNotContain("PAYMENT").doesNotContain("REVERSAL").doesNotContain("AGENCY");
    }

    @Test
    void refusesAFileAboveTheByteLimit() {
        ReconciliationFileWriter writer = new ReconciliationFileWriter("Banco", FROM, TO, Instant.now(), 900);
        assertThatThrownBy(() -> {
            for (int i = 0; i < 20; i++) {
                writer.write(line(UUID.randomUUID(), "PAYMENT", null, "1.00", false, "AGENCY", null, null, null));
            }
        }).isInstanceOf(BusinessRuleException.class).hasFieldOrPropertyWithValue("code", "reconciliation.too_large");
    }

    private static MovementLine line(UUID id, String kind, UUID reverses, String total, boolean components,
                                     String receivedBy, String titleStatus, Integer statement, TitleDisplay title) {
        BigDecimal t = new BigDecimal(total);
        MovementRow row = new MovementRow(id, UUID.randomUUID(), kind, reverses, TO, FROM, FROM, UUID.randomUUID(),
                List.of(), components ? t : null, components ? BigDecimal.ZERO.setScale(2) : null,
                components ? BigDecimal.ZERO.setScale(2) : null, components ? BigDecimal.ZERO.setScale(2) : null,
                components ? BigDecimal.ZERO.setScale(2) : null, t, components, "PIX", receivedBy, null, null, null,
                titleStatus, null, null, statement, null, null, null, null, null, null, null, null, null);
        return new MovementLine(row, title, null, null, null, null, null);
    }
}
