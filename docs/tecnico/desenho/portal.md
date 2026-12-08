# Desenho — módulo `portal` (autonegociação do devedor, F19)

Escopo: F19 — o devedor consulta as condições autorizadas e formaliza o acordo com segurança. Schema `portal`, migrations V1300–V1399 (`V1300` no negotiation, `V1301` tabelas do portal, `V1302` no compliance — cada uma na pasta do schema dono). Dependências: `shared`, `negotiation`, `payment`, `communication`, `debt`, `organization` (interfaces `usecases`). Visão de negócio: [negocio/portal-autonegociacao.md](../../negocio/portal-autonegociacao.md).

## 1. Componentes

| Componente | Onde | Papel |
| --- | --- | --- |
| `PortalConfiguration` (+ carteiras) | `domain.model` | portal de um credor: endereço (`slug`), marca (nome, cores, logotipo), carteiras habilitadas, canais do código, desafio de conhecimento, validade do link, aviso de privacidade versionado pelo conteúdo |
| `AccessLink`, `AccessChallenge`, `PortalSession`, `ServiceRequest` | `domain.model` | link de uso único (SHA-256 do token), desafio (OTP ou etapa após o link; fictício para documento inexistente), sessão curta e revogável com as etapas do funil, pedido de atendimento (observação criptografada) |
| `ThrottlePolicy`, `AccessSecrets` (`domain.service`); `BrandingRules` e `LogoImage` (`shared.branding`, decisão 1700, também usadas pelo portal do credor); `DebtorPortalBrandProvider` implementa `identity :: spi` `DebtorPortalBrands` (decisão 1703) | `domain.service` / `shared.branding` | bloqueio progressivo puro; contraste WCAG, slug e tipo de imagem pelo conteúdo; segredos (`SecureRandom`) e comparação em tempo constante |
| `PortalAccessService` | `application.service` | acesso público: marca, pedido de código, verificação, resgate do link |
| `PortalSessionService`, `PortalSelfServiceService` | idem | sessão (renovação, saída, aviso de privacidade) e autoatendimento (dívidas, ofertas, aceite, Pix, termo, atendimento) |
| `PortalConfigurationService`, `PortalOperationsService` | idem | gestão (`PORTAL_MANAGE`) e operação (link pelo operador, pedidos) |
| `ServiceRequestDispatchJob`, `PortalMaintenance`, `PortalEventListeners`, `PortalJobs` | idem | encaminhamento à fila humana; pagamento confirmado, anonimização e expiração de sessões |
| `PortalJwtTokenIssuer`, `PortalTokenResolver` | `infrastructure.security` | token `typ=portal` com audiência própria; ator `DEBTOR` com a sessão validada no servidor |
| `Jdbc*` | `infrastructure.persistence` | rota pública global, bloqueio (`FOR UPDATE`), acordos do portal, funil |
| `PortalAccessController`, `PortalSelfServiceController`, `PortalAdminController`, `PortalRateLimiter` | `web` | `/api/portal/v1/sites/{slug}/…` (público), `/api/portal/v1/me/…` (devedor), `/api/v1/portal/…` (interno) |

## 2. Acesso seguro (ator `DEBTOR`)

```
Devedor ─► /portal/{slug}               (marca pública, aviso de privacidade)
  ├─ CPF/CNPJ + canal ─► POST access/code ─► desafio (real ou fictício) ─► communication envia o código (porteiro)
  │                        └─ resposta idêntica, tempo mínimo de 400 ms
  ├─ código (+ conhecimento) ─► POST access/challenges/{id}/verify ─► sessão + token do portal
  └─ link #token ─► POST access/link ─► sessão (ou etapa de conhecimento) — token consumido
```

