# ADR-0019 — Operação da plataforma sobre a base do CNPJ: pedido em tabela própria aplicado pelo executor do job, com guarda da plataforma e nova verificação do MFA

**Situação.** Aceita (08/12/2026). Fatia F2.3a da qualificação do devedor PJ; decisões do responsável de 08/12/2026
(1966: ordem da F2.3; mês descartado de vez, com rastro; tentar de novo na próxima janela; limites duros + MFA) e
decisões 1967–1975; riscos SEG-20261207-10 a -14, -20 e -21. Amplia a
[ADR 0014](0014-base-aberta-do-cnpj-em-tabela-global-de-referencia.md) (itens 3 e 6: tabela global nova e ações da
plataforma sobre o job mensal).

**Contexto.** A F2.1 trouxe a base aberta do CNPJ, recarregada todo mês por um job que só o papel
`app_reference_loader` escreve; o `app_runtime` só lê a visão e `snapshot` (R-16). A operação precisava de três ações
da equipe da plataforma: **liberar** um mês recusado pela plausibilidade, **voltar ao mês anterior** quando o ativo está
errado e **tentar de novo** um mês que falhou. As três mudam o dado que decide a cobrança de todas as assessorias, e a
única nova verificação do MFA existente era a do credor (`CreditorStepUpService`).

**Decisão.**

1. **Pedido em tabela própria, aplicado pelo executor do job** (`companyregistry.operation_request`, V2701): a
   requisição HTTP (`app_runtime`, só `select`/`insert`) grava o pedido com a versão do mês que a pessoa viu
   (`expected_updated_at`), quem pediu, o instante do MFA e a validade (24 h); um pendente por vez (índice único
   parcial). O executor (`RegistryRefreshService#applyPending`, com a credencial do loader, que só muda `status`,
   `result_code` e `applied_at`) aplica sob `SESSION_LOCK` + `BASE_LOCK`, com a linha do pedido travada, e refaz todas
   as conferências: versão (`STALE`), validade (`EXPIRED`), só o mês mais recente (`NOT_LATEST`), mês em andamento
   (`IN_PROGRESS`), anterior inteiro (`NO_PREVIOUS`), tabela do anterior não reaproveitada (`TABLE_REUSED`) e limites
   duros da liberação (`LIMIT_EXCEEDED`). Nenhum thread HTTP toca o loader nem escreve em `snapshot`.
2. **Conferência de pedido a cada minuto, carga pesada só na janela**: o job ganha `pollRequests` (1 min) e dois modos
   — `LIGHT` fora da janela (só aplica o pedido, sem consultar a Receita, baixar nem carregar) e `FULL` na janela da noite (decisão 1831). Tentar de
   novo grava o pedido e a carga acontece na próxima janela.
3. **Mês descartado é terminal** (`DISCARDED`, `discarded_at`): a unicidade do mês vale só para os não descartados; o
   mesmo mês republicado pela Receita (manifesto diferente) entra como **carga nova**, com id novo; o mesmo manifesto
   nunca é recarregado. A visão expõe `load_id` e a porta `CompanyRegistryLookup` ganha `discardedLoads()`; o `debt`
   guarda a carga em cada verificação automática e alerta (`source_load_id`, V0332) e ignora o que veio de carga
   descartada pela lista viva (`RegistryScope`), sem marcar linhas por assessoria.
4. **Ator da plataforma por porta de `shared.security`**: `PlatformActorGuard` (o usuário é do tenant da plataforma;
   implementado no `organization`) e `StaffStepUp` (TOTP do usuário da equipe, código de uso único, bloqueio com
   sessões revogadas e e-mail; implementado no `identity`), com finalidades em `StepUpPurpose` por audiência
   (`CREDITOR`/`STAFF`). Permissões `PLATFORM_COMPANY_REGISTRY_VIEW` e `_MANAGE` em `PLATFORM_ONLY`.
5. **Rastro**: `AuditEntry` `company_registry.operation_requested` no tenant da plataforma com a justificativa
   (20–500 caracteres, só na auditoria); evento `CompanyRegistryOperationRequested` (`shared.events.companyregistry`,
   só ids, ação e mês) → e-mail aos outros administradores com `_MANAGE` (`identity`); métricas e logs só com ação,
   resultado, mês e ids.

**Alternativas.**
- Ação síncrona na requisição com a credencial do loader: punha a credencial no thread HTTP e concorria com a carga
  (SEG-20261207-13).
- Dar `update` em `snapshot` ao `app_runtime`: anula o R-16.
- Marcar as automáticas do mês descartado em cada assessoria (`discarded_at` no `debt`): exige varrer todos os tenants a
  cada descarte, com RLS; a lista de cargas descartadas é curta e global, lida a cada consulta.
- Segunda pessoa da plataforma para liberar: o responsável escolheu limites duros + MFA (decisão 1969).

**Consequências.**
- Pedido demora até 1 min para ser aplicado; a tela mostra o pendente e o resultado.
- O alerta aberto por carga descartada some na varredura diária seguinte (mesmo prazo da decisão 1837).
- Nova ação da plataforma sobre módulo global segue este molde: pedido em tabela do dono, executor com as travas,
  guarda da plataforma, `StaffStepUp`, auditoria e aviso.
- `ArchitectureTest`: `StaffStepUp` só é implementado no `identity` e `PlatformActorGuard` só no `organization`.
