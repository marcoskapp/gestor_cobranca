# -----------------------------------------------------------------------------
# Alarmes do portal do credor (fatia 8; docs/tecnico/logs-e-metricas.md).
# Dimensões só application/env (métricas da aplicação, com source/operation/cache somadas aqui) e env/eventType
# (filtros do log de acesso, main.tf): nunca assessoria, credor, pessoa, e-mail ou IP (RS-93).
# -----------------------------------------------------------------------------

locals {
  creditor_home_sources    = ["indicators", "transfer", "disputes", "statements", "payments"]
  creditor_overview_caches = ["hit", "miss", "none"]
  # fontes da consulta de títulos (creditor_portal.title_sources.unavailable{source}) e as leituras que as usam
  creditor_title_sources    = ["agreements", "cases", "payments", "movements", "disputes"]
  creditor_title_source_ops = ["title_search", "title_detail"]
  # tetos diários das mensagens do credor (creditor_requests.daily_limit.rejected, tag limit; decisão 1887) e, no
  # Portal 3, os da suspensão na hora pelo portal (por pessoa e por credor; decisão 1937). Até 10 métricas por alarme.
  creditor_daily_limits = ["dispute_messages", "dispute_documents", "conversation_documents", "creditor_messages", "creditor_bytes",
  "title_suspensions", "case_suspensions"]
  # suspensões na hora pelo portal (creditor_requests.immediate_actions, tag target; Portal 3)
  creditor_immediate_targets = ["title", "case"]

  creditor_auth_alarms = {
    login-failure = {
      event       = "LOGIN_FAILURE"
      threshold   = 20
      period      = 300
      description = "Senhas recusadas no portal do credor (20 ou mais em 5 minutos): possivel tentativa de adivinhar senhas."
    }
    login-blocked = {
      event       = "LOGIN_BLOCKED"
      threshold   = 3
      period      = 900
      description = "Entradas recusadas por bloqueio no portal do credor (3 ou mais em 15 minutos): conta o bloqueio e cada nova tentativa da pessoa bloqueada."
    }
    mfa-failure = {
      event       = "MFA_FAILURE"
      threshold   = 5
      period      = 900
      description = "Codigos do autenticador recusados no portal do credor (5 ou mais em 15 minutos)."
    }
  }
}

# Fontes do Início indisponíveis: falhas de fonte (overview e aguardando) acima de metade das aberturas do Início
# (mínimo de 3) ou 3+ falhas, em cada um de 3 períodos de 5 minutos seguidos. Uma falha pontual não dispara; uma fonte
# fora do ar por 15 minutos dispara.
resource "aws_cloudwatch_metric_alarm" "creditor_home_sources_unavailable" {
  alarm_name          = "${local.alarm_prefix}-creditor-home-sources-unavailable"
  alarm_description   = "Falhas de fonte do Inicio do portal do credor (overview e aguardando) acima de metade das aberturas (minimo 3) ou 3+ falhas, por 15 minutos (creditor_portal.sources.unavailable). Ver o log tecnico do CreditorHomeService e app.creditor-portal.source-timeout."
  comparison_operator = "GreaterThanThreshold"
  threshold           = 0
  evaluation_periods  = 3
  datapoints_to_alarm = 3
  treat_missing_data  = "notBreaching"
  alarm_actions       = local.alarm_actions
  ok_actions          = local.alarm_actions

  metric_query {
    id          = "breach"
    expression  = "IF((opens >= 3 AND unavailable > 0.5 * opens) OR unavailable >= 3, 1, 0)"
    label       = "Fontes do Inicio indisponiveis"
    return_data = true
  }

  metric_query {
    id         = "unavailable"
    expression = join(" + ", [for s in local.creditor_home_sources : "FILL(src_${s}, 0)"])
    label      = "creditor_portal.sources.unavailable (soma das fontes)"
  }

  metric_query {
    id         = "opens"
    expression = join(" + ", [for c in local.creditor_overview_caches : "FILL(open_${c}, 0)"])
    label      = "Aberturas do Inicio (creditor_portal.overview.duration.count)"
  }

  dynamic "metric_query" {
    for_each = toset(local.creditor_home_sources)
    content {
      id = "src_${metric_query.value}"
      metric {
        namespace   = var.metrics_namespace
        metric_name = "creditor_portal.sources.unavailable.count"
        dimensions  = merge(local.app_dimensions, { source = metric_query.value })
        period      = 300
        stat        = "Sum"
      }
    }
  }

  dynamic "metric_query" {
    for_each = toset(local.creditor_overview_caches)
    content {
      id = "open_${metric_query.value}"
      metric {
        namespace   = var.metrics_namespace
        metric_name = "creditor_portal.overview.duration.count"
        dimensions  = merge(local.app_dimensions, { cache = metric_query.value })
        period      = 300
        stat        = "Sum"
      }
    }
  }
}

