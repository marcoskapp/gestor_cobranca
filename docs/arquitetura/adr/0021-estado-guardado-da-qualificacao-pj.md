# ADR-0021 — Estado guardado da qualificação do devedor PJ como fonte única do resumo

**Situação.** Aceita (09/12/2026). Qualificação do devedor PJ, F2.3c-1 (ordem da decisão 1966; decisões 2050–2058);
riscos SEG-20261207-29 a -31. Complementa a [ADR 0014](0014-base-aberta-do-cnpj-em-tabela-global-de-referencia.md)
(base do CNPJ só lida pelo `debt`, nunca guardada fora dele).

**Contexto.** O resumo da situação da empresa devedora ("com alerta", "verificada", "verificação parcial", "não
verificada") era calculado na hora pelo `CompanyQualificationCalculator`, a partir das verificações, do marcador de
insolvência e do mês ativo da base do CNPJ. As próximas etapas da F2.3 (fila e segmento, indicadores de distribuição e
de cumprimento de acordos, agregado no portal do credor) precisam do resumo de muitos devedores de uma vez e da
situação em datas passadas. Calcular em SQL fora do calculador repetiria a regra, contaria carga descartada e ignoraria
precedência e validade (SEG-20261207-26).

**Decisão.**

1. **Tabela própria no `debt`** (`debt.company_qualification_state`, `V0335`): uma linha por devedor PJ com verificação
   ou marcador de insolvência, com o resumo, a situação cadastral que vale, a insolvência, divergência, pessoa natural,
   o dia em que a validade vence (`stale_from`), o mês ativo e a carga usados e a versão da regra. Linha ausente vale
   "não verificada". Nada do documento nem do nome. Não é coluna do `debtor`: o recálculo em massa disputaria a versão
   otimista de quem edita o cadastro.
2. **Só o calculador grava**: o componente `CompanyQualificationStates` é o único que usa os repositórios do estado
   (regra no `ArchitectureTest`) e sempre passa pelo `CompanyQualificationCalculator.stored(...)`. Nenhum consumidor
   recalcula o resumo e nenhuma porta aceita o resumo como entrada.
3. **Recálculo na mesma transação** de cada verificação manual e automática (o `CompanyRegistryVerifier` cobre carga,
   consulta sob demanda e job mensal) e de cada mudança do marcador de insolvência (matriz e filiais da mesma raiz, na
   ordem dos ids, com a linha de cada unidade travada antes), com trava consultiva por devedor
   (`pg_advisory_xact_lock`): dois recálculos do mesmo devedor se enfileiram, e a anonimização pega a mesma trava antes
   de apagar o estado (o que um recálculo em andamento gravou é apagado depois dele).
4. **Conferência diária** (agendamento das 07:30, depois da retenção das automáticas repetidas, um lote de 500 por
   transação): recalcula os estados calculados com outro mês ativo, com automática de carga descartada ou apagada pela
   retenção, com outra versão da regra, antes do registro da base legal vigente ou com a insolvência diferente da raiz
   atual (raiz atribuída depois, unidade anonimizada), e preenche os devedores verificados antes da `V0335`. Parte da
   tabela do estado, das verificações e dos processos ativos, nunca do cadastro inteiro. Cobre o que acontece fora da
   transação dos gatilhos (troca de mês e descarte no `companyregistry`, mudanças da raiz), com até um dia de atraso.
   Sem base legal, nada é recalculado (decisão 2052): o estado fica congelado até a base voltar.
5. **Validade guardada como data**: o aviso de verificação vencida (mais de 180 dias) não muda o resumo; guarda-se o
   dia em que vence e a leitura compara com hoje. Não há job só para expirar.
6. **Histórico das mudanças** (`debt.company_qualification_transition`): resumo, situação cadastral ou insolvência
   que mudaram, com o gatilho e o instante (decisão do responsável 2050), para medir o cumprimento de acordos pelo resumo
   da data do acordo.
7. **Consumidores vêm nas etapas seguintes**: o `collection` recebe um evento em `shared.events` só com o id do devedor
   (sem o resumo; SEG-20261207-31) e relê por `port/in` com escopo e permissão; o `analytics` lê por view
   `security_invoker` que só toca o estado e o histórico (nunca as verificações nem o `companyregistry`). Ambos esperam a
   primeira conferência diária da assessoria.

**Alternativas.** Coluna no `debtor` (disputa de versão e escrita em massa na tabela mais lida); cálculo em SQL nos
consumidores (segunda regra; SEG-20261207-26); job diário para expirar a validade (escrita diária sem mudança de
resumo); recálculo por evento assíncrono dentro do `debt` (janela em que a ficha e o estado divergem).

**Consequências.** O resumo tem uma fonte só, e um IT de paridade confere a ficha contra o estado em cada gatilho. A
troca de mês recalcula, no dia seguinte, a carteira PJ da assessoria em lotes, de forma síncrona no agendamento diário
(dívida: levar para a fila de jobs por assessoria, ADR 0004, e disparar pela ativação ou descarte do mês, se o volume
pedir). Entre a ativação do mês e a automática do mês novo, o estado acompanha a ficha (que também muda nesse
intervalo): o histórico pode registrar ida e volta com o gatilho `REGISTRY_RECONCILIATION`, que o indicador de
cumprimento precisa tratar. O estado e o histórico seguem a
finalidade, a base legal e a guarda das verificações: entram no pedido de acesso do titular e são apagados na
anonimização. Com a base legal retirada, o estado fica guardado e não é lido pelos consumidores (decisão 2052).

**Adendo (11/12/2026, F2.3c-2 parte 1; decisões 2059 e 2063; [ADR 0023](0023-fila-restrita-pela-situacao-da-empresa.md)).**
O item 7 se concretizou assim no `collection`:

- **Leitura sem a permissão do ator, com chamadores presos**: a porta `CompanyQualificationSegmentationQueries.statusOf`
  aplica o escopo da assessoria (RLS) e a base legal, mas não exige `DEBTOR_QUALIFY_VIEW` de quem disparou o comando,
  porque o roteamento roda também nas ações de quem não vê a qualificação. Em troca, o `ArchitectureTest` limita quem
  chama a leitura no `collection` (`CaseSynchronizer`, `CaseSweepJob` e `CollectionReactions`) e o resumo nunca sai do
  módulo: nenhuma resposta, evento, log ou métrica o carrega.
- **Cópia do resumo no caso** (`debtor_company_status`): o roteamento lê a cópia, que é atualizada pelo evento só com
  o id (`DebtorQualificationChanged`), relida por `statusOf` sob a trava do devedor, conferida na varredura e na
  abertura do caso, e apagada no encerramento, na anonimização e na perda da disponibilidade. Evento atrasado não
  muda nada, porque a cópia vem sempre da releitura.
- **"Esperam a primeira conferência diária"** virou o marcador `states_reconciled_at` (`V0336`): zerado ao registrar ou
  retirar a base legal e gravado só por uma conferência completa que começou depois do registro. Antes dele, a
  disponibilidade do critério é "aguardando a conferência" e nenhum caso é roteado pela situação.
