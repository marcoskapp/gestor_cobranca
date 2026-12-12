# Qualificação do devedor pessoa jurídica (situação da empresa)

Pedido do responsável (02/12/2026): qualificar o devedor com dados públicos para saber se ele existe, opera e está
posicionado no mercado, e enriquecer o cadastro com o que for útil à cobrança. Escopo, fontes e fases aprovados pelo
responsável em 02/12/2026 (decisões 1760–1767). Este documento é a regra de produto; o desenho técnico de cada fase
entra em `docs/tecnico/desenho/` quando a fase for construída.

## 1. Para que serve — e para que não serve

| Uso permitido | Uso proibido |
| --- | --- |
| Mostrar na ficha do devedor PJ a situação da empresa, com fonte e data de cada verificação | Entrar no score de propensão, como dado ou aproximação ([score-propensao.md](score-propensao.md) §4) |
| Sugerir devolução do título ou o marcador de insolvência quando a empresa está baixada, inapta ou em recuperação judicial — uma pessoa decide, com motivo | Recusar, devolver ou encerrar caso automaticamente |
| Critério explícito de fila ou segmento ("situação da empresa"), escolhido por quem monta a fila | Definir desconto, parcelas, entrada ou outra condição de negociação |
| Conferir endereço e telefone comercial antes de contatar (manual; a conferência automática ficou fora da F2, decisão 1769) | Mudar o regime de cobrança (consumidor × empresarial) por inferência ([cobranca-b2b.md](../tecnico/desenho/cobranca-b2b.md) §1) |
| Considerar a situação cadastral na viabilidade jurídica, como sugestão | Mostrar ao credor a situação por devedor (só o agregado da carteira, §7) |

## 2. Quem é qualificado

* **Só pessoa jurídica.** MEI e empresário individual são tratados como pessoa física em tudo que é dado pessoal: deles
  entra apenas a situação cadastral do CNPJ, nunca presença digital ou reputação.
* **Pessoa física não é qualificada.** Para ela vale só a atualização de contatos por bureau contratado (§5, F4).
* Titular eliminado a pedido ou anonimizado **nunca** é consultado; os registros dele são apagados na anonimização.

## 3. Fora do escopo (decisão 1760)

| Item | Motivo |
| --- | --- |
| Redes sociais de pessoa física (Instagram, Facebook, LinkedIn pessoal), inclusive de sócios e representantes | Dado publicado não autoriza outro uso (LGPD art. 7º §3º–4º); excede o necessário; expõe família, empregador e rede de contatos (CDC arts. 42 e 71); pode revelar dado sensível e contornar o controle de vulnerabilidade |
| Leitura automática de páginas (raspagem) de qualquer fonte | Proibida pelos termos de uso das plataformas; risco de bloqueio do endereço de saída compartilhado com Pix e mensageria |
| Busca do devedor pelo nome | Homônimo leva a contato com a pessoa errada. Vínculo só por chave forte: CNPJ exato ou CPF consultado em bureau contratado |
| Nota numérica de "idoneidade" | Julgamento opaco sobre o titular. A situação da empresa é uma lista de verificações explicáveis (§4) |

## 4. Situação da empresa (critério de qualificação, decisão 1765)

Não há nota. A ficha mostra **verificações**, cada uma com resultado, fonte e data, e um resumo calculado por regra fixa:

| Verificação | Fonte (fase) | Resultado |
| --- | --- | --- |
| Situação cadastral | Receita Federal (F1 manual, F2 automática) | ativa · baixada · inapta · suspensa · nula |
| Recuperação judicial ou falência | **só lê** o marcador de insolvência do devedor ([cobranca-b2b.md](../tecnico/desenho/cobranca-b2b.md) §7) | sim · não informado |
| Endereço conferido | Perfil da Empresa no Google, comprovante da Receita (F1 manual, F3); conferência automática pela Receita fora da F2 (decisão 1769) | confere · diverge · não encontrado |
| Telefone comercial conferido | Perfil da Empresa no Google, site da empresa, comprovante da Receita (F1 manual, F3); automática fora da F2 | confere · diverge · não encontrado |
| Presença comercial | site, página da empresa em rede social, Perfil da Empresa no Google (F1 manual, F3) | encontrada · fechada permanentemente · não encontrada |
| Reputação | Reclame Aqui ou equivalente (F1 manual, F3) | registrada (nota e volume) · não encontrada |
| Tempo de abertura | Receita (F2; não para pessoa natural) | data de abertura (só informativa) |