* **Fatores**: posse (código de 6 dígitos no contato cadastrado do devedor, ou link de uso único com ~256 bits) + conhecimento opcional por credor (data de nascimento ou 4 últimos caracteres de um contrato/título em aberto no portal ou de acordo em vigor). Empresa (CNPJ) nunca recebe o desafio de data de nascimento: com `BIRTH_DATE` configurado, responde `CONTRACT_SUFFIX` (`KnowledgeChallenge#forPerson`), decidido pelo documento digitado (pedido de código) ou pelo devedor do link — nunca pela existência do cadastro, então o CNPJ sem cadastro recebe o mesmo desafio (§2a). O banco guarda só o HMAC do código (por assessoria e documento) e o SHA-256 do token.
* **Anti-enumeração**: documento inexistente, anonimizado ou sem dívida nas carteiras habilitadas recebe o mesmo 202 e o mesmo formato (desafio fictício, nada enviado); toda falha de verificação é `401 portal.access_invalid`; o bloqueio vale igualmente para documento inexistente. O motivo real só vai ao log de acesso.
* **Limites**: por instância, 20 requisições/min por IP nos endpoints públicos (429 + `RATE_LIMITED`, antes do banco); persistido por tenant (`portal.access_throttle`, chaves HMAC): 5 falhas ou mais de 3 pedidos de código por documento e 20 falhas ou 15 pedidos por IP em 30 min bloqueiam por 15 min, dobrando a cada reincidência até 24 h (`429 portal.access_locked` + `Retry-After`). Acesso concluído zera as contagens (no documento, também o histórico).
* **Código**: 10 min, 5 tentativas, uso único; reenvio gera outro desafio (conta como pedido). Teto de 15 códigos por documento por dia na assessoria — somando os portais dos credores, a mesma chave do limite por janela (`document-max-codes-per-day`): acima dele, 429 `portal.access_locked` com `reason = DAILY_CODE_CAP` (o bloqueio progressivo vem como `THROTTLE`; `retryAfterSeconds` arredondado para cima) e liberação à meia-noite, conferido antes do bloqueio progressivo para não mostrar prazo menor (decisão 1090; a tela diz "peça um novo código a partir de amanhã"), sem desafio novo; vale também para documento sem cadastro, então não revela quem é devedor (`dailyCap=true` no log de acesso, `DAILY_CAP` na métrica). O código sai por `MessageUseCases#sendAccessCode` (categoria `AUTHENTICATION` no porteiro: só restrições e anonimização, sem janela de horário, feriados nem limites, fora da contagem — decisão 1083); a confirmação do pedido de atendimento, por `sendOnDebtorRequest` (categoria `RESPONSE`: sem limites de frequência nem intervalo mínimo; restrições, janela, feriados e anonimização valem — decisão 1082). Só o portal chama esses envios (`ArchitectureTest.onlyThePortalSendsOnDebtorRequest`). O template `PORTAL_CODIGO_<CANAL>` tem a finalidade Autenticação, e o código não aparece na conversa (decisão 1084). Link: validade da configuração (1–168 h, padrão 48 h); novo link revoga os abertos; mensagem negada pelo porteiro revoga o link na hora.
* **Sessão**: JWT RS256 da plataforma (`shared.security`, mesma chave e `kid`) com `typ=portal`, audiência `gestor-cobranca-portal`, `sub` = devedor, `sid`, `tid`, `cid` (credor); 10 min, renovável enquanto a sessão vale (15 min de inatividade, 60 min absolutos, 3 por devedor — a mais antiga é revogada). O decodificador exige audiência coerente com o tipo (`JwtKeyConfig.audienceMatchesType`): token do portal nunca vale na API interna e vice-versa; a cadeia de segurança só aceita o ator `DEBTOR` em `/api/portal/v1/**` e o recusa (403) no restante de `/api/**`. O `PortalTokenResolver` revalida a sessão no servidor (cache de 15 s, como as sessões de usuário) — revogação e saída valem em até 15 s.
* **Retomada ao recarregar a página** (decisão 1683, substitui a 138 no ponto do token): o token de acesso continua só em memória; a abertura da sessão (código ou link) também devolve um token de renovação opaco (45 letras, ≈ 256 bits, `AccessSecrets.newRefreshToken`) **só** no cookie `gc_portal_refresh` — `HttpOnly`, `Secure` (`app.security.cookie-secure`; falso com o perfil `prod` impede a subida), `SameSite=Strict`, caminho `/api/portal/v1/sites/{slug}` (endereço canônico vindo do servidor) e **de sessão** (sem `Max-Age`: some ao fechar o navegador). O corpo nunca leva esse token (`OpenedSession` separa o `SessionGrant` do token; o controller monta o corpo). O banco guarda só o SHA-256 do token atual e do anterior (`portal_session.refresh_token_hash`/`previous_refresh_token_hash`, V1306).
  * `POST /api/portal/v1/sites/{slug}/session/refresh` (público, sem o token de acesso): limite por IP em balde próprio, `Origin` obrigatório e da própria aplicação (`shared.web.OriginPolicy`, regra única também da renovação do app interno e do portal do credor); o endereço dá a assessoria (RLS), a busca pelo hash trava a linha (`findByRefreshHashForUpdate`) e a sessão precisa ser **desse** portal (o caminho do cookie não autoriza nada). Token atual com a sessão utilizável → gira (o atual vira o anterior), conta como uso e emite um token de acesso novo; o prazo absoluto não muda (`SessionResumer`, `PortalSession#rotateRefresh`).
  * **Sem tolerância a reuso**: o token anterior apresentado de novo revoga a sessão (`REVOKED`, `refresh_reuse`). A trava entre abas do navegador (`gc-portal-refresh`) evita o reuso legítimo; um token de dois giros atrás é só desconhecido (SEG-20261130-03).
  * Toda recusa (sem cookie, malformado, desconhecido, de outro portal, portal inexistente ou desabilitado, ociosa, vencida, reuso) é o mesmo 401 `auth.invalid_token` e apaga o cookie. Sessão ociosa ou vencida encontrada na retomada já é encerrada (`EXPIRED`).
  * Encerrar a sessão por qualquer motivo apaga os dois hashes (`PortalSession#end`): o cookie de sessão encerrada vira desconhecido, sem alarme falso de reuso. A saída (`/me/session/logout`) também apaga o cookie (endereço vindo do servidor); a tela só diz "Você saiu" depois da resposta, retoma antes pelo cookie quando o token de acesso já venceu (parado mais de 10 min) e, se falhar, mantém a sessão e avisa o próximo passo. Um 401 em `/me` também tenta a retomada uma vez antes de dizer "sessão expirada" — assim a tela nunca declara encerrada uma sessão que o cookie ainda retomaria.
  * **Estação compartilhada** (SEG-20261130-01): cookie de sessão; a nova entrada (código ou link) no mesmo navegador encerra a sessão que o cookie dele ainda retomaria (`ENDED`, `browser_replaced`), do mesmo devedor ou de outro; nenhum temporizador renova sozinho (só uma tela aberta pelo devedor retoma ou renova).
