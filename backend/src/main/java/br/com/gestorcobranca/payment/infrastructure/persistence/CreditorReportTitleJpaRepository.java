package br.com.gestorcobranca.payment.infrastructure.persistence;

import br.com.gestorcobranca.payment.domain.model.CreditorReportTitle;
import br.com.gestorcobranca.payment.domain.repository.CreditorReportTitleRepository;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

interface CreditorReportTitleJpaRepository extends JpaRepository<CreditorReportTitle, UUID>,
        CreditorReportTitleRepository {
}
