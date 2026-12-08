# Arquivo de baixas do credor — layout v1

Arquivo para o credor dar baixa, no sistema de gestão dele, dos títulos pagos, estornados e descontados que a
assessoria registrou (pedido do responsável de 02/12/2026). Baixado no portal do credor, em **Prestação de contas →
Arquivo de baixas**, por quem tem o perfil **Financeiro** ou **Gestão de recuperação** (permissão
`CREDITOR_RECONCILIATION_EXPORT`). Desenho técnico em [portal-credor.md](../tecnico/desenho/portal-credor.md) e
[prestacao-de-contas.md](../tecnico/desenho/prestacao-de-contas.md); decisões 1684–1699; ADR
[0013](../arquitetura/adr/0013-settlement-le-referencia-do-titulo-pelo-debt.md).

Diferente do [CSV do demonstrativo](layout-demonstrativo-prestacao-contas.md), que é a memória do demonstrativo (um
registro por recebimento, comissão e totais de controle), este arquivo é **um registro por movimento × título** e não
depende do demonstrativo estar fechado.

## 1. Formato

- CSV em UTF-8 (sem BOM), separador `;`, fim de linha CRLF; campos com `;`, aspas ou quebra de linha vão entre aspas.
- Valores com ponto decimal e duas casas (`1234.50`, negativos com `-`); datas `AAAA-MM-DD`.
- Textos que começariam com `=`, `+`, `-`, `@`, tabulação ou retorno de carro (exceto números) recebem um apóstrofo à
  frente, para a planilha não os tratar como fórmula.
- Nome: `conciliacao-<inicio>-a-<fim>.csv`. Cabeçalhos HTTP: `X-Content-SHA256` (SHA-256 do conteúdo, sempre presente;
  o portal confere antes de salvar) e `X-Layout-Version: 1`.
- Ordem das linhas:
  1. nomes das colunas (§2);
  2. uma linha `CABECALHO`;
  3. as linhas de movimento, por data de disponibilização, recebimento e movimento;
  4. quatro linhas `TOTAL`, uma por tipo (`PAGAMENTO`, `ESTORNO`, `DESCONTO`, `ESTORNO_DESCONTO`), mesmo zeradas.

**Linha `CABECALHO`**: `id_movimento` = `LAYOUT_V1`; `tipo_movimento` = `CABECALHO`; `id_movimento_estornado` = nome
do credor (nome de exibição: o nome fantasia; sem ele, a razão social); `data_disponivel` = início do período; `data_pagamento` = fim do período; `data_movimento` =
instante da geração (ISO-8601, UTC). As demais colunas vão vazias.

**Linhas `TOTAL`**: `id_movimento` = `TOTAL`; `tipo_movimento` = código do tipo; `valor_principal` a `valor_total`,
`honorarios_assessoria` e `honorarios_credor` = soma das linhas daquele tipo (componentes só das linhas com
`componentes_disponiveis = S`). As demais colunas vão vazias.

## 2. Colunas (layout v1)

