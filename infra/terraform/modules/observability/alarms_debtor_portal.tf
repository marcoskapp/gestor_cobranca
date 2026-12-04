# -----------------------------------------------------------------------------
# Alarmes do portal do devedor (decisão 1715; docs/tecnico/logs-e-metricas.md §6.3).
# Métricas portal.* da aplicação, somadas por Metrics Insights sobre as dimensões técnicas (rota, método, canal,
# motivo, job, chave e evento do bloqueio): uma rota, canal, motivo ou chave nova entra sozinha, sem ajuste aqui.
# Dimensões só application/env e as técnicas: nunca assessoria, credor, portal (slug), devedor, documento ou IP
# (RS-93) — quem e de onde ficam no log de acesso. O reuso do token de renovação do portal já dispara o alarme global
# token-reuse (alarms.tf).
# Dimensões entre aspas no SCHEMA e no WHERE, como em alarms_providers.tf: method e key são palavras reservadas do
# Metrics Insights e, sem aspas, o PutMetricAlarm recusa a consulta no apply (o plan e o teste com mock não pegam).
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
      where       = "\"outcome\" = 'INVALID'"
      threshold   = 30
      period      = 900
      description = "Portal do devedor: 30 ou mais codigos, links ou respostas de conhecimento recusados em 15 minutos (portal.access.logins INVALID): possivel varredura."
    }
    code-decoy = {
      metric      = "portal.access.code_requests.count"
      dimensions  = ["channel", "outcome"]
      where       = "\"outcome\" = 'DECOY'"
      threshold   = 30
      period      = 900
      description = "Portal do devedor: 30 ou mais pedidos de codigo para documento sem cadastro em 15 minutos (portal.access.code_requests DECOY): possivel enumeracao de documentos."
    }
    codes-not-delivered = {
      metric      = "portal.access.code_requests.count"
      dimensions  = ["channel", "outcome"]
      where       = "\"outcome\" = 'NOT_DELIVERED'"
      threshold   = 10
      period      = 900
      description = "Portal do devedor: 10 ou mais codigos de acesso recusados antes do envio em 15 minutos (portal.access.code_requests NOT_DELIVERED): template de autenticacao ausente, devedor sem contato no canal, canal sem conta, porteiro ou fila portal_code_dispatch cheia. Provedor fora do ar nao aparece aqui (communication.send.attempts)."
    }
    # SEG-20261204-35 (decisão 1810): disparo de códigos a documentos de uma lista, distribuído por IPs abaixo do limite
    # por IP, e insistência contra bloqueios. Nenhum desses sinais conta em INVALID ou DECOY.
    codes-sent = {
      metric      = "portal.access.code_requests.count"
      dimensions  = ["channel", "outcome"]
      where       = "\"outcome\" = 'SENT'"
      threshold   = var.debtor_portal_codes_sent_threshold
      period      = 900
      description = "Portal do devedor: volume de codigos de acesso enviados em 15 minutos acima do normal (portal.access.code_requests SENT): possivel disparo de codigos a devedores a partir de uma lista de documentos (custo de SMS/WhatsApp, incomodo ao devedor). Limiar em variavel, recalibrado com o trafego real."
    }
    code-daily-cap = {
      metric      = "portal.access.code_requests.count"
      dimensions  = ["channel", "outcome"]
      where       = "\"outcome\" = 'DAILY_CAP'"
      threshold   = 20
      period      = 900
      description = "Portal do devedor: 20 ou mais pedidos de codigo recusados pelo teto diario do documento em 15 minutos (portal.access.code_requests DAILY_CAP): insistencia em disparar codigos para os mesmos documentos."
    }
    locks-applied = {
      metric      = "portal.access.locks.count"
      dimensions  = ["key", "event"]
      where       = "\"event\" = 'APPLIED'"
      threshold   = 10
      period      = 900
      description = "Portal do devedor: 10 ou mais bloqueios progressivos aplicados em 15 minutos (portal.access.locks APPLIED, por documento, IP ou representante): tentativas repetidas contra varios documentos ou de varios IPs."
    }
    locks-refused = {
      metric      = "portal.access.locks.count"
      dimensions  = ["key", "event"]
      where       = "\"event\" = 'REFUSED'"
      threshold   = 30
      period      = 900
      description = "Portal do devedor: 30 ou mais requisicoes recusadas por bloqueio vigente em 15 minutos (portal.access.locks REFUSED): insistencia contra bloqueios, que nao conta como codigo invalido."
    }
    representative-unconfirmed = {
      metric      = "portal.representative.count"
      dimensions  = ["outcome"]
      where       = "\"outcome\" = 'UNCONFIRMED'"
      threshold   = 10
      period      = 900
      description = "Portal do devedor: 10 ou mais confirmacoes de representante da empresa recusadas em 15 minutos (portal.representative UNCONFIRMED): possivel tentativa de adivinhar CPF."
    }
    pix-failed = {
      metric      = "portal.pix.count"
      dimensions  = ["outcome"]
      where       = "\"outcome\" = 'FAILED'"
      threshold   = 3
      period      = 900
      description = "Portal do devedor: 3 ou mais Pix da parcela nao gerados em 15 minutos (portal.pix FAILED): conta Pix ausente, provedor nao habilitado no ambiente ou acordo/titulo indisponivel; ver o WARN Pix do portal nao gerado (reason). Recusa do provedor e assincrona (payment.instructions failed) e nao entra aqui."
    }
    service-requests-undelivered = {
      metric      = "portal.service_requests.count"
      dimensions  = ["reason", "outcome"]
      where       = "\"outcome\" = 'UNDELIVERED'"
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
      "SELECT SUM(\"${each.value.metric}\") FROM SCHEMA(\"${var.metrics_namespace}\", ${join(", ", [for d in concat(["application", "env"], each.value.dimensions) : "\"${d}\""])}) WHERE \"application\" = '${var.application_name}'",
      "\"env\" = '${var.environment}'",
      each.value.where,
    ]))
  }
}
