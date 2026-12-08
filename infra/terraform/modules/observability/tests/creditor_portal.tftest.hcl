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
  target          = aws_cloudwatch_metric_alarm.creditor_read_rate_limited
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-read-rate" }
}

override_resource {
  target          = aws_cloudwatch_metric_alarm.creditor_upload_rate_limited
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-upload-rate" }
}

override_resource {
  target          = aws_cloudwatch_metric_alarm.creditor_title_sources_unavailable
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-title-sources" }
}

override_resource {
  target          = aws_cloudwatch_metric_alarm.creditor_daily_limit
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-daily-limit" }
}

override_resource {
  target          = aws_cloudwatch_metric_alarm.creditor_immediate_suspensions
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-immediate-suspensions" }
}

override_resource {
  target          = aws_cloudwatch_metric_alarm.creditor_auth_failures
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-auth" }
}

override_resource {
  target          = aws_cloudwatch_metric_alarm.creditor_debtor_name_quota
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-name-quota" }
}

override_resource {
  target          = aws_cloudwatch_metric_alarm.creditor_debtor_name_reads
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-name-reads" }
}

override_resource {
  target          = aws_cloudwatch_metric_alarm.creditor_scope_denied
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-scope" }
}

override_resource {
  target          = aws_cloudwatch_metric_alarm.creditor_debtor_timeline_slow
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-debtor-slow" }
}

override_resource {
  target          = aws_cloudwatch_metric_alarm.creditor_debtor_sources_unavailable
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-debtor-sources" }
}

override_resource {
  target          = aws_cloudwatch_metric_alarm.creditor_debtor_analysis_quota
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-debtor-quota" }
}

