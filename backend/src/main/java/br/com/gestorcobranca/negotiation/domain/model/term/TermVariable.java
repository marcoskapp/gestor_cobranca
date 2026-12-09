package br.com.gestorcobranca.negotiation.domain.model.term;

import java.util.Arrays;
import java.util.Optional;

/**
 * Campos que o texto do modelo de termo pode usar, escritos como {@code {{nome}}}. Lista fechada: qualquer outro
 * marcador é recusado ao salvar. Os valores vêm só do termo já montado para a proposta (nunca de consulta nova) e são
 * inseridos numa passagem única, sem reavaliar o resultado.
 */
public enum TermVariable {

    CREDOR_NOME("credor_nome", "Nome do credor (nome fantasia ou razão social)"),
    CREDOR_RAZAO_SOCIAL("credor_razao_social", "Razão social do credor"),
    CREDOR_CNPJ("credor_cnpj", "CNPJ do credor"),
    DEVEDOR_NOME("devedor_nome", "Nome do devedor"),
    DEVEDOR_DOCUMENTO("devedor_documento", "CPF ou CNPJ do devedor (mascarado ou completo, como definido no modelo)"),
    VALOR_TOTAL("valor_total", "Valor total do acordo"),
    VALOR_NEGOCIADO("valor_negociado", "Valor negociado (sem os juros do parcelamento)"),
    DESCONTO("desconto", "Desconto concedido"),
    QUANTIDADE_PARCELAS("quantidade_parcelas", "Quantidade de pagamentos"),
    DATA_EMISSAO("data_emissao", "Data de emissão do termo"),
    CIDADE("cidade", "Cidade de assinatura definida no modelo"),
    NUMERO_PROPOSTA("numero_proposta", "Número da proposta");

    private final String key;
    private final String description;

    TermVariable(String key, String description) {
        this.key = key;
        this.description = description;
    }

    public String key() {
        return key;
    }

    public String description() {
        return description;
    }

    public static Optional<TermVariable> byKey(String key) {
        return Arrays.stream(values()).filter(v -> v.key.equals(key)).findFirst();
    }
}
