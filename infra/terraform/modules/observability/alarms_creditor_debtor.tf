# -----------------------------------------------------------------------------
# Ficha "Devedor" do portal do credor (ADR 0020; docs/tecnico/logs-e-metricas.md). Métricas só com application/env e
# a dimensão técnica (fonte, cota, operação): nunca assessoria, credor, pessoa ou devedor (RS-93). Quem abriu está no
# log de acesso (SENSITIVE_DATA_VIEWED, resource debtor_analysis; RATE_LIMITED, scope creditor_quota ou
# creditor_quota_shared). No máximo 10 métricas por alarme de metric math.
# -----------------------------------------------------------------------------

locals {
  # fontes da ficha (creditor_portal.sources.unavailable{source=debtor_*}); o alarme do Início soma só as dele
  # (debtor_references: referências dos títulos citados; debtor_portfolio_titles: títulos da carteira para os pedidos)
  # Limite: o alarme de metric math aceita 10 métricas e usa 9 aqui (uma por fonte). A próxima fonte nova exige dividir
  # o alarme (ex.: um para as fontes de leitura obrigatória e outro para as demais), não só acrescentar à lista.
  creditor_debtor_sources = ["debtor_titles", "debtor_cases", "debtor_attendance", "debtor_agreements", "debtor_payments",
  "debtor_requests", "debtor_legal", "debtor_references", "debtor_portfolio_titles"]
  # cotas diárias da ficha: a da pessoa e a do credor (creditor_portal.quota.refused{quota})
  creditor_debtor_quotas = ["debtor_analysis", "debtor_analysis_creditor"]
  creditor_debtor_alarms = [
    aws_cloudwatch_metric_alarm.creditor_debtor_timeline_slow,
    aws_cloudwatch_metric_alarm.creditor_debtor_sources_unavailable,
    aws_cloudwatch_metric_alarm.creditor_debtor_analysis_quota,
    aws_cloudwatch_metric_alarm.creditor_debtor_analysis_reads,
  ]
}

# Linha do tempo lenta (p95 acima de 3 s): páginas acima de 3 s (creditor_portal.debtor_timeline.slow) acima de 5% das
# páginas (mínimo de 20), em 3 de 3 períodos de 5 minutos. A fração lenta acima de 5% equivale ao p95 acima de 3 s, sem
# depender do percentil publicado pelo cliente (decisão 2016).
resource "aws_cloudwatch_metric_alarm" "creditor_debtor_timeline_slow" {
  alarm_name          = "${local.alarm_prefix}-creditor-debtor-timeline-slow"
  alarm_description   = "Linha do tempo da ficha do devedor no portal do credor lenta: mais de 5% das paginas acima de 3 s (p95 > 3 s; minimo 20 paginas) por 15 minutos. Ver creditor_portal.debtor_timeline.duration, as fontes indisponiveis e app.creditor-portal.debtor-timeline-budget."
  comparison_operator = "GreaterThanThreshold"
  threshold           = 0
  evaluation_periods  = 3
  datapoints_to_alarm = 3
  treat_missing_data  = "notBreaching"
  alarm_actions       = local.alarm_actions
  ok_actions          = local.alarm_actions

  metric_query {
    id          = "dtl_breach"
    expression  = "IF(dtl_pages >= 20 AND dtl_slow > 0.05 * dtl_pages, 1, 0)"
    label       = "Linha do tempo da ficha do devedor lenta"
    return_data = true
  }

  metric_query {
    id = "dtl_pages"
    metric {
      namespace   = var.metrics_namespace
      metric_name = "creditor_portal.debtor_timeline.duration.count"
      dimensions  = local.app_dimensions
      period      = 300
      stat        = "Sum"
    }
  }

  metric_query {
    id = "dtl_slow"
    metric {
      namespace   = var.metrics_namespace
      metric_name = "creditor_portal.debtor_timeline.slow.count"
      dimensions  = local.app_dimensions
      period      = 300
      stat        = "Sum"
    }
  }
}

