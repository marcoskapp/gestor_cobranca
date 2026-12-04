# Alarme do retorno recusado de titular eliminado (decisão 1608), com provider simulado (sem credenciais AWS).
#   scripts/infra/terraform-check.sh modules/observability

mock_provider "aws" {
  override_during = plan
  mock_data "aws_iam_policy_document" { defaults = { json = "{\"Version\":\"2012-10-17\",\"Statement\":[]}" } }
  mock_resource "aws_sns_topic" { defaults = { arn = "arn:aws:sns:sa-east-1:123456789012:gestor-cobranca-homologacao-alarms" } }
  mock_resource "aws_cloudwatch_log_group" { defaults = { arn = "arn:aws:logs:sa-east-1:123456789012:log-group:x" } }
  mock_resource "aws_cloudwatch_metric_alarm" { defaults = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:outro" } }
}

# ARNs próprios (o mock dá o mesmo ARN a todos os alarmes): o painel precisa listar cada um.
override_resource {
  target          = aws_cloudwatch_metric_alarm.erased_subject_returns_refused
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:erased-subject" }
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

run "alarme_do_retorno_de_titular_eliminado" {
  command = plan

  assert {
    condition     = aws_cloudwatch_metric_alarm.erased_subject_returns_refused.threshold == 10
    error_message = "O alarme do retorno recusado dispara acima de 10 por hora."
  }

  assert {
    condition = length([for q in aws_cloudwatch_metric_alarm.erased_subject_returns_refused.metric_query : q
    if q.metric != null && length(q.metric) > 0]) == 3
    error_message = "O alarme soma as três origens da tentativa (carga, cadastro de devedor e coobrigado)."
  }

  assert {
    condition = alltrue([for q in aws_cloudwatch_metric_alarm.erased_subject_returns_refused.metric_query :
    alltrue([for m in q.metric : !contains(keys(m.dimensions), "creditor") && !contains(keys(m.dimensions), "document")])])
    error_message = "Sem dimensão de credor ou documento."
  }
}

# Painel operacional: o alarme no widget "Alarmes" e um gráfico com a mesma soma por fonte, em janelas de 1 hora.
run "painel_de_compliance" {
  command = plan

  assert {
    condition     = length([for a in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : w.properties.alarms if w.type == "alarm"]) : a if a == "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:erased-subject"]) == 1
    error_message = "o alarme de retorno recusado de titular eliminado no widget de alarmes do painel"
  }
  assert {
    condition     = [for m in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : w.properties.metrics if w.type == "metric" && w.properties.title == "Compliance (alarmes)"]) : m[0].id if length(m) == 1] == ["refused"]
    error_message = "a soma do alarme aparece no gráfico"
  }
  assert {
    condition = (toset([for m in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : w.properties.metrics if w.type == "metric" && w.properties.title == "Compliance (alarmes)"]) : m[length(m) - 1].id if length(m) > 1 && try(m[length(m) - 1].visible, true) == false]) == toset(["src_import", "src_debtor_form", "src_co_obligor_form"])
    && alltrue([for m in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : w.properties.metrics if w.type == "metric" && w.properties.title == "Compliance (alarmes)"]) : m[length(m) - 1].period == one(distinct([for q in aws_cloudwatch_metric_alarm.erased_subject_returns_refused.metric_query : one(q.metric).period if length(q.metric) > 0]))]))
    error_message = "as três fontes ocultas, com o id da expressão, e tudo no período das métricas do alarme (1 hora)"
  }
}
