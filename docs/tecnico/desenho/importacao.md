# Desenho — Importação de carteiras (módulo `ingestion`) e conferência da importação

Escopo: módulo `ingestion` (lotes CSV/XLSX/API, validação por linha, processamento em fatias retomáveis) e o
**assistente de conferência** (wizard) que antecede a efetivação de uma carga. A **Importação PDF inteligente** é uma
fonte a mais deste fluxo: o PDF validado vira um CSV do layout canônico que abre esta mesma conferência
([`importacao-pdf.md`](importacao-pdf.md)). Regras de formato e o passo a passo
para o usuário estão em [`docs/negocio/layout-importacao.md`](../../negocio/layout-importacao.md).

Pedido do responsável (resumo): *uma etapa anterior à efetivação em que os grandes totais sejam conferidos com a soma
manual do Excel; inteligência de ticket médio que alerte valores muito acima ou abaixo do esperado; e prevenção do
cenário em que `1.00` (um real) vira `100` porque o separador decimal veio como ponto — inclusive com convenções
misturadas no mesmo arquivo.*

## 1. Visão geral

```mermaid
flowchart LR
  U[Envio do arquivo<br/>passo 1] --> P[Leitura prévia<br/>formato numérico por coluna]
  P -->|ambíguo ou misturado| F[Aguardando formato<br/>passo 2: usuário decide]
  P -->|inequívoco| V
  F --> V[Validação das linhas<br/>passo 3: erros por linha<br/>+ valores por linha]
  V --> A[Análise<br/>ticket médio, sinais]
  A --> T[Totais de controle<br/>passo 4]
  T --> L[Alertas de valor<br/>passo 5]
  L --> R[Resumo e efetivação<br/>passo 6]
  R -->|acima do limite| AP[Aprovação de segunda pessoa]
  R --> I[Lote IMPORT<br/>mesmo arquivo, mesmo formato,<br/>linhas excluídas puladas]
  AP --> I
```

| Peça | Responsabilidade |
| --- | --- |
| `ImportBatch` (existente, evoluído) | Lote de processamento. Ganhou o **formato numérico aplicado** (`number_format`), a **análise de formato** da leitura prévia (`format_analysis`), o status `AWAITING_FORMAT` (só prévia de conferência), o vínculo com a conferência (`review_id`), os totais de controle da API (`control_totals`) e o contador `rows_excluded`. |
| `ImportReview` (novo agregado) | Estado do assistente no servidor: lote de prévia corrente, passo atual, confirmação do formato, verificações de totais, status da análise, efetivação, aprovação e lote de importação gerado. |
| `ImportReviewAlert` | Alerta de valor por linha (ou do arquivo, linha 0) com prioridade, faixa esperada, referência estatística e a decisão do usuário (confirmado/excluído) com justificativa. |
| `ImportTotalsCheck` | Cada conferência de totais (append-only): valores informados × calculados, diferenças, resultado e dicas (razão 10ⁿ, interpretação alternativa que bate, linhas suspeitas). |
| `import_row_value` | Valores por linha da prévia (sem dado pessoal): base dos totais por dimensão e da análise de ticket médio. |
| `AmountParser`, `ColumnFormatAnalyzer` | Leitura de valores monetários e inferência do formato **por coluna**. Funções puras (domínio). |
| `ControlTotals` | Comparação dos totais com tolerância e detecção de razão próxima de 10ⁿ. |
| `LogScaleStats`, `AmountOutlierPolicy`, `ReviewSignals` | Estatística robusta em escala logarítmica e regras dos alertas. |
| `TitleAmountStatisticsPort` (debt, novo) | Distribuição histórica dos valores principais por credor/carteira/produto, calculada no banco. |

## 2. Formato numérico

### 2.1 Leitura de um valor (`AmountParser`)

Origem **tipada** (célula numérica do XLSX ou número JSON) não tem ambiguidade: o leitor entrega o valor exato em
texto canônico (`1234.56`) e marca o campo como tipado em `SourceRow.typed`. Origem **texto** (CSV, célula de texto
do XLSX, string JSON) passa pela análise abaixo.

1. Remove espaços nas pontas, `R$` (prefixo ou sufixo) e o sinal: `-` ou `+` no início, `-` no fim (`1.234,56-`, padrão
   de ERPs) ou parênteses contábeis `(1,50)`. Outros símbolos (`US$`, `$`, `€`, `%`, letras) → `row.<campo>_invalid`.
2. Notação científica (`1e3`, `1,5E+3`, `1.23457E+11`) → `row.amount_scientific_notation` (a planilha converteu o
   número e pode ter perdido dígitos). Nunca é convertida.
3. Espaço (inclusive não separável e fino) só é aceito como separador de milhar em grupos de 3 (`1 000,00`).
4. Classificação pelo uso de `.` e `,`:

| Forma | Exemplos | Classe | O que prova sobre a coluna |
| --- | --- | --- | --- |
| só dígitos | `1234`, `007` | `PLAIN` | nada |
| `.` e `,` — o último é o decimal | `1.234,56` / `1,234.56` | `COMMA_DECIMAL` / `DOT_DECIMAL` | vírgula decimal / ponto decimal |
| um só tipo, repetido (só pode ser milhar) | `1.000.000` / `1,000,000` | `COMMA_DECIMAL` / `DOT_DECIMAL` | o repetido é milhar |
| um separador seguido de 1, 2 ou 4+ dígitos (milhar sempre tem 3) | `1,5`, `10,50` / `10.5`, `1.00` | `COMMA_DECIMAL` / `DOT_DECIMAL` | é o decimal |
| um separador seguido de exatamente 3 dígitos, parte inteira de 1–3 dígitos sem zero à esquerda | `1.000`, `1.234` / `1,000`, `12,345` | `AMBIGUOUS_DOT` / `AMBIGUOUS_COMMA` | **nada**: milhar ou decimal com 3 casas |
| qualquer outra combinação | `1..5`, `1.2.3,4`, `1,234,56.7`, `1.`, `12.34.567` | `INVALID` | — |

5. Conversão sob uma convenção: grupos de milhar validados (`\d{1,3}(G\d{3})+`), no máximo um separador decimal,
   **no máximo 2 casas**; casas além da segunda só são aceitas se forem zeros (`1,500` sob vírgula = 1,50) — caso
   contrário `row.amount_too_many_decimals`. Até 17 dígitos inteiros.

### 2.2 Convenção por coluna (`ColumnFormatAnalyzer`)

