# Contestações (F21)

Como a assessoria trabalha uma dívida contestada pelo devedor, pelo credor ou pelo jurídico: quem é o responsável, quais prazos valem, como a assessoria pede a análise ao credor, como responde ao devedor e como o resultado chega ao título. O desenho técnico está em [tecnico/desenho/collection.md §7](../tecnico/desenho/collection.md#7-contestações-f21); os indicadores, em [indicadores.md §7](indicadores.md#7-contestações).

## 1. Ciclo de vida

```mermaid
stateDiagram-v2
    [*] --> OPEN: aberta (estação, portal, credor ou jurídico)
    OPEN --> UNDER_REVIEW: enviar para análise
    OPEN --> RESOLVED: resolver com parecer
    UNDER_REVIEW --> RESOLVED: resolver com parecer
    OPEN --> WITHDRAWN: desistência
    UNDER_REVIEW --> WITHDRAWN: desistência
    RESOLVED --> [*]
    WITHDRAWN --> [*]
```

- Contestação **bloqueante** (padrão) tira os títulos de réguas e negociações e suspende o contato de **cobrança** até a resolução. A resposta ao devedor (§5) não é cobrança e não é bloqueada por ela.
- "Aguardando o credor" **não é uma situação nova**: é derivado do pedido ao credor em aberto (§4) e aparece como selo, filtro e indicador. A contestação continua aberta ou em análise.
- Resolver (procedente, parcialmente procedente ou improcedente) ou desistir libera os títulos e reavalia o caso. Pedidos ao credor ainda abertos são cancelados (os lembretes deixam de sair).

### 1.1 Contestação aberta pelo devedor no portal

Quando o devedor escolhe "Não reconheço a dívida ou o valor" no portal de autonegociação e informa o motivo (não reconhece, já pagou, valor errado, outro), o sistema **registra a contestação sozinho** em cada caso ativo do devedor nas dívidas que ele vê no portal (ou só na dívida escolhida):

- origem **Devedor**, bloqueante, com o protocolo do pedido do portal na descrição; o relato do devedor **não é copiado** para a contestação — fica no pedido do portal (Portal → Pedidos de atendimento), aberto com permissão e registro de acesso;
- **o prazo de resposta conta do instante do pedido no portal**, pelas mesmas regras de prazo da contestação manual (§3) — o atraso de processamento não come o prazo do CDC;
- entra na fila e na distribuição como as demais; o pedido também continua indo para a fila humana, para o atendente falar com o devedor;
- caso que já tem contestação em aberto não ganha outra; sem caso ativo ou sem títulos em cobrança, o atendente trata pela conversa;
- o devedor vê no portal "Contestação registrada: a cobrança fica suspensa até a resposta".

## 2. Responsável e fila

| Quem | Pode |
| --- | --- |
| Gestão de contestações (`DISPUTE_MANAGE`: supervisor e gestor) | ver todas as contestações do seu escopo de credores, trabalhar qualquer uma, atribuir, devolver à fila, redistribuir e configurar prazos, distribuição e modelos |
| Quem trabalha contestações (`DISPUTE_WORK`: operador e, por herança, supervisor) | ver a fila, **assumir** as sem responsável ("Pegar para mim") e trabalhar **as próprias**; ao agir numa sem responsável, ela passa a ser dele |
| Outros perfis com acesso ao caso (`CASE_WORK`) | abrir a contestação na estação e anexar evidências, como antes |

- **Distribuição** (configuração): **manual** (padrão — a nova contestação fica sem responsável) ou **automática ao menos carregado** do grupo de analistas: vai a quem tem menos contestações em aberto; no empate, a quem recebeu há mais tempo. Um membro pode ser restrito a um credor. Sem grupo elegível, fica sem responsável.
- Só recebe quem está **ativo**, tem `DISPUTE_WORK` ou `DISPUTE_MANAGE` e tem **acesso ao credor** da contestação (escopo de credores).
- **Redistribuir** move todas as contestações em aberto de uma pessoa (férias, desligamento) para outra ou de volta à fila/distribuição automática, com motivo.
- Toda mudança de responsável fica no histórico da contestação (quem, quando, modo e motivo), na trilha de auditoria e no log de negócio (`dispute.assigned`).
- **Minhas pendências**: "Contestações sob minha responsabilidade" (analista), "Contestações sem responsável ou vencidas" (gestão), "Respostas ao devedor pendentes" e "Ajustes de título pendentes".
- Contestação aberta **pela tabulação** do atendimento ("Alega pagamento", "Contesta a dívida") segue as mesmas regras: prazos pela regra aplicável e responsável pela distribuição configurada — quem tabulou não vira responsável sozinho (pode assumir com "Pegar para mim").
- A fila vem ordenada pelo **prazo mais próximo** (o interno ou o de resposta ao devedor, o que vencer primeiro).

## 3. Prazos

Três relógios independentes; **nenhum pausa o outro**:

| Prazo | Para quê | De onde vem |
| --- | --- | --- |
| **Resposta ao devedor** | compromisso com o consumidor (CDC); é o que conta como "vencida" | informado na abertura **ou** regra de prazo |
| **Interno** | meta da equipe (SLA interno); nunca passa do prazo de resposta | regra de prazo |
| **Pedido ao credor** | prazo pedido ao credor para retornar | padrão da configuração, editável no envio |

**Regras de prazo** (configuração): por **tipo**, por **credor** ou por **credor + tipo**, cada uma com dias de resposta e dias internos (1 a 90). Vale a mais específica: credor + tipo → credor → tipo → padrão da assessoria (prazo de resposta dos Parâmetros da operação e prazo interno da configuração). A contestação guarda os prazos e a origem calculados **na abertura**; mudar uma regra não altera contestações já abertas.

O prazo de resposta ao devedor **não é pausado** enquanto se aguarda o credor: a demora do credor aparece como "aguardando o credor" e no indicador de retorno do credor, nunca como prazo maior para o consumidor.

## 4. Canal formal com o credor

1. **Contatos de contestação** no cadastro do credor: principal (destinatário) e cópias; opcionalmente por carteira — uma carteira com contato principal ativo usa os seus contatos no lugar dos do credor. Sem contato principal, o pedido não pode ser enviado.
2. **Solicitar ao credor** (na página da contestação): o texto vem do **modelo do tipo** (editável antes de enviar), com o protocolo, os títulos citados (todos ou os escolhidos), o prazo pedido e, se houver evidências escolhidas, o **link seguro** delas. Cópia opcional ao responsável. Sem a leitura de e-mail ligada, as respostas vão ao responsável (*reply-to*); com ela, cada pedido sai com um **endereço de resposta próprio** e o responsável sempre em cópia (item 7).
3. **LGPD**: o pedido **não leva nome nem documento do devedor** — o credor localiza pelo protocolo e pelos títulos. As evidências **não vão anexadas**: vão num link com **validade** (padrão 7 dias, configurável até 30) e **limite de downloads** (20), que entrega um ZIP só com as evidências escolhidas; cada download fica no log de acesso; link vencido, esgotado ou inválido é recusado e registrado.
4. **Lembrete** antes do prazo (padrão 1 dia; 0 desliga) e **cobrança do retorno vencido** no dia seguinte ao prazo, ambos automáticos (todos os dias às 08:05), uma vez por pedido.
5. **Resposta do credor**: registrada na tela (posição + resumo + documentos, que entram como evidências marcadas "do credor") ou enviada pelo próprio credor pela **API pública** (`POST /public-api/v1/disputes/{id}/creditor-responses`, escopo `disputes:write`), com até 5 documentos PDF, PNG ou JPEG de até 10 MB (tipo conferido pelo conteúdo). Os documentos da API passam pela **quarentena** (verificação de malware) antes de virar evidência; infectado tem o conteúdo apagado e é recusado, e o credor acompanha a situação pela API. A resposta encerra o "aguardando o credor" do pedido.
6. **Histórico**: cada pedido guarda o texto enviado, a versão do modelo, destinatários, títulos, evidências, downloads do link e cada e-mail (pedido, lembrete, cobrança) com a situação de envio.
7. **Resposta do credor por e-mail** (leitura automática, aprovada em 05/11/2026; decisões 820–836; configuração em [email-entrada.md](../tecnico/operacao/email-entrada.md)):
   - o pedido sai com `Reply-To: contestacao+<código>@<subdomínio de entrada>`; o código (130 bits, só o hash no banco) aponta só para o pedido, sem dado do devedor, e vale até 180 dias depois do prazo pedido;
   - o e-mail recebido entra no pedido como **"recebido por e-mail, a confirmar"**: texto puro (o HTML nunca é exibido), original guardado com SHA-256 para a cadeia de custódia, anexos PDF, PNG ou JPEG de até 10 MB pela mesma quarentena e antivírus da API, virando evidências **"do credor, por e-mail"**; outros anexos ficam só no original;
   - **o sistema nunca resolve sozinho**: o analista lê e **confirma a posição** do credor (confirma a dívida, reconhece, reconhece em parte ou só informa) — só então a resposta do credor é registrada (origem e-mail, com a data do e-mail) e o pedido deixa de aguardar o credor —, ou **descarta** com motivo. Respostas seguintes no mesmo endereço entram no histórico, cada uma a confirmar;
   - aceita só **contatos de contestação ativos** do credor, com **autenticação** (DMARC, ou SPF e DKIM sem política DMARC) e **sem vírus** apontado pelo provedor; limites de 25 MB, 10 anexos e 20 e-mails por remetente por hora. O que falha vai para a **quarentena** da gestão (Configuração → E-mails em quarentena), nunca é descartado em silêncio: a gestão confere o original e **libera** para o analista (remetente fora do cadastro, excesso, tamanho, endereço vencido, spam) ou **descarta** com motivo; falha de autenticação, vírus, e-mail ilegível e contestação encerrada nunca são liberados;
   - pendências: "Respostas do credor por e-mail a confirmar" (responsável) e "E-mails do credor em quarentena" (gestão); filtro na fila.

Envio por SMTP: "enviado" significa aceito pelo servidor de e-mail; não há confirmação de entrega. Falha temporária é repetida (até 6 tentativas, espera crescente); falha definitiva aparece no pedido.

## 5. Resposta ao devedor

Para contestações abertas pelo **devedor** ou pelo **operador em nome dele**, a resolução deixa a **resposta ao devedor pendente** até ser enviada ou registrada. Abertas pelo credor ou pelo jurídico, não se aplica.

- Texto pelo **modelo do resultado** (procedente, parcial, improcedente), editável.
- **E-mail** ou **WhatsApp** (texto livre só dentro da janela de 24 h do WhatsApp) pela fila normal de mensagens, como **comunicação de serviço** (categoria transacional do porteiro de contato):
  - **não** é bloqueada pela suspensão da própria contestação nem conta nos limites diário/semanal e no intervalo mínimo da cobrança;
  - **é** bloqueada por descadastro/restrição pedida pelo devedor ou pela lei, por contato inválido, fora da janela de horário permitida e em feriado. Restrição pedida **pelo credor** não bloqueia (o credor não pode impedir a resposta exigida ao consumidor).
- Sem canal permitido, registra-se a entrega **por outro meio** (carta, presencial, protocolo), com o texto entregue.
- A situação acompanha a mensagem (enviada, entregue, lida, falha). Mensagem bloqueada ou com falha mantém a pendência.

## 6. Ajuste sugerido no título

Procedente ou parcialmente procedente sugere um ajuste, pelo tipo e pelo resultado (editável na resolução, ou "nenhum"):

| Tipo | Procedente | Parcialmente procedente |
| --- | --- | --- |
| Já pagou | baixar por pagamento comprovado | baixar por pagamento comprovado |
| Valor incorreto | corrigir o valor | corrigir o valor |
| Demais | cancelar os títulos | corrigir o valor |

A sugestão **não altera o título**. Fica **pendente** na contestação até:

- **feita** — detectada automaticamente quando o efeito aparece no título: cancelado (cancelar), quitado (pagamento) ou saldo diferente do da resolução (corrigir valor); ou
- **dispensada** com motivo.

Atalhos para os fluxos existentes, com as regras e permissões deles: **cancelar** abre o título com a confirmação de cancelamento já com o motivo sugerido; **pagamento** abre "Informar pagamento" com os títulos marcados (comprovante e aprovação conforme a regra de pagamentos); **corrigir valor** abre a correção manual do valor no título, já com o motivo "Contestação procedente" e o vínculo com a contestação (limite, aprovação por segunda pessoa e histórico em [correcao-de-valor.md](correcao-de-valor.md)); a carga do credor com o valor corrigido também conclui o ajuste.

## 7. Indicadores e logs

- Painel **Contestações** (`/paineis/contestacoes`): abertas, em aberto e vencidas, resolvidas no prazo, tempo médio, procedência, retorno do credor e fila por responsável — definições em [indicadores.md §7](indicadores.md#7-contestações).
- Eventos de negócio (sem dado pessoal): `dispute.opened` (`trigger=portal` na contestação do portal; `portal.dispute_registered` no portal), `dispute.assigned`, `dispute.creditor_request_sent`/`_failed`/`_overdue`, `dispute.creditor_responded`, `dispute.creditor_mail_received`/`_confirmed`/`_dismissed`/`_released`, `dispute.resolved`, `dispute.debtor_notified`, `dispute.adjustment_suggested`/`_closed` — atributos em [logs-e-metricas.md §3.3](../tecnico/logs-e-metricas.md).
- Respostas por e-mail: recebidas, aceitas, em quarentena por motivo e tempo até a confirmação em `collection.disputes.mail_replies.*`; retenções por segurança no log de acesso (`INBOUND_MAIL_REJECTED`).

## 8. O que ainda depende do responsável

- Ligar a verificação de malware (daemon ClamAV) dos documentos recebidos pela API e por e-mail (decisão 816).
- Contestação do portal: confirmar se o pedido sem carteira escolhida deve abrir a contestação em **todas** as dívidas que o devedor vê no portal (como hoje) ou só pedir a escolha (decisão 1053 [revisar]).
- Leitura de e-mail: escolher o subdomínio, verificar no SES e criar o MX ([email-entrada.md §2](../tecnico/operacao/email-entrada.md)); revisar os limites (827), a cópia obrigatória ao responsável (821) e uma tela para os e-mails sem rota (831).

- Revisão jurídica dos **textos padrão** dos modelos (pedido ao credor por tipo e resposta ao devedor por resultado).
- Revisão jurídica do texto para **devedor empresa** que alega produto ou serviço com problema (decisão 1858).

## 9. Produto ou serviço com problema (devolução, troca, conserto ou abatimento)

Caso típico do B2B: a empresa diz que precisa devolver a mercadoria que gerou a dívida. Fase A entregue em 05/12/2026
(decisões 1850–1858); fase B entregue na mesma data (decisões 1860–1864 e 1870 em diante); fase C em andamento.

- **Abertura**: contestação do tipo "Problema com produto ou serviço", pela estação, pela tabulação, pelo credor, pelo
  jurídico ou pelo devedor no portal ("O produto ou serviço teve problema"). Dados da alegação: o que o devedor pede
  (devolver e cancelar, trocar, consertar ou abatimento — obrigatório), nota fiscal, quando recebeu e valor afetado. Podem
  ser informados depois ("Informar dados do produto" na contestação). Vale para pessoa física e empresa.
- **Pedido ao credor**: o rascunho já leva os dados da alegação e o lembrete do desfecho; o relato do devedor nunca vai.
- **Resposta do credor**: além da posição, o desfecho comercial opcional — recusa (produto sem defeito), devolução aceita
  (com prazo para devolver), troca ou conserto, abatimento (com o valor) ou cancelamento sem devolução. As opções seguem a
  posição. O desfecho **não resolve** a contestação nem mexe no título: o analista decide, e o cancelamento ou ajuste
  segue o fluxo do título (§6), com o motivo padronizado do cancelamento ("Devolução do produto", por exemplo).
- **Reincidência**: a mesma empresa (inclusive filial, pela raiz do CNPJ) com contestação de produto improcedente no
  **mesmo credor** nos últimos 90 dias recebe o selo "Reincidente" e entra na visão do supervisor. É só alerta: não
  bloqueia, não muda prazo e o credor não vê.
- **Remuneração**: título cancelado por devolução não gera honorário (padrão "nada"; outra regra só no contrato do credor).
- **Aguardando devolução** (fase B, decisões 1860–1863): com o aceite do credor, a assessoria passa a aguardar o produto
  até o prazo que o credor informou (ou 15 dias; no máximo 90). A contestação continua aberta e a cobrança, parada. Se o
  prazo vencer, a contestação vai para a supervisão; nada é retomado sozinho. Uma pessoa registra se o produto voltou
  (com a data) ou não, e só então resolve: procedente com cancelamento ("Devolução do produto") ou ajuste, ou
  improcedente com a retomada da cobrança. O credor vê a etapa no portal.
- **Recebimento informado pelo credor** (fase C1, decisões 1876–1882): no portal, o credor informa se recebeu o produto
  (com a data) ou, depois do prazo, que não recebeu. A informação não muda nada sozinha: vira pendência da assessoria,
  que confirma (a espera se encerra com a data informada, e a ficha mostra "informado pelo credor, confirmado por") ou
  não confirma, com um motivo que o credor vê. Uma nova informação substitui a anterior ainda não decidida; o registro
  direto pela assessoria, a prorrogação e a desistência também a substituem.
- **Abatimento e cancelamento parcial** (decisão 1864): a correção de valor ligada à contestação confere se ela é do
  título e não foi improcedente; o atalho já abre com o principal abatido pelo valor que o credor autorizou (ou pelo
  valor afetado, quando só parte da compra é devolvida ou cancelada). Acima do limite, continua a aprovação por outra
  pessoa, que vê o que o credor autorizou.