# Picos de RATE_LIMITED pela MÉTRICA (o log de acesso registra só a 1ª recusa da janela, decisão 1563): recusas por
# limite acima de 50 em 5 minutos, em dois alarmes Metrics Insights (leituras, inclusive a consulta de títulos, e
# envios). A consulta soma todas as operações da métrica (decisão 1925): operação nova do portal entra sozinha, sem lista
# a manter. O SCHEMA fixa as tags da métrica (CreditorReadLimiterTest e CreditorUploadLimiterTest conferem).
resource "aws_cloudwatch_metric_alarm" "creditor_read_rate_limited" {
  alarm_name          = "${local.alarm_prefix}-creditor-read-rate-limited"
  alarm_description   = "Mais de 50 leituras recusadas por limite no portal do credor em 5 minutos (creditor_portal.reads.rejected{reason=rate_limited}, todas as operacoes: Inicio, atividade, mensagens, demonstrativos e consulta de titulos): uso automatizado ou tela em laco. A operacao esta na tag operation e no log de acesso (RATE_LIMITED, scope creditor_read)."
  comparison_operator = "GreaterThanThreshold"
  threshold           = 50
  evaluation_periods  = 1
  datapoints_to_alarm = 1
  treat_missing_data  = "notBreaching"
  alarm_actions       = local.alarm_actions
  ok_actions          = local.alarm_actions

  metric_query {
    id          = "read_rejected"
    label       = "Leituras recusadas por limite no portal do credor (soma)"
    period      = 300
    return_data = true
    expression  = "SELECT SUM(\"creditor_portal.reads.rejected.count\") FROM SCHEMA(\"${var.metrics_namespace}\", \"application\", \"env\", \"operation\", \"reason\") WHERE \"application\" = '${var.application_name}' AND \"env\" = '${var.environment}' AND \"reason\" = 'rate_limited'"
  }
}

resource "aws_cloudwatch_metric_alarm" "creditor_upload_rate_limited" {
  alarm_name          = "${local.alarm_prefix}-creditor-upload-rate-limited"
  alarm_description   = "Mais de 50 envios recusados por limite no portal do credor em 5 minutos (creditor_portal.document_uploads.rejected, todas as operacoes: informe de pagamento, busca do titulo do informe, respostas e mensagens): uso automatizado ou tela em laco. A operacao esta na tag operation e no log de acesso (RATE_LIMITED, scope creditor_upload)."
  comparison_operator = "GreaterThanThreshold"
  threshold           = 50
  evaluation_periods  = 1
  datapoints_to_alarm = 1
  treat_missing_data  = "notBreaching"
  alarm_actions       = local.alarm_actions
  ok_actions          = local.alarm_actions

  metric_query {
    id          = "upload_rejected"
    label       = "Envios recusados por limite no portal do credor (soma)"
    period      = 300
    return_data = true
    expression  = "SELECT SUM(\"creditor_portal.document_uploads.rejected.count\") FROM SCHEMA(\"${var.metrics_namespace}\", \"application\", \"env\", \"operation\") WHERE \"application\" = '${var.application_name}' AND \"env\" = '${var.environment}'"
  }
}

# Tetos diários das mensagens do credor atingidos (SEG-20261205-77, decisão 1887): 5 ou mais recusas em 1 hora, somados
# os tetos. Uma pessoa que esbarra no teto uma vez não dispara; envio automatizado ou em laço, sim.
resource "aws_cloudwatch_metric_alarm" "creditor_daily_limit" {
  alarm_name          = "${local.alarm_prefix}-creditor-daily-limit"
  alarm_description   = "5 ou mais envios do portal do credor recusados por teto diario em 1 hora (creditor_requests.daily_limit.rejected, somados os tetos das mensagens e das suspensoes na hora): envio automatizado ou em laco. Ver o log de negocio creditor_request.daily_limit (atributo limit)."
  comparison_operator = "GreaterThanOrEqualToThreshold"
  threshold           = 5
  evaluation_periods  = 1
  datapoints_to_alarm = 1
  treat_missing_data  = "notBreaching"
  alarm_actions       = local.alarm_actions
  ok_actions          = local.alarm_actions

  metric_query {
    id          = "daily_limited"
    expression  = join(" + ", [for l in local.creditor_daily_limits : "FILL(dl_${l}, 0)"])
    label       = "Recusas por teto diario nas mensagens do credor (soma)"
    return_data = true
  }

  dynamic "metric_query" {
    for_each = toset(local.creditor_daily_limits)
    content {
      id = "dl_${metric_query.value}"
      metric {
        namespace   = var.metrics_namespace
        metric_name = "creditor_requests.daily_limit.rejected.count"
        dimensions  = merge(local.app_dimensions, { limit = metric_query.value })
        period      = 3600
        stat        = "Sum"
      }
    }
  }
}