Durante a leitura prévia (que já percorre o arquivo inteiro antes de qualquer gravação), cada coluna monetária
(`valor_contrato`, `valor_principal`, `saldo`, `avaliacao_valor`) acumula: valores tipados, valores em texto (no XLSX,
"números guardados como texto" — reportados), contagem por classe, amostras reais por classe (linha + texto original,
até 6 por classe) e, para cada **opção de interpretação**, a soma e a quantidade de valores inválidos.

| Situação da coluna | Critério | Efeito |
| --- | --- | --- |
| `NOT_NEEDED` | só valores tipados e/ou `PLAIN` | nada a decidir |
| `DETECTED` | evidência de uma só convenção e nenhum ambíguo | convenção detectada |
| `INFERRED` | ambíguos + evidência de uma só convenção | ambíguos lidos pela convenção da coluna (ex.: `1,5` presente → `1.000` = mil) |
| `AMBIGUOUS` | ambíguos e nenhuma evidência | **bloqueia**: o usuário escolhe |
| `MIXED` | evidência das duas convenções | **bloqueia**: o usuário escolhe |

Opções oferecidas: `COMMA` e `DOT` (convenção única para a coluna) e, só para `MIXED`, `PER_VALUE_GROUPING` /
`PER_VALUE_DECIMAL` (cada valor inequívoco pelo próprio formato; os ambíguos como milhar / como decimal). Para cada
opção a tela mostra a soma da coluna, os inválidos que ela produziria e as **mesmas amostras reais** convertidas lado a
lado (`1.000 → R$ 1.000,00` × `1.000 → R$ 1,00`). Em `DETECTED`/`INFERRED` a alternativa só é listada se não invalidar
nenhum valor. A sugestão de outra coluna do mesmo arquivo com convenção detectada é exibida, nunca aplicada.

### 2.3 Quem decide

| Fluxo | Coluna `AMBIGUOUS`/`MIXED` |
| --- | --- |
| Conferência (wizard) | o lote de prévia para em `AWAITING_FORMAT` logo após a leitura prévia, sem validar linhas; a decisão do usuário retoma a validação no mesmo lote |
| Envio direto (`POST /batches`, `mode=IMPORT`) e API (`/batches/records`) | sem decisão informada (`decimalSeparator` / `numberFormat`), o lote **falha antes de qualquer gravação** com `import.number_format_undecided` (ocorrência na linha 0 com colunas e exemplos) |

A decisão aplicada fica em `import_batch.number_format` (`{"valor_principal": {"convention": "COMMA", "source": "USER"}}`;
`source` = `DETECTED`, `INFERRED`, `NOT_NEEDED`, `USER` ou `API`) e é usada pelo `RowValidator` em todas as linhas. O lote
de importação gerado pela conferência copia exatamente a decisão da prévia.

Mudar o formato depois da validação cria **uma nova prévia** do mesmo arquivo na mesma conferência (ocorrências são
append-only e não são refeitas); totais e alertas da prévia anterior deixam de valer.

### 2.4 Outras proteções

- Identificador (`id_titulo`, `contrato`) em notação científica → erro `row.scientific_notation`; célula numérica do
  XLSX em identificador com mais de 15 dígitos → erro `row.identifier_precision_lost` (o Excel guarda só 15 dígitos
  significativos). Zeros à esquerda do documento continuam recompostos com aviso (`row.document_padded`).
- XLSX com valor tipado de mais de 2 casas não nulas (fórmula `=A1*1,1` sem arredondamento) → erro
  `row.amount_too_many_decimals` com orientação de arredondar na planilha. Antes desta mudança, `10.005` tipado era
  lido como **10.005** reais (o ponto era tratado como milhar) — o cenário que motivou o pedido.
- Número JSON com mais de 15 dígitos significativos → erro `row.amount_precision` (a camada HTTP lê números como
  `double`; até 15 dígitos a leitura é exata).

## 3. Totais de controle (passo 4)

O usuário informa, **sem ver antes os totais calculados** (para não "copiar" o número), um ou mais de: quantidade de
linhas de dados, soma de `valor_principal`, soma de `saldo`, soma de `valor_contrato` (a coluna como está na planilha,
com repetições). Os totais calculados vêm de `import_row_value` (todas as linhas de dados do arquivo, inclusive as com
erro — a soma do Excel também as inclui), lidos com o formato aplicado.

| Regra | Padrão (`app.ingestion.review.*`) |
| --- | --- |
| Tolerância de quantidade | `count-tolerance: 0` |
| Tolerância de valor (arredondamento) | `amount-tolerance: 0.01` |
| Pelo menos um total informado | sempre |

Divergência acima da tolerância **bloqueia** a efetivação até nova conferência que bata (cada tentativa fica gravada em
`import_totals_check`). Para localizar a diferença, a resposta traz:

- **Razão 10ⁿ**: se informado ÷ calculado estiver a ±0,5% de 10ⁿ (n = ±1, ±2, ±3), a mensagem diz explicitamente
  que parece erro de separador decimal e aponta a coluna e as linhas suspeitas (valores ambíguos e maiores valores).
- **Interpretação alternativa**: se o total informado bate com a soma de outra opção do passo 2, a mensagem indica
  qual e oferece voltar ao passo 2.
- **Linha com o valor da diferença**: até 5 linhas cujo valor é igual à diferença (linha a mais/duplicada na soma).
- **Valores inválidos**: quantidade de linhas cujo valor não pôde ser lido (não entram na soma).
- **Quebras**: totais por faixa de vencimento (a vencer, 1–30, 31–60, 61–90, 91–180, 181–360, 361–720, > 720 dias,
  data inválida), por situação informada, por produto (20 maiores + "outros") e por validade da linha (válida, com
  erro, excluída na conferência). Credor e carteira são os do lote (um lote é sempre de uma carteira).

## 4. Ticket médio e alertas (passo 5)

### 4.1 Método

Valores monetários são positivos e assimétricos (muitos pequenos, poucos grandes); a média e o desvio padrão são
dominados pelos extremos — exatamente os valores que queremos detectar. Usamos **estatística robusta em escala
logarítmica**:

- `y = ln(valor)`; `m = mediana(y)`; `MAD = mediana(|y − m|)`; `σ = 1,4826 · MAD` (consistente com o desvio padrão
  para dados normais); piso `σ ≥ 0,5` (≈ ×1,65) para distribuições muito concentradas (ex.: todas as parcelas iguais).
