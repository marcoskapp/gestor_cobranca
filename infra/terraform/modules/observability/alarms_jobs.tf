# -----------------------------------------------------------------------------
# Falhas dos agendamentos dos módulos (<modulo>.jobs.failures{job}, analytics.refresh.failures{trigger} e
# costing.refresh.failures{trigger}; decisões 1926 e 1929; logs-e-metricas.md §6.7).
# Por métrica, dois alarmes Metrics Insights:
#   - <métrica>: 1 falha em 1 hora dos jobs que NÃO estão em "frequent" (diários, mensais, de hora em hora, na subida
#     e o job novo ainda não classificado). Com poucas assessorias, o job diário quebrado falha 1 ou 2 vezes por dia, e
#     um limiar maior nunca dispararia;
#   - <métrica>-total (só onde há jobs frequentes): 3 ou mais falhas em 1 hora, somados todos os jobs. Os frequentes
#     rodam a cada 15 min ou menos (ou uma vez por item de trabalho, como o envio de mensagem); quebrados, passam de 3
#     em 1 hora em qualquer assessoria, e a falha pontual (banco ou provedor fora por um instante) não dispara.
# O job novo entra sozinho no limiar 1 (a lista é dos frequentes, não dos diários): na pior hipótese um job frequente
# esquecido na lista faz barulho, nunca silêncio. A lista é contrato com o código: o JobFailureAlarmContractTest
# (backend) falha se uma métrica de falha de agendamento existir no código e não aqui (salvo as cobertas por outro
# arquivo: portal.job.failures → debtor-job-failures; companyregistry.refresh.failures → company-registry-*), se a tag
# for outra, ou se um job frequente da lista não existir mais no código.
# Metrics Insights só aceita =, != e AND no WHERE: os frequentes saem do alarme de limiar 1 por "!=".
# Dimensões só application/env/<tag>: nunca assessoria, credor ou pessoa (RS-93).
# -----------------------------------------------------------------------------

locals {
  # métrica → tag que identifica o job e jobs frequentes (a cada 15 min ou menos, ou um por item de trabalho)
  job_failure_metrics = {
    "analytics.refresh.failures"     = { tag = "trigger", frequent = ["scheduled"] }
    "assistant.jobs.failures"        = { tag = "job", frequent = ["stale_turns"] }
    "campaign.jobs.failures"         = { tag = "job", frequent = ["sweep", "resume", "holdout", "campaign.step", "campaign.enroll"] }
    "collection.jobs.failures"       = { tag = "job", frequent = ["collection.auto_distribution", "collection.callback_missed", "collection.dispute_mail", "collection.dispute_document_scan"] }
    "communication.jobs.failures"    = { tag = "job", frequent = ["sla_scan", "communication.send"] }
    "costing.refresh.failures"       = { tag = "trigger", frequent = [] }
    "creditor_portal.jobs.failures"  = { tag = "job", frequent = [] }
    "creditor_request.jobs.failures" = { tag = "job", frequent = [] }
    "debt.jobs.failures"             = { tag = "job", frequent = [] }
    "helpdesk.jobs.failures"         = { tag = "job", frequent = [] }
    "incentive.jobs.failures"        = { tag = "job", frequent = ["incentive.posting_sweep"] }
    "legal.jobs.failures"            = { tag = "job", frequent = [] }
    "negotiation.jobs.failures"      = { tag = "job", frequent = [] }
    "payment.jobs.failures"          = { tag = "job", frequent = ["expiration", "pix_sync"] }
    "pendingwork.jobs.failures"      = { tag = "job", frequent = [] }
    "scoring.jobs.failures"          = { tag = "job", frequent = [] }
    "telephony.jobs.failures"        = { tag = "job", frequent = ["dialer_heartbeat", "agent_timeout", "stale_calls", "telephony.dial", "telephony.bridge", "telephony.recording_fetch"] }
  }

  job_failure_where = "\"application\" = '${var.application_name}' AND \"env\" = '${var.environment}'"
}

# 1 falha em 1 hora dos jobs não frequentes (o job diário quebrado com poucas assessorias falha 1 vez por dia).
resource "aws_cloudwatch_metric_alarm" "job_failures" {
  for_each = local.job_failure_metrics

  alarm_name          = "${local.alarm_prefix}-${replace(replace(each.key, ".", "-"), "_", "-")}"
  alarm_description   = "Falha de agendamento diario, mensal ou de hora em hora em 1 hora (${each.key}, ${each.value.tag} fora dos frequentes). Ver o log tecnico ERROR do modulo (atributos ${each.value.tag} e tenantId) e docs/tecnico/logs-e-metricas.md secao 6.7."
  comparison_operator = "GreaterThanOrEqualToThreshold"
  threshold           = 1
  evaluation_periods  = 1
  datapoints_to_alarm = 1
  treat_missing_data  = "notBreaching"
  alarm_actions       = local.alarm_actions
  ok_actions          = local.alarm_actions

  metric_query {
    id          = "failures"
    label       = "${each.key} (jobs nao frequentes)"
    period      = 3600
    return_data = true
    expression  = "SELECT SUM(\"${each.key}.count\") FROM SCHEMA(\"${var.metrics_namespace}\", \"application\", \"env\", \"${each.value.tag}\") WHERE ${join(" AND ", concat([local.job_failure_where], [for j in each.value.frequent : "\"${each.value.tag}\" != '${j}'"]))}"
  }
}

# 3 ou mais falhas em 1 hora, somados todos os jobs da métrica (só onde há jobs frequentes).
resource "aws_cloudwatch_metric_alarm" "job_failures_total" {
  for_each = { for k, v in local.job_failure_metrics : k => v if length(v.frequent) > 0 }

  alarm_name          = "${local.alarm_prefix}-${replace(replace(each.key, ".", "-"), "_", "-")}-total"
  alarm_description   = "3 ou mais falhas de agendamento em 1 hora (${each.key}, somados os jobs; os frequentes rodam a cada 15 min ou menos ou por item). Ver o log tecnico ERROR do modulo (atributos ${each.value.tag} e tenantId) e docs/tecnico/logs-e-metricas.md secao 6.7."
  comparison_operator = "GreaterThanOrEqualToThreshold"
  threshold           = 3
  evaluation_periods  = 1
  datapoints_to_alarm = 1
  treat_missing_data  = "notBreaching"
  alarm_actions       = local.alarm_actions
  ok_actions          = local.alarm_actions

  metric_query {
    id          = "failures"
    label       = "${each.key} (soma dos jobs)"
    period      = 3600
    return_data = true
    expression  = "SELECT SUM(\"${each.key}.count\") FROM SCHEMA(\"${var.metrics_namespace}\", \"application\", \"env\", \"${each.value.tag}\") WHERE ${local.job_failure_where}"
  }
}
