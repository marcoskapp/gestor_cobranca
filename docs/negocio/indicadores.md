# Indicadores dos painéis — definições, fórmulas e denominadores

Contrato com a operação para os painéis do produto (F11 painel operacional, F18 relatórios de recuperação e produtividade; escopo §7 e M08). Cada indicador tem **fórmula e denominador explícitos**; os painéis mostram sempre a base ("1.100 de 4.000"), nunca uma taxa sozinha. Mudança de fórmula exige atualizar este documento e os testes com resultado conferido à mão (`AnalyticsIndicatorsIT`, `IndicatorsTest`). Desenho técnico em [`tecnico/desenho/analytics.md`](../tecnico/desenho/analytics.md). O texto que o usuário lê no "i" de cada indicador (o que é, como é calculado, como usar) fica no catálogo de informação contextual (`frontend/src/app/core/onboarding/manual/indicators/content/paineis.ts`, [`tecnico/desenho/ux.md`](../tecnico/desenho/ux.md) §8.6): ao mudar uma fórmula aqui, atualize também esse texto e rode `npm run knowledge`.

## 1. Regras gerais

| Regra | Definição |
| --- | --- |
| Valor recuperado | **Pagamento confirmado** (pelo provedor, pelo extrato ou por segunda pessoa), alocado a título ou acordo, **líquido de estornos**. É a mesma base do demonstrativo de prestação de contas ao credor (recebimentos do `settlement`). |
| Acordo não pago não é recuperação | O valor acordado aparece separado ("valor acordado" × "valor pago") e nunca entra no recuperado. |
| Liberação judicial não é recuperação | No painel jurídico, a soma dos valores liberados pelo juízo (alvarás e levantamentos lançados nos andamentos) chama-se **valor liberado judicialmente**; só vira recuperado quando o pagamento é confirmado e alocado (decisão 713). |
| Data do fato | Pagamento: data do pagamento. Estorno: data do estorno (o período em que o pagamento entrou não muda). Acordo: data da formalização (safra). Datas no fuso de operação (`America/Sao_Paulo`). |
| Período | Inclusive nas duas pontas; até 400 dias por consulta. |
| Taxas | Fração com 4 casas (arredondamento *half-even*), exibida em %. Denominador zero → indicador **indisponível** ("sem base no período"), nunca 0%. |
| "Dados até" | Os conjuntos consolidados são atualizados a cada 15 minutos (e sob demanda). O painel mostra o instante a partir do qual os números valem. |
| Escopo | Cada pessoa vê só os credores do seu escopo. Dados por pessoa seguem as permissões de desempenho: operador vê só o próprio, supervisor a si e às equipes que supervisiona, gestor/financeiro/auditor todos. |
| Pessoa no indicador | Negociador = quem **fechou** o acordo (formalizou). Acordos fechados pelo assistente, pelo portal ou por campanha ficam em "Sem negociador humano" quando o painel agrupa por pessoa. |
| Tipo de pessoa (corte PF/PJ) | Carteira, recuperação e conversão filtram e agrupam por **pessoa física (CPF)** ou **pessoa jurídica (CNPJ, inclui MEI)**, pelo cadastro do devedor (decisões 1987 e 1991). Título, interação, proposta e acordo usam o devedor deles; o caso, o espelho do cadastro; o recebimento, o devedor do recebimento ou, sem ele, o do acordo. Vale o tipo **atual** do cadastro (o histórico é reclassificado se ele mudar). Sem tipo (na prática, recebimento avulso sem devedor nem acordo) = **"Não informado"**, que aparece no agrupamento e não entra no filtro PF nem no PJ. Produtividade, confiabilidade, contestações e alertas da Receita não têm o corte (o painel avisa). Com o corte, os números não levam a listas (nenhuma separa PF e PJ). |

## 2. Carteira (painel operacional)

Posição na data do último refresh (o período não se aplica).

| Indicador | Fórmula | Denominador |
| --- | --- | --- |
| Valor da carteira | soma do saldo em aberto dos títulos em cobrança (`OPEN` ou `SUSPENDED`, saldo > 0) | — |
| Saldo vencido | soma do saldo em aberto dos títulos com vencimento anterior à data de referência | **participação** = saldo vencido ÷ valor da carteira |
| Saldo elegível | soma do saldo elegível dos casos não encerrados (elegível = pode ser cobrado: sem contestação bloqueante, suspensão, restrição ou jurídico) | **participação** = saldo elegível ÷ saldo em aberto dos casos não encerrados |
| Casos por estado | casos não encerrados por estado, com saldo em aberto e elegível | — |
| Fila pendente | casos elegíveis aguardando na fila (sem negociador atribuído), por fila | **participação** = casos na fila ÷ casos elegíveis |
| Faixa de atraso | dias entre o vencimento (título) ou o vencimento mais antigo (caso) e a data de referência: a vencer, até 30, 31–90, 91–180, 181–360, mais de 360 | — |

