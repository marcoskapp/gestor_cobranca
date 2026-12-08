# ADR-0017 — Consulta de títulos no portal do credor: composição por portas `:: creditor` com minimização no dono e cotas diárias no banco

**Situação.** Aceita (07/12/2026). Portal 2, corte mínimo
([portal-credor-evolucao.md](../../negocio/portal-credor-evolucao.md)); decisões 1903–1933; riscos SEG-20261205-67,
SEG-20261205-69 e SEG-20261207-50. Complementa a [ADR 0011](0011-portal-do-credor-ator-creditor.md).

**Contexto.** A pessoa do credor passa a procurar os próprios títulos no portal (pelo número do título ou do contrato)
e a abrir a ficha de um título: situação, acordos, movimentos da prestação de contas, pagamentos que informou e
contestações. Esses fatos estão espalhados por cinco módulos (debt, collection, negotiation, payment e settlement), e
alguns são sensíveis: os motivos de inelegibilidade do caso (vulnerabilidade, restrição de contato, insolvência), o
nome do devedor, a política e a alçada do acordo. O portal só fala com os donos pelas portas `:: creditor` (ADR 0011),
e os limites de uso que existiam eram por minuto e em memória, por instância.

**Decisão.**

1. **Composição no `creditorportal`, lista branca no dono.** Cada dono expõe uma porta `:: creditor` só de leitura,
   com records próprios e já reduzidos: `debt :: creditor` (`CreditorTitleQueries`: busca, título, nome do devedor e
   carteiras), `negotiation :: creditor` (`CreditorAgreementQueries`), `collection :: creditor`
   (`CreditorCaseQueries`: retenção do caso numa lista fechada e contestações), `payment :: creditor`
   (`titleForReport`, `reportedFor`) e `settlement :: creditor` (`titleMovements`). Nenhum método recebe o credor: ele
   vem sempre do ator. O `creditorportal` passa a declarar também `debt :: creditor` e `negotiation :: creditor`.
2. **Cada fonte na própria transação**, com o tempo limite das fontes do portal: a fonte fora do ar deixa só a sua
   parte indisponível (`unavailable`), como no Início. A busca faz no máximo três leituras (títulos, acordos, casos).
3. **Situação calculada no portal** por uma função pura (`TitleSituationRule`), sobre fatos que já saem minimizados do
   dono: a retenção do caso chega como `NONE`, `DISPUTED`, `LEGAL`, `CONFORMITY`, `CREDITOR_REQUEST` ou `AGENCY`
   (`CreditorCaseHold`, no collection), nunca com o motivo. Fonte fora do ar dá "Indisponível agora", nunca um palpite.
4. **Origem da suspensão do título no debt** (`debt_title.suspension_origin`, V0329): carga, API, assessoria ou portal,
   derivada do tipo do ator, para separar "suspenso a pedido do credor" de "suspenso pela assessoria" sem ler o texto
   do motivo.
5. **Cota diária no banco** (`creditorportal.usage_quota`, V2600, a primeira tabela do módulo): contador por pessoa,
   cota e dia de negócio, com o teto na própria instrução (`insert … on conflict do update … where used < teto
   returning used`); vale entre instâncias. Hoje só para "Mostrar nome" (`CREDITOR_DEBTOR_NAME_VIEW`), com
   `SENSITIVE_DATA_VIEWED` no log de acesso a cada nome mostrado. Retenção de 35 dias por job com ShedLock.
6. **Termo fora da URL.** A busca de títulos e a busca do informe de pagamento usam `POST` com o termo no corpo e
   `Cache-Control: no-store` (SEG-20261205-67): o termo pode ser o CPF/CNPJ e não entra no log de acesso, no histórico
   do navegador nem em proxies.

**Alternativas rejeitadas.**

- **Situação calculada no collection:** rejeitada — o collection teria de ler debt e negotiation para decidir, e a
  regra (o que o credor vê) é do portal; os donos só entregam fatos já reduzidos.
- **Modelo de leitura denormalizado** (tabela do portal alimentada por eventos): rejeitada no corte mínimo — mais uma
  cópia de dado do devedor para anonimizar e manter coerente, sem volume que a justifique (páginas de 50 títulos).
  Volta a ser avaliado se a consulta por carteira inteira (Portal 3) exigir.
- **Cota contada no log de acesso** (`count(*)` de `SENSITIVE_DATA_VIEWED` do dia): rejeitada — a contagem e o registro
  não são atômicos (duas chamadas no limite passam as duas) e o log de acesso não é tabela de regra.
- **Cota em memória** (como o limitador por minuto): rejeitada — com N instâncias o teto vira N vezes, e reiniciar a
  instância zera o dia.

**Consequências.**

- Cinco portas `:: creditor` a manter em lista branca, cada uma com snapshot de contrato no IT do portal
  (`title-search.txt`, `title-detail.txt`, `debtor-name.txt`); `ArchitectureTest` passa a reconhecer debt e negotiation
  como donos de portas do credor.
- O `creditorportal` deixa de ser "sem tabela própria" (faixa V2600–V2699 em uso).
- Um job novo (`creditorportal.usage-quota-retention`) e dois alarmes novos (cota esgotada e nomes acima do padrão).
- Sem custo nem serviço AWS novo.
- Testes: `TitleSituationRuleTest`, `CreditorCaseHoldTest`, `CreditorTitlesPortalIT` (isolamento entre credores e
  assessorias, termo fora dos logs, situações, cota concorrente, anonimizado sem gastar a cota).
