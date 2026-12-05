package br.com.gestorcobranca.collection.application.service;

import br.com.gestorcobranca.collection.domain.model.Dispute;
import br.com.gestorcobranca.collection.domain.repository.DisputeRepository;
import br.com.gestorcobranca.debt.application.port.in.CompanyUnitsQueries;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Reincidência da alegação de produto (decisão 1854): ao abrir uma contestação de produto ou serviço, procura outra do
 * <b>mesmo credor</b>, de qualquer unidade da mesma empresa (raiz do CNPJ, pelo índice cego do debt), julgada
 * improcedente nos últimos {@value #WINDOW_DAYS} dias. Só o mesmo credor: o supervisor restrito a um credor nunca fica
 * sabendo de contestação de outro (nem por inferência). O resultado é um alerta ao supervisor, sem bloqueio.
 */
@Component
class DisputeRepeatDetector {

    static final int WINDOW_DAYS = 90;
    /** Unidades da empresa por consulta (AQ-02 do parecer de arquitetura). */
    static final int BATCH = 500;

    private final DisputeRepository disputes;
    private final CompanyUnitsQueries companyUnits;

    DisputeRepeatDetector(DisputeRepository disputes, CompanyUnitsQueries companyUnits) {
        this.disputes = disputes;
        this.companyUnits = companyUnits;
    }

    /** Contestação improcedente anterior que torna esta reincidente, se houver. */
    Optional<UUID> previousRejected(UUID creditorId, UUID debtorId, Instant openedAt) {
        Set<UUID> units = companyUnits.companyUnits(debtorId);
        List<UUID> all = new ArrayList<>(units.isEmpty() ? Set.of(debtorId) : units);
        Instant since = openedAt.minus(Duration.ofDays(WINDOW_DAYS));
        // rede com muitas filiais: consulta em lotes (lista "in" com tamanho limitado) e fica a mais recente
        Dispute latest = null;
        for (int from = 0; from < all.size(); from += BATCH) {
            Optional<Dispute> found = disputes.findLatestRejectedProductClaim(creditorId,
                    Set.copyOf(all.subList(from, Math.min(all.size(), from + BATCH))), since);
            if (found.isPresent() && (latest == null || found.get().getResolvedAt().isAfter(latest.getResolvedAt()))) {
                latest = found.get();
            }
        }
        return Optional.ofNullable(latest).map(Dispute::getId);
    }
}
