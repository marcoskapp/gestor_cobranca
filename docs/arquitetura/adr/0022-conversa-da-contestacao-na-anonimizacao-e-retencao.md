# ADR-0022 — Conversa da contestação mantida na anonimização e retenção por prazo `CREDITOR_REQUESTS`

**Situação.** Aceita (11/12/2026). Revisões do responsável às decisões 1892 e 1893 (09/12/2026) e escolhas de
11/12/2026; decisões 2065–2073; riscos SEG-20261205-75 (pendente de aceite) e SEG-20261211-01 a -05. Complementa a
[ADR 0012](0012-anonimizacao-do-titular-por-modulo-dono.md) (anonimização pelo módulo dono) e a
[ADR 0016](0016-modulo-creditorrequest-para-mensagens-do-credor.md) (módulo `creditorrequest`).

**Contexto.** Pela ADR 0012, a anonimização do titular apaga texto livre, contato e arquivo. Na fase C2, o
`creditorrequest` seguia isso nas conversas da contestação (decisão 1892) e deixava a retenção por prazo pendente do
jurídico. O responsável decidiu que a conversa do credor na contestação é prova da cobrança (exercício regular de
direitos, LGPD art. 7º VI) e deve ficar depois da anonimização, como a observação da devolução e a descrição da
contestação (decisão 1881). Sem apagamento na anonimização, só um prazo de guarda limita o tempo do dado (minimização).

**Decisão.**
1. Na anonimização do devedor, a conversa da **contestação** mantém o texto e os documentos, inclusive a cópia dos já
   juntados; só os nomes de arquivo saem, e mensagem nova continua recusada (marcador da decisão 1899). As instruções
   do Portal 3 continuam apagando texto e documentos.
2. Categoria `CREDITOR_REQUESTS` no `compliance`: em dias, de 365 a 3.650, descarte obrigatório, ação de apagar campos,
   com padrão de 1.825 dias (5 anos, decisão do responsável; premissa a confirmar com o jurídico) informado pelo módulo
   dono pela porta `compliance :: spi` (`RetentionDefaults`). Não tem execução no `compliance`: quem apaga é o dono.
3. O job `creditorrequest.retention` (diário, ShedLock, por assessoria, um pedido por transação sob trava, cursor
   `(closed_at, id)`) apaga texto, documentos e nomes de todos os pedidos encerrados há mais que o prazo, contando do
   encerramento, com a mesma exceção do gatilho de imutabilidade usada na anonimização. Falha de um pedido não prende
   os demais; falhas em `creditor_request.jobs.failures`, com alarme de limiar 1.
4. Dependências novas: `creditorrequest → compliance :: spi` (padrão). O prazo vem de `compliance :: usecases`, já
   usado para os feriados.

**Alternativas.** Manter o apagamento total na anonimização (perde a prova da cobrança); retenção central no
`compliance` (atravessaria schemas, contra a ADR 0001); sem prazo (dado guardado por tempo indefinido).

**Consequências.**
- Dado pessoal do titular anonimizado fica até o fim do prazo na conversa da contestação, legível a quem já lia
  (assessoria no escopo e as pessoas do credor). Risco residual pendente de aceite (SEG-20261205-75); o log de acesso
  marca a leitura com `anonymizedDebtor` (decisão 2065).
- O descarte depende do job: uma falha atrasa a obrigação, daí o alarme `creditor-request-jobs-failures`.
- Instrução aberta (inclusive de carteira ou de todo o credor, sem devedor) continua sem prazo até o encerramento
  (SEG-20261207-65).
