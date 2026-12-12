# ADR-0016 — Módulo `creditorrequest` para as mensagens do credor, com o collection exposto só por `collection :: requests`

**Situação.** Aceita (07/12/2026). Parecer do `arquiteto` antes da fase C2 do portal do credor
([portal-credor-evolucao.md](../../negocio/portal-credor-evolucao.md), H-C2/H-C3 e "Pareceres antes de implementar");
decisões 1885–1897 e 1901; riscos SEG-20261205-73 a -76. Complementada pela [ADR 0022](0022-conversa-da-contestacao-na-anonimizacao-e-retencao.md)
(conversa da contestação mantida na anonimização e retenção `CREDITOR_REQUESTS`).

**Contexto.** Na fase C2, a pessoa do credor passa a escrever à assessoria pelo portal numa contestação, a qualquer
momento enquanto ela estiver aberta, com documentos. Até então o credor só respondia ao pedido formal da assessoria
(`collection.dispute_creditor_response`). O desenho do portal prevê conversas também fora da contestação (pedidos do
credor sobre a carteira, Portal 3). O collection já é o maior módulo do sistema, e o portal do credor só fala com os
módulos donos pelas interfaces `:: creditor` (ADR 0011). A anonimização segue o módulo dono do dado (ADR 0012).

**Decisão.**

1. Módulo novo `creditorrequest` (`br.com.gestorcobranca.creditorrequest`, migrations `V2800–V2899`), dono da conversa
   (`request`), das mensagens (`request_message`) e dos documentos (`request_document`), com RLS por tenant, sem
   `delete` para `app_runtime` e gatilhos de imutabilidade (a única alteração do texto é a anonimização).
2. A conversa tem um contexto (`context_type`, `context_id`). Na C2, só `DISPUTE`, por uma estratégia interna
   (`RequestContextPolicy`). Sem registro de provedores, temas, protocolo ou permissão própria: isso fica para o Portal 3.
3. O collection expõe só a interface nomeada `collection :: requests` (`DisputeRequestContexts`): contexto para ler e
   para enviar no portal (mesma regra 1423 de `CreditorDisputeService`, `SCOPE_DENIED` para outro credor), contexto para
   ler e trabalhar na assessoria (`DisputeAccess`), as contestações abertas do usuário e a juntada de um documento como
   evidência (por stream e hash, com a reconferência no collection). O collection nunca depende do `creditorrequest`; as
   reações chegam por eventos de `shared.events` (`DisputeStatusChanged`, `DisputeCreditorRequested` novo e
   `DebtorAnonymized`).
4. Grafo: `creditorportal → creditorrequest :: creditor`; `creditorrequest → shared, collection :: requests,
   compliance :: usecases` (feriados) `, identity :: usecases` (nomes de usuários internos). Os endpoints do credor ficam
   no `creditorportal.web`, com records próprios; os da assessoria, em `/api/v1/creditor-requests`.
5. Documentos com quarentena própria (`creditorrequest.document_scan`, categoria `CREDITOR_REQUEST_DOCUMENT`): nunca
   viram evidência sozinhos; a juntada é ato do analista.
6. Regras do ArchUnit: só o `creditorrequest` (e o próprio collection) usam `collection :: requests`
   (`onlyCreditorRequestUsesDisputeRequestContexts`); o `creditorrequest` nunca serve a API do credor
   (`creditorRequestNeverServesTheCreditorApi`); a porta `:: creditor` só é usada pelo `creditorportal` e pelo dono; os
   caminhos de IA (`assistant`, `helpdesk`, `shared.ai`, IA da importação) não dependem do `creditorrequest`.

**Alternativas.**

- *Mensagens dentro do collection* (tabela ligada à contestação): menos código agora, mas aumenta o maior módulo e teria
  de ser extraída quando a conversa ganhar outros contextos.
- *Conversa genérica completa já na C2* (temas, protocolo, provedores de contexto, permissão própria): antecipa o
  Portal 3 sem requisito fechado.
- *Reaproveitar a quarentena das respostas do credor* (`DisputeDocumentQuarantine`): ela libera o documento direto como
  evidência, contrariando a juntada pelo analista (D5).

**Consequências.**

- Mais um módulo no alto do grafo, com uma interface estreita no collection. A regra de visibilidade da contestação
  continua num só lugar.
- A quarentena passa a ter três cópias (respostas do credor, reclamações e mensagens): fica registrada como dívida
  (AQ-06) para um componente compartilhado.
- "Pedido ao credor" passa a ter dois sentidos: o pedido formal do collection e a conversa do `creditorrequest`. O
  desenho registra a colisão de nomes (AQ-05), e as telas usam "Solicitar ao credor" e "Mensagens do credor".
- A anonimização do devedor apaga o texto e os documentos não juntados das conversas (ADR 0012, decisão 1892). A
  retenção por prazo continua pendente do jurídico.