# Suspensões na hora pelo portal do credor (Portal 3, ADR 0018; SEG-20261205-68): título e caso somados, acima do
# volume esperado em 1 hora. Cada suspensão já exige o código do autenticador e tem teto diário por pessoa e por credor;
# o alarme pega o volume espalhado entre pessoas e credores (sessão tomada ou uso indevido). Limiar fixo até haver
# histórico para uma banda de anomalia (decisão 1945). Quem foi está no log de negócio
# creditor_request.immediate_action_applied e na auditoria (debt_title.suspended, collection_case.creditor_hold_placed).
resource "aws_cloudwatch_metric_alarm" "creditor_immediate_suspensions" {
  alarm_name          = "${local.alarm_prefix}-creditor-immediate-suspensions"
  alarm_description   = "Suspensoes na hora pelo portal do credor acima do esperado em 1 hora (creditor_requests.immediate_actions, titulo e caso somados). Ver o log de negocio creditor_request.immediate_action_applied e a central Pedidos dos credores."
  comparison_operator = "GreaterThanOrEqualToThreshold"
  threshold           = var.creditor_immediate_suspensions_threshold
  evaluation_periods  = 1
  datapoints_to_alarm = 1
  treat_missing_data  = "notBreaching"
  alarm_actions       = local.alarm_actions
  ok_actions          = local.alarm_actions

  metric_query {
    id          = "immediate"
    expression  = join(" + ", [for t in local.creditor_immediate_targets : "FILL(imm_${t}, 0)"])
    label       = "Suspensoes na hora pelo portal do credor (titulo + caso)"
    return_data = true
  }

  dynamic "metric_query" {
    for_each = toset(local.creditor_immediate_targets)
    content {
      id = "imm_${metric_query.value}"
      metric {
        namespace   = var.metrics_namespace
        metric_name = "creditor_requests.immediate_actions.count"
        dimensions  = merge(local.app_dimensions, { target = metric_query.value })
        period      = 3600
        stat        = "Sum"
      }
    }
  }
}

# Falhas de autenticação da pessoa do credor (filtro creditor-auth-failures do log de acesso, main.tf).
resource "aws_cloudwatch_metric_alarm" "creditor_auth_failures" {
  for_each = local.creditor_auth_alarms

  alarm_name          = "${local.alarm_prefix}-creditor-${each.key}"
  alarm_description   = each.value.description
  namespace           = local.logs_namespace
  metric_name         = aws_cloudwatch_log_metric_filter.creditor_auth_failures.metric_transformation[0].name
  dimensions          = { env = var.environment, eventType = each.value.event }
  statistic           = "Sum"
  period              = each.value.period
  evaluation_periods  = 1
  comparison_operator = "GreaterThanOrEqualToThreshold"
  threshold           = each.value.threshold
  treat_missing_data  = "notBreaching"
  alarm_actions       = local.alarm_actions
  ok_actions          = local.alarm_actions
}

# Sondagem de IDOR: 5 ou mais recusas de escopo do ator CREDITOR em 5 minutos (registro de outro credor → 404 com
# SCOPE_DENIED no log de acesso).
resource "aws_cloudwatch_metric_alarm" "creditor_scope_denied" {
  alarm_name          = "${local.alarm_prefix}-creditor-scope-denied"
  alarm_description   = "Pessoa do credor pedindo registros de outro credor (5 ou mais SCOPE_DENIED em 5 minutos): possivel sondagem de ids. Ver o log de acesso (eventType SCOPE_DENIED, actorType CREDITOR)."
  namespace           = local.logs_namespace
  metric_name         = aws_cloudwatch_log_metric_filter.creditor_scope_denied.metric_transformation[0].name
  dimensions          = { env = var.environment }
  statistic           = "Sum"
  period              = 300
  evaluation_periods  = 1
  comparison_operator = "GreaterThanOrEqualToThreshold"
  threshold           = 5
  treat_missing_data  = "notBreaching"
  alarm_actions       = local.alarm_actions
  ok_actions          = local.alarm_actions
}

# Consulta de títulos do portal do credor (Portal 2, ADR 0017; decisão 1913). Cota diária do "Mostrar nome" esgotada:
# uma recusa em 1 hora já alarma (o teto de 100 nomes por pessoa e dia não é alcançado no uso normal; quem chega nele
# está listando devedores). Métrica sem credor nem pessoa: quem foi está no log de acesso (RATE_LIMITED,
# scope=creditor_quota).
resource "aws_cloudwatch_metric_alarm" "creditor_debtor_name_quota" {
  alarm_name          = "${local.alarm_prefix}-creditor-debtor-name-quota"
  alarm_description   = "Cota diaria de consultas de nome do devedor esgotada no portal do credor (1 ou mais recusas em 1 hora; creditor_portal.quota.refused{quota=debtor_name}). Ver o log de acesso (RATE_LIMITED, scope creditor_quota)."
  namespace           = var.metrics_namespace
  metric_name         = "creditor_portal.quota.refused.count"
  dimensions          = merge(local.app_dimensions, { quota = "debtor_name" })
  statistic           = "Sum"
  period              = 3600
  evaluation_periods  = 1
  comparison_operator = "GreaterThanOrEqualToThreshold"
  threshold           = 1
  treat_missing_data  = "notBreaching"
  alarm_actions       = local.alarm_actions
  ok_actions          = local.alarm_actions
}