Filtros: credor, carteira e tipo de pessoa (§1). Operador, equipe e canal não se aplicam à posição (o painel avisa).
**Carteira por tipo de pessoa**: valor da carteira, saldo vencido e casos em aberto de PF, PJ e "Não informado".

## 3. Recuperação

| Indicador | Fórmula | Denominador |
| --- | --- | --- |
| Recebido bruto | soma dos recebimentos confirmados no período | — |
| Estornado | soma dos estornos com data no período | **participação dos estornos** = estornado ÷ recebido bruto |
| **Valor recuperado líquido** | recebido bruto − estornado | — |
| **Taxa de recuperação** | recuperado líquido no período ÷ **saldo elegível atribuível no início do período** | soma, nos casos com saldo elegível > 0, do último saldo elegível informado antes de 00:00 do primeiro dia do período |
| Tempo até o recebimento | dias entre a formalização do acordo e o seu 1º recebimento, para os acordos cujo 1º recebimento caiu no período; média, mediana e percentil 90 | quantidade de acordos da amostra |
| Custo por real recuperado | comissão variável a pagar aos negociadores (extratos aprovados ou exportados) ÷ recuperado líquido, **nos meses inteiros** contidos no período | recuperado líquido dos mesmos meses |

Quebras da taxa de recuperação: por credor e carteira (do caso), por operador/equipe (o saldo é do **responsável pelo caso** no início do período; o recuperado é de quem **fechou** o acordo — mesma leitura do módulo de remuneração variável). Por canal, origem, faixa de atraso, tipo de pessoa ou período a taxa não é segmentável (o saldo inicial não tem essas dimensões) e o painel mostra "não se aplica a este recorte"; com o filtro de tipo de pessoa, a taxa total também não se aplica. Recuperações de casos que entraram durante o período entram no numerador; o denominador é a carteira trabalhável no início — leitura usual de mercado, explícita para não ser confundida com "recuperado ÷ carteira recebida".

**Origem do recebimento**: Negociador (fechou sozinho, com copiloto ou negociou de fato depois da transferência do assistente), Assistente (fechou sozinho ou deixou pronto e o humano só confirmou), Portal, Campanha e Sem acordo (pagamento direto de título).

**Custo**: indisponível com qualquer recorte (credor, carteira, canal, pessoa, tipo de pessoa — o extrato do negociador não se divide), para quem não vê todos os negociadores, com menos de 3 extratos (privacidade da remuneração individual) ou sem mês inteiro no período. **Custos de canal** (tarifas de WhatsApp, SMS, telefonia) ainda não existem no produto e estão listados como indicador sem fonte.

## 4. Conversão

| Indicador | Fórmula | Denominador |
| --- | --- | --- |
| Contatos efetivos | interações com tabulação de contato efetivo (pessoa certa) no período, de negociadores e do assistente | — |
| Propostas | propostas registradas no período (qualquer situação, inclusive recusadas) | — |
| Acordos | acordos formalizados no período (safra) | — |
| 1ª parcela paga | acordos da safra com a parcela nº 1 paga integralmente | — |
| Contato → proposta | propostas ÷ contatos efetivos | contatos efetivos |
| Proposta → acordo | acordos ÷ propostas | propostas |
| Acordo → 1ª parcela | acordos com 1ª parcela paga ÷ acordos | acordos da safra |
| Contato → acordo | acordos ÷ contatos efetivos | contatos efetivos |
| Valor acordado | soma do valor total dos acordos da safra | — |
| Valor pago | soma dos recebimentos dos acordos da safra (qualquer data), líquidos de estornos | **pago sobre acordado** = valor pago ÷ valor acordado |
| Parcelas pagas | parcelas de acordo pagas integralmente no período (qualquer safra) e o valor delas | — |
| Renegociações | acordos da safra que substituem outro acordo | ÷ acordos da safra |
| Quebra precoce 30/60/90 | acordos da safra **maduros** (formalizados há pelo menos a janela) quebrados até a janela ÷ acordos maduros | acordos maduros na janela |

A **quebra precoce da qualidade do assistente** (assistente × humanos) usa o mesmo critério, com a janela do assistente (padrão 60 dias): só os acordos do período já expostos ao risco entram no denominador; os ainda dentro da janela aparecem à parte como **em maturação** (decisão 712).

