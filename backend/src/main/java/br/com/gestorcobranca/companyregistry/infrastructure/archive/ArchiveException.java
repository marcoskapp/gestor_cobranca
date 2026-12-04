package br.com.gestorcobranca.companyregistry.infrastructure.archive;

import br.com.gestorcobranca.companyregistry.application.port.out.CompanyRegistrySource.SourceException;
import br.com.gestorcobranca.companyregistry.domain.model.RefreshFailure;

/** Falha da guarda dos zips, com código fechado (tratada pelo job como falha de passo). */
final class ArchiveException extends SourceException {

    ArchiveException(RefreshFailure failure) {
        super(failure.name(), "Guarda dos arquivos da base do CNPJ falhou (" + failure + ")", null);
    }
}