- *z* robusto = `(y − m) / σ` (Iglewicz & Hoaglin). Faixa típica = `e^(m ± 2σ)`.
- Alerta `AMOUNT_HIGH` se *z* > 3,5 e `AMOUNT_LOW` se *z* < −3,5 (limiar `outlier-z`, configurável).
- **Provável separador decimal** (`DECIMAL_SCALE`, prioridade máxima): valor fora da faixa cujo `valor ÷ 10^k` ou
  `valor × 10^k` (k = 1, 2, 3) cai dentro de |*z*| ≤ 2. A mensagem sugere o valor corrigido (`R$ 123.456,00` parece
  `R$ 1.234,56`).

### 4.2 Referência

Hierarquia por linha (a primeira com amostra ≥ `min-history-sample`, padrão 30):

1. histórico do credor na mesma carteira e produto;
2. histórico do credor na mesma carteira;
3. histórico do credor;
4. o próprio arquivo, por produto;
5. o próprio arquivo.

O histórico é o valor principal dos títulos já carregados (`debt.debt_title`, qualquer situação), calculado no banco
por `percentile_cont` (`TitleAmountStatisticsPort`, módulo debt). Sem referência com amostra mínima, não há alertas
estatísticos (os demais sinais continuam).

### 4.3 Outros sinais

| Tipo | Regra (padrões configuráveis) |
| --- | --- |
| `FILE_SCALE_SHIFT` (arquivo) | mediana do arquivo ÷ mediana do histórico próxima de 10ⁿ (±25%, n ≠ 0) |
| `CENTS_PATTERN` (arquivo) | ≥ 99% dos valores do arquivo sem centavos e ≤ 50% no histórico (separador perdido ou valores em centavos), ou o contrário |
| `BALANCE_ABOVE_PRINCIPAL` | saldo > principal × (1,02 + 0,10 × meses em atraso, mínimo 1 mês) — encargos que não justificam; razão 10ⁿ é destacada. **Carteira empresarial** (regime `BUSINESS`, [cobranca-b2b.md](cobranca-b2b.md) §6): o teto de multa de 2% do CDC não vale e os encargos seguem o contrato, então só o saldo a 10ⁿ vezes o principal (separador decimal) é alertado; o resumo da análise grava `portfolioRegime` |
| `DUE_DATE_TOO_FUTURE` / `DUE_DATE_TOO_OLD` | vencimento além de 10 anos à frente / mais de 20 anos atrás |
| `DEBTOR_MAGNITUDE_SPREAD` | mesmo devedor (chave = blind index do documento) com títulos cuja razão para a mediana do devedor ≥ 100 |
| `CONTRACT_INSTALLMENTS_MISMATCH` | contrato com 2+ linhas e mesmo `valor_contrato`: soma das parcelas > 2 × valor do contrato ou razão próxima de 10ⁿ |

Prioridade: `DECIMAL_SCALE` 100, `FILE_SCALE_SHIFT` 95, `CENTS_PATTERN` 90, `AMOUNT_HIGH` 70 (+ |z|), `BALANCE_ABOVE_PRINCIPAL`
60, `CONTRACT_INSTALLMENTS_MISMATCH` 55, `DEBTOR_MAGNITUDE_SPREAD` 50, `AMOUNT_LOW` 40, datas 30. Até `max-alerts`
(10.000) alertas por prévia; acima disso, a efetivação fica bloqueada (problema sistemático: volte ao passo 2).

### 4.4 Revisão

Alertas não bloqueiam sozinhos. O usuário revisa a lista priorizada (filtros por tipo e situação, resumo por tipo) e
decide **por linha ou em lote** (seleção ou filtro), sempre com justificativa: **Confirmo que está correto**
(`CONFIRMED`) ou **Excluir a linha do lote** (`EXCLUDED`; todos os alertas da linha passam a excluídos). Decisões
podem ser reabertas até a efetivação. Bloqueiam a efetivação: alertas de escala (`DECIMAL_SCALE`, `FILE_SCALE_SHIFT`,
`CENTS_PATTERN`) não revisados (`require-scale-review: true`) e mais de `max-unreviewed-alerts` (padrão 10) alertas
abertos.

Linhas excluídas não são gravadas: o lote de importação as pula e registra o aviso `row.excluded_by_review` (contador
`rows_excluded`).

## 5. Efetivação (passo 6) e aprovação

Pré-condições (`ImportReview#blockers`): formato confirmado para a prévia corrente, prévia `VALIDATED` com ao menos uma
linha válida não excluída, totais conferidos e batendo na prévia corrente, análise concluída, alertas dentro dos
limites. A tela mostra o impacto (linhas a importar, títulos novos estimados × já existentes, a suspender pela
situação informada, linhas com erro e excluídas, soma do principal) e exige a palavra **IMPORTAR**. Arquivo já
importado com sucesso na carteira exige justificativa (regra existente).

Aprovação de segunda pessoa: se a soma do principal a importar ≥ `approval-threshold` (padrão R$ 1.000.000,00; vazio
desativa), a conferência vai para `AWAITING_APPROVAL`; outra pessoa com `IMPORT_APPROVE` — diferente de quem enviou o
arquivo e de quem pediu a efetivação (também para o administrador) — aprova com a mesma palavra ou recusa com motivo.
Nada da conferência muda enquanto aguarda aprovação.

A efetivação cria o lote `IMPORT` com o mesmo arquivo (`reprocess_of_batch_id` = prévia), o mesmo `number_format`, o
`review_id`, e o pula as linhas excluídas. As garantias de idempotência, retomada e cancelamento do processamento
continuam as mesmas.

### 5.1 Estados da conferência

```
OPEN ──commit──► COMMITTED                     (abaixo do limite)
OPEN ──commit──► AWAITING_APPROVAL ──approve──► COMMITTED
                                   └─reject───► REJECTED
OPEN ──cancel──► CANCELLED
```

O passo atual (`current_step`, 1–6) é salvo a cada navegação; o que cada passo mostra é derivado do lote corrente
(status, análise) e das decisões gravadas.

## 6. API

Prefixo `/api/v1/ingestion`.