* **Ator `DEBTOR`**: id = devedor; escopo de credores = só o credor do portal; permissões mínimas fixadas no servidor (`NEGOTIATION_SIMULATE/PROPOSE`, `AGREEMENT_VIEW/FORMALIZE`, `PAYMENT_INSTRUCTION_CREATE`, `PAYMENT_VIEW`). Nenhum endpoint do devedor recebe id de devedor.

## 3. Escopo estrito do devedor (defesa em profundidade)

1. O portal só usa o devedor e o credor da sessão (`PortalContext`) e confere todo id recebido (carteira habilitada, simulação, acordo) — fora disso 404.
2. negotiation (`DebtorSelfScope`): o `NegotiationGuard` recusa negociar outro devedor; leituras por id de simulação, proposta e acordo de outro devedor → 404 + `SCOPE_DENIED`; listagens forçam o filtro do próprio devedor; o devedor recebe a visão mínima (como o assistente) e nunca o envelope da política.
3. payment (`InstructionService`): criar/consultar instrução de outro devedor → 404 + `SCOPE_DENIED`; busca restrita ao próprio devedor.
4. RLS por tenant em todas as tabelas do portal (exceto a rota pública global, que só tem slug e ids).

## 4. Negociação pelo mesmo `NegotiationGuard` (perfil `PORTAL`)

* O canal é um sujeito de alçada (`AssignmentSubject.PORTAL`, id fixo `PORTAL_CHANNEL_ID`): perfil padrão semeado `PORTAL` — nível 1, 50% do envelope, até 6 pagamentos, até R$ 5.000,00, entrada ≥ 20%, sem renegociação, formaliza sozinho. A operação pode atribuir outro perfil por credor (`AuthorityUseCases.assign`, sujeito `PORTAL`). Limite efetivo = mínimo(política, perfil), como para humanos e o assistente.
* A concessão acima do nível 0 usa o motivo `SELF_SERVICE_PREAUTHORIZED`, exclusivo do devedor (que não pode usar motivos humanos, e humanos não podem usar este).
* **Dívidas no portal** (`PortalDebts`, decisões 1642 e 1643): só títulos `OPEN` do credor nas carteiras habilitadas — título suspenso (inclusive o que o credor informou como pago ou cancelado) fica fora da lista, das somas e da cotação. Entra no portal quem tem título em aberto **ou** acordo em vigor (`FORMALIZED`/`IN_PAYMENT`) numa carteira habilitada (`AgreementUseCases#activeFor`, consulta estreita: id, carteira e títulos); o mesmo critério vale no pedido de código, na verificação, no link do operador e no da régua, sempre com as duas consultas (anti-enumeração). O desafio do sufixo do contrato aceita também os títulos do acordo em vigor. Portal sem nenhuma carteira habilitada não reconhece ninguém (o pedido de código recebe o desafio fictício e nada é enviado); a configuração avisa quando o portal está ativo nessa situação, sem impedir salvar.
* **Parcelas fora das condições** (SEG-20261126-PA05, decisão 1682): com condição, cada parcela de `TitleSummary` traz `inOffer` — se entra no valor atualizado e nas condições (os títulos pedidos menos `excludedTitles` da cotação do negotiation; ex.: contestação só dela). Sem condição, todas vêm `false` e a tela não separa. `OffersView.titlesOutside` diz quantas ficaram fora, pelo `excludedTitles` da própria simulação que deu o valor. O motivo nunca sai do servidor. Em "Minhas dívidas", logo abaixo do valor, o aviso "Não inclui N parcela(s), que está(ão) na lista abaixo…"; dentro da lista, as parcelas aparecem em "Nas condições do portal" e "Fora das condições do portal", e o cartão ganha o link "Falar com atendente sobre a(s) parcela(s) fora". A tela de condições repete "Não inclui N parcela(s)…" com o link para o atendimento.
* **Dívida sem condição** (`unavailableReason`): `AGREEMENT_ACTIVE`; `NO_POLICY`; `LEGAL_HOLD` — a retenção jurídica é o **único** motivo, decidido no servidor por `CaseUseCases#selfServiceHold` (reavalia o caso na hora; restrição de contato não conta) mais contestação que cobre algum título e qualquer marcador de vulnerabilidade ativo, que forçam o genérico; `NOT_ELIGIBLE` — qualquer outro motivo, sem dizer qual. O endereço direto das condições responde igual nos dois casos (`negotiation.no_eligible_titles`). O devedor vê "Esta dívida está com uma equipe especializada…" e "Falar com atendente"; o pedido segue para a fila comum, como os demais (decisão 1642). Métrica `portal.debts.unavailable{reason}`.
* Ofertas: cotação (`validate`, à vista sem desconto) para o valor atualizado, sempre com os títulos da carteira — lista vazia nunca segue (no negotiation ela significaria "todos os títulos do credor"); simulação no nível máximo da alçada com à vista e 2…N pagamentos; o portal mostra **só** as válidas e dentro da alçada, a de menor total por número de pagamentos.
* Aceite (uma transação): a oferta pedida precisa estar entre as válidas da simulação do próprio devedor (`portal.offer_unavailable`); proposta (o guard revalida; acima da alçada → `proposal.outside_self_service`, nunca aprovação); aceite com termo PDF (canal `PORTAL`, referência `portal-session:<id>`, IP e agente da requisição, instante, SHA-256); formalização (`canFormalize`), registro em `portal.portal_agreement`. O negotiation publica `AgreementAttributionRecorded` com origem `PORTAL_SELF_SERVICE` e `CLOSER`/`ORIGINATOR` = `DEBTOR` (crédito ao influenciador pelo incentive).
* Pix: em transação própria após a formalização (falha não desfaz o acordo; o devedor gera a 2ª via): `PIX_IMMEDIATE` da 1ª parcela, válido até o fim do dia do vencimento (mín. 1 h, máx. 30 dias), reaproveitando instrução aberta.

