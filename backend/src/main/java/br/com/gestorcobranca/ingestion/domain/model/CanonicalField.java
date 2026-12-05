package br.com.gestorcobranca.ingestion.domain.model;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Campos canônicos de uma linha de carga. Todo layout de credor mapeia suas colunas para estes
 * campos; o layout padrão usa o próprio {@link #column()} como cabeçalho. A especificação completa
 * (formatos aceitos, obrigatoriedade, exemplo) está em {@code docs/negocio/layout-importacao.md}; a versão
 * do layout canônico é {@link FileLayout#STANDARD_VERSION}. Campos novos são sempre opcionais e
 * acrescentados ao fim, para que arquivos de versões anteriores continuem válidos.
 * <p>
 * {@code personal} indica dado pessoal do devedor: em relatórios de erro o valor é sempre
 * mascarado integralmente.
 */
public enum CanonicalField {

    DEBTOR_DOCUMENT("documento", true, true),
    DEBTOR_NAME("nome", true, true),
    PERSON_TYPE("tipo_pessoa", false, false),
    BIRTH_DATE("data_nascimento", false, true),
    PHONE_1("telefone_1", false, true),
    WHATSAPP_1("whatsapp_1", false, false),
    PHONE_2("telefone_2", false, true),
    WHATSAPP_2("whatsapp_2", false, false),
    PHONE_3("telefone_3", false, true),
    WHATSAPP_3("whatsapp_3", false, false),
    EMAIL_1("email_1", false, true),
    EMAIL_2("email_2", false, true),
    ADDRESS_STREET("endereco_logradouro", false, true),
    ADDRESS_NUMBER("endereco_numero", false, true),
    ADDRESS_COMPLEMENT("endereco_complemento", false, true),
    ADDRESS_DISTRICT("endereco_bairro", false, true),
    ADDRESS_CITY("endereco_cidade", false, false),
    ADDRESS_STATE("endereco_uf", false, false),
    ADDRESS_ZIP("endereco_cep", false, true),
    CONTRACT_NUMBER("contrato", false, false),
    PRODUCT("produto", false, false),
    CONTRACT_DATE("data_contrato", false, false),
    CONTRACT_AMOUNT("valor_contrato", false, false),
    TITLE_EXTERNAL_ID("id_titulo", true, false),
    INSTALLMENT_NUMBER("parcela", false, false),
    DUE_DATE("vencimento", true, false),
    PRINCIPAL_AMOUNT("valor_principal", true, false),
    REPORTED_BALANCE("saldo", false, false),
    BALANCE_REFERENCE_DATE("data_saldo", false, false),
    TITLE_SITUATION("situacao", false, false),
    // natureza do título (contrato de origem)
    INSTRUMENT_TYPE("natureza_titulo", false, false),
    EXECUTIVE_TITLE("titulo_executivo", false, false),
    // coobrigados do contrato (até dois por linha)
    CO_OBLIGOR_1_DOCUMENT("coobrigado_1_documento", false, true),
    CO_OBLIGOR_1_NAME("coobrigado_1_nome", false, true),
    CO_OBLIGOR_1_ROLE("coobrigado_1_papel", false, false),
    CO_OBLIGOR_1_SINCE("coobrigado_1_desde", false, false),
    CO_OBLIGOR_2_DOCUMENT("coobrigado_2_documento", false, true),
    CO_OBLIGOR_2_NAME("coobrigado_2_nome", false, true),
    CO_OBLIGOR_2_ROLE("coobrigado_2_papel", false, false),
    CO_OBLIGOR_2_SINCE("coobrigado_2_desde", false, false),
    // garantia do contrato (uma por linha) e sua avaliação
    COLLATERAL_EXTERNAL_ID("garantia_id", false, false),
    COLLATERAL_TYPE("garantia_tipo", false, false),
    COLLATERAL_ASSET_KIND("garantia_bem", false, false),
    COLLATERAL_DESCRIPTION("garantia_descricao", false, false),
    COLLATERAL_PLATE("garantia_placa", false, true),
    COLLATERAL_RENAVAM("garantia_renavam", false, true),
    COLLATERAL_CHASSIS("garantia_chassi", false, true),
    COLLATERAL_MANUFACTURE_YEAR("garantia_ano_fabricacao", false, false),
    COLLATERAL_MODEL_YEAR("garantia_ano_modelo", false, false),
    COLLATERAL_REGISTRY_NUMBER("garantia_matricula", false, true),
    COLLATERAL_REGISTRY_OFFICE("garantia_cartorio", false, false),
    COLLATERAL_MUNICIPALITY("garantia_municipio", false, false),
    COLLATERAL_STATE("garantia_uf", false, false),
    COLLATERAL_LIEN_AUTHORITY("garantia_gravame_orgao", false, false),
    COLLATERAL_LIEN_NUMBER("garantia_gravame_numero", false, false),
    COLLATERAL_LIEN_DATE("garantia_gravame_data", false, false),
    APPRAISAL_AMOUNT("avaliacao_valor", false, false),
    APPRAISAL_DATE("avaliacao_data", false, false),
    APPRAISAL_SOURCE("avaliacao_fonte", false, false),
    // cobrança B2B (docs/tecnico/desenho/cobranca-b2b.md §3 a §5): nome fantasia, pessoa de contato e representantes
    TRADE_NAME("nome_fantasia", false, true),
    PHONE_1_PERSON("telefone_1_contato", false, true),
    PHONE_1_PERSON_ROLE("telefone_1_papel", false, false),
    PHONE_2_PERSON("telefone_2_contato", false, true),
    PHONE_2_PERSON_ROLE("telefone_2_papel", false, false),
    PHONE_3_PERSON("telefone_3_contato", false, true),
    PHONE_3_PERSON_ROLE("telefone_3_papel", false, false),
    EMAIL_1_PERSON("email_1_contato", false, true),
    EMAIL_1_PERSON_ROLE("email_1_papel", false, false),
    EMAIL_2_PERSON("email_2_contato", false, true),
    EMAIL_2_PERSON_ROLE("email_2_papel", false, false),
    REPRESENTATIVE_1_DOCUMENT("representante_1_documento", false, true),
    REPRESENTATIVE_1_NAME("representante_1_nome", false, true),
    REPRESENTATIVE_1_ROLE("representante_1_papel", false, false),
    REPRESENTATIVE_1_NEGOTIATES("representante_1_negocia", false, false),
    REPRESENTATIVE_2_DOCUMENT("representante_2_documento", false, true),
    REPRESENTATIVE_2_NAME("representante_2_nome", false, true),
    REPRESENTATIVE_2_ROLE("representante_2_papel", false, false),
    REPRESENTATIVE_2_NEGOTIATES("representante_2_negocia", false, false),
    // motivo do cancelamento informado pelo credor (só com situacao CANCELADO; devolução B2B fase B3). Texto livre do
    // credor: tratado como pessoal para sair mascarado nas prévias e relatórios (minimização, SEG-20261205-63)
    CANCELLATION_REASON("motivo_cancelamento", false, true);

    private static final Map<String, CanonicalField> BY_COLUMN = Arrays.stream(values())
            .collect(Collectors.toUnmodifiableMap(CanonicalField::column, Function.identity()));

    private final String column;
    private final boolean required;
    private final boolean personal;

    CanonicalField(String column, boolean required, boolean personal) {
        this.column = column;
        this.required = required;
        this.personal = personal;
    }

    /** Nome da coluna no layout padrão e da chave nos registros da API. */
    public String column() {
        return column;
    }

    public boolean required() {
        return required;
    }

    public boolean personal() {
        return personal;
    }

    public static Optional<CanonicalField> byColumn(String column) {
        return column == null ? Optional.empty() : Optional.ofNullable(BY_COLUMN.get(normalizeHeader(column)));
    }

    /**
     * Normaliza um cabeçalho para comparação: minúsculas, sem acentos, sem espaços nas pontas e
     * com espaços internos reduzidos a um. "Data de Nascimento " e "data de nascimento" casam.
     */
    public static String normalizeHeader(String header) {
        String stripped = Normalizer.normalize(header.strip(), Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return stripped.replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
}
