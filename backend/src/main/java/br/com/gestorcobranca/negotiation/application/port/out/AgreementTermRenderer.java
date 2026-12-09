package br.com.gestorcobranca.negotiation.application.port.out;

import br.com.gestorcobranca.negotiation.domain.model.term.TermTemplateContent;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Geração do termo de acordo (PDF) com as condições aceitas pelo devedor. O conteúdo é armazenado
 * no {@code FileStorage} ({@code AGREEMENT_TERM}) e o SHA-256 vai para a evidência de aceite.
 * As seções de condições são sempre geradas pela plataforma; o modelo do credor ({@link TermLayout})
 * só acrescenta título, abertura, cláusulas, foro e cidade.
 */
public interface AgreementTermRenderer {

    byte[] render(TermDocument document);

    /**
     * @param proposalId     proposta (nula na prévia de uma condição ainda não proposta)
     * @param debtorDocument documento do devedor, mascarado ou completo conforme o modelo
     * @param breakRule      texto da regra de quebra da política
     * @param layout         modelo aplicado (padrão da plataforma ou do credor)
     */
    record TermDocument(UUID proposalId, UUID replacedAgreementId, String creditorName, String debtorName,
                        String debtorDocument, List<TermTitle> titles, BigDecimal updatedAmount,
                        BigDecimal discountAmount, BigDecimal negotiatedAmount, BigDecimal financingInterest,
                        BigDecimal totalAmount, List<TermInstallment> schedule, String breakRule, int policyVersion,
                        String channel, Instant generatedAt, TermRepresentative representative, TermLayout layout) {

        public TermDocument {
            layout = layout == null ? TermLayout.platformDefault() : layout;
        }

        public TermDocument(UUID proposalId, UUID replacedAgreementId, String creditorName, String debtorName,
                            String debtorDocument, List<TermTitle> titles, BigDecimal updatedAmount,
                            BigDecimal discountAmount, BigDecimal negotiatedAmount, BigDecimal financingInterest,
                            BigDecimal totalAmount, List<TermInstallment> schedule, String breakRule, int policyVersion,
                            String channel, Instant generatedAt) {
            this(proposalId, replacedAgreementId, creditorName, debtorName, debtorDocument, titles, updatedAmount,
                    discountAmount, negotiatedAmount, financingInterest, totalAmount, schedule, breakRule, policyVersion,
                    channel, generatedAt, null, null);
        }
    }

    /**
     * Modelo aplicado ao termo.
     *
     * @param content           texto do credor (ou o padrão da plataforma)
     * @param modelLabel        identificação impressa no rodapé ("modelo padrão da plataforma, versão 1",
     *                          "modelo do credor, versão 3")
     * @param creditorLegalName razão social do credor (para o campo e a identificação)
     * @param creditorCnpj      CNPJ do credor formatado (nulo se não cadastrado)
     * @param preview           prévia para leitura (marcada no documento; não registra aceite)
     */
    record TermLayout(TermTemplateContent content, String modelLabel, String creditorLegalName, String creditorCnpj,
                      boolean preview) {

        public static TermLayout platformDefault() {
            return new TermLayout(TermTemplateContent.platformDefault(), null, null, null, false);
        }
    }

    /**
     * Representante da empresa devedora que aceitou (cobrança B2B).
     *
     * @param maskedDocument CPF mascarado
     * @param role           papel por extenso ("Sócio administrador", "Procurador", "Representante")
     */
    record TermRepresentative(String name, String maskedDocument, String role) {
    }

    record TermTitle(String externalId, LocalDate dueDate, BigDecimal updatedAmount) {
    }

    record TermInstallment(int number, LocalDate dueDate, BigDecimal amount) {
    }
}
