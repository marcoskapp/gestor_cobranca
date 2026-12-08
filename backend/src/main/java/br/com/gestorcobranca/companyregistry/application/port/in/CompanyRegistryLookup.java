package br.com.gestorcobranca.companyregistry.application.port.in;

import br.com.gestorcobranca.shared.domain.Document;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Consulta à base aberta do CNPJ ({@code docs/tecnico/desenho/companyregistry.md} §8). Não guarda quem consultou nem
 * o que foi consultado; nenhum CNPJ vai para log, métrica ou evento.
 */
public interface CompanyRegistryLookup {

    /** Máximo de CNPJs por chamada. */
    int MAX_BATCH = 1_000;

    /**
     * Situação dos CNPJs na base ativa. CNPJ ausente da base não aparece no mapa ("não encontrado" não é situação).
     * Sem base ativa, o mapa vem vazio.
     *
     * @param cnpjs até {@link #MAX_BATCH} documentos do tipo CNPJ (CPF é recusado)
     */
    Map<Document, CompanyRegistration> find(Collection<Document> cnpjs);

    /** Mês da Receita em uso, se já houve carga ativada. */
    Optional<RegistrySnapshot> currentSnapshot();

    /** Cargas descartadas pela plataforma (poucas: uma por volta ao mês anterior), mais recente primeiro. */
    List<DiscardedLoad> discardedLoads();
}