| Método e caminho | Permissão | Função |
| --- | --- | --- |
| `POST /reviews` (multipart: `file`, `portfolioId`, `layoutId?`) | `IMPORT_EXECUTE` | inicia a conferência com um arquivo novo |
| `POST /reviews/from-batch` `{batchId}` | `IMPORT_EXECUTE` | inicia a conferência com o arquivo de um lote existente |
| `GET /reviews?status&creditorId&portfolioId` | `IMPORT_VIEW` | conferências (andamento, aguardando aprovação…) |
| `GET /reviews/{id}` | `IMPORT_VIEW` | estado completo (passos, bloqueios, formato, último total, resumo de alertas, impacto) |
| `PUT /reviews/{id}/step` `{step}` | `IMPORT_EXECUTE` | salva o passo atual |
| `POST /reviews/{id}/format` `{decisions: {coluna: opção}}` | `IMPORT_EXECUTE` | confirma/decide o formato (retoma ou refaz a prévia) |
| `POST /reviews/{id}/totals` `{rows?, principalTotal?, balanceTotal?, contractAmountTotal?}` | `IMPORT_EXECUTE` | confere os totais |
| `GET /reviews/{id}/totals/breakdown` | `IMPORT_VIEW` | quebras (após a primeira conferência) |
| `GET /reviews/{id}/alerts?type&status&page&size` | `IMPORT_VIEW` | alertas priorizados |
| `POST /reviews/{id}/alerts/decisions` `{alertIds? , type?, decision, justification}` | `IMPORT_EXECUTE` | decisão por linha ou em lote |
| `POST /reviews/{id}/commit` `{confirmationText, forceReason?}` | `IMPORT_EXECUTE` | efetiva (ou pede aprovação) |
| `POST /reviews/{id}/approve` `{confirmationText, note?}` / `POST /reviews/{id}/reject` `{reason}` | `IMPORT_APPROVE` | aprovação de segunda pessoa |
| `POST /reviews/{id}/cancel` `{reason}` | `IMPORT_EXECUTE` | abandona a conferência |

`GET /batches/{id}/contact-receipt` (`IMPORT_VIEW`) devolve quantos devedores que já existiam receberam contato novo na
carga e quantos contatos novos ela trouxe (`{debtorsWithNewContact, newContacts}`; zero fora do modo `IMPORT`) — o
relatório da carga mostra "N devedores receberam contato novo" com link para a lista de devedores filtrada pela carga
([contatos-recebidos.md](contatos-recebidos.md) §4). A gravação da linha (`RowWriter`) envia a carga no
`DebtorRecord.importBatchId`, também para os coobrigados da linha.

`POST /batches/records` aceita números JSON (sem ambiguidade) e strings (analisadas como o CSV), além de
`numberFormat` (`{"valor_principal": "COMMA"}`) e `controlTotals` (`{rows, principalTotal, balanceTotal,
contractAmountTotal}`) opcionais: totais divergentes falham o lote antes de gravar (`import.control_totals_mismatch`),
com o detalhe na ocorrência da linha 0. `POST /batches` (multipart) aceita `decimalSeparator=COMMA|DOT` para colunas
ambíguas.

## 7. Persistência (`V0401__ingestion_review.sql`)

| Tabela | Notas |
| --- | --- |
| `import_batch` (+ colunas) | `review_id`, `number_format jsonb`, `format_analysis jsonb`, `control_totals jsonb`, `rows_excluded`; status `AWAITING_FORMAT` (só `VALIDATE_ONLY` com `review_id`) |
| `import_review` | estado do assistente; `check` dos estados; aprovador ≠ quem pediu ≠ quem enviou (`check`); sem `DELETE` |
| `import_totals_check` | append-only (gatilho + privilégio) |
| `import_review_alert` | só as colunas de decisão são atualizáveis (privilégio de coluna); sem `DELETE` |
| `import_row_value` | append-only; chave (tenant, lote, linha); valores, vencimento, situação, produto, contrato, `id_titulo`, chave do devedor (blind index HMAC — nunca o documento) |
| `import_batch.file_key` / `file_deleted_at` (`V2303`) | chave anulável depois do descarte pela retenção; `check` (chave nula ⇔ descartado) e índice parcial `(tenant_id, file_key)` para a varredura |

Todas com `tenant_id` e RLS forçado. Os lotes antigos continuam válidos (colunas novas anuláveis ou com padrão).

## 8. Logs, eventos e métricas

Eventos de negócio (sem dado pessoal; referência `import_review`): `import.format_confirmed`, `import.totals_matched`,
`import.totals_mismatch`, `import.alerts_detected`, `import.outliers_reviewed`, `import.review_committed`,
`import.review_approved`, `import.review_rejected`. Atributos em `docs/tecnico/logs-e-metricas.md` §3.2a.

Métricas: `ingestion.format.columns{status}`, `ingestion.format.text_numbers`, `ingestion.totals.checks{result,hint}`,
`ingestion.review.alerts{type}`, `ingestion.review.decisions{decision}`, `ingestion.review.commits{approval}`,
`ingestion.review.approvals{decision}`, `ingestion.review.analysis.duration{outcome}`. Taxa de divergência =
`checks{result=mismatch}` ÷ `checks`.

Auditoria: `import_review.created`, `import_review.format_confirmed` (decisões antes/depois), `import_review.totals_checked`
(informados × calculados), `import_review.alerts_decided` (quantidade, tipo/filtro, decisão, justificativa),
`import_review.committed`, `import_review.approved`/`rejected`, `import_review.cancelled`.

### 8.1 Retenção dos arquivos de importação (LGPD)

O original de cada lote (CSV, XLSX, registros da API em JSON e o CSV canônico gerado do PDF aprovado) fica na categoria
`IMPORT` do armazenamento e tem CPF/CNPJ, nome, contatos, endereço e garantias em claro. O descarte segue a política
**`IMPORT_FILES`** do compliance (Compliance → Retenção; nasce desabilitada, prazo em meses), consultada por
`RetentionUseCases.retentionFor` (prazo a aplicar; vazio sem política habilitada) — o ingestion passa a depender de `compliance :: usecases` (decisão 876).

- Job `ImportFileRetention` (diário, `app.ingestion.file-retention-cron`, 03:40, ShedLock `ingestion.file-retention`,
  por assessoria): rodadas de 200 arquivos, cada uma na própria transação, até esvaziar (teto de 50).
- Um arquivo é compartilhado por vários lotes (prévia, importação e reprocessamento usam a mesma chave): só sai quando
  **todos** os lotes com a chave estão encerrados (`VALIDATED`, `COMPLETED`, `COMPLETED_WITH_ERRORS`, `FAILED`,
  `CANCELLED`) antes do corte (`finished_at`, ou `updated_at` sem ele) e **nenhuma conferência aberta** (`OPEN`,
  `AWAITING_APPROVAL`) usa um deles. A marcação confere de novo essas condições na mesma instrução.
- Efeito: `file_key` nulo e `file_deleted_at` em todos os lotes da chave, objeto apagado do armazenamento e uma
  auditoria `import_batch.file_deleted` por arquivo (lote mais antigo, credor, `batches`, `fileSha256`, motivo com o
  prazo). O lote fica: contadores, hash, ocorrências mascaradas e trilha. Métrica `ingestion.files.deleted`.