override_resource {
  target          = aws_cloudwatch_metric_alarm.creditor_debtor_analysis_reads
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-debtor-reads" }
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
    condition = alltrue([for a in [aws_cloudwatch_metric_alarm.creditor_read_rate_limited, aws_cloudwatch_metric_alarm.creditor_upload_rate_limited] :
      a.threshold == 50 && a.comparison_operator == "GreaterThanThreshold" && length(a.metric_query) == 1
    && one(a.metric_query).period == 300 && one(a.metric_query).return_data == true && length(one(a.metric_query).metric) == 0])
    error_message = "picos de RATE_LIMITED: soma das recusas > 50 em 5 minutos, numa consulta Metrics Insights por alarme (leituras e envios)"
  }
  # Decisão 1925: a consulta soma todas as operações da métrica (sem lista a manter), só com as tags que a métrica tem
  assert {
    condition = (one(aws_cloudwatch_metric_alarm.creditor_read_rate_limited.metric_query).expression == "SELECT SUM(\"creditor_portal.reads.rejected.count\") FROM SCHEMA(\"GestorCobranca\", \"application\", \"env\", \"operation\", \"reason\") WHERE \"application\" = 'gestor-cobranca' AND \"env\" = 'homologacao' AND \"reason\" = 'rate_limited'"
    && one(aws_cloudwatch_metric_alarm.creditor_upload_rate_limited.metric_query).expression == "SELECT SUM(\"creditor_portal.document_uploads.rejected.count\") FROM SCHEMA(\"GestorCobranca\", \"application\", \"env\", \"operation\") WHERE \"application\" = 'gestor-cobranca' AND \"env\" = 'homologacao'")
    error_message = "recusas por limite do credor: todas as operações da métrica, leituras só com reason=rate_limited (busy fica de fora)"
  }
  # Decisão 1923: um alarme de metric math do CloudWatch aceita no máximo 10 métricas; o plano não confere, o apply falha
  assert {
    condition = alltrue([for a in [aws_cloudwatch_metric_alarm.creditor_home_sources_unavailable, aws_cloudwatch_metric_alarm.creditor_title_sources_unavailable, aws_cloudwatch_metric_alarm.creditor_daily_limit, aws_cloudwatch_metric_alarm.creditor_debtor_name_reads, aws_cloudwatch_metric_alarm.creditor_immediate_suspensions] :
    length([for q in a.metric_query : q if length(q.metric) > 0]) <= 10])
    error_message = "no máximo 10 métricas por alarme de metric math do portal do credor"
  }
  assert {
    condition = (aws_cloudwatch_metric_alarm.creditor_daily_limit.threshold == 5
      && aws_cloudwatch_metric_alarm.creditor_daily_limit.comparison_operator == "GreaterThanOrEqualToThreshold"
      && alltrue([for q in aws_cloudwatch_metric_alarm.creditor_daily_limit.metric_query : one(q.metric).period == 3600 if length(q.metric) > 0])
      && length([for q in aws_cloudwatch_metric_alarm.creditor_daily_limit.metric_query : q if length(q.metric) > 0]) == 7
      && toset([for q in aws_cloudwatch_metric_alarm.creditor_daily_limit.metric_query : one(q.metric).dimensions["limit"] if length(q.metric) > 0]) == toset(["dispute_messages", "dispute_documents", "conversation_documents", "creditor_messages", "creditor_bytes", "title_suspensions", "case_suspensions"])
    && length([for q in aws_cloudwatch_metric_alarm.creditor_daily_limit.metric_query : q if q.return_data == true]) == 1)
    error_message = "tetos diários do credor: 5 ou mais recusas em 1 hora, somados os tetos das mensagens e das suspensões na hora (Portal 3)"
  }
  # Portal 3: suspensões na hora (título + caso) em 1 hora, limiar da variável; só application/env/target
  assert {
    condition = (aws_cloudwatch_metric_alarm.creditor_immediate_suspensions.threshold == 10
      && aws_cloudwatch_metric_alarm.creditor_immediate_suspensions.comparison_operator == "GreaterThanOrEqualToThreshold"
      && aws_cloudwatch_metric_alarm.creditor_immediate_suspensions.treat_missing_data == "notBreaching"
      && toset([for q in aws_cloudwatch_metric_alarm.creditor_immediate_suspensions.metric_query : one(q.metric).dimensions["target"] if length(q.metric) > 0]) == toset(["title", "case"])
      && alltrue([for q in aws_cloudwatch_metric_alarm.creditor_immediate_suspensions.metric_query : one(q.metric).period == 3600 && one(q.metric).metric_name == "creditor_requests.immediate_actions.count" && toset(keys(one(q.metric).dimensions)) == toset(["application", "env", "target"]) if length(q.metric) > 0])
    && length([for q in aws_cloudwatch_metric_alarm.creditor_immediate_suspensions.metric_query : q if q.return_data == true]) == 1)
    error_message = "suspensões na hora pelo portal: título e caso somados em 1 hora, só dimensões técnicas"
  }
  assert {
    condition = (aws_cloudwatch_metric_alarm.creditor_home_sources_unavailable.evaluation_periods == 3
      && aws_cloudwatch_metric_alarm.creditor_home_sources_unavailable.datapoints_to_alarm == 3
      && aws_cloudwatch_metric_alarm.creditor_home_sources_unavailable.treat_missing_data == "notBreaching"
    && strcontains(one([for q in aws_cloudwatch_metric_alarm.creditor_home_sources_unavailable.metric_query : q.expression if q.return_data == true]), "opens >= 3"))
    error_message = "fontes do Início: 3 de 3 períodos, mínimo de 3 aberturas, sem dado não é alarme"
  }
  assert {
    condition = (aws_cloudwatch_metric_alarm.creditor_title_sources_unavailable.evaluation_periods == 3
      && aws_cloudwatch_metric_alarm.creditor_title_sources_unavailable.datapoints_to_alarm == 3
      && strcontains(one([for q in aws_cloudwatch_metric_alarm.creditor_title_sources_unavailable.metric_query : q.expression if q.return_data == true]), "title_unavailable > 0.5 * title_opens")
      && toset([for q in aws_cloudwatch_metric_alarm.creditor_title_sources_unavailable.metric_query : one(q.metric).metric_name if length(q.metric) > 0]) == toset(["creditor_portal.title_sources.unavailable.count", "creditor_portal.title_reads.count"])
    && toset([for q in aws_cloudwatch_metric_alarm.creditor_title_sources_unavailable.metric_query : one(q.metric).dimensions["operation"] if length(q.metric) > 0 && one(q.metric).metric_name == "creditor_portal.title_reads.count"]) == toset(["title_search", "title_detail"]))
    error_message = "fontes da consulta de títulos: métrica própria (não a do Início), acima de metade das buscas e fichas, 3 de 3 períodos"
  }
  # RS-93: as métricas da aplicação usadas pelos alarmes só têm application, env e a dimensão técnica (fonte, cache,
  # operação, motivo)
  assert {
    condition = alltrue(flatten([for alarm in [aws_cloudwatch_metric_alarm.creditor_home_sources_unavailable, aws_cloudwatch_metric_alarm.creditor_title_sources_unavailable, aws_cloudwatch_metric_alarm.creditor_daily_limit] : [
      for q in alarm.metric_query : [for m in q.metric : alltrue([for k in keys(m.dimensions) : contains(["application", "env", "source", "cache", "operation", "reason", "limit"], k)])]
    ]]))
    error_message = "nenhuma dimensão de assessoria, credor, pessoa, e-mail ou IP nas métricas dos alarmes do credor"
  }
  assert {
    condition     = alltrue([for a in concat(values(aws_cloudwatch_metric_alarm.creditor_auth_failures), [aws_cloudwatch_metric_alarm.creditor_scope_denied, aws_cloudwatch_metric_alarm.creditor_read_rate_limited, aws_cloudwatch_metric_alarm.creditor_upload_rate_limited, aws_cloudwatch_metric_alarm.creditor_home_sources_unavailable, aws_cloudwatch_metric_alarm.creditor_title_sources_unavailable, aws_cloudwatch_metric_alarm.creditor_daily_limit]) : length(a.alarm_actions) == 0])
    error_message = "sem SNS aprovado, os alarmes ficam só no console, como os demais"
  }
}