## 5. Operação

* **Atendimento humano**: `ServiceRequest` (protocolo de 10 caracteres, motivo, canal de retorno, observação criptografada, até 5 por dia) → job `portal.service_request_dispatch`: mensagem de confirmação pelo template `PORTAL_ATENDIMENTO_<CANAL>` (abre/reutiliza a conversa; porteiro) + `HandoffRequested` para essa conversa (`DEBTOR_REQUESTED_HUMAN`, `DISPUTE` ou `PORTAL_NEGOTIATION`, resumo sem dados pessoais). Sem contato/template/conta → `UNDELIVERED`, visível em `GET /api/v1/portal/service-requests` (`INBOX_VIEW`). A listagem **não traz a observação** do devedor, só `hasNote` (minimização); o texto vem no detalhe `GET /api/v1/portal/service-requests/{id}` (`INBOX_VIEW`, credor no escopo — fora dele, 404), que registra `SENSITIVE_DATA_VIEWED` (`resource=portal_service_request`, `field=note`, sem conteúdo) quando há observação. A contestação é registrada pelo atendente no collection.
* **Link pelo operador**: `POST /api/v1/portal/access-links` (`MESSAGE_SEND`, credor no escopo, devedor com dívida nas carteiras habilitadas) — template `PORTAL_LINK_<CANAL>` com `link` (URL `https://…/portal/<slug>/entrar#<token>` — o token vai no fragmento) e `horas`.
* **Link pela régua** (`PortalLinkUseCases`, caso de uso para outros módulos — hoje o campaign, origens `PORTAL_LINK`/`PORTAL_LINK_HOURS`): `issue` gera o link com as **mesmas regras** do link do operador (`AccessLinkIssuer`: revoga os abertos do devedor, token só na URL, validade da configuração) e exige portal habilitado, a **carteira do caso** entre as habilitadas e dívida do devedor nelas — senão devolve o motivo (`PORTAL_NOT_ENABLED`, `PORTFOLIO_NOT_IN_PORTAL`, `DEBTOR_NOT_IN_PORTAL`) e quem envia pula a etapa. Quem envia monta a mensagem (template e variáveis da etapa) e chama `recordDispatch` com a mensagem: `FAILED` (porteiro negou, recusa) revoga o link; `PORTAL_LINK_ISSUED` vai ao log de acesso com `origin` (`CAMPAIGN`; o operador grava `OPERATOR`) e `reference` (`campaign-enrollment:<id>`), mais auditoria e `portal.access.links`. Tudo na transação de quem envia: desfeita, o link também é. A URL nunca vai a log, evento ou auditoria (`LinkIssue#toString` a mascara); só a mensagem a leva, criptografada pelo communication.
* **Templates exigidos** (por canal habilitado; publicados como os demais): `PORTAL_CODIGO_*` (`codigo` CODE; `minutos` INTEGER opcional — enviado só se o template o declara, `AccessCodeMessage`; no WhatsApp o template é de **autenticação** da Meta, só com `codigo`, e a validade fica no template), `PORTAL_LINK_*` (`link` URL, `horas` INTEGER), `PORTAL_ATENDIMENTO_*` (`protocolo` CODE). O token do link só tem letras e o protocolo não tem documento, para passar nos filtros de dados pessoais das variáveis.
* **Funil**: etapas marcadas uma vez por sessão (`simulated_at`, `accepted_at`, `pix_issued_at`) e primeiro pagamento por acordo (consumidor `portal.payment-confirmed`); `GET /api/v1/portal/configurations/{id}/funnel` agrega numa consulta; métricas `portal.funnel{step}`.
* **LGPD**: aviso de privacidade versionado pelo conteúdo (SHA-256); o devedor confirma antes de consultar (`409 portal.privacy_ack_required`); `PortalPrivacyAcknowledged` → compliance (`compliance.portal-privacy`) grava `compliance.privacy_notice_acknowledgment` com a base legal vigente do credor (sem base vigente: grava, WARN e métrica). Anonimização (`DebtorAnonymized`, consumidor `portal.debtor-anonymized`): revoga sessões e links, apaga IP/agente das sessões, índice do documento dos desafios e observações dos pedidos.
* **Retenção dos dados de acesso** (minimização; job diário `portal.retention`, `app.portal.retention-cron`, 03:20, ShedLock, por assessoria, rodadas de 500 por tipo — cada uma na própria transação, até esvaziar, teto de 50): prazos por assessoria na tela de Retenção (compliance, categorias `PORTAL_ACCESS_CHALLENGES`, `PORTAL_ACCESS_THROTTLES` e `PORTAL_SESSION_CLIENT_DATA`, em dias, lidos uma vez por execução por `RetentionUseCases#retentionFor`), com os valores de `app.portal.retention` como **padrão do sistema** enquanto a assessoria não configura (o portal os informa ao compliance pela porta `compliance :: spi` `RetentionDefaults`, `PortalRetentionDefaults`; prazo em dias inteiros, senão a subida falha). O descarte não pode ser desligado, só o prazo ajustado (limites: desafios 1–365 dias, contadores 7–365, IP e navegador 30–1825). Apaga os **desafios** vencidos há mais do prazo (padrão 30 dias), inclusive os **fictícios** (documento de quem não é devedor, `debtor_id` nulo, que a anonimização nunca alcança); apaga os **contadores do bloqueio progressivo** (HMAC do documento e do IP) sem uso há mais do prazo (padrão 30 dias) e sem bloqueio vigente — a escalada do bloqueio recomeça do primeiro nível; e apaga **IP e agente do navegador** das sessões encerradas há mais do prazo (padrão 365 dias, `P365D`; era 180 — a V1303 ainda cita o prazo anterior no comentário, que não é alterado por ser migration publicada) — a sessão fica, sem eles, para o funil e a trilha. A V1303 devolve ao `app_runtime` o `delete` dos desafios (a V1301 o revogara) e cria os índices da varredura. Métrica `portal.retention.purged{kind}` (`CHALLENGE`, `THROTTLE`, `SESSION_CLIENT_DATA`); log INFO `Retenção dos dados de acesso do portal executada` com o prazo e a origem de cada categoria (`*Days`, `*Source` = `TENANT`|`SYSTEM_DEFAULT`); falha → `portal.job.failures{job=portal.retention}` + ERROR. Os três padrões (30 dias, 30 dias e 1 ano) continuam a validar com o encarregado (DPO) (decisões autônomas 874–875 e 901); cada assessoria agora pode ajustá-los com o próprio encarregado (com auditoria `retention_policy.*`).
* **Logotipo**: `FileStorage` (`PORTAL_BRANDING`, chave por tenant), PNG/JPEG/WebP até 256 KiB pelo conteúdo (SVG recusado), até 2048 × 2048 e sem metadados (`LogoImage`, lista branca de blocos; JPEG até o `EOI` — SEG-20261202-08 e -10; a auditoria `portal.logo_changed` guarda o SHA-256 anterior — SEG-20261202-07); servido em `GET /api/portal/v1/sites/{slug}/logo` com `nosniff`, CSP `sandbox`, cache de 1 h e 304 no `If-None-Match` com o arquivo fechado no controller (decisão 1717) (público controlado: só o logotipo do portal habilitado).
* **Alarmes** (decisão 1715): `infra/terraform/modules/observability/alarms_debtor_portal.tf` (teste `tests/debtor_portal.tftest.hcl`) — limite por IP, códigos/links recusados, pedidos de código para documento sem cadastro, códigos não enviados, volume de códigos enviados (limiar em variável), teto diário de códigos e bloqueios aplicados e recusados (SEG-20261204-35, decisão 1810), representante não confirmado, Pix com falha, pedidos de atendimento não entregues e falha dos agendamentos, somados por Metrics Insights sem dimensão de assessoria, credor, portal, devedor ou IP; o reuso do token de renovação cai no alarme global `token-reuse`. Condições e o que fazer: [logs-e-metricas.md §6.3](../logs-e-metricas.md).

