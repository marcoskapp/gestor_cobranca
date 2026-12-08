# ADR-0014 — Base aberta do CNPJ em tabela global de referência, minimizada, no módulo `companyregistry`

**Situação.** Aceita (04/12/2026). Decisão 1764 do responsável (issue #31: fonte = dados abertos do CNPJ da Receita
Federal, consulta na carga e sob demanda); decisões do responsável de 04/12/2026 sobre custo, minimização e guarda dos
arquivos (decisões 1769–1773); parecer do `arquiteto`, avaliação preventiva do `engenheiro-seguranca` e refinamento do
`analista-negocio` da F2 da qualificação do devedor PJ ([qualificacao-devedor-pj.md](../../negocio/qualificacao-devedor-pj.md)
§5; F1 em [debt.md](../../tecnico/desenho/debt.md) §17). Pré-requisito: o sistema aceitar o CNPJ alfanumérico (issue
#41, decisão 1771).
Ampliada pela [ADR 0019](0019-operacao-da-plataforma-sobre-a-base-do-cnpj.md) (08/12/2026): tabela global
`operation_request` e ações da plataforma (liberar, voltar, tentar de novo) aplicadas pelo executor do job; mês
descartado terminal e id da carga na visão.

**Contexto.** A F2 verifica automaticamente a situação cadastral do devedor PJ e reconhece MEI e empresário individual
pela natureza jurídica. A Receita publica a base uma vez por mês (pasta `AAAA-MM/` com zips de Empresas,
Estabelecimentos, Sócios, Simples e tabelas de domínio; cerca de 73 milhões de estabelecimentos — número de terceiros, a
medir na primeira carga). Não há consulta individual gratuita: a base precisa ser baixada e guardada. O documento do
devedor é cifrado e indexado por blind index **por assessoria**, então nenhum job global cruza a base com "os CNPJs das
carteiras" sem decifrar documentos de todas as assessorias. Requisitos: consulta na carga e sob demanda em
milissegundos; nenhum documento do devedor sai do sistema; não revelar que outra assessoria consultou o mesmo CNPJ;
minimização; várias instâncias atrás do balanceador; sem serviço AWS novo.

**Opções.**

| | Prós | Contras |
| --- | --- | --- |
| **(a) Tabela global de referência no RDS, todas as linhas, poucas colunas** | Consulta por chave em ~1 ms; não depende das carteiras (a base não diz quem é devedor de quem nem guarda quem consultou); troca atômica e volta ao mês anterior numa transação; só PostgreSQL e S3 | ~7 GB por versão no RDS; carga pesada uma vez por mês; tabela sem `tenant_id` (exceção à ADR 0002); a plataforma guarda situação de MEIs que não são devedores |
| (b) Arquivo no S3 com carga filtrada pelas carteiras | Menos dado no RDS | Exige decifrar documentos de todas as assessorias; o filtro global revela a união das carteiras; CNPJ novo só no mês seguinte ou com varredura de minutos — não atende "sob demanda" |
| (c) Índice binário no S3 lido por cada instância | Sem custo de RDS | Motor de armazenamento próprio; estado diferente por instância durante a troca; disputa memória e disco |
| (d) Athena ou API comercial | Sem carga no RDS | Serviço ou custo por consulta não aprovado (decisão 1764); latência de segundos |

**Decisão.**

1. **Opção (a)** num **módulo novo `companyregistry`** (schema `companyregistry`, faixa de migrations V2700–V2799), que
   depende só de `shared`. Ele baixa, valida, carrega e consulta a base pública; não conhece devedor, credor nem
   assessoria.
2. **Colunas (minimização, decisão 1769):** `cnpj char(14)` (aceita o formato alfanumérico; chave), situação cadastral,
   data e motivo da situação (código da tabela de domínio, nunca texto), situação especial e data (pode indicar
   recuperação judicial ou falência), natureza jurídica, data de abertura e CNAE principal. Para natureza jurídica de
   pessoa natural (213-5 e o grupo de pessoa física, lista fechada fixada no `check` da tabela — mudança só por
   migration, conferida pelo `arquiteto` e pelo compliance), só situação, data da situação e natureza — motivo,
   situação especial, abertura e CNAE ficam nulos (`check`), porque o motivo pode revelar fato da
   pessoa (ex.: óbito do titular). **Nunca** entram razão social, nome fantasia, endereço, telefone, e-mail, quadro de
   sócios ou Simples; o arquivo de Sócios nem é baixado.
3. **Tabelas globais, sem `tenant_id` e sem RLS** — exceção explícita à ADR 0002, porque o dado é público, não tem
   vínculo com assessoria e não guarda rastro de consulta. Duas tabelas fixas (`establishment_a`, `establishment_b`),
   uma visão `establishment_current` apontada pelo registro ativo em `snapshot`, manifesto em `snapshot_file` e staging
   `UNLOGGED`. `app_runtime` só lê a visão e `snapshot`; a carga usa um papel próprio do job (`app_reference_loader`,
   sem `bypassrls`, com grants só no schema), por um datasource separado. Nenhuma coluna de consulta (contador, última
   consulta, cache de "não encontrado") e nenhuma escrita na base a partir de dado de assessoria.
4. **Consulta:** porta `companyregistry :: usecases` → `CompanyRegistryLookup#find(Set<Cnpj>)` (até 1.000 por
   chamada) e `#currentSnapshot()`. Só o `debt` a usa (regra no `ArchitectureTest`). Sem cache compartilhado por CNPJ;
   nenhum CNPJ em log, métrica ou evento.
5. **O `debt` continua dono da verificação:** grava `company_verification` com `origin = AUTOMATIC`,
   `source_snapshot` (mês da base) e `verified_on` = data de referência da base, sob RLS; a anonimização apaga como na
   F1. Precedência e demais regras nas decisões 1772–1773.
6. **Atualização:** job mensal com ShedLock e estado persistido (download → verificação → staging → carga da tabela
   inativa → validação de plausibilidade → troca atômica; o mês anterior fica para voltar atrás). Desenho em
   `docs/tecnico/desenho/companyregistry.md`.
7. **Arquivos brutos no S3 por 70 dias** (decisão do responsável, 1770): prefixo `reference/companyregistry/` no bucket
   da aplicação, privado, cifrado, bloqueio de acesso público, regra de ciclo de vida de 70 dias, acesso só do papel do
   job. Servem para retomar a carga sem novo download. Enquanto o job rodar nas mesmas instâncias da aplicação, o
   papel do IAM é o mesmo do processo: o isolamento do prefixo e do papel de banco do job fica limitado a isso até o
   job ir para um grupo de instâncias próprio (registrado no desenho do módulo).
8. **Backup:** sem snapshot manual mensal guardado por 12 meses (decisão do responsável, 1770); fica só o backup
   automático do RDS. A base é reconstruível a partir da Receita.
9. **Saída de rede:** HTTPS só para o host da Receita, em lista fixa na configuração, sem seguir redirecionamento para
   outro host, com o endereço resolvido conferido contra faixas internas e de metadados. Sem regra nova no `sg-app`.

**Consequências.**

- Grafo: `debt → companyregistry :: usecases`, sem ciclo.
- Primeira tabela de negócio global depois de `organization.tenant`: o `ArchitectureTest` restringe o acesso ao
  `companyregistry`, e um IT confere que `app_runtime` não escreve nessas tabelas e que elas não têm `tenant_id`.
- Custo estimado (a conferir no AWS Pricing Calculator): poucos dólares por mês — armazenamento alocado do RDS
  possivelmente maior de forma permanente (até ~US$ 6/mês em Single-AZ), S3 com ~14 GB (~US$ 0,6), NAT e CPU durante a
  carga (~US$ 2–4) e alarmes (~US$ 1–2). A versão com snapshots mensais por 12 meses (~US$ 15–30/mês) foi recusada.
- **LGPD:** a plataforma passa a ser controladora de uma base de dados tornados públicos (art. 7º §3º e §4º), com
  situação e natureza de MEIs que não são devedores; os zips no S3 trazem endereço, telefone e e-mail de todas as
  empresas por até 70 dias. Mitigações: colunas mínimas, finalidade única, só a versão atual e a anterior, nenhum rastro
  de consulta, bucket privado com ciclo de vida. Registro no RIPD da plataforma.
- Autenticidade: a Receita não publica assinatura nem hash; a confiança fica no TLS do host oficial, mitigada por
  validação estrita, plausibilidade, troca atômica e uso só informativo (risco R-14).
- Quadro de sócios e conferência de endereço e telefone ficam fora da F2; se voltarem, vêm por carga filtrada **por
  assessoria** (sob RLS), nunca em tabela global.

**Adendo (04/12/2026, F2.1 construída; decisões 1830–1836).** Desenho detalhado em
[companyregistry.md](../../tecnico/desenho/companyregistry.md), com a avaliação preventiva do `engenheiro-seguranca`
(SEG-20261204-40 a -49) e o parecer do `arquiteto`:
- `cnpj varchar(14) collate "C"` (e não `char(14)`), carga por faixas de prefixo, `TRUNCATE` com `lock_timeout` e
  gatilhos que recusam escrita na tabela ativa;
- a porta recebe `Collection<Document>` (até 1.000) e devolve o mês da base de cada resultado;
- a troca **não** publica evento (decisão 1830): o `debt` compara o mês ativo com uma marca d'água por assessoria
  (F2.2);
- §7: o job roda nas instâncias da aplicação com o **mesmo papel do IAM** delas (acesso ao prefixo
  `reference/companyregistry/` sem `DeleteObject`) e a credencial do loader fica no mesmo processo — o isolamento é o dos
  grants do banco, dos gatilhos e da plausibilidade, não o do papel (risco residual R-16, aceito pelo responsável em 04/12/2026);
- ativação por ambiente com `company_registry_enabled` (decisão 1836); o disco do RDS precisa de folga além da
  estimativa da ADR (~16 GB nas duas versões mais staging e temporários na carga). **Aprovado pelo responsável em
  04/12/2026** (issue #31): produção passa de 50 para 90 GiB (~US$ 8–15/mês em Single-AZ, mais o WAL da carga no
  backup), e o R-16 foi aceito.

