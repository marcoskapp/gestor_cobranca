# Alarmes das falhas de agendamento dos módulos (<modulo>.jobs.failures, analytics/costing.refresh.failures; decisões 1926 e
# 1929), com provider simulado (sem credenciais AWS).
#   scripts/infra/terraform-check.sh modules/observability

mock_provider "aws" {
  override_during = plan
  mock_data "aws_iam_policy_document" { defaults = { json = "{\"Version\":\"2012-10-17\",\"Statement\":[]}" } }
  mock_resource "aws_sns_topic" { defaults = { arn = "arn:aws:sns:sa-east-1:123456789012:gestor-cobranca-homologacao-alarms" } }
  mock_resource "aws_cloudwatch_log_group" { defaults = { arn = "arn:aws:logs:sa-east-1:123456789012:log-group:x" } }
  mock_resource "aws_cloudwatch_metric_alarm" { defaults = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:outro" } }
}

override_resource {
  target          = aws_cloudwatch_metric_alarm.job_failures
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:job-failures" }
}

override_resource {
  target          = aws_cloudwatch_metric_alarm.job_failures_total
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:job-failures-total" }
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

run "alarmes_das_falhas_de_agendamento" {
  command = plan

  # a lista é contrato com o código (JobFailureAlarmContractTest no backend); portal.job.failures fica no
  # debtor-job-failures (alarms_debtor_portal.tf)
  assert {
    condition = toset(keys(aws_cloudwatch_metric_alarm.job_failures)) == toset([
      "analytics.refresh.failures", "assistant.jobs.failures", "campaign.jobs.failures", "collection.jobs.failures",
      "communication.jobs.failures", "costing.refresh.failures", "creditor_portal.jobs.failures",
      "creditor_request.jobs.failures", "debt.jobs.failures", "helpdesk.jobs.failures", "incentive.jobs.failures", "legal.jobs.failures", "negotiation.jobs.failures",
      "payment.jobs.failures", "pendingwork.jobs.failures", "scoring.jobs.failures", "telephony.jobs.failures",
    ])
    error_message = "um alarme de limiar 1 por métrica de falha de agendamento do código (sem portal.job.failures)"
  }
  assert {
    condition = toset(keys(aws_cloudwatch_metric_alarm.job_failures_total)) == toset([
      "analytics.refresh.failures", "assistant.jobs.failures", "campaign.jobs.failures", "collection.jobs.failures",
      "communication.jobs.failures", "incentive.jobs.failures", "payment.jobs.failures", "telephony.jobs.failures",
    ])
    error_message = "alarme da soma (limiar 3) só nas métricas com jobs frequentes"
  }
  assert {
    condition = alltrue([for k, a in aws_cloudwatch_metric_alarm.job_failures :
      a.threshold == 1 && a.comparison_operator == "GreaterThanOrEqualToThreshold" && a.treat_missing_data == "notBreaching"
      && a.evaluation_periods == 1 && length(a.metric_query) == 1 && one(a.metric_query).period == 3600
      && one(a.metric_query).return_data == true
    ])
    error_message = "1 falha em 1 hora (nunca 24 h) dos jobs não frequentes"
  }
  assert {
    condition = alltrue([for k, a in aws_cloudwatch_metric_alarm.job_failures_total :
      a.threshold == 3 && a.comparison_operator == "GreaterThanOrEqualToThreshold" && a.treat_missing_data == "notBreaching"
      && a.evaluation_periods == 1 && length(a.metric_query) == 1 && one(a.metric_query).period == 3600
      && one(a.metric_query).expression == "SELECT SUM(\"${k}.count\") FROM SCHEMA(\"GestorCobranca\", \"application\", \"env\", \"${k == "analytics.refresh.failures" ? "trigger" : "job"}\") WHERE \"application\" = 'gestor-cobranca' AND \"env\" = 'homologacao'"
    ])
    error_message = "3 ou mais falhas em 1 hora, somados todos os jobs da métrica"
  }
  assert {
    condition     = one(aws_cloudwatch_metric_alarm.job_failures["debt.jobs.failures"].metric_query).expression == "SELECT SUM(\"debt.jobs.failures.count\") FROM SCHEMA(\"GestorCobranca\", \"application\", \"env\", \"job\") WHERE \"application\" = 'gestor-cobranca' AND \"env\" = 'homologacao'"
    error_message = "módulo só com jobs diários: limiar 1 sobre todos os jobs"
  }
  assert {
    condition     = one(aws_cloudwatch_metric_alarm.job_failures["payment.jobs.failures"].metric_query).expression == "SELECT SUM(\"payment.jobs.failures.count\") FROM SCHEMA(\"GestorCobranca\", \"application\", \"env\", \"job\") WHERE \"application\" = 'gestor-cobranca' AND \"env\" = 'homologacao' AND \"job\" != 'expiration' AND \"job\" != 'pix_sync'"
    error_message = "módulo misto: o limiar 1 exclui os jobs frequentes por != (Metrics Insights não aceita IN nem OR)"
  }
  assert {
    condition     = one(aws_cloudwatch_metric_alarm.job_failures["costing.refresh.failures"].metric_query).expression == "SELECT SUM(\"costing.refresh.failures.count\") FROM SCHEMA(\"GestorCobranca\", \"application\", \"env\", \"trigger\") WHERE \"application\" = 'gestor-cobranca' AND \"env\" = 'homologacao'"
    error_message = "falhas da apuração de custos pela tag trigger"
  }
  assert {
    condition = (aws_cloudwatch_metric_alarm.job_failures["creditor_portal.jobs.failures"].alarm_name == "gestor-cobranca-homologacao-creditor-portal-jobs-failures"
      && aws_cloudwatch_metric_alarm.job_failures_total["collection.jobs.failures"].alarm_name == "gestor-cobranca-homologacao-collection-jobs-failures-total"
    && aws_cloudwatch_metric_alarm.job_failures["analytics.refresh.failures"].alarm_name == "gestor-cobranca-homologacao-analytics-refresh-failures")
    error_message = "nome do alarme é a métrica com hífens (<prefixo>-<modulo>-jobs-failures e -total)"
  }
  assert {
    condition     = alltrue([for a in concat(values(aws_cloudwatch_metric_alarm.job_failures), values(aws_cloudwatch_metric_alarm.job_failures_total)) : length(a.alarm_actions) == 0])
    error_message = "sem SNS aprovado, os alarmes ficam só no console, como os demais"
  }
  assert {
    condition = (length([for a in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : w.properties.alarms if w.type == "alarm"]) : a if a == "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:job-failures"]) == 17
      && length([for a in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : w.properties.alarms if w.type == "alarm"]) : a if a == "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:job-failures-total"]) == 8
    && length(one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : w.properties.alarms if w.type == "alarm"])) <= 100)
    error_message = "os alarmes de falha de agendamento no widget de alarmes do painel (que aceita até 100 alarmes)"
  }
}
