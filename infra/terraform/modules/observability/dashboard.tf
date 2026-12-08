# -----------------------------------------------------------------------------
# Painel operacional: tráfego e erros, latência, capacidade, banco, filas e segurança.
# -----------------------------------------------------------------------------

locals {
  alb_dim = ["LoadBalancer", var.alb_arn_suffix]
  tg_dim  = ["LoadBalancer", var.alb_arn_suffix, "TargetGroup", var.target_group_arn_suffix]
  rds_dim = ["DBInstanceIdentifier", var.db_instance_identifier]
  app_dim = ["application", var.application_name, "env", var.environment]
  asg_dim = ["AutoScalingGroupName", var.autoscaling_group_name]

  widget_defaults = { region = var.region, view = "timeSeries", stacked = false, period = 300 }

  widgets = [
    { title = "Requisicoes e erros (ALB)", x = 0, y = 0, w = 12, metrics = [
      concat(["AWS/ApplicationELB", "RequestCount"], local.alb_dim, [{ stat = "Sum", label = "Requisicoes" }]),
      concat(["AWS/ApplicationELB", "HTTPCode_Target_5XX_Count"], local.alb_dim, [{ stat = "Sum", label = "5xx aplicacao", yAxis = "right" }]),
      concat(["AWS/ApplicationELB", "HTTPCode_ELB_5XX_Count"], local.alb_dim, [{ stat = "Sum", label = "5xx ALB", yAxis = "right" }]),
      concat(["AWS/ApplicationELB", "HTTPCode_Target_4XX_Count"], local.alb_dim, [{ stat = "Sum", label = "4xx", yAxis = "right" }]),
    ] },
    { title = "Latencia (ALB TargetResponseTime)", x = 12, y = 0, w = 12, metrics = [
      concat(["AWS/ApplicationELB", "TargetResponseTime"], local.tg_dim, [{ stat = "p50", label = "p50" }]),
      concat(["AWS/ApplicationELB", "TargetResponseTime"], local.tg_dim, [{ stat = "p95", label = "p95" }]),
      concat(["AWS/ApplicationELB", "TargetResponseTime"], local.tg_dim, [{ stat = "p99", label = "p99" }]),
    ], annotations = { horizontal = [{ label = "Alarme p95", value = var.latency_p95_threshold_seconds }] } },
    { title = "Instancias (saude e capacidade)", x = 0, y = 6, w = 8, metrics = [
      concat(["AWS/ApplicationELB", "HealthyHostCount"], local.tg_dim, [{ stat = "Minimum", label = "Saudaveis" }]),
      concat(["AWS/ApplicationELB", "UnHealthyHostCount"], local.tg_dim, [{ stat = "Maximum", label = "Nao saudaveis" }]),
      concat(["AWS/AutoScaling", "GroupDesiredCapacity"], local.asg_dim, [{ stat = "Maximum", label = "Desejadas" }]),
    ] },
    { title = "CPU e memoria das instancias", x = 8, y = 6, w = 8, metrics = [
      concat(["AWS/EC2", "CPUUtilization"], local.asg_dim, [{ stat = "Average", label = "CPU media %" }]),
      concat([var.host_metrics_namespace, "mem_used_percent"], local.asg_dim, [{ stat = "Maximum", label = "Memoria max %" }]),
      concat([var.host_metrics_namespace, "disk_used_percent"], local.asg_dim, [{ stat = "Maximum", label = "Disco max %" }]),
    ] },
    { title = "Pool de conexoes (Hikari)", x = 16, y = 6, w = 8, metrics = [
      concat([var.metrics_namespace, "hikaricp.connections.active.value"], local.app_dim, ["pool", "app-pool", { stat = "Maximum", label = "Ativas" }]),
      concat([var.metrics_namespace, "hikaricp.connections.pending.value"], local.app_dim, ["pool", "app-pool", { stat = "Maximum", label = "Aguardando" }]),
    ] },
    { title = "RDS: CPU e conexoes", x = 0, y = 12, w = 8, metrics = [
      concat(["AWS/RDS", "CPUUtilization"], local.rds_dim, [{ stat = "Average", label = "CPU %" }]),
      concat(["AWS/RDS", "DatabaseConnections"], local.rds_dim, [{ stat = "Maximum", label = "Conexoes", yAxis = "right" }]),
    ] },
    { title = "RDS: latencia de I/O", x = 8, y = 12, w = 8, metrics = [
      concat(["AWS/RDS", "ReadLatency"], local.rds_dim, [{ stat = "Average", label = "Leitura" }]),
      concat(["AWS/RDS", "WriteLatency"], local.rds_dim, [{ stat = "Average", label = "Escrita" }]),
    ] },
    { title = "RDS: armazenamento e memoria livres", x = 16, y = 12, w = 8, metrics = [
      concat(["AWS/RDS", "FreeStorageSpace"], local.rds_dim, [{ stat = "Minimum", label = "Disco livre" }]),
      concat(["AWS/RDS", "FreeableMemory"], local.rds_dim, [{ stat = "Minimum", label = "Memoria livre (minima)", yAxis = "right" }]),
      concat(["AWS/RDS", "FreeableMemory"], local.rds_dim, [{
        stat = aws_cloudwatch_metric_alarm.rds_freeable_memory.statistic, label = "Memoria livre (media, como o alarme)", yAxis = "right"
      }]),
      ], annotations = { horizontal = [{
        label = "Alarme memoria livre", value = aws_cloudwatch_metric_alarm.rds_freeable_memory.threshold, yAxis = "right"
    }] } },
    { title = "Jobs e eventos", x = 0, y = 18, w = 12, metrics = [
      concat([var.metrics_namespace, "jobs.pending.value"], local.app_dim, [{ stat = "Maximum", label = "Jobs pendentes" }]),
      concat([var.metrics_namespace, "jobs.dead.value"], local.app_dim, [{ stat = "Maximum", label = "Jobs DEAD" }]),
      concat([var.metrics_namespace, "events.publications.incomplete.value"], local.app_dim, [{ stat = "Maximum", label = "Eventos incompletos" }]),
    ] },
    { title = "Seguranca e rastreabilidade", x = 12, y = 18, w = 12, metrics = [
      concat([var.metrics_namespace, "access.events.count"], local.app_dim, ["type", "LOGIN_FAILURE", "success", "false", { stat = "Sum", label = "Logins negados" }]),
      concat([var.metrics_namespace, "access.log.write_failures.count"], local.app_dim, [{ stat = "Sum", label = "Falhas log de acesso" }]),
      concat([var.metrics_namespace, "audit.seal.failures.count"], local.app_dim, [{ stat = "Sum", label = "Falhas selagem" }]),
      [local.logs_namespace, "access.token_reuse", "env", var.environment, { stat = "Sum", label = "Reuso de token" }],
      [local.logs_namespace, "technical.errors", "env", var.environment, { stat = "Sum", label = "Erros tecnicos (log)" }],
    ] },
    # Mesma consulta do Metrics Insights e mesmo período de cada alarme (decisões 1715 e 1716): o gráfico mostra
    # exatamente o que o alarme avalia, sem dimensão de assessoria, credor ou devedor (RS-93).
    # codes-sent (volume normal de envios, dezenas a centenas) no eixo direito, para não achatar as contagens de 1 a 30.
    { title = "Portal do devedor (alarmes)", x = 0, y = 24, w = 12, metrics = [
      for k, a in aws_cloudwatch_metric_alarm.debtor_portal : [merge({
        expression = one(a.metric_query).expression
        id         = "debtor_${replace(k, "-", "_")}"
        label      = "${k} (${local.window_label[one(a.metric_query).period]})"
        period     = one(a.metric_query).period
      }, k == "codes-sent" ? { yAxis = "right" } : {})]
    ] },
    { title = "Recusa dos provedores (alarmes)", x = 12, y = 24, w = 12, metrics = [
      for k, a in aws_cloudwatch_metric_alarm.provider : [{
        expression = one(a.metric_query).expression
        id         = replace(k, "-", "_")
        label      = "${k} (${local.window_label[one(a.metric_query).period]})"
        period     = one(a.metric_query).period
      }]
    ] },
    { title = "Portal do credor (alarmes)", x = 0, y = 30, w = 16, metrics = concat(local.query_alarm_series.creditor_portal, [
      for a in local.creditor_portal_insights_alarms : [{
        expression = one(a.metric_query).expression
        id         = one(a.metric_query).id
        label      = "${one(a.metric_query).label} (${local.window_label[one(a.metric_query).period]})"
        period     = one(a.metric_query).period
      }]
      ], [
      for a in local.creditor_portal_single_alarms :
      concat([a.namespace, a.metric_name], flatten([for k, v in a.dimensions : [k, v]]), [{
        stat = a.statistic, period = a.period, label = "${trimprefix(a.alarm_name, "${local.alarm_prefix}-")} (${local.window_label[a.period]})"
      }])
    ]) },
    { title = "Compliance (alarmes)", x = 16, y = 30, w = 8, metrics = local.query_alarm_series.compliance },
  ]
}

