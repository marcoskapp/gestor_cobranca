package br.com.gestorcobranca.debt.application.service;

import br.com.gestorcobranca.debt.domain.model.RegistryScope;
import br.com.gestorcobranca.companyregistry.application.port.in.CompanyRegistryLookup;
import br.com.gestorcobranca.companyregistry.application.port.in.DiscardedLoad;
import org.springframework.stereotype.Component;

import java.util.stream.Collectors;

/**
 * O que conta da base do CNPJ agora: mês ativo e cargas descartadas, lidos do companyregistry na hora (decisão 1967; a
 * lista é curta e nunca fica guardada no debt). Componente próprio para quem grava o estado da qualificação sem depender
 * do verificador (insolvência; F2.3c-1).
 */
@Component
class RegistryScopes {

    private final CompanyRegistryLookup registry;

    RegistryScopes(CompanyRegistryLookup registry) {
        this.registry = registry;
    }

    RegistryScope current() {
        return new RegistryScope(registry.currentSnapshot().map(sn -> sn.referenceMonth().atDay(1)).orElse(null),
                registry.discardedLoads().stream().map(DiscardedLoad::loadId).collect(Collectors.toSet()));
    }
}