- **Anonimização do titular** (`DebtorAnonymized`, consumidor `ingestion.debtor-anonymized`, `IngestionAnonymizer`;
  SEG-20261124-D01, decisão do responsável de 24/11/2026 e decisão 1460): o arquivo de carga com linha do titular
  mistura vários devedores e sai **inteiro**, em todos os lotes que o usam, com as mesmas marcações da retenção
  (auditoria `import_batch.file_deleted` com motivo "anonimização do titular"); o PDF de origem das importações PDF com
  linha do titular também sai (`pdf_import.file_deleted`). O armazenamento é o último passo da transação (ADR 0012).
  Desde a fatia 4 do D01h o lote também é **bloqueado** (§8.2): a conferência aberta é cancelada na hora e só o lote
  ainda em processamento deixa a remoção pendente em `ingestion.pending_file_erasure` (`V2304`, só a chave ou o id do
  PDF), concluída logo depois do encerramento pelo job de uso único `ingestion.pending-erasure` e, como última rede,
  pelo job diário `ingestion.file-retention`, com ou sem a política `IMPORT_FILES` (decisão 1461). Testes:
  `ImportFileRetentionIT#debtorAnonymizationDeletesTheWholeLoadFileThatContainsTheDebtor`,
  `#debtorAnonymizationBlocksTheBatchesClosesTheOpenReviewAndDeletesTheFileAtOnce` e
  `#runningBatchOfTheSubjectStopsAndItsFileIsErasedWhenItFinishes`.
- **Carga nova com o titular anonimizado** (SEG-20261124-D01h, decisões 1469 e 1470): a linha cujo título ou contrato
  de origem, no credor, pertence a um devedor anonimizado é recusada com `title.subject_anonymized` e nenhum devedor é
  criado (o debt confere em `DebtIngestionService#requireSubjectNotAnonymized`, antes de gravar contrato e título; a
  transação da linha desfaz o devedor criado para ela). `AnonymizedSubjectQueries` (debt `usecases`) devolve as
  referências conservadas do titular (`referencesOf`, com a referência mascarada por `Document.maskIfDocument`) e, em
  lote, os identificadores de título e de contrato de devedor anonimizado (`anonymizedKeys`). Teste:
  `DebtModuleIT#importOfTitleOfAnonymizedDebtorIsRejectedWithoutCreatingDebtor`. No ingestion, a recusa é **por bloco**,
  antes de validar e gravar, também na prévia (`ImportBatchProcessor#processBlock`, uma consulta `anonymizedKeys` por
  bloco com os títulos e contratos das linhas): ocorrência de erro `title.subject_anonymized` no campo `id_titulo` ou
  `contrato`, mensagem neutra, valor por linha da conferência sem o índice do documento (D01k) e métrica
  `ingestion.rows.rejected{reason=subject_anonymized}`; a recusa vem antes da duplicidade. Linha "pago/cancelado"
  (que não grava o título) de título de titular anonimizado é recusada em vez de suspendê-lo, defesa para a
  anonimização no meio do bloco (decisão 1477): antes de ler o status, o `RowWriter` trava o devedor do título em modo
  compartilhado pela porta do debt (`DebtIngestionPort#lockReportedTitle`, decisão 1624), que devolve a recusa
  `title.subject_anonymized`; a anonimização simultânea espera a linha ou a linha a vê. Recusa que volta da gravação
  bloqueia o lote como a do bloco (decisão 1496). API pública: o `code` é documentado no `ImportIssue`, sem mudar o
  contrato (changelog 1.0.0). Testes: `AnonymizedSubjectImportIT` e `SubjectErasedMidBlockIT` (anonimização no meio do
  bloco e as duas ordens da corrida).
- **Titular eliminado a pedido com título novo ou como coobrigado** (decisões 1471 e 1498): só na importação (nunca na
  validação nem na prévia), as linhas válidas a gravar de cada bloco são conferidas pelo documento do devedor e dos
  coobrigados contra os pedidos de eliminação executados (`AnonymizedSubjectQueries#erasedSubjectsAmong`, uma consulta
  por bloco). A linha inteira é recusada com `row.not_accepted`, sem campo e com texto neutro; o lote **não** é
  bloqueado nem pede novo arquivo; métrica `ingestion.rows.rejected{reason=erasure_request}`. A criação do devedor
  confere de novo depois do insert (corrida com a eliminação). Desenho em `conformidade.md` §10.
- Sem o arquivo: download do original, nova conferência a partir do lote e reprocessamento respondem
  **409 `import_batch.file_deleted`**; um job de processamento que encontre o lote sem arquivo falha de forma
  definitiva. A tela do lote mostra a data do descarte e esconde o download e o reprocessamento (`fileDeletedAt` na
  view).
- Armazenamento versionado: o objeto recebe a tag `retention-class=import` na gravação e a regra de lifecycle
  `imports-noncurrent-expiration` expira a versão anterior ao delete marker em 1 dia (decisão 878; objetos antigos:
  `scripts/ops/tag-import-objects.sh`).
- O PDF da importação inteligente tem retenção própria de 120 dias (importacao-pdf.md §11); o CSV canônico que ele gera
  segue esta política.


### 8.2 Bloqueio do lote por titular anonimizado (SEG-20261124-D01h, decisões 1469 e 1488–1493)

- **Detecção** (`IngestionAnonymizer`, na transação do consumidor `ingestion.debtor-anonymized`): linhas com o devedor
  gravado (`ix_import_batch_row_by_debtor`) **e** linhas do credor com o identificador de um título conservado do titular
  (`AnonymizedSubjectQueries#referencesOf`; `ix_import_batch_row_by_external_id`, V2305) — pega prévia, linha com erro,
  conferência recusada e título só baixado. Os lotes que compartilham o arquivo (nova conferência, reprocessamento)
  e os do credor com o mesmo conteúdo sob outra chave (reenvio, decisão 1495) entram com as mesmas linhas; as importações
  PDF das conferências desses lotes também. Depois das travas o anonimizador procura de novo (lote criado com o mesmo
  arquivo enquanto isso); reprocessar e abrir nova conferência travam o lote de origem.
