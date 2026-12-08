# Alarmes da base aberta do CNPJ (ADR 0014), com provider simulado (sem credenciais AWS).
#   scripts/infra/terraform-check.sh modules/observability

mock_provider "aws" {
  override_during = plan
  mock_data "aws_iam_policy_document" { defaults = { json = "{\"Version\":\"2012-10-17\",\"Statement\":[]}" } }
  mock_resource "aws_sns_topic" { defaults = { arn = "arn:aws:sns:sa-east-1:123456789012:gestor-cobranca-homologacao-alarms" } }
  mock_resource "aws_cloudwatch_log_group" { defaults = { arn = "arn:aws:logs:sa-east-1:123456789012:log-group:x" } }
  mock_resource "aws_cloudwatch_metric_alarm" { defaults = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:outro" } }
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

run "alarmes_da_base_do_cnpj" {
  command = plan

  assert {
    condition = (aws_cloudwatch_metric_alarm.company_registry_stale.metric_name == "companyregistry.snapshot.age_days.value"
      && aws_cloudwatch_metric_alarm.company_registry_stale.statistic == "Maximum"
      && aws_cloudwatch_metric_alarm.company_registry_stale.threshold == 50
    && aws_cloudwatch_metric_alarm.company_registry_stale.treat_missing_data == "breaching")
    error_message = "idade da base do CNPJ: maximo entre instancias, acima de 50 dias, e falta de dado e alarme"
  }
  assert {
    condition = (strcontains(one(aws_cloudwatch_metric_alarm.company_registry["company-registry-refresh-failed"].metric_query).expression, "\"step\" != 'validation'")
    && strcontains(one(aws_cloudwatch_metric_alarm.company_registry["company-registry-month-rejected"].metric_query).expression, "\"step\" = 'validation'"))
    error_message = "falha de passo e mes recusado em alarmes separados"
  }
  assert {
    condition = (strcontains(one(aws_cloudwatch_metric_alarm.company_registry_operation_error.metric_query).expression, "\"outcome\" = 'error'")
    && aws_cloudwatch_metric_alarm.company_registry_operation_error.threshold == 3)
    error_message = "pedido da plataforma com erro do banco: 3 em 1 hora"
  }
  assert {
    condition     = alltrue([for a in aws_cloudwatch_metric_alarm.company_registry : !strcontains(one(a.metric_query).expression, "cnpj")])
    error_message = "nenhuma dimensao com CNPJ"
  }
}

run "idade_maxima_limitada" {
  command = plan

  variables {
    company_registry_max_age_days = 20
  }

  expect_failures = [var.company_registry_max_age_days]
}