O funil é **de fluxo**: cada etapa conta os eventos do período, não necessariamente as mesmas pessoas (por isso contato → proposta pode passar de 100% quando há propostas de contatos de períodos anteriores ou do portal). Por origem do acordo, contatos e propostas não se aplicam. Por tipo de pessoa, todo o funil e a safra se dividem
(contato e proposta pelo devedor deles; acordo pelo devedor do acordo): quebra precoce, acordo → 1ª parcela e pago
sobre acordado de PF e de PJ.

## 5. Produtividade

A partir dos fatos do módulo de remuneração variável (mesmas definições do extrato do negociador — [`remuneracao-variavel.md`](../tecnico/desenho/remuneracao-variavel.md) §2). Somente negociadores humanos.

| Indicador | Fórmula | Denominador |
| --- | --- | --- |
| Casos trabalhados | casos com ao menos uma interação da pessoa no período; por equipe e no total, soma das pessoas | — |
| Tentativas | interações de saída registradas | — |
| Contatos efetivos | interações com contato efetivo | **taxa** = contatos efetivos ÷ tentativas |
| Tempo médio de atendimento (TMA) | tempo de conversação das chamadas atendidas ÷ chamadas atendidas | chamadas atendidas |
| Horas logadas | união das sessões autenticadas por dia | — |
| Acordos | acordos formalizados pela pessoa no período | — |
| Acordos por hora logada | acordos ÷ horas logadas | horas logadas (indisponível com filtro de credor, carteira ou canal: o tempo logado não se divide) |
| Recuperado líquido | valor recuperado dos acordos fechados pela pessoa | — |

Equipe = composição atual (o cadastro de equipes não guarda histórico); uma pessoa em duas equipes conta nas duas.

## 6. Confiabilidade

| Indicador | Fórmula | Denominador |
| --- | --- | --- |
| Falha em instruções de pagamento | instruções (Pix/boleto/link) criadas no período em situação de falha, por causa | instruções criadas no período |
| Chamadas com falha | chamadas criadas no período com falha | chamadas do período |
| Extratos com falha | importações de extrato bancário com falha | importações do período |
| Mensagens com falha | mensagens enviadas (saída) no período com falha, por causa | mensagens de saída do período |
| Linhas de extrato duplicadas | linhas ignoradas por duplicidade | linhas importadas no período |
| Pagamentos em duplicidade | divergências de pagamento duplicado abertas no período | — |
| SLA de 1ª resposta estourado | conversas que passaram do limite de 1ª resposta sem resposta (evento `conversation.sla_breached`) | — |
| Divergências de conciliação | abertas no período (por tipo), em aberto agora (com valor), resolvidas no período e mediana de horas até a resolução | — |
| Processamentos em falha (DEAD) | trabalhos assíncronos esgotados, por tipo (agora) e taxa no período | trabalhos concluídos no período |
| Importações de carteira | lotes concluídos no período: falhas, mediana e p95 do tempo de processamento, linhas com erro | lotes / linhas lidas |

Processamentos não têm credor: só aparecem para quem vê todos os credores. **Mensagens duplicadas do provedor** são descartadas na entrada (só existe a métrica técnica `communication.webhook.requests{outcome=DUPLICATE}`) e estão listadas como indicador sem fonte no produto.

## 7. Contestações

Painel `/paineis/contestacoes` (`DASHBOARD_VIEW`, `REPORT_VIEW` ou `DISPUTE_MANAGE`), filtros de período, credor e carteira (canal não se aplica). Regras de negócio em [contestacoes.md](contestacoes.md). "Agora" = data de referência (hoje no fuso da operação ou o fim do período, se anterior).

| Indicador | Fórmula | Denominador |
| --- | --- | --- |
| Abertas no período | contestações com abertura no período (todas as origens); também resolvidas e desistências no período | — |
| Em aberto agora / vencidas | contestações abertas ou em análise na data de referência; vencidas = com prazo de resposta ao devedor já passado | — |
| Resolvidas no prazo | resolvidas no período com resolução até o prazo de resposta ao devedor (desistências fora) | resolvidas no período |
| Tempo médio de resolução | média de dias entre abertura e resolução | resolvidas no período |
| Procedência | resolvidas como procedentes ou parcialmente procedentes | resolvidas no período |
| Retorno do credor | pedidos ao credor enviados no período, respondidos (tela ou API) e média de horas do envio à resposta | pedidos respondidos |
| Aguardando o credor / vencidos | pedidos enviados sem resposta na data de referência; vencidos = passaram do prazo pedido ao credor | — |
| Fila por responsável | por responsável atual (e "sem responsável"): em aberto, prazo interno vencido, prazo de resposta vencido, aguardando o credor | — |