- **Bloqueio** (`ImportBatch#block`, idempotente; lotes travados numa instrução, em ordem de id): na fila ou aguardando formato →
  cancelado na hora; em validação ou importação → cancelamento do sistema, que para ao fim do bloco corrente ou no
  início da próxima fatia (`commit` e `finish` do processador travam o lote); encerrado → só marcado
  (`blocked_reason = SUBJECT_ANONYMIZED`, `blocked_at`). Conferência aberta (`OPEN`, `AWAITING_APPROVAL`) → cancelada
  pelo sistema (`import_review.closed_by_system`); o lote cancelado na fila sai da fila de jobs. O PDF de origem achado
  já foi aprovado e sai com o arquivo (o PDF aberto não tem lote: resíduo).
- **Registro** `ingestion.import_subject_block` (V2305, append-only): efeito, conferência fechada, aviso ao credor do
  compliance (`CreditorErasureNoticeStatusQueries#noticeFor`, porta mínima; nulo se o credor do lote não tem título
  conservado do titular; `on delete set null`), quantidade de linhas e até 500 linhas (`import_subject_block_line`: número, referência
  mascarada por `Document.maskIfDocument` sem caracteres de controle, `DEBTOR` ou `TITLE_REFERENCE`). A busca pelo
  título compara a **chave HMAC da linha** (`import_batch_row.title_key`, V2309, gravada na inclusão por
  `ImportRowTitleKeys` com `shared.crypto.ExternalIdDigest`) com a `titleKey` das referências do debt, porque o
  identificador com CPF/CNPJ do título passa a `anon:` na anonimização (decisão 1476). A linha continua imutável: o
  gatilho só aceita preencher a chave nula, o que o job `ingestion.row-title-key-backfill` (enfileirado pela V2309) faz
  nas linhas anteriores (cursor de id). Toda linha nova exige a chave (`ck_import_batch_row_title_key_present`,
  `not valid` para as anteriores; validar depois do preenchimento). O identificador cru da linha fica com o D01k
  (decisão 1610). Prefixo `anon:` reservado (`row.external_id_reserved`, `row.contract_number_reserved`) e caractere de
  controle recusado (`row.external_id_invalid`, `row.contract_number_invalid`; decisão 1622). Base do pedido de
  novo arquivo ao credor (fatia 5). Retenção: enquanto o lote existir (decisão 1494).
- **Arquivo**: sai na hora (conferência já cancelada); lote em processamento → pendente e job de uso único
  `ingestion.pending-erasure` enfileirado no encerramento do lote bloqueado (a falha sobe e a fila tenta de novo; o job
  diário é a última rede). O reenvio recusado pelo SHA-256 não chega a gravar o arquivo no armazenamento.
- **Guardas** (`BatchCreation`): lote bloqueado não reprocessa, não abre nova conferência nem baixa o arquivo (409
  `import_batch.blocked_subject_anonymized`, antes do "arquivo descartado"); o mesmo conteúdo (SHA-256) de lote bloqueado
  do credor é recusado em todo caminho de criação — envio, API, conferência, prévia — mesmo com confirmação (422
  `import.file_blocked_subject_anonymized`). O SHA-256 é conveniência, não controle: o arquivo alterado passa, e a
  recusa por linha (§8.1, decisão 1477) protege.
- **Trilha e indicadores**: auditoria `import_batch.blocked_subject_anonymized` (status, efeito, linhas, quantas pelo
  título, conferência, aviso, evento), evento de negócio `import.batch_blocked` e métrica `ingestion.batches.blocked{effect}`
  ([logs-e-metricas.md](../logs-e-metricas.md)).
- **Achado na própria carga** (decisão 1496): o lote cujo processamento recusa linha de titular anonimizado (§8.1)
  também é bloqueado no bloco em que a recusa acontece (`ImportBatch#markSubjectFound`, sem cancelar), com registro de
  origem `FOUND_IN_LOAD` (V2306), ligado ao aviso ao credor (`AnonymizedSubjectQueries#anonymizedDebtorsOf` +
  `noticeFor`), e remoção pendente do arquivo e do PDF de origem com o lote de origem em coluna própria
  (`origin_batch_id`, V2308; a auditoria do descarte cita `originBatchId`, não `sourceEventId`); no encerramento, a
  conferência aberta da prévia é cancelada pelo sistema e o job de uso único bloqueia os lotes do credor com o mesmo
  conteúdo (`IngestionAnonymizer#extendFoundInLoad`) e apaga os arquivos. A conferência aberta desses lotes também é
  cancelada pelo sistema (SEG-20261202-06, decisão 1628): o consumidor, o encerramento e a extensão usam o mesmo
  fechamento (`BlockedReviewCloser`, `import_review.closed_by_system`) — senão seguraria a remoção pendente e a
  retenção —, também no lote do mesmo conteúdo que já estava bloqueado. Nos lotes do mesmo conteúdo e no consumidor, a
  conferência fechada vai no registro do bloqueio e na auditoria (`reviewId`); no lote que achou o titular na carga,
  ela é fechada no encerramento e o vínculo fica na auditoria `import_review.closed_by_system` (`batchId`). Auditoria
  `import_batch.blocked_subject_found` (`detectedBy`: `load_block` na recusa do bloco, `finish_recheck` na
  reconferência abaixo).