# Nomes de devedor mostrados acima do padrão histórico (banda de anomalia, como os logins negados): consulta em massa
# espalhada entre pessoas, que a cota por pessoa não pega.
resource "aws_cloudwatch_metric_alarm" "creditor_debtor_name_reads" {
  alarm_name          = "${local.alarm_prefix}-creditor-debtor-name-reads"
  alarm_description   = "Nomes de devedor mostrados no portal do credor acima do padrao historico (creditor_portal.title_reads{operation=debtor_name}). Ver o log de acesso (SENSITIVE_DATA_VIEWED, resource debtor_name)."
  comparison_operator = "GreaterThanUpperThreshold"
  threshold_metric_id = "band"
  evaluation_periods  = 3
  datapoints_to_alarm = 2
  treat_missing_data  = "notBreaching"
  alarm_actions       = local.alarm_actions
  ok_actions          = local.alarm_actions

  metric_query {
    id          = "band"
    expression  = "ANOMALY_DETECTION_BAND(names, ${var.creditor_debtor_name_anomaly_band})"
    label       = "Faixa esperada"
    return_data = true
  }

  metric_query {
    id          = "names"
    return_data = true

    metric {
      namespace   = var.metrics_namespace
      metric_name = "creditor_portal.title_reads.count"
      dimensions  = merge(local.app_dimensions, { operation = "debtor_name" })
      period      = 900
      stat        = "Sum"
    }
  }
}

# Fontes da consulta de títulos indisponíveis (Portal 2, decisão 1923), separadas das do Início: falhas de fonte acima
# de metade das buscas e fichas abertas (mínimo de 3) ou 3+ falhas, em 3 de 3 períodos de 5 minutos. Ids próprios
# (prefixo title_/tsrc_/topen_): o gráfico do painel junta as consultas dos alarmes do credor e exige ids distintos.
resource "aws_cloudwatch_metric_alarm" "creditor_title_sources_unavailable" {
  alarm_name          = "${local.alarm_prefix}-creditor-title-sources-unavailable"
  alarm_description   = "Falhas de fonte da consulta de titulos do portal do credor acima de metade das buscas e fichas (minimo 3) ou 3+ falhas, por 15 minutos (creditor_portal.title_sources.unavailable). Ver o log tecnico do CreditorTitlesService e app.creditor-portal.source-timeout."
  comparison_operator = "GreaterThanThreshold"
  threshold           = 0
  evaluation_periods  = 3
  datapoints_to_alarm = 3
  treat_missing_data  = "notBreaching"
  alarm_actions       = local.alarm_actions
  ok_actions          = local.alarm_actions

  metric_query {
    id          = "title_breach"
    expression  = "IF((title_opens >= 3 AND title_unavailable > 0.5 * title_opens) OR title_unavailable >= 3, 1, 0)"
    label       = "Fontes da consulta de titulos indisponiveis"
    return_data = true
  }

  metric_query {
    id         = "title_unavailable"
    expression = join(" + ", [for s in local.creditor_title_sources : "FILL(tsrc_${s}, 0)"])
    label      = "creditor_portal.title_sources.unavailable (soma das fontes)"
  }

  metric_query {
    id         = "title_opens"
    expression = join(" + ", [for o in local.creditor_title_source_ops : "FILL(topen_${o}, 0)"])
    label      = "Buscas e fichas (creditor_portal.title_reads.count)"
  }

  dynamic "metric_query" {
    for_each = toset(local.creditor_title_sources)
    content {
      id = "tsrc_${metric_query.value}"
      metric {
        namespace   = var.metrics_namespace
        metric_name = "creditor_portal.title_sources.unavailable.count"
        dimensions  = merge(local.app_dimensions, { source = metric_query.value })
        period      = 300
        stat        = "Sum"
      }
    }
  }

  dynamic "metric_query" {
    for_each = toset(local.creditor_title_source_ops)
    content {
      id = "topen_${metric_query.value}"
      metric {
        namespace   = var.metrics_namespace
        metric_name = "creditor_portal.title_reads.count"
        dimensions  = merge(local.app_dimensions, { operation = metric_query.value })
        period      = 300
        stat        = "Sum"
      }
    }
  }
}
