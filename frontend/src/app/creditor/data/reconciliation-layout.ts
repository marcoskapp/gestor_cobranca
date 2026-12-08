/**
 * Layout v1 do arquivo de baixas do credor (CSV), mostrado na própria janela do arquivo para quem vai integrar no
 * sistema de gestão do credor. Os nomes das colunas e os códigos dos valores são estáveis (mudam só com versão nova
 * do layout, no cabeçalho `X-Layout-Version` e na linha CABECALHO). Espelho de docs/negocio/layout-baixas-credor.md.
 */
export const RECONCILIATION_LAYOUT_VERSION = 1;

export const RECONCILIATION_FORMAT =
  'Planilha CSV em UTF-8, separada por ponto e vírgula (;), com ponto como separador decimal e datas no formato AAAA-MM-DD.';

export interface ReconciliationColumn {
  name: string;
  description: string;
}

export const RECONCILIATION_COLUMNS: readonly ReconciliationColumn[] = [
  { name: 'id_movimento', description: 'Código único da linha, o mesmo em todos os arquivos e no "Código do movimento" da ficha do demonstrativo. Use para não dar a mesma baixa duas vezes.' },
  {
    name: 'tipo_movimento',
    description:
      'PAGAMENTO, ESTORNO, DESCONTO, ESTORNO_DESCONTO ou PERDAO (reservado; não ocorre hoje). A linha CABECALHO traz o credor, o período, quando o arquivo foi gerado e a versão do layout; as linhas TOTAL somam cada tipo.',
  },
  { name: 'id_movimento_estornado', description: 'No estorno, o id_movimento do pagamento ou do desconto estornado.' },
  { name: 'data_disponivel', description: 'Dia em que a linha ficou disponível para o arquivo (o período escolhido usa esta data).' },
  { name: 'data_pagamento', description: 'Dia do pagamento.' },
  { name: 'data_movimento', description: 'Dia do pagamento ou, no estorno, do estorno.' },
  { name: 'id_titulo', description: 'Número do título como veio na carga; mascarado quando os dados do titular foram eliminados.' },
  { name: 'parcela', description: 'Parcela do título, quando houver.' },
  { name: 'contrato', description: 'Contrato do título, quando houver.' },
  { name: 'referencia_mascarada', description: 'S quando os dados do titular foram eliminados; N nos demais casos.' },
  { name: 'valor_principal', description: 'Parte do valor que abateu o principal.' },
  { name: 'valor_juros', description: 'Parte do valor que abateu os juros (inclui os juros do parcelamento do acordo).' },
  { name: 'valor_multa', description: 'Parte do valor que abateu a multa.' },
  { name: 'valor_encargos', description: 'Parte do valor que abateu os encargos (inclui a correção monetária).' },
  { name: 'valor_honorarios', description: 'Parte do valor que abateu os honorários.' },
  { name: 'valor_total', description: 'Valor da linha (negativo no estorno).' },
  { name: 'componentes_disponiveis', description: 'N quando só há o valor total, sem a divisão; nesse caso as colunas de valor por parte ficam vazias.' },
  { name: 'honorarios_assessoria', description: 'Honorários que ficaram com a assessoria.' },
  { name: 'honorarios_credor', description: 'Honorários que cabem ao credor.' },
  { name: 'meio', description: 'PIX, BOLETO, CARTAO, TRANSFERENCIA, DINHEIRO ou OUTRO.' },
  { name: 'recebido_por', description: 'ASSESSORIA ou CREDOR (pago diretamente ao credor).' },
  { name: 'acordo_id', description: 'Código do acordo, quando o pagamento foi de um acordo.' },
  { name: 'acordo_valor', description: 'Valor total do acordo.' },
  { name: 'acordo_parcelas', description: 'Quantidade de parcelas do acordo.' },
  { name: 'parcelas_pagas', description: 'Parcelas do acordo pagas nesta linha, separadas por ponto e vírgula e entre aspas (ex.: "3;4").' },
  { name: 'situacao_titulo_apos', description: 'Título fora de acordo, logo depois do movimento: ABERTO (na tela, "Em cobrança"), QUITADO, SUSPENSO, CANCELADO ou DEVOLVIDO.' },
  {
    name: 'situacao_acordo_apos',
    description: 'Acordo, logo depois do movimento: FORMALIZADO, EM_PAGAMENTO (na tela, "Acordo em andamento"), QUITADO, QUEBRADO, CANCELADO ou RENEGOCIADO.',
  },
  { name: 'situacao_titulo_atual', description: 'Situação do título na geração do arquivo (mesmos códigos de situacao_titulo_apos).' },
  { name: 'demonstrativo_numero', description: 'Número do demonstrativo em que o valor foi incluído. Vazio: ainda vai entrar no próximo demonstrativo.' },
];