Por motivo, origem e credor: abertas, resolvidas, procedentes, procedência, no prazo, tempo médio, em aberto/vencidas e retorno do credor. **Escopo de pessoas** na fila por responsável: quem tem `DISPUTE_MANAGE` vê todos; os demais, só as pessoas do próprio escopo de desempenho (próprio ou equipe; o painel avisa). Exportação: relatório `disputes`.

## 9. Reclamações (por credor)

Tela Compliance → Reclamações → "Prazos e indicador" (`COMPLAINT_MANAGE`), período (padrão: mês corrente) por data de
negócio; credores fora do escopo do usuário não aparecem. Regras em
[conformidade.md](../tecnico/desenho/conformidade.md) §3.

| Indicador | Fórmula | Denominador |
| --- | --- | --- |
| Recebidas | reclamações com recebimento no período, todos os canais | — |
| Respondidas no prazo | respostas registradas no período com data da resposta (fuso de negócio) até o prazo da reclamação | — |
| Respondidas fora do prazo | respostas registradas no período depois do prazo | — |
| % no prazo | respondidas no prazo ÷ (no prazo + fora do prazo); sem respostas no período, "—" | respostas no período |
| Em aberto agora / vencidas agora | recebidas ou em tratamento hoje; vencidas = prazo anterior a hoje | — |

O prazo é o informado pelo canal no registro ou, sem ele, a regra do canal da assessoria (padrão de 10 dias corridos,
editável — não é prazo legal).

## 8. Exportação

Todo relatório pode ser exportado (permissão `REPORT_EXPORT`) em XLSX ou CSV (UTF-8 com BOM, separador `;`, números com ponto decimal), com os mesmos filtros e escopo da tela, em formato longo: seção, chave, rótulo, indicador, valor, numerador, denominador e observação (motivo de indisponibilidade). Cada exportação fica no log de acesso (`DATA_EXPORTED`, com o SHA-256 do arquivo).

## 10. Portal do credor (Início do próprio credor)

Tela Início do portal do credor (fatia 7; [portal-credor.md](portal-credor.md) §3), perfil do credor com
`CREDITOR_PORTAL_OVERVIEW`. Sempre e só do credor da sessão; período numa lista fechada — **este mês** (padrão, do dia 1
até hoje), **mês passado**, **últimos 3 meses** (o mês corrente e os dois anteriores) e **este ano** — comparado com o
período anterior de mesma duração (o mesmo trecho do mês anterior; o mês passado inteiro com o mês anterior inteiro).
Valores na data de corte do último refresh dos painéis ("dados até", a cada 15 min); "Atualizado às" é o instante da
resposta. Nunca por operador, equipe, canal ou origem; nada de comissão variável, custo ou motivo de suspensão. Regras em
`analytics.domain.service.CreditorIndicatorRules` e `analytics.domain.model.CreditorPeriod`.

| Indicador | Fórmula | Denominador |
| --- | --- | --- |
| Recuperado no período | pagamentos confirmados do credor com data do fato no período, menos os estornos (mesma base do §3 e da prestação de contas); a parte **paga direto ao credor** (recebimento `CREDITOR`, já confirmado pela assessoria) aparece separada e já está dentro do total; variação contra o período anterior; série fixa dos 6 últimos meses (o corrente incluído) e "por carteira" (as 5 com mais recuperado e "Outros" com as demais e o recebido sem carteira) | — |
| Acordos em dia (**número principal**) | acordos ativos (formalizados ou em pagamento) sem parcela vencida e não paga na data de corte ÷ acordos ativos; parcela vencida = vencimento antes da data de corte e situação fora de paga ou cancelada (parcialmente paga conta como vencida); acordo com a **quebra suspensa** por pagamento informado em análise conta como **em dia**; o cartão fica em alerta **abaixo de 80%** (o texto diz o motivo); sem acordo ativo, "—" | acordos ativos do credor |
| Saldo em cobrança | saldo em aberto dos títulos do credor em cobrança (em aberto ou suspensos, com saldo), na data de referência | — |
| Repasse estimado | líquido do período em aberto da prestação de contas, calculado agora e sujeito ao fechamento; a direção diz quem paga quem (a assessoria repassa ou o credor paga) | — |
| Aguardando você | contestações com pedido ao credor sem resposta, demonstrativos enviados sem aceite nem contestação (prazo de 10 dias corridos do envio, só lembrete) e pagamentos informados no portal recusados nos últimos 30 dias (aviso); "vence logo" = prazo de hoje até 2 dias; contados pelos mesmos filtros das listas de destino, sem cache | — |

