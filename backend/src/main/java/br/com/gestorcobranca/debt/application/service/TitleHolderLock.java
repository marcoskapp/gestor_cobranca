package br.com.gestorcobranca.debt.application.service;

import br.com.gestorcobranca.debt.domain.model.Debtor;
import br.com.gestorcobranca.debt.domain.repository.DebtTitleRepository;
import br.com.gestorcobranca.debt.domain.repository.DebtorRepository;
import br.com.gestorcobranca.shared.domain.Guard;
import br.com.gestorcobranca.shared.security.AccessScope;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * Trava compartilhada com releitura do devedor do título, antes do título (decisão 1602: devedor → título em todos os
 * caminhos; a carga pode segurar o devedor exclusivo antes de travar o título). Fica até o fim da transação do
 * chamador: a anonimização ({@code for update} do devedor) espera, e quem trava depois dela relê o devedor anonimizado.
 * Usada pelo estorno e pela linha "pago/cancelado" da carga (decisão 1624). O devedor do título é imutável.
 */
@Component
class TitleHolderLock {

    private final DebtTitleRepository titles;
    private final DebtorRepository debtors;
    private final AccessScope accessScope;

    TitleHolderLock(DebtTitleRepository titles, DebtorRepository debtors, AccessScope accessScope) {
        this.titles = titles;
        this.debtors = debtors;
        this.accessScope = accessScope;
    }

    /** Devedor do título, travado e relido; vazio se o título não existe. Escopo do credor conferido antes da trava. */
    @Transactional(propagation = Propagation.MANDATORY)
    Optional<Debtor> lockForShare(UUID titleId) {
        Guard.require(titleId != null, "title.required", "Título obrigatório");
        // escopo antes de travar: sem o credor do título, nada é travado
        titles.findCreditorIdById(titleId).ifPresent(accessScope::requireCreditor);
        return titles.findDebtorIdById(titleId).flatMap(debtors::findById).map(debtor -> {
            debtors.refreshForShare(debtor);
            return debtor;
        });
    }
}
