package br.com.gestorcobranca.organization.infrastructure.persistence;

import br.com.gestorcobranca.shared.domain.Document;
import br.com.gestorcobranca.organization.domain.model.Creditor;
import br.com.gestorcobranca.organization.domain.model.CreditorStatus;
import br.com.gestorcobranca.organization.domain.repository.CreditorRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Collection;
import java.util.UUID;

/**
 * Implementação Spring Data do repositório de domínio. Consultas dinâmicas usam
 * {@link Specification} para compor apenas os filtros informados.
 */
interface CreditorJpaRepository extends JpaRepository<Creditor, UUID>, JpaSpecificationExecutor<Creditor>,
        CreditorRepository {

    @Override
    boolean existsByDocument(String document);

    /** Mínimo de dígitos para a busca entrar no documento (mesmo critério da busca de registros da Importação PDF). */
    int MIN_DOCUMENT_DIGITS = 3;

    @Override
    default Page<Creditor> search(Collection<UUID> allowedIds, String text, CreditorStatus status, Pageable pageable) {
        Specification<Creditor> spec = Specification.unrestricted();
        if (allowedIds != null) {
            spec = spec.and((root, query, cb) -> allowedIds.isEmpty() ? cb.disjunction() : root.get("id").in(allowedIds));
        }
        if (status != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("status"), status));
        }
        if (text != null && !text.isBlank()) {
            String like = "%" + text.trim().toLowerCase() + "%";
            // documento só quando o texto é numérico (com pontuação) e tem dígitos suficientes: sem isso, "%%" ou
            // "%01%" (parte do nome, código "HZN-01", nome "Loja 1") casaria com quase todo CNPJ e a busca não filtraria
            String digits = text.replaceAll("\\D", "");
            boolean byDocument = digits.length() >= MIN_DOCUMENT_DIGITS && text.chars().noneMatch(Character::isLetter);
            // CNPJ alfanumérico completo (issue #41): busca exata pela forma canônica (maiúsculas, sem máscara)
            String alphanumeric = byDocument ? null : Document.detect(text.trim())
                    .filter(d -> d.number().chars().anyMatch(Character::isLetter)).map(Document::number).orElse(null);
            spec = spec.and((root, query, cb) -> {
                var byText = cb.or(
                        cb.like(cb.lower(root.get("legalName")), like),
                        cb.like(cb.lower(root.get("tradeName")), like),
                        cb.like(cb.lower(root.get("externalCode")), like));
                if (alphanumeric != null) {
                    return cb.or(byText, cb.equal(root.get("document"), alphanumeric));
                }
                return byDocument ? cb.or(byText, cb.like(root.get("document"), "%" + digits + "%")) : byText;
            });
        }
        return findAll(spec, pageable);
    }
}