# Séries dos alarmes de metric math (portal do credor e compliance), tiradas das próprias consultas dos alarmes: as
# métricas de base entram ocultas (com o id que a expressão usa) e as expressões aparecem, no período das métricas do
# alarme — o gráfico soma exatamente o que o alarme soma. Condição 0/1 (IF) no eixo direito, para não achatar as
# contagens. Alarmes de métrica única (filtros do log de acesso) entram como a própria métrica, no período do alarme.
# Após o apply, o provider devolve expression "" e metric vazio onde o plano tem null: os filtros cobrem os dois, e as
# consultas são percorridas por id (ordem de chave), não pela ordem do conjunto metric_query, que muda com o conteúdo.
# Dimensões só application/env e as técnicas (fonte, operação, teto, eventType): nunca assessoria, credor ou pessoa (RS-93).
locals {
  window_label = { 300 = "5 min", 900 = "15 min", 3600 = "1 h" }

  query_alarm_widgets = {
    creditor_portal = [
      aws_cloudwatch_metric_alarm.creditor_home_sources_unavailable,
      aws_cloudwatch_metric_alarm.creditor_title_sources_unavailable,
      aws_cloudwatch_metric_alarm.creditor_daily_limit,
      aws_cloudwatch_metric_alarm.creditor_immediate_suspensions,
    ]
    compliance = [aws_cloudwatch_metric_alarm.erased_subject_returns_refused]
  }
  # alarmes Metrics Insights do portal do credor (decisão 1925): a própria consulta, no período do alarme
  creditor_portal_insights_alarms = [
    aws_cloudwatch_metric_alarm.creditor_read_rate_limited,
    aws_cloudwatch_metric_alarm.creditor_upload_rate_limited,
  ]
  creditor_portal_single_alarms = concat(
    [for a in aws_cloudwatch_metric_alarm.creditor_auth_failures : a],
    [aws_cloudwatch_metric_alarm.creditor_scope_denied],
  )

  query_alarm_series = { for w, alarms in local.query_alarm_widgets : w => concat(
    concat([for a in alarms : [
      for id, q in { for m in a.metric_query : m.id => m } : [merge({
        expression = q.expression
        id         = id
        label      = "${q.label} (${local.window_label[max([for m in a.metric_query : one(m.metric).period if length(m.metric) > 0]...)]})"
        period     = max([for m in a.metric_query : one(m.metric).period if length(m.metric) > 0]...)
      }, startswith(q.expression, "IF(") ? { yAxis = "right" } : {})] if q.expression != null && q.expression != ""
    ]]...),
    concat([for a in alarms : [
      for id, q in { for m in a.metric_query : m.id => m } : concat([one(q.metric).namespace, one(q.metric).metric_name],
        flatten([for k, v in one(q.metric).dimensions : [k, v]]),
      [{ id = id, stat = one(q.metric).stat, period = one(q.metric).period, visible = false }]) if length(q.metric) > 0
    ]]...),
  ) }
}

