# ADR-0020 — Análise por devedor no portal do credor: composição sobre portas `:: creditor` dos donos, linha do tempo montada na leitura e abertura ancorada no título

**Situação.** Aceita (08/12/2026). Ficha "Devedor" do portal do credor, com o escopo decidido pelo responsável em
08/12/2026 ([portal-credor-evolucao.md §8](../../negocio/portal-credor-evolucao.md)) e as decisões 2003–2020; riscos SEG-20261208-11 a
-20. Amplia a [ADR 0017](0017-consulta-de-titulos-no-portal-do-credor.md) (consulta de títulos: credor da sessão,
leitura pelo dono, nada de dado de contato).

**Contexto.** O credor via cada título isolado. A ficha "Devedor" junta, para o devedor de um título, os títulos dele
**neste credor** e a linha do tempo dos fatos da cobrança (títulos, atendimentos, contestações, acordos, pagamentos,
pedidos ao credor e jurídico). Os fatos estão em seis módulos donos; o devedor é dado pessoal e, entre credores da mesma
assessoria, o mesmo devedor nunca pode ser cruzado.

**Decisão.**

1. **Abertura ancorada no título**: `GET /api/creditor/v1/titles/{titleId}/debtor` (resumo, indicadores e a primeira
   página de títulos), `…/debtor/titles` e `…/debtor/timeline` (paginadas por cursor opaco). O título resolve o devedor
   no `debt`, sempre filtrado pelo credor do ator; o id interno do devedor só circula entre as portas e o serviço do
   `creditorportal` e nunca sai na resposta (regra no `ArchitectureTest`). Titular anonimizado → 404.
2. **Uma porta `:: creditor` só de leitura por dono** (`debt`, `collection`, `negotiation`, `payment`,
   `creditorrequest` e, nova, `legal`), com `creditorId` e `debtorId` no SQL do dono, a carteira opcional e o corte
   `until`. Os leitores não citam colunas cifradas, notas, motivos, nomes nem `external_id` (regra no
   `ArchitectureTest`). O `creditorportal` passa a depender de `legal :: creditor` (grafo em
   [visao-geral.md](../visao-geral.md)).
3. **Linha do tempo montada na leitura**: sem tabela nova de eventos. Cada dono devolve até página + 1 fatos depois da
   posição (`dia desc, tipo asc, id desc`), e a função pura `DebtorTimelineMerge` junta e corta (30 por página). Cada
   tipo tem uma ordem única por faixa do dono. Orçamento total de 4 s, real: a página roda dentro de
   `shared.persistence.ReadDeadline` e cada consulta tem como tempo limite o menor entre o da fonte e o que resta (decisão
   2022); fonte que não coube ou falhou fica em `unavailable` e a página vem sem cursor. O cursor é cifrado e preso à
   pessoa e ao título âncora (SEG-20261208-21).
4. **Cota e passe**: a abertura gasta, na mesma transação curta, uma vaga da cota da pessoa (`usage_quota`, 50/dia) e
   uma da cota do credor (`creditor_usage_quota`, V2601, 300/dia, RLS); sem vaga → 429. A abertura devolve um passe
   (`viewToken`, HMAC por assessoria da pessoa, do título e do dia) exigido no cabeçalho `X-Debtor-View` pelas páginas
   seguintes (sem ele → 409). Nada de sessão no servidor.
5. **Rastro**: `SENSITIVE_DATA_VIEWED` (`resource=debtor_analysis`, título âncora, credor) a cada abertura; métricas
   `creditor_portal.title_reads{operation=debtor_*}`, `creditor_portal.sources.unavailable{source=debtor_*}` e
   `creditor_portal.debtor_timeline.*`, sem credor, pessoa ou devedor; quatro alarmes
   (`alarms_creditor_debtor.tf`).
6. **Corte da devolução**: com todos os títulos do devedor devolvidos, a linha do tempo, o último atendimento, o acordo
   em vigor e a lista de títulos param no dia da última devolução (decisão 2009).
7. **Componente `app-timeline`** em `shared/components/timeline` para a tela; as outras linhas do tempo migram depois.

**Alternativas.** Projeção de eventos por devedor no `creditorportal` (cópia nova de dado pessoal e reprocessamento);
identificar o devedor na URL por HMAC (identificador do devedor exposto ao credor); consulta direta nos schemas dos
donos (quebra a ADR 0017); fontes em paralelo (seis conexões por página).

**Consequências.** Leitura em até seis fontes por página, limitada por orçamento, cota e limitador por minuto; a ficha
fica sem histórico de situação do título (só o estado gravado, decisão 2005) até o `debt` ter esse histórico; novo
fato na ficha exige porta do dono, faixa de ordem e texto na tela (teste `DebtorTimelineKindsTest`). O corte da
devolução e os fatos de cancelamento e devolução dependem de `debt.debt_title.returned_at`/`cancelled_at` (V0333
expand e V0334 preenchimento pela auditoria, decisão 2021; contract pendente em debt.md §22); sem a data, vale
`updated_at`.