## 2a. Empresa no portal (cobrança B2B, B4 — [cobranca-b2b.md](cobranca-b2b.md) §5.2)

* **Quem negocia**: depois do acesso, a sessão de devedor PJ (`SessionView.company`, `firstName` = nome fantasia ou
  razão social) informa **CPF e nome** de quem está negociando (`POST /me/representative`, `RepresentativeConfirmation`).
  O CPF é conferido por `CompanyRepresentativeUseCases#negotiator` (blind index do debt) com os representantes com poder
  para negociar e vigentes, e o primeiro e o último nome declarados precisam bater com o cadastro (`DeclaredName`, sem
  acento e sem diferenciar maiúsculas; nome que não confere conta como falha). As duas linhas do limite (`REP_DEBTOR` e
  depois `REP_IP`) são travadas (`for update`) antes de decidir, até o commit. A resposta (`required`, `declared`, `declaredName` = primeiro nome digitado,
  `humanCompletion`) é **idêntica** quando o CPF confere e quando não confere; `humanCompletion` só diz que a empresa
  não tem representante com poder (independe do CPF). A sessão guarda `representative_status`
  (`CONFIRMED`/`UNCONFIRMED`), o id do representante, o nome declarado cifrado e o CPF **mascarado** (o CPF em claro
  nunca é gravado nem vai a log técnico, evento, métrica ou auditoria); nome e CPF mascarado saem com IP e agente na
  retenção `SESSION_CLIENT_DATA`. CPF malformado → 422 `portal.representative_cpf_invalid` (formato, não cadastro);
  pessoa física → 422 `portal.representative_not_applicable`.
