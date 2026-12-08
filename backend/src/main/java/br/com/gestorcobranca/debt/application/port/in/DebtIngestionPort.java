package br.com.gestorcobranca.debt.application.port.in;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * <strong>Porta interna</strong> (sem endpoint web) para o módulo ingestion gravar devedores e
 * títulos de uma carga (F04). Projetada para ser chamada linha a linha, cada chamada na sua
 * própria transação: cada método é autocontido, idempotente e seguro para reprocessamento —
 * reimportar o mesmo arquivo não duplica devedores, contatos, títulos, lançamentos ou saldos.
 * <p>
 * Exceção: {@link #lockReportedTitle} exige a transação do chamador e segura a trava até o fim dela (decisão 1624).
 * <p>
 * Problemas que não impedem a gravação da linha (contato inválido, título bloqueado para
 * alteração) voltam em {@link UpsertResult#warnings()} como códigos estáveis; violações que
 * impedem a gravação lançam exceção de domínio com código estável.
 */
public interface DebtIngestionPort {

    /**
     * Código da recusa da linha cujo título, no credor, pertence a um devedor anonimizado (SEG-20261124-D01h, decisões
     * 1468 e 1470): a carga não reintroduz o titular eliminado; a linha volta como erro, e nenhum devedor é criado.
     */
    String SUBJECT_ANONYMIZED = "title.subject_anonymized";

    /** Mensagem única da recusa {@link #SUBJECT_ANONYMIZED} (neutra: vale para pedido do titular e retenção). */
    static String subjectAnonymizedMessage(boolean contract) {
        return (contract ? "O contrato de origem" : "O título") + " pertence a um titular cujos dados foram eliminados "
                + "(LGPD); peça ao credor um arquivo sem esta linha";
    }

    /**
     * Pessoa da linha (devedor ou coobrigado) não aceita: o documento é de titular eliminado a pedido (decisão 1471). O
     * código e a mensagem são neutros de propósito (decisão 1498): a quem envia não se diz que a pessoa pediu eliminação
     * nem que já foi devedora de outro credor. Nenhum devedor é criado.
     */
    String SUBJECT_NOT_ACCEPTED = "row.not_accepted";

    /** Mensagem única da recusa {@link #SUBJECT_NOT_ACCEPTED}. */
    static String subjectNotAcceptedMessage() {
        return "Pessoa não aceita pela assessoria. Não a inclua de novo; em caso de dúvida, fale com a assessoria.";
    }

    /**
     * Título já carregado que uma linha "pago/cancelado" só confere, sem gravar devedor nem título (decisão 1624). Trava
     * compartilhada com releitura do devedor do título até o fim da transação do chamador (decisão 1602: devedor →
     * título) e, depois dela, lê o status do título: a anonimização simultânea espera a linha, ou a linha vê o titular
     * já anonimizado. Titular anonimizado: recusa {@link #SUBJECT_ANONYMIZED} (decisão 1470), como a linha que grava.
     * Exige transação aberta, {@code IMPORT_EXECUTE} e o credor; título inexistente ou de outro credor: não encontrado,
     * sem trava. Só para linha que não grava: seguida de gravação do devedor na mesma transação, a trava compartilhada
     * viraria deadlock entre cargas (decisão 1602).
     */
    ReportedTitle lockReportedTitle(UUID creditorId, UUID titleId);

    /** @param status OPEN, SUSPENDED, SETTLED, CANCELLED ou RETURNED, lido depois da trava */
    record ReportedTitle(UUID titleId, String status) {
    }

    /**
     * Suspende a cobrança do título a pedido do credor na carga (situação "suspenso"/"contestado" da linha que grava,
     * depois de {@link #upsertTitle}): a origem da suspensão é a carga do credor, explícita (decisão 1919). Mesma
     * transição da suspensão comum (trava, auditoria, notificação); exige o processamento da carga (ator de sistema
     * com {@code IMPORT_EXECUTE}).
     */
    void suspendAtCreditorRequest(UUID titleId, String reason);

    /** Casa pelo documento; contatos novos do registro são acrescentados (origem IMPORT). */
    UpsertResult upsertDebtor(DebtorRecord record);

    /**
     * Casa por (credor, identificador externo). Na criação lança a abertura do principal e abre
     * a titularidade; na atualização altera vencimento/dados e corrige o principal por
     * lançamento de ajuste, exceto em títulos quitados, cancelados ou devolvidos (aviso
     * {@code title.locked_status}). O saldo informado é registrado para conciliação.
     * Valida que a carteira pertence ao credor e aceita cargas.
     */
    UpsertResult upsertTitle(TitleRecord record, UUID importBatchId);

    /** Publica {@code PortfolioLoaded} ao fim do lote, para a abertura/atualização de casos. */
    void completeImport(ImportSummary summary);

    /**
     * Contatos novos que a carga trouxe para devedores que já existiam (relatório da carga — "312 devedores receberam
     * contato novo"). O chamador garante o acesso ao lote.
     */
    ContactReceiptCount contactReceipt(UUID importBatchId);

    record ContactReceiptCount(long debtorsWithNewContact, long newContacts) {
    }

    // ------------------------------------------------------------------------------------------
    // Campos opcionais do layout (garantias, coobrigados, natureza do título). Todos exigem que o
    // contrato de origem já exista — gravado por upsertTitle na mesma linha/lote — e são
    // idempotentes: reprocessar a linha devolve UNCHANGED. Ordem sugerida por linha:
    // upsertDebtor → upsertTitle → classifyContract → upsertObligationParty → upsertCollateral →
    // recordCollateralAppraisal (com o id devolvido por upsertCollateral).
    // Contrato inexistente → ResourceNotFoundException ("origin_contract.not_found").
    // ------------------------------------------------------------------------------------------

    /**
     * Natureza do instrumento do contrato. Reclassificar recalcula a prescrição dos títulos do
     * contrato. Devolve o id do contrato.
     */
    UpsertResult classifyContract(ContractNatureRecord record);

    /**
     * Coobrigado do contrato. A pessoa passa pelo mesmo fluxo de {@link #upsertDebtor}
     * (consolidação pelo documento, nome atualizado, contatos acrescentados com avisos); a
     * participação é casada por (contrato, pessoa, papel). Devolve o id da participação; os
     * avisos dos contatos voltam em {@code warnings}.
     */
    UpsertResult upsertObligationParty(ObligationPartyRecord record);

    /**
     * Garantia do contrato, casada pelo identificador externo (se informado) ou pelo bem
     * (veículo: chassi, RENAVAM ou placa; imóvel: matrícula, cartório, município e UF). Outros
     * bens exigem identificador externo ({@code collateral.external_id_required}). Na
     * atualização altera descrição, identificação, gravame e títulos cobertos; tipo e situação
     * não mudam pela carga (aviso {@code collateral.type_mismatch} se o tipo diferir). Devolve o
     * id da garantia.
     */
    UpsertResult upsertCollateral(CollateralRecord record);

    /**
     * Avaliação da garantia: gravada uma vez por lote e só quando difere da última avaliação da
     * mesma fonte (valor e data). Devolve o id da garantia.
     */
    UpsertResult recordCollateralAppraisal(CollateralAppraisalRecord record, UUID importBatchId);

    enum Outcome { CREATED, UPDATED, UNCHANGED }

    /** @param warnings códigos de aviso (ex.: {@code contact.phone_invalid}, {@code title.locked_status}) */
    record UpsertResult(UUID id, Outcome outcome, List<String> warnings) {

        public UpsertResult {
            warnings = warnings == null ? List.of() : List.copyOf(warnings);
        }
    }

    /**
     * @param tradeName       nome fantasia (só CNPJ; opcional — vazio mantém o atual)
     * @param representatives representantes da empresa (só CNPJ; acrescentados ou atualizados pelo CPF)
     * @param importBatchId   carga que envia o registro: grava a carga de origem do devedor e dos contatos criados e o
     *                        reenvio dos já existentes; contato novo para devedor que já existia antes desta carga fica
     *                        marcado como novo (docs/tecnico/desenho/contatos-recebidos.md). Nulo fora de carga (ex.:
     *                        coobrigado informado na linha, sem contatos)
     */
    record DebtorRecord(String document, String name, LocalDate birthDate, List<ContactRecord> contacts,
                        String tradeName, List<RepresentativeRecord> representatives, UUID importBatchId) {

        public DebtorRecord {
            contacts = contacts == null ? List.of() : List.copyOf(contacts);
            representatives = representatives == null ? List.of() : List.copyOf(representatives);
        }

        public DebtorRecord(String document, String name, LocalDate birthDate, List<ContactRecord> contacts) {
            this(document, name, birthDate, contacts, null, List.of(), null);
        }

        /** Registro de uma carga, sem dados de empresa. */
        public DebtorRecord(String document, String name, LocalDate birthDate, List<ContactRecord> contacts,
                            UUID importBatchId) {
            this(document, name, birthDate, contacts, null, List.of(), importBatchId);
        }

        /** Registro com dados de empresa, fora de carga. */
        public DebtorRecord(String document, String name, LocalDate birthDate, List<ContactRecord> contacts,
                            String tradeName, List<RepresentativeRecord> representatives) {
            this(document, name, birthDate, contacts, tradeName, representatives, null);
        }
    }

    /**
     * @param type       PHONE, EMAIL ou ADDRESS
     * @param label      MOBILE, HOME, WORK ou OTHER (opcional)
     * @param personName nome da pessoa de contato (opcional; contato existente recebe a pessoa se ainda não tiver)
     * @param personRole FINANCE, ACCOUNTS_PAYABLE, OWNER_PARTNER, LEGAL ou OTHER (opcional)
     */
    record ContactRecord(String type, String value, String label, boolean whatsapp, String personName,
                         String personRole) {

        public ContactRecord(String type, String value, String label, boolean whatsapp) {
            this(type, value, label, whatsapp, null, null);
        }
    }

    /**
     * Representante da empresa vindo da carga: casado pelo CPF entre os vigentes da empresa (nome atualizado; papel e
     * poder só quando informados); novo CPF → novo representante. Problema no representante volta como aviso.
     *
     * @param role         MANAGING_PARTNER, ATTORNEY_IN_FACT ou OTHER; nulo = não informado (mantém o papel cadastrado; na
     *                     criação vale OTHER)
     * @param canNegotiate poder para negociar; nulo = não informado (mantém o cadastrado; na criação vale falso)
     */
    record RepresentativeRecord(String document, String name, String role, Boolean canNegotiate) {
    }

    /**
     * @param contract             contrato de origem (opcional)
     * @param reportedBalance      saldo informado pelo credor (opcional)
     * @param balanceReferenceDate data-base do saldo informado (obrigatória com o saldo)
     */
    record TitleRecord(UUID creditorId, UUID portfolioId, UUID debtorId, String externalId, ContractRecord contract,
                       Integer installmentNumber, LocalDate dueDate, BigDecimal principalAmount,
                       BigDecimal reportedBalance, LocalDate balanceReferenceDate) {
    }

    record ContractRecord(String externalId, String product, LocalDate signedAt, BigDecimal originalAmount) {
    }

    /**
     * @param contractExternalId identificador do contrato no credor
     * @param instrumentType     CONTRACT, CCB, PROMISSORY_NOTE, DUPLICATE, CHECK, DEBT_CONFESSION ou OTHER
     */
    record ContractNatureRecord(UUID creditorId, String contractExternalId, String instrumentType,
                                boolean executiveTitle) {
    }

    /** @param role GUARANTOR_AVAL, GUARANTOR_SURETY, CO_DEBTOR ou THIRD_PARTY_COLLATERAL_PROVIDER */
    record ObligationPartyRecord(UUID creditorId, String contractExternalId, DebtorRecord person, String role,
                                 LocalDate sinceDate) {
    }

    /**
     * @param type             VEHICLE_FIDUCIARY_ALIENATION, REAL_ESTATE_FIDUCIARY_ALIENATION, MORTGAGE, PLEDGE,
     *                         RECEIVABLES_FIDUCIARY_ASSIGNMENT, SURETY_INSURANCE ou OTHER
     * @param assetKind        VEHICLE, REAL_ESTATE ou OTHER
     * @param titleExternalIds identificadores externos dos títulos cobertos (vazio = todos do contrato)
     */
    record CollateralRecord(UUID creditorId, String contractExternalId, String externalId, String type,
                            String description, String assetKind, String plate, String renavam, String chassis,
                            Integer manufactureYear, Integer modelYear, String registryNumber, String registryOffice,
                            String municipality, String state, String registrationAuthority,
                            String registrationNumber, LocalDate registrationDate, List<String> titleExternalIds) {

        public CollateralRecord {
            titleExternalIds = titleExternalIds == null ? List.of() : List.copyOf(titleExternalIds);
        }
    }

    /** @param source CREDITOR, APPRAISER, FIPE, MARKET ou AUCTION (padrão CREDITOR) */
    record CollateralAppraisalRecord(UUID collateralId, BigDecimal amount, LocalDate appraisalDate, String source,
                                     String notes) {
    }

    record ImportSummary(UUID importBatchId, UUID creditorId, UUID portfolioId, int titlesCreated, int titlesUpdated,
                         int debtorsAffected) {
    }
}