| # | Coluna | Conteúdo |
| --- | --- | --- |
| 1 | `id_movimento` | identificador estável do movimento (UUID). O mesmo movimento tem sempre o mesmo id: use-o para não baixar duas vezes quando os períodos de dois arquivos se sobrepõem |
| 2 | `tipo_movimento` | `PAGAMENTO`, `ESTORNO` (estorno do pagamento), `DESCONTO` (desconto concedido ao título pelo pagamento que quitou o acordo), `ESTORNO_DESCONTO` (estorno do desconto, junto com o do pagamento que o concedeu), `PERDAO` (reservado: não ocorre hoje) |
| 3 | `id_movimento_estornado` | nos estornos, o `id_movimento` estornado; vazio nos demais |
| 4 | `data_disponivel` | data em que o movimento passou a sair no arquivo (é ela que define o período, §3) |
| 5 | `data_pagamento` | data do pagamento (no estorno, a do pagamento estornado) |
| 6 | `data_movimento` | data do movimento: a do pagamento, ou a do estorno |
| 7 | `id_titulo` | identificação do título no credor, como veio na carga (sem a parcela); mascarada quando os dados do titular foram eliminados |
| 8 | `parcela` | parcela do título no credor (vazio se não houver) |
| 9 | `contrato` | identificação do contrato de origem no credor (vazio se não houver) |
| 10 | `referencia_mascarada` | `S` quando o titular foi eliminado e `id_titulo` está mascarado; `N` nos demais |
| 11 | `valor_principal` | parte do valor no principal (vazio se `componentes_disponiveis = N`) |
| 12 | `valor_juros` | juros — inclui os juros do parcelamento do acordo |
| 13 | `valor_multa` | multa |
| 14 | `valor_encargos` | encargos — inclui a correção monetária da negociação |
| 15 | `valor_honorarios` | honorários cobrados do devedor |
| 16 | `valor_total` | valor do movimento no título (negativo nos estornos); com componentes, é a soma das colunas 11 a 15 |
| 17 | `componentes_disponiveis` | `S` com a divisão por componente; `N` quando o pagamento foi registrado antes da divisão existir (só o total) |
| 18 | `honorarios_assessoria` | parte dos honorários do recebimento que fica com a assessoria, rateada entre os títulos do recebimento pelo componente de honorários de cada linha (quando todas têm a divisão e há honorários; senão pelo valor total); vazio em desconto e no ainda não apurado |
| 19 | `honorarios_credor` | parte dos honorários repassada ao credor, rateada da mesma forma |
| 20 | `meio` | `PIX`, `BOLETO`, `CARTAO`, `TRANSFERENCIA`, `DINHEIRO`, `OUTRO` |
| 21 | `recebido_por` | `ASSESSORIA` (conta da assessoria ou meio integrado) ou `CREDOR` (pago diretamente ao credor) |
| 22 | `acordo_id` | identificador do acordo (vazio no título avulso) |
| 23 | `acordo_valor` | valor total do acordo |
| 24 | `acordo_parcelas` | número de parcelas do acordo |
| 25 | `parcelas_pagas` | parcelas do acordo pagas por este movimento, separadas por `;` (ex.: `3;4`, vai entre aspas) |
| 26 | `situacao_titulo_apos` | situação do título logo depois do pagamento (só título avulso): `ABERTO` (na tela, "Em cobrança"), `QUITADO`, `SUSPENSO`, `CANCELADO`, `DEVOLVIDO` |
| 27 | `situacao_acordo_apos` | situação do acordo logo depois do pagamento (só acordo): `FORMALIZADO`, `EM_PAGAMENTO` (na tela, "Acordo em andamento"), `QUITADO`, `QUEBRADO`, `CANCELADO`, `RENEGOCIADO` |
| 28 | `situacao_titulo_atual` | situação do título na geração do arquivo (mesmos códigos da coluna 26) |
| 29 | `demonstrativo_numero` | número do demonstrativo em que o movimento foi prestado (enviado ao credor); vazio = **ainda não prestado** |

Nada de nome, documento, contato, pagador, texto livre, negociador, alçada, score ou retenção (RS-131). Desconto sai só
pelo valor (sem percentual de política nem alçada).

## 3. Regras

- **Período** = `data_disponivel`. Entram só pagamentos **confirmados**; quando a carteira exige conciliação bancária
  (decisão 106), só depois de **conciliados**. A data é o dia em que o movimento passou a sair:
  - pago diretamente ao credor → dia do registro;
  - carteira sem exigência de conciliação → dia da apuração;
  - carteira com exigência → dia em que a conciliação foi processada;
  - regra de comissão ainda não publicada → tratado como "exige conciliação" (conservador), salvo pago ao credor;
  - estorno → dia do registro, e só depois de o pagamento estornado estar disponível (se ficar disponível depois, os
    estornos saem no mesmo dia).
  Por isso um arquivo de um período já passado, baixado de novo, não ganha linhas novas.
- **Estorno posterior** sai como linha nova `ESTORNO` (valores negativos), ligada ao pagamento por
  `id_movimento_estornado`; o arquivo anterior não muda. O rateio do estorno entre os títulos (e componentes) é
  calculado uma vez, no registro, e gravado.
- **Desconto**: sai junto com o pagamento que o concedeu (mesma disponibilidade e demonstrativo). O estorno desse
  pagamento estorna o desconto junto (`ESTORNO_DESCONTO`), e o saldo do título volta inteiro.
- **Honorários**: os honorários e a comissão apurados para o recebimento inteiro são rateados entre os títulos dele pelos
  maiores restos, em centavos (a soma é exata).
- **Tetos**: período de até 366 dias; até 100 mil linhas e 20 MB (acima: erro `reconciliation.too_large`, "escolha um
  período menor"). Gerado na hora e não guardado; 5 por minuto por pessoa.
- **Mudança de layout** (coluna nova, removida ou reordenada, código novo) = nova versão (`LAYOUT_V2`,
  `X-Layout-Version: 2`); a versão 1 não muda.
- Limitação conhecida: correção monetária continua em `valor_encargos` e juros do parcelamento em `valor_juros` (o razão
  do título não os separa).
