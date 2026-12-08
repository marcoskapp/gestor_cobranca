# Portal do credor: devolução B2B fase C, importação, consulta de títulos e instruções

Refinamento de 05/12/2026 (analista de negócio, a pedido do responsável). As decisões D1–D19 são recomendações; ao serem
implementadas, viram decisões autônomas numeradas em [decisoes-autonomas.md](decisoes-autonomas.md).

## Resumo

- **O que foi pedido:** refinar quatro entregas do portal do credor.
  - Fase C da devolução B2B: mensagens ligadas à contestação e confirmação do recebimento do produto.
  - Portal 1: importação de carga pelo credor.
  - Portal 2: consulta de títulos.
  - Portal 3: instruções do credor à assessoria.
- **O que já existe:** o portal tem identidade, Início, prestação de contas, contestações com resposta, pagamento direto e arquivo de baixas. Faltam ainda a central "Pedidos" e a fila "Pedidos dos credores" (aprovadas em [portal-credor.md §5](portal-credor.md), sem nada no código), Casos/Carteiras e a suspensão pelo portal.
- **Recomendação:** construir na fase C a base comum de "pedidos e mensagens" (contexto + tema + prazos + fila na assessoria), já pensada para o Portal 3. O aviso de recebimento vira declaração do credor e uma pessoa confirma com um clique, o que mantém a 1861. A carga pelo credor nunca é efetivada sem a assessoria. A consulta segue as regras de minimização já aprovadas.
- **O que depende do responsável:** D1, D6, D10, D16 e D17 são os pontos que mais mudam o escopo. Nenhum dos quatro exige serviço ou provedor novo. Há três dependências externas já abertas (#33, #9 e o contrato de operador com o jurídico).

---

## 0. Base comum: o que existe hoje

| Peça | Situação | Onde |
| --- | --- | --- |
| Ator `CREDITOR`, perfis fixos do credor | Feito | `identity/domain/model/creditor/CreditorRole.java` (Gestão, Financeiro, Jurídico, Compliance, Consulta), decisão 1396 |
| Portas `<modulo> :: creditor` | settlement, collection, payment, analytics, identity | `*/application/port/in/creditor/*`. Regras `creditorPortsAreUsedOnlyByTheCreditorPortalAndTheirOwners` e `creditorPortalEndpointsNeverTakeACreditorId` em `ArchitectureTest` |
| Módulo `creditorportal` | Sem tabela própria; faixa V2600–V2699 reservada | [visao-geral.md §8](../arquitetura/visao-geral.md) |
| Central "Pedidos" (protocolo, prazos nos dois sentidos, mensagens) e fila "Pedidos dos credores" | **Aprovada, não implementada** | [portal-credor.md §3, §5, §8 (fase 2)](portal-credor.md) |
| Casos/Carteiras, linha do tempo em linguagem do credor, suspender na hora / retomar por pedido | **Aprovado (fase 2), não implementado** | [portal-credor.md §4, §5, decisões do responsável 7–9](portal-credor.md) |
| "Minha atividade" com lista branca | Feito; ação nova sem decisão quebra o teste | `CreditorActivityCatalog` / `CreditorActivityCatalogTest` |
| Pendências da assessoria | Contrato `shared.pendingwork.PendingWorkSource`, uma fonte por módulo | [pendencias.md](../tecnico/desenho/pendencias.md) |

**Regra central aprovada** ([portal-credor.md §5](portal-credor.md)): *"o que é declaração do credor ou reduz a pressão sobre o devedor vale na hora; o que mexe em valor, saldo, comissão ou aumenta a pressão vira pedido que a assessoria aprova."* Todas as recomendações abaixo partem dela.

---

## 1. Fase C da devolução B2B: pedidos e mensagens da contestação

> **Fase C1 implementada em 05/12/2026 com ajustes** (decisões 1876–1883, [collection.md §7.8](../tecnico/desenho/collection.md)):
> sem documentos (1879); data mínima no início da espera; sem prazo de confirmação para a assessoria; a pendência vai ao
> responsável e a gestão vê todas do escopo. As mensagens (H-C2 e H-C3) ficam para a fase C2, no módulo `creditorrequest`.
>
> **Fase C2 implementada em 07/12/2026** (ADR 0016, decisões 1885–1901, [creditorrequest.md](../tecnico/desenho/creditorrequest.md)):
> mensagem do credor com texto obrigatório e até 5 documentos (1885); resposta da assessoria só com texto (1893);
> documento vira evidência só quando o analista junta (1890); "a assessoria responde até" em 2 dias úteis, só lembrete
> (1888); tetos diários no banco (1887); a conversa fecha com a contestação (1886); fila "Mensagens dos credores"
> (`/cobranca/mensagens-dos-credores`, 1900; o nome "Pedidos dos credores" fica para a central de pedidos — desde o
> Portal 3, a fila é o filtro "Mensagens nas contestações" da central `/pedidos-dos-credores`, decisão 1941) e
> pendência "Mensagens do credor sem resposta" (1895), com link direto para o bloco na contestação. Devedor anonimizado
> não recebe mensagem nova e a cópia juntada sai da conversa (1899). Erros que o credor pode ver:
> `creditor_request.daily_limit` e `creditor_request.busy` (429), `creditor_request.too_many_documents` e os de texto e
> documento (`creditor_request.text_*`, `creditor_request.document_*`, 422), contestação encerrada e devedor
> anonimizado (409). Retenção por prazo pendente do jurídico.

### Problema e objetivo
- Hoje o credor vê a etapa "aguardando devolução" (decisão 1863), mas para avisar que recebeu o produto precisa responder ao e-mail.
- O analista só fica sabendo por fora e registra à mão (`DisputeUseCases#closeReturn`).
- Também não há como o credor mandar uma mensagem ou um documento depois de responder (pendência "juntada após a resposta", [portal-credor desenho §3d](../tecnico/desenho/portal-credor.md)).
- **Métricas de sucesso:**
  - tempo entre o recebimento informado e a resolução;
  - "Retorno do credor" ([indicadores.md §7](indicadores.md));
  - quantos títulos saem por devolução (`cancellation_reason_code = PRODUCT_RETURN`);
  - contestações de produto resolvidas dentro do prazo de resposta ao devedor.

### O que já existe
- `Dispute.productReturn` com situação, prazo, vencido e recebimento: V0615, [collection.md](../tecnico/desenho/collection.md) (seção "Aguardando devolução").
- `DisputeUseCases#awaitReturn` e `#closeReturn(CloseReturnCommand(received, receivedOn))`.
- Tarefa `collection.dispute_return_overdue`.
- No portal, `CreditorDisputeUseCases.CreditorProductReturn` e `CreditorDisputePortalUseCases.ProductReturnItem`.
- Resposta do credor pela quarentena: `DisputeCreditorChannel.respond`, origem `CREDITOR_PORTAL`.
- Precedente "a confirmar": a resposta por e-mail entra como "recebido por e-mail, a confirmar" e só vale depois que o analista confirma ([contestacoes.md §4 item 7](contestacoes.md)).
- Decisões: 1860, **1861 (encerrar a espera é sempre uma pessoa)**, 1862, 1863 (a ação do credor ficou para a fase C), 1866, 1423 (o portal só mostra contestações com pedido ao credor), 1426 (quarentena para toda origem externa), 1428 (sem nova verificação do MFA na resposta).

### Histórias e critérios de aceite

**H-C1.** Como pessoa do credor com `CREDITOR_DISPUTE_RESPOND`, quero informar no portal que recebi o produto devolvido, para que a assessoria encerre a contestação sem depender de e-mail.
1. Dado uma contestação de produto com a devolução em `AWAITING`, quando eu escolho "Recebi o produto", então vejo a data de hoje preenchida (editável: não futura e não anterior ao aceite da devolução), uma observação opcional (até 1.000 caracteres) e até 3 documentos opcionais (foto, nota de devolução) pela quarentena.
2. Ao confirmar, a contestação mostra "Recebimento informado por você em dd/mm; a assessoria confirma até dd/mm". A espera **continua `AWAITING`** e nada muda na cobrança nem no título.
3. Na assessoria aparece a pendência "Recebimentos informados pelo credor a confirmar" para o responsável (ou para a gestão, se não houver responsável). A ficha mostra a declaração (pessoa do credor, instante, data informada, documentos) e "Confirmar recebimento", que chama `closeReturn(received=true, receivedOn=data do credor)` já preenchido. Também há "Não confirmar", com motivo que o credor vê.
4. Com o prazo vencido e sem recebimento, o credor também pode informar "Não recebi". Isso vira a mesma pendência, que nunca retoma a cobrança sozinha.
5. Contestação já resolvida, retirada ou com a espera encerrada → 409 e a ficha é recarregada. Outro credor → 404 com `SCOPE_DENIED`. Perfil Consulta, Financeiro ou Compliance não vê a ação.
6. Uma declaração em aberto por contestação. Uma nova declaração substitui a anterior, que fica no histórico.
7. Toda ação gera `AuditEntry` (ator `CREDITOR`), evento sem dado pessoal e item em "Minha atividade".

**H-C2.** Como pessoa do credor, quero mandar uma mensagem com ou sem documentos numa contestação que vejo no portal, para tirar uma dúvida ou juntar um documento depois de responder.
1. Só nas contestações visíveis no portal (com pedido, decisão 1423) e abertas.
2. A mensagem tem texto de até 4.000 caracteres e até 5 documentos de 10 MB pela quarentena. O documento vira evidência "do credor" **só** quando o analista aceita a juntada.
3. Prazo da assessoria visível: "A assessoria responde até…". Premissa: 2 dias úteis, só como lembrete e sinal de vencido.
4. A assessoria responde com uma **mensagem** (sem prazo para o credor) ou com o "Solicitar ao credor" de sempre (pedido formal, com prazo, que aparece em "Aguardando você").
5. Limites: os mesmos do `CreditorUploadLimiter` e do `CreditorRequestSizeFilter`, mais 20 mensagens por dia por contestação (premissa).
6. Respondida a mensagem, ela sai da pendência. Contestação resolvida → a conversa fica só leitura.

**H-C3.** Como analista com `DISPUTE_WORK`, quero ver e responder às mensagens do credor na página da contestação. A tela avisa para não copiar o relato do devedor, e as pendências são "Mensagens do credor sem resposta" e "Recebimentos informados a confirmar".

### Perfis e permissões
- **Credor:** reaproveitar `CREDITOR_DISPUTE_RESPOND` (Gestão de recuperação e Jurídico). Ler fica com `CREDITOR_PORTAL_OVERVIEW` (D3).
- **Assessoria:** `DISPUTE_WORK`/`DISPUTE_MANAGE`, com a mesma visibilidade das fontes `collection.disputes_mine`/`disputes_due` (responsável; gestão vê todas do escopo).
- **Novas fontes de pendência no collection:** `collection.dispute_creditor_messages` e `collection.dispute_return_reported`.

### Conformidade
- **LGPD:** o texto livre do credor pode trazer dado pessoal do devedor (o credor é controlador, a assessoria operadora, [portal-credor.md §6](portal-credor.md)). Por isso:
  - nunca em log, evento ou métrica;
  - a resposta da assessoria nunca vem preenchida com o relato (decisão 1852);
  - retenção das mensagens numa categoria nova, com prazo definido pelo jurídico (premissa: a mesma da contestação);
  - documentos sempre pela quarentena (o antivírus segue na #33).
- **CDC:** o prazo de resposta ao devedor não pausa (1862). Confirmar o recebimento mais cedo acelera o cancelamento por devolução, o que protege o devedor. Nenhuma mensagem do credor muda a cobrança.
- **Auditoria e explicabilidade:** a declaração do credor e a confirmação humana ficam separadas e ligadas. O registro da devolução passa a saber a origem (`credor no portal, confirmado por <pessoa>`).

### Eventos, métricas e auditoria (documentar em [logs-e-metricas.md](../tecnico/logs-e-metricas.md))
- **Eventos:** `dispute.return_reported_by_creditor` (`outcome=received|not_received`), `dispute.return_report_confirmed`/`_declined`, `creditor_request.message_received`/`_answered` (ou `dispute.creditor_message_*`, conforme D2).
- **Métricas:**
  - `collection.disputes.product_returns{event=reported|report_confirmed|report_declined}`;
  - tempo entre a declaração e a confirmação;
  - `…creditor_messages{direction}`.
- **Auditoria:** `dispute.return_reported`, `dispute.return_report_confirmed`/`declined`, `dispute.creditor_message_sent`, `dispute.creditor_document_attached`.

### O que reaproveita
- `DisputeUseCases#closeReturn` (a confirmação é a chamada de sempre).
- A quarentena e as evidências de `DisputeCreditorChannel`.
- `CreditorUploadLimiter`, `CreditorRequestSizeFilter` e `CreditorVerifiedDownload`.
- `creditor-dispute-detail.ts` (novo bloco e diálogo).
- A ficha interna da contestação.
- O "Aguardando você": a mensagem da assessoria com pedido formal já entra.
- O snapshot `contracts/creditor-portal/dispute-detail.txt`.

### Riscos
- O credor declara "recebi" sem ter recebido, para cancelar? Pouco provável, porque o prejuízo é dele. O contrário é o risco real: declarar "não recebi" para retomar a cobrança. Por isso nenhuma declaração age sozinha.
- Mensagens viram chat livre: mitigado com contexto fixo (a contestação), prazo e tipos fechados.
- Restrições `check` de `actor_type`: as mensagens **não** podem usar o `communication` (`ck_message_sender` aceita só `USER`/`ASSISTANT`/`DEBTOR`/`SYSTEM`, [portal-credor desenho §4](../tecnico/desenho/portal-credor.md)).

### Tamanho e recorte
- **M** só a confirmação do recebimento mais as mensagens da contestação. **M-G** se já trouxer a base genérica de pedidos (D2).
- **Menor incremento com valor:** só a H-C1. A H-C2 e a H-C3 vêm em seguida, na mesma fase.

---

## 2. Portal 1: importação de carga pelo credor

### Como funcionam hoje os mapas
| Mapa | Dono | Escopo | Edição | Onde |
| --- | --- | --- | --- | --- |
| Layout canônico `PADRAO` | Fixo em código | Todos | Não | [layout-importacao.md §2](layout-importacao.md); `ImportLayoutUseCases#canonicalLayout`, `#writeTemplate` (modelo vazio CSV/XLSX) |
| Layout de credor (CSV/XLSX) | `ingestion.import_layout` (`ImportLayout`) | Por credor, opcionalmente por carteira; versionado e imutável; publicar cria versão nova | Assessoria (`ImportLayoutUseCases#publish`) | `ingestion/domain/model/ImportLayout.java` |
| Mapa de PDF salvo | `ingestion.pdf_layout_template` (`PdfLayoutTemplate`) | Por credor, pela impressão digital do layout; versionado | Assessoria, na validação do PDF | [importacao-pdf.md §6](../tecnico/desenho/importacao-pdf.md). Sem mapa salvo, a IA (Bedrock, aprovado) propõe |

**Fluxo atual na tela da assessoria:**
- A conferência (`ImportReview`, [importacao.md §1–5](../tecnico/desenho/importacao.md)) tem 6 passos: arquivo, formato, linhas, totais informados às cegas, alertas de ticket médio e IMPORTAR.
- Acima de R$ 1.000.000,00 exige segunda pessoa com `IMPORT_APPROVE`, diferente de quem enviou e de quem pediu.

**Pela API pública o credor já importa direto:**
- `POST /imports` e `/imports/files` em modo `IMPORT`, **sem conferência humana** ([api-publica desenho §8](../tecnico/desenho/api-publica.md)).
- O PDF fica "aguardando validação de uma pessoa da assessoria".

**Cancelamentos e suspensões na carga já existem:**
- A coluna `situacao` (`PAGO`/`CANCELADO`/`SUSPENSO`/`CONTESTADO`) suspende o título e nunca cancela. `motivo_cancelamento` (1870–1874) grava `reported_cancellation_reason_code`.
- Um principal menor que zera o saldo **encerra** o título (`SETTLED`, [layout-importacao.md §4](layout-importacao.md)).
- A assessoria confere em "Pagamentos › Baixas informadas pelo credor", aba "Pela carga do credor" ([pagamentos.md §5.0](../tecnico/desenho/pagamentos.md)).

**Esclarecimento sobre `CreditorReportedIsolation`:** não é uma regra da carga. É o nome do IT `payment/CreditorReportedIsolationIT`, que testa o isolamento das listas de baixas informadas pelo credor (pagamento e carga).

**Proteções LGPD da carga:**
- Bloqueio por titular anonimizado e recusa `title.subject_anonymized` ([importacao.md §8.1–8.2](../tecnico/desenho/importacao.md)).
- Recusa neutra `row.not_accepted` para o titular que pediu a eliminação.
- Retenção `IMPORT_FILES`.
- Pedido de novo arquivo ao credor (`import_file_request`).

### Problema e objetivo
- O credor manda a planilha por e-mail e alguém da assessoria a sobe.
- **Objetivos:** tirar o arquivo com CPF do e-mail, dar ao credor a prévia de erros e a conferência de totais (ele tem a soma de origem) e encurtar o tempo entre o envio e a carteira em cobrança.
- **Métricas:**
  - tempo entre o envio pelo credor e a efetivação;
  - taxa de cargas devolvidas ao credor;
  - % de linhas com erro na primeira tentativa;
  - divergências de totais (`ingestion.totals.checks{result}`).

### Histórias e critérios de aceite

**H-P1.1.** Como Gestão de recuperação do credor, quero enviar um arquivo de títulos para uma das minhas carteiras usando um layout já configurado para mim, para que a assessoria o carregue sem troca de e-mail.
1. Só aparece com a importação liberada para o credor (D9) e com a permissão `CREDITOR_IMPORT_SUBMIT`.
2. Carteira: só as do credor da sessão e ativas.
3. Layout: `PADRAO` mais os layouts **ativos** do credor (gerais ou da carteira), pelo nome, sem códigos. Sem layout próprio, aparecem o padrão e o link "Baixar modelo" (`writeTemplate`).
4. O credor não cria nem edita layout (D8). Pedir um layout novo é uma instrução (Portal 3, tema "Carga e cadastro").
5. CSV/XLSX até 50 MB, os mesmos limites de [layout-importacao.md §6](layout-importacao.md). O mesmo SHA-256 já importado ou em conferência na carteira é recusado com texto claro.
6. O envio cria uma conferência com origem `CREDITOR_PORTAL` e autor pessoa do credor. Nada é gravado na carteira.

**H-P1.2.** Como credor, quero ver a leitura do formato, os erros por linha e conferir meus totais, para corrigir o arquivo antes de a assessoria olhar.
1. Os passos 2 (formato), 3 (linhas, relatório de erros já mascarado), 4 (totais às cegas) e 5 (alertas com confirmar/excluir e justificativa) funcionam como na assessoria, com as mesmas regras de bloqueio.
2. Os alertas usam só o histórico **do próprio credor**, que já é o caso ([importacao.md §4.2](../tecnico/desenho/importacao.md)).
3. **Nunca mostrar ao credor** nada que revele devedor de outro credor (D10):
   - "devedores que já existiam receberam contato novo" (`GET /batches/{id}/contact-receipt`);
   - devedor novo × existente;
   - qualquer informação de devedor casado pelo documento fora dos títulos do credor.
   O devedor é casado pelo documento na assessoria inteira, não por credor ([layout-importacao.md §3](layout-importacao.md)). Ficam permitidos: títulos novos × existentes **do credor**, a suspender pela situação, linhas com erro e excluídas, e a soma.
4. As recusas LGPD aparecem com o texto neutro de hoje (`title.subject_anonymized`, `row.not_accepted`).

**H-P1.3.** Como credor, quero enviar a conferência para a assessoria e acompanhar a decisão.
1. "Enviar para a assessoria" exige os bloqueios resolvidos (`ImportReview#blockers`), a palavra ENVIAR e a nova verificação do MFA (D9). O estado novo é `AWAITING_AGENCY`; nada da conferência muda enquanto aguarda.
2. A tela mostra "A assessoria responde até…" (premissa: 2 dias úteis, só lembrete).
3. A assessoria vê tudo o que o credor decidiu (formato, totais informados × calculados, alertas e justificativas) e **efetiva** com IMPORTAR, ou **devolve** com um motivo que o credor vê. O credor então corrige e reenvia numa nova prévia.
4. Segregação: a pessoa do credor conta como quem enviou e pediu. Abaixo do limite, a pessoa da assessoria efetiva com `IMPORT_EXECUTE`. Acima, também com `IMPORT_APPROVE`, mantendo a regra de que o administrador não aprova a própria efetivação. Premissa para o `arquiteto`: as colunas de pessoa da `import_review` e o `check` de segregação passam a aceitar o ator credor.
5. Depois de efetivada, o credor vê o lote (situação, contadores, relatório de erros mascarado), nunca o arquivo de outro credor nem o original de volta (premissa: o original não volta ao credor).
6. Um lote que depois for bloqueado por titular anonimizado mostra só "A assessoria pediu um novo arquivo" com o protocolo (`CreditorFileRequestText`). Esse é o gancho da pendência D01h em "Aguardando você" ([portal-credor desenho §3f](../tecnico/desenho/portal-credor.md)).

**H-P1.4 (recorte posterior: PDF).** Como credor, quero enviar um PDF quando não tenho planilha.
- Recomendado: o mesmo caminho da API (`PdfImportUseCases.upload`, canal novo `CREDITOR_PORTAL`). O PDF fica "aguardando validação da assessoria".
- O credor **não** vê o editor de mapa nem a proposta da IA, só a situação (como `GET /imports/pdf/{id}`).
- Limite por credor e por dia por causa do custo da IA (premissa: 10 PDFs por dia).

### Perfis e permissões
- **Credor:** permissão nova `CREDITOR_IMPORT_SUBMIT` (recomendado: só Gestão de recuperação, D9). Ver as importações e os lotes do próprio credor com `CREDITOR_PORTAL_OVERVIEW` ([portal-credor.md §4](portal-credor.md) já lista "importações").
- **Assessoria:** liberação por credor com `CREDITOR_PORTAL_MANAGE`; efetivar com `IMPORT_EXECUTE` e acima do limite com `IMPORT_APPROVE`. Nos perfis padrão (`DefaultRoles`), `IMPORT_EXECUTE` está no Gestor, no Analista de carteiras e em Integrações; `IMPORT_APPROVE`, só no Gestor (e no Administrador).
- **Pendência:** uma fonte nova `ingestion.creditor_submissions` (ou a `ingestion.review_approval` ampliada) para quem tem `IMPORT_EXECUTE` no escopo do credor.

### Conformidade
- **LGPD:**
  - O arquivo tem CPF, nome e contatos do devedor. O canal autenticado substitui o e-mail, o que é ganho de segurança.
  - Base legal: a do credor controlador, sob o contrato de operador (premissa para o jurídico, [portal-credor.md §6](portal-credor.md)).
  - Minimização: o credor vê só os títulos dele, o relatório mascarado e nada de outros credores (D10).
  - Retenção `IMPORT_FILES` sem mudança. Um arquivo que nunca foi efetivado (devolvido ou abandonado) também entra na retenção; definir o prazo da conferência abandonada (premissa: cancelada pelo sistema em 30 dias).
- **CDC:** a carga cria devedores em cobrança, ou seja, aumenta a pressão. Por isso a efetivação é sempre da assessoria (D6). O cálculo de prescrição, a vulnerabilidade e o porteiro de contato seguem como hoje.
- **Segurança:** arquivo externo sem antivírus (#33). XLSX passa pelos limites contra *zip bomb*, mas o download do original pela assessoria deve marcar "enviado pelo credor, sem verificação de vírus" (como o `evidenceUnverified` dos pagamentos). Avaliação preventiva do `engenheiro-seguranca` obrigatória: upload e entrada externa.

### Eventos, métricas e auditoria
- **Auditoria:** a `import_review.*` de hoje, com ator `CREDITOR` e origem, mais `import_review.submitted_by_creditor` e `import_review.returned_to_creditor` (motivo).
- **Eventos:** `import.review_submitted_by_creditor`, `import.review_returned_to_creditor`.
- **Métricas:** `ingestion.review.creditor_portal{outcome=submitted|committed|returned|abandoned}` e o tempo entre o envio e a decisão.
- **"Minha atividade":** catálogo novo para as ações de importação.

### O que reaproveita
- `ImportReviewUseCases` (todos os passos), `ImportBatchUseCases.uploadFile` (`layoutId`, `VALIDATE_ONLY`), `ImportLayoutUseCases#list`/`#canonicalLayout`/`#writeTemplate`.
- `RowValidator`, `AmountParser`, `ColumnFormatAnalyzer`, `ControlTotals` e `ReviewSignals`.
- O relatório de erros mascarado e as guardas do `BatchCreation`.
- O que é novo: a porta `ingestion :: creditor`, que filtra o credor pelo ator e esconde o recibo de contatos.
- **Frontend:** o assistente de `features/ingestion` não serve direto na área `/credor`, que tem moldura, interceptor e token próprios. Extrair componentes de passo para `shared` é tarefa grande, e é ponto do `arquiteto`/`revisor-ux`.

### Riscos
- **Vazamento entre credores** pelo casamento do devedor por documento (D10). É o maior risco.
- A carga zera o saldo e encerra títulos (`SETTLED`), o que mexe em valor e comissão. Mitigado pela efetivação da assessoria.
- **Volume:** conferências abandonadas seguram a retenção do arquivo (a regra de retenção espera conferências abertas). Cancelamento automático por prazo.
- **Esforço:** é a entrega mais cara (assistente inteiro em outra área).

### Tamanho e recorte
- **G.**
- **Menor incremento:** H-P1.1 + H-P1.3 com o credor só enviando e vendo os erros de linha (passos 1 e 3), e a assessoria fazendo formato, totais e alertas como hoje (alternativa B da D7). Fica **M**.
- Depois: totais e alertas pelo credor, e o PDF (H-P1.4).

---

## 3. Portal 2: consulta de títulos

> **Portal 2, corte mínimo, implementado (07/12/2026).** Busca exata pelo número do título ou do contrato, ficha do
> título (situação, acordos, movimentos, pagamentos informados e contestações), "Mostrar nome" com permissão própria e
> cota diária, e "Informar pagamento" a partir da ficha. Arquitetura na
> [ADR 0017](../arquitetura/adr/0017-consulta-de-titulos-no-portal-do-credor.md); desenho em
> [portal-credor.md §3k](../tecnico/desenho/portal-credor.md); decisões 1903–1933. Fora do corte: busca por documento
> e linha do tempo de contatos (item 4 da priorização). O texto abaixo é o levantamento anterior à implementação.

### O que já existe
- A busca de título por número exato para o pagamento: `GET /api/creditor/v1/payments/titles?number=` (`CreditorPaymentService`). Devolve vencimento, parcela, saldo e se está em acordo.
- O informe de pagamento direto: `CreditorPaymentUseCases`/`CreditorPaymentPortalService`, sempre revisado, com MFA, `Idempotency-Key` e quarentena.
- A ficha do demonstrativo título a título: `CreditorSettlementUseCases#statementMovements`, com acordo, parcelas pagas e situação do título/acordo.
- As referências seguras do título: `debt :: references` (`TitleDisplayReferences`), mascaradas para titular anonimizado.
- As regras aprovadas: [portal-credor.md §4](portal-credor.md) (o que mostra e o que nunca mostra; linha do tempo "no máximo uma linha por dia, sem canal nem conteúdo") e as decisões do responsável 6, 7 e 9.

### Problema e objetivo
- O credor pergunta por e-mail "como está o título X?".
- **Objetivos:** dar a situação, os acordos, os pagamentos e as contestações sem expor o conteúdo da cobrança, e permitir informar o pagamento direto a partir do título.
- **Métricas:**
  - tempo entre o pagamento direto ao credor e a baixa (cobrança indevida evitada, CDC art. 42);
  - acordos em dia como contexto.

### Histórias e critérios de aceite

**H-P2.1.** Como pessoa do credor (`CREDITOR_PORTAL_OVERVIEW`), quero buscar meus títulos por número, contrato ou documento do devedor.
1. O termo vai no corpo da requisição, nunca na URL nem no log ([portal-credor.md §3](portal-credor.md)). Documento só exato e com dígito verificador.
2. Encontra só devedores com título do credor da sessão. Documento de devedor que só existe para outro credor recebe a **mesma** resposta vazia (anti-enumeração).
3. Lista com referência do credor e documento mascarado, sem nome (decisão do responsável 9). Mostra situação em linguagem do credor, saldo, vencimento, carteira e "em acordo"; 50 por página.
4. Filtros por carteira e situação guardados na URL (premissa de navegabilidade).
5. Limite de 30 buscas por minuto por pessoa (`CreditorReadLimiter`), com 429 e `Retry-After`.

**H-P2.2.** Como pessoa do credor, quero abrir a ficha do título.
1. Ficha com número no credor, contrato, parcela, vencimento, principal, saldo atual, carteira e situação com o motivo da lista fechada (D13):
   - "Em cobrança";
   - "Em acordo (parcela 2 de 6 paga)";
   - "Suspenso a pedido do credor";
   - "Suspenso: o devedor contestou";
   - "Suspenso: pagamento em análise";
   - "Suspenso: você informou pagamento/cancelamento na carga";
   - "Cobrança suspensa por conformidade" (sem motivo: vulnerabilidade, restrição, superendividamento);
   - "Encaminhado ao jurídico";
   - "Quitado";
   - "Cancelado (motivo)", pelo rótulo de `CANCELLATION_REASON_LABELS`;
   - "Devolvido a você".
2. O nome do devedor aparece só na ficha, com registro no log de acesso (decisão 9).
3. **Contatos** (D11): linha do tempo do caso com "Devedor atendido pela assessoria" no máximo uma vez por dia, mais "Último contato em dd/mm". Nunca canal, conteúdo, gravação, contato do devedor, nome do negociador, tentativas sem sucesso nem o horário.
4. **Acordos:** situação, valor, número de parcelas, parcelas pagas e vencidas, próxima parcela e o desconto só pelo valor, sem política nem alçada (como nos movimentos do demonstrativo).
5. **Pagamentos:** confirmados, estornos e "pago a você" separados, com link para o demonstrativo em que foram prestados (`focus` dos movimentos). Também os informes de pagamento direto em análise ou recusados.
6. **Contestações:** "O devedor contestou a cobrança" com situação e data. Link para a ficha da contestação **só** se houver pedido ao credor (decisão 1423); sem pedido, nada de detalhe (D14).
7. Título de outro credor → 404 com `SCOPE_DENIED`. Titular anonimizado → referência mascarada, sem nome.

**H-P2.3.** Como Gestão ou Financeiro (`CREDITOR_PAYMENT_REPORT`), quero informar um pagamento direto a partir da ficha do título. "Informar pagamento" abre o diálogo de hoje (`creditor-payments.ts`) com o título já conferido, e tudo o mais continua igual: comprovante, MFA, revisão sempre, idempotência e limite de 20 em análise.

**H-P2.4 (já aprovado na fase 2, fora deste corte salvo decisão).** Suspender a cobrança do título na hora e pedir a retomada (decisão do responsável 8). Recomendo que fique no Portal 3, como instrução de ação imediata.

### Perfis e permissões
- Sem permissão nova para consultar: `CREDITOR_PORTAL_OVERVIEW`.
- Informar pagamento: `CREDITOR_PAYMENT_REPORT`, que já existe.
- Avaliar se o nome do devedor na ficha deve exigir permissão própria (sub-item da D12).

### Conformidade
- **LGPD:** minimização como em §4, já aprovada; log de acesso ao abrir a ficha com nome; nada de outro credor; vulnerabilidade nunca aparece (LGPD art. 11, decisão 7). Retenção do log de acesso como hoje.
- **CDC:** mostrar a contagem e o canal dos contatos incentivaria o credor a cobrar "mais contato", o que vira pressão sobre o devedor. Por isso a recomendação de manter §4.
- **Superendividamento:** aparece como situação do caso ([portal-credor.md §6](portal-credor.md)).

### Eventos, métricas e auditoria
- **Log de acesso:** `SENSITIVE_DATA_VIEWED` com `origin=creditor_portal` ao abrir a ficha com nome.
- **Evento:** `creditor_portal.title_viewed`, sem id do devedor (ou só a métrica, para não inflar o log de negócio).
- **Métricas:** `creditor_portal.reads{operation=title_search|title_detail}` e as recusas pelo limitador.
- **Snapshot** dos contratos novos em `src/test/resources/contracts/creditor-portal/`.

### O que reaproveita
- O `CreditorPaymentService` (busca e informe).
- `statementMovements` e `debt :: references`.
- `CreditorReadLimiter`, `CreditorPortalReadTimeout` e `creditorAccessGuard`.
- O que é novo: portas `debt :: creditor` (títulos e situação), `collection :: creditor` ampliada (linha do tempo do caso; não há caso de uso de linha do tempo em `port/in` hoje) e `negotiation :: creditor` (acordos; hoje o pagamento lê `negotiation :: allocation`).
- ArchUnit e restrições `check` de `actor_type` no negotiation: só leitura, então nenhuma gravação do credor.

### Riscos
- **Enumeração por documento:** a busca é a superfície mais sensível. Exige a avaliação preventiva do `engenheiro-seguranca`.
- **Desempenho da linha do tempo:** consolidar por dia no servidor, com tempo limite.
- Divergência dos números com o sistema do credor (já mapeada no §12).

### Tamanho e recorte
- **G** (três portas novas, busca, ficha, linha do tempo e snapshots).
- **Menor incremento (M):** busca por número/contrato + ficha com situação, acordo, pagamentos e "Informar pagamento" pré-preenchido.
- Depois: a busca por documento e a linha do tempo de contatos.

---

## 4. Portal 3: instruções à assessoria

> **Portal 3, corte mínimo, implementado (07/12/2026)** ([ADR 0018](../arquitetura/adr/0018-instrucoes-do-credor-e-acao-imediata-no-portal.md),
> decisões 1934–1949, [creditorrequest.md §10](../tecnico/desenho/creditorrequest.md), [portal-credor.md §3l](../tecnico/desenho/portal-credor.md)):
> temas Suspender cobrança (na hora no título ou no devedor, com o código do autenticador e tetos diários; carteira ou
> todo o credor como pedido), Retomar cobrança, Informação (fecha com "Ciente"), Situação do devedor (só Compliance,
> 1 dia útil) e Outro (triagem); "Meus pedidos" no portal com conversa; central "Pedidos dos credores" na assessoria
> com pendências por tema; marca própria do credor no caso (1934) e retomada pela assessoria com motivo avisada ao
> credor (1935). SEG-20261205-68 corrigido, aguardando validação. Fora do corte: cadastro e carga, jurídico,
> baixa/devolução e negociar condição (fase seguinte).

### O que já existe
- A central "Pedidos" e a fila "Pedidos dos credores" estão aprovadas e sem implementação ([portal-credor.md §5](portal-credor.md)): "Mensagens por pedido, sem chat livre: cada conversa tem contexto, prazo e responsável… Na assessoria, nova fila 'Pedidos dos credores' em Pendências".
- Os fluxos que executam cada tema já existem:
  - `DebtTitleUseCases.suspend/reactivate/cancel(reasonCode)/returnToCreditor`;
  - restrição de contato `RestrictionType.CREDITOR_REQUEST` no compliance, que bloqueia a cobrança mas nunca a mensagem transacional (`ContactRules`);
  - `CreditorPaymentUseCases`;
  - contatos do devedor (o credor já adiciona pela API pública, `POST /debtors/{id}/contacts`);
  - autorização do credor no jurídico;
  - status da carteira (`PortfolioUseCases.changeStatus`).
- Pendências: o modelo serve para **avisar** (contagem + link), mas não guarda o pedido. O destino precisa de uma tela própria ("Pedidos dos credores": lista + ficha com mensagens).
- A caixa de entrada de conversas não serve: o modelo é do devedor e tem o `check` de remetente.

### Classificação dos temas pelo efeito (D15)
| Efeito | Regra | Exemplo |
| --- | --- | --- |
| **Informação** | Registra, aparece na ficha do título/caso e uma pessoa marca "Ciente". Nada muda sozinho | "O devedor me ligou e promete pagar dia 10"; "o devedor está em recuperação judicial" |
| **Ação imediata que protege o devedor** | Vale na hora, auditada (regra central e decisão do responsável 8) | Suspender a cobrança de título ou caso |
| **Pedido operacional** | Uma pessoa executa um fluxo existente, com as regras e permissões dele | Retomar, baixa, devolução, dado cadastral, juntada, layout novo |
| **Mudança de regra de negócio** | Sempre pedido para quem tem a permissão de gestão. Nunca aplicada pelo sistema. Se a regra mudar, a instrução fica ligada à versão nova (política, contrato, carteira) | Condição de negociação para a carteira, régua, comissão, suspender a carteira inteira |

### Roteamento: tema × localização → quem recebe (D16)
| Tema | Título / caso | Carteira / credor | Efeito | Recebe na assessoria (permissão no escopo do credor) |
| --- | --- | --- | --- | --- |
| Suspender cobrança | **Na hora** (`suspend` com motivo "a pedido do credor (portal)"), com aviso se houver acordo em vigor ("as parcelas continuam devidas") | **Pedido** (D17) | Imediata / regra | Título/caso: informação ao responsável do caso. Carteira: Gestor (`PORTFOLIO_MANAGE`) |
| Retomar cobrança | Pedido | Pedido | Operacional (aumenta a pressão) | Supervisor/Gestor (`TITLE_*` / `PORTFOLIO_MANAGE`) |
| Negociar condição | Pedido sem efeito: "sugestão do credor" visível na estação para o responsável. **Nunca** vira proposta fora da política | Pedido de mudança de política | Regra | Supervisor (`NEGOTIATION_APPROVE`) / Gestor (`POLICY_MANAGE`) |
| Dado cadastral (contato, endereço, nome, CNPJ) | Pedido: a pessoa aplica pelo cadastro com origem "credor" | Dado da carteira: pedido (contrato e comissão nunca mudam por aqui; dados bancários com 2ª pessoa, fase 3) | Operacional | Analista de carteiras/Gestor (`DEBTOR_*`, `PORTFOLIO_MANAGE`) |
| Situação do devedor (falecimento, recuperação judicial, superendividamento, vulnerabilidade) | Informação, que oferece também a suspensão imediata | — | Informação + imediata | Compliance (`VULNERABILITY_REGISTER`, restrição `DECEASED`); recuperação judicial: Jurídico |
| Pagamento | Leva ao "Informar pagamento" estruturado; o texto livre é só informação | Informação | — | Financeiro (`PAYMENT_REVIEW`) |
| Baixa / devolução | Pedido com impacto mostrado e confirmação digitando o contrato ([portal-credor.md §5](portal-credor.md)) | Pedido | Operacional (valor) | Gestor/Analista (`TITLE_*`) |
| Jurídico (ajuizar, não ajuizar, custas) | Pedido / informação. A autorização formal segue a fase 3 | Pedido | Operacional | Jurídico (`LEGAL_MANAGE`) |
| Outro | Triagem | Triagem | — | Permissão nova `CREDITOR_REQUEST_MANAGE` (Gestor, Supervisor, Admin): triagem, reclassificação e redistribuição |

### Histórias e critérios de aceite

**H-P3.1.** Como pessoa do credor com `CREDITOR_REQUEST_SEND`, quero enviar uma instrução sobre um título, um caso, uma carteira ou o credor todo, escolhendo o tema, para que chegue a quem resolve.
1. Partindo da ficha do título ou do caso (Portal 2), a localização já vem preenchida. Sem ficha, escolhe carteira ou "Todo o credor".
2. Temas numa lista fechada com explicação curta do efeito: "vale na hora", "a assessoria analisa", "fica registrado".
3. Texto de até 4.000 caracteres e até 5 documentos pela quarentena.
4. Aviso de pedido duplicado (mesmo tema e local em aberto) com link para o existente.
5. Protocolo, situação ("Recebido", "Em análise", "Concluído", "Recusado com motivo") e "A assessoria responde até…" (premissa: 2 dias úteis; temas de conformidade em 1 dia útil).
6. A ação imediata (suspender título ou caso) pede confirmação. O efeito aparece na hora no título e o pedido nasce "Concluído", com a informação ao responsável.

**H-P3.2.** Como pessoa da assessoria com a permissão do tema, quero ver em Pendências e na fila "Pedidos dos credores" as instruções que me cabem e responder, executar ou recusar com motivo.
1. Fonte de pendências por tema; o item único abre a ficha.
2. A ficha tem atalho para o fluxo existente já preenchido (cancelar título com o motivo sugerido; "Informar pagamento"; cadastro), em nova aba com `app-config-link` só para quem tem a permissão de destino.
3. Concluir exige a ação feita ou uma resposta. Recusar exige motivo que o credor vê.
4. Instrução de mudança de regra: concluir pede a referência da mudança feita (versão da política, contrato, status da carteira) ou "não aplicada", com motivo.
5. Escopo por credor no servidor. Quem não vê o credor não vê o pedido.

**H-P3.3.** Como credor, quero ver meus pedidos nas abas "Aguardando você", "Enviados por você" e "Concluídos", com as mensagens; entram em "Meus pedidos recentes" no Início e no "Aguardando você" quando a assessoria pergunta.

### Perfis e permissões
- **Credor:** `CREDITOR_REQUEST_SEND` (Gestão, Financeiro, Jurídico; Compliance e Consulta só leem) e `CREDITOR_TITLE_SUSPEND` (suspensão imediata; recomendado só Gestão, sub-item da D17).
- **Assessoria:** as permissões existentes por tema mais `CREDITOR_REQUEST_MANAGE`, que é nova.

### Conformidade
- **LGPD:** texto livre do credor (controlador) com possível dado pessoal; minimização em logs e eventos; categoria de retenção "pedidos" ([portal-credor.md §6](portal-credor.md)). Falecimento e saúde: o tema "Situação do devedor" vai **só** para o Compliance e nunca é mostrado a outros perfis nem volta ao credor (LGPD art. 11).
- **CDC:**
  - a suspensão vale na hora e protege o devedor;
  - a retomada é pedido, porque aumenta a pressão;
  - "negociar condição" nunca dá alavanca de pressão nem de concessão fora da política;
  - a restrição `CREDITOR_REQUEST` não impede a resposta exigida ao consumidor (já em `ContactRules`).
- **Revisão humana:** toda instrução de regra passa por uma pessoa e fica ligada à mudança efetiva (explicável e auditável).

### Eventos, métricas e auditoria
- **Prefixo `creditor_request.*`**, já previsto em [portal-credor.md §6](portal-credor.md):
  - `creditor_request.opened` (tema, localização, efeito);
  - `.answered`, `.completed`, `.declined`, `.triaged`;
  - `.immediate_action_applied`.
- **Métricas:**
  - `creditor_portal.requests{theme,effect,outcome}`;
  - tempo de resposta da assessoria por tema;
  - % de pedidos vencidos.
- **Auditoria:** o pedido e cada mensagem; a ação no título fica com a auditoria de sempre do debt, com a origem `CREDITOR_PORTAL`.
- **"Minha atividade":** catálogo novo.

### O que reaproveita
- A base de pedidos e mensagens da fase C (D2).
- `PendingWorkSource`.
- Os casos de uso donos (debt, compliance, payment, legal, organization).
- O padrão de distribuição das contestações (manual ou "ao menos carregado"), que pode vir depois.

### Riscos
- **Pedidos demais:** tipos fechados, aviso de duplicado, prazos e fila.
- **Instrução usada como "ordem"** para conceder fora da política: tratada como sugestão.
- **Conta do credor comprometida suspendendo em massa:** a carteira inteira é pedido, e há MFA e auditoria.

### Tamanho e recorte
- **M** depois da fase C (a base já pronta). **G** sem ela.
- **Menor incremento:** temas "Suspender" (imediato no título/caso), "Retomar", "Informação" e "Outro", com a fila e as pendências. Depois: cadastro, jurídico e baixa/devolução com atalhos.

---

## 5. Backlog, dependências e ordem sugerida

| # | Item | Valor | Risco | Esforço | Depende de |
| --- | --- | --- | --- | --- | --- |
| 1 | Fase C: H-C1 (recebimento a confirmar) | Alto: fecha o ciclo da devolução | Baixo | P-M | — |
| 2 | Fase C: mensagens + base genérica de pedidos + fila "Pedidos dos credores" | Alto: base do Portal 3 | Médio (texto livre) | M | `arquiteto` (dono da base, D2) |
| 3 | Portal 2: busca por número + ficha + pagamento pré-preenchido | Alto: menos e-mail, pagamento direto mais rápido | Médio | M | — |
| 4 | Portal 2: busca por documento + linha do tempo de contatos | Médio | **Alto** (enumeração) | M | 3, `engenheiro-seguranca` |
| 5 | Portal 3: corte mínimo | Alto | Médio | M | 2, 3 (localização pela ficha) |
| 6 | Portal 3: demais temas com atalhos | Médio | Médio | M | 5 |
| 7 | Portal 1: envio + erros, com a conferência pela assessoria | Alto | **Alto** (carteira, vazamento entre credores) | M | `arquiteto` (ator na `import_review`), `engenheiro-seguranca` |
| 8 | Portal 1: credor faz totais e alertas | Médio | Médio | M-G | 7, `revisor-ux` (assistente na área `/credor`) |
| 9 | Portal 1: PDF | Baixo-médio | Médio (custo de IA) | P-M | 7 |

**Ordem sugerida (D19):** 1 → 2 → 3 → 5 → 7 → 4 → 6 → 8 → 9.
- Diverge da ordem do pedido (Portal 1 antes de 2 e 3) porque o Portal 3 usa a ficha do título como localização, a fase C entrega a base do Portal 3, e o Portal 1 é o de maior risco e esforço, sem ninguém dependendo dele.
- Essas entregas não estão na ordem priorizada da [revisão de produto](revisao-produto-2026-11/README.md): o I11 (acesso ao demonstrativo) já foi entregue, e estas são continuação da fase 2 e da fase 3 de [portal-credor.md §8](portal-credor.md).

## 6. Conflitos com regras e decisões vigentes

| Regra/decisão | Conflito | Encaminhamento |
| --- | --- | --- |
| 1861: "Encerrar a espera é sempre uma pessoa" | Encerrar automaticamente com o aviso do credor | D1 mantém a 1861 (declaração + confirmação) |
| 1863: credor sem ação na fase B | A fase C cria a ação | Previsto pela própria 1863 |
| 1423: o portal só mostra contestações com pedido | O Portal 2 mostra a existência da contestação no título; a fase C só conversa nas visíveis | D14: existência e situação sim, detalhe não |
| [negociação e alçadas §9.4](portal-credor.md) "fora da política ninguém concede" e decisão do responsável 4 (exceção na fase 3) | Tema "Negociar condição" | D18: sugestão ou pedido de mudança de política, nunca exceção |
| Decisão do responsável 5 (a API pública cancela e devolve direto) | A API pública também importa direto, e no portal a carga vira pedido | Aceitar a diferença como na decisão 5 (D6) |
| Decisão do responsável 8 (suspender na hora) | Suspender a carteira inteira na hora | D17: carteira/credor por pedido |
| Desenho §4: `check` de `actor_type` em negotiation/communication/incentive | O credor gravaria nessas tabelas | Mensagens e pedidos em tabela própria; o Portal 2 só lê |
| `import_review`: `check` de segregação por pessoas internas | O credor como quem envia ou pede | Migration na faixa do ingestion (`arquiteto`) |

## 7. Itens que dependem de aprovação

**Nenhuma das quatro entregas exige serviço AWS, provedor ou custo novo.** Os pontos externos já estão em issues:

- **#33 (antivírus):** passa a cobrir também os anexos das mensagens e instruções e os arquivos de carga do credor. Basta ampliar o texto da issue, sem descrever vulnerabilidade aberta (a regra da 1383 manda os achados para `seguranca-riscos.md`).
- **#9 (SES) / SMTP atual:** os avisos por e-mail ao credor de pedido respondido continuam fora destes cortes (fase 2 das notificações). Alternativa sem custo: o "Aguardando você" e o contador do menu.
- **IA do PDF pelo portal (H-P1.4):** o Bedrock já está aprovado, mas o credor passa a disparar chamadas com custo. Recomendo um teto por credor e por dia e o acompanhamento na margem. Se o responsável quiser custo zero aqui, o PDF do portal só é aceito com mapa salvo do credor.
- **Jurídico, sem custo de plataforma:** contrato de operador com o credor; prazos de retenção das mensagens, pedidos e conferências abandonadas; revisão do texto do aviso "a assessoria responde até".

---

## Decisões para o responsável

São recomendações, com números provisórios. Viram decisões autônomas numeradas só quando a entrega correspondente for implementada; até lá, **D1, D6, D10, D16 e D17 continuam pendentes do responsável** (D1 já aplicada na fase C1, decisão 1877, para revisão).

1. **D1: aviso de recebimento do produto pelo credor.**
   - **Recomendação:** vira declaração do credor mais a pendência "Recebimentos informados a confirmar"; o analista confirma com um clique (data do credor preenchida) pelo `closeReturn`. "Não recebi" só depois do prazo vencido e também a confirmar.
   - **Alternativa A:** "Recebi" encerra a espera automaticamente. É mais rápido, mas revê a 1861 e tira a revisão humana do indicador de devolução.
   - **Alternativa B:** só mensagem livre, sem ação estruturada. Não fecha o ciclo e mantém o trabalho manual.
2. **D2: onde ficam pedidos e mensagens.**
   - **Recomendação:** uma base genérica (pedido com contexto título/caso/carteira/credor/contestação, tema, prazos nos dois sentidos, mensagens, documentos pela quarentena) já na fase C. A declaração de recebimento fica no collection, dono da `ProductReturn`. Qual módulo é dono da base (novo `creditorrequest` ou tabelas do `creditorportal` na V2600+) fica com o `arquiteto`.
   - **Alternativa:** mensagens só da contestação no collection. É mais rápido na fase C, mas duplica no Portal 3.
3. **D3: permissão do credor na fase C.**
   - **Recomendação:** reaproveitar `CREDITOR_DISPUTE_RESPOND` (Gestão e Jurídico).
   - **Alternativa:** permissão nova incluindo o Financeiro. Exige mexer no `CreditorRole` e nos convites.
4. **D4: mensagens da contestação.**
   - **Recomendação:** só nas contestações visíveis (1423) e abertas. A assessoria responde por mensagem (sem prazo ao credor) ou por pedido formal (com prazo). Prazo da assessoria de 2 dias úteis, só lembrete (premissa).
   - **Alternativa:** mensagem em qualquer contestação do credor. Quebra a 1423 e expõe contestações sem pedido.
5. **D5: documento enviado na mensagem.**
   - **Recomendação:** é pedido de juntada; vira evidência só quando o analista aceita.
   - **Alternativa:** vira evidência ao sair da quarentena. Mais rápido, mas mistura documento de contexto com evidência.
6. **D6: efetivação da carga enviada pelo credor.**
   - **Recomendação:** sempre pela assessoria (estado `AWAITING_AGENCY`, efetivar ou devolver com motivo), aceitando a diferença com a API pública (decisão do responsável 5).
   - **Alternativa A:** direta, como a API. Contraria a regra central, porque a carga cria cobrança e zera saldo.
   - **Alternativa B:** direta abaixo de um limite. Exige um limite novo para calibrar e ainda escapa da revisão.
7. **D7: quem faz a conferência.**
   - **Recomendação no corte final:** o credor faz formato, linhas, totais e alertas; a assessoria vê e decide.
   - **Primeiro corte:** o credor envia e vê os erros de linha; a assessoria faz o resto como hoje (custo M em vez de G).
   - **Alternativa:** o credor só envia, sem prévia. Perde o ganho de corrigir na origem.
8. **D8: mapas no portal.**
   - **Recomendação:** só layouts ativos (padrão mais os do credor/carteira); sem criar nem editar (layout novo é instrução). PDF numa etapa posterior, pelo caminho da API, com validação da assessoria e teto diário.
   - **Alternativa:** o credor edita o próprio layout. Erro de mapeamento vira carga errada, e o mapa é configuração da assessoria.
9. **D9: liberação e permissão da importação.**
   - **Recomendação:** liberação por credor (opção na configuração do portal, com `CREDITOR_PORTAL_MANAGE`), permissão `CREDITOR_IMPORT_SUBMIT` só para Gestão de recuperação, nova verificação do MFA no "Enviar para a assessoria" e no máximo 3 conferências abertas por credor (premissa).
   - **Alternativa:** valer para todo credor com portal e para o Financeiro. Mais alcance, mais risco.
10. **D10: vazamento entre credores na carga e na busca.**
    - **Recomendação firme:** esconder do credor tudo que revela devedor existente por outro credor (recibo de contatos, devedor novo × existente; na busca por documento, a mesma resposta vazia).
    - **Alternativa:** mostrar como na assessoria. É vazamento de dado de outro credor, então não recomendo.
11. **D11: contatos realizados no Portal 2.**
    - **Recomendação:** manter o §4 aprovado ("Devedor atendido pela assessoria", no máximo uma linha por dia, sem canal nem conteúdo) mais "Último contato em".
    - **Alternativa A:** contagem por canal e por mês. Dá visibilidade do esforço, mas incentiva a pressão e revê o aprovado.
    - **Alternativa B:** nada de contato. Menos transparência.
12. **D12: dado do devedor na consulta.**
    - **Recomendação:** decisão do responsável 9 (lista com referência e documento mascarado; nome só na ficha, com log); busca por documento no corpo, exata, só entre devedores com título do credor; todos com `CREDITOR_PORTAL_OVERVIEW` veem o nome na ficha.
    - **Alternativa:** permissão própria para o nome (por exemplo, sem o Compliance e a Consulta). Mais minimização, mais configuração.
13. **D13: situação do título.**
    - **Recomendação:** a lista fechada da H-P2.2, com "Cobrança suspensa por conformidade" sem motivo para vulnerabilidade, restrição, superendividamento e falecimento.
    - **Alternativa:** mostrar o motivo da suspensão interna. Pode expor dado de saúde (LGPD art. 11).
14. **D14: contestação na ficha do título.**
    - **Recomendação:** existência e situação sempre; detalhe só com pedido ao credor (1423).
    - **Alternativa:** detalhe sempre. Revê a 1423 e o credor veria contestações em que ninguém pediu a posição dele.
15. **D15: classificação das instruções.**
    - **Recomendação:** quatro efeitos (informação, imediata que protege, pedido operacional, mudança de regra), com a regra de revisão de cada um.
    - **Alternativa:** tudo como pedido. Mais simples, mas atrasa a suspensão que protege o devedor e contraria a decisão do responsável 8.
16. **D16: destino das instruções na assessoria.**
    - **Recomendação:** fila nova "Pedidos dos credores" mais fontes de pendência por tema/permissão no escopo do credor; `CREDITOR_REQUEST_MANAGE` nova para a triagem do "Outro"; sem distribuição automática no primeiro corte.
    - **Alternativa A:** caixa de entrada de conversas. O modelo é do devedor e tem o `check` de remetente.
    - **Alternativa B:** só pendências, sem tela. Pendência é só contagem e link, então não guarda o pedido.
17. **D17: suspensão pelo credor.**
    - **Recomendação:** título e caso na hora (decisão do responsável 8), com `CREDITOR_TITLE_SUSPEND` só para Gestão de recuperação e confirmação; carteira inteira ou credor todo como pedido ao Gestor.
    - **Alternativa:** carteira na hora com MFA. Protege o devedor, mas um erro ou uma conta comprometida para tudo de uma vez e mexe no ciclo da carteira e no contrato.
18. **D18: tema "Negociar condição".**
    - **Recomendação:** sugestão visível ao responsável (caso) ou pedido de mudança de política ao Gestor (carteira), nunca exceção à política; a exceção continua na fase 3 (decisão do responsável 4).
    - **Alternativa:** antecipar a exceção por proposta com a 2ª pessoa do credor. Revê a decisão 4 e o "fora da política ninguém concede".
19. **D19: ordem de execução.**
    - **Recomendação:** fase C → Portal 2 (corte mínimo) → Portal 3 (corte mínimo) → Portal 1 (corte mínimo) → os demais (§5).
    - **Alternativa:** a ordem do pedido (C, 1, 2, 3). O Portal 3 perde a localização pela ficha do título, e o item de maior risco entra antes de a base estar madura.

**Antes de implementar:** `arquiteto` (D2, porta `ingestion :: creditor`, ator credor na `import_review`, novas portas `debt`/`negotiation :: creditor`); `engenheiro-seguranca` em modo preventivo (busca por documento, upload de carga, anexos das mensagens e instruções); `revisor-ux` (assistente de importação na área `/credor`, ficha do título, central de pedidos).

---

## Pareceres antes de implementar (05/12/2026)

**Arquitetura** (recorte adotado):

- **Fase C1:** só a H-C1, no collection. A declaração do credor fica em tabela própria
  (`collection.dispute_return_report`), com histórico e a ligação "declarado pelo credor, confirmado por <pessoa>". A
  assessoria confirma ou recusa com motivo. Documentos ficam para depois.
- **Fase C2:** pedidos e mensagens em um módulo novo, `creditorrequest`, no alto do grafo, logo abaixo do
  `creditorportal`, com a faixa de migrations V2800–V2899. Antes do código, entra uma ADR (0016). O módulo novo tem
  quarentena própria, e a juntada de documento à contestação passa por uma chamada ao collection. A ação imediata
  (suspender título) é executada pelo módulo dono numa transação orquestrada pelo `creditorportal`, nunca por evento.
  As mensagens não nascem no collection.
- **Portal 3:** depende da porta `debt :: creditor` do Portal 2 (localização pela ficha e suspensão imediata).

**Segurança** (avaliação preventiva; registros em [seguranca-riscos.md](../tecnico/seguranca-riscos.md)):

| Registro | Severidade | Antes de qual entrega | Requisito |
| --- | --- | --- | --- |
| SEG-20261205-65 | Alta (desenho) | Portal 1 | porta `ingestion :: creditor` com DTOs próprios; nada das visões de lote da assessoria (contadores de devedores, recibo de contatos) chega ao credor |
| SEG-20261205-64 | Média (desenho) | Portal 1 | a pessoa do credor em colunas próprias da conferência; acima do limite, continuam duas pessoas da assessoria |
| SEG-20261205-66 | Média (suspeita) | decisão do responsável | carga de um credor não sobrescreve nome e nascimento de devedor que tem título em outro credor sem confirmação |
| SEG-20261205-67 | Baixa | Portal 2 | busca de título por POST, com o termo no corpo — **corrigido no Portal 2 e validado (07/12/2026)** |
| SEG-20261205-68 | Média (desenho) | Portal 3 | suspensão pelo credor com nova verificação do MFA, teto diário no banco e motivo codificado — implementado no Portal 3 (ADR 0018), aguardando validação |
| SEG-20261205-69 | Média (desenho) | Portal 2 | teto diário de fichas com nome; recomendado permissão própria para ver o nome — **corrigido no Portal 2 (07/12/2026): permissão própria e cota diária no banco, validado (07/12/2026)** |

Requisitos para todas as entregas:

- teto do multipart por rota;
- tetos diários contados no banco, não em memória;
- texto livre cifrado e fora de log, evento e métrica;
- toda ação nova do credor no catálogo da "Minha atividade" e com snapshot do contrato.

## 8. Ficha "Devedor" (08/12/2026)

Pedido do responsável: dar ao credor uma análise por devedor. Implementada em 08/12/2026
([ADR 0020](../arquitetura/adr/0020-analise-por-devedor-no-portal-do-credor.md); desenho em
[portal-credor.md §3m](../tecnico/desenho/portal-credor.md); decisões de implementação 2003–2020 em
[decisoes-autonomas.md](decisoes-autonomas.md); riscos SEG-20261208-11 a -20 em
[seguranca-riscos.md](../tecnico/seguranca-riscos.md)).

**Decidido pelo responsável em 08/12/2026** (todas as recomendações do analista e da avaliação de segurança aprovadas):

1. **Verificações de cadastro por devedor ficam fora** (mantém as decisões 1762/1773: no portal, só o agregado). A
   ficha não consulta a qualificação nem a base do CNPJ.
2. **Atendimentos**: só "Devedor atendido pela assessoria", no máximo um por dia, sem canal, hora, tentativas nem quem
   atendeu (D11).
3. **Permissão própria** `CREDITOR_DEBTOR_ANALYSIS_VIEW` para Gestão de recuperação, Financeiro, Jurídico e Compliance;
   Consulta não. O nome continua só com a permissão do nome (Compliance vê a ficha sem nome). Sem a permissão, o atalho
   e a rota ficam ocultos.
4. **Rastreio e limites**: cada abertura registrada (log de acesso e "Minha atividade" do time); limite diário por
   pessoa (50) e por credor (300), contado no banco; no limite, 429 com o horário de volta; limitador por minuto como
   na ficha do título.
5. **Jurídico**: só as fases (encaminhado, medida extrajudicial, ação proposta, encerrado), sem número do processo,
   escritório nem custas.
6. **Pedidos de outras pessoas** do mesmo credor aparecem, exceto o tema "Situação do devedor" (regra da decisão 1938).
7. **Período padrão de 12 meses**, com "Tudo" e datas; com todos os títulos devolvidos, só os fatos até a devolução.
8. **Superendividamento** continua "Cobrança suspensa por conformidade", sem o motivo
   ([portal-credor.md §6](portal-credor.md) corrigido).
9. **Fazer agora**, antes do Portal 1; busca por documento fica para uma fase seguinte.
10. **Sem exportação** (nenhum CSV, PDF ou impressão gerada).

**Pendências registradas** (não implementadas; cada uma volta ao responsável antes de entrar):

- **Verificações de cadastro por devedor, opção (b)**: fase posterior, só para PJ que não seja MEI, com a situação
  cadastral atual e recuperação judicial/falência, sem nota, com piso temporal, LIA/RIPD e aval jurídico
  (SEG-20261208-14).
- **Busca de devedor por documento** no portal do credor (decisão 9).
- **Histórico de situação do título** no `debt`, para a ficha mostrar suspensões que já terminaram (hoje só o estado
  gravado, decisão 2005).
- **Migrar para o `app-timeline`** as linhas do tempo do processo jurídico (`matter-detail`), da ficha do caso
  (`case-sheet-panel`) e do acordo (`agreement-detail`) (decisão 2018).
- **"Situação do devedor" para o Compliance do credor**: hoje só quem enviou vê (decisão 2011).
- **Papéis LGPD** do credor sobre a ficha e terceiros, com o jurídico (SEG-20261208-18).
