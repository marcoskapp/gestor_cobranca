# ADR-0013 — O settlement lê a referência de exibição do título pelo debt (`debt :: references`)

**Situação.** Aceita (02/12/2026). Decisão do responsável de 02/12/2026 (item 3 do pedido de transparência da
prestação de contas e arquivo de baixas do portal do credor); parecer do `arquiteto`; requisitos RS-127 e RS-130 do
`engenheiro-seguranca`; decisões 1684–1699.

**Contexto.** O credor precisa de um arquivo de baixas (movimento × título) para dar baixa no sistema de gestão dele
([layout-baixas-credor.md](../../negocio/layout-baixas-credor.md)) e de uma ficha do demonstrativo que mostre título a
título o que foi pago. A decisão 5 do settlement ([prestacao-de-contas.md](../../tecnico/desenho/prestacao-de-contas.md)
§12) evitava `settlement → debt`: o detalhe do título avulso vinha no próprio `PaymentConfirmed`, inclusive a
identificação do título no credor (`titleReference`), gravada em `settlement.receipt.title_reference`. Essa cópia é
imutável e não acompanha a anonimização do titular (decisão 1476): quando o identificador do título traz o CPF, ela
continuaria a mostrá-lo depois da eliminação (RS-130). Também não traz a situação atual do título nem o contrato.

**Decisão.**

1. Exceção estreita à decisão 5: interface nomeada nova do debt, `debt :: references`
   (`debt.application.port.in.references`, `@NamedInterface("references")`), com uma só porta,
   `TitleDisplayReferences#displayReferences(creditorId, Set<titleId>)` → `TitleDisplay(displayReference,
   titleReference, installmentNumber, masked, contractReference, currentStatus)`.
2. Devolve só a forma de exibição (`DebtTitle#displayExternalId`, mascarada quando o titular foi anonimizado, com
   `masked` = identificador trocado na anonimização; contrato pela mesma regra de `OriginContract#displayExternalId`),
   lidos por projeção só de leitura (`TitleDisplayRow`, `ContractDisplayRow`), e a situação atual —
   nunca o valor gravado, nome, documento ou contato.
3. Só títulos do `creditorId` informado; título de outro credor, ou credor fora do escopo do ator, é omitido sem erro.
   No máximo `MAX_BATCH = 1000` ids por chamada (o chamador divide em lotes).
4. Só o settlement declara `debt :: references` (`allowedDependencies` do `settlement/package-info.java`) e só ele a
   usa. A exclusividade é garantida pela regra `ArchitectureTest.onlySettlementReadsTitleDisplayReferences`, não só
   pelo Modulith: a interface `usecases` do debt se propaga para os subpacotes de `port.in`, então um módulo que
   declare `debt :: usecases` também enxergaria o pacote `references` (AQ-03). O pacote
   `settlement.application.service.reconciliation` e o `JdbcReconciliationMovements` nunca leem
   `Receipt#getTitleReference`, `ComponentShare#titleReference` nem usam `SettlementExportService`
   (`ArchitectureTest.reconciliationNeverReadsRawTitleReference`).
5. O settlement continua dono do movimento de baixa (`settlement.receipt_line`), do layout e do escritor; o
   `creditorportal` só mapeia para os próprios records (ADR 0011).

**Alternativas.** (a) Mandar a referência num evento e guardar um snapshot no settlement — repete o problema da cópia
imutável que não acompanha a anonimização; (b) ler `receipt.title_reference` — idem, e expõe o CPF do titular eliminado
(RS-130); (c) porta no `creditorportal` lendo o debt e juntando com o settlement — espalha o layout por dois módulos e o
`creditorportal` passaria a montar dado financeiro.

**Consequências.** Grafo ganha `settlement → debt :: references` (sem ciclo: o debt não depende do settlement).
Referência do título ativo sai como veio na carga (pode conter documento; risco SEG-20261202-20 aceito pelo responsável em 04/12/2026, decisão 1684 **[revisar]**).
A exportação interna do demonstrativo (`SettlementExportService`) continua com `title_reference` (fora do escopo desta
ADR).