* **Limites**: CPF que não confere conta falha por devedor PJ (`REP_DEBTOR`) e por IP (`REP_IP`) em
  `portal.access_throttle` (V1305), à parte do acesso: 5 por devedor e 20 por IP em 30 min bloqueiam por 15 min,
  dobrando até 24 h (`app.portal.representative.*`). Renovar a sessão não zera. Bloqueado, a declaração é registrada sem
  conferir (resposta igual; o aceite vira atendimento) — `portal.access.locks{key=REP_DEBTOR|REP_IP}` e `PORTAL_LOCKED`
  no log de acesso.
* **Aceite** (`POST /me/agreements`): devedor PJ sem declaração → 409 `portal.representative_required`; exige
  `preferredChannel` (`portal.channel_required`). Representante confirmado e que ainda negocia hoje → proposta, aceite
  com `ProposalUseCases.AcceptCommand.representativeId` (o termo PDF traz "Aceito por: nome – CPF mascarado – papel, em
  nome da empresa devedora"; auditoria `proposal.accepted` com `representativeId`) e formalização; `portal.portal_agreement`
  guarda `representative_id` e `representative_role`. Sem confirmação (CPF que não confere, bloqueio, sem representante
  com poder ou poder vencido entre a declaração e o aceite) → **pedido de atendimento** `COMPANY_ACCEPTANCE`
  (`HandoffRequested` com motivo `PORTAL_NEGOTIATION`; resumo "(empresa) escolheu uma condição, mas o representante não
  foi confirmado"; a mensagem cifrada do pedido traz a condição escolhida, o nome declarado e o CPF mascarado). A
  oferta é validada antes (condição fora do oferecido continua `portal.offer_unavailable`). O devedor não escolhe esse
  motivo em `/me/service-requests` (`portal.request_reason_invalid`). `AcceptanceResult.serviceRequest` traz o pedido.
* **Logs**: evento de negócio `portal.representative_declared` (só `confirmed`), métrica `portal.representative{outcome}`
  (`CONFIRMED`, `UNCONFIRMED`, `LOCKED`); `portal.agreement_formalized` ganhou `byRepresentative`.
* **Testes**: `DeclaredNameTest` (domínio); `PortalCompanyIT` (desafio de PJ, CPF que confere e que não confere com a
  mesma resposta, CPF certo com nome errado com a mesma resposta e aceite por atendimento, aceite com
  representante no registro, aceite sem representante vira atendimento, estouro do limite com sessões renovadas, PF).

## 6. REST

| Recurso | Métodos | Autenticação |
| --- | --- | --- |
| `/api/portal/v1/sites/{slug}` · `/logo` | `GET` | pública |
| `/api/portal/v1/sites/{slug}/access/code` · `/access/challenges/{id}/verify` · `/access/link` | `POST` | pública (limites) |
| `/api/portal/v1/sites/{slug}/session/refresh` | `POST` | pública: cookie `gc_portal_refresh` + `Origin` da própria aplicação (limite por IP) |
| `/api/portal/v1/me/session` · `/session/refresh` · `/session/logout` · `/session/privacy` | `GET` · `POST` | token do portal |
| `/api/portal/v1/me/debts` · `/portfolios/{id}/offers` · `/portfolios/{id}/simulations` | `GET` · `POST` | idem |
| `/api/portal/v1/me/agreements` · `/{id}` · `/{id}/term` · `/{id}/installments/{iid}/pix` | `POST`/`GET` · `GET` · `GET` · `POST` | idem |
| `/api/portal/v1/me/service-requests` | `POST`, `GET` | idem |
| `/api/portal/v1/me/representative` | `GET`, `POST` | idem (empresa: quem está negociando, §2a) |
| `/api/v1/portal/configurations` · `/{id}` · `/{id}/logo` · `/{id}/funnel` · `/{id}/sessions` · `/sessions/{id}/revoke` | CRUD | `PORTAL_MANAGE` |
| `/api/v1/portal/access-links` · `/api/v1/portal/service-requests` · `/service-requests/{id}` | `POST` · `GET` · `GET` | `MESSAGE_SEND` · `INBOX_VIEW` · `INBOX_VIEW` (com `SENSITIVE_DATA_VIEWED`) |

## 7. Frontend

* Rotas públicas `/portal/:slug/{entrar,privacidade,dividas,dividas/:id,acordos,acordos/:id,atendimento}` carregadas sob demanda (`portal.routes.ts`), com moldura própria (`PortalLayout`: marca do credor via `mat.theme-overrides`, sem shell, menu ou sessão interna; o inicializador não restaura a sessão interna em `/portal`). Orçamento inicial do app interno mantido (~786 kB, limite 800 kB de aviso): só o interceptor e o estado da sessão do portal entram no pacote inicial.
* Token de acesso do portal só em memória (regra do projeto); recarregar a página retoma a sessão pelo cookie `HttpOnly` (decisão 1683): `PortalSession.restore(slug)` — chamadas simultâneas na aba viram uma só, endereço sempre canônico (minúsculas; a sessão em memória também), recusa lembrada até a próxima entrada (a guarda e a entrada não repetem o pedido), trava entre abas `gc-portal-refresh` (Web Locks; sem a API, fora de https, roda sem trava — SEG-20261130-04), resultado `renewed`/`ended`/`unavailable` (401/403 → `ended`; rede, 5xx e 429 → `unavailable`, sem apagar nada). A `portalSessionGuard` e a entrada (`PortalEntry`: título na hora e "Carregando…" no lugar do formulário enquanto tenta; não tenta logo depois de "Sair" ou da sessão expirada; sem resposta em 8 s ou com falha de rede, libera o formulário com "A conexão falhou… Tentar de novo", sem abortar o pedido — abortar perderia o cookie novo e o anterior seria reuso) retomam antes de pedir código; a entrada pelo link nunca retoma. A moldura lembra, no rodapé com sessão, "Em computador ou celular de outra pessoa, saia do portal ao terminar." com um segundo "Sair do portal" (telas longas no celular). `portalInterceptor` anexa o token só em `/api/portal/v1/me`, renova perto do vencimento e trata 401; a retomada (`/sites/{slug}/session/refresh`) vai sem token. O `authInterceptor` ignora `/api/portal/`.
* Mobile-first (390 px), linguagem simples, WCAG 2.2 AA: contraste das cores do credor validado no servidor (4,5:1 primária, 3:1 destaque; no escuro a cor é clareada), alvos ≥ 44 px, foco visível, `aria-live` para mensagens, QR Code com texto alternativo e "copia e cola" sempre em texto, link de pular para o conteúdo.
* Interno: `/autonegociacao` (lista, configuração com prévia da marca, logotipo, funil, sessões com revogação — `PORTAL_MANAGE`), `/autonegociacao/pedidos` (`INBOX_VIEW`; a mensagem do devedor abre sob demanda em "Ver mensagem do devedor", pelo detalhe) e "Enviar link do portal" na ficha do devedor (`MESSAGE_SEND`).

## 8. Decisões

| # | Decisão | Alternativa | Motivo |
| --- | --- | --- | --- |
| 1 | JWT da plataforma com `typ=portal` e audiência própria, validada por tipo no decodificador; sessão no servidor | Cookie de sessão; outro par de chaves | Reaproveita `shared.security` sem misturar sessões; o tipo + audiência impedem uso cruzado |
| 2 | Alçada do canal (`AssignmentSubject.PORTAL`) e perfil semeado `PORTAL` | Alçada por devedor; política especial | Mesmo `NegotiationGuard`; configurável por credor sem novo conceito |
| 3 | Motivo `SELF_SERVICE_PREAUTHORIZED` exclusivo do devedor | Pedir justificativa ao devedor | O nível foi autorizado pela operação no perfil; justificativas humanas não se aplicam |
| 4 | Acima da alçada do canal → recusa (`proposal.outside_self_service`), nunca fila de aprovação | Aprovação humana | Autonegociação só fecha o pré-autorizado; o resto vai ao atendimento |
| 5 | Desafio fictício + tempo mínimo de resposta no pedido de código | Responder "documento não encontrado" | Anti-enumeração (LGPD e fraude) |
| 6 | Bloqueio progressivo persistido por documento e IP (HMAC) + limite por instância | Só limite em memória | Vale entre instâncias e não guarda documento/IP em claro |
| 7 | Token do link só com letras, no fragmento da URL, apagado do endereço antes do envio | Dígitos/hex; parâmetro de consulta | Passa nos filtros de dados pessoais dos templates; não vai a logs de proxy nem ao `Referer` |
| 8 | Aceite + formalização numa transação; Pix em transação própria | Pix na mesma transação | Falha do PSP não desfaz o acordo aceito |
| 9 | Pedido de atendimento por mensagem + `HandoffRequested` na conversa criada | Chamar `ConversationUseCases` diretamente | Usa os contratos existentes; a conversa fica com caso, dono e porteiro corretos |
| 10 | Aviso de privacidade registrado no compliance por evento | Portal gravar no compliance | Grafo (portal não depende do compliance); a base do tratamento continua a do credor |
| 11 | Token de acesso só em memória; recarregar retoma pelo cookie `HttpOnly` de sessão com o token de renovação girado a cada uso (decisão 1683, substitui "recarregar exige nova entrada") | `sessionStorage`; cookie persistente (`Max-Age`); tolerância a reuso | Regra do projeto (nenhum token legível pelo JavaScript); recarregar não gasta código nem mensagem |
| 12 | Migrations do portal que alteram outros schemas ficam na pasta do schema dono, na faixa V1300 | Faixa do outro módulo | Faixa pedida para o módulo; pasta mantém a organização por schema |
| 13 | Link para outros módulos em dois passos (`issue` + `recordDispatch`) na transação de quem envia | portal enviar a mensagem da régua | a etapa define template, variáveis, autor `CAMPAIGN` e a chave idempotente; desfazer a etapa desfaz o link (decisão 515) |
| 14 | Régua exige a carteira do caso habilitada no portal, além das regras do link do operador | só dívida em alguma carteira habilitada | a régua trabalha um caso; link para quem não negocia aquela carteira no portal seria inútil (decisão 516) |

## 8a. Contestação do devedor → collection (I14)

**Produto ou serviço (`V1307`, decisão 1851).** `ServiceRequest.DISPUTE_TYPES` inclui `PRODUCT_OR_SERVICE`; o pedido
leva `product` (`request` obrigatório, nota e recebimento opcionais; `ServiceRequest#productClaim` recusa dados do produto
em outro motivo). O job repassa em `PortalDisputeCommand.product`; `portal.dispute_registered` ganha `productRequest`.
A nota fica cifrada (`product_invoice_encrypted`); a anonimização apaga a do portal e a do collection
(`DisputeAnonymizer`, SEG-20261205-60).

O pedido `DISPUTE` traz o motivo (`dispute_type`: `NOT_RECOGNIZED`, `ALREADY_PAID`, `WRONG_AMOUNT`, `OTHER`) e,
opcionalmente, a carteira. Na mesma transação: linha `portal.service_request_dispute` (`PENDING`) e job
`portal.dispute_intake`, que chama `DisputeIntakeUseCases#openFromPortal` do collection (dependência nova
`collection :: usecases`) com as carteiras do pedido (a escolhida ou as habilitadas no portal) e o instante do pedido
(base do prazo do CDC). O resultado (`OPENED`, `ALREADY_OPEN`, `NO_CASE`, `NO_TITLES`) fica na linha própria — o job
do atendimento humano (`portal.service_request_dispatch`) continua em paralelo sem disputar a linha do pedido — e
aparece para o devedor (`disputeIntakeStatus`) e na lista interna. Evento `portal.dispute_registered`, métrica
`portal.dispute_intake{outcome}`, auditoria `portal.dispute_registered`. Detalhes em [conformidade.md](conformidade.md) §2.

## 9. Pendências

* WAF com regra de taxa nos endpoints públicos do portal (recomendação já registrada em segurança).
* Boleto/link de pagamento no portal quando houver provedor (issue #12); hoje só Pix.
* Renegociação de acordo quebrado e mais de 6 parcelas pelo portal: dependem de a operação atribuir outro perfil ao canal (o perfil `PORTAL` padrão não renegocia).
* Modelo de termo por credor (pendência do negotiation) aparecerá automaticamente no portal.
* Templates `PORTAL_*` precisam ser cadastrados e aprovados pelos canais antes de ativar um portal (a tela não verifica).
* Empresa (B4): a solicitação de titular do representante (compliance) ainda não consulta a `RelatedPersonSource`
  (fonte entregue no debt); o rascunho de resposta continua só para devedores.
* Devedor sem título em aberto nem acordo em vigor nas carteiras habilitadas (ex.: só suspensos) não entra no portal: o pedido de código recebe o desafio fictício e o link da régua é recusado (`DEBTOR_NOT_IN_PORTAL`). `PortalDebtAvailabilityIT` cobre os casos.