**Resumo** (regra fixa, mostrada com o motivo):

* **Com alerta** — situação cadastral diferente de ativa, recuperação judicial ou falência, ou presença "fechada
  permanentemente". Gera a sugestão do §1 para revisão humana.
* **Verificada** — situação ativa e ao menos uma verificação de endereço ou telefone que confere, sem alerta.
* **Verificação parcial** — há verificações, mas nenhuma das condições acima.
* **Não verificada** — nenhuma verificação registrada.

Vale a verificação mais recente de cada tipo pela data do fato; no empate, a manual (decisão 1772). Divergência ou "não encontrado" **não é alerta**: empresa pequena pode não ter presença na internet. A verificação vale
por 180 dias; depois o resumo volta a mostrar "verificação vencida" ao lado do resultado.

**Recuperação judicial ou falência** não é registrada aqui: quem a encontra (na consulta processual da F1 ou na
situação da Receita na F2) é levado direto ao registro do marcador de insolvência, que suspende a cobrança e continua
sendo decisão de uma pessoa com motivo. Assim o fato fica num lugar só e a cobrança não segue enquanto uma sugestão
espera revisão.

**MEI e empresário individual**: o resumo considera só a situação cadastral (no máximo "verificação parcial" ou "com
alerta"); nome empresarial, endereço e telefone da Receita não são copiados, porque costumam ser dados pessoais.

## 5. Fases

| Fase | O que entrega | Depende de |
| --- | --- | --- |
| **F0** | Este documento, decisões 1760–1766, issues de aprovação (#38, #39, #40) e decisões da #31 | — (concluída em 02/12/2026) |
| **F1** | Verificação pública **manual** na ficha do devedor PJ: o operador consulta as fontes no próprio navegador e registra fonte (lista fechada), data, resultado e observação curta; resumo do §4; auditoria; apagamento na anonimização. A verificação não se edita nem se apaga: uma nova do mesmo tipo passa a valer, e o histórico fica | nada (sem custo); construída em 02/12/2026 ([debt.md](../tecnico/desenho/debt.md) §17) |
| **F2** | **F2.1 construída** (base de referência, job mensal e consulta: [companyregistry.md](../tecnico/desenho/companyregistry.md); decisões 1830–1836); **F2.2a construída** em 05/12/2026 (verificação automática sob demanda, na carga e mensal, precedência com divergência, MEI e verificações no pedido de acesso do titular: [debt.md](../tecnico/desenho/debt.md) §17.1; decisões 1837–1845); **F2.2b construída** em 07/12/2026 (alertas da Receita como pendência prioritária, com filial de matriz ativa só para conferência: [debt.md](../tecnico/desenho/debt.md) §17.2; decisões 1847–1849); F2.3 em construção, na ordem decidida pelo responsável em 08/12/2026 (decisão 1966): tela "Base do CNPJ" da plataforma, indicadores PF/PJ e de alertas, estado guardado da qualificação (**F2.3c-1 construída** em 09/12/2026: resumo de cada empresa guardado e recalculado a cada verificação, mudança de insolvência e troca de mês, com histórico das mudanças; [debt.md](../tecnico/desenho/debt.md) §17.3, [ADR 0021](../arquitetura/adr/0021-estado-guardado-da-qualificacao-pj.md), decisões 2050–2058); **F2.3c-2 parte 1 construída** em 11/12/2026: fila pela situação da empresa, oculta a quem não pode ver a situação ([collection.md](../tecnico/desenho/collection.md) §3.1, decisões 2059–2064); segmento e campanha (parte 2), distribuição e cumprimento, agregado no portal do credor; o lote (`DEBTOR_QUALIFY_BATCH`) fica para a F3/F4. Consulta automática da situação cadastral pela base aberta do CNPJ ([ADR 0014](../arquitetura/adr/0014-base-aberta-do-cnpj-em-tabela-global-de-referencia.md)): só situação (data e motivo), situação especial, natureza jurídica, data de abertura e CNAE — de pessoa natural, só situação e natureza (decisão 1769); na carga, sob demanda, ao registrar a base legal e na requalificação mensal da carteira ativa (o lote `DEBTOR_QUALIFY_BATCH` ficou para a F3/F4, decisão 1966); reconhecimento de MEI e empresário individual; precedência e pendência prioritária para revisão humana (decisão 1772); critério de fila/segmento; corte PF/PJ nos indicadores; agregado no portal do credor com piso de 10 empresas (decisão 1773); verificações de pessoa natural no pedido de acesso do titular. Endereço, telefone e quadro de sócios ficam fora | CNPJ alfanumérico aceito no sistema (issue #41, decisão 1771, pré-requisito); ADR 0014 |
| **F3** | Perfil da Empresa no Google e reputação por API oficial ou parceria | issues #38 e #39 |
| **F4** | Atualização de contatos por bureau (PF e PJ): contato novo entra **não confirmado** e fora da régua até ser confirmado | issue #40 |

**Fontes da F1** (lista fechada): comprovante de CNPJ da Receita Federal; Perfil da Empresa no Google; site da empresa;
página da empresa no LinkedIn, Instagram ou Facebook (nunca perfil de pessoa); Reclame Aqui; junta comercial; consulta
processual (recuperação judicial ou falência, que leva ao marcador de insolvência, §4). A observação é curta e não leva
dado de pessoa física.

## 6. Quem faz o quê

| Permissão (nova) | O que permite | Perfis padrão |
| --- | --- | --- |
| `DEBTOR_QUALIFY` | registrar verificação (F1) e disparar consulta individual (F2–F4) | Operador, Supervisor, Analista de carteiras, Jurídico |
| `DEBTOR_QUALIFY_BATCH` | disparar consulta em lote (F3–F4, quando houver provedor pago; adiado da F2 pela decisão 1966), dentro do limite e do orçamento da assessoria | Gestor, Analista de carteiras |
| `DEBTOR_QUALIFY_VIEW` | ver as verificações e o resumo; acesso registrado no log de dado sensível | quem já vê o devedor |
| `DEBTOR_QUALIFY_MANAGE` | base legal, fontes ligadas, limites e orçamento de consultas | Compliance, Administrador |

Tudo continua sujeito ao escopo por credor.

## 7. O que o credor vê (decisão 1762)

No portal do credor, só o **agregado da carteira**: quantas empresas devedoras estão ativas, baixadas, inaptas, em
recuperação judicial ou não verificadas. Nunca a situação, o contato ou a verificação de um devedor específico — isso
segue [portal-credor.md](portal-credor.md) §4 ("Nunca mostra"), que ganha a linha da qualificação na F2. Também na
F2 (decisão 1773): o agregado só aparece com 10 ou mais empresas devedoras na carteira; situações com 1 ou 2
empresas entram em "outras situações"; atualização no máximo diária — para que uma carteira com poucas empresas não
revele a situação de cada uma.

## 8. LGPD (decisão 1766)

* **Base legal antes do uso.** Como no score, a qualificação só funciona depois que a assessoria registra a base legal
  da finalidade "qualificação do devedor": proteção do crédito (art. 7º X) ou legítimo interesse (art. 7º IX, com a
  referência da avaliação). Sem registro, a ação fica oculta.
* **Roteiro da avaliação de legítimo interesse** (a assessoria preenche e guarda a referência):
  1. Finalidade: cobrar a pessoa certa e não gastar contato com empresa inexistente.
  2. Necessidade: só os dados do §4; nada de rede social de pessoa, nada de busca por nome.
  3. Expectativa do titular: dado cadastral e comercial que a própria empresa torna público para negociar.
  4. Salvaguardas: revisão humana de toda sugestão, fora do score, credor só com agregado, prazo de guarda, apagamento
     na anonimização.
* **Relatório de impacto (RIPD)**: a assessoria registra, além do acima, os operadores de dados (provedores das fases
  F2–F4, quando aprovados) e o país de processamento.
* **Sócios e representantes** são pessoas naturais: o quadro de sócios fica fora da F2 (decisão 1769). Se voltar,
  guarda-se só o nome, por carga filtrada por assessoria, para sugerir representante que o operador confirma (nunca
  cadastro automático), e nada é propagado a outros devedores.
* **Resumo guardado** (F2.3c-1, decisões 2050–2053): o resumo da empresa e o histórico das mudanças seguem a guarda
  das verificações, entram no pedido de acesso do titular ("resumoDaQualificacao") e são apagados na anonimização; com a
  base legal retirada ficam guardados e não são usados na fila, nos indicadores nem no portal. Filtrar fila ou segmento
  pela situação exige a permissão de ver a qualificação. A situação só vale como critério depois da base legal registrada
  e da conferência diária seguinte (decisão 2059); sem a permissão, a fila pela situação fica oculta (decisão 2060).
* **Guarda**: mesmo prazo dos dados do devedor; apagado na anonimização. A verificação de empresa não é dado pessoal;
  a exceção é o MEI e o empresário individual, que o sistema só reconhece com a natureza jurídica vinda da Receita
  (F2). Até lá, o manual orienta o operador a não registrar observação sobre a pessoa, e o pedido de acesso do titular
  passa a incluir as verificações junto com a F2 (decisão 1767).
* **Base aberta do CNPJ (F2):** a plataforma é controladora de uma base pública reduzida ao mínimo (ADR 0014, decisões
  1769–1770), com finalidade única (verificar a situação cadastral do devedor), só o mês atual e o anterior e nenhum
  registro de quem consultou o quê. Os arquivos brutos ficam no S3 por até 70 dias, privados e cifrados. Registro no
  RIPD da plataforma.
* **Explicação**: todo resumo mostra as verificações e a regra que o produziu; o titular pode pedir revisão.

## 9. Indicadores (a incluir em [indicadores.md](indicadores.md) com a F2)

Construídos na F2.3b-1 (08/12/2026; [indicadores.md](indicadores.md) §11): painel "Alertas da Receita" (em aberto,
abertos, tratados, dispensa, tempo até tratar) e tentativas de contato com alerta aberto. Os demais seguem a ordem da
decisão 1983: corte PF/PJ e dias até a saída da cobrança (F2.3b-2); dias até a devolução ao credor, por título, para a assessoria
(F2.3b-4, decisão 1997, com a data da devolução da decisão 2021; o lado do credor vem com o agregado do portal,
decisão 1998); contato efetivo com e sem alerta (F2.3b-3, decisão 1996); cumprimento por resumo depois do estado guardado; ações judiciais sem patrimônio dependem de um
campo que não existe.

| Indicador | Para quem |
| --- | --- |
| Dias até a devolução de título de empresa baixada ou inapta | Credor e assessoria |
| Tentativas de contato gastas em empresa com alerta | Assessoria |
| Contato com a pessoa certa (CPC) em PJ, com e sem alerta da Receita aberto (decisão 1996; antes e depois da verificação por empresa não será feito) | Assessoria |
| **Taxa de cumprimento de acordos com PJ** por resumo de situação (não só o fechamento) | Assessoria |
| Ações judiciais sem patrimônio localizado, por situação cadastral | Jurídico |

## 10. Segurança (requisitos de aceite das fases com consulta externa)

Avaliação preventiva do `engenheiro-seguranca` (02/12/2026); risco R-13 em
[seguranca-riscos.md](../tecnico/seguranca-riscos.md) até as fases serem construídas.

* **Saída para a internet**: adaptador por provedor com lista fixa de hosts na configuração; só HTTPS, sem seguir
  redirecionamento, endereço resolvido conferido contra faixas internas no momento da conexão; nunca seguir link vindo
  do resultado.
* **O que sai na consulta**: PJ só o CNPJ; CPF só para bureau contratado, fora da URL e dos logs; nunca nome do credor,
  valor, carteira ou assessoria.
* **Isolamento**: resultado por assessoria com RLS; dado público da Receita só pode ser compartilhado se não revelar que
  outra assessoria consultou o mesmo CNPJ.
* **Uso e custo**: permissão própria, auditoria de cada consulta, limite por assessoria e orçamento mensal com corte.
* **IA** (se usada na F3): só resume e classifica, com formato fixo e lista fechada de rótulos, sem nenhuma ação
  disponível ao modelo, conteúdo externo tratado como dado e revisão humana antes de alimentar filas ou segmentos.
