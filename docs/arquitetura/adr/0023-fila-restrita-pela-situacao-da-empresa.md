# ADR-0023 — Fila restrita pela situação da empresa: visibilidade pela permissão da fila, marca no caso e discador fora

**Situação.** Aceita (11/12/2026). Qualificação do devedor PJ, F2.3c-2 parte 1 (decisões 2059–2064 e 2075, com 2060 e
2061 decididas pelo responsável); riscos SEG-20261209-04 a -22. Usa o estado guardado da
[ADR 0021](0021-estado-guardado-da-qualificacao-pj.md).

**Contexto.** A fila de cobrança passa a aceitar o critério "situação da empresa" (com alerta, verificada, verificação
parcial, não verificada). Uma fila com esse critério revela, pelo nome e pelos casos, a situação de cada empresa
devedora. Por decisão do responsável, quem não tem `DEBTOR_QUALIFY_VIEW` não vê essa fila. Até aqui, a visibilidade
das filas dependia só do escopo por credor; ninguém escondia uma fila pela permissão de quem a consulta.

**Decisão.**

1. **A fila é restrita pelo critério**: tem situação da empresa no critério → `qualificationRestricted`. Só cria,
   altera ou dá esse critério quem tem a permissão; quem não tem recebe 404 ao abrir, alterar, desativar ou filtrar a
   fila (sem revelar a existência), e ela some da lista, do "Seu dia", do próximo caso, da distribuição e dos
   relatórios, onde entra somada na linha "Filas restritas".
2. **Ponto único de visibilidade**: o componente `RestrictedQueues` do `collection` responde se o ator vê as filas
   restritas e é usado por todos os casos de uso que expõem fila ou caso. Ao abrir a lista de casos de uma fila
   restrita, registra uma entrada no log de acesso a dado sensível (`restricted_queue_cases`).
3. **Marca no caso** (`queue_restricted`), gravada no roteamento e atualizada em massa (`markQueueRestricted`) quando
   a fila ganha ou perde o critério. Com ela, a consulta de casos, a atribuição e a interação escondem a fila e
   recusam entregar o caso a quem não tem a permissão sem ler a fila a cada caso: atribuir ou assumir dá 422 e
   registrar interação não assume o caso.
4. **Discador fora** (decisão 2075): campanha de discagem não aponta para fila restrita; a carga e o ciclo pulam caso
   de fila restrita; a lista de campanhas e a entrada do agente seguem a visibilidade da fila pela porta
   `QueueUseCases`, sem o `telephony` ler a qualificação.

**Alternativas.** Mostrar a fila sem o critério (revelaria a situação pelos casos; recusada pelo responsável em
2060); conferir a permissão só na tela (o servidor entregaria os dados); ler a fila a cada caso em vez da marca
(consulta extra em cada listagem e distribuição); deixar o discador usar a fila quando o criador tem a permissão (o
ciclo roda como sistema e liga sem escolha individual do caso).

**Consequências.** A permissão passa a filtrar filas, e toda tela ou job novo que liste filas ou casos precisa passar
pelo `RestrictedQueues` (ou pela porta `QueueUseCases`, fora do `collection`), coberto pelo
`CompanyQualificationQueueIT`. Fica um sinal residual aceito (decisão 2060, SEG-20261209-15): quem não tem a
permissão vê um caso "sem fila" que na verdade está numa fila restrita. Caso já atribuído quando a fila passa a ser
restrita continua com o responsável até o PO decidir (SEG-20261209-20). A parte 2 (segmento e campanha) aplica a mesma
regra aos segmentos.
