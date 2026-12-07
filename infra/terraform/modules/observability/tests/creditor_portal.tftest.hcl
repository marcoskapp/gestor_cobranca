# Alarmes e filtros do portal do credor (fatia 8), com provider simulado (sem credenciais AWS).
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
  target          = aws_cloudwatch_metric_alarm.creditor_home_sources_unavailable
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-home" }
}

override_resource {
  target          = aws_cloudwatch_metric_alarm.creditor_rate_limited
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-rate" }
}

override_resource {
  target          = aws_cloudwatch_metric_alarm.creditor_daily_limit
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-daily-limit" }
}

override_resource {
  target          = aws_cloudwatch_metric_alarm.creditor_auth_failures
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-auth" }
}

override_resource {
  target          = aws_cloudwatch_metric_alarm.creditor_scope_denied
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-scope" }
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

run "filtros_do_log_de_acesso_do_credor" {
  command = plan

  assert {
    condition = alltrue([for fragment in [
      "$.route = \"/api/creditor/v1/*\"",
      "$.eventType = \"LOGIN_FAILURE\"",
      "$.eventType = \"MFA_FAILURE\"",
      "$.eventType = \"LOGIN_BLOCKED\"",
      "$.eventType = \"RATE_LIMITED\"",
    ] : strcontains(aws_cloudwatch_log_metric_filter.creditor_auth_failures.pattern, fragment)])
    error_message = "falhas de autenticação do credor: só as rotas /api/creditor/v1/* e os quatro tipos de evento"
  }
  assert {
    condition = (aws_cloudwatch_log_metric_filter.creditor_auth_failures.log_group_name == "/gestor-cobranca/homologacao/access"
    && aws_cloudwatch_log_metric_filter.creditor_scope_denied.log_group_name == "/gestor-cobranca/homologacao/access")
    error_message = "os filtros leem o grupo de log de acesso"
  }
  assert {
    condition = (strcontains(aws_cloudwatch_log_metric_filter.creditor_scope_denied.pattern, "$.eventType = \"SCOPE_DENIED\"")
    && strcontains(aws_cloudwatch_log_metric_filter.creditor_scope_denied.pattern, "$.actorType = \"CREDITOR\""))
    error_message = "sondagem de escopo: SCOPE_DENIED só do ator CREDITOR"
  }
  # RS-93: dimensões só de ambiente e tipo de evento (nada de assessoria, credor, pessoa, e-mail ou IP)
  assert {
    condition = (toset(keys(one(aws_cloudwatch_log_metric_filter.creditor_auth_failures.metric_transformation).dimensions)) == toset(["env", "eventType"])
    && toset(keys(one(aws_cloudwatch_log_metric_filter.creditor_scope_denied.metric_transformation).dimensions)) == toset(["env"]))
    error_message = "filtros do credor só com as dimensões env e eventType"
  }
}

run "alarmes_do_portal_do_credor" {
  command = plan

  assert {
    condition = (aws_cloudwatch_metric_alarm.creditor_auth_failures["login-failure"].threshold == 20
      && aws_cloudwatch_metric_alarm.creditor_auth_failures["login-failure"].period == 300
      && aws_cloudwatch_metric_alarm.creditor_auth_failures["login-blocked"].threshold == 3
      && aws_cloudwatch_metric_alarm.creditor_auth_failures["login-blocked"].period == 900
      && aws_cloudwatch_metric_alarm.creditor_auth_failures["mfa-failure"].threshold == 5
    && aws_cloudwatch_metric_alarm.creditor_auth_failures["mfa-failure"].period == 900)
    error_message = "LOGIN_FAILURE ≥ 20/5 min, LOGIN_BLOCKED ≥ 3/15 min, MFA_FAILURE ≥ 5/15 min"
  }
  assert {
    condition = alltrue([for a in aws_cloudwatch_metric_alarm.creditor_auth_failures :
    a.metric_name == "access.creditor_auth_failures" && toset(keys(a.dimensions)) == toset(["env", "eventType"]) && a.comparison_operator == "GreaterThanOrEqualToThreshold"])
    error_message = "alarmes de autenticação sobre o filtro do credor, por env e eventType"
  }
  assert {
    condition = (aws_cloudwatch_metric_alarm.creditor_scope_denied.threshold == 5
      && aws_cloudwatch_metric_alarm.creditor_scope_denied.period == 300
    && toset(keys(aws_cloudwatch_metric_alarm.creditor_scope_denied.dimensions)) == toset(["env"]))
    error_message = "sondagem de IDOR: 5 ou mais SCOPE_DENIED do credor em 5 minutos, só por env"
  }
  assert {
    condition = (aws_cloudwatch_metric_alarm.creditor_rate_limited.threshold == 50
      && aws_cloudwatch_metric_alarm.creditor_rate_limited.comparison_operator == "GreaterThanThreshold"
    && length([for q in aws_cloudwatch_metric_alarm.creditor_rate_limited.metric_query : q if q.return_data == true]) == 1)
    error_message = "picos de RATE_LIMITED: soma das recusas > 50 em 5 minutos"
  }
  assert {
    condition = alltrue([for o in ["dispute_messages", "dispute_message_download", "statement_movements", "statement_download"] :
    length([for q in aws_cloudwatch_metric_alarm.creditor_rate_limited.metric_query : q if q.id == "read_${o}"]) == 1])
    error_message = "as leituras das mensagens e dos demonstrativos do credor entram na soma das recusas por limite"
  }
  assert {
    condition = (aws_cloudwatch_metric_alarm.creditor_daily_limit.threshold == 5
      && aws_cloudwatch_metric_alarm.creditor_daily_limit.comparison_operator == "GreaterThanOrEqualToThreshold"
      && alltrue([for q in aws_cloudwatch_metric_alarm.creditor_daily_limit.metric_query : one(q.metric).period == 3600 if length(q.metric) > 0])
      && length([for q in aws_cloudwatch_metric_alarm.creditor_daily_limit.metric_query : q if length(q.metric) > 0]) == 5
    && length([for q in aws_cloudwatch_metric_alarm.creditor_daily_limit.metric_query : q if q.return_data == true]) == 1)
    error_message = "tetos diários das mensagens do credor: 5 ou mais recusas em 1 hora, somados os cinco tetos"
  }
  assert {
    condition = (aws_cloudwatch_metric_alarm.creditor_home_sources_unavailable.evaluation_periods == 3
      && aws_cloudwatch_metric_alarm.creditor_home_sources_unavailable.datapoints_to_alarm == 3
      && aws_cloudwatch_metric_alarm.creditor_home_sources_unavailable.treat_missing_data == "notBreaching"
    && strcontains(one([for q in aws_cloudwatch_metric_alarm.creditor_home_sources_unavailable.metric_query : q.expression if q.return_data == true]), "opens >= 3"))
    error_message = "fontes do Início: 3 de 3 períodos, mínimo de 3 aberturas, sem dado não é alarme"
  }
  # RS-93: as métricas da aplicação usadas pelos alarmes só têm application, env e a dimensão técnica (fonte, cache,
  # operação, motivo)
  assert {
    condition = alltrue(flatten([for alarm in [aws_cloudwatch_metric_alarm.creditor_rate_limited, aws_cloudwatch_metric_alarm.creditor_home_sources_unavailable, aws_cloudwatch_metric_alarm.creditor_daily_limit] : [
      for q in alarm.metric_query : [for m in q.metric : alltrue([for k in keys(m.dimensions) : contains(["application", "env", "source", "cache", "operation", "reason", "limit"], k)])]
    ]]))
    error_message = "nenhuma dimensão de assessoria, credor, pessoa, e-mail ou IP nas métricas dos alarmes do credor"
  }
  assert {
    condition     = alltrue([for a in concat(values(aws_cloudwatch_metric_alarm.creditor_auth_failures), [aws_cloudwatch_metric_alarm.creditor_scope_denied, aws_cloudwatch_metric_alarm.creditor_rate_limited, aws_cloudwatch_metric_alarm.creditor_home_sources_unavailable, aws_cloudwatch_metric_alarm.creditor_daily_limit]) : length(a.alarm_actions) == 0])
    error_message = "sem SNS aprovado, os alarmes ficam só no console, como os demais"
  }
}

# Painel operacional: os sete alarmes do portal do credor no widget "Alarmes" e um gráfico com as mesmas consultas
# (expressões visíveis, métricas de base ocultas com o id que a expressão usa) e as métricas dos filtros do log.
run "painel_do_portal_do_credor" {
  command = plan

  assert {
    condition = (length([for a in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : w.properties.alarms if w.type == "alarm"]) : a if a == "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-home"]) == 1
      && length([for a in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : w.properties.alarms if w.type == "alarm"]) : a if a == "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-rate"]) == 1
      && length([for a in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : w.properties.alarms if w.type == "alarm"]) : a if a == "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-auth"]) == 3
      && length([for a in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : w.properties.alarms if w.type == "alarm"]) : a if a == "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-daily-limit"]) == 1
    && length([for a in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : w.properties.alarms if w.type == "alarm"]) : a if a == "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-scope"]) == 1)
    error_message = "os sete alarmes do portal do credor no widget de alarmes do painel"
  }
  assert {
    condition     = toset([for m in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : w.properties.metrics if w.type == "metric" && w.properties.title == "Portal do credor (alarmes)"]) : m[0].id if length(m) == 1]) == toset(["breach", "unavailable", "opens", "rejected", "daily_limited"])
    error_message = "as expressões dos alarmes aparecem no gráfico"
  }
  assert {
    condition = toset([for m in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : w.properties.metrics if w.type == "metric" && w.properties.title == "Portal do credor (alarmes)"]) : m[length(m) - 1].id if length(m) > 1 && try(m[length(m) - 1].visible, true) == false]) == toset(concat(
      [for s in ["indicators", "transfer", "disputes", "statements", "payments"] : "src_${s}"],
      [for c in ["hit", "miss", "none"] : "open_${c}"],
      [for o in ["overview", "awaiting", "activity", "dispute_messages", "dispute_message_download", "statement_movements", "statement_download"] : "read_${o}"],
      [for o in ["payment_report", "payment_title_search", "dispute_response", "dispute_return_report", "dispute_message"] : "up_${o}"],
      [for l in ["dispute_messages", "dispute_documents", "conversation_documents", "creditor_messages", "creditor_bytes"] : "dl_${l}"],
    ))
    error_message = "as métricas de base entram ocultas, com o id que a expressão do alarme usa"
  }
  assert {
    condition = toset([for m in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : w.properties.metrics if w.type == "metric" && w.properties.title == "Portal do credor (alarmes)"]) : m[length(m) - 1].label if length(m) > 1 && try(m[length(m) - 1].visible, true)]) == toset([
      "creditor-login-failure (5 min)", "creditor-login-blocked (15 min)", "creditor-mfa-failure (15 min)", "creditor-scope-denied (5 min)",
    ])
    error_message = "os alarmes dos filtros do log de acesso entram como a própria métrica"
  }
  assert {
    # chaves de dimensão (posições 2, 4, ... de cada métrica) só de uma lista fechada de dimensões técnicas
    condition = length(setsubtract(toset(flatten([for m in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : w.properties.metrics if w.type == "metric" && w.properties.title == "Portal do credor (alarmes)"]) : [for i in range(2, length(m) - 1, 2) : m[i]] if length(m) > 1])),
    toset(["application", "env", "source", "cache", "operation", "reason", "limit", "eventType"]))) == 0
    error_message = "só dimensões técnicas no gráfico: nunca assessoria, credor, pessoa, e-mail, documento ou IP (RS-93)"
  }
  # AQ-01: um id repetido entre as consultas de um mesmo gráfico só falharia no apply (PutDashboard); vale para todos
  assert {
    condition = alltrue([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : (
      length(compact([for m in w.properties.metrics : try(m[length(m) - 1].id, null)]))
      == length(distinct(compact([for m in w.properties.metrics : try(m[length(m) - 1].id, null)])))
    ) if w.type == "metric"])
    error_message = "ids distintos entre as séries de cada gráfico do painel"
  }
  assert {
    condition = alltrue([for m in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets :
      w.properties.metrics if w.type == "metric" && w.properties.title == "Portal do credor (alarmes)"]) :
    try(m[0].yAxis, "left") == (startswith(try(m[0].expression, ""), "IF(") ? "right" : "left")])
    error_message = "a condição 0/1 do alarme fica no eixo direito, as contagens no esquerdo"
  }
}
