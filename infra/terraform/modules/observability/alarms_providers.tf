# -----------------------------------------------------------------------------
# Alarmes de recusa dos provedores externos (decisão 1716; docs/tecnico/logs-e-metricas.md §6.4).
# Pegam o que os alarmes do portal (decisão 1715) não veem: a recusa acontece depois do enfileiramento, nos jobs do
# communication (SendMessageJob) e do payment (InstructionRegistrationJob). Cada alarme é uma consulta do Metrics
# Insights que soma as dimensões técnicas (canal, provedor, tipo): canal ou provedor novo entra sem ajuste aqui. Nunca
# assessoria, credor, devedor, contato ou mensagem (RS-93) — o detalhe fica no log técnico. Provedor totalmente fora
# aparece antes no jobs-dead (alarms.tf: jobs esgotados em ~5 min); o transitório pega a degradação intermitente.
# Dimensões entre aspas no SCHEMA (ex.: "type"), para nunca colidir com palavra reservada do Metrics Insights.
# -----------------------------------------------------------------------------

locals {
  provider_alarms = {
    messaging-provider-rejected = {
      metric      = "communication.send.attempts.count"
      dimensions  = ["channel", "provider", "outcome"]
      where       = "\"outcome\" = 'rejected'"
      threshold   = var.messaging_provider_rejected_threshold
      periods     = 1
      description = "${var.messaging_provider_rejected_threshold} ou mais mensagens recusadas pelo provedor (WhatsApp ou e-mail) em 15 minutos (communication.send.attempts rejected): um errorCode so = credencial, remetente ou template (SMTP: configuracao da plataforma; WhatsApp: conta do canal); codigos variados de destinatario = contatos invalidos da carga. Ver o WARN Provedor recusou a mensagem (provider, errorCode)."
    }
    messaging-provider-transient = {
      metric      = "communication.send.attempts.count"
      dimensions  = ["channel", "provider", "outcome"]
      where       = "\"outcome\" = 'transient'"
      threshold   = var.messaging_provider_transient_threshold
      periods     = 2
      description = "${var.messaging_provider_transient_threshold} ou mais falhas transitorias de envio ao provedor de mensagens em cada um de 2 periodos seguidos de 15 minutos (communication.send.attempts transient): provedor instavel ou lento. Provedor totalmente fora aparece antes no jobs-dead (communication.send); esgotadas as tentativas, a mensagem fica FAILED e o job DEAD."
    }
    payment-provider-failed = {
      metric      = "payment.instructions.count"
      dimensions  = ["type", "outcome"]
      where       = "\"outcome\" = 'failed'"
      threshold   = var.payment_provider_failed_threshold
      periods     = 1
      description = "${var.payment_provider_failed_threshold} ou mais cobrancas Pix encerradas como FAILED no registro em 15 minutos (payment.instructions failed): recusa definitiva do PSP, PSP fora apos 6 tentativas (~5 min) ou conta Pix do sistema inativa, sem certificado ou credenciais. Ver o code no WARN Cobranca Pix recusada pelo provedor. Devedores sem conseguir pagar."
    }
  }
}

resource "aws_cloudwatch_metric_alarm" "provider" {
  for_each = local.provider_alarms

  alarm_name          = "${local.alarm_prefix}-${each.key}"
  alarm_description   = each.value.description
  comparison_operator = "GreaterThanOrEqualToThreshold"
  threshold           = each.value.threshold
  evaluation_periods  = each.value.periods
  datapoints_to_alarm = each.value.periods
  treat_missing_data  = "notBreaching"
  alarm_actions       = local.alarm_actions
  ok_actions          = local.alarm_actions

  metric_query {
    id          = "total"
    label       = "${trimsuffix(each.value.metric, ".count")} (soma)"
    period      = 900
    return_data = true
    expression  = "SELECT SUM(\"${each.value.metric}\") FROM SCHEMA(\"${var.metrics_namespace}\", ${join(", ", [for d in concat(["application", "env"], each.value.dimensions) : "\"${d}\""])}) WHERE \"application\" = '${var.application_name}' AND \"env\" = '${var.environment}' AND ${each.value.where}"
  }
}
