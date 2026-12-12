import { ScreenGuide } from '../onboarding.models';

/**
 * Telas acompanhadas pelo onboarding. Ao publicar mudança relevante em uma tela: incremente
 * `version` e acrescente um item em `changes` com a mesma versão (o usuário que já conhecia a
 * tela vê o destaque das novidades uma vez).
 */
export const SCREENS: readonly ScreenGuide[] = [
  {
    key: 'app.home',
    version: 4,
    path: '/',
    changes: [
      { version: 2, items: ['Indicadores da operação na página inicial, com atalho para os painéis.'] },
      {
        version: 3,
        items: [
          '"Seu dia": "Próximo caso" (Alt + N), casos com você, retornos de hoje, promessas vencendo e o seu resultado do dia; para o supervisor, as equipes e as filas.',
          'Sem o "Acesso rápido" (o menu já leva a todas as telas) e sem avisos repetidos: o aviso de verificação em duas etapas e o convite do tour só aparecem quando os primeiros passos não os trazem.',
        ],
      },
      { version: 4, items: ['Em "Operação", a fila pendente e o recuperado em 30 dias levam à lista que forma o número (Casos e Razão de comissão), quando o seu perfil abre essas listas.'] },
    ],
  },
  {
    key: 'analytics.operational',
    version: 8,
    path: '/paineis',
    tourId: 'analytics.operational',
    changes: [
      { version: 2, items: ['Ícone "i" ao lado de cada indicador: o que é o número, como é calculado e como usar na decisão, ao passar o mouse, tocar ou com Tab.', 'Tour desta tela refeito: cada passo mostra um indicador e o que fazer quando ele sobe ou cai.'] },
      { version: 3, items: ['Abas sem ícones; no celular, os filtros ficam no botão "Filtros" e os indicadores aparecem logo no início da tela.'] },
      { version: 4, items: ['Os painéis saíram das abas e ficam só no menu, em Painéis; o período escolhido acompanha você de um painel para outro.'] },
      { version: 5, items: ['Números sublinhados levam à lista que forma o número, com o mesmo credor, carteira e período (ex.: casos em aberto → Casos; recuperado → Razão de comissão). Sem a lista no seu perfil, ou com um recorte que a lista não tem, o número fica só como texto.'] },
      { version: 6, items: ['Gráficos com muitos itens mostram os primeiros e a barra "Outros" com a soma do resto; "Ver todos" abre a lista completa no próprio cartão, com busca e ordenação.', 'Clicar numa barra filtra o painel por aquele item; o chip acima dos cartões e o "voltar" desfazem.'] },
      { version: 7, items: ['"Carteira por credor" mostra os 5 maiores credores e a barra "Outros"; "Ver todos" continua abrindo a lista completa.'] },
      { version: 8, items: ['Filtro "Tipo de pessoa": pessoa física (CPF) ou pessoa jurídica (CNPJ, inclui MEI). O cartão "Carteira por tipo de pessoa" mostra a carteira e o vencido de cada tipo; clicar numa barra filtra o painel ("Não informado" não filtra). Com o filtro, os números não abrem a lista de casos, que não separa PF e PJ.'] },
    ],
  },
  {
    key: 'analytics.recovery',
    version: 5,
    path: '/paineis/recuperacao',
    tourId: 'analytics.recovery',
    changes: [
      { version: 2, items: ['Ícone "i" ao lado de cada indicador: o que é o número, como é calculado e como usar na decisão, ao passar o mouse, tocar ou com Tab.', 'Tour desta tela refeito: cada passo mostra um indicador e o que fazer quando ele sobe ou cai.'] },
      { version: 3, items: ['Abas sem ícones; no celular, os filtros ficam no botão "Filtros" e os indicadores aparecem logo no início da tela.'] },
      { version: 4, items: ['Recuperado, estornos e cada linha por credor, carteira, mês, semana ou dia levam ao Razão de comissão com o mesmo período e recorte (recebimentos, estornos ou os dois). Com filtro de pessoa ou canal não há link: o razão não tem esses recortes.'] },
      { version: 5, items: ['Filtro "Tipo de pessoa": pessoa física (CPF) ou pessoa jurídica (CNPJ, inclui MEI), e o agrupamento por tipo de pessoa. A taxa de recuperação e a comissão por real recuperado não se aplicam a esse recorte, e os números não abrem o razão.'] },
    ],
  },
  {
    key: 'analytics.conversion',
    version: 5,
    path: '/paineis/conversao',
    tourId: 'analytics.conversion',
    changes: [
      { version: 2, items: ['Ícone "i" ao lado de cada indicador: o que é o número, como é calculado e como usar na decisão, ao passar o mouse, tocar ou com Tab.', 'Tour desta tela refeito: cada passo mostra um indicador e o que fazer quando ele sobe ou cai.'] },
      { version: 3, items: ['Abas sem ícones; no celular, os filtros ficam no botão "Filtros" e os indicadores aparecem logo no início da tela.'] },
      { version: 4, items: ['Gráficos com muitos itens mostram os primeiros e a barra "Outros" com a soma do resto; "Ver todos" abre a lista completa no próprio cartão, com busca e ordenação.', 'Clicar numa barra filtra o painel por aquele item; o chip acima dos cartões e o "voltar" desfazem.', 'Tabelas longas mostram 25 linhas por vez, com "Mostrar mais".'] },
      { version: 5, items: ['Filtro "Tipo de pessoa": pessoa física (CPF) ou pessoa jurídica (CNPJ, inclui MEI), e o agrupamento por tipo de pessoa: funil, safra, quebra precoce e pago sobre acordado de cada grupo.'] },
    ],
  },
  {
    key: 'analytics.productivity',
    version: 4,
    path: '/paineis/produtividade',
    tourId: 'analytics.productivity',
    changes: [
      { version: 2, items: ['Ícone "i" ao lado de cada indicador: o que é o número, como é calculado e como usar na decisão, ao passar o mouse, tocar ou com Tab.', 'Tour desta tela refeito: cada passo mostra um indicador e o que fazer quando ele sobe ou cai.'] },
      { version: 3, items: ['Abas sem ícones; no celular, os filtros ficam no botão "Filtros" e os indicadores aparecem logo no início da tela.'] },
      { version: 4, items: ['Gráficos com muitos itens mostram os primeiros e a barra "Outros" com a soma do resto; "Ver todos" abre a lista completa no próprio cartão, com busca e ordenação.', 'Clicar numa barra filtra o painel por aquele item; o chip acima dos cartões e o "voltar" desfazem.', 'Tabelas longas mostram 25 linhas por vez, com "Mostrar mais".'] },
    ],
  },
  {
    key: 'analytics.disputes',
    version: 3,
    path: '/paineis/contestacoes',
    tourId: 'analytics.disputes',
    changes: [
      { version: 2, items: ['Abas sem ícones; no celular, os filtros ficam no botão "Filtros" e os indicadores aparecem logo no início da tela.'] },
      { version: 3, items: ['Com o período até hoje, "Em aberto agora" e o número em aberto de cada credor levam à fila de contestações filtrada.'] },
    ],
  },
  {
    key: 'analytics.company-alerts',
    version: 4,
    path: '/paineis/alertas-receita',
    tourId: 'analytics.company-alerts',
    changes: [
      { version: 4, items: ['"Tempo médio até a devolução": quantos dias os títulos de empresa com CNPJ baixado ou inapto levaram para voltar ao credor depois do alerta.'] },
      { version: 3, items: ['"Contato efetivo com alerta": em quantas tentativas com empresa a pessoa certa foi encontrada, com alerta da Receita aberto e, no detalhe, sem alerta.'] },
      { version: 2, items: ['"Tempo médio até sair da cobrança": quanto tempo as empresas com CNPJ baixado ou inapto levaram para sair da cobrança depois do alerta.'] },
    ],
  },
  {
    key: 'analytics.reliability',
    version: 5,
    path: '/paineis/confiabilidade',
    tourId: 'analytics.reliability',
    changes: [
      { version: 2, items: ['Ícone "i" ao lado de cada indicador: o que é o número, como é calculado e como usar na decisão, ao passar o mouse, tocar ou com Tab.', 'Tour desta tela refeito: cada passo mostra um indicador e o que fazer quando ele sobe ou cai.'] },
      { version: 3, items: ['Abas sem ícones; no celular, os filtros ficam no botão "Filtros" e os indicadores aparecem logo no início da tela.'] },
      { version: 4, items: ['Divergências em aberto, abertas no período e por tipo levam à lista de divergências com o mesmo credor e período.'] },
      { version: 5, items: ['Gráficos com muitos itens mostram os primeiros e a barra "Outros" com a soma do resto; "Ver todos" abre a lista completa no próprio cartão, com busca e ordenação.'] },
    ],
  },
  {
    key: 'analytics.margin',
    version: 5,
    path: '/paineis/margem',
    tourId: 'analytics.margin',
    changes: [
      { version: 2, items: ['Base "Conciliado com a fatura", coluna "Tendência" dos últimos 6 meses e mapa das carteiras por margem e volume recuperado.'] },
      { version: 3, items: ['Busca por credor ou carteira na tabela; a carteira encontrada abre o credor já expandido.', 'Tabelas longas mostram 25 linhas por vez, com "Mostrar mais".'] },
      {
        version: 4,
        items: [
          'Tabela "Margem por credor e carteira" mais curta: receita, custo total, margem líquida e tendência dos 10 primeiros credores, com "Outros" somando o resto.',
          '"Relatório completo" abre em nova aba, com os mesmos filtros, todas as colunas, o custo por categoria, a busca e "Mostrar mais".',
        ],
      },
      { version: 5, items: ['Ao abrir um credor, as carteiras aparecem como um grupo dele: recuadas, sombreadas, com ícone de pasta e a linha que as liga ao credor. Abra pelo nome do credor.'] },
    ],
  },
  {
    key: 'analytics.margin-report',
    version: 2,
    path: '/paineis/margem/relatorio',
    tourId: 'analytics.margin-report',
    changes: [
      {
        version: 2,
        items: [
          'As carteiras abertas aparecem como um grupo do credor: recuadas, sombreadas, com ícone de pasta e a linha que as liga ao credor.',
          'Clique no nome do credor para abrir as carteiras; "Abrir todas as carteiras" abre as de todos os credores na tela.',
        ],
      },
    ],
  },
  { key: 'scoring.models', version: 1, path: '/score/modelos', tourId: 'scoring.models' },
  {
    key: 'scoring.model',
    version: 3,
    path: '/score/modelos/:id',
    tourId: 'scoring.model',
    changes: [
      { version: 2, items: ['Ícone "i" ao lado de cada indicador: o que é o número, como é calculado e como usar na decisão, ao passar o mouse, tocar ou com Tab.'] },
      { version: 3, items: ['"Rejeitar modelo" foi para o menu "Mais ações" (⋯), separado das demais ações; a confirmação com motivo continua.'] },
    ],
  },
  { key: 'scoring.runs', version: 1, path: '/score/execucoes' },
  { key: 'scoring.run', version: 1, path: '/score/execucoes/:id' },
  {
    key: 'scoring.monitoring',
    version: 2,
    path: '/score/monitoramento',
    tourId: 'scoring.monitoring',
    changes: [{ version: 2, items: ['Ícone "i" ao lado de cada indicador: o que é o número, como é calculado e como usar na decisão, ao passar o mouse, tocar ou com Tab.', 'Tour desta tela refeito: cada passo mostra um indicador e o que fazer quando ele sobe ou cai.'] }],
  },
  { key: 'scoring.contact', version: 1, path: '/score/contato', tourId: 'scoring.contact' },
  { key: 'scoring.transparency', version: 1, path: '/score/transparencia' },
  { key: 'scoring.settings', version: 1, path: '/score/parametros', tourId: 'scoring.settings' },
  {
    key: 'admin.users',
    version: 2,
    path: '/admin/usuarios',
    tourId: 'admin.users',
    changes: [
      {
        version: 2,
        items: [
          'Novo usuário sem a permissão de consultar credores: o seletor de credores não aparece e o usuário é criado sem credores (ou com todos, se você tiver todos); o escopo é definido depois, no detalhe do usuário.',
        ],
      },
    ],
  },
  {
    key: 'admin.user-detail',
    version: 4,
    path: '/admin/usuarios/:id',
    changes: [
      { version: 2, items: ['Sem a permissão de consultar credores, o escopo mostra só quantos credores a pessoa acessa e a ação "Alterar escopo de credores" não aparece.'] },
      {
        version: 3,
        items: ['"Alterar escopo de credores": a opção "Acesso a todos os credores" aparece só para quem tem todos; se o usuário já tem todos, ela fica marcada e só quem tem todos pode retirá-la.'],
      },
      { version: 4, items: ['As ações da conta (perfis, escopo, links, MFA, sessões e desativar) ficam no menu "Mais ações" (⋯); desativar fica por último, separado.'] },
    ],
  },
  { key: 'admin.roles', version: 1, path: '/admin/perfis', tourId: 'admin.roles' },
  { key: 'admin.teams', version: 1, path: '/admin/equipes', tourId: 'admin.teams' },
  { key: 'admin.units', version: 1, path: '/admin/unidades' },
  {
    key: 'debt.debtors',
    version: 5,
    path: '/devedores',
    tourId: 'debt.debtors',
    changes: [
      { version: 2, items: ['Empresas mostram o nome fantasia e se são matriz ou filial; "Outras unidades da empresa", na ficha, abre a lista só com as unidades da mesma empresa.'] },
      {
        version: 3,
        items: [
          'Filtro "Com contato novo": devedores que receberam telefone, e-mail ou endereço numa nova carga e ainda não foram tentados por ele.',
          'Aberta pelo relatório da importação, a lista mostra os devedores que receberam contato novo naquela carga; "Ver todos os devedores" sai do filtro.',
        ],
      },
      { version: 4, items: ['Abaixo do filtro "Com contato novo", o atalho "Ajustar o prazo do selo “Novo”" abre a seção Contatos recebidos das Configurações (para quem edita devedores).'] },
      {
        version: 5,
        items: [
          'CNPJ com letras (novo formato da Receita Federal): a busca encontra a empresa pelo CNPJ completo, com letras e números; incompleto ou com algum caractere errado, a lista avisa e não busca.',
          'Em "Cadastrar devedor", o campo CPF ou CNPJ aceita as letras do CNPJ e as mostra em maiúsculas.',
        ],
      },
    ],
  },
  {
    key: 'debt.debtor-detail',
    version: 16,
    path: '/devedores/:id',
    tourId: 'debt.debtor-detail',
    changes: [
      { version: 2, items: ['Nova restrição de contato: o campo Credor lista só os credores do devedor, pedido do devedor e descadastro começam valendo para todos os credores e o quadro "Alcance" resume o que será bloqueado antes de salvar.'] },
      { version: 3, items: ['O dossiê de contato passou para o menu "Mais ações" (⋯) no cabeçalho da ficha.'] },
      {
        version: 4,
        items: [
          '"Abrir caso" e "Simular" no cabeçalho: com um caso em cobrança, vão direto; com vários, você escolhe o credor e a carteira.',
          'Aba "Interações": os contatos mais recentes de todos os casos do devedor, do mais recente ao mais antigo.',
          'Cartão "Relacionados" com os registros ligados a este que o seu perfil pode abrir: casos, acordos, pagamentos, contestações, casos jurídicos e conversas.',
          'O envio do link do portal passou para o menu "Mais ações" (⋯); a lista de títulos filtrada pelo devedor fica em "Relacionados".',
        ],
      },
      { version: 5, items: ['Selo de vulnerabilidade no cabeçalho quando o devedor tem marcador ativo (a categoria só aparece para quem pode vê-la).'] },
      { version: 6, items: ['Para quem atende titulares, "Relacionados" mostra as solicitações LGPD do devedor; "Ver todas" abre a fila filtrada pelo titular.'] },
      {
        version: 7,
        items: [
          'Empresa em recuperação judicial ou falência: registre o processo (com motivo), convole em falência e encerre na própria ficha. Enquanto estiver em curso, a cobrança da empresa fica suspensa em todos os credores e o aviso leva ao caso jurídico.',
          'Atenção especial: para empresa, só "Outra situação"; superendividamento só aparece quando há dívida em carteira de consumo.',
        ],
      },
      { version: 8, items: ['Aba "Contatos": cartão "Melhor forma de contato" (para quem vê o score), com o canal preferido e os contatos pela taxa de atendimento ou resposta, a confiança e o melhor horário.'] },
      {
        version: 9,
        items: [
          'Empresas: nome fantasia, matriz ou filial e o atalho "Outras unidades da empresa" (mesma raiz do CNPJ).',
          'Contatos com a pessoa com quem se fala e o papel dela, por exemplo "A*** (Financeiro) · decide"; o nome completo aparece ao exibir o contato.',
          'Aba "Representantes" nas empresas: quem pode negociar pela empresa (sócio administrador, procurador), com validade e evidência.',
        ],
      },
      { version: 10, items: ['Contatos: o telefone, e-mail ou endereço recebido numa nova carga para um devedor que já existia mostra o selo "Novo" até a primeira tentativa (depois, "Novo · atendeu" ou "Novo · sem resposta" até o fim do prazo). A dica diz a data da carga e quando o credor confirmou o contato.'] },
      { version: 11, items: ['Aba "Acordos": resumo de todos os acordos do devedor (acordos, em vigor, cumprimento e total pago) e cada acordo com o credor, a situação e as parcelas; o link abre o acordo numa aba nova.', 'Empresa: a recuperação judicial, extrajudicial ou falência aparece no selo de atenção especial, e "Marcar atenção especial" oferece essas situações a quem pode registrar o processo.', 'Aberta pela estação, as listas que não cabem no painel viram linhas com o resumo e "Mais detalhes", sem rolagem lateral.'] },
      { version: 12, items: ['Títulos com parte paga diretamente ao credor mostram o selo "Pago ao credor".'] },
      { version: 13, items: ['Selo "Estorno em conferência" na aba Títulos: um pagamento informado como recebido pelo credor foi estornado e a cobrança desse credor fica parada até o financeiro conferir com o credor.'] },
      {
        version: 14,
        items: [
          'Empresas: bloco "Situação da empresa" com o resumo e o motivo (com alerta, verificada, verificação parcial ou não verificada) e as verificações públicas, cada uma com resultado, fonte e data. O histórico abre em "Histórico de verificações".',
          '"Registrar verificação" (ou "Registrar" na linha do tipo): consulte a fonte no seu navegador e registre a fonte, o resultado e a data (hoje já vem preenchido). Recuperação judicial ou falência: "Registrar o processo".',
        ],
      },
      {
        version: 15,
        items: [
          'Situação da empresa: "Consultar a Receita" traz a situação do CNPJ da base da Receita do mês, com a situação especial (como recuperação judicial), a data de abertura e a atividade principal. A carteira em cobrança também é consultada todo mês, sem ninguém clicar.',
          'Se o registro manual mais recente disser uma situação e a Receita disser outra, o bloco avisa e as duas contam no resumo. Empresário individual ou MEI: só a situação cadastral aparece e pode ser registrada.',
        ],
      },
      {
        version: 16,
        items: [
          'Alerta da Receita no bloco "Situação da empresa": CNPJ baixado, inapto, suspenso ou nulo, ou recuperação judicial ou falência, com o que fazer. Filial com a matriz ativa aparece só para conferência. Quem pode dispensa com o motivo; nada é suspenso sozinho.',
        ],
      },
    ],
  },
  {
    key: 'debt.titles',
    version: 3,
    path: '/titulos',
    tourId: 'debt.titles',
    changes: [
      { version: 2, items: ['Vindo de um lote de importação ("Títulos importados"), a lista mostra só os títulos daquela carga; o filtro some no × ao lado.'] },
      { version: 3, items: ['Selo "Pago ao credor" no título com parte paga diretamente ao credor, sem passar pela assessoria, e o filtro "Recebimento" para listar só esses títulos.'] },
    ],
  },
  // "correções de valor" antes do detalhe (":id" casaria o caminho)
  {
    key: 'debt.title-amounts',
    version: 4,
    path: '/titulos/correcoes-de-valor',
    tourId: 'debt.title-amounts',
    changes: [
      {
        version: 2,
        items: [
          'Aumentar o limite agora fica proposto até outra pessoa com permissão de aprovação confirmar na aba Limite; reduzir continua valendo na hora.',
          'Correção que aumenta algum componente, ou cuja soma das reduções passa do limite, vai para aprovação mesmo com o saldo final menor.',
        ],
      },
      {
        version: 3,
        items: [
          'A proposta de aumento do limite vence {{debt.proposalValidity}}: a aba Limite mostra a data; vencida, não pode mais ser confirmada e é descartada.',
          'O limite vale também por título: reduções aplicadas sem segunda pessoa no mesmo título {{debt.cumulativeWindow}} somam com a nova.',
        ],
      },
      {
        version: 4,
        items: [
          '"Para aprovar" virou uma lista com filtro de credor, saldo antes → depois e a diferença; "Revisar" abre a decisão.',
          'Na decisão: quanto o pedido passa do limite (valor e %), quem pediu × quem decide, "Aprovar e abrir a próxima" e o contador "1 de N" da mesma fila.',
        ],
      },
    ],
  },
  // decisão da fila antes do detalhe do título (":id" casaria o caminho)
  {
    key: 'debt.title-amount-approval',
    version: 2,
    path: '/titulos/correcoes-de-valor/:id',
    tourId: 'approval.decision',
    changes: [
      {
        version: 2,
        items: ['Pedido ligado a uma contestação: veja a situação dela e o que o credor autorizou (por exemplo, o valor do abatimento). Se ela foi julgada improcedente ou retirada depois do pedido, a aprovação é recusada.'],
      },
    ],
  },
  {
    key: 'debt.title-detail',
    version: 12,
    path: '/titulos/:id',
    tourId: 'debt.title-detail',
    changes: [
      {
        version: 2,
        items: [
          'Corrigir valor: novo saldo por componente com motivo e evidência; acima do limite ou em aumento do saldo, outra pessoa aprova.',
          'Aba "Correções de valor" com o histórico do título e as cargas do credor diferentes do valor corrigido, para decidir qual vale.',
        ],
      },
      {
        version: 3,
        items: ['Corrigir valor: se algum componente aumenta, ou se a soma das reduções passa do limite, a correção vai para aprovação de outra pessoa mesmo com o saldo final menor.'],
      },
      {
        version: 4,
        items: ['Corrigir valor: reduções já aplicadas sem segunda pessoa no mesmo título {{debt.cumulativeWindow}} somam com a nova; passando do limite, a prévia avisa que vai para aprovação.'],
      },
      {
        version: 5,
        items: ['Suspender, transferir, devolver ao credor e cancelar ficam no menu "Mais ações" (⋯), com o cancelamento por último e separado; para voltar à lista, use a trilha no topo.'],
      },
      { version: 6, items: ['Cartão "Relacionados" com os registros ligados a este que o seu perfil pode abrir: devedor, caso da carteira, acordos que incluem o título, contestação, caso jurídico e o lote que trouxe o título.'] },
      { version: 7, items: ['Título com parte paga diretamente ao credor: aviso com o valor, "ao credor" abaixo do total pago e, no razão, o lançamento marcado "pago ao credor". O estorno desse pagamento tira o aviso.'] },
      { version: 8, items: ['No razão, o lançamento de pagamento tem "Ver pagamento", que abre a ficha do pagamento (para quem consulta pagamentos).'] },
      { version: 9, items: ['Aviso "Estorno em conferência" no título com pagamento ao credor estornado, com "Ver pagamento" para quem vê pagamentos: não cobre este valor até a liberação.'] },
      { version: 10, items: ['Cancelar título pede o motivo padronizado (devolução do produto, pago ao credor, erro de cadastro, acordo com o credor, contestação procedente ou outro) além do detalhe; o motivo aparece ao lado da situação.'] },
      { version: 11, items: ['Título suspenso porque o credor informou o cancelamento na carga mostra o "Motivo do credor", quando informado; ao cancelar, esse motivo já vem sugerido.'] },
      { version: 12, items: ['Título suspenso pelo credor no portal: "Origem da suspensão" com a data, o motivo do credor e "Ver o pedido" (para quem trata pedidos dos credores). Ao reativar, a confirmação mostra desde quando está suspenso e o motivo.'] },
    ],
  },
  {
    key: 'collection.queue',
    version: 24,
    path: '/cobranca/fila',
    tourId: 'collection.station',
    changes: [
      { version: 2, items: ['"Posso contatar agora?": decisão do sistema por canal, com o próximo horário permitido.', 'Histórico mostra o nome de quem registrou cada interação.'] },
      { version: 3, items: ['Aba Negociação (Alt + 6): propostas em andamento e acordos do caso, com o cronograma.'] },
      { version: 4, items: ['Gerar Pix da próxima parcela do acordo (aba Negociação) ou de um título avulso (aba Títulos).'] },
      { version: 5, items: ['Ligar (Alt + L) com a decisão do porteiro por telefone antes de discar.', 'Barra de presença na telefonia (disponível, pausa com motivo) e tabulação obrigatória ao fim da chamada.'] },
      { version: 6, items: ['Tabulações com ação automática avisam o efeito antes do registro: contestação aberta (com o tipo), contato bloqueado por falecimento ou contato marcado como inválido.'] },
      {
        version: 7,
        items: [
          'Mensagem (Alt + W): contato ativo por WhatsApp, SMS ou e-mail a partir do caso, com template aprovado e a decisão do porteiro por contato antes do envio.',
          'Aba Conversas (Alt + 7): conversas do caso, abertas e encerradas, com quem atende e atalho para a caixa de entrada.',
        ],
      },
      {
        version: 8,
        items: [
          'O atendimento fica guardado por caso: abrir a ficha do devedor, o simulador ou outra tela e voltar não zera o cronômetro nem o que você digitou, e a aba ativa fica no endereço.',
          'Registro de interação no topo da coluna da direita, com o botão sempre à vista; "Posso contatar agora?" numa linha de chips (o detalhe só para os canais não liberados).',
          'Simulador e ficha do devedor abrem num painel ao lado, sem sair do caso. O acordo fecha ali mesmo: "Propor esta oferta", aceite com o canal do atendimento e formalização com a confirmação digitada, Pix e o cartão "Acordo formalizado".',
          'Abas que não cabem ficam em "Mais"; a tabela de títulos mostra sempre o saldo (o valor original fica no detalhe do saldo).',
        ],
      },
      {
        version: 9,
        items: ['O botão das abas recolhidas mostra a seta e quantas abas guarda ("Mais 3 ▾"); com uma delas aberta, mostra o nome curto dela e quantas outras há ("Agenda +2 ▾"); o nome completo aparece na dica.'],
      },
      {
        version: 10,
        items: ['Cada caso tem um endereço só: ao abrir um caso na estação, o endereço passa a ser o do caso, que você pode copiar e compartilhar; o menu continua marcando a estação.'],
      },
      { version: 11, items: ['Selo de vulnerabilidade no cabeçalho quando o devedor tem marcador ativo (a categoria só aparece para quem pode vê-la).'] },
      { version: 12, items: ['Histórico: a interação que você já avaliou mostra "Avaliado por você" com a nota no lugar de "Avaliar" (cada avaliador avalia um atendimento uma vez).'] }, { version: 13, items: ['Agendar retorno para outra pessoa: a lista mostra só quem pode trabalhar o caso.'] },
      { version: 14, items: ['Empresa em recuperação judicial ou falência: o caso fica inelegível e a ficha mostra desde quando, o processo e o atalho para o caso jurídico.'] }, { version: 15, items: ['Cartão "Melhor forma de contato" (para quem vê o score): canal preferido e os contatos do devedor pela taxa de atendimento ou resposta, com a explicação, a confiança e o melhor horário de cada um.'] },
      { version: 16, items: ['Contatos: o telefone, e-mail ou endereço recebido numa nova carga para um devedor que já existia mostra o selo "Novo" até a primeira tentativa (depois, "Novo · atendeu" ou "Novo · sem resposta" até o fim do prazo). A dica diz a data da carga e quando o credor confirmou o contato.'] },
      { version: 17, items: ['Aba "Acordos" (Alt + 8, em "Mais"): histórico de acordos do caso com resumo, situação e parcelas; cada acordo abre numa aba nova, sem interromper o atendimento. A aba Negociação mostra só os acordos em vigor.', 'Ficha do devedor no painel ao lado: contatos, títulos e demais listas em linhas com o resumo e "Mais detalhes", sem rolagem lateral.', 'Empresa: a recuperação judicial, extrajudicial ou falência aparece no selo de atenção especial do cabeçalho.'] },
      { version: 18, items: ['Mensagem (Alt + W): ao escolher o template, o primeiro nome do devedor e o nome do credor já vêm preenchidos, e a prévia acompanha o que você digita nos valores (o que ainda falta aparece entre colchetes, como [saldo]); se um valor não for aceito, o motivo aparece abaixo da prévia.'] },
      { version: 19, items: ['Aba Títulos: o título com parte paga diretamente ao credor mostra o selo "Pago ao credor" ao lado do número.'] },
      { version: 20, items: ['O aviso de pagamento em aprovação diz por onde ele foi informado: pela integração do credor, pelo credor no portal ou por um usuário.'] },
      { version: 21, items: ['Aviso "Cobrança em conferência" no caso quando um pagamento ao credor foi estornado: não cobre este valor até a liberação; os títulos retidos têm o selo "Estorno em conferência".'] },
      { version: 22, items: ['Abrir contestação: no motivo "Problema com produto ou serviço", informe o que o devedor pede (devolver, trocar, consertar ou abatimento), a nota fiscal, quando recebeu e o valor afetado; esses dados vão no pedido ao credor.'] },
      { version: 23, items: ['Cobrança suspensa pelo credor: "Ver o pedido" aparece só para quem abre o pedido, e a confirmação de "Retomar cobrança suspensa pelo credor" mostra desde quando está suspensa, o motivo do credor e o que volta a correr.'] },
      { version: 24, items: ['Fechar o acordo: antes do aceite, o devedor conhece o termo completo. Baixe o termo para apresentar no atendimento ou envie o link de leitura por e-mail ou WhatsApp; se o termo mudar no meio, o aceite é recusado e o termo é apresentado de novo.'] },
    ],
  },
  {
    key: 'collection.case',
    version: 23,
    path: '/cobranca/casos/:id',
    tourId: 'collection.station',
    changes: [
      { version: 2, items: ['"Posso contatar agora?": decisão do sistema por canal, com o próximo horário permitido.', 'Histórico mostra o nome de quem registrou cada interação.'] },
      { version: 3, items: ['Aba Negociação (Alt + 6): propostas em andamento e acordos do caso, com o cronograma.'] },
      { version: 4, items: ['Gerar Pix da próxima parcela do acordo (aba Negociação) ou de um título avulso (aba Títulos).'] },
      { version: 5, items: ['Ligar (Alt + L) com a decisão do porteiro por telefone antes de discar.', 'Barra de presença na telefonia (disponível, pausa com motivo) e tabulação obrigatória ao fim da chamada.'] },
      { version: 6, items: ['Tabulações com ação automática avisam o efeito antes do registro: contestação aberta (com o tipo), contato bloqueado por falecimento ou contato marcado como inválido.'] },
      {
        version: 7,
        items: [
          'Mensagem (Alt + W): contato ativo por WhatsApp, SMS ou e-mail a partir do caso, com template aprovado e a decisão do porteiro por contato antes do envio.',
          'Aba Conversas (Alt + 7): conversas do caso, abertas e encerradas, com quem atende e atalho para a caixa de entrada.',
        ],
      },
      {
        version: 8,
        items: [
          'O atendimento fica guardado por caso: abrir a ficha do devedor, o simulador ou outra tela e voltar não zera o cronômetro nem o que você digitou, e a aba ativa fica no endereço.',
          'Registro de interação no topo da coluna da direita, com o botão sempre à vista; "Posso contatar agora?" numa linha de chips (o detalhe só para os canais não liberados).',
          'Simulador e ficha do devedor abrem num painel ao lado, sem sair do caso. O acordo fecha ali mesmo: "Propor esta oferta", aceite com o canal do atendimento e formalização com a confirmação digitada, Pix e o cartão "Acordo formalizado".',
          'Abas que não cabem ficam em "Mais"; a tabela de títulos mostra sempre o saldo (o valor original fica no detalhe do saldo).',
        ],
      },
      {
        version: 9,
        items: ['O botão das abas recolhidas mostra a seta e quantas abas guarda ("Mais 3 ▾"); com uma delas aberta, mostra o nome curto dela e quantas outras há ("Agenda +2 ▾"); o nome completo aparece na dica.'],
      },
      {
        version: 10,
        items: [
          'Endereço único do caso: quem opera abre o caso na estação; quem só consulta (jurídico, gestor, auditoria) vê a ficha do caso sem fila, cronômetro nem registro de interação, com as ações do seu perfil em "Mais ações".',
          'Histórico: "Avaliar" em cada atendimento de outra pessoa abre a monitoria já preenchida (para quem avalia a qualidade).',
        ],
      },
      { version: 11, items: ['Selo de vulnerabilidade no cabeçalho quando o devedor tem marcador ativo (a categoria só aparece para quem pode vê-la).'] },
      { version: 13, items: ['Empresa em recuperação judicial ou falência: o caso fica inelegível e a ficha mostra desde quando, o processo e o atalho para o caso jurídico.'] },
      { version: 14, items: ['Cartão "Melhor forma de contato" (para quem vê o score): canal preferido e os contatos do devedor pela taxa de atendimento ou resposta, com a explicação, a confiança e o melhor horário de cada um.'] },
      { version: 15, items: ['Contatos: o telefone, e-mail ou endereço recebido numa nova carga para um devedor que já existia mostra o selo "Novo" até a primeira tentativa (depois, "Novo · atendeu" ou "Novo · sem resposta" até o fim do prazo). A dica diz a data da carga e quando o credor confirmou o contato.'] },
      { version: 16, items: ['Aba "Acordos" (Alt + 8, em "Mais"): histórico de acordos do caso com resumo, situação e parcelas; cada acordo abre numa aba nova. A aba Negociação mostra só os acordos em vigor.', 'Empresa: a recuperação judicial, extrajudicial ou falência aparece no selo de atenção especial do cabeçalho.'] },
      { version: 17, items: ['Mensagem (Alt + W): ao escolher o template, o primeiro nome do devedor e o nome do credor já vêm preenchidos, e a prévia acompanha o que você digita nos valores (o que ainda falta aparece entre colchetes, como [saldo]); se um valor não for aceito, o motivo aparece abaixo da prévia.'] },
      { version: 18, items: ['O aviso de pagamento em aprovação diz por onde ele foi informado: pela integração do credor, pelo credor no portal ou por um usuário.'] },
      { version: 19, items: ['Aviso "Cobrança em conferência" no caso quando um pagamento ao credor foi estornado: não cobre até o financeiro liberar; os títulos retidos têm o selo "Estorno em conferência".'] },
      { version: 20, items: ['Abrir contestação: no motivo "Problema com produto ou serviço", informe o que o devedor pede (devolver, trocar, consertar ou abatimento), a nota fiscal, quando recebeu e o valor afetado; esses dados vão no pedido ao credor.'] },
      { version: 21, items: ['Cobrança suspensa pelo credor: "Ver o pedido" aparece só para quem abre o pedido, e a confirmação de "Retomar cobrança suspensa pelo credor" mostra desde quando está suspensa, o motivo do credor e o que volta a correr.'] },
      { version: 22, items: ['Fechar o acordo: antes do aceite, o devedor conhece o termo completo. Baixe o termo para apresentar no atendimento ou envie o link de leitura por e-mail ou WhatsApp; se o termo mudar no meio, o aceite é recusado e o termo é apresentado de novo.'] },
      { version: 23, items: ['Cartão do acordo: o termo com o CPF/CNPJ completo do devedor só é baixado por quem vê dados sem máscara; para os demais, o cartão avisa.'] },
    ],
  },
  {
    key: 'collection.cases',
    version: 4,
    path: '/cobranca/casos',
    tourId: 'collection.cases',
    changes: [
      { version: 2, items: ['Filtro "Devedor (nome ou CPF/CNPJ)": o CPF ou CNPJ precisa estar completo.', 'Clique no título das colunas com seta para ordenar. Saldo, atraso e próxima ação.', 'Filtros, página e ordenação ficam no endereço: ao abrir um registro e voltar, a lista volta como estava.'] },
      { version: 3, items: ['Filtro por carteira. Os números do painel operacional abrem esta lista já filtrada.', 'No celular, os filtros ficam no botão "Filtros (n)", com quantos estão aplicados.'] }, { version: 4, items: ['Atribuir caso: a lista mostra só operadores ativos que trabalham casos e têm acesso ao credor do caso.'] }],
  },
  { key: 'collection.agenda', version: 1, path: '/cobranca/agenda', tourId: 'collection.agenda' },
  {
    key: 'collection.queues',
    version: 8,
    path: '/cobranca/filas',
    tourId: 'collection.queues',
    changes: [
      { version: 2, items: ['O nome da fila abre a lista de casos dessa fila.'] },
      { version: 3, items: ['Critério "Só devedores com marcador de vulnerabilidade": crie uma fila de atendimento cuidadoso para esses casos.'] }, { version: 4, items: ['Redistribuir casos: "de" mostra quem tem casos ativos (inclusive quem saiu, marcado como inativo); "para" mostra só quem pode receber.'] },
      {
        version: 5,
        items: [
          'Critério "Só devedores com contato novo": uma fila para trabalhar primeiro os contatos recebidos numa nova carga; o caso sai dela na primeira tentativa pelo contato.',
          'Critério "Tipo de pessoa": filas só de pessoa física ou só de pessoa jurídica. A coluna Critérios resume também esses filtros.',
        ],
      },
      {
        version: 6,
        items: [
          'Estratégia "Por nível de desempenho": os casos de maior valor esperado vão primeiro aos negociadores de nível mais alto, que também recebem mais casos; parte dos casos de alto potencial vai em rodízio a todos. O "Próximo caso" segue a mesma lógica.',
          'Distribuição automática: a fila distribui sozinha nos horários escolhidos, em dias úteis, até o limite de casos por rodada.',
          '"Distribuir" mostra antes a prévia: quantos casos iriam a cada operador e, nas filas por nível, a cada nível e faixa de potencial (por nível só para quem vê o desempenho de todas as pessoas da fila; os demais veem os totais por faixa).',
        ],
      },
      { version: 7, items: ['No critério "Só devedores com contato novo", o atalho "Ajustar o prazo do selo “Novo”" abre a seção Contatos recebidos das Configurações (para quem edita devedores).'] },
      {
        version: 8,
        items: [
          'Critério "Situação da empresa" (para quem vê a qualificação de empresas): uma fila só de devedores pessoa jurídica com alerta, verificação parcial, não verificada ou verificada. O caso muda de fila quando a situação muda; a fila fica visível só a quem vê a situação da empresa.',
          'A situação passa a valer depois de registrada a base legal da qualificação e da conferência diária seguinte; até lá, o cadastro da fila avisa e nenhum caso entra nela pela situação.',
        ],
      },
    ],
  },
  {
    key: 'collection.tabulations',
    version: 2,
    path: '/cobranca/tabulacoes',
    changes: [{ version: 2, items: ['Ação automática por tabulação: abrir contestação, registrar falecimento (bloqueia o contato) ou invalidar o contato usado.'] }],
  },
  {
    key: 'collection.settings',
    version: 2,
    path: '/cobranca/parametros',
    changes: [
      {
        version: 2,
        items: ['Distribuição por nível de desempenho: capacidade de cada nível, fatia de desenvolvimento e nível de quem ainda não foi classificado.'],
      },
    ],
  },
  {
    key: 'collection.disputes',
    version: 7,
    path: '/cobranca/contestacoes',
    tourId: 'collection.disputes',
    changes: [
      { version: 2, items: ['Detalhe da contestação com número, vencimento e valor dos títulos e quem anexou cada evidência.'] },
      {
        version: 3,
        items: [
          'Responsável por contestação: "Pegar para mim", filtro "Minhas" e distribuição automática ao analista menos carregado.',
          'Prazo interno da equipe ao lado do prazo de resposta ao devedor, com regras por tipo e por credor.',
          'Página da contestação com pedido formal ao credor, resposta do credor, resposta ao devedor e ajuste sugerido no título.',
        ],
      },
      { version: 4, items: ['Filtro "Resposta por e-mail a confirmar" e pendência das respostas do credor recebidas por e-mail.'] },
      {
        version: 5,
        items: [
          'Contestação feita pelo devedor no portal entra sozinha na fila, com o prazo de resposta contando do pedido no portal.',
          'No celular, os filtros ficam no botão "Filtros".',
        ],
      },
      { version: 6, items: ['Filtro "Recebimento do credor a confirmar", selo na lista e pendência das informações de recebimento do produto a confirmar.'] },
      { version: 7, items: ['Nova tela "Mensagens dos credores" (menu Cobrança): o que os credores escreveram pelo portal nas contestações, com o prazo de resposta e o link direto para as mensagens na contestação.'] },
    ],
  },
  {
    key: 'collection.dispute-config',
    version: 3,
    path: '/cobranca/contestacoes/configuracao',
    tourId: 'collection.dispute-config',
    changes: [{ version: 2, items: ['Aba "E-mails em quarentena": respostas do credor por e-mail que falharam numa verificação, para liberar ao analista ou descartar com motivo.'] }, { version: 3, items: ['Grupo de analistas e redistribuição: as listas mostram só quem pode atuar nas contestações do credor; o credor vem antes do analista.'] }],
  },
  {
    key: 'collection.dispute',
    version: 9,
    path: '/cobranca/contestacoes/:id',
    tourId: 'collection.dispute',
    changes: [
      {
        version: 2,
        items: [
          'Respostas do credor por e-mail no canal com o credor, "a confirmar": texto sem formatação, anexos verificados como evidências do credor e o original para conferência.',
          'Confirme a posição do credor a partir do e-mail; só então o pedido deixa de aguardar o credor.',
          'Documentos enviados pelo credor pela integração mostram quantos estão em verificação de segurança ou foram recusados.',
          'Contestação procedente com valor a corrigir abre a correção no título já vinculada.',
        ],
      },
      {
        version: 3,
        items: [
          'Canal com o credor organizado por pedido, como uma conversa: o "E-mail enviado ao credor" (para, cópia, prazo, envios) e, logo abaixo, os "E-mails recebidos do credor" e as respostas registradas.',
          'Mensagens abertas num quadro com rolagem; no e-mail recebido, as verificações em selos, o motivo da quarentena em destaque e as ações numa linha própria.',
        ],
      },
      {
        version: 4,
        items: [
          'Com o portal do credor liberado, a pessoa do credor responde ao pedido pelo portal: a resposta aparece com a origem "Portal do credor" e os documentos passam pela verificação de segurança antes de virar evidência.',
        ],
      },
      {
        version: 5,
        items: [
          'Contestação de produto ou serviço: o resumo mostra o que o devedor pede, a nota fiscal, o recebimento e o valor afetado, com "Informar dados do produto" quando faltam.',
          'Selo "Reincidente" quando a mesma empresa (inclusive filial) teve contestação de produto improcedente no mesmo credor nos últimos 90 dias, com o link para ela. É só um alerta: a análise segue normal.',
          'A resposta do credor pode trazer o desfecho comercial (aceitou a devolução, troca ou conserto, abatimento, cancelamento ou recusa). Registrar o desfecho não resolve a contestação.',
        ],
      },
      {
        version: 6,
        items: [
          'Credor aceitou a devolução: "Aguardar devolução" com o prazo que ele informou. A cobrança continua parada; vencido o prazo, a contestação vai para a supervisão.',
          '"Registrar devolução" diz se o produto voltou ou não. Só depois disso a contestação pode ser resolvida.',
          'Abatimento autorizado ou devolução de parte da compra: o atalho "Corrigir valor" já abre com o principal reduzido, para você conferir.',
          'O tour mostra a etapa da devolução no bloco do produto.',
        ],
      },
      {
        version: 7,
        items: [
          'O credor pode informar pelo portal se recebeu o produto devolvido. A informação aparece no bloco da devolução e não muda nada sozinha.',
          '"Confirmar recebimento" encerra a espera com a data informada pelo credor; "Não confirmar" pede o motivo, que o credor vê.',
          'Com a informação aberta, "Registrar devolução" e "Prorrogar prazo" avisam que ela deixa de valer.',
          'Depois de confirmada, a devolução mostra "Informado pelo credor no portal, confirmado por" quem confirmou.',
        ],
      },
      {
        version: 8,
        items: [
          '"Mensagens do credor": o que a pessoa do credor escreveu pelo portal nesta contestação, com o prazo de resposta da assessoria. Abrir as mensagens fica registrado.',
          'Responda só com texto; o credor lê a resposta no portal. Para pedir documentos com prazo, continue usando "Solicitar ao credor".',
          '"Juntar como evidência" leva o documento enviado pelo credor às evidências, com o mesmo código de integridade.',
          'A tela "Mensagens dos credores" (menu Cobrança) reúne as conversas de todas as contestações e abre direto neste bloco.',
        ],
      },
      {
        version: 9,
        items: [
          '"Mensagens do credor": a resposta pode levar até 5 documentos em PDF ou imagem. Antes de enviar, confira os nomes na confirmação; o credor baixa depois da verificação de segurança.',
          'O credor vê o seu primeiro nome e a inicial do sobrenome na resposta.',
          'Só o documento enviado pelo credor pode virar evidência. Com os dados do devedor eliminados, a conversa fica como registro, sem os nomes dos arquivos, e não aceita nova mensagem nem juntada.',
        ],
      },
    ],
  },
  {
    key: 'collection.creditor-requests',
    version: 2,
    path: '/pedidos-dos-credores',
    tourId: 'collection.creditor-requests',
    changes: [
      {
        version: 2,
        items: [
          '"Mensagens dos credores" virou "Pedidos dos credores": além das mensagens nas contestações, as instruções que os credores enviam pelo portal (suspender ou retomar cobrança, informação, situação do devedor e outros assuntos).',
          'Cada pessoa vê os assuntos que trata: a suspensão e a informação no título vão ao responsável do caso e à gestão de casos; a situação do devedor, só ao Compliance.',
          'O endereço antigo continua funcionando e abre as mensagens nas contestações.',
        ],
      },
    ],
  },
  {
    key: 'collection.creditor-request',
    version: 2,
    path: '/pedidos-dos-credores/:id',
    tourId: 'collection.creditor-request',
    changes: [
      {
        version: 2,
        items: [
          'Concluir e recusar pedem confirmação, com o pedido, o credor e o que vai ao credor; o resultado das ações aparece em notificação.',
          'Reclassificado para um assunto de outra área, o pedido sai da sua vista e a tela volta à central com o aviso.',
          'O aviso de cobrança suspensa diz onde retomar: "Reativar" na ficha do título ou "Retomar cobrança suspensa pelo credor" no caso.',
        ],
      },
    ],
  },
  {
    key: 'negotiation.simulator',
    version: 4,
    path: '/negociacao/simulador',
    tourId: 'negotiation.simulator',
    changes: [
      { version: 2, items: ['Condições validadas viram proposta: "Propor" dentro da alçada ou "Pedir aprovação" acima dela.', 'Renegociação de acordo a partir da ficha do acordo.'] },
      { version: 3, items: ['Ícone "i" ao lado de cada indicador: o que é o número, como é calculado e como usar na decisão, ao passar o mouse, tocar ou com Tab.', 'Tour desta tela explica a dívida atualizada, as ofertas e a sua alçada.'] },
      {
        version: 4,
        items: [
          'Aberto pelo caso, simula sozinho. Cada oferta tem "Propor esta oferta": a validação roda por trás e a confirmação abre direto.',
          'Forma de pagamento como na oferta ("Entrada + 11 parcelas"), sem contar a entrada no número de parcelas; descontos por componente em "avançado".',
        ],
      },
    ],
  },
  {
    key: 'negotiation.proposals',
    version: 3,
    path: '/negociacao/propostas',
    tourId: 'negotiation.proposals',
    changes: [
      { version: 2, items: ['Filtro "Devedor (nome ou CPF/CNPJ)": o CPF ou CNPJ precisa estar completo.', 'Clique no título das colunas com seta para ordenar. Criação e total.', 'Filtros, página e ordenação ficam no endereço: ao abrir um registro e voltar, a lista volta como estava.'] },
      { version: 3, items: ['No celular, os filtros ficam no botão "Filtros (n)", com quantos estão aplicados.'] },
    ],
  },
  {
    key: 'negotiation.proposal-detail',
    version: 5,
    path: '/negociacao/propostas/:id',
    tourId: 'negotiation.proposal-detail',
    changes: [
      { version: 2, items: ['Uma ação principal em azul (aprovar, registrar aceite ou formalizar); as demais em cinza ao lado.'] },
      { version: 3, items: ['Aguardando a sua aprovação: quanto passa da alçada de quem negociou (valor e %), a sua alçada, o desconto em % da dívida e o nome das alçadas, sem códigos.'] },
      { version: 4, items: ['Registrar aceite: escolha como o devedor conheceu o termo completo (apresentado no atendimento ou link de leitura enviado por e-mail ou WhatsApp, com a situação do envio e das aberturas). Sem isso, o aceite não é registrado.'] },
      { version: 5, items: ['Termo aceito com o CPF/CNPJ completo do devedor (modelo do credor) só é baixado por quem vê dados sem máscara; para os demais, a evidência do aceite explica a quem pedir.'] },
    ],
  },
  {
    key: 'negotiation.approvals',
    version: 2,
    path: '/negociacao/aprovacoes',
    tourId: 'negotiation.approvals',
    changes: [{ version: 2, items: ['Filtro de credor e colunas de desconto (% da dívida), prazo ("vence hoje") e alçada de quem negociou.', '"Revisar" abre a decisão: "Aprovar e abrir a próxima", o contador "1 de N" e a volta para a fila com o filtro.'] }],
  },
  { key: 'negotiation.approval', version: 1, path: '/negociacao/aprovacoes/:id', tourId: 'approval.decision' },
  {
    key: 'negotiation.agreements',
    version: 2,
    path: '/negociacao/acordos',
    changes: [{ version: 2, items: ['Filtro "Devedor (nome ou CPF/CNPJ)": o CPF ou CNPJ precisa estar completo.', 'Clique no título das colunas com seta para ordenar. Formalização e total.', 'Filtros, página e ordenação ficam no endereço: ao abrir um registro e voltar, a lista volta como estava.'] }],
  },
  {
    key: 'negotiation.agreement-detail',
    version: 8,
    path: '/negociacao/acordos/:id',
    tourId: 'negotiation.agreement-detail',
    changes: [
      { version: 2, items: ['Gerar Pix por parcela (QR Code e copia e cola) e informar pagamento recebido fora do Pix.'] },
      { version: 3, items: ['Ao informar pagamento, o aviso de que o valor vai para a aprovação de outra pessoa aparece para todos que informam, mesmo sem acesso aos parâmetros de pagamentos.'] },
      { version: 4, items: ['Cancelar acordo passou para o menu "Mais ações" (⋯) no cabeçalho da ficha.'] },
      { version: 5, items: ['Cada pagamento aplicado abre o pagamento (data na tabela) e o nome do devedor abre a ficha dele.', 'Cartão "Relacionados" com os registros ligados a este que o seu perfil pode abrir: devedor, caso, proposta, pagamentos e acordos da renegociação.'] },
      { version: 6, items: ['Pagamento de parcela feito diretamente ao credor aparece com "Pago ao credor" na situação.'] },
      { version: 7, items: ['O aviso de pagamento em aprovação diz por onde ele foi informado: pela integração do credor, pelo credor no portal ou por um usuário.'] },
      { version: 8, items: ['Termo aceito com o CPF/CNPJ completo do devedor (modelo do credor) só é baixado por quem vê dados sem máscara; para os demais, a evidência do aceite explica.'] },
    ],
  },
  {
    key: 'payment.list',
    version: 2,
    path: '/pagamentos',
    tourId: 'payment.list',
    changes: [{ version: 2, items: ['Ao informar pagamento, o aviso de que o valor vai para a aprovação de outra pessoa aparece para todos que informam, mesmo sem acesso aos parâmetros de pagamentos.'] }],
  },
  {
    key: 'payment.creditor-reported',
    version: 2,
    path: '/pagamentos/baixas-do-credor',
    tourId: 'payment.creditor-reported',
    changes: [
      { version: 2, items: ['Aba "Estornos em conferência": pagamentos ao credor estornados que pararam a cobrança até alguém do financeiro conferir com o credor; "Liberar a cobrança" pede o motivo, a justificativa e a confirmação, e quem estornou ou informou não libera.'] },
    ],
  },
  { key: 'payment.instructions', version: 1, path: '/pagamentos/instrucoes', tourId: 'payment.instructions' },
  { key: 'payment.instruction', version: 1, path: '/pagamentos/instrucoes/:id', tourId: 'payment.instruction' },
  {
    key: 'payment.review',
    version: 8,
    path: '/pagamentos/aprovacoes',
    tourId: 'payment.review',
    changes: [
      { version: 2, items: ['Coluna "Destino solicitado": para onde o valor vai (parcelas do acordo ou títulos) antes de aprovar.'] },
      { version: 3, items: ['Filtros de credor e de onde o pagamento entrou; "Revisar" abre a decisão com quanto passa do limite, "Aprovar e abrir a próxima" e o contador "1 de N".'] },
      { version: 4, items: ['No celular, os filtros ficam no botão "Filtros (n)", com quantos estão aplicados.'] },
      { version: 5, items: ['Crédito de extrato importado que cita uma cobrança do sistema entra aqui para outra pessoa aprovar ("Extrato importado"); quem importou o extrato não aprova.'] },
      { version: 6, items: ['Pagamento informado pelo próprio credor no portal: aparece como "Pessoa do credor (portal do credor)", com os títulos informados e o resultado da verificação de vírus do comprovante; na recusa, escolha o motivo que o credor vê.'] },
      { version: 7, items: ['Pagamento informado pela integração do credor aparece em "Informado por" como "Integração do credor", com o nome da integração.'] },
      { version: 8, items: ['Motivo "Estorno recente de pagamento ao credor": o credor teve um pagamento ao credor estornado para este devedor nos últimos 90 dias; confira com o credor antes de aprovar.'] },
    ],
  },
  // decisão da fila antes do detalhe do pagamento (":id" casaria o caminho)
  {
    key: 'payment.approval',
    version: 6,
    path: '/pagamentos/aprovacoes/:id',
    tourId: 'approval.decision',
    changes: [
      { version: 2, items: ['Pagamento vindo de extrato importado mostra "Crédito em extrato importado": confira o crédito no extrato do banco antes de aprovar.'] },
      { version: 3, items: ['Pagamento informado pelo próprio credor no portal mostra os títulos informados e se o comprovante passou pela verificação de segurança; na recusa, escolha o motivo que o credor vê.'] },
      { version: 4, items: ['Pagamento informado pela integração do credor mostra a integração (token) que informou; novo motivo "Soma da integração do credor": todas as integrações do credor juntas passaram do limite.'] },
      { version: 5, items: ['Pagamento da integração do credor com o acesso revogado, pausado pela plataforma ou expirado, ou com a integração não encontrada, aparece em destaque com o motivo e o atalho "Abrir token"; para aprovar, marque que conferiu com o credor (recusar não exige). A confirmação vale só para o pagamento aberto.'] },
      { version: 6, items: ['Pagamento informado pelo credor depois de um estorno de pagamento ao credor do mesmo devedor vai sempre para aprovação, com o motivo "Estorno recente de pagamento ao credor".'] },
    ],
  },
  { key: 'payment.reallocation', version: 1, path: '/pagamentos/sobras', tourId: 'payment.reallocation' },
  { key: 'payment.reconciliation', version: 1, path: '/pagamentos/conciliacao', tourId: 'payment.reconciliation' },
  {
    key: 'payment.statement',
    version: 6,
    path: '/pagamentos/conciliacao/:id',
    tourId: 'payment.statement',
    changes: [
      { version: 2, items: ['Ícone "i" ao lado de cada indicador: o que é o número, como é calculado e como usar na decisão, ao passar o mouse, tocar ou com Tab.'] },
      { version: 3, items: ['Botão "Tentar novamente" na importação com falha: continua de onde parou, sem baixa repetida.', 'A falha mostra a linha do arquivo onde o problema apareceu.'] },
      { version: 4, items: ['Botão "Cancelar processamento" na importação na fila ou em processamento: para onde está, com motivo, e o que já foi gravado fica valendo.', 'A importação cancelada aceita "Tentar novamente", que continua de onde parou.'] },
      { version: 5, items: ['"Cancelar processamento" foi para o menu "Mais ações" (⋯), separado das demais ações.'] },
      { version: 6, items: ['Linha que cita uma cobrança do sistema aparece como "Pagamento em aprovação" até outra pessoa aprovar (ou "Pagamento recusado").'] },
    ],
  },
  {
    key: 'payment.divergences',
    version: 3,
    path: '/pagamentos/divergencias',
    tourId: 'payment.divergences',
    changes: [
      { version: 2, items: ['Filtros por credor e por data de abertura ("Aberta de" e "Aberta até"). O painel de confiabilidade abre esta lista já filtrada.'] },
      { version: 3, items: ['Tipo novo "Extrato de quem informou": o extrato foi enviado por quem informou o pagamento; outra pessoa confere o crédito no banco e vincula.'] },
    ],
  },
  {
    key: 'payment.pix-accounts',
    version: 2,
    path: '/pagamentos/contas-pix',
    tourId: 'payment.pix-accounts',
    changes: [{ version: 2, items: ['Webhook em HMAC por padrão; o mTLS aparece desabilitado, com a explicação, enquanto o ambiente não verificar o certificado do PSP.'] }],
  },
  { key: 'payment.settings', version: 1, path: '/pagamentos/parametros' },
  {
    key: 'publicapi.tokens',
    version: 3,
    path: '/integracoes/tokens',
    tourId: 'publicapi.tokens',
    changes: [{ version: 2, items: ['Nova situação "Pausado pela plataforma": as chamadas do token são recusadas, sem cobrança, até a plataforma retomar.'] },
      { version: 3, items: ['Dica no nome do token: use o nome do sistema, nunca o de uma pessoa (o nome aparece nos pagamentos que a integração informa).'] },
    ],
  },
  {
    key: 'publicapi.token',
    version: 5,
    path: '/integracoes/tokens/:id',
    tourId: 'publicapi.token',
    changes: [{ version: 2, items: ['Aviso de pausa pela plataforma, com motivo e retomada agendada; você continua podendo editar, rotacionar e revogar.', 'Revogação feita pela plataforma identificada na ficha.'] }, { version: 3, items: ['Editar e Rotacionar só aparecem se o seu perfil tem as permissões de todos os escopos do token (as mesmas exigidas para criá-lo); Revogar continua disponível.'] }, { version: 4, items: ['"Revogar token" foi para o menu "Mais ações" (⋯), separado das demais ações; continua imediato, com motivo.'] },
      { version: 5, items: ['Atalho "Ver pagamentos informados por este token" (para quem consulta pagamentos), na lista de baixas informadas pelo credor.'] },
    ],
  },
  {
    key: 'publicapi.usage',
    version: 2,
    path: '/integracoes/consumo',
    tourId: 'publicapi.usage',
    changes: [{ version: 2, items: ['Ícone "i" ao lado de cada indicador: o que é o número, como é calculado e como usar na decisão, ao passar o mouse, tocar ou com Tab.'] }],
  },
  {
    key: 'settlement.position',
    version: 3,
    path: '/posicao-credor',
    tourId: 'settlement.position',
    changes: [
      { version: 2, items: ['Ícone "i" ao lado de cada indicador: o que é o número, como é calculado e como usar na decisão, ao passar o mouse, tocar ou com Tab.'] },
      { version: 3, items: ['O faturamento da API só aparece quando o contrato do credor tem preço de uso da API (mensalidade ou excedente); sem preço, uma linha avisa que não há cobrança, com atalho aos contratos do credor.'] },
    ],
  },
  {
    key: 'publicapi.billing',
    version: 3,
    path: '/integracoes/extratos',
    tourId: 'publicapi.billing',
    changes: [{ version: 3, items: ['Credor sem preço de uso no contrato: a prévia avisa que não há valor a faturar e o extrato aparece como "Sem cobrança", só com o consumo.'] }],
  },
  {
    key: 'payment.detail',
    version: 8,
    path: '/pagamentos/:id',
    tourId: 'payment.detail',
    changes: [
      { version: 2, items: ['Pagamento aguardando aprovação mostra o destino solicitado por quem informou.'] },
      { version: 3, items: ['Estornar passou para o menu "Mais ações" (⋯) no cabeçalho da ficha.'] },
      { version: 4, items: ['O nome do devedor abre a ficha dele.', 'Cartão "Relacionados" com os registros ligados a este que o seu perfil pode abrir: devedor, acordos e títulos que receberam o pagamento.'] },
      { version: 5, items: ['Pagamento informado pelo próprio credor no portal: aparece como "Pessoa do credor (portal do credor)", com os títulos informados e o resultado da verificação de vírus do comprovante; na recusa, escolha o motivo que o credor vê.'] },
      { version: 6, items: ['Pagamento informado pela integração do credor aparece como "Integração do credor", com o nome da integração e o atalho para a ficha do token (para quem administra integrações).'] },
      { version: 7, items: ['Aviso da integração do credor na ficha quando o acesso foi revogado, pausado pela plataforma ou expirou, ou quando a integração não foi encontrada, com o motivo; para aprovar nesse caso, marque no aviso que conferiu com o credor.'] },
      { version: 8, items: ['Pagamento ao credor estornado mostra se a cobrança está em conferência ou já foi liberada, com o atalho para "Estornos em conferência".'] },
    ],
  },
  { key: 'settlement.rules', version: 1, path: '/prestacao-de-contas/regras', tourId: 'settlement.rules' },
  {
    key: 'settlement.rule-set',
    version: 2,
    path: '/prestacao-de-contas/regras/:id',
    tourId: 'settlement.rule-set',
    changes: [{ version: 2, items: ['"Descartar rascunho" foi para o menu "Mais ações" (⋯); "Descartar alterações" (o que não foi salvo) continua no cabeçalho.'] }],
  },
  {
    key: 'settlement.ledger',
    version: 2,
    path: '/prestacao-de-contas/razao',
    tourId: 'settlement.ledger',
    changes: [{ version: 2, items: ['Filtros por carteira e por lançamento (recebimentos, estornos ou os dois). Os painéis de recuperação e operacional abrem esta lista já filtrada.'] }],
  },
  { key: 'settlement.statements', version: 1, path: '/prestacao-de-contas/demonstrativos', tourId: 'settlement.statements' },
  {
    key: 'settlement.statement',
    version: 6,
    path: '/prestacao-de-contas/demonstrativos/:id',
    tourId: 'settlement.statement',
    changes: [
      { version: 2, items: ['Ícone "i" ao lado de cada indicador: o que é o número, como é calculado e como usar na decisão, ao passar o mouse, tocar ou com Tab.'] },
      { version: 3, items: ['Cancelar demonstrativo passou para o menu "Mais ações" (⋯) no cabeçalho da ficha.'] },
      { version: 4, items: ['Na aba de recebimentos, a data de cada recebimento abre o pagamento de origem.'] },
      { version: 5, items: ['Com o portal do credor liberado, o próprio credor aceita ou contesta o demonstrativo enviado; a ficha mostra quando a resposta veio dele pelo portal.'] },
      { version: 6, items: ['Demonstrativo enviado mostra o prazo do credor para aceitar ou contestar (10 dias do envio, só lembrete) e avisa quando venceu.'] },
    ],
  },
  { key: 'settlement.transfers', version: 1, path: '/prestacao-de-contas/repasses', tourId: 'settlement.transfers' },
  {
    key: 'incentive.performance',
    version: 6,
    path: '/remuneracao/desempenho',
    tourId: 'incentive.performance',
    changes: [
      { version: 2, items: ['Ícone "i" ao lado de cada indicador: o que é o número, como é calculado e como usar na decisão, ao passar o mouse, tocar ou com Tab.', 'Tour desta tela refeito: cada passo mostra um indicador e o que fazer quando ele sobe ou cai.'] },
      { version: 3, items: ['Para o negociador, "Meu desempenho" reúne os atalhos para a produtividade, os extratos e lançamentos de comissão, a monitoria e as ocorrências, que saíram do menu.'] },
      { version: 4, items: ['Agrupado por negociador, a nota de monitoria abre as avaliações da pessoa no mês, e "Avaliar chamadas" abre as chamadas atendidas por ela no mesmo período.'] },
      { version: 5, items: ['Cartão "Seu nível de distribuição": o seu nível de desempenho (A a D), os quartis de qualidade e de eficiência e o que falta de amostra, sem a posição nem os colegas.'] },
      { version: 6, items: ['Gráficos com muitos itens mostram os primeiros e a barra "Outros" com a soma do resto; "Ver todos" abre a lista completa no próprio cartão, com busca e ordenação.', 'Tabelas longas mostram 25 linhas por vez, com "Mostrar mais".'] },
    ],
  },
  { key: 'incentive.tiers', version: 1, path: '/remuneracao/classificacao', tourId: 'incentive.tiers' },
  { key: 'incentive.statements', version: 1, path: '/remuneracao/extratos', tourId: 'incentive.statements' },
  { key: 'incentive.preview', version: 1, path: '/remuneracao/extratos/previa' },
  { key: 'incentive.statement', version: 1, path: '/remuneracao/extratos/:id', tourId: 'incentive.statement' },
  { key: 'incentive.ledger', version: 1, path: '/remuneracao/lancamentos' },
  { key: 'incentive.plans', version: 1, path: '/remuneracao/planos', tourId: 'incentive.plans' },
  {
    key: 'incentive.plan',
    version: 2,
    path: '/remuneracao/planos/:id',
    tourId: 'incentive.plan',
    changes: [{ version: 2, items: ['"Descartar rascunho" e "Aposentar versão" foram para o menu "Mais ações" (⋯), separados das demais ações; a confirmação continua.'] }],
  },
  { key: 'incentive.plan-rules', version: 2, path: '/remuneracao/planos/:id/regras', tourId: 'incentive.plan-rules', changes: [{ version: 2, items: ['Botão "Ficha do plano" no cabeçalho para voltar ao plano.'] }] },
  {
    key: 'incentive.goals',
    version: 3,
    path: '/remuneracao/metas',
    changes: [{ version: 2, items: ['A meta agora tem unidade: escolha "Valor (R$)", digitado com centavos pela direita, ou "Percentual (%)". Quando o plano só aceita uma, ela já vem marcada.'] }, { version: 3, items: ['Meta por negociador: a lista mostra só negociadores no seu escopo.'] }],
  },
  { key: 'incentive.periods', version: 1, path: '/remuneracao/periodos' },
  { key: 'incentive.exports', version: 1, path: '/remuneracao/exportacao' },
  {
    key: 'incentive.evaluations',
    version: 5,
    path: '/remuneracao/qualidade/avaliacoes',
    changes: [
      { version: 2, items: ['Avalie a partir do atendimento: "Avaliar" em Chamadas e gravações, na conversa e no histórico do caso abre o formulário com o negociador, a referência e a data preenchidos.', 'Cada avaliação tem o link "Ver" de volta para o caso, a conversa, o acordo ou a chamada avaliada.'] },
      {
        version: 3,
        items: [
          'Formulário de monitoria refeito: o atendimento avaliado aparece num cartão, cada critério tem uma escala de 0 a 10 de um clique e a nota ponderada fica sempre visível no rodapé.',
          'Sem atendimento de origem, a monitoria é uma avaliação geral (sem identificador para digitar), com o caminho para avaliar no próprio atendimento.',
        ],
      },
      { version: 4, items: ['Cada avaliador avalia um atendimento uma vez: o que você já avaliou mostra "Avaliado por você" com a nota no lugar de "Avaliar"; outro avaliador ainda pode avaliá-lo.', 'A avaliação feita no histórico do caso aponta para a interação avaliada, e "Ver interação" volta ao histórico do caso.'] }, { version: 5, items: ['Avaliação geral: a lista mostra só negociadores que você pode avaliar (sem você), só pelo nome.'] }],
  },
  { key: 'incentive.occurrences', version: 2, path: '/remuneracao/qualidade/ocorrencias', changes: [{ version: 2, items: ['Registrar ocorrência: a lista mostra só negociadores que você pode avaliar (sem você).'] }] },
  { key: 'incentive.quality-forms', version: 1, path: '/remuneracao/qualidade/formularios' },
  { key: 'incentive.attribution', version: 1, path: '/remuneracao/atribuicoes/:id' },
  { key: 'telephony.campaigns', version: 1, path: '/telefonia/campanhas', tourId: 'telephony.campaigns' },
  {
    key: 'telephony.campaign',
    version: 2,
    path: '/telefonia/campanhas/:id',
    tourId: 'telephony.campaign',
    changes: [{ version: 2, items: ['Ícone "i" ao lado de cada indicador: o que é o número, como é calculado e como usar na decisão, ao passar o mouse, tocar ou com Tab.'] }],
  },
  {
    key: 'telephony.calls',
    version: 5,
    path: '/telefonia/chamadas',
    tourId: 'telephony.calls',
    changes: [
      { version: 2, items: ['"Avaliar este atendimento" na linha da chamada encerrada (para quem avalia a qualidade): a monitoria abre já preenchida.'] },
      { version: 3, items: ['Ouça e avalie no mesmo passo: "Avaliar este atendimento" também fica no player da gravação, e a monitoria abre por cima com o áudio tocando.', 'Filtro por operador, para monitorar o atendimento de uma pessoa.'] },
      { version: 4, items: ['Chamada que você já avaliou mostra o ícone de monitoria preenchido, com a nota na dica, no lugar de "Avaliar"; outro avaliador ainda pode avaliá-la.'] },
      { version: 5, items: ['Filtro por devedor (para quem consulta devedores): a resposta ao titular abre as chamadas dele direto.'] },
    ],
  },
  {
    key: 'telephony.agents',
    version: 3,
    path: '/telefonia/operadores',
    changes: [{ version: 2, items: ['Com mais de uma plataforma de telefonia, "Ramais por plataforma" define o ramal do operador em cada conta ou o marca como fora dela.'] }, { version: 3, items: ['Habilitar operador: a lista mostra só quem está ativo e tem permissão para usar a telefonia.'] }],
  },
  {
    key: 'telephony.accounts',
    version: 2,
    path: '/telefonia/plataformas',
    tourId: 'telephony.accounts',
    changes: [{ version: 2, items: ['Ícone "i" ao lado de cada indicador: o que é o número, como é calculado e como usar na decisão, ao passar o mouse, tocar ou com Tab.', 'Tour desta tela com a comparação entre plataformas: atendimento, falhas, tempos e custo estimado.'] }],
  },
  { key: 'assistant.policies', version: 1, path: '/assistente/politicas', tourId: 'assistant.policies' },
  {
    key: 'assistant.policy',
    version: 3,
    path: '/assistente/politicas/:id',
    tourId: 'assistant.policy',
    changes: [
      { version: 2, items: ['O perfil de alçada é escolhido por quem gerencia alçadas; sem essa permissão, a tela só informa o perfil e "Publicar" não aparece na versão com perfil próprio.'] },
      { version: 3, items: ['"Aposentar versão" foi para o menu "Mais ações" (⋯), separado das demais ações.'] },
    ],
  },
  { key: 'assistant.reviews', version: 1, path: '/assistente/revisao', tourId: 'assistant.reviews' },
  { key: 'assistant.turn', version: 1, path: '/assistente/turnos/:id', tourId: 'assistant.turn' },
  {
    key: 'assistant.quality',
    version: 3,
    path: '/assistente/qualidade',
    tourId: 'assistant.quality',
    changes: [
      { version: 2, items: ['Ícone "i" ao lado de cada indicador: o que é o número, como é calculado e como usar na decisão, ao passar o mouse, tocar ou com Tab.'] },
      { version: 3, items: ['Quebra precoce na mesma regra dos painéis: a taxa considera só os acordos formalizados há pelo menos a janela; os recentes aparecem à parte, em maturação.'] },
    ],
  },
  {
    key: 'communication.inbox',
    version: 7,
    path: '/conversas',
    tourId: 'communication.inbox',
    changes: [
      {
        version: 2,
        items: ['Sem conversas suas aguardando, a caixa abre na Fila; a aba escolhida fica no endereço (voltar do caso reabre a mesma aba) e "Minhas" vazia aponta para a Fila.'],
      },
      { version: 3, items: ['"Avaliar atendimento" no cabeçalho da conversa atendida por outra pessoa (para quem avalia a qualidade): a monitoria abre já preenchida.'] },
      { version: 4, items: ['Conversa que você já avaliou mostra "Avaliado por você" com a nota no lugar de "Avaliar atendimento".'] },
      { version: 5, items: ['Ao escolher o template, o primeiro nome do devedor da conversa já vem preenchido e a prévia aparece pronta.', 'A mensagem com o código de acesso ao portal aparece como "Código de acesso ao portal enviado (oculto por segurança)": o código não fica legível na conversa.'] }, { version: 6, items: ['Atribuir conversa: a lista mostra só quem pode ver e responder na caixa de entrada e, com caso, trabalhar o caso; conversa sem caso também pode ser atribuída.'] },
      { version: 7, items: ['Mensagem por template: ao escolher o template, o primeiro nome do devedor e o nome do credor já vêm preenchidos, e a prévia acompanha o que você digita nos valores (o que ainda falta aparece entre colchetes, como [saldo]). O valor em reais tem máscara, a data abre o calendário e, se um valor não for aceito, o motivo aparece abaixo da prévia.'] },
    ],
  },
  {
    key: 'communication.templates',
    version: 2,
    path: '/conversas/templates',
    tourId: 'communication.templates',
    changes: [{ version: 2, items: ['Finalidade "Autenticação (código de acesso)": o template do código de acesso ao portal tem corpo curto, só o código e a validade; no WhatsApp, categoria de autenticação da Meta. O código só sai com template dessa finalidade.'] }],
  },
  { key: 'communication.channels', version: 1, path: '/conversas/canais' },
  {
    key: 'communication.conversation',
    version: 5,
    path: '/conversas/:id',
    tourId: 'communication.inbox',
    changes: [
      { version: 2, items: ['"Avaliar atendimento" no cabeçalho da conversa atendida por outra pessoa (para quem avalia a qualidade): a monitoria abre já preenchida.'] },
      { version: 3, items: ['Conversa que você já avaliou mostra "Avaliado por você" com a nota no lugar de "Avaliar atendimento".'] },
      { version: 4, items: ['Ao escolher o template, o primeiro nome do devedor da conversa já vem preenchido e a prévia aparece pronta.', 'A mensagem com o código de acesso ao portal aparece como "Código de acesso ao portal enviado (oculto por segurança)": o código não fica legível na conversa.'] },
      { version: 5, items: ['Mensagem por template: ao escolher o template, o primeiro nome do devedor e o nome do credor já vêm preenchidos, e a prévia acompanha o que você digita nos valores (o que ainda falta aparece entre colchetes, como [saldo]). O valor em reais tem máscara, a data abre o calendário e, se um valor não for aceito, o motivo aparece abaixo da prévia.'] },
    ],
  },
  { key: 'campaign.list', version: 1, path: '/campanhas', tourId: 'campaign.list' },
  { key: 'campaign.segments', version: 1, path: '/campanhas/segmentos' },
  { key: 'campaign.segment-new', version: 2, path: '/campanhas/segmentos/novo', tourId: 'campaign.segment', changes: [{ version: 2, items: ['Filtros "Contato novo" (com ou sem contato recebido numa nova carga ainda sem tentativa) e "Tipo de pessoa" (física ou jurídica).'] }] },
  { key: 'campaign.segment', version: 2, path: '/campanhas/segmentos/:id', tourId: 'campaign.segment', changes: [{ version: 2, items: ['Filtros "Contato novo" (com ou sem contato recebido numa nova carga ainda sem tentativa) e "Tipo de pessoa" (física ou jurídica).'] }] },
  { key: 'campaign.experiments', version: 1, path: '/campanhas/testes' },
  { key: 'campaign.detail', version: 1, path: '/campanhas/:id', tourId: 'campaign.detail' },
  {
    key: 'campaign.cadence',
    version: 2,
    path: '/campanhas/:id/regua',
    tourId: 'campaign.cadence',
    changes: [{ version: 2, items: ['Novas origens de variável: "Nome fantasia da empresa" (nome_fantasia) e "Saudação pelo tipo de pessoa" (saudacao), que usa o primeiro nome da pessoa e o nome da empresa.'] }],
  },
  {
    key: 'campaign.execution',
    version: 2,
    path: '/campanhas/:id/execucao',
    tourId: 'campaign.execution',
    changes: [{ version: 2, items: ['Ícone "i" ao lado de cada indicador: o que é o número, como é calculado e como usar na decisão, ao passar o mouse, tocar ou com Tab.'] }],
  },
  {
    key: 'campaign.experiment',
    version: 2,
    path: '/campanhas/:id/testes',
    tourId: 'campaign.experiment',
    changes: [{ version: 2, items: ['Ícone "i" ao lado de cada indicador: o que é o número, como é calculado e como usar na decisão, ao passar o mouse, tocar ou com Tab.'] }],
  },
  {
    key: 'legal.dashboard',
    version: 3,
    path: '/juridico',
    tourId: 'legal.dashboard',
    changes: [
      { version: 2, items: ['Ícone "i" ao lado de cada indicador: o que é o número, como é calculado e como usar na decisão, ao passar o mouse, tocar ou com Tab.'] },
      { version: 3, items: ['"Valor recuperado" passou a se chamar "Valor liberado judicialmente": é a soma dos valores liberados pelo juízo. Recuperado é só pagamento confirmado.'] },
    ],
  },
  { key: 'legal.matters', version: 1, path: '/juridico/casos' },
  { key: 'legal.matter-detail', version: 3, path: '/juridico/casos/:id', tourId: 'legal.matter-detail', changes: [{ version: 2, items: ['Abas sem ícones e valores do caso em cartões; "Custas e despesas" fica em vermelho quando passa do orçamento.'] }, { version: 3, items: ['Responsável por prazo: o servidor aplica a mesma regra da lista (acesso ao jurídico e ao credor; escritório parceiro só entre colegas).'] }] },
  { key: 'legal.rules', version: 1, path: '/juridico/regras' },
  {
    key: 'legal.firms',
    version: 3,
    path: '/juridico/escritorios',
    changes: [
      { version: 2, items: ['Vincular advogado: só quem tem acesso ao jurídico e ainda não pertence a outro escritório.'] },
      { version: 3, items: ['O CNPJ do escritório aceita letras (novo formato da Receita Federal).'] },
    ],
  },
  { key: 'legal.settings', version: 1, path: '/juridico/parametros' },
  {
    key: 'negotiation.policies',
    version: 3,
    path: '/negociacao/politicas',
    tourId: 'negotiation.policies',
    changes: [
      { version: 2, items: ['"Saúde das políticas" no cabeçalho: resultados da política por carteira e faixa de atraso, com sugestões de revisão.'] },
      { version: 3, items: ['O nome do credor leva à ficha dele, e "Nova política" já vem com o credor escolhido no filtro.'] },
    ],
  },
  { key: 'negotiation.policy-health', version: 1, path: '/negociacao/politicas/saude' },
  {
    key: 'negotiation.policy-detail',
    version: 3,
    path: '/negociacao/politicas/:id',
    tourId: 'negotiation.policy-detail',
    changes: [
      {
        version: 2,
        items: [
          'Cada sobreposição tem um nome (ex.: "Atraso longo"), mostrado na aba; o código, que vai para a memória de cálculo, é gerado a partir do nome se ficar vazio.',
          'Campos das regras alinhados em colunas iguais (o parcelamento não fica mais desencontrado).',
        ],
      },
      { version: 3, items: ['Abaixo das versões, atalhos em nova aba para a ficha do credor e para o portal de autonegociação dele (ou para configurá-lo).'] },
    ],
  },
  { key: 'negotiation.indexes', version: 1, path: '/negociacao/indices' },
  { key: 'negotiation.term-templates', version: 1, path: '/negociacao/modelos-de-termo', tourId: 'negotiation.term-templates' },
  { key: 'negotiation.term-template', version: 1, path: '/negociacao/modelos-de-termo/:id', tourId: 'negotiation.term-template' },
  { key: 'negotiation.authority', version: 2, path: '/negociacao/alcadas', tourId: 'negotiation.authority', changes: [{ version: 2, items: ['Atribuir alçada: a lista mostra só usuários habilitados com acesso ao credor escolhido (sem você); trocar o credor desmarca quem não o acessa.'] }] },
  {
    key: 'portal.configs',
    version: 2,
    path: '/autonegociacao',
    changes: [{ version: 2, items: ['O nome do credor, abaixo do portal, leva à ficha dele.'] }],
  },
  {
    key: 'portal.requests',
    version: 3,
    path: '/autonegociacao/pedidos',
    changes: [
      { version: 2, items: ['A mensagem escrita pelo devedor não aparece mais na lista: abra em "Ver mensagem do devedor". Cada consulta fica registrada no log de acesso.'] },
      { version: 3, items: ['"Abrir conversa" leva direto à conversa do pedido na caixa de entrada, pronta para responder.'] },
    ],
  },
  {
    key: 'portal.config',
    version: 5,
    path: '/autonegociacao/:id',
    changes: [
      { version: 2, items: ['A prévia da marca deixa claro que é só a prévia das cores (não clicável); para navegar no portal, use "Abrir portal".'] },
      { version: 3, items: ['Com "Data de nascimento", empresas (CNPJ) confirmam o acesso com os 4 últimos números do contrato; no aceite, informam quem está negociando e, sem representante confirmado, um atendente conclui o acordo.'] },
      { version: 4, items: ['Com o portal ativo e nenhuma carteira habilitada, a tela avisa que nenhum devedor consegue entrar.'] },
      {
        version: 5,
        items: ['Atalhos em nova aba para a ficha e as carteiras do credor, a política de cobrança e os perfis de alçada. Sem política vigente, a tela avisa que o portal não oferece condições ao devedor. Aberta pela ficha do credor, a configuração já vem com o credor e o nome dele.'],
      },
    ],
  },
  {
    key: 'ingestion.batches',
    version: 4,
    path: '/importacao',
    tourId: 'ingestion.batches',
    changes: [
      {
        version: 2,
        items: [
          '"Nova importação" abre a conferência em passos: formato dos valores, validação, totais da planilha, alertas e resumo.',
          'Conferências em andamento e aguardando aprovação aparecem no topo da lista.',
        ],
      },
      {
        version: 3,
        items: ['"Importação PDF inteligente": quando o credor só envia PDF, o sistema encontra os títulos e você valida o mapa antes de importar.'],
      },
      { version: 4, items: ['Lote com titular cujos dados foram eliminados aparece como "LGPD: linhas recusadas"; o filtro "Linhas recusadas (LGPD)" separa os que ainda esperam o pedido de novo arquivo ao credor.'] },
    ],
  },
  { key: 'ingestion.layouts', version: 1, path: '/importacao/layouts' },
  { key: 'ingestion.review-start', version: 1, path: '/importacao/nova', tourId: 'ingestion.review-start' },
  {
    key: 'ingestion.pdf-start',
    version: 2,
    path: '/importacao/pdf/nova',
    tourId: 'ingestion.pdf-start',
    changes: [{ version: 2, items: ['Escolha primeiro o credor: a lista de carteiras mostra só as dele.'] }],
  },
  {
    key: 'ingestion.pdf-import',
    version: 5,
    path: '/importacao/pdf/:id',
    tourId: 'ingestion.pdf-import',
    changes: [
      {
        version: 2,
        items: [
          'Filtros por situação (com contadores), devedor e texto; seleção da página ou de todos os títulos do filtro.',
          'Excluir do lote e reincluir em massa, com motivo único; títulos de confiança baixa continuam confirmados um a um.',
        ],
      },
      { version: 3, items: ['"Descartar importação" foi para o menu "Mais ações" (⋯), separado das demais ações; o motivo continua obrigatório.'] },
      { version: 4, items: ['Com o mapa salvo do credor em uso, "Salvar mapa" não aparece (não há o que salvar); ajuste o mapa para salvar uma versão nova, que agora substitui a anterior sem erro.'] },
      { version: 5, items: ['Enquanto o sistema confere se o lote traz um titular com dados eliminados (LGPD), o PDF original, as páginas e os títulos lidos ficam indisponíveis, com o aviso no lugar deles.'] },
    ],
  },
  {
    key: 'ingestion.review',
    version: 3,
    path: '/importacao/conferencias/:id',
    tourId: 'ingestion.review',
    changes: [
      { version: 2, items: ['Ícone "i" ao lado de cada indicador: o que é o número, como é calculado e como usar na decisão, ao passar o mouse, tocar ou com Tab.'] },
      { version: 3, items: ['"Cancelar conferência" foi para o menu "Mais ações" (⋯).'] },
    ],
  },
  {
    key: 'ingestion.batch-detail',
    version: 8,
    path: '/importacao/:id',
    tourId: 'ingestion.batch-detail',
    changes: [
      { version: 2, items: ['Importar a prévia ou reprocessar o arquivo passa pela conferência; a leitura aplicada aos valores aparece no recebimento.'] },
      { version: 3, items: ['Com a retenção de arquivos de importação ligada, o lote mostra quando o arquivo original foi descartado; sem ele, não há download nem reprocessamento.'] },
      { version: 4, items: ['"Títulos importados" abre a lista de títulos desta carga (os criados ou atualizados por ela).'] },
      { version: 5, items: ['Carga concluída mostra quantos devedores que já existiam receberam contato novo; "Ver os devedores" abre a lista filtrada por esta carga.'] },
      {
        version: 6,
        items: [
          'Arquivo com titular cujos dados foram eliminados (LGPD): o lote fica recusado e o arquivo é apagado; sem reprocessar nem conferir de novo.',
          '"Pedido de novo arquivo ao credor": as linhas do titular, o texto pronto para copiar e "Registrar pedido enviado".',
        ],
      },
      { version: 7, items: ['"Ver títulos zerados ou suspensos por esta carga" abre as baixas informadas pelo credor filtradas por este lote (para quem consulta pagamentos).'] },
      { version: 8, items: ['Enquanto o sistema confere se o arquivo traz um titular com dados eliminados (LGPD), "Arquivo original" fica indisponível, com o aviso no recebimento.'] },
    ],
  },
  {
    key: 'compliance.restrictions',
    version: 2,
    path: '/compliance/restricoes',
    tourId: 'compliance.restrictions',
    changes: [{ version: 2, items: ['Nova restrição de contato: o campo Credor lista só os credores do devedor, pedido do devedor e descadastro começam valendo para todos os credores e o quadro "Alcance" resume o que será bloqueado antes de salvar.'] }],
  },
  { key: 'compliance.contact-policy', version: 1, path: '/compliance/politica-de-contato', tourId: 'compliance.contact-policy' },
  { key: 'compliance.holidays', version: 1, path: '/compliance/feriados' },
  { key: 'compliance.legal-bases', version: 1, path: '/compliance/bases-legais', tourId: 'compliance.legal-bases' },
  { key: 'debt.registry-alerts', version: 1, path: '/devedores/alertas-receita', tourId: 'debt.registry-alerts' },
  {
    key: 'compliance.company-qualification',
    version: 1,
    path: '/compliance/verificacao-de-empresas',
    tourId: 'compliance.company-qualification',
  },
  { key: 'compliance.processors', version: 1, path: '/compliance/operadores', tourId: 'compliance.processors' },
  {
    key: 'compliance.requests',
    version: 4,
    path: '/compliance/solicitacoes-titulares',
    tourId: 'compliance.requests',
    changes: [
      { version: 2, items: ['Vinda da ficha do devedor ou de uma solicitação, a fila mostra só os pedidos daquele titular; "Ver todas as solicitações" volta à fila completa.'] },
      { version: 3, items: ['"Eliminados enviados de novo" filtra as eliminações cuja pessoa a importação ou o cadastro tentou trazer de volta, à espera da revisão.'] },
      { version: 4, items: ['O filtro "CPF/CNPJ do titular" aceita o CNPJ com letras (novo formato da Receita Federal).'] },
    ],
  },
  {
    key: 'compliance.request-detail',
    version: 9,
    path: '/compliance/solicitacoes-titulares/:id',
    tourId: 'compliance.request-detail',
    changes: [
      { version: 2, items: ['O botão "Baixar dados do titular" aparece só para quem tem acesso a todos os credores: o arquivo traz o titular em todos eles, sem máscara.'] },
      {
        version: 3,
        items: ['Sem acesso a todos os credores, "Baixar dados do titular" aparece desabilitado e explica o motivo ao passar o mouse, tocar ou chegar pelo teclado.'],
      },
      { version: 4, items: ['Atribuir e Recusar em cinza ao lado da próxima ação (em azul); para voltar à lista, use a trilha no topo.'] }, { version: 5, items: ['Atribuir: a lista mostra só quem pode atender a solicitação (ativo, atende solicitações de titulares e com acesso a todos os credores), com a lista inteira visível no diálogo.'] },
      {
        version: 6,
        items: [
          'Confirmação de tratamento e informação sobre compartilhamento: cartão "Resposta sugerida" com credores, prestadores, escritórios e integrações, cada um com o link para a evidência.',
          'Alertas com atalho: prestador sem cadastro de operador e credor sem base legal vigente.',
          '"Usar como resposta" abre a conclusão com o texto preenchido e editável; nada é enviado sozinho.',
        ],
      },
      {
        version: 7,
        items: [
          'A resposta sugerida só é montada quando você clica em "Montar resposta sugerida" (a consulta lê dados do titular e fica registrada); "Montar de novo" refaz a consulta.',
          'Operadores cadastrados à mão (ex.: hospedagem) entram na tabela e no texto com a finalidade do cadastro.',
        ],
      },
      {
        version: 8,
        items: ['Depois da eliminação dos dados, "Avisos aos credores" leva aos avisos que a eliminação abriu para cada credor com títulos do titular.'],
      },
      {
        version: 9,
        items: [
          'A pessoa eliminada não volta: a importação e o cadastro a recusam, e o cartão "Retorno do titular" mostra cada tentativa para você manter a recusa ou liberar o retorno com motivo.',
          'Depois de executada a ação, o pedido não pode mais ser recusado, só concluído.',
        ],
      }],
  },
  { key: 'compliance.erasure-notices', version: 1, path: '/compliance/avisos-credores', tourId: 'compliance.erasure-notices' },
  {
    key: 'compliance.erasure-notice-detail',
    version: 2,
    path: '/compliance/avisos-credores/:id',
    tourId: 'compliance.erasure-notice-detail',
    changes: [
      {
        version: 2,
        items: ['Novo quadro "Pedidos de novo arquivo": os arquivos de importação do credor com linhas do titular e se o pedido de um arquivo sem essas linhas já foi enviado, com data, canal e quem registrou.'],
      },
    ],
  },
  {
    key: 'compliance.retention',
    version: 5,
    path: '/compliance/retencao',
    tourId: 'compliance.retention',
    changes: [
      { version: 2, items: ['"Executar" só aparece para quem também atende titulares, porque a execução anonimiza dados; "Simular" continua para todos que gerenciam a retenção.'] },
      {
        version: 3,
        items: ['Sem a permissão de atender titulares, "Executar" volta a aparecer, desabilitado, e explica o motivo ao passar o mouse, tocar ou chegar pelo teclado.'],
      },
      {
        version: 4,
        items: [
          'Todas as categorias aparecem, inclusive as ainda não configuradas, com "Configurar".',
          'Os prazos do portal (pedidos de acesso vencidos, controle de tentativas, IP e navegador das sessões) e do score (histórico dos casos e fotografias para treino) agora ficam nesta tela: cada assessoria vê o padrão do sistema e pode ajustá-lo com o próprio encarregado de dados. Nessas categorias o descarte está sempre ativo; só o prazo muda, em dias.',
          '"Usar o padrão" apaga o prazo da assessoria e a categoria volta a seguir o padrão do sistema.',
        ],
      },
      {
        version: 5,
        items: ['Nova categoria "Portal do credor: mensagens e pedidos": o texto e os documentos das conversas com o credor saem depois do prazo, contado do encerramento. O padrão é de 5 anos e o descarte está sempre ativo.'],
      },
    ],
  },
  { key: 'compliance.vulnerability', version: 1, path: '/compliance/vulnerabilidade', tourId: 'compliance.vulnerability' },
  { key: 'compliance.complaints', version: 1, path: '/compliance/reclamacoes', tourId: 'compliance.complaints' },
  {
    key: 'compliance.complaint-config',
    version: 1,
    path: '/compliance/reclamacoes/configuracao',
    tourId: 'compliance.complaint-config',
  },
  { key: 'compliance.complaint-detail', version: 1, path: '/compliance/reclamacoes/:id', tourId: 'compliance.complaint-detail' },
  {
    key: 'organization.creditors',
    version: 2,
    path: '/organizacao/credores',
    tourId: 'organization.creditors',
    changes: [{ version: 2, items: ['O campo "CNPJ ou CPF" aceita o CNPJ com letras (novo formato da Receita Federal).'] }],
  },
  {
    key: 'organization.creditor-detail',
    version: 7,
    path: '/organizacao/credores/:id',
    tourId: 'organization.creditor-detail',
    changes: [
      { version: 3, items: ['Inativar credor passou para o menu "Mais ações" (⋯) no cabeçalho da ficha.'] },
      {
        version: 4,
        items: ['Nova seção "Portal do credor": liberar o portal e convidar as pessoas do credor por e-mail, com perfil; refazer o acesso de quem perdeu o autenticador e revogar.'],
      },
      {
        version: 5,
        items: ['"Configurações do portal" na seção Portal do credor: endereço próprio do credor, com as cores e o logotipo dele na entrada, na ativação, na troca de senha, nos e-mails e no portal, a prévia na hora e "Usar a marca do portal do devedor".'],
      },
      {
        version: 6,
        items: ['Novo cartão "Relacionados": a política de cobrança e o portal de autonegociação do credor, ou o atalho para criá-los.'],
      },
      { version: 7, items: ['Relacionados: o modelo do termo de acordo do credor (modelo próprio vigente, rascunho ou o padrão da plataforma), para quem cuida dos modelos.'] },
    ],
  },
  {
    key: 'organization.portfolios',
    version: 2,
    path: '/organizacao/carteiras',
    tourId: 'organization.portfolios',
    changes: [
      {
        version: 2,
        items: ['Regime da carteira: consumo (padrão, com as regras do CDC) ou empresarial (dívida entre empresas, sem o alerta de multa acima de 2% na revisão da carga e sem superendividamento). Mudar pede motivo e fica na auditoria.'],
      },
    ],
  },
  {
    key: 'organization.settings',
    version: 4,
    path: '/organizacao/configuracoes',
    tourId: 'organization.settings',
    changes: [
      { version: 2, items: ['Nova seção "Contatos recebidos", que antes tinha tela própria no menu: o prazo em que o telefone, e-mail ou endereço recebido numa nova carga aparece como "Novo". Quem não configura a assessoria vê só essa seção.'] },
      { version: 3, items: ['Tour guiado da tela e "Contatos recebidos" na busca rápida (Ctrl + K).'] },
      { version: 4, items: ['Se outra pessoa ou a equipe da plataforma alterar o cadastro enquanto você edita, o sistema avisa e pede para recarregar antes de salvar, sem apagar a outra alteração.'] },
    ],
  },
  {
    key: 'organization.costs',
    version: 2,
    path: '/organizacao/custos',
    tourId: 'organization.costs',
    changes: [{ version: 2, items: ['Aba "Faturas": valor cobrado por canal no mês, ao lado da estimativa, para conciliar a margem.'] }],
  },
  {
    key: 'governance.access-log',
    version: 3,
    path: '/governanca/log-de-acesso',
    tourId: 'governance.access-log',
    changes: [{ version: 2, items: ['O filtro por usuário só aparece para quem pode consultar o cadastro de usuários.'] }, { version: 3, items: ['A tabela cabe na largura da tela: IP e rota longos quebram dentro da célula, sem barra de rolagem lateral.'] }],
  },
  {
    key: 'governance.audit',
    version: 2,
    path: '/governanca/auditoria',
    tourId: 'governance.audit',
    changes: [{ version: 2, items: ['Os filtros por autor e por credor só aparecem para quem pode consultar usuários e credores, respectivamente.'] }],
  },
  { key: 'account.profile', version: 1, path: '/conta/perfil' },
  { key: 'account.password', version: 1, path: '/conta/senha' },
  { key: 'account.mfa', version: 1, path: '/conta/mfa' },
  { key: 'account.sessions', version: 1, path: '/conta/sessoes' },
  {
    key: 'platform.tenants',
    version: 4,
    path: '/plataforma/assessorias',
    tourId: 'platform.tenants',
    changes: [
      { version: 2, items: ['Reenviar o convite do administrador inicial enquanto a assessoria não tiver administrador ativo.'] },
      { version: 3, items: ['Editar dados: corrigir razão social, nome fantasia e CNPJ com motivo; o identificador de acesso, só antes do primeiro uso. A assessoria vê a correção na auditoria e recebe aviso por e-mail.', 'Tour guiado da tela.'] },
      { version: 4, items: ['O CNPJ da assessoria aceita letras (novo formato da Receita Federal).'] },
    ],
  },
  {
    key: 'platform.billing',
    version: 3,
    path: '/plataforma/faturamento',
    tourId: 'platform.billing',
    changes: [{ version: 3, items: ['Ranking cabe na tela sem rolagem lateral: posição junto do nome, projeção abaixo do valor até agora e cabeçalhos mais curtos.'] }, { version: 2, items: ['Assessorias suspensas no ranking, com selo e valores zerados.', 'Chamadas não cobráveis e recusadas na autenticação, e atalho para os tokens de cada assessoria.'] }],
  },
  {
    key: 'platform.billing-tenant',
    version: 2,
    path: '/plataforma/faturamento/:tenantId',
    tourId: 'platform.billing-tenant',
    changes: [{ version: 2, items: ['Tráfego da API por credor e token: cobrável, não cobrável e recusado (com o motivo).', 'Controle dos tokens: pausar (com retomada automática opcional), retomar e revogar, um a um ou todos.', 'Assessoria suspensa: selo, valores zerados e sem extrato.'] }],
  },
  { key: 'platform.company-registry', version: 1, path: '/plataforma/base-do-cnpj', tourId: 'platform.company-registry' },
  { key: 'publicapi.platform-charges', version: 1, path: '/integracoes/cobranca-plataforma', tourId: 'publicapi.platform-charges' },
  { key: 'app.pending-work', version: 1, path: '/pendencias' },
  // portal do credor (moldura própria, fora do shell): o Início tem tour leve, iniciado pelo botão da tela e sem
  // gravar o desfecho; as novidades destas telas ainda não aparecem no portal
  { key: 'creditor.home', version: 1, path: '/credor/:slug/inicio', tourId: 'creditor.home' },
  {
    key: 'creditor.statements',
    version: 2,
    path: '/credor/:slug/prestacao-de-contas',
    tourId: 'creditor.statements',
    changes: [
      {
        version: 2,
        items: [
          '"Arquivo de baixas" (perfis Financeiro e Gestão de recuperação): planilha dos pagamentos, estornos e descontos do período escolhido, para dar baixa no sistema do credor, com o código de integridade conferido no download.',
          '"Conhecer a tela" apresenta o período em aberto, os demonstrativos e o arquivo de baixas.',
        ],
      },
    ],
  },
  {
    key: 'creditor.statement',
    version: 4,
    path: '/credor/:slug/prestacao-de-contas/:id',
    tourId: 'creditor.statement',
    changes: [
      {
        version: 2,
        items: [
          '"O que entrou neste demonstrativo": cada pagamento, estorno e desconto por título, com o acordo, a divisão do valor, os honorários, a comissão e o efeito no repasse; o estorno leva ao pagamento estornado.',
        ],
      },
      {
        version: 3,
        items: ['O número do título em "O que entrou neste demonstrativo" leva à ficha do título, com a situação na cobrança, o acordo e os outros pagamentos.'],
      },
      {
        version: 4,
        items: [
          'O demonstrativo lista todo valor recebido no período, inclusive parcelas de acordos que seguem em andamento. A coluna "Situação logo depois" mostra o acordo ("Acordo em andamento", "Acordo quitado"…) e as parcelas daquela linha, como "parcela 4 de 6".',
        ],
      },
    ],
  },
  { key: 'creditor.disputes', version: 1, path: '/credor/:slug/contestacoes' },
  {
    key: 'creditor.dispute',
    version: 8,
    path: '/credor/:slug/contestacoes/:id',
    changes: [
      {
        version: 2,
        items: ['Contestação de produto ou serviço: veja o que o devedor pede e os dados da compra, e diga na resposta o que você decide (aceitar a devolução, trocar ou consertar, dar abatimento, cancelar ou recusar).'],
      },
      {
        version: 3,
        items: ['Depois de aceitar a devolução, veja até quando a assessoria aguarda o produto e se a devolução foi confirmada.'],
      },
      {
        version: 4,
        items: [
          '"Informar recebimento": diga se o produto devolvido chegou (e quando). "Não recebi" fica disponível depois do prazo.',
          'A assessoria confere e confirma. Se não confirmar ou mudar o prazo, a ficha avisa e você pode informar de novo.',
        ],
      },
      {
        version: 5,
        items: [
          '"Mensagens à assessoria": escreva à assessoria e envie até 5 documentos em PDF ou imagem. A ficha mostra até quando a assessoria responde.',
          'A conversa fica só para leitura quando a contestação é encerrada.',
        ],
      },
      {
        version: 6,
        items: ['Cada título contestado leva à ficha do título, com a situação na cobrança, o acordo e os pagamentos.'],
      },
      {
        version: 7,
        items: ['"Ver tudo deste devedor", ao lado dos títulos (perfis Gestão de recuperação, Financeiro, Jurídico e Compliance), abre a ficha do devedor com todos os títulos dele neste credor e o que aconteceu na cobrança.'],
      },
      {
        version: 8,
        items: [
          '"Mensagens à assessoria" mostra quem respondeu, com o primeiro nome e a inicial do sobrenome.',
          'A resposta da assessoria pode trazer documentos. Quem baixa são os perfis Gestão de recuperação e Jurídico.',
        ],
      },
    ],
  },
  {
    key: 'creditor.titles',
    version: 3,
    path: '/credor/:slug/titulos',
    tourId: 'creditor.titles',
    changes: [
      { version: 3, items: ['Título em acordo: embaixo do selo "Em acordo" aparecem só as parcelas pagas (ex.: "2 de 6 parcelas pagas").'] },
      {
        version: 2,
        items: ['"Ver tudo deste devedor", sob o número de cada título (perfis Gestão de recuperação, Financeiro, Jurídico e Compliance), abre a ficha do devedor: os títulos dele neste credor e o que aconteceu na cobrança.'],
      },
    ],
  },
  {
    key: 'creditor.title',
    version: 5,
    path: '/credor/:slug/titulos/:titleId',
    tourId: 'creditor.title',
    changes: [
      {
        version: 2,
        items: [
          '"Suspender cobrança" (perfil Gestão de recuperação): suspende na hora o título ou toda a cobrança do devedor nesta carteira, com o motivo e o código do autenticador. A assessoria é avisada.',
          '"Enviar instrução": escreve à assessoria sobre este título ou este devedor, já com o local preenchido.',
        ],
      },
      {
        version: 3,
        items: [
          'Depois de suspender, o aviso leva ao pedido da suspensão; no título suspenso por você, "Ver o pedido da suspensão" e "Pedir a retomada".',
          'Título já suspenso pela assessoria: só a suspensão do devedor fica disponível. Com o motivo "Situação do devedor", os detalhes vão numa instrução própria, que só a equipe de conformidade lê.',
        ],
      },
      {
        version: 4,
        items: ['A situação do acordo usa os mesmos nomes do demonstrativo: "Acordo em andamento", "Acordo quitado", "Acordo quebrado"…'],
      },
      {
        version: 5,
        items: ['"Ver tudo deste devedor" (perfis Gestão de recuperação, Financeiro, Jurídico e Compliance) abre a ficha do devedor: todos os títulos dele neste credor e o que aconteceu na cobrança, mês a mês.'],
      },
    ],
  },
  {
    key: 'creditor.debtor',
    version: 2,
    path: '/credor/:slug/titulos/:titleId/devedor',
    tourId: 'creditor.debtor',
    changes: [
      { version: 2, items: ['"Enviar instrução" abre em nova aba e já vale para o devedor do título; a ficha fica onde estava.', '"Ver o acordo" no resumo; o pagamento recebido para um título só leva aos pagamentos do título.'] },
    ],
  },
  { key: 'creditor.payments', version: 1, path: '/credor/:slug/pagamentos' },
  {
    key: 'creditor.request-new',
    version: 4,
    path: '/credor/:slug/pedidos/novo',
    changes: [
      { version: 4, items: ['Vinda da ficha "Devedor", "Vale para" já começa no devedor do título.'] },
      { version: 3, items: ['Suspender a partir de um título: a orientação diz quem suspende na hora (Gestão de recuperação), leva num clique a "Informação" ou "Situação do devedor", e "Vale para" fica em branco até você escolher "Carteira inteira" ou "Todas as carteiras".'] },
      { version: 2, items: ['"Vale para" mostra só os locais permitidos para o assunto; se as carteiras não carregarem, "Tentar novamente".'] },
    ],
  },
  {
    key: 'creditor.request',
    version: 3,
    path: '/credor/:slug/pedidos/:requestId',
    changes: [
      { version: 3, items: ['Pedido sobre um título: "Ver tudo deste devedor" (perfis Gestão de recuperação, Financeiro, Jurídico e Compliance) abre a ficha do devedor ao lado de "Abrir o título".'] },
      { version: 2, items: ['Logo depois do envio, a ficha confirma que a instrução chegou; voltar leva à lista na mesma aba e página.'] },
    ],
  },
  {
    key: 'creditor.requests',
    version: 2,
    path: '/credor/:slug/pedidos',
    tourId: 'creditor.requests',
    changes: [{ version: 2, items: ['"Meus pedidos" no menu mostra quantos pedidos aguardam o credor; sem aba escolhida, a lista abre em "Aguardando você" quando há algum.'] }],
  },
  {
    key: 'creditor.activity',
    version: 3,
    path: '/credor/:slug/atividade',
    changes: [
      {
        version: 2,
        items: ['Na aba "Do seu time", cada consulta do nome de um devedor aparece como "Consultou o nome do devedor", com o link para o título.'],
      },
      {
        version: 3,
        items: ['Instruções enviadas, mensagens nos pedidos e suspensões feitas pelo portal aparecem na atividade, com o link para o pedido ou o título.'],
      },
    ],
  },
  { key: 'help.center', version: 1, path: '/ajuda' },
  { key: 'help.module', version: 1, path: '/ajuda/:modulo' },
];

/** Encontra a tela de uma URL (`/admin/usuarios/123?x=1` → `admin.user-detail`). */
export function findScreen(url: string, screens: readonly ScreenGuide[] = SCREENS): ScreenGuide | undefined {
  const path = normalize(url);
  const segments = path.split('/');
  return screens.find((screen) => {
    const pattern = normalize(screen.path).split('/');
    return pattern.length === segments.length && pattern.every((part, i) => part.startsWith(':') || part === segments[i]);
  });
}

function normalize(url: string): string {
  const path = url.split(/[?#]/)[0] ?? '/';
  const trimmed = path.length > 1 ? path.replace(/\/+$/, '') : path;
  return trimmed || '/';
}
