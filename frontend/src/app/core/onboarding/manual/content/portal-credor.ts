import { ModuleManual } from '../manual.models';

/**
 * Portal do credor: o que a pessoa do credor vê e faz no endereço próprio da assessoria. Fica no manual do app interno
 * para quem atende o credor saber o que ele vê; o portal ainda não abre este manual (o "i" dos números do portal não
 * leva ao "Saiba mais"). Desenho em docs/negocio/portal-credor.md.
 */
export const MANUAL: ModuleManual = {
  id: 'portal-credor',
  overview: [
    'O portal do credor é o endereço em que as pessoas do credor acompanham o próprio resultado: os acordos em dia, o saldo em cobrança, o recuperado e o repasse do período, os demonstrativos enviados, as contestações em que a assessoria pediu a posição do credor e os pagamentos recebidos diretamente.',
    'Cada pessoa entra com senha e autenticador, pelo convite feito na ficha do credor. O perfil define o que ela faz: o Financeiro aceita ou contesta demonstrativos, a Gestão de recuperação e o Jurídico respondem contestações, a Gestão de recuperação e o Financeiro informam pagamentos, e a Consulta só acompanha.',
    'O portal mostra só os dados do próprio credor, sem conversas, contatos do devedor nem dados internos da assessoria. Cada ação fica registrada com quem fez e quando.',
    'Há dois endereços: o da assessoria, com a marca neutra, que vale para todos os credores, e o endereço próprio do credor, quando a assessoria o configura na ficha do credor, com as cores e o logotipo dele na entrada, na ativação, na troca de senha, nos e-mails e no portal. A pessoa de um credor só entra pelo endereço do próprio credor ou pelo da assessoria; já com a sessão aberta, o portal a leva ao endereço do credor dela.',
  ],
  connections: [
    { module: 'administracao', text: 'Recebe: o portal liberado e as pessoas convidadas na ficha do credor.' },
    { module: 'prestacao-de-contas', text: 'Recebe: os demonstrativos enviados; devolve o aceite ou a contestação do credor.' },
    { module: 'cobranca', text: 'Recebe: os pedidos de posição das contestações; devolve a resposta com documentos.' },
    { module: 'pagamentos', text: 'Devolve: os pagamentos que o devedor fez direto ao credor, para a assessoria conferir.' },
  ],
  rules: [
    'A pessoa do credor vê só o próprio credor; nada de outro credor aparece nem nas contagens.',
    'Quem decide a contestação é a assessoria: o credor dá a posição e envia documentos.',
    'Demonstrativo enviado não muda: o credor aceita (com o código do autenticador) ou contesta, e a correção entra como ajuste no período seguinte.',
    'Pagamento informado pelo credor só baixa os títulos depois que a assessoria confere o comprovante.',
    'O arquivo de baixas sai na hora, não fica guardado e cada download fica registrado; só os perfis Financeiro e Gestão de recuperação o baixam.',
  ],
  screens: [
    {
      id: 'creditor.home',
      title: 'Início do portal do credor',
      objective: 'Ver de uma vez os acordos em dia, o saldo, o recuperado e o repasse do credor e o que aguarda a resposta dele.',
      purpose: [
        '"Acordos em dia" é o número principal: a parte dos acordos em vigor sem parcela vencida e não paga, em alerta abaixo de 80%. Ao lado ficam o saldo em cobrança, o recuperado no período escolhido (este mês, mês passado, últimos 3 meses ou este ano) com a variação sobre o período anterior e a parte paga direto ao credor, e o repasse estimado do período em aberto, que só fica definitivo no demonstrativo do fechamento e não muda com o período escolhido. "Dados até" mostra a data de corte dos números; o período escolhido fica no endereço da página.',
        '"Aguardando você" junta as contestações com pedido da assessoria, os demonstrativos enviados sem resposta (prazo de 10 dias do envio, só lembrete) e os pagamentos informados recusados nos últimos 30 dias, com os vencidos primeiro. Os que vencem em até 2 dias contam do dia de hoje. Cada item abre a ficha; o pagamento recusado abre a lista de pagamentos com ele em destaque. "Ver todas" mostra o resto no próprio cartão, e o rodapé leva às listas que têm itens. Quem não responde pelo credor (perfil Consulta, por exemplo) vê o bloco como "Aguardando o seu time", com quem responde cada item.',
        'Os gráficos mostram o recuperado nos últimos 6 meses e por carteira (as 5 maiores e "Outros"), cada um com o resumo escrito e "Ver tabela". Se uma parte dos números estiver indisponível, um aviso acima dos cartões diz o que faltou, com "Tentar novamente", e os cartões e gráficos dela mostram "Indisponível agora"; o resto continua valendo.',
      ],
      profiles: ['CREDOR'],
      inputs: ['Indicadores do credor (acordos, saldo, recuperado por mês e por carteira), período em aberto da prestação de contas e as pendências do credor.'],
      outputs: ['Atalhos para a ficha de cada pendência, para as listas e para "Minha atividade".'],
      related: [
        { screen: 'creditor.statements', why: 'Todos os demonstrativos e o período em aberto.' },
        { screen: 'creditor.titles', why: 'A situação de um título na cobrança.' },
        { screen: 'creditor.disputes', why: 'Contestações por situação.' },
        { screen: 'creditor.payments', why: 'Pagamentos informados e o motivo da recusa.' },
        { screen: 'creditor.activity', why: 'O que você e o seu time fizeram no portal.' },
      ],
      terms: ['portal-do-credor', 'recuperado', 'repasse'],
    },
    {
      id: 'creditor.statements',
      title: 'Prestação de contas (portal do credor)',
      objective: 'Acompanhar o período em aberto e os demonstrativos enviados pela assessoria, do mais recente ao mais antigo.',
      purpose: [
        'O período em aberto é uma estimativa calculada na hora, com o gráfico do recuperado acumulado dia a dia comparado com o período anterior; o valor final sai no demonstrativo do fechamento. Cada demonstrativo enviado leva à ficha, onde o credor confere os arquivos e responde.',
        'A lista mostra o prazo para aceitar ou contestar cada demonstrativo ainda sem resposta (10 dias do envio, só lembrete: vencido, o demonstrativo segue aguardando) e quanto do líquido já foi pago e quanto falta.',
        'Arquivo de baixas (layout versão 1), só para os perfis Financeiro e Gestão de recuperação: planilha CSV do período escolhido (até 366 dias), uma linha por título, com os pagamentos confirmados (e conciliados no banco, quando a carteira exige), os estornos e os descontos. Cada linha entra no dia em que ficou disponível e traz o número do demonstrativo em que o valor foi incluído (em branco: ainda vai entrar no próximo). O arquivo só é salvo se o código de integridade conferir. As colunas e os códigos estão em "Colunas do arquivo", na própria janela do arquivo de baixas.',
      ],
      profiles: ['CREDOR'],
      inputs: ['Demonstrativos aprovados e enviados ao credor; posição do período em aberto.'],
      outputs: ['Ficha do demonstrativo para conferir e responder.', 'Arquivo de baixas para o sistema de gestão do credor.'],
      related: [
        { screen: 'creditor.statement', why: 'Conferir e responder um demonstrativo.' },
        { screen: 'settlement.statement', why: 'O mesmo demonstrativo no lado da assessoria.' },
      ],
      terms: ['demonstrativo', 'repasse', 'arquivo-de-baixas', 'codigo-de-integridade'],
    },
    {
      id: 'creditor.statement',
      title: 'Demonstrativo (portal do credor)',
      objective: 'Conferir os valores e os arquivos de um demonstrativo enviado e aceitar ou contestar.',
      purpose: [
        'O download confere o código de integridade de cada arquivo. O aceite pede o código do autenticador e guarda o código de integridade dos arquivos vistos; a contestação pede o motivo.',
        'Enquanto aguarda a resposta, a ficha mostra o prazo para aceitar ou contestar e avisa quando venceu. Nos valores, o medidor mostra quanto do líquido já foi pago.',
        '"O que entrou neste demonstrativo" lista cada pagamento, estorno e desconto por título: o acordo (valor e parcelas), a data, o meio e quem recebeu, o valor, os honorários e a comissão (com o percentual e a regra do contrato), o efeito no repasse e a situação logo depois do movimento. O demonstrativo presta contas de todo valor recebido no período, inclusive parcelas de acordos que continuam em andamento: cada parcela paga entra no demonstrativo do período em que foi recebida, sem esperar a quitação do acordo. Por isso uma linha do tipo Pagamento pode vir com "Acordo em andamento" (com as parcelas daquela linha sobre o total, como "parcela 4 de 6"; no estorno, as parcelas desfeitas); a linha do pagamento que quita o acordo vem com "Acordo quitado". Título fora de acordo mostra a situação do título, e "Título hoje" mostra como ele está agora. "Divisão e código" mostra a divisão em principal, juros, multa, encargos (com a correção monetária) e honorários — ou "Valor total (sem divisão)" — e o código do movimento, o mesmo do arquivo de baixas. Acima da lista, as somas por tipo conferem com o Recuperado. O número do título leva à ficha do título. O estorno leva ao movimento estornado, nesta lista ou no demonstrativo em que foi incluído; o titular com dados eliminados aparece com o número mascarado. Tipo, página e linha em destaque ficam no endereço.',
      ],
      profiles: ['CREDOR'],
      inputs: ['Demonstrativo enviado pela assessoria, com os arquivos e os pagamentos, estornos e descontos prestados nele.'],
      outputs: ['Aceite ou contestação registrados no demonstrativo da assessoria.'],
      related: [
        { screen: 'creditor.statements', why: 'Voltar aos demonstrativos.' },
        { screen: 'settlement.statement', why: 'Onde a assessoria vê a resposta.' },
      ],
      terms: ['demonstrativo', 'codigo-de-integridade'],
    },
    {
      id: 'creditor.disputes',
      title: 'Contestações (portal do credor)',
      objective: 'Contestações de devedores em que a assessoria pediu a posição do credor, separadas por situação.',
      purpose: [
        'As abas "Aguardando você", "Em análise", "Encerradas" e "Todas" ficam no endereço da página. O prazo pedido pela assessoria aparece em cada linha, com o aviso quando vence.',
      ],
      profiles: ['CREDOR'],
      inputs: ['Pedidos de posição enviados pela assessoria nas contestações.'],
      outputs: ['Ficha da contestação para ler o pedido e responder.'],
      related: [
        { screen: 'creditor.dispute', why: 'Ler o pedido e responder.' },
        { screen: 'collection.dispute', why: 'A mesma contestação no lado da assessoria.' },
      ],
      terms: ['contestacao', 'portal-do-credor'],
    },
    {
      id: 'creditor.dispute',
      title: 'Contestação (portal do credor)',
      objective: 'Ler o pedido da assessoria, baixar os documentos e responder com a posição do credor.',
      purpose: [
        'A resposta leva a posição (confirma a dívida, o devedor tem razão, em parte, ou só informação), um resumo e até 5 documentos, que passam pela verificação de segurança antes de chegar à assessoria.',
        'Na contestação de produto ou serviço, a ficha mostra o que o devedor pede e os dados da compra (nota fiscal, recebimento e valor afetado). Na resposta, diga o que você decide: aceitar a devolução (com prazo, se quiser), trocar ou consertar, dar abatimento (com o valor), cancelar sem devolução ou recusar. As opções seguem a posição escolhida; a assessoria confirma com o devedor e nada é cancelado automaticamente. Depois de aceitar a devolução, a ficha mostra até quando a assessoria aguarda o produto e se a devolução foi confirmada. Quando o produto chegar, use "Informar recebimento" no bloco "Devolução" (perfis Gestão de recuperação e Jurídico): diga que recebeu e em que dia (hoje já vem preenchido; a data não pode ser anterior ao início da espera) e, se quiser, uma observação curta. "Não recebi" fica disponível depois do prazo da devolução. A informação não muda nada sozinha: a assessoria confere e confirma. Se ela não confirmar, a ficha mostra o motivo e você pode informar de novo; se a assessoria mudar o prazo, a informação deixa de valer e a ficha pede que você informe de novo; uma nova informação substitui a anterior ainda não confirmada.',
        'Em "Mensagens à assessoria", escreva à assessoria a qualquer momento enquanto a contestação estiver aberta (perfis Gestão de recuperação e Jurídico), com até 5 documentos em PDF ou imagem, de até 10 MB cada; os documentos passam pela verificação de segurança antes de chegar à assessoria. A ficha mostra até quando a assessoria responde. Há um limite de mensagens por dia. Encerrada a contestação, a conversa fica só para leitura. Para responder a um pedido formal da assessoria, continue usando "Responder".',
      ],
      profiles: ['CREDOR'],
      inputs: ['Contestação com o pedido da assessoria e os documentos anexados.'],
      outputs: ['Resposta do credor na contestação da assessoria.'],
      related: [
        { screen: 'creditor.disputes', why: 'Voltar às contestações.' },
        { screen: 'collection.dispute', why: 'Onde a assessoria decide.' },
        { screen: 'creditor.title', why: 'A situação de cada título contestado.' },
      ],
      terms: ['contestacao', 'codigo-de-integridade'],
    },
    {
      id: 'creditor.titles',
      title: 'Títulos (portal do credor)',
      objective: 'Achar um título do credor pelo número e ver a situação dele na cobrança.',
      purpose: [
        'A busca é pelo número exato do título ou do contrato, como vem na carga do credor. Carteira e situação refinam o resultado e ficam no endereço da página; o número buscado não vai para o endereço e o portal o lembra só enquanto a aba estiver aberta, para o "voltar" da ficha refazer a mesma busca.',
        'Cada linha mostra a situação na cobrança (em cobrança, sem cobrança em andamento — título que ainda não entrou na cobrança, com a cobrança encerrada ou de carteira fora da vigência; em dúvida, fale com a assessoria —, em acordo com as parcelas pagas, suspenso e o motivo, encaminhado ao jurídico, quitado, cancelado com o motivo ou devolvido a você), o vencimento, o saldo em aberto e a carteira. "Mostrar mais" traz os próximos títulos. Quando parte dos dados está fora do ar, um aviso diz o que faltou e a situação afetada aparece como "Indisponível agora". O titular com dados eliminados aparece com o número mascarado. Há um limite de buscas por minuto.',
      ],
      profiles: ['CREDOR'],
      inputs: ['Títulos do credor da sessão, com a situação na cobrança.'],
      outputs: ['Ficha do título.'],
      related: [
        { screen: 'creditor.title', why: 'A situação completa de um título.' },
        { screen: 'creditor.payments', why: 'Informar um pagamento recebido direto.' },
      ],
      terms: ['portal-do-credor'],
    },
    {
      id: 'creditor.title',
      title: 'Ficha do título (portal do credor)',
      objective: 'Ver o que acontece com um título na cobrança: situação, acordo, pagamentos e contestações.',
      purpose: [
        'O topo mostra a situação na cobrança e, quando há, "Pagamento informado em análise"; em "Sem cobrança em andamento", o resumo explica que a assessoria não está cobrando o título agora (em dúvida, fale com ela). O resumo traz o último contato da assessoria (só a data), o documento mascarado do devedor, o vencimento, o valor original e o saldo em aberto.',
        '"Mostrar nome" (perfis Gestão de recuperação, Financeiro e Jurídico) mostra o nome do devedor só na tela, e "Ocultar nome" volta a escondê-lo; cada consulta fica registrada, conta no limite diário de consultas por pessoa e aparece em "Minha atividade", na aba do time. Se o titular teve os dados eliminados, o aviso diz que não há nome para mostrar e a consulta não conta no limite. Os acordos mostram o valor, as parcelas pagas e em atraso e a próxima parcela. Os pagamentos e estornos ficam separados entre recebidos pela assessoria, pagos a você, estornos e descontos; cada um leva à linha do demonstrativo em que entrou ou avisa que entra no próximo. Também aparecem os pagamentos que o seu time informou (em análise ou recusados) e as contestações do devedor, com o link para a ficha quando a assessoria pediu a sua posição.',
        '"Informar pagamento" (perfis Gestão de recuperação e Financeiro, quando o título aceita) abre o informe já com este título. "Suspender cobrança" (perfil Gestão de recuperação) para na hora a cobrança do título ou de todo o devedor nesta carteira, com o motivo e o código do autenticador; se há acordo em vigor, as parcelas continuam devidas. Se a assessoria já suspendeu o título, só a suspensão do devedor fica disponível. Com o motivo "Situação do devedor", não há observação: os detalhes vão numa instrução "Situação do devedor", que só a equipe de conformidade lê. Depois, a ficha mostra o link do pedido da suspensão e "Pedir a retomada". "Enviar instrução" escreve à assessoria já com o título preenchido. Se uma parte da ficha não puder ser carregada, só ela mostra o aviso; o resto continua valendo.',
      ],
      profiles: ['CREDOR'],
      inputs: ['Título do credor com a situação na cobrança, os acordos, os pagamentos, os pagamentos informados e as contestações.'],
      outputs: ['Atalhos para o demonstrativo, a contestação e o informe de pagamento.'],
      related: [
        { screen: 'creditor.titles', why: 'Voltar à busca.' },
        { screen: 'creditor.statement', why: 'O demonstrativo em que o pagamento entrou.' },
        { screen: 'creditor.dispute', why: 'A contestação com pedido da assessoria.' },
        { screen: 'creditor.payments', why: 'Os pagamentos informados.' },
      ],
      terms: ['portal-do-credor', 'demonstrativo', 'contestacao'],
    },
    {
      id: 'creditor.payments',
      title: 'Pagamentos informados (portal do credor)',
      objective: 'Informar pagamento que o devedor fez direto ao credor e acompanhar a conferência da assessoria.',
      purpose: [
        'O informe leva os títulos, o valor, a data, o comprovante e o código do autenticador. A assessoria confere e dá baixa ou recusa com o motivo, que aparece na lista.',
        'Quem chega pelo "Aguardando você" ou por "Minha atividade" encontra o pagamento citado em destaque na lista, com a tela já rolada até ele.',
        'Na ficha de um título, "Informar pagamento" abre o mesmo informe já com o título na lista.',
      ],
      profiles: ['CREDOR'],
      inputs: ['Títulos do credor e o comprovante do pagamento.'],
      outputs: ['Pagamento em análise na assessoria; baixa nos títulos depois da aprovação.'],
      related: [
        { screen: 'creditor.home', why: 'Pagamentos recusados aparecem nas pendências.' },
        { screen: 'payment.review', why: 'Onde a assessoria confere o informe.' },
      ],
      terms: ['pagamento-confirmado', 'portal-do-credor'],
    },
    {
      id: 'creditor.requests',
      title: 'Meus pedidos (portal do credor)',
      objective: 'Acompanhar as instruções enviadas à assessoria e responder às perguntas dela.',
      purpose: [
        'Abas "Aguardando você" (a assessoria perguntou), "Em andamento" e "Concluídos", e "Só os que eu enviei". Sem aba escolhida, a lista abre em "Aguardando você" quando há pedido esperando o credor; o item "Meus pedidos" do menu mostra quantos. Cada pedido tem protocolo, situação (recebido, em análise, concluído, recusado ou encerrado) e até quando a assessoria responde. Ao voltar de um pedido, a lista volta na mesma aba e página.',
        'As suspensões feitas na ficha do título aparecem aqui já concluídas; quando a assessoria retoma a cobrança, o pedido mostra o motivo. "Situação do devedor" aparece só para quem enviou.',
      ],
      profiles: ['CREDOR'],
      inputs: ['Instruções e suspensões enviadas pelo time do credor e as respostas da assessoria.'],
      outputs: ['Ficha do pedido com a conversa; nova instrução.'],
      related: [
        { screen: 'creditor.request', why: 'A conversa de um pedido.' },
        { screen: 'creditor.request-new', why: 'Enviar uma instrução.' },
      ],
      terms: ['pedido-do-credor', 'portal-do-credor'],
    },
    {
      id: 'creditor.request-new',
      title: 'Nova instrução (portal do credor)',
      objective: 'Escrever à assessoria sobre um título, um devedor, uma carteira ou todas, com até 5 documentos.',
      purpose: [
        'Escolha o assunto (o efeito aparece ao lado): retomar cobrança, informação, situação do devedor (vai só à equipe de conformidade da assessoria), outro assunto ou suspender a carteira ou o credor inteiro (pedido que a assessoria analisa). A suspensão na hora do título ou do devedor fica na ficha do título e é só do perfil Gestão de recuperação; os outros perfis pedem a ela ou avisam a assessoria em "Informação" (ou em "Situação do devedor", quando o motivo é falecimento, recuperação judicial, superendividamento ou vulnerabilidade). Ao escolher suspender a partir de um título, "Vale para" fica em branco: escolha de propósito "Carteira inteira" ou "Todas as carteiras".',
        '"Vale para" mostra só os locais permitidos para o assunto. Quem chega pela ficha do título já encontra o título e o devedor como opções. Se já houver pedido em aberto com o mesmo assunto e local, a tela avisa com o link. Nos pedidos de carteira ou credor, não escreva dados de devedores.',
      ],
      profiles: ['CREDOR'],
      inputs: ['Título, carteira, texto e documentos escolhidos pela pessoa do credor.'],
      outputs: ['Pedido com protocolo na assessoria, em "Meus pedidos".'],
      related: [
        { screen: 'creditor.requests', why: 'Acompanhar os pedidos.' },
        { screen: 'creditor.title', why: 'Suspender na hora ou enviar instrução sobre um título.' },
      ],
      terms: ['pedido-do-credor', 'portal-do-credor'],
    },
    {
      id: 'creditor.request',
      title: 'Pedido (portal do credor)',
      objective: 'Ver a situação de um pedido, a conversa com a assessoria e responder quando ela perguntar.',
      purpose: [
        'Mostra o assunto, onde vale, o motivo da suspensão, o prazo da assessoria e a conversa, com os registros automáticos (começou a análise, concluiu, recusou, retomou a cobrança). Documentos passam por verificação de segurança antes de ficarem disponíveis.',
        'Perfis que enviam instruções respondem aqui enquanto o pedido está aberto. Pedido finalizado fica só para leitura. Logo depois do envio, a ficha confirma que a instrução chegou.',
      ],
      profiles: ['CREDOR'],
      inputs: ['Pedido do credor e as mensagens da assessoria.'],
      outputs: ['Resposta à assessoria.'],
      related: [
        { screen: 'creditor.requests', why: 'Voltar à lista.' },
        { screen: 'creditor.title', why: 'O título do pedido.' },
      ],
      terms: ['pedido-do-credor', 'portal-do-credor'],
    },
    {
      id: 'creditor.activity',
      title: 'Minha atividade (portal do credor)',
      objective: 'Conferir o que a pessoa (e, na Gestão de recuperação e no Compliance, o time do credor) fez no portal em 90 dias.',
      purpose: [
        'Mostra aceites e contestações de demonstrativos, respostas a contestações, pagamentos informados, downloads (inclusive do arquivo de baixas), entradas e saídas, troca de senha e ativação do autenticador, do mais recente ao mais antigo, com o link para o registro quando o portal abre a ficha. "Carregar mais" traz as ações mais antigas.',
        'A aba "Do seu time" só aparece para quem tem a permissão de ver a atividade do time; consultar o time fica registrado. Nela também aparece cada consulta do nome de um devedor ("Consultou o nome do devedor"), com o link para o título. Ações da assessoria sobre o credor não aparecem aqui.',
      ],
      profiles: ['CREDOR'],
      inputs: ['Registro de auditoria e de acesso das pessoas do credor no portal.'],
      outputs: ['Atalho para a ficha do demonstrativo, da contestação, do título ou para o pagamento citado, em destaque na lista de pagamentos.'],
      related: [
        { screen: 'creditor.home', why: 'Voltar ao Início do portal.' },
        { screen: 'creditor.statements', why: 'Os demonstrativos aceitos ou contestados.' },
      ],
      terms: ['portal-do-credor'],
    },
  ],
  terms: ['portal-do-credor', 'demonstrativo', 'repasse', 'contestacao', 'codigo-de-integridade', 'arquivo-de-baixas'],
};