# Consulta de títulos (Portal 2, decisão 1913): cota do "Mostrar nome" esgotada e nomes acima do padrão.
run "alarmes_da_consulta_de_titulos" {
  command = plan

  assert {
    condition = (aws_cloudwatch_metric_alarm.creditor_debtor_name_quota.metric_name == "creditor_portal.quota.refused.count"
      && aws_cloudwatch_metric_alarm.creditor_debtor_name_quota.threshold == 1
      && aws_cloudwatch_metric_alarm.creditor_debtor_name_quota.period == 3600
      && aws_cloudwatch_metric_alarm.creditor_debtor_name_quota.comparison_operator == "GreaterThanOrEqualToThreshold"
    && aws_cloudwatch_metric_alarm.creditor_debtor_name_quota.dimensions["quota"] == "debtor_name")
    error_message = "cota do nome do devedor: 1 ou mais recusas em 1 hora"
  }
  assert {
    condition = (aws_cloudwatch_metric_alarm.creditor_debtor_name_reads.comparison_operator == "GreaterThanUpperThreshold"
      && aws_cloudwatch_metric_alarm.creditor_debtor_name_reads.threshold_metric_id == "band"
      && strcontains(one([for q in aws_cloudwatch_metric_alarm.creditor_debtor_name_reads.metric_query : q.expression if q.id == "band"]), "ANOMALY_DETECTION_BAND(names")
    && one([for q in aws_cloudwatch_metric_alarm.creditor_debtor_name_reads.metric_query : one(q.metric).dimensions["operation"] if q.id == "names"]) == "debtor_name")
    error_message = "nomes de devedor mostrados: banda de anomalia sobre creditor_portal.title_reads{operation=debtor_name}"
  }
  # RS-93: só application, env e a dimensão técnica
  assert {
    condition = (toset(keys(aws_cloudwatch_metric_alarm.creditor_debtor_name_quota.dimensions)) == toset(["application", "env", "quota"])
    && toset(keys(one([for q in aws_cloudwatch_metric_alarm.creditor_debtor_name_reads.metric_query : one(q.metric).dimensions if q.id == "names"]))) == toset(["application", "env", "operation"]))
    error_message = "nenhuma dimensão de assessoria, credor, pessoa, e-mail ou IP nas métricas da consulta de títulos"
  }
  assert {
    condition = (length(aws_cloudwatch_metric_alarm.creditor_debtor_name_quota.alarm_actions) == 0
    && length(aws_cloudwatch_metric_alarm.creditor_debtor_name_reads.alarm_actions) == 0)
    error_message = "sem SNS aprovado, os alarmes ficam só no console, como os demais"
  }
  assert {
    condition = (length([for a in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : w.properties.alarms if w.type == "alarm"]) : a if a == "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-name-quota"]) == 1
    && length([for a in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : w.properties.alarms if w.type == "alarm"]) : a if a == "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-name-reads"]) == 1)
    error_message = "os dois alarmes da consulta de títulos no widget de alarmes do painel"
  }
}