resource "aws_cloudwatch_dashboard" "operational" {
  dashboard_name = "${var.name_prefix}-operacional"

  dashboard_body = jsonencode({
    widgets = concat(
      [for w in local.widgets : {
        type   = "metric"
        x      = w.x
        y      = w.y
        width  = w.w
        height = 6
        properties = merge(local.widget_defaults, {
          title   = w.title
          metrics = w.metrics
          }, try({ annotations = w.annotations }, {})
        )
      }],
      [{
        type   = "alarm"
        x      = 0
        y      = 36
        width  = 24
        height = 6
        properties = {
          title  = "Alarmes"
          alarms = local.dashboard_alarm_arns
        }
      }]
    )
  })
}

locals {
  dashboard_alarm_arns = concat([
    aws_cloudwatch_metric_alarm.alb_5xx_rate.arn,
    aws_cloudwatch_metric_alarm.alb_latency_p95.arn,
    aws_cloudwatch_metric_alarm.unhealthy_hosts.arn,
    aws_cloudwatch_metric_alarm.no_healthy_hosts.arn,
    aws_cloudwatch_metric_alarm.rds_cpu.arn,
    aws_cloudwatch_metric_alarm.rds_connections.arn,
    aws_cloudwatch_metric_alarm.rds_free_storage.arn,
    aws_cloudwatch_metric_alarm.rds_freeable_memory.arn,
    aws_cloudwatch_metric_alarm.jobs_dead.arn,
    aws_cloudwatch_metric_alarm.events_incomplete_growth.arn,
    aws_cloudwatch_metric_alarm.access_log_write_failures.arn,
    aws_cloudwatch_metric_alarm.audit_seal_failures.arn,
    aws_cloudwatch_metric_alarm.login_failure_anomaly.arn,
    aws_cloudwatch_metric_alarm.token_reuse.arn,
    aws_cloudwatch_metric_alarm.bootstrap_failures.arn,
    aws_cloudwatch_metric_alarm.host_memory.arn,
    aws_cloudwatch_metric_alarm.host_disk.arn,
    aws_cloudwatch_metric_alarm.inbox_sla_breaches.arn,
    aws_cloudwatch_metric_alarm.inbox_realtime_listener.arn,
    aws_cloudwatch_metric_alarm.telephony_bridge_interrupted.arn,
    aws_cloudwatch_metric_alarm.ingestion_subject_recheck_dead.arn,
    aws_cloudwatch_metric_alarm.ingestion_subject_recheck_rearm_error.arn,
    ],
    [for a in aws_cloudwatch_metric_alarm.debtor_portal : a.arn], # decisão 1715
    [for a in aws_cloudwatch_metric_alarm.provider : a.arn],      # decisão 1716
    [for a in concat(local.query_alarm_widgets.creditor_portal, local.creditor_portal_insights_alarms, local.creditor_portal_single_alarms) : a.arn],
    # consulta de títulos do portal do credor (Portal 2, decisão 1913): só no widget de alarmes
    [aws_cloudwatch_metric_alarm.creditor_debtor_name_quota.arn, aws_cloudwatch_metric_alarm.creditor_debtor_name_reads.arn],
    # ficha "Devedor" do portal do credor (ADR 0020): só no widget de alarmes
    [for a in local.creditor_debtor_alarms : a.arn],
    [for a in local.query_alarm_widgets.compliance : a.arn],
    [aws_cloudwatch_metric_alarm.company_registry_stale.arn], # base do CNPJ (ADR 0014)
    [for a in aws_cloudwatch_metric_alarm.company_registry : a.arn],
    [for a in aws_cloudwatch_metric_alarm.job_failures : a.arn],       # falhas dos agendamentos (decisões 1926 e 1929)
    [for a in aws_cloudwatch_metric_alarm.job_failures_total : a.arn], # idem, soma com os jobs frequentes
  )
}
