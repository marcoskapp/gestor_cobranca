import { IndicatorHelp } from '../indicator.models';

/**
 * Indicadores do painel de alertas da Receita (`/paineis/alertas-receita`, qualificação do devedor PJ). Arquivo próprio
 * do módulo "Painéis", juntado ao catálogo pelo carregador de `indicator-index.ts`. Definições: docs/negocio/indicadores.md
 * §11; cálculo em `analytics/application/service/AnalyticsQueryService#companyAlerts` sobre as visões
 * `src_company_registry_alert` e `src_company_attempt`.
 */
export const INDICATORS: readonly IndicatorHelp[] = [
  {
    id: 'analytics.company-alerts.open-now',
    title: 'Alertas em aberto agora',
    what: 'Empresas devedoras com alerta da Receita esperando revisão agora: CNPJ baixado, inapto, suspenso ou nulo, recuperação judicial ou falência.',
    how: 'Alertas em aberto de devedor ativo com título em cobrança, contados uma vez mesmo quando a empresa deve a mais de um credor. Filial com a matriz ativa fica fora do número e aparece à parte; a lista de revisão mostra as duas.',
    use: 'Número parado ou crescendo indica revisão acumulada: organize uma rodada de revisão começando pelos mais antigos.',
    screens: ['analytics.company-alerts'],
  },
  {
    id: 'analytics.company-alerts.opened',
    title: 'Alertas abertos no período',
    what: 'Quantos alertas da Receita foram abertos no período pela verificação automática ou pela consulta na ficha.',
    how: 'Alertas criados no período nos credores e carteiras filtrados. Alertas de um mês da base depois descartado não contam.',
    use: 'Alta depois da carga de uma carteira mostra empresas irregulares vindas do credor: leve o retrato ao credor.',
    screens: ['analytics.company-alerts'],
  },
  {
    id: 'analytics.company-alerts.treated',
    title: 'Alertas tratados no período',
    what: 'Alertas encerrados no período por uma ação da operação: dispensa com motivo, registro da recuperação judicial ou da falência, ou devedor que ficou sem título em cobrança.',
    how: 'Contagem dos alertas fechados no período por um desses três motivos. Os fechados porque a situação mudou na Receita ou porque o mês da base foi descartado aparecem à parte, como fechados sem tratamento.',
    use: 'Compare com os abertos no período: tratar menos do que abre faz a fila crescer.',
    screens: ['analytics.company-alerts'],
  },
  {
    id: 'analytics.company-alerts.dismiss-rate',
    title: 'Dispensa',
    what: 'Percentual dos alertas tratados no período que foram dispensados com motivo, sem registro de processo nem saída da cobrança.',
    how: 'Alertas dispensados no período divididos pelos tratados no período.',
    use: 'Dispensa alta pode indicar alertas sem utilidade para a operação ou revisão apressada: leia os motivos na ficha dos devedores e ajuste o processo.',
    screens: ['analytics.company-alerts'],
  },
  {
    id: 'analytics.company-alerts.time-to-treat',
    title: 'Tempo médio até tratar',
    what: 'Quantos dias os alertas tratados no período ficaram em aberto, em média, com a mediana e o tempo em que 90% deles foram tratados.',
    how: 'Dias corridos entre a abertura e o fechamento de cada alerta tratado no período. Fechados sem tratamento ficam fora.',
    use: 'Tempo subindo indica revisão acumulada; a diferença entre média e mediana mostra se poucos alertas antigos puxam a média.',
    screens: ['analytics.company-alerts'],
  },
  {
    id: 'analytics.company-alerts.attempts',
    title: 'Tentativas com alerta aberto',
    what: 'Parte das tentativas de contato com empresas devedoras feitas enquanto a empresa tinha alerta da Receita aberto.',
    how: 'Interações de saída com devedor pessoa jurídica no período (inclui MEI) com alerta aberto no momento da tentativa, divididas por todas as interações de saída com pessoa jurídica no período. Filial só para conferência não conta.',
    use: 'Percentual alto mostra esforço gasto em empresa que talvez nem exista mais: tratar o alerta antes poupa tentativas.',
    screens: ['analytics.company-alerts'],
  },
  {
    id: 'analytics.company-alerts.effective-contact',
    title: 'Contato efetivo com alerta',
    what: 'Em quantas tentativas com empresa devedora a assessoria achou a pessoa certa, comparando as feitas com alerta da Receita aberto e as feitas sem alerta.',
    how: 'Tentativas de saída com devedor pessoa jurídica no período (inclui MEI; de qualquer pessoa, do assistente ou de campanha) com contato efetivo registrado, divididas pelas tentativas do mesmo grupo: com alerta aberto no momento da tentativa (o número grande) e sem alerta (no detalhe). Filial só para conferência não conta como alerta. Contato recebido do devedor não entra.',
    use: 'Mostra onde o esforço cai, não o efeito da verificação: empresa baixada ou inapta naturalmente atende menos. Taxa bem menor com alerta reforça tratar o alerta antes de insistir no contato.',
    screens: ['analytics.company-alerts'],
  },
  {
    id: 'analytics.company-alerts.collection-exit',
    title: 'Tempo médio até sair da cobrança',
    what: 'Quantos dias, em média, uma empresa com CNPJ baixado ou inapto levou para sair da cobrança depois do alerta.',
    how: 'Alertas de CNPJ baixado ou inapto fechados no período porque o devedor ficou sem título em cobrança (pago, devolvido ou baixado): dias da abertura do alerta até o fechamento. Filial só para conferência não conta; o detalhe mostra a mediana.',
    use: 'Prazo longo mostra empresa irregular parada na carteira: combine com o credor a devolução ou a baixa dos títulos assim que o alerta aparecer.',
    screens: ['analytics.company-alerts'],
  },
  {
    id: 'analytics.company-alerts.title-return',
    title: 'Tempo médio até a devolução',
    what: 'Quantos dias, em média, um título de empresa com CNPJ baixado ou inapto ficou na assessoria até ser devolvido ao credor, contando a partir do alerta.',
    how: 'Títulos de devedor pessoa jurídica devolvidos ao credor no período enquanto havia alerta de CNPJ baixado ou inapto aberto: dias da abertura do alerta (ou da chegada do título, se veio depois) até a devolução. Título devolvido depois de o alerta ser dispensado ou fechado não entra; filial só para conferência e mês da base descartado também não. O detalhe mostra a mediana.',
    use: 'Conta títulos devolvidos com alerta aberto, não diz que o alerta causou a devolução. Prazo longo mostra título de empresa irregular parado na carteira: combine com o credor a devolução assim que o alerta aparecer. Diferente de "Tempo médio até sair da cobrança", que conta por empresa e inclui pagamento e baixa.',
    screens: ['analytics.company-alerts'],
  },
  {
    id: 'analytics.company-alerts.by-situation',
    title: 'Em aberto por situação',
    what: 'Alertas em aberto agora pela situação na Receita: CNPJ baixado, inapto, suspenso ou nulo, recuperação judicial ou falência.',
    how: 'Mesma contagem de "Em aberto agora", separada por situação; a coluna de filial mostra à parte as filiais com a matriz ativa, só para conferência.',
    use: 'Recuperação judicial e falência pedem o registro do processo na ficha; CNPJ baixado ou inapto pede a devolução dos títulos ao credor.',
    screens: ['analytics.company-alerts'],
  },
  {
    id: 'analytics.company-alerts.age',
    title: 'Em aberto por tempo',
    what: 'Alertas em aberto agora separados pelo tempo desde a abertura: até 7 dias, de 8 a 30 dias e mais de 30 dias.',
    how: 'Contagem dos alertas em aberto agora (fora a conferência de filial) pela idade na hora da consulta. As faixas são informativas, sem meta.',
    use: 'Muitos alertas com mais de 30 dias pedem uma rodada de revisão.',
    screens: ['analytics.company-alerts'],
  },
  {
    id: 'analytics.company-alerts.closed-by-reason',
    title: 'Fechados por motivo',
    what: 'Alertas encerrados no período, por motivo: dispensa, processo registrado, devedor sem título em cobrança, situação que mudou na Receita ou mês da base descartado.',
    how: 'Contagem dos alertas fechados no período em cada motivo (fora a conferência de filial).',
    use: 'Muitos encerrados porque a situação mudou mostram alertas passageiros; muitos por devedor sem título mostram devoluções ao credor.',
    screens: ['analytics.company-alerts'],
  },
];
