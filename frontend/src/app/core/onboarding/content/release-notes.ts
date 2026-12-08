import { ReleaseNote } from '../onboarding.models';

/** Central de novidades, da mais recente para a mais antiga. */
export const RELEASE_NOTES: readonly ReleaseNote[] = [
  {
    version: 51,
    date: '2026-12-07',
    title: 'Consulta de títulos no portal do credor',
    items: [
      { text: 'No portal do credor, o menu "Títulos" busca um título pelo número do título ou do contrato e mostra a situação dele na cobrança (em cobrança, sem cobrança em andamento, em acordo com as parcelas pagas, suspenso e o motivo, no jurídico, quitado, cancelado ou devolvido). A ficha do título traz o acordo, os pagamentos e estornos com o link para o demonstrativo, os pagamentos informados e as contestações, e o atalho "Informar pagamento" com o título já na lista.', route: '/organizacao/credores' },
      { text: 'Os perfis Gestão de recuperação, Financeiro e Jurídico do credor podem consultar o nome do devedor na ficha do título, com limite diário. Cada consulta fica registrada e aparece em "Minha atividade" do time do credor.', route: '/organizacao/credores' },
    ],
  },
  {
    version: 50,
    date: '2026-12-04',
    title: 'CNPJ com letras',
    items: [
      { text: 'O sistema aceita o CNPJ com letras, novo formato da Receita Federal: 12 letras ou números e os 2 dígitos finais. A busca de devedores encontra a empresa pelo CNPJ completo, e os cadastros de devedor, credor, escritório parceiro e assessoria aceitam o novo formato. As letras aparecem sempre em maiúsculas, mesmo digitadas em minúsculas.', route: '/devedores' },
      { text: 'Na fila de solicitações de titulares, o filtro "CPF/CNPJ do titular" aceita o CNPJ com letras.', route: '/compliance/solicitacoes-titulares' },
      { text: 'No portal do devedor, a empresa entra com o CNPJ com letras; no celular, o campo abre o teclado com letras.', route: '/autonegociacao' },
    ],
  },
  {
    version: 49,
    date: '2026-12-02',
    title: 'Prestação de contas transparente e arquivo de baixas do credor',
    items: [
      { text: 'No portal do credor, a ficha do demonstrativo mostra o que entrou nele: cada pagamento, estorno e desconto por título, com o acordo, a divisão do valor (principal, juros, multa, encargos e honorários), os honorários, a comissão com o percentual e o efeito no repasse, com as somas por tipo para conferir com o Recuperado. O titular com dados eliminados aparece com o número mascarado.', route: '/prestacao-de-contas/demonstrativos' },
      { text: 'Os perfis Financeiro e Gestão de recuperação do credor baixam o "Arquivo de baixas" do período que escolherem, para dar baixa no sistema deles: pagamentos confirmados (e conciliados, quando a carteira exige), estornos e descontos, cada linha com o demonstrativo em que o valor foi incluído ou em branco quando ainda vai entrar no próximo. O download aparece em "Minha atividade".', route: '/prestacao-de-contas/demonstrativos' },
      { text: 'O estorno de um pagamento que concedeu desconto também estorna o desconto: no razão do título aparece o lançamento "Estorno do desconto" e o saldo volta inteiro.', route: '/titulos' },
    ],
  },
  {
    version: 48,
    date: '2026-12-02',
    title: 'Portal do credor com a marca do credor',
    items: [
      { text: 'Na ficha do credor, "Configurações do portal" dá ao credor um endereço próprio no portal do credor, com as cores e o logotipo dele na entrada, na ativação, na troca de senha, nos e-mails e no portal. A prévia mostra o resultado antes de salvar, e "Usar a marca do portal do devedor" aproveita a marca já cadastrada. O endereço da assessoria continua valendo, sem a marca.', route: '/organizacao/credores' },
    ],
  },
  {
    version: 47,
    date: '2026-11-30',
    title: 'Portal do devedor: recarregar não pede novo código',
    items: [
      { text: 'No portal do devedor, recarregar a página continua no mesmo acesso, sem novo código, até o devedor sair ou fechar o navegador. Entrar de novo no mesmo navegador encerra o acesso anterior. Os limites de 15 minutos parado e 1 hora no total continuam, e o portal lembra o devedor de sair ao terminar quando usa aparelho de outra pessoa.', route: '/autonegociacao' },
    ],
  },
  {
    version: 46,
    date: '2026-11-26',
    title: 'Baixas informadas pelo credor',
    items: [
      { text: 'Nova tela em Pagamentos: os pagamentos feitos diretamente ao credor (informados pela integração, pelo portal do credor ou por um operador), com canal, situação, totais e o aviso "Comprovante sem verificação de vírus"; e, em outra aba, os títulos que a carga do credor zerou ou suspendeu por pagamento ou cancelamento informado.', route: '/pagamentos/baixas-do-credor' },
      { text: 'Na aprovação, o pagamento da integração do credor com o acesso revogado, pausado pela plataforma ou expirado (ou com a integração não encontrada) aparece em destaque, com o motivo, e pede a confirmação de que você conferiu com o credor.', route: '/pagamentos/aprovacoes' },
      { text: 'O aviso de pagamento em aprovação no acordo e na estação diz por onde ele foi informado; no razão do título, "Ver pagamento" abre a ficha do pagamento.', route: '/pagamentos' },
    ],
  },
  {
    version: 45,
    date: '2026-11-25',
    title: 'Selo "Pago ao credor" nos títulos',
    items: [
      { text: 'Título com parte paga diretamente ao credor (sem passar pela assessoria) mostra o selo "Pago ao credor" na lista, na ficha do devedor, na estação de cobrança e no detalhe, com o valor e o lançamento marcado no razão.', route: '/titulos?recebido=credor' },
      { text: 'Novo filtro "Recebimento" na lista de títulos e "Pago ao credor" nos pagamentos do acordo. O estorno do pagamento tira o selo.', route: '/titulos?recebido=credor' },
    ],
  },
  {
    version: 44,
    date: '2026-11-25',
    title: 'Pagamentos informados pela integração do credor',
    items: [
      { text: 'O pagamento que a integração do credor informa (recebido diretamente pelo credor) mostra "Integração do credor" e o nome da integração (token), em vez de um operador; na lista, a origem diz "Informado pela integração do credor".', route: '/pagamentos' },
      { text: 'Novo limite para a integração: a soma de todas as integrações (tokens) do mesmo credor nas últimas 24 h; acima dele, o pagamento vai para Aprovação de pagamentos ("Soma da integração do credor").', route: '/pagamentos/aprovacoes' },
    ],
  },
  {
    version: 43,
    date: '2026-11-25',
    title: 'Prazo do selo “Novo” mais fácil de achar',
    items: [
      { text: 'A busca rápida (Ctrl + K) acha "Contatos recebidos" (também por "contato novo" ou "selo novo") e abre direto na seção das Configurações.', route: '/organizacao/configuracoes#contatos-recebidos' },
      { text: 'No cadastro de fila (critério "Só devedores com contato novo") e no filtro "Com contato novo" da lista de devedores, o atalho "Ajustar o prazo do selo “Novo”" abre essa seção em nova aba (para quem edita devedores).', route: '/cobranca/filas' },
      { text: 'Configurações da assessoria ganhou um tour guiado.', route: '/organizacao/configuracoes' },
    ],
  },
  {
    version: 42,
    date: '2026-11-25',
    title: 'Contatos recebidos dentro das Configurações da assessoria',
    items: [
      { text: '"Contatos recebidos" (prazo do selo “Novo”) agora é uma seção de Organização › Configurações: um item a menos no menu. Quem não configura a assessoria vê só essa seção.', route: '/organizacao/configuracoes' },
    ],
  },
  {
    version: 41,
    date: '2026-11-25',
    title: 'Faturamento da API só para quem tem preço; ajustes no menu e nas filas',
    items: [
      { text: 'A posição do credor e os extratos da API deixam de mostrar faturamento (e R$ 0,00) quando o contrato do credor não tem preço de uso: só o consumo aparece.', route: '/posicao-credor' },
      { text: 'Menu lateral: o item aberto não quebra mais a linha (ex.: "Plataformas de telefonia" e "Cobrança da plataforma") e é marcado por uma barra à esquerda.' },
      { text: 'Filas de cobrança: o código da fila aparece separado do nome, em cinza.', route: '/cobranca/filas' },
      { text: 'Espaço padrão entre cartões, tabelas e botões em todas as telas (ex.: Classificação de desempenho e Operadores e suboperadores) e atalhos de configuração separados do texto.' },
    ],
  },
  {
    version: 40,
    date: '2026-11-25',
    title: 'Portal do credor: pagamento recebido diretamente',
    items: [
      { text: 'No portal do credor, a pessoa do credor informa o pagamento que o devedor fez diretamente a ela, com os números dos títulos, o comprovante e o código do autenticador. O informe chega sempre em Aprovação de pagamentos; na recusa, a assessoria escolhe o motivo que o credor vê.', route: '/pagamentos/aprovacoes' },
      { text: 'Comprovantes e documentos em PDF com conteúdo ativo (JavaScript, arquivo embutido ou ação automática) passam a ser recusados em todos os registros de pagamento e nas respostas de contestação.', route: '/pagamentos' },
    ],
  },
  {
    version: 39,
    date: '2026-11-24',
    title: 'Portal do credor: contestações',
    items: [
      { text: 'No portal do credor, a pessoa do credor vê as contestações em que a assessoria pediu a posição dela, lê o pedido, baixa os documentos e responde com a posição, um resumo e até 5 documentos. A resposta aparece na contestação com a origem "Portal do credor", os documentos passam pela verificação de segurança e a decisão continua com a assessoria.', route: '/cobranca/contestacoes' },
    ],
  },
  {
    version: 38,
    date: '2026-11-24',
    title: 'Extrato importado não confirma pagamento sozinho',
    items: [
      { text: 'Crédito de extrato que cita uma cobrança Pix ou boleto do sistema vira pagamento para outra pessoa aprovar em "Aprovação de pagamentos": só depois da aprovação a parcela ou o título é baixado. Quem importou o extrato não aprova.', route: '/pagamentos/aprovacoes' },
      { text: 'Extrato enviado por quem informou um pagamento externo não concilia esse pagamento: vira a divergência "Extrato de quem informou", para outra pessoa conferir com o banco e vincular.', route: '/pagamentos/divergencias' },
    ],
  },
  {
    version: 37,
    date: '2026-11-24',
    title: 'Portal do credor: prestação de contas',
    items: [
      { text: 'No portal do credor, a pessoa do credor vê os demonstrativos enviados, baixa os arquivos e aceita (com o código do autenticador) ou contesta. A ficha do demonstrativo mostra quando a resposta veio do próprio credor pelo portal; o registro feito pela assessoria continua valendo.', route: '/prestacao-de-contas/demonstrativos' },
    ],
  },
  {
    version: 36,
    date: '2026-11-24',
    title: 'Portal do credor: acesso das pessoas do credor',
    items: [
      { text: 'Na ficha do credor, a seção "Portal do credor" libera o portal e convida as pessoas do credor por e-mail, cada uma com o seu perfil. Elas entram com senha e autenticador; você refaz o acesso ou revoga quando precisar.', route: '/organizacao/credores' },
    ],
  },
  {
    version: 35,
    date: '2026-11-24',
    title: 'Relatório de margem mais legível, atalho do Início e rolagem',
    items: [
      { text: 'No painel e no relatório completo de margem, as carteiras abertas aparecem como um grupo do credor (recuadas, sombreadas e com ícone de pasta); abra pelo nome do credor. No relatório, "Abrir todas as carteiras" mostra todas de uma vez.', route: '/paineis/margem' },
      { text: 'Na barra superior, o atalho para o Início agora é a casinha, o mesmo ícone do item "Início" do menu.', route: '/' },
      { text: 'Listas completas e tabelas largas não mostram mais barra de rolagem vertical sem função: o cartão cresce com a lista e só a tabela rola para o lado quando falta largura.', route: '/paineis' },
    ],
  },
  {
    version: 34,
    date: '2026-11-23',
    title: 'Painéis mais enxutos e prévia de template',
    items: [
      { text: 'No painel de margem, a tabela por credor mostra só receita, custo total, margem líquida e tendência dos 10 primeiros credores, com "Outros" somando o resto; "Relatório completo" abre em nova aba todas as colunas, o custo por categoria, a busca e todos os credores, com os mesmos filtros.', route: '/paineis/margem' },
      { text: 'No painel operacional, "Carteira por credor" mostra os 5 maiores credores e a barra "Outros"; "Ver todos" abre a lista completa.', route: '/paineis' },
      { text: 'Ao iniciar uma conversa com template, a prévia já vem com o primeiro nome do devedor e o credor e muda enquanto você digita os valores; o que falta aparece entre colchetes.', route: '/conversas' },
    ],
  },
  {
    version: 33,
    date: '2026-11-17',
    title: 'Painéis com muitos credores',
    items: [
      { text: 'Gráficos de ranking mostram os primeiros e a barra "Outros" com a soma do resto, com o aviso de quantos aparecem; "Ver todos" abre a lista completa no próprio cartão, com busca, ordenação e total.', route: '/paineis' },
      { text: 'Clicar numa barra filtra o painel por aquele credor, carteira, pessoa, equipe ou canal; o chip acima dos cartões e o "voltar" desfazem.', route: '/paineis' },
      { text: 'Tabelas longas dos painéis mostram 25 linhas por vez, com "Mostrar mais"; na margem por carteira, busca por credor ou carteira.', route: '/paineis/margem' },
    ],
  },
  {
    version: 32,
    date: '2026-11-12',
    title: 'Margem por carteira: fatura, tendência e mapa',
    items: [
      { text: 'Na configuração de custos, aba "Faturas": informe o valor cobrado por canal no mês (telefonia, WhatsApp, SMS, e-mail e inteligência artificial) ao lado da estimativa.', route: '/organizacao/custos' },
      { text: 'No painel de margem, escolha "Conciliado com a fatura": a diferença entre fatura e estimativa é rateada pelo uso de cada credor e carteira, e o quadro "Ajuste pela fatura" explica cada canal.', route: '/paineis/margem' },
      { text: 'Coluna "Tendência" com a margem líquida dos últimos 6 meses e o mapa "Carteiras: margem × volume recuperado", com os quadrantes rende e escala, rende pouco, consome e revisar contrato.', route: '/paineis/margem' },
      { text: 'Custo de pessoas mais justo: quem atende vários devedores ao mesmo tempo tem a hora dividida entre os atendimentos, sem contar a mesma hora duas vezes, e as respostas no chat passam a entrar no tempo trabalhado.', route: '/paineis/margem' },
    ],
  },
  {
    version: 31,
    date: '2026-11-12',
    title: 'Distribuição por desempenho',
    items: [
      { text: 'Nova tela "Classificação de desempenho": nível A a D de cada negociador pela qualidade (monitoria) e pela eficiência (recuperado × esperado), com a matriz parametrizável, revisão e ajuste com motivo pela supervisão e publicação pela gestão.', route: '/remuneracao/classificacao' },
      { text: 'No "Meu desempenho", o cartão "Seu nível de distribuição" mostra o seu nível e o que o compõe (quartis e base), sem a posição nem os colegas.', route: '/remuneracao/desempenho' },
      { text: 'Filas com estratégia "Por nível de desempenho": níveis altos recebem primeiro os casos de maior valor esperado e mais casos; 15% em rodízio.', route: '/cobranca/filas' },
      { text: 'Distribuição automática por horário em cada fila.', route: '/cobranca/filas' },
    ],
  },
  {
    version: 30,
    date: '2026-11-12',
    title: 'Margem por carteira e credor',
    items: [
      { text: 'Novo painel "Margem por carteira": receita, custo por categoria (pessoas, inteligência artificial, telefonia, mensagens, comissão, jurídico, ociosidade e custos fixos), margem de contribuição, margem líquida, custo por real recuperado e por acordo cumprido, por credor e carteira e mês a mês, com exportação.', route: '/paineis/margem' },
      { text: 'Nova configuração "Custos operacionais": faixas de custo por cargo e a faixa de cada pessoa (sem valor individual), tarifas de canal, câmbio do dólar para a inteligência artificial e custos fixos com a regra de rateio.', route: '/organizacao/custos' },
    ],
  },
  {
    version: 29,
    date: '2026-11-12',
    title: 'Histórico de acordos e ficha lateral mais legível',
    items: [
      { text: 'Aba "Acordos" no caso e na ficha do devedor: resumo (acordos, em vigor, cumprimento e total pago) e cada acordo com a situação e as parcelas, aberto numa aba nova.', route: '/negociacao/acordos' },
      { text: 'Ficha do devedor no painel ao lado da estação: listas em linhas com o resumo e "Mais detalhes", sem rolagem lateral (no celular também).', route: '/cobranca/fila' },
      { text: 'Recuperação judicial, extrajudicial e falência da empresa aparecem no selo de atenção especial e podem ser marcadas por ali.', route: '/devedores' },
    ],
  },
  {
    version: 28,
    date: '2026-11-11',
    title: 'Contato novo, cobrança de empresas e melhor forma de contato',
    items: [
      { text: 'Contato recebido numa nova carga para um devedor que já existia mostra o selo "Novo" até a primeira tentativa; filas, segmentos e a lista de devedores filtram por ele, e o discador liga primeiro para o número novo.', route: '/devedores' },
      { text: 'Prazo do selo "Novo" ajustável por assessoria (padrão de 30 dias).', route: '/organizacao/configuracoes' },
      { text: 'Empresas: nome fantasia, matriz e filiais, pessoa de contato com o papel dela e representantes que podem negociar; no portal, o acordo da empresa fecha com um representante confirmado ou passa a um atendente.', route: '/devedores' },
      { text: 'Carteira de consumo ou empresarial, e registro de recuperação judicial ou falência, que suspende a cobrança da empresa em todos os credores.', route: '/organizacao/carteiras' },
      { text: 'Cartão "Melhor forma de contato" no caso e na ficha do devedor, e a nova tela de inteligência de contato: melhor horário, canal preferido, tentativas até o atendimento e contatos até o acordo cumprido.', route: '/score/contato' },
    ],
  },
  {
    version: 27,
    date: '2026-11-11',
    title: 'Prazos de retenção num lugar só',
    items: [
      { text: 'Retenção de dados: todas as categorias aparecem, mesmo as ainda não configuradas, com "Configurar" para definir o prazo.', route: '/compliance/retencao' },
      { text: 'Os prazos de guarda dos dados de acesso ao portal e do histórico usado pelo score agora são ajustáveis por assessoria na mesma tela, partindo do padrão do sistema; nessas categorias o descarte não pode ser desligado. "Usar o padrão" volta ao prazo do sistema.', route: '/compliance/retencao' },
      { text: 'Resposta sugerida ao titular: montada só quando você pede ("Montar resposta sugerida") e com os operadores cadastrados à mão, como a hospedagem.', route: '/compliance/solicitacoes-titulares' },
    ],
  },
  {
    version: 26,
    date: '2026-11-11',
    title: 'Resposta sugerida ao titular e cadastro de operadores',
    items: [
      { text: 'Confirmação de tratamento e informação sobre compartilhamento: a solicitação mostra com quem os dados do titular foram compartilhados (credores, prestadores, escritórios e integrações), com link para cada evidência, e sugere a resposta, que você confere e edita antes de concluir.', route: '/compliance/solicitacoes-titulares' },
      { text: 'Novo cadastro de operadores e suboperadores: empresa, finalidade, país, garantia da transferência internacional e contrato; os prestadores em uso sem cadastro aparecem no topo.', route: '/compliance/operadores' },
      { text: 'Ficha do devedor: as solicitações LGPD do titular em "Relacionados", e a fila de solicitações filtrada pelo titular.', route: '/compliance/solicitacoes-titulares' },
      { text: 'Chamadas e gravações: filtro por devedor.', route: '/telefonia/chamadas' },
    ],
  },
  {
    version: 25,
    date: '2026-11-11',
    title: 'Atribuir só a quem pode atuar',
    items: [
      { text: 'Nos campos de responsável (casos, retornos, redistribuição, contestações, conversas, solicitações de titulares, ramais, monitoria, ocorrências, metas, alçadas e jurídico), a lista mostra só quem pode atuar naquele item, só pelo nome, e o sistema recusa quem estiver fora da regra.', route: '/cobranca/casos' },
      { text: 'Em diálogos, a lista de busca aparece inteira, por cima do diálogo, em vez de mostrar só a primeira opção.', route: '/compliance/solicitacoes-titulares' },
      { text: 'Tabelas sem barra de rolagem lateral: Log de acesso, Trilha de auditoria, Títulos, títulos do devedor e da ficha do caso (no painel estreito, o vencimento vai para a dica do atraso).', route: '/governanca/log-de-acesso' },
    ],
  },
  {
    version: 24,
    date: '2026-11-11',
    title: 'Resposta garantida a quem procurou e aviso no portal',
    items: [
      { text: 'Se a resposta a quem procurou não chegar ao devedor, a conversa volta a aguardar e a próxima resposta continua liberada; a liberação vale por até 72 h desde a mensagem do devedor.', route: '/conversas' },
      { text: 'Transferência pedida pelo assistente mantém o devedor aguardando um atendente, e o operador responde sem esbarrar nos limites da cobrança.', route: '/conversas' },
      { text: 'No portal, acima do limite diário de códigos, o devedor vê que pode pedir um novo código a partir de amanhã.', route: '/autonegociacao' },
      { text: 'Saúde das políticas: o uso do desconto ignora as faixas em que a política não prevê desconto.', route: '/negociacao/politicas/saude' },
    ],
  },
  {
    version: 23,
    date: '2026-11-11',
    title: 'Saúde das políticas e atalhos para a configuração',
    items: [
      { text: 'Saúde das políticas: quebra nos primeiros 60 dias, pago sobre acordado, uso do desconto e portal por carteira e faixa de atraso, com sugestões de revisão que você avalia antes de mudar a política.', route: '/negociacao/politicas/saude' },
      { text: 'Na política do assistente, atalhos para configurar perfis de alçada, canais e contas Pix (abrem em nova aba).', route: '/assistente/politicas' },
      { text: 'Importação PDF: escolha o credor antes da carteira; com o mapa salvo do credor em uso, "Salvar mapa" não aparece, e salvar um mapa ajustado substitui a versão anterior sem erro.', route: '/importacao/pdf/nova' },
      { text: 'Consumo da API: o gráfico "Por token" volta a mostrar as barras.', route: '/integracoes/consumo' },
    ],
  },
  {
    version: 22,
    date: '2026-11-11',
    title: 'Conversa com o primeiro nome preenchido e políticas mais legíveis',
    items: [
      { text: 'Na conversa, ao escolher um template, o primeiro nome do devedor já vem preenchido e a prévia aparece pronta.', route: '/conversas' },
      { text: 'O código de acesso ao portal não aparece mais na conversa, e o template dele tem finalidade própria ("Autenticação"), com texto curto só com o código.', route: '/conversas/templates' },
      { text: 'Nas políticas de negociação, cada sobreposição tem um nome legível na aba, e os campos das regras ficam alinhados.', route: '/negociacao/politicas' },
      { text: 'Quem já usa o portal: recrie os templates PORTAL_CODIGO_* com a finalidade "Autenticação (código de acesso)" (no WhatsApp, com nova aprovação da Meta); com outra finalidade, o código não é enviado.', route: '/conversas/templates' },
    ],
  },
  {
    version: 21,
    date: '2026-11-11',
    title: 'Portal do devedor: acesso a qualquer hora e resposta sem bloqueio',
    items: [
      { text: 'O código de acesso ao portal chega a qualquer hora, inclusive à noite, aos domingos e feriados, e pode ser pedido de novo logo em seguida; descadastro e restrições do devedor continuam valendo.', route: '/autonegociacao' },
      { text: 'Quem pediu atendimento pelo portal ou escreveu pelo WhatsApp recebe a resposta do operador sem esbarrar no intervalo mínimo da cobrança, e a caixa de entrada mostra há quanto tempo ele aguarda.', route: '/conversas' },
      { text: 'Em Pedidos do portal, "Abrir conversa" abre direto a conversa do pedido.', route: '/autonegociacao/pedidos' },
    ],
  },
  {
    version: 20,
    date: '2026-11-11',
    title: 'Monitoria: cada avaliador avalia um atendimento uma vez',
    items: [
      { text: 'O atendimento que você já avaliou mostra "Avaliado por você" com a nota no lugar de "Avaliar", no histórico do caso, na conversa e em Chamadas e gravações; outro avaliador ainda pode avaliá-lo.', route: '/remuneracao/qualidade/avaliacoes' },
    ],
  },
  {
    version: 19,
    date: '2026-11-10',
    title: 'Monitoria de qualidade mais rápida e perto do atendimento',
    items: [
      { text: 'Formulário de monitoria refeito: o atendimento avaliado num cartão, escala de 0 a 10 de um clique por critério e a nota ponderada sempre visível.', route: '/remuneracao/qualidade/avaliacoes' },
      { text: 'Ouça a gravação e avalie no mesmo passo; Chamadas e gravações filtra por operador.', route: '/telefonia/chamadas' },
      { text: 'No desempenho por negociador, a nota de monitoria abre as avaliações da pessoa e "Avaliar chamadas" abre as chamadas dela no período.', route: '/remuneracao/desempenho' },
    ],
  },
  {
    version: 18,
    date: '2026-11-08',
    title: 'Busca de devedor, fichas ligadas, aprovações em sequência e conformidade',
    items: [
      { text: 'Busca rápida (Ctrl + K) encontra devedor e caso por nome, CPF/CNPJ completo, telefone completo ou código do título; as fichas mostram o cartão "Relacionados" com os registros ligados que o seu perfil pode abrir.', route: '/devedores' },
      { text: 'Ficha do devedor com "Abrir caso", "Simular" e a aba "Interações" com os contatos de todos os casos.', route: '/devedores' },
      { text: 'Aprovações de propostas, pagamentos informados e correções de valor no mesmo formato: quanto passa da alçada, "Aprovar e abrir a próxima" e "1 de N".', route: '/negociacao/aprovacoes' },
      { text: '"Avaliar este atendimento" a partir da chamada, da conversa ou do histórico do caso; quem só consulta abre o caso sem a estação.', route: '/remuneracao/qualidade/avaliacoes' },
      { text: 'Os números dos painéis abrem a lista com os mesmos filtros quando ela é a base exata do indicador; no celular, os filtros das listas ficam no botão "Filtros (n)".', route: '/paineis' },
      { text: 'Marcador de vulnerabilidade e superendividamento, com selo na ficha e na estação e fila de atendimento cuidadoso; reclamações (Procon, consumidor.gov.br, Bacen, Reclame Aqui) com prazo e responsável; a contestação aberta pelo devedor no portal chega à fila de contestações.', route: '/compliance/reclamacoes' },
    ],
  },
  {
    version: 17,
    date: '2026-11-07',
    title: 'Abas que não cabem ficam em "Mais"',
    items: [
      { text: 'Quando as abas não cabem na largura (por exemplo, a ficha do devedor no painel da estação), as que sobram vão para o botão "Mais N ▾"; com uma delas aberta, o botão mostra o nome dela e quantas outras há.' },
      { text: 'Canal com o credor das contestações organizado por pedido, como uma conversa: o e-mail enviado ao credor e, logo abaixo, os recebidos.' },
    ],
  },
  {
    version: 16,
    date: '2026-11-07',
    title: 'Menu por tarefa e listas que voltam como estavam',
    items: [
      { text: 'O menu mostra só o que é tarefa do seu perfil; as seções recolhem com um clique no título e ficam assim nos outros dispositivos.' },
      { text: 'Filtros, página e ordenação das listas ficam no endereço: abra um registro, volte e a lista e a rolagem continuam onde estavam.', route: '/cobranca/casos' },
      { text: '"Voltar para…" no alto das fichas leva de volta à tela de onde você veio.' },
      { text: 'Casos, propostas e acordos filtram por devedor (nome ou CPF/CNPJ completo) e ordenam pelas colunas com seta.', route: '/negociacao/propostas' },
    ],
  },
  {
    version: 15,
    date: '2026-11-07',
    title: 'Atendimento e acordo sem sair do caso',
    items: [
      { text: 'Início com "Seu dia": próximo caso, retornos de hoje, promessas vencendo e o seu resultado; o supervisor vê as equipes e as filas.', route: '/' },
      { text: 'A estação guarda o atendimento de cada caso: abrir a ficha, o simulador ou outra tela e voltar não zera o cronômetro nem o rascunho.', route: '/cobranca/fila' },
      { text: 'Simulador e ficha do devedor num painel ao lado do caso; o acordo fecha ali: propor, aceite e formalização, Pix e o cartão "Acordo formalizado".', route: '/cobranca/fila' },
      { text: 'Simulador simula sozinho a partir do caso, com "Propor esta oferta" em cada oferta e parcelas como "Entrada + N parcelas".', route: '/negociacao/simulador' },
      { text: 'Caixa de entrada abre na Fila quando não há conversa sua aguardando.', route: '/conversas' },
    ],
  },
  {
    version: 14,
    date: '2026-11-07',
    title: 'Telas mais legíveis e organizadas',
    items: [
      { text: 'Texto mais firme e títulos em destaque; cantos e sombras mais discretos, em todos os temas.' },
      { text: 'Nas fichas, uma ação principal em azul e as demais no menu "Mais ações" (⋯), com a ação irreversível por último; para voltar, use a trilha no topo.', route: '/titulos' },
      { text: 'Indicadores com o mesmo cartão em todas as telas e valores compactos mais precisos ("R$ 1,25 mi").', route: '/paineis' },
      { text: 'No celular: listas em cartões com o nome, os principais dados e a situação; filtros no botão "Filtros"; tema e chat de suporte no menu do usuário.', route: '/devedores' },
      { text: 'Tela de entrada com a marca ao lado do formulário em telas largas.' },
    ],
  },
  {
    version: 13,
    date: '2026-11-05',
    title: 'Mensagem pela estação de cobrança',
    items: [
      { text: 'Botão Mensagem (Alt + W) na estação: inicie o contato por WhatsApp, SMS ou e-mail com um template aprovado, sem sair do caso.', route: '/cobranca/fila' },
      { text: 'Antes de enviar, a decisão do porteiro para cada contato; se o caso já tem conversa aberta no canal, um atalho leva até ela.', route: '/cobranca/fila' },
      { text: 'Aba Conversas na ficha do caso (Alt + 7): todas as conversas do caso, com quem atende e mensagens não lidas.', route: '/cobranca/fila' },
    ],
  },
  {
    version: 12,
    date: '2026-11-03',
    title: 'Entenda cada número sem sair da tela',
    items: [
      { text: 'Ícone "i" ao lado dos indicadores: o que é o valor, como é calculado e o que fazer quando ele sobe ou cai.', route: '/paineis' },
      { text: 'Abre ao passar o mouse, com Tab ou com um toque no celular; "Saiba mais" leva à parte certa do manual.', route: '/paineis/recuperacao' },
      { text: 'Tours dos painéis refeitos: cada passo mostra um indicador e como usá-lo na decisão.', route: '/paineis' },
      { text: 'O chat de suporte explica os mesmos números com os mesmos textos.' },
    ],
  },
  {
    version: 11,
    date: '2026-10-31',
    title: 'Seleção em massa na importação PDF',
    items: [
      { text: 'Filtre os títulos do PDF pela situação, com contadores, pelo devedor ou por texto.', route: '/importacao' },
      { text: 'Marque a página ou todos os títulos do filtro e exclua do lote com um motivo único, ou reinclua.', route: '/importacao' },
      { text: 'Títulos lidos com confiança baixa continuam confirmados um a um; excluí-los em massa é permitido.', route: '/importacao' },
    ],
  },
  {
    version: 10,
    date: '2026-10-30',
    title: 'Importação PDF inteligente',
    items: [
      { text: 'O credor só tem PDF? Envie o arquivo: o sistema encontra devedor, títulos e totais e monta o mapa de extração.', route: '/importacao/pdf/nova' },
      { text: 'Valide o mapa ao lado do PDF, com as regiões lidas em destaque e os totais do documento conferidos com a soma extraída.', route: '/importacao' },
      { text: 'Salve o mapa para o credor: os próximos PDFs do mesmo layout são lidos sem IA.', route: '/importacao' },
    ],
  },
  {
    version: 9,
    date: '2026-10-24',
    title: 'Conferência da importação',
    items: [
      { text: 'Nova importação em passos: nada é gravado até você conferir formato, linhas, totais e alertas.', route: '/importacao' },
      { text: 'Vírgula ou ponto decimal identificados coluna por coluna; valores ambíguos (1.000) só com a sua escolha, vendo exemplos do arquivo.', route: '/importacao' },
      { text: 'Confira a soma e a contagem da sua planilha: divergência bloqueia e aponta erro de separador decimal (×100, ÷100).', route: '/importacao' },
      { text: 'Alertas de valor pelo ticket médio do credor: confirme ou exclua do lote, com justificativa.', route: '/importacao' },
      { text: 'Importações de valor alto pedem a aprovação de outra pessoa.', route: '/importacao' },
    ],
  },
  {
    version: 8,
    date: '2026-10-24',
    title: 'Prestação de contas, telefonia e assistente de IA',
    items: [
      { text: 'Regras de comissão por contrato com versões, simulação e publicação por outra pessoa.', route: '/prestacao-de-contas/regras' },
      { text: 'Demonstrativos ao credor: cálculo, ajustes com segunda aprovação, aprovação segregada e arquivos com SHA-256.', route: '/prestacao-de-contas/demonstrativos' },
      { text: 'Repasses com comprovante e saldo a repassar por credor; razão de comissão com memória de cálculo.', route: '/prestacao-de-contas/repasses' },
      { text: 'Estação de cobrança: Ligar (Alt + L) com a decisão do porteiro, presença na telefonia e tabulação ao fim da chamada.', route: '/cobranca/fila' },
      { text: 'Campanhas de discagem com painel de ASR, abandono e operadores; gravações com finalidade declarada.', route: '/telefonia/campanhas' },
      { text: 'Assistente de IA: políticas por escopo, revisão de turnos e painel de qualidade.', route: '/assistente/politicas' },
      { text: 'Aprovação de pagamentos mostra o destino solicitado antes de aprovar.', route: '/pagamentos/aprovacoes' },
    ],
  },
  {
    version: 7,
    date: '2026-10-24',
    title: 'Painéis e relatórios da operação',
    items: [
      { text: 'Painel operacional: carteira, saldo vencido e elegível, casos por estado e fila pendente.', route: '/paineis' },
      { text: 'Recuperação líquida de estornos, com taxa sobre o saldo elegível, tempo e custo.', route: '/paineis/recuperacao' },
      { text: 'Funil do contato à 1ª parcela, acordado × pago e quebras por safra.', route: '/paineis/conversao' },
      { text: 'Produtividade por pessoa e equipe; o operador vê o próprio desempenho.', route: '/paineis/produtividade' },
      { text: 'Confiabilidade: falhas de integração, conciliação, processamentos e importações.', route: '/paineis/confiabilidade' },
    ],
  },
  {
    version: 6,
    date: '2026-10-23',
    title: 'Pagamentos, Pix e conciliação',
    items: [
      { text: 'Gerar Pix (imediato ou com vencimento) com QR Code e copia e cola, na ficha do acordo e na estação.', route: '/pagamentos/instrucoes' },
      { text: 'Pagamentos com destinos, linha do tempo e comprovante; informar pagamento externo com evidência.', route: '/pagamentos' },
      { text: 'Aprovação por outra pessoa acima do limite: quem informa não aprova.', route: '/pagamentos/aprovacoes' },
      { text: 'Fila de sobras para realocar ou registrar devolução ao pagador.', route: '/pagamentos/sobras' },
      { text: 'Conciliação por extrato CSV com prévia, indicadores do lote e divergências por tipo.', route: '/pagamentos/conciliacao' },
      { text: 'Contas Pix por credor com certificado mTLS, rotação de credenciais e webhook.', route: '/pagamentos/contas-pix' },
    ],
  },
  {
    version: 5,
    date: '2026-10-23',
    title: 'Campanhas, réguas e testes A/B',
    items: [
      { text: 'Segmentos com filtros combinados e contagem prévia do público.', route: '/campanhas/segmentos' },
      { text: 'Campanhas por credor com prioridade, exclusividade e régua versionada em etapas.', route: '/campanhas' },
      { text: 'Ativar, pausar e encerrar com o resumo de quantos devedores são alcançados.', route: '/campanhas' },
      { text: 'Painel de execução com falhas por causa e reprocessamento sem duplicar mensagens.', route: '/campanhas' },
      { text: 'Testes A/B com grupo de controle e intervalo de confiança por braço.', route: '/campanhas/testes' },
    ],
  },
  {
    version: 4,
    date: '2026-10-23',
    title: 'Propostas e acordos, caixa de entrada e jurídico',
    items: [
      { text: 'Do simulador, proponha dentro da alçada ou peça aprovação; aprovadores têm fila própria.', route: '/negociacao/aprovacoes' },
      { text: 'Proposta com memória de cálculo, aceite do devedor com evidência e termo em PDF.', route: '/negociacao/propostas' },
      { text: 'Acordos com cronograma de parcelas, cancelamento com motivo e renegociação.', route: '/negociacao/acordos' },
      { text: 'Aba Negociação na ficha do caso, na estação de cobrança (Alt + 6).', route: '/cobranca/fila' },
      { text: 'Caixa de entrada: conversas por dono, tempo de espera e linha do tempo única do devedor.', route: '/conversas' },
      { text: 'Sugestões do assistente para revisar, editar e enviar; templates e canais de envio.', route: '/conversas/templates' },
      { text: 'Jurídico: painel, casos por fase, viabilidade, autorização do credor, processos e prazos.', route: '/juridico' },
    ],
  },
  {
    version: 3,
    date: '2026-10-23',
    title: 'Estação de cobrança, negociação e importação',
    items: [
      { text: 'Estação de cobrança: próximo caso, ficha do caso e registro do atendimento em uma tela, com atalhos de teclado.', route: '/cobranca/fila' },
      { text: 'Janela de contato permitida por canal sempre visível durante o atendimento.', route: '/cobranca/fila' },
      { text: 'Agenda de retornos com atrasados em destaque.', route: '/cobranca/agenda' },
      { text: 'Gestão de filas, distribuição, tabulações e contestações com prazo.', route: '/cobranca/filas' },
      { text: 'Simulador com à vista e parcelado lado a lado, memória de cálculo e validação pela sua alçada.', route: '/negociacao/simulador' },
      { text: 'Políticas de cobrança versionadas, índices de correção e perfis de alçada.', route: '/negociacao/politicas' },
      { text: 'Importação de carteiras com prévia, progresso, ocorrências por linha e layouts por credor.', route: '/importacao' },
    ],
  },
  {
    version: 2,
    date: '2026-10-23',
    title: 'Devedores, títulos e compliance',
    items: [
      { text: 'Ficha do devedor com títulos, contatos mascarados, razão e titularidade.', route: '/devedores' },
      { text: 'Consulta de títulos por credor, carteira, situação e faixa de atraso.', route: '/titulos' },
      { text: 'Restrições de contato com evidência e política de contato versionada.', route: '/compliance/restricoes' },
      { text: 'Fila de solicitações de titulares (LGPD) com prazo legal em destaque.', route: '/compliance/solicitacoes-titulares' },
      { text: 'Retenção de dados com simulação antes da anonimização.', route: '/compliance/retencao' },
    ],
  },
  {
    version: 1,
    date: '2026-10-22',
    title: 'Nova identidade visual e ajuda integrada',
    items: [
      { text: 'Tema escuro e densidade compacta, escolhidos no menu do usuário e salvos na sua conta.' },
      { text: 'Busca rápida com Ctrl + K para chegar a qualquer tela pelo teclado.' },
      { text: 'Menu lateral recolhível e trilha de navegação no topo de cada tela.' },
      { text: 'Tours guiados e checklist de primeiros passos conforme o seu perfil.', route: '/' },
    ],
  },
];

export const LATEST_RELEASE = RELEASE_NOTES.reduce((max, note) => Math.max(max, note.version), 0);

/** Chave de "tela" usada para registrar a última versão de novidades lida. */
export const RELEASE_NOTES_SCREEN = 'app.release-notes';