- **Reconferência no encerramento** (SEG-20261130-05, decisão 1625; `SubjectRecheck`): o bloco consulta o titular
  anonimizado uma vez, no início, e só registra no fim as linhas que não passam pela gravação (prévia, erro de validação,
  excluída na conferência, recusada a pedido); o consumidor procura uma vez. Se a anonimização confirma entre as duas
  coisas e o consumidor procura antes do fim do bloco, a linha escaparia. Por isso o `finish` e o `fail` do processador,
  com o lote travado e antes de mudar o status, pedem ao debt as chaves dos títulos do credor cujos devedores foram
  anonimizados desde o início do lote menos a folga (`AnonymizedSubjectQueries#anonymizedKeysSince`;
  `app.ingestion.subject-recheck-slack`, padrão 1 h, porque a data da anonimização é gravada no começo da transação dela;
  as duas datas vêm do relógio da aplicação, e a folga absorve também a diferença de relógio entre instâncias; mínimo
  5 min, recusado na inicialização)
  e casam com **todas** as linhas registradas do lote (`title_key`, 500 chaves por consulta). As linhas ainda fora do
  registro de bloqueio do lote entram como `FOUND_IN_LOAD`, com o aviso ao credor pelos devedores devolvidos. Fecha pela
  ordem de visibilidade, sem trava nova: a leitura roda depois do último bloco, então a anonimização que causou a
  escapada já está visível; a que confirmar depois acha todas as linhas pelo consumidor. O `fail` passou a travar o lote
  e a tratar o lote bloqueado como o `finish` (conferência cancelada e job `ingestion.pending-erasure`), e toda transação
  **do processador** que grava o lote o trava: sem a trava, o cruzamento com o consumidor esbarra na versão do lote
  (`BaseEntity#version`) e desfaz a transação — nova tentativa da fatia ou, no `fail` da última tentativa, lote que
  nunca se encerra. As ações do usuário que alteram o lote ou criam a importação a partir da prévia também travam
  (SEG-20261202-02, decisão 1629): cancelar o lote (`ImportBatchService#cancel`) trava o lote antes de ler; formato,
  efetivação, aprovação e cancelamento da conferência (`ImportReviewService#lockForPreviewChange`) leem só a prévia
  corrente e o credor, conferem o escopo, travam a prévia e depois a conferência — a ordem lote → conferência do
  consumidor, da extensão do bloqueio e do encerramento; o consumidor trava os lotes das duas passadas antes de fechar
  qualquer conferência —, então esperam o bloqueio em curso e seguem sobre o estado gravado (conferência já cancelada
  pelo sistema → 409 `import_review.not_cancellable`; prévia trocada entre a leitura e a trava → 409
  `import_review.preview_outdated`). O `commit` segura a prévia também durante o cálculo do impacto; sem `lock_timeout`
  nas transações do usuário (registro para o `arquiteto`). Os comandos que só gravam a conferência (passo
  atual, totais, alertas, recusa) seguem com a versão (`@Version`): no cruzamento com o cancelamento pelo sistema,
  409 com a conferência já encerrada. IT `UserActionDuringBlockIT`. Se a reconferência (ou o tratamento do lote bloqueado)
  falhar também no `fail` da última tentativa, o lote não fica aberto (SEG-20261202-03, decisão 1626): o `fail` encerra
  como falho noutra transação, sem ela e sem o tratamento do bloqueio (auditoria `import_batch.failed` com `subjectRecheck=deferred`, WARN técnico só
  com o lote e o tipo do erro), e enfileira junto o job de uso único `ingestion.subject-recheck`, que reconfere o lote já
  encerrado, com ele travado, e trata o bloqueio (`detectedBy=deferred_recheck`), auditando `import_batch.subject_rechecked`
  (`linesFound`) mesmo sem achado; se a reconferência falhar, o bloqueio já conhecido é tratado assim mesmo, a falha sobe
  e a fila tenta de novo, e esgotado o job vai para os mortos (alarme dos jobs). Se o encerramento de emergência também
  falhar, a falha sobe com a original anexada; o lote que ficar em andamento com o job morto é encerrado pela varredura
  abaixo.
- **Varredura de lotes parados** (SEG-20261202-05, decisão 1627; `StalledBatchSweep`, a cada 30 min,
  `app.ingestion.stalled-batch-cron`, uma instância por vez): lote recebido ou em processamento sem atualização há
  `app.ingestion.stalled-batch-after` (padrão 2 h, mínimo 30 min, acima das novas tentativas do job) e **sem job de
  processamento ativo** (`JobQueue#hasActive` pelo prefixo da chave das fatias, `batch:<id>:`; pendente, aguardando nova
  tentativa ou em execução) é encerrado como falho pelo `fail` do processador (`import.stalled`), com a reconferência do
  titular ou a adiada; até 200 lotes por assessoria por execução, entre 1.000 candidatos (índice parcial `ix_import_batch_open_updated`, V2311). A seleção roda noutra transação: o `fail` confere de novo, com o lote travado, que ele continua parado (invariante: lote aberto só avança com job ativo). Todo job de processamento leva a chave `batch:<id>:<fatia>`: job sem chave seria invisível à varredura. A falha permanente do job (`PermanentJobFailure`:
  layout ausente, arquivo descartado) também encerra o lote como falho (`import.processing_unavailable`) antes de o job
  ir para os mortos. Assim a remoção pendente do arquivo deixa de ficar travada pelo lote aberto. Métrica
  `ingestion.batches.stalled{outcome}`. Até o job rodar, o lote fica FAILED sem bloqueio e com o **arquivo retido**
  (SEG-20261202-04, decisão 1791). A retenção é do **conteúdo** (`ImportFileHold`): o download é recusado
  (`import_batch.file_on_hold`) no lote marcado, na prévia e nos lotes da mesma conferência e em todo lote do credor com o
  mesmo SHA-256 (reenvio, reprocessamento, nova conferência); o PDF de origem de uma conferência cujo lote, ou lote do
  mesmo conteúdo, está marcado recusa o arquivo, a imagem das páginas e os títulos lidos (`pdf_import.file_on_hold`), e a
  consulta dele não lê o PDF (fica o resumo gravado). O detalhe do lote traz `fileOnHold` pela regra completa; a lista e
  as respostas de comando, só pela marca do próprio lote. As telas do lote e do PDF mostram o motivo no lugar do download,
  das páginas e dos títulos. O reprocessamento continua liberado (o lote novo nasce retido, recusa a linha no bloco e
  estende o bloqueio ao original). O bloqueio estendido aos lotes do mesmo conteúdo põe na remoção também o PDF de origem
  deles (SEG-20261204-02). Job morto de
  `ingestion.subject-recheck` = reconferência não rodou: alarme próprio `ingestion-subject-recheck-dead` (o `jobs-dead`
  conta o total de jobs mortos e não notifica de novo) e runbook em logs-e-metricas.md §6.5. O lote fica marcado (`subject_recheck_pending_since`, V2312) até a
  reconferência rodar até o fim — o job limpa a marca na mesma transação —, e a **varredura de rearme**
  (SEG-20261202-18, decisão 1790; `SubjectRecheckRearmSweep`, uma vez por dia,
  `app.ingestion.subject-recheck-rearm-cron`, e na subida da aplicação, uma instância por vez) enfileira job novo
  para o lote marcado há mais de 1 h e sem job ativo, com o lote travado (até 200 por assessoria por execução, os
  mais antigos primeiro; métrica `ingestion.subject.recheck.rearmed{outcome}` e alarme
  `ingestion-subject-recheck-rearm-error` para a falha da própria varredura): corrigida a causa, a reconferência
  roda sozinha; se a assessoria quiser a carga antes, ela reprocessa o lote. Lotes anteriores à V2312 não são
  marcados. Métrica `ingestion.subject.recheck{outcome}`.
  - **Ordem de travas:** nenhuma transação que segure trava de devedor trava `import_batch` (a reconferência só lê no
    debt; o `RowWriter` usa transação própria, separada do fim do bloco). Reconsultar com trava no fim de cada bloco foi
    descartado por isso (impasse com a carga que trava devedor e coobrigado fora da ordem de id).
  - **Resíduo** (com a decisão 1493): a reconferência só alcança linhas registradas — as linhas depois do ponto de parada
    de um lote cancelado ou falho no meio e as do bloco que não confirmou antes da falha ficam no arquivo guardado; a
    retenção `IMPORT_FILES`, quando ligada, cobre. A chave do contrato na linha (titular só pelo contrato) fica com o
    SEG-20261130-06.