# Fontes da ficha do devedor indisponíveis: mais de 5 falhas de fonte em 5 minutos (somadas as fontes debtor_*).
resource "aws_cloudwatch_metric_alarm" "creditor_debtor_sources_unavailable" {
  alarm_name          = "${local.alarm_prefix}-creditor-debtor-sources-unavailable"
  alarm_description   = "Fontes da ficha do devedor no portal do credor indisponiveis: mais de 5 falhas em 5 minutos (creditor_portal.sources.unavailable{source=debtor_*}). Ver o log tecnico do CreditorDebtorAnalysisService e app.creditor-portal.source-timeout."
  comparison_operator = "GreaterThanThreshold"
  threshold           = 5
  evaluation_periods  = 1
  treat_missing_data  = "notBreaching"
  alarm_actions       = local.alarm_actions
  ok_actions          = local.alarm_actions

  metric_query {
    id          = "dsrc_total"
    expression  = join(" + ", [for s in local.creditor_debtor_sources : "FILL(dsrc_${s}, 0)"])
    label       = "Fontes da ficha do devedor indisponiveis"
    return_data = true
  }

  dynamic "metric_query" {
    for_each = toset(local.creditor_debtor_sources)
    content {
      id = "dsrc_${metric_query.value}"
      metric {
        namespace   = var.metrics_namespace
        metric_name = "creditor_portal.sources.unavailable.count"
        dimensions  = merge(local.app_dimensions, { source = metric_query.value })
        period      = 300
        stat        = "Sum"
      }
    }
  }
}

# Cotas diárias da ficha esgotadas (da pessoa ou do credor): uma recusa em 1 hora já alarma (o uso normal não chega
# perto de 50 fichas por pessoa nem de 300 por credor; quem chega está listando devedores).
resource "aws_cloudwatch_metric_alarm" "creditor_debtor_analysis_quota" {
  alarm_name          = "${local.alarm_prefix}-creditor-debtor-analysis-quota"
  alarm_description   = "Cota diaria de fichas do devedor esgotada no portal do credor (1 ou mais recusas em 1 hora; creditor_portal.quota.refused{quota=debtor_analysis ou debtor_analysis_creditor}). Ver o log de acesso (RATE_LIMITED, scope creditor_quota ou creditor_quota_shared)."
  comparison_operator = "GreaterThanOrEqualToThreshold"
  threshold           = 1
  evaluation_periods  = 1
  treat_missing_data  = "notBreaching"
  alarm_actions       = local.alarm_actions
  ok_actions          = local.alarm_actions

  metric_query {
    id          = "dq_total"
    expression  = join(" + ", [for q in local.creditor_debtor_quotas : "FILL(dq_${q}, 0)"])
    label       = "Recusas pela cota da ficha do devedor"
    return_data = true
  }

  dynamic "metric_query" {
    for_each = toset(local.creditor_debtor_quotas)
    content {
      id = "dq_${metric_query.value}"
      metric {
        namespace   = var.metrics_namespace
        metric_name = "creditor_portal.quota.refused.count"
        dimensions  = merge(local.app_dimensions, { quota = metric_query.value })
        period      = 3600
        stat        = "Sum"
      }
    }
  }
}

# Fichas do devedor abertas acima do padrão histórico (banda de anomalia, o mesmo padrão do "Mostrar nome"): raspagem
# espalhada entre pessoas, que a cota por pessoa não pega.
resource "aws_cloudwatch_metric_alarm" "creditor_debtor_analysis_reads" {
  alarm_name          = "${local.alarm_prefix}-creditor-debtor-analysis-reads"
  alarm_description   = "Fichas do devedor abertas no portal do credor acima do padrao historico (creditor_portal.title_reads{operation=debtor_analysis}). Ver o log de acesso (SENSITIVE_DATA_VIEWED, resource debtor_analysis)."
  comparison_operator = "GreaterThanUpperThreshold"
  threshold_metric_id = "dband"
  evaluation_periods  = 3
  datapoints_to_alarm = 2
  treat_missing_data  = "notBreaching"
  alarm_actions       = local.alarm_actions
  ok_actions          = local.alarm_actions

  metric_query {
    id          = "dband"
    expression  = "ANOMALY_DETECTION_BAND(dopens, ${var.creditor_debtor_analysis_anomaly_band})"
    label       = "Faixa esperada"
    return_data = true
  }

  metric_query {
    id          = "dopens"
    return_data = true

    metric {
      namespace   = var.metrics_namespace
      metric_name = "creditor_portal.title_reads.count"
      dimensions  = merge(local.app_dimensions, { operation = "debtor_analysis" })
      period      = 900
      stat        = "Sum"
    }
  }
}
