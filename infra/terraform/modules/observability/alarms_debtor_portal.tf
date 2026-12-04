# -----------------------------------------------------------------------------
# Alarmes do portal do devedor (decisão 1715; docs/tecnico/logs-e-metricas.md §6.3).
# Métricas portal.* da aplicação, somadas por Metrics Insights sobre as dimensões técnicas (rota, método, canal,
# motivo, job): uma rota, canal ou motivo novo entra sozinho, sem ajuste aqui. Dimensões só application/env e as
# técnicas: nunca assessoria, credor, portal (slug), devedor, documento ou IP (RS-93) — quem e de onde ficam no log de
# acesso. O reuso do token de renovação do portal já dispara o alarme global token-reuse (alarms.tf).
# -----------------------------------------------------------------------------

locals {
  debtor_portal_alarms = {
    rate-limited = {
      metric      = "portal.access.rate_limited.count"
      dimensions  = ["route"]
      where       = ""
      threshold   = 50
      period      = 900
      description = "Portal do devedor: 50 ou mais pedidos recusados pelo limite por IP em 15 minutos (portal.access.rate_limited, rotas portal e refresh): uso automatizado ou tela em laco."
    }
    login-invalid = {
      metric      = "portal.access.logins.count"
      dimensions  = ["method", "outcome"]
      where       = "outcome = 'INVALID'"
      threshold   = 30
      period      = 900
      description = "Portal do devedor: 30 ou mais codigos, links ou respostas de conhecimento recusados em 15 minutos (portal.access.logins INVALID): possivel varredura."
    }
    code-decoy = {
      metric      = "portal.access.code_requests.count"
      dimensions  = ["channel", "outcome"]
      where       = "outcome = 'DECOY'"
      threshold   = 30
      period      = 900
      description = "Portal do devedor: 30 ou mais pedidos de codigo para documento sem cadastro em 15 minutos (portal.access.code_requests DECOY): possivel enumeracao de documentos."
    }
    codes-not-delivered = {
      metric      = "portal.access.code_requests.count"
      dimensions  = ["channel", "outcome"]
      where       = "outcome = 'NOT_DELIVERED'"
      threshold   = 10
      period      = 900
      description = "Portal do devedor: 10 ou mais codigos de acesso recusados antes do envio em 15 minutos (portal.access.code_requests NOT_DELIVERED): template de autenticacao ausente, devedor sem contato no canal, canal sem conta, porteiro ou fila portal_code_dispatch cheia. Provedor fora do ar nao aparece aqui (communication.send.attempts)."
    }
    representative-unconfirmed = {
      metric      = "portal.representative.count"
      dimensions  = ["outcome"]
      where       = "outcome = 'UNCONFIRMED'"
      threshold   = 10
      period      = 900
      description = "Portal do devedor: 10 ou mais confirmacoes de representante da empresa recusadas em 15 minutos (portal.representative UNCONFIRMED): possivel tentativa de adivinhar CPF."
    }
    pix-failed = {
      metric      = "portal.pix.count"
      dimensions  = ["outcome"]
      where       = "outcome = 'FAILED'"
      threshold   = 3
      period      = 900
      description = "Portal do devedor: 3 ou mais Pix da parcela nao gerados em 15 minutos (portal.pix FAILED): conta Pix ausente, provedor nao habilitado no ambiente ou acordo/titulo indisponivel; ver o WARN Pix do portal nao gerado (reason). Recusa do provedor e assincrona (payment.instructions failed) e nao entra aqui."
    }
    service-requests-undelivered = {
      metric      = "portal.service_requests.count"
      dimensions  = ["reason", "outcome"]
      where       = "outcome = 'UNDELIVERED'"
      threshold   = 3
      period      = 3600
      description = "Portal do devedor: 3 ou mais pedidos de atendimento sem conversa aberta em 1 hora (portal.service_requests UNDELIVERED): ficam so na lista de pedidos do portal."
    }
    job-failures = {
      metric      = "portal.job.failures.count"
      dimensions  = ["job"]
      where       = ""
      threshold   = 1
      period      = 900
      description = "Portal do devedor: falha dos agendamentos portal.session_expiry ou portal.retention (portal.job.failures); ver o log tecnico do PortalJobs."
    }
  }
}

resource "aws_cloudwatch_metric_alarm" "debtor_portal" {
  for_each = local.debtor_portal_alarms

  alarm_name          = "${local.alarm_prefix}-debtor-${each.key}"
  alarm_description   = each.value.description
  comparison_operator = "GreaterThanOrEqualToThreshold"
  threshold           = each.value.threshold
  evaluation_periods  = 1
  datapoints_to_alarm = 1
  treat_missing_data  = "notBreaching"
  alarm_actions       = local.alarm_actions
  ok_actions          = local.alarm_actions

  metric_query {
    id          = "total"
    label       = "${trimsuffix(each.value.metric, ".count")} (soma)"
    period      = each.value.period
    return_data = true
    expression = join(" AND ", compact([
      "SELECT SUM(\"${each.value.metric}\") FROM SCHEMA(\"${var.metrics_namespace}\", ${join(", ", concat(["application", "env"], each.value.dimensions))}) WHERE application = '${var.application_name}'",
      "env = '${var.environment}'",
      each.value.where,
    ]))
  }
}
