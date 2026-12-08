# -----------------------------------------------------------------------------
# Alarmes da base aberta do CNPJ (ADR 0014; docs/tecnico/desenho/companyregistry.md §9; logs-e-metricas.md).
# Só números e códigos fechados: nenhuma métrica traz CNPJ. Com o job desligado (company_registry_enabled = false) a
# idade publicada é -1 e nenhum alarme dispara.
# -----------------------------------------------------------------------------

# Base ativa com mais de 50 dias desde o mês de referência: a atualização mensal parou (fonte fora, mês recusado,
# falhas seguidas). Cada instância publica a idade; vale o máximo, e sem dado conta como alarme.
resource "aws_cloudwatch_metric_alarm" "company_registry_stale" {
  alarm_name          = "${local.alarm_prefix}-company-registry-stale"
  alarm_description   = "Base do CNPJ com mais de ${var.company_registry_max_age_days} dias (companyregistry.snapshot.age_days): a carga mensal da Receita parou. Ver companyregistry.refresh.failed no log tecnico e o estado em companyregistry.snapshot."
  namespace           = var.metrics_namespace
  metric_name         = "companyregistry.snapshot.age_days.value"
  dimensions          = local.app_dimensions
  statistic           = "Maximum"
  period              = 3600
  evaluation_periods  = 1
  comparison_operator = "GreaterThanThreshold"
  threshold           = var.company_registry_max_age_days
  treat_missing_data  = "breaching"
  alarm_actions       = local.alarm_actions
  ok_actions          = local.alarm_actions
}

locals {
  company_registry_alarms = {
    company-registry-refresh-failed = {
      where       = "\"step\" != 'validation'"
      description = "Passo do job da base do CNPJ falhou (companyregistry.refresh.failures, code fechado): fonte da Receita fora, arquivo ausente ou divergente, limite do zip, trava ou banco. O proximo dia retoma do passo; 3 falhas seguidas deixam o mes FAILED. Ver companyregistry.refresh.failed no log tecnico."
    }
    company-registry-month-rejected = {
      where       = "\"step\" = 'validation'"
      description = "Mes da base do CNPJ recusado pela validacao de plausibilidade (companyregistry.refresh.failures step=validation): base truncada, corrompida ou fora do padrao. A base anterior continua; revisar antes de liberar (R-14)."
    }
  }
}

resource "aws_cloudwatch_metric_alarm" "company_registry" {
  for_each = local.company_registry_alarms

  alarm_name          = "${local.alarm_prefix}-${each.key}"
  alarm_description   = each.value.description
  comparison_operator = "GreaterThanOrEqualToThreshold"
  threshold           = 1
  evaluation_periods  = 1
  datapoints_to_alarm = 1
  treat_missing_data  = "notBreaching"
  alarm_actions       = local.alarm_actions
  ok_actions          = local.alarm_actions

  metric_query {
    id          = "total"
    label       = "companyregistry.refresh.failures (soma)"
    period      = 3600
    return_data = true
    expression  = "SELECT SUM(\"companyregistry.refresh.failures.count\") FROM SCHEMA(\"${var.metrics_namespace}\", \"application\", \"env\", \"step\", \"code\") WHERE \"application\" = '${var.application_name}' AND \"env\" = '${var.environment}' AND ${each.value.where}"
  }
}

# Pedido da plataforma (liberar, voltar, tentar de novo; ADR 0019) que o executor não conseguiu aplicar por erro do
# banco: o pedido continua pendente e bloqueia os seguintes (um pendente por vez), inclusive um "voltar" urgente.
# 3 erros em 1 hora = executor quebrado (a conferência roda a cada minuto); a falha pontual não dispara.
resource "aws_cloudwatch_metric_alarm" "company_registry_operation_error" {
  alarm_name          = "${local.alarm_prefix}-company-registry-operation-error"
  alarm_description   = "Pedido da plataforma na base do CNPJ nao aplicado por erro do banco (companyregistry.operation outcome=error): o pedido segue pendente e bloqueia os proximos. Ver companyregistry.operation.failed (code, SQLState) no log tecnico e os grants do loader em companyregistry.operation_request."
  comparison_operator = "GreaterThanOrEqualToThreshold"
  threshold           = 3
  evaluation_periods  = 1
  datapoints_to_alarm = 1
  treat_missing_data  = "notBreaching"
  alarm_actions       = local.alarm_actions
  ok_actions          = local.alarm_actions

  metric_query {
    id          = "total"
    label       = "companyregistry.operation outcome=error (soma)"
    period      = 3600
    return_data = true
    expression  = "SELECT SUM(\"companyregistry.operation.count\") FROM SCHEMA(\"${var.metrics_namespace}\", \"application\", \"env\", \"action\", \"outcome\") WHERE \"application\" = '${var.application_name}' AND \"env\" = '${var.environment}' AND \"outcome\" = 'error'"
  }
}