## 11. Alertas da Receita (qualificação do devedor PJ)

Painel `/paineis/alertas-receita` (`DEBTOR_QUALIFY_VIEW` **e** `DASHBOARD_VIEW` ou `REPORT_VIEW`; decisão 1984), filtros
de período, credor e carteira (operador, equipe e canal não se aplicam). Nunca por pessoa nem por devedor. Regras dos
alertas em [qualificacao-devedor-pj.md](qualificacao-devedor-pj.md) e [debt.md](../tecnico/desenho/debt.md) §17.2;
desenho em [analytics.md](../tecnico/desenho/analytics.md) §12. Contagens por **alerta distinto**: o alerta de uma
empresa que deve a dois credores conta uma vez no total e uma vez em cada credor. O alerta liga-se ao credor pelo título
do devedor (em qualquer situação) ou pela coobrigação vigente; coobrigação não tem carteira. **Filial com a matriz
ativa** (só conferência, decisão 1838) aparece à parte e fica fora dos demais números.

| Indicador | Fórmula | Denominador |
| --- | --- | --- |
| Em aberto agora | alertas em aberto que a lista de revisão mostra (devedor ativo com título em cobrança; insolvência fora do marcador); à parte, os de filial | — |
| Em aberto por tempo | os em aberto agora por idade na hora da consulta: até 7, de 8 a 30 e mais de 30 dias (faixas informativas, sem meta; decisão 1985) | — |
| Em aberto por situação | os em aberto agora por situação na Receita (CNPJ baixado, inapto, suspenso, nulo; recuperação judicial; falência), com a coluna de filial | — |
| Abertos no período | alertas criados no período, fora os fechados por mês da base descartado; à parte, os de filial | — |
| Tratados no período | fechados no período por dispensa com motivo, registro da recuperação judicial ou da falência, ou devedor sem título em cobrança | — |
| Dispensa | dispensados no período | tratados no período |
| Tempo até tratar | média, mediana e p90 dos dias corridos da abertura ao fechamento | tratados no período |
| Fechados sem tratamento | fechados no período porque a situação mudou na Receita ou o mês da base foi descartado | — |
| Fechados por motivo | fechados no período por motivo (os cinco) | — |
| Tentativas com alerta aberto | interações de saída (de qualquer ator) com devedor pessoa jurídica (CNPJ, inclui MEI; decisão 1987) no período feitas enquanto havia alerta aberto que não é só de filial nem de mês descartado | interações de saída com devedor pessoa jurídica no período |
| Contato efetivo com alerta | tentativas de saída (de qualquer ator) com devedor pessoa jurídica no período, **com alerta aberto** (mesmo critério da linha anterior), que registraram contato efetivo (pessoa certa); no detalhe, a mesma taxa nas tentativas **sem alerta aberto**. Contato recebido não entra. Mostra onde o esforço cai, não o efeito da verificação (decisão 1996) | tentativas de saída com PJ do mesmo grupo (com ou sem alerta) |
| Tempo médio até sair da cobrança | média e mediana dos dias corridos da abertura ao fechamento dos alertas de **CNPJ baixado ou inapto** (fora a filial) fechados no período porque o devedor ficou sem título em cobrança (pago, devolvido ou baixado; decisão 1992) | empresas baixadas ou inaptas que saíram no período |
| Tempo médio até a devolução | média e mediana dos dias corridos da abertura do alerta de **CNPJ baixado ou inapto** aberto na devolução (na troca entre inapta e baixada, do alerta novo) (fora a filial e o mês descartado; se o título chegou depois do alerta, da chegada do título) até a devolução ao credor, nos títulos de devedor pessoa jurídica devolvidos no período **com esse alerta aberto**; título devolvido depois de o alerta ser dispensado ou fechado não entra. Conta títulos devolvidos com alerta aberto, não diz que o alerta causou a devolução (decisão 1997) | títulos de PJ devolvidos no período com alerta de baixada ou inapta aberto |

"Em aberto agora" leva à lista de alertas quando o painel não tem credor nem carteira e o período chega a hoje.
Exportação: relatório `company-alerts`. Ainda fora (depois do estado guardado da qualificação, decisão 1983): cumprimento
de acordos e distribuição por resumo da situação. Os dias até a devolução para o credor ficam para o agregado do
portal do credor (decisões 1773 e 1998).

