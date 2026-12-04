# Alarmes de recusa dos provedores de mensagens e de cobrança (decisão 1716), com provider simulado (sem credenciais AWS).
#   scripts/infra/terraform-check.sh modules/observability

mock_provider "aws" {
  override_during = plan
  mock_data "aws_iam_policy_document" { defaults = { json = "{\"Version\":\"2012-10-17\",\"Statement\":[]}" } }
  mock_resource "aws_sns_topic" { defaults = { arn = "arn:aws:sns:sa-east-1:123456789012:gestor-cobranca-homologacao-alarms" } }
  mock_resource "aws_cloudwatch_log_group" { defaults = { arn = "arn:aws:logs:sa-east-1:123456789012:log-group:x" } }
  mock_resource "aws_cloudwatch_metric_alarm" { defaults = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:outro" } }
}

# ARN próprio para estes alarmes (o mock dá o mesmo ARN a todos): o painel precisa listar os 3.
override_resource {
  target          = aws_cloudwatch_metric_alarm.provider
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:provider" }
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
run "alarmes_de_recusa_dos_provedores" {
  command = plan

  assert {
    condition     = toset(keys(aws_cloudwatch_metric_alarm.provider)) == toset(["messaging-provider-rejected", "messaging-provider-transient", "payment-provider-failed"])
    error_message = "os três alarmes de provedor"
  }
  assert {
    condition = (aws_cloudwatch_metric_alarm.provider["messaging-provider-rejected"].threshold == 50
      && aws_cloudwatch_metric_alarm.provider["messaging-provider-rejected"].evaluation_periods == 1
      && aws_cloudwatch_metric_alarm.provider["messaging-provider-transient"].threshold == 20
      && aws_cloudwatch_metric_alarm.provider["messaging-provider-transient"].evaluation_periods == 2
      && aws_cloudwatch_metric_alarm.provider["messaging-provider-transient"].datapoints_to_alarm == 2
      && aws_cloudwatch_metric_alarm.provider["payment-provider-failed"].threshold == 3
    && aws_cloudwatch_metric_alarm.provider["payment-provider-failed"].evaluation_periods == 1)
    error_message = "limiares padrão da decisão 1716 (transitórias: 2 períodos seguidos)"
  }
  assert {
    condition = alltrue([for k, a in aws_cloudwatch_metric_alarm.provider :
      a.alarm_name == "gestor-cobranca-homologacao-${k}"
      && a.comparison_operator == "GreaterThanOrEqualToThreshold"
      && a.treat_missing_data == "notBreaching"
      && length(a.alarm_actions) == 0
    && one([for q in a.metric_query : q.period if q.return_data == true]) == 900])
    error_message = "nome com o prefixo do ambiente, >= limiar, sem dado não é alarme, 15 minutos, sem SNS aprovado"
  }
  # Consulta exata: o SCHEMA só casa a métrica com exatamente estas dimensões (tags de CommunicationMetrics e
  # PaymentMetrics mais application/env); uma dimensão a mais ou a menos deixaria o alarme mudo (sem dado = OK).
  assert {
    condition = alltrue([for k, want in {
      "messaging-provider-rejected"  = "SELECT SUM(\"communication.send.attempts.count\") FROM SCHEMA(\"GestorCobranca\", \"application\", \"env\", \"channel\", \"provider\", \"outcome\") WHERE \"application\" = 'gestor-cobranca' AND \"env\" = 'homologacao' AND \"outcome\" = 'rejected'"
      "messaging-provider-transient" = "SELECT SUM(\"communication.send.attempts.count\") FROM SCHEMA(\"GestorCobranca\", \"application\", \"env\", \"channel\", \"provider\", \"outcome\") WHERE \"application\" = 'gestor-cobranca' AND \"env\" = 'homologacao' AND \"outcome\" = 'transient'"
      "payment-provider-failed"      = "SELECT SUM(\"payment.instructions.count\") FROM SCHEMA(\"GestorCobranca\", \"application\", \"env\", \"type\", \"outcome\") WHERE \"application\" = 'gestor-cobranca' AND \"env\" = 'homologacao' AND \"outcome\" = 'failed'"
    } : one([for q in aws_cloudwatch_metric_alarm.provider[k].metric_query : q.expression]) == want])
    error_message = "consulta do Metrics Insights de cada alarme (métrica, dimensões exatas do SCHEMA e filtro do resultado)"
  }
}

run "limiares_por_ambiente" {
  command = plan

  variables {
    messaging_provider_rejected_threshold  = 200
    messaging_provider_transient_threshold = 80
    payment_provider_failed_threshold      = 10
  }

  assert {
    condition = (aws_cloudwatch_metric_alarm.provider["messaging-provider-rejected"].threshold == 200
      && aws_cloudwatch_metric_alarm.provider["messaging-provider-transient"].threshold == 80
    && aws_cloudwatch_metric_alarm.provider["payment-provider-failed"].threshold == 10)
    error_message = "os limiares vêm das variáveis do ambiente"
  }
}

run "limiar_zero_e_recusado" {
  command = plan

  variables {
    payment_provider_failed_threshold = 0
  }

  expect_failures = [var.payment_provider_failed_threshold]
}

# Painel operacional: os 3 alarmes no widget "Alarmes" e um gráfico com a mesma consulta e o mesmo período de cada um.
run "painel_dos_provedores" {
  command = plan

  assert {
    condition = length([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets :
    w if w.type == "alarm" && length([for x in w.properties.alarms : x if x == "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:provider"]) == 3]) == 1
    error_message = "os três alarmes de recusa dos provedores no widget de alarmes do painel"
  }
  assert {
    condition = alltrue([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets :
      toset([for m in w.properties.metrics : "${m[0].expression}|${m[0].period}"]) == toset([for a in aws_cloudwatch_metric_alarm.provider :
    "${one(a.metric_query).expression}|${one(a.metric_query).period}"]) if w.type == "metric" && w.properties.title == "Recusa dos provedores (alarmes)"])
    error_message = "o gráfico usa a consulta e o período de cada alarme"
  }
  assert {
    condition = length([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets :
    w if w.type == "metric" && w.properties.title == "Recusa dos provedores (alarmes)" && length(w.properties.metrics) == 3]) == 1
    error_message = "um gráfico \"Recusa dos provedores (alarmes)\" com uma série por alarme"
  }
}
