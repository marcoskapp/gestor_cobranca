# Portal de autonegociação (F19)

O devedor acessa um endereço com a marca do credor, vê o valor atualizado das suas dívidas, escolhe uma das condições já autorizadas pela operação, aceita o termo, fecha o acordo e paga a primeira parcela por Pix — sem falar com um negociador. O que foge disso vai para a fila de atendimento humano. Desenho técnico: [tecnico/desenho/portal.md](../tecnico/desenho/portal.md).

## Como o devedor entra

| Forma | Como funciona |
| --- | --- |
| **Link** | O operador (ficha do devedor → "Enviar link do portal") ou uma régua envia um link de uso único pelo WhatsApp, SMS ou e-mail. Vale por um prazo configurável (padrão 48 h) e uma única vez; um novo link anula o anterior. |
| **CPF/CNPJ + código** | O devedor informa o documento e recebe um código de 6 números no contato cadastrado (o canal é escolhido entre os habilitados). O código vale 10 minutos e aceita 5 tentativas. |
| **Confirmação adicional** (opcional, por credor) | Depois do código ou do link, data de nascimento ou os 4 últimos números de um contrato em cobrança. |

Segurança: a resposta ao pedido do código é sempre a mesma, exista ou não o documento (ninguém descobre quem deve); tentativas erradas bloqueiam o documento e o endereço de origem por 15 minutos, dobrando até 24 horas; a sessão dura até 1 hora (15 minutos parado encerra); recarregar a página continua no mesmo acesso, sem pedir código de novo, até fechar o navegador (decisão 1683); quem entra de novo no mesmo navegador encerra o acesso anterior, e o portal lembra o devedor de sair ao terminar quando usa aparelho de outra pessoa ("Sair" no topo e no fim de cada tela); o devedor pode sair, e a gestão pode encerrar qualquer sessão. Todos os acessos ficam no log de acesso.

Antes de ver as dívidas, o devedor lê e confirma o aviso de privacidade do credor; a confirmação é registrada no compliance com a base legal vigente. Mudou o texto, todos confirmam de novo.

### Empresas (CNPJ)

* Empresa não tem data de nascimento: quando o credor pede a data de nascimento, a empresa informa os **4 últimos
  números do contrato** (vale também para CNPJ sem cadastro, para não revelar quem é devedor).
* Ao fechar o acordo, a empresa informa **nome e CPF de quem está negociando** e por onde podemos falar com ela. A tela
  é a mesma quando o CPF confere e quando não confere. Se o CPF for de um representante com poder para negociar
  (cadastrado na ficha do devedor → Representantes, dentro da validade), o acordo fecha e o termo registra quem aceitou
  (nome, CPF mascarado e papel). Senão — ou se a empresa não tiver representante com poder, caso em que o portal já avisa
  "um atendente vai concluir o acordo com você" — vira um pedido de atendimento com a condição escolhida.
* Tentativas com CPF errado contam por empresa e por endereço de rede (5 e 20 em 30 minutos), mesmo em sessões novas;
  bloqueado, o portal continua aceitando a declaração, mas o acordo é concluído por um atendente.

## O que o devedor vê e faz

1. **Minhas dívidas**: só as carteiras que a operação habilitou no portal, com o valor atualizado de hoje (juros, multa e encargos pela política do credor) e as parcelas em aberto. Parcela suspensa (por exemplo, a que o credor informou como paga) não aparece. Parcela em aberto que não entra nas condições (por exemplo, contestada) aparece numa lista à parte, "não entra nas condições do portal", sem dizer o motivo, e o valor atualizado vale só para as que entram (decisão 1682). Dívida que não pode ser negociada pelo portal aparece com o valor em aberto, um aviso e "Falar com atendente":
   - **no jurídico**, quando esse é o único motivo: "Esta dívida está com uma equipe especializada e não pode ser negociada por aqui. Fale com um atendente para saber como pagar ou fazer um acordo." — sem fase, processo nem advogado;
   - **qualquer outro motivo** (contestação, recuperação judicial, situação de vulnerabilidade, carteira inativa, ou mais de um motivo): o aviso genérico "Esta dívida não pode ser negociada pelo portal agora. Fale com um atendente.", que não revela qual é.

   Quem só tem parcelas suspensas não entra no portal; quem tem acordo em vigor entra para acompanhá-lo — sem dívida para negociar, a tela diz "Nada para negociar agora" e leva a "Meus acordos". Sem condição, o "Valor em aberto" vem com a dica de que não inclui os encargos de hoje.