- **Tela do lote e pedido de novo arquivo** (fatia 5, decisão 1497): `ImportSubjectBlockUseCases` (`GET
  /api/v1/ingestion/batches/{id}/subject-block`, `IMPORT_VIEW`, 404 fora do escopo ou sem bloqueio; `POST
  .../subject-block/request-sent`, `IMPORT_EXECUTE` + `IMPORT_VIEW` e o credor do lote, `{sentAt, channel}`, uma vez só,
  recusado com o lote em processamento (`import_file_request.batch_in_progress`) —
  `import_file_request`, V2307, append-only, retenção enquanto o lote existir). O texto pronto
  (`CreditorFileRequestText`) identifica o arquivo pelo protocolo (data, nome e início do SHA-256) e as linhas pela
  referência mascarada. A situação do aviso da eliminação vem de `CreditorErasureNoticeStatusQueries#statusOf`
  (`IMPORT_VIEW` e o credor). O registro do pedido também aparece como evidência no aviso da eliminação ao credor, pela
  porta `compliance :: spi` `NewFileRequests` que o ingestion implementa (decisão 1623). Lista com o filtro `blocked` (`ALL`, `PENDING_REQUEST`, `REQUESTED`; na tela
  `?bloqueados=todos|pendentes|enviados`) e o selo "LGPD: linhas recusadas"; pendência
  `ingestion.blocked_batches` até o registro do pedido. Auditoria `import_batch.file_request_sent`, evento de negócio
  `import.file_request_sent`.
- **Resíduos** (decisão 1493): linha sem `id_titulo` ou com mais de 80 caracteres não é registrada e não é achada; PDF
  ainda aberto (sem lote) e o reenvio do mesmo PDF; título novo do titular que nunca chegou ao debt. O lote que ainda
  não tinha gravado a linha do titular fica bloqueado quando o processamento chega a ela (decisão 1496).
- Testes: `ImportBatchTest` (efeito em cada estado, idempotência, pedido do usuário mantido),
  `ImportFileRetentionIT` (conferência fechada e arquivo apagado na hora; 409 e 422; lote em processamento para e o
  encerramento agenda a remoção), `AnonymizedSubjectImportIT#earlierPreviewWithTheSubjectsTitleIsBlockedByTheTitleReference`.

### 8.3 Motivo do cancelamento informado pelo credor (devolução B2B fase B3, decisões 1870 e 1872–1873)

Coluna opcional `motivo_cancelamento` (`CanonicalField.CANCELLATION_REASON`, acrescentada ao fim do layout canônico,
versão 1 mantida; layouts de credor e mapas da Importação PDF a usam como qualquer campo — rótulo em `MapExplainer` e
em `FIELD_LABELS` do front). O `RowValidator` converte o termo pelo vocabulário `LegalTerms.CANCELLATION_REASONS`
(termos usuais em pt-BR sem acento/caixa e os próprios códigos do `CancellationReason` do debt) em
`ParsedRow.cancellationReason`. Dado complementar: valor não reconhecido é **aviso** `row.cancellation_reason_invalid`
e o motivo é ignorado (a linha segue e o título é suspenso como antes — diferente de `situacao` desconhecida, que é
erro porque muda o tratamento do título); preenchido com outra situação → aviso
`row.cancellation_reason_without_cancelled` (sem aviso a mais quando a própria `situacao` é inválida). O `RowWriter`
passa o código a `DebtTitleUseCases#suspendReportedByCreditor`, que o grava no título suspenso
(`reported_cancellation_reason_code`, [debt.md](debt.md) §18) e na auditoria `debt_title.suspended_by_creditor_report`.
O valor bruto da coluna não é gravado (só o código) e os dois avisos vão sem o trecho do valor: o texto livre do
credor pode trazer dado pessoal (minimização). Pelo mesmo motivo o campo é marcado como pessoal
(`personal = true`, decisão 1875, SEG-20261205-63): sai mascarado pelo `IssueValueMasker` nos relatórios e na
visualização mascarada dos registros da Importação PDF. Os códigos aceitos são amarrados ao `CancellationReason` do debt
por `CancellationReasonCodesTest` (vocabulário da carga e `@Pattern` da API pública).
Sem evento nem métrica nova (a auditoria ganha o campo; [logs-e-metricas.md](../logs-e-metricas.md)).

## 9. Testes

- Unitários: tabela de casos do `AmountParser` (`1.00`, `1,00`, `1.000`, `1,000`, `1.000,00`, `1,000.00`, `1.000.000`,
  `1 000,00`, `R$ 1.234,56`, `-1,5`, `(1,50)`, `1e3`, …), `ColumnFormatAnalyzer` (colunas mistas, só ambíguas, inferidas,
  tipadas), `ControlTotals` (tolerâncias, razão 10ⁿ), `LogScaleStats` (mediana/MAD conferidos à mão),
  `AmountOutlierPolicy`, `ImportReview` (bloqueios, segregação), leitores (tipado × texto no XLSX, números JSON).
- Integração (`ImportFileRetentionIT`): política desabilitada não descarta; habilitada descarta o arquivo compartilhado
  pelo lote e pelo reprocessamento (uma auditoria, os dois lotes marcados), preserva o arquivo da conferência aberta e
  responde 409 no download, na nova conferência e no reprocessamento. Unitário `PdfRetentionTest` (rodadas até esvaziar).
- Unitário `RowValidatorCancellationReasonTest` (termos e códigos de `motivo_cancelamento`, avisos) e integração
  `IngestionModuleIT#cancellationReasonReportedByTheCreditorIsStoredOnTheSuspendedTitle` (coluna e auditoria gravadas
  só com `CANCELADO` e motivo reconhecido).
- Integração (`IngestionReviewIT`): separador misturado barrado até a decisão; totais divergentes bloqueiam e apontam
  a razão 10ⁿ; alertas revisados liberam; linha excluída não é gravada; aprovação de segunda pessoa; API com strings
  ambíguas falha sem decisão e importa com `numberFormat`; totais de controle da API; carteira empresarial sem o alerta
  de encargos do CDC e com o de separador decimal (`ReviewSignalsTest` cobre a regra pura).
