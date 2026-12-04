package br.com.gestorcobranca.companyregistry.infrastructure.provider;

import br.com.gestorcobranca.companyregistry.application.port.out.CompanyRegistrySource;
import br.com.gestorcobranca.companyregistry.domain.model.RefreshFailure;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.YearMonth;
import java.util.List;
import java.util.Map;

/** Sem fonte configurada ({@code provider=none}, padrão): nada a baixar; a consulta segue pela base já ativa. */
@Component
@ConditionalOnProperty(prefix = "app.companyregistry.source", name = "provider", havingValue = "none", matchIfMissing = true)
class DisabledRegistrySource implements CompanyRegistrySource {

    @Override
    public List<YearMonth> releases() {
        return List.of();
    }

    @Override
    public Map<String, RemoteFile> files(YearMonth month) {
        throw new SourceException(RefreshFailure.SOURCE_UNAVAILABLE.name(), "Fonte da base do CNPJ desligada", null);
    }

    @Override
    public Download open(YearMonth month, String name) {
        throw new SourceException(RefreshFailure.SOURCE_UNAVAILABLE.name(), "Fonte da base do CNPJ desligada", null);
    }
}