# Painel operacional: os alarmes do portal do credor no widget "Alarmes" e um gráfico com as mesmas consultas
# (expressões visíveis, métricas de base ocultas com o id que a expressão usa) e as métricas dos filtros do log.
run "painel_do_portal_do_credor" {
  command = plan

  assert {
    condition = (length([for a in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : w.properties.alarms if w.type == "alarm"]) : a if a == "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-home"]) == 1
      && alltrue([for arn in ["creditor-read-rate", "creditor-upload-rate", "creditor-title-sources"] : length([for a in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : w.properties.alarms if w.type == "alarm"]) : a if a == "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:${arn}"]) == 1])
      && length([for a in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : w.properties.alarms if w.type == "alarm"]) : a if a == "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-auth"]) == 3
      && length([for a in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : w.properties.alarms if w.type == "alarm"]) : a if a == "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-daily-limit"]) == 1
    && length([for a in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : w.properties.alarms if w.type == "alarm"]) : a if a == "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:creditor-scope"]) == 1)
    error_message = "os alarmes do portal do credor no widget de alarmes do painel"
  }
  assert {
    condition     = toset([for m in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : w.properties.metrics if w.type == "metric" && w.properties.title == "Portal do credor (alarmes)"]) : m[0].id if length(m) == 1]) == toset(["breach", "unavailable", "opens", "title_breach", "title_unavailable", "title_opens", "read_rejected", "upload_rejected", "daily_limited", "immediate"])
    error_message = "as expressões dos alarmes aparecem no gráfico"
  }
  assert {
    condition     = alltrue([for id in ["read_rejected", "upload_rejected"] : startswith(one([for m in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : w.properties.metrics if w.type == "metric" && w.properties.title == "Portal do credor (alarmes)"]) : m[0].expression if length(m) == 1 && m[0].id == id]), "SELECT SUM(")])
    error_message = "o gráfico mostra a mesma consulta Metrics Insights dos alarmes de recusa por limite"
  }
  assert {
    condition = toset([for m in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : w.properties.metrics if w.type == "metric" && w.properties.title == "Portal do credor (alarmes)"]) : m[length(m) - 1].id if length(m) > 1 && try(m[length(m) - 1].visible, true) == false]) == toset(concat(
      [for s in ["indicators", "transfer", "disputes", "statements", "payments"] : "src_${s}"],
      [for c in ["hit", "miss", "none"] : "open_${c}"],
      [for s in ["agreements", "cases", "payments", "movements", "disputes"] : "tsrc_${s}"],
      [for o in ["title_search", "title_detail"] : "topen_${o}"],
      [for l in ["dispute_messages", "dispute_documents", "conversation_documents", "creditor_messages", "creditor_bytes", "title_suspensions", "case_suspensions"] : "dl_${l}"],
      [for t in ["title", "case"] : "imm_${t}"],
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
    toset(["application", "env", "source", "cache", "operation", "reason", "limit", "eventType", "target"]))) == 0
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

