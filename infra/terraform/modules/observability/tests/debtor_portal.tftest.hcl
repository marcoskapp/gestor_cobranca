# Alarmes do portal do devedor (decisão 1715), com provider simulado (sem credenciais AWS).
#   scripts/infra/terraform-check.sh modules/observability

mock_provider "aws" {
  override_during = plan
  mock_data "aws_iam_policy_document" { defaults = { json = "{\"Version\":\"2012-10-17\",\"Statement\":[]}" } }
  mock_resource "aws_sns_topic" { defaults = { arn = "arn:aws:sns:sa-east-1:123456789012:gestor-cobranca-homologacao-alarms" } }
  mock_resource "aws_cloudwatch_log_group" { defaults = { arn = "arn:aws:logs:sa-east-1:123456789012:log-group:x" } }
  mock_resource "aws_cloudwatch_metric_alarm" { defaults = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:outro" } }
}

# ARN próprio para estes alarmes (o mock dá o mesmo ARN a todos): o painel precisa listar os 8.
override_resource {
  target          = aws_cloudwatch_metric_alarm.debtor_portal
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:debtor" }
}

variables {
  name_prefix              = "gestor-cobranca-homologacao"
  environment              = "homologacao"
  region                   = "sa-east-1"
  account_id               = "123456789012"
  alb_arn_suffix           = "app/x/1"
  target_group_arn_suffix  = "targetgroup/x/1"
  autoscaling_group_name   = "gestor-cobranca-homologacao-app"
  db_instance_identifier   = "gestor-cobranca-homologacao-db"
  db_allocated_storage_gib = 50
  db_max_connections       = 200
}

run "alarmes_do_portal_do_devedor" {
  command = plan

  assert {
    condition = toset(keys(aws_cloudwatch_metric_alarm.debtor_portal)) == toset([
      "rate-limited", "login-invalid", "code-decoy", "codes-not-delivered", "representative-unconfirmed", "pix-failed",
      "service-requests-undelivered", "job-failures",
    ])
    error_message = "os oito alarmes do portal do devedor"
  }
  assert {
    condition = (aws_cloudwatch_metric_alarm.debtor_portal["rate-limited"].threshold == 50
      && aws_cloudwatch_metric_alarm.debtor_portal["login-invalid"].threshold == 30
      && aws_cloudwatch_metric_alarm.debtor_portal["code-decoy"].threshold == 30
      && aws_cloudwatch_metric_alarm.debtor_portal["codes-not-delivered"].threshold == 10
      && aws_cloudwatch_metric_alarm.debtor_portal["representative-unconfirmed"].threshold == 10
      && aws_cloudwatch_metric_alarm.debtor_portal["pix-failed"].threshold == 3
      && aws_cloudwatch_metric_alarm.debtor_portal["service-requests-undelivered"].threshold == 3
    && aws_cloudwatch_metric_alarm.debtor_portal["job-failures"].threshold == 1)
    error_message = "limiares da decisão 1715"
  }
  assert {
    condition = alltrue([for k, a in aws_cloudwatch_metric_alarm.debtor_portal :
      a.alarm_name == "gestor-cobranca-homologacao-debtor-${k}"
      && a.comparison_operator == "GreaterThanOrEqualToThreshold"
      && a.treat_missing_data == "notBreaching"
    && length([for q in a.metric_query : q if q.return_data == true]) == 1])
    error_message = "nome com o prefixo do ambiente, >= limiar, sem dado não é alarme, uma consulta"
  }
  assert {
    condition = (one([for q in aws_cloudwatch_metric_alarm.debtor_portal["service-requests-undelivered"].metric_query : q.period]) == 3600
    && alltrue([for k, a in aws_cloudwatch_metric_alarm.debtor_portal : k == "service-requests-undelivered" || one([for q in a.metric_query : q.period]) == 900]))
    error_message = "15 minutos, exceto pedidos de atendimento não entregues (1 hora)"
  }
  # Consulta exata de cada alarme: o SCHEMA só casa a métrica com exatamente estas dimensões (tags de PortalMetrics e do
  # PortalAccessController mais application/env); uma dimensão a mais ou a menos deixaria o alarme mudo (sem dado = OK).
  assert {
    condition = alltrue([for k, want in {
      "rate-limited"                 = "SELECT SUM(\"portal.access.rate_limited.count\") FROM SCHEMA(\"GestorCobranca\", application, env, route) WHERE application = 'gestor-cobranca' AND env = 'homologacao'"
      "login-invalid"                = "SELECT SUM(\"portal.access.logins.count\") FROM SCHEMA(\"GestorCobranca\", application, env, method, outcome) WHERE application = 'gestor-cobranca' AND env = 'homologacao' AND outcome = 'INVALID'"
      "code-decoy"                   = "SELECT SUM(\"portal.access.code_requests.count\") FROM SCHEMA(\"GestorCobranca\", application, env, channel, outcome) WHERE application = 'gestor-cobranca' AND env = 'homologacao' AND outcome = 'DECOY'"
      "codes-not-delivered"          = "SELECT SUM(\"portal.access.code_requests.count\") FROM SCHEMA(\"GestorCobranca\", application, env, channel, outcome) WHERE application = 'gestor-cobranca' AND env = 'homologacao' AND outcome = 'NOT_DELIVERED'"
      "representative-unconfirmed"   = "SELECT SUM(\"portal.representative.count\") FROM SCHEMA(\"GestorCobranca\", application, env, outcome) WHERE application = 'gestor-cobranca' AND env = 'homologacao' AND outcome = 'UNCONFIRMED'"
      "pix-failed"                   = "SELECT SUM(\"portal.pix.count\") FROM SCHEMA(\"GestorCobranca\", application, env, outcome) WHERE application = 'gestor-cobranca' AND env = 'homologacao' AND outcome = 'FAILED'"
      "service-requests-undelivered" = "SELECT SUM(\"portal.service_requests.count\") FROM SCHEMA(\"GestorCobranca\", application, env, reason, outcome) WHERE application = 'gestor-cobranca' AND env = 'homologacao' AND outcome = 'UNDELIVERED'"
      "job-failures"                 = "SELECT SUM(\"portal.job.failures.count\") FROM SCHEMA(\"GestorCobranca\", application, env, job) WHERE application = 'gestor-cobranca' AND env = 'homologacao'"
    } : one([for q in aws_cloudwatch_metric_alarm.debtor_portal[k].metric_query : q.expression]) == want])
    error_message = "consulta do Metrics Insights de cada alarme (métrica, dimensões exatas do SCHEMA e filtro do resultado)"
  }
  # RS-93: nenhuma dimensão de assessoria, credor, portal, devedor, documento ou IP nas consultas
  assert {
    condition = alltrue([for a in aws_cloudwatch_metric_alarm.debtor_portal : alltrue([for q in a.metric_query :
      length(regexall("(?i)tenant|creditor|slug|debtor|document|cpf|ip\\b|session", q.expression)) == 0
    ])])
    error_message = "nenhuma dimensão de assessoria, credor, portal, devedor, documento ou IP nos alarmes do devedor"
  }
  assert {
    condition     = alltrue([for a in aws_cloudwatch_metric_alarm.debtor_portal : length(a.alarm_actions) == 0])
    error_message = "sem SNS aprovado, os alarmes ficam só no console, como os demais"
  }
}

# Painel operacional: os 8 alarmes no widget "Alarmes" e um gráfico com a mesma consulta e o mesmo período de cada um.
run "painel_do_portal_do_devedor" {
  command = plan

  assert {
    condition = length([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets :
    w if w.type == "alarm" && length([for x in w.properties.alarms : x if x == "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:debtor"]) == 8]) == 1
    error_message = "os oito alarmes do portal do devedor no widget de alarmes do painel"
  }
  assert {
    condition = alltrue([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets :
      toset([for m in w.properties.metrics : "${m[0].expression}|${m[0].period}"]) == toset([for a in aws_cloudwatch_metric_alarm.debtor_portal :
    "${one(a.metric_query).expression}|${one(a.metric_query).period}"]) if w.type == "metric" && w.properties.title == "Portal do devedor (alarmes)"])
    error_message = "o gráfico usa a consulta e o período de cada alarme"
  }
  assert {
    condition = length([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets :
    w if w.type == "metric" && w.properties.title == "Portal do devedor (alarmes)" && length(w.properties.metrics) == 8]) == 1
    error_message = "um gráfico \"Portal do devedor (alarmes)\" com uma série por alarme"
  }
}