2. **Condições para pagar**: à vista e parcelado, só as condições dentro do perfil de alçada `PORTAL`. A escolha é revalidada no servidor; condição alterada ou fora do perfil é recusada.
3. **Confira antes de fechar**: valores, parcelas, regra de quebra ("2 parcelas sem pagamento por mais de 5 dias desfazem o acordo") e o "Li e aceito".
4. **Acordo fechado**: termo em PDF (com hash registrado), Pix da primeira parcela com QR Code e "copia e cola".
5. **Meus acordos**: parcelas, situação, 2ª via do Pix e download do termo.
6. **Ajuda**: falar com atendente, "nenhuma condição cabe no meu orçamento", "não reconheço a dívida" ou outro assunto, com canal de resposta. Gera protocolo e uma conversa na fila da caixa de entrada.

## Perfil de alçada `PORTAL` (padrão, ajustável)

| Parâmetro | Valor |
| --- | --- |
| Nível máximo da escada | 1 |
| Fração do desconto máximo da política | 50% |
| Pagamentos | até 6 (inclui a entrada) |
| Valor máximo do acordo | R$ 5.000,00 |
| Entrada mínima | 20% |
| Renegociação de acordo | não (vai ao atendimento) |
| Formaliza sozinho | sim |

O limite efetivo é sempre o menor entre a política do credor e o perfil. A gestão de alçadas pode atribuir outro perfil ao canal portal para um credor específico. Acima do perfil, o portal não oferece nem aceita; o devedor é convidado a falar com um atendente.

## Configuração (gestão: "Portal de autonegociação")

Por credor: endereço (`/portal/<nome>`), ativo ou não, nome e cores (contraste mínimo verificado), logotipo, carteiras habilitadas, canais do código, confirmação adicional, validade do link, aviso de privacidade e texto de atendimento. A tela mostra o funil dos últimos 30 dias e as sessões, com opção de encerrar.

Antes de ativar: publicar os templates `PORTAL_CODIGO_<CANAL>` (finalidade **Autenticação (código de acesso)**; no

Template de código com outra finalidade é recusado no envio (`message.access_code_template_invalid`): o devedor vê
"código enviado" e nada chega. **Assessorias com o portal já ativo antes desta regra precisam recriar o
`PORTAL_CODIGO_<CANAL>` nessa finalidade antes da atualização** (no WhatsApp, com nova aprovação da Meta).
WhatsApp, também a categoria Autenticação da Meta — decisão 1084), `PORTAL_LINK_<CANAL>` e `PORTAL_ATENDIMENTO_<CANAL>` nos canais habilitados (WhatsApp exige aprovação no provedor) e ter a política de negociação do credor publicada e uma conta Pix ativa.

## Indicadores

Funil por sessão: **acesso → simulação → aceite → Pix gerado → pagamento**, por portal e período, nos eventos `portal.*` e na métrica `portal.funnel`. Acordos fechados no portal têm origem `PORTAL_SELF_SERVICE` na remuneração variável: o crédito vai ao último negociador com contato efetivo nos 7 dias anteriores (regra do incentive), senão a ninguém.

## Pedidos que vão para pessoas

| Pedido | O que acontece |
| --- | --- |
| Falar com atendente / outro assunto | Conversa na fila (motivo "devedor pediu humano") |
| Nenhuma condição cabe | Conversa na fila (motivo "negociação do portal"): o negociador pode propor outra condição dentro da sua alçada |
| Não reconheço a dívida | O devedor escolhe o motivo (não reconheço, já paguei, valor errado, outro) e, se tiver mais de uma, a dívida. A **contestação é registrada sozinha** no caso, com o prazo de resposta contando do pedido e a cobrança suspensa ([contestacoes.md §1.1](contestacoes.md)); a conversa também vai para a fila (motivo "contestação") para o atendente falar com o devedor |

Se não houver como abrir a conversa (sem contato no canal, template ausente), o pedido aparece em "Pedidos do portal" para a operação retornar.