# Ficha "Devedor" (ADR 0020): lentidão (fração lenta > 5% ≈ p95 > 3 s), fontes indisponíveis (> 5 em 5 min), cotas e
# raspagem (banda de anomalia), só com dimensões técnicas e no widget de alarmes do painel.
run "alarmes_da_ficha_do_devedor" {
  command = plan

  assert {
    condition = (aws_cloudwatch_metric_alarm.creditor_debtor_timeline_slow.evaluation_periods == 3
      && aws_cloudwatch_metric_alarm.creditor_debtor_timeline_slow.datapoints_to_alarm == 3
      && one([for q in aws_cloudwatch_metric_alarm.creditor_debtor_timeline_slow.metric_query : q.expression if q.return_data == true]) == "IF(dtl_pages >= 20 AND dtl_slow > 0.05 * dtl_pages, 1, 0)"
    && toset([for q in aws_cloudwatch_metric_alarm.creditor_debtor_timeline_slow.metric_query : one(q.metric).metric_name if length(q.metric) > 0]) == toset(["creditor_portal.debtor_timeline.duration.count", "creditor_portal.debtor_timeline.slow.count"]))
    error_message = "linha do tempo lenta: mais de 5% das páginas acima de 3 s (mínimo 20), 3 de 3 períodos de 5 minutos"
  }
  assert {
    condition = (aws_cloudwatch_metric_alarm.creditor_debtor_sources_unavailable.threshold == 5
      && aws_cloudwatch_metric_alarm.creditor_debtor_sources_unavailable.comparison_operator == "GreaterThanThreshold"
      && alltrue([for q in aws_cloudwatch_metric_alarm.creditor_debtor_sources_unavailable.metric_query : one(q.metric).period == 300 && startswith(one(q.metric).dimensions["source"], "debtor_") if length(q.metric) > 0])
    && length([for q in aws_cloudwatch_metric_alarm.creditor_debtor_sources_unavailable.metric_query : q if length(q.metric) > 0]) == 9)
    error_message = "fontes da ficha do devedor: mais de 5 falhas em 5 minutos, só as fontes debtor_*"
  }
  assert {
    condition = (aws_cloudwatch_metric_alarm.creditor_debtor_analysis_quota.threshold == 1
      && aws_cloudwatch_metric_alarm.creditor_debtor_analysis_quota.comparison_operator == "GreaterThanOrEqualToThreshold"
    && toset([for q in aws_cloudwatch_metric_alarm.creditor_debtor_analysis_quota.metric_query : one(q.metric).dimensions["quota"] if length(q.metric) > 0]) == toset(["debtor_analysis", "debtor_analysis_creditor"]))
    error_message = "cotas da ficha do devedor (pessoa e credor): 1 ou mais recusas em 1 hora"
  }
  assert {
    condition = (aws_cloudwatch_metric_alarm.creditor_debtor_analysis_reads.threshold_metric_id == "dband"
    && one([for q in aws_cloudwatch_metric_alarm.creditor_debtor_analysis_reads.metric_query : one(q.metric).dimensions["operation"] if q.id == "dopens"]) == "debtor_analysis")
    error_message = "fichas do devedor abertas: banda de anomalia sobre creditor_portal.title_reads{operation=debtor_analysis}"
  }
  assert {
    condition = alltrue([for a in [aws_cloudwatch_metric_alarm.creditor_debtor_timeline_slow, aws_cloudwatch_metric_alarm.creditor_debtor_sources_unavailable, aws_cloudwatch_metric_alarm.creditor_debtor_analysis_quota, aws_cloudwatch_metric_alarm.creditor_debtor_analysis_reads] :
      length([for q in a.metric_query : q if length(q.metric) > 0]) <= 10
      && length(a.alarm_actions) == 0
    && alltrue([for q in a.metric_query : alltrue([for m in q.metric : alltrue([for k in keys(m.dimensions) : contains(["application", "env", "source", "operation", "quota"], k)])])])])
    error_message = "no máximo 10 métricas por alarme, sem SNS e só dimensões técnicas (RS-93)"
  }
  assert {
    condition = alltrue([for arn in ["creditor-debtor-slow", "creditor-debtor-sources", "creditor-debtor-quota", "creditor-debtor-reads"] :
    length([for a in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets : w.properties.alarms if w.type == "alarm"]) : a if a == "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:${arn}"]) == 1])
    error_message = "os quatro alarmes da ficha do devedor no widget de alarmes do painel"
  }
}
