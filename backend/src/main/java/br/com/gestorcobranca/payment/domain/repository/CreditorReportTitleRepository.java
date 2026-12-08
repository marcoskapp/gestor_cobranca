package br.com.gestorcobranca.payment.domain.repository;

import br.com.gestorcobranca.payment.domain.model.CreditorReportTitle;

import java.util.List;

/** Títulos cobertos pelos informes do credor no portal (decisão 1920). */
public interface CreditorReportTitleRepository {

    <S extends CreditorReportTitle> List<S> saveAll(Iterable<S> links);
}
