# Alarmes do módulo observability com provider simulado (sem credenciais AWS).
#   scripts/infra/terraform-check.sh modules/observability

mock_provider "aws" {
  override_during = plan
  mock_data "aws_iam_policy_document" { defaults = { json = "{\"Version\":\"2012-10-17\",\"Statement\":[]}" } }
  mock_resource "aws_sns_topic" { defaults = { arn = "arn:aws:sns:sa-east-1:123456789012:gestor-cobranca-homologacao-alarms" } }
  mock_resource "aws_cloudwatch_log_group" { defaults = { arn = "arn:aws:logs:sa-east-1:123456789012:log-group:x" } }
  # ARN comum aos demais alarmes (sem ele o painel fica desconhecido no plano); os conferidos têm ARN próprio abaixo.
  mock_resource "aws_cloudwatch_metric_alarm" { defaults = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:outro" } }
}

override_resource {
  target          = aws_cloudwatch_metric_alarm.telephony_bridge_interrupted
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:telephony-bridge-interrupted" }
}

override_resource {
  target          = aws_cloudwatch_metric_alarm.inbox_sla_breaches
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:inbox-sla-breaches" }
}

override_resource {
  target          = aws_cloudwatch_metric_alarm.inbox_realtime_listener
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:inbox-realtime-listener" }
}

override_resource {
  target          = aws_cloudwatch_metric_alarm.jobs_dead
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:jobs-dead" }
}

override_resource {
  target          = aws_cloudwatch_metric_alarm.ingestion_subject_recheck_dead
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:ingestion-subject-recheck-dead" }
}

override_resource {
  target          = aws_cloudwatch_metric_alarm.ingestion_subject_recheck_rearm_error
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:ingestion-subject-recheck-rearm-error" }
}

override_resource {
  target          = aws_cloudwatch_metric_alarm.rds_freeable_memory
  override_during = plan
  values          = { arn = "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:rds-freeable-memory" }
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

# Decisão 906: qualquer conexão ao operador interrompida (outcome=interrupted) em 5 min dispara.
run "alarme_da_conexao_interrompida" {
  command = plan

  assert {
    condition     = aws_cloudwatch_metric_alarm.telephony_bridge_interrupted.alarm_name == "gestor-cobranca-homologacao-telephony-bridge-interrupted"
    error_message = "nome no padrão gestor-cobranca-<env>-<alarme>"
  }
  assert {
    condition = (aws_cloudwatch_metric_alarm.telephony_bridge_interrupted.comparison_operator == "GreaterThanThreshold"
      && aws_cloudwatch_metric_alarm.telephony_bridge_interrupted.threshold == 0
      && aws_cloudwatch_metric_alarm.telephony_bridge_interrupted.evaluation_periods == 1
    && aws_cloudwatch_metric_alarm.telephony_bridge_interrupted.treat_missing_data == "notBreaching")
    error_message = "uma única ocorrência num período dispara; sem dado (nenhuma interrupção) não é alarme"
  }
  assert {
    condition     = one([for q in aws_cloudwatch_metric_alarm.telephony_bridge_interrupted.metric_query : q.period if q.return_data]) == 300
    error_message = "janela de 5 minutos"
  }
  # Micrometer → CloudWatch: contador com sufixo .count e as tags comuns (application, env) mais as do contador.
  assert {
    condition = alltrue([for fragment in [
      "SUM(\"telephony.provider.commands.count\")",
      "SCHEMA(\"GestorCobranca\", \"application\", \"env\", \"provider\", \"operation\", \"outcome\")",
      "\"application\" = 'gestor-cobranca'",
      "\"env\" = 'homologacao'",
      "\"operation\" = 'bridge'",
      "\"outcome\" = 'interrupted'",
    ] : strcontains(one(aws_cloudwatch_metric_alarm.telephony_bridge_interrupted.metric_query).expression, fragment)])
    error_message = "a consulta soma telephony.provider.commands{operation=bridge,outcome=interrupted} de todos os provedores, só neste ambiente"
  }
  assert {
    condition     = length(aws_cloudwatch_metric_alarm.telephony_bridge_interrupted.alarm_actions) == 0
    error_message = "sem SNS aprovado, o alarme fica só no console e no painel, como os demais"
  }
  assert {
    condition = (aws_cloudwatch_query_definition.telephony_bridge_interrupted.name == "gestor-cobranca-homologacao/tecnico/conexoes-interrompidas"
    && aws_cloudwatch_query_definition.telephony_bridge_interrupted.log_group_names == tolist(["/gestor-cobranca/homologacao/technical"]))
    error_message = "consulta salva do runbook sobre o log técnico"
  }
  # O mock não gera o ARN dos alarmes no plano: os seis conferidos recebem ARNs distintos pelos override_resource
  # do início do arquivo, e cada um precisa aparecer no widget de alarmes do painel.
  assert {
    condition = alltrue([for arn in [
      aws_cloudwatch_metric_alarm.telephony_bridge_interrupted.arn,
      aws_cloudwatch_metric_alarm.inbox_sla_breaches.arn,
      aws_cloudwatch_metric_alarm.inbox_realtime_listener.arn,
      aws_cloudwatch_metric_alarm.jobs_dead.arn,
      aws_cloudwatch_metric_alarm.ingestion_subject_recheck_dead.arn,
      aws_cloudwatch_metric_alarm.ingestion_subject_recheck_rearm_error.arn,
    ] : strcontains(aws_cloudwatch_dashboard.operational.dashboard_body, arn)])
    error_message = "os alarmes da aplicação e da telefonia aparecem no painel operacional"
  }
}

# SEG-20261202-04: a reconferência adiada do titular anonimizado que esgotou as tentativas dispara na hora, mesmo com
# outros jobs mortos antigos mantendo o jobs-dead em alarme.
run "alarme_da_reconferencia_adiada_morta" {
  command = plan

  assert {
    condition     = aws_cloudwatch_metric_alarm.ingestion_subject_recheck_dead.alarm_name == "gestor-cobranca-homologacao-ingestion-subject-recheck-dead"
    error_message = "nome no padrão gestor-cobranca-<env>-<alarme>"
  }
  assert {
    condition = (aws_cloudwatch_metric_alarm.ingestion_subject_recheck_dead.comparison_operator == "GreaterThanThreshold"
      && aws_cloudwatch_metric_alarm.ingestion_subject_recheck_dead.threshold == 0
      && aws_cloudwatch_metric_alarm.ingestion_subject_recheck_dead.evaluation_periods == 1
    && aws_cloudwatch_metric_alarm.ingestion_subject_recheck_dead.treat_missing_data == "notBreaching")
    error_message = "um único job morto num período dispara; sem dado (nenhum job morto) não é alarme"
  }
  assert {
    condition     = one([for q in aws_cloudwatch_metric_alarm.ingestion_subject_recheck_dead.metric_query : q.period if q.return_data]) == 300
    error_message = "janela de 5 minutos"
  }
  assert {
    condition = alltrue([for fragment in [
      "SUM(\"jobs.executed.count\")",
      "SCHEMA(\"GestorCobranca\", \"application\", \"env\", \"type\", \"outcome\")",
      "\"application\" = 'gestor-cobranca'",
      "\"env\" = 'homologacao'",
      "\"type\" = 'ingestion.subject-recheck'",
      "\"outcome\" = 'dead'",
    ] : strcontains(one(aws_cloudwatch_metric_alarm.ingestion_subject_recheck_dead.metric_query).expression, fragment)])
    error_message = "a consulta soma jobs.executed{type=ingestion.subject-recheck,outcome=dead}, só neste ambiente"
  }
  assert {
    condition     = strcontains(aws_cloudwatch_metric_alarm.ingestion_subject_recheck_dead.alarm_description, "logs-e-metricas.md 6.5")
    error_message = "a descrição aponta o runbook"
  }
}

# SEG-20261202-18 (decisão 1790): a falha da varredura de rearme não gera job morto, então tem alarme próprio.
run "alarme_do_rearme_da_reconferencia" {
  command = plan

  assert {
    condition     = aws_cloudwatch_metric_alarm.ingestion_subject_recheck_rearm_error.alarm_name == "gestor-cobranca-homologacao-ingestion-subject-recheck-rearm-error"
    error_message = "nome no padrão gestor-cobranca-<env>-<alarme>"
  }
  assert {
    condition = (aws_cloudwatch_metric_alarm.ingestion_subject_recheck_rearm_error.comparison_operator == "GreaterThanThreshold"
      && aws_cloudwatch_metric_alarm.ingestion_subject_recheck_rearm_error.threshold == 0
      && aws_cloudwatch_metric_alarm.ingestion_subject_recheck_rearm_error.evaluation_periods == 1
    && aws_cloudwatch_metric_alarm.ingestion_subject_recheck_rearm_error.treat_missing_data == "notBreaching")
    error_message = "uma falha da varredura dispara; sem dado (nenhuma falha) não é alarme"
  }
  assert {
    condition     = one([for q in aws_cloudwatch_metric_alarm.ingestion_subject_recheck_rearm_error.metric_query : q.period if q.return_data]) == 300
    error_message = "janela de 5 minutos"
  }
  assert {
    condition = alltrue([for fragment in [
      "SUM(\"ingestion.subject.recheck.rearmed.count\")",
      "SCHEMA(\"GestorCobranca\", \"application\", \"env\", \"outcome\")",
      "\"application\" = 'gestor-cobranca'",
      "\"env\" = 'homologacao'",
      "\"outcome\" = 'error'",
    ] : strcontains(one(aws_cloudwatch_metric_alarm.ingestion_subject_recheck_rearm_error.metric_query).expression, fragment)])
    error_message = "a consulta soma ingestion.subject.recheck.rearmed{outcome=error}, só neste ambiente, com o SCHEMA exato das tags"
  }
  assert {
    condition     = strcontains(aws_cloudwatch_metric_alarm.ingestion_subject_recheck_rearm_error.alarm_description, "logs-e-metricas.md 6.5")
    error_message = "a descrição aponta o runbook"
  }
}

run "alarmes_notificam_pelo_canal_existente" {
  command = plan
  variables {
    enable_sns_notifications = true
    alarm_email_endpoints    = ["operacao@gestorcobranca.example"]
  }

  assert {
    condition = (aws_cloudwatch_metric_alarm.telephony_bridge_interrupted.alarm_actions == toset([aws_sns_topic.alarms[0].arn])
    && aws_cloudwatch_metric_alarm.telephony_bridge_interrupted.ok_actions == toset([aws_sns_topic.alarms[0].arn]))
    error_message = "o alarme da conexão interrompida usa o mesmo tópico SNS dos demais alarmes"
  }
  assert {
    condition     = aws_cloudwatch_metric_alarm.jobs_dead.alarm_actions == aws_cloudwatch_metric_alarm.telephony_bridge_interrupted.alarm_actions
    error_message = "mesmas ações do alarme jobs-dead (compensação da conexão que falhou)"
  }
  assert {
    condition = (aws_cloudwatch_metric_alarm.ingestion_subject_recheck_dead.alarm_actions == toset([aws_sns_topic.alarms[0].arn])
    && aws_cloudwatch_metric_alarm.ingestion_subject_recheck_dead.ok_actions == toset([aws_sns_topic.alarms[0].arn]))
    error_message = "o alarme da reconferência adiada usa o mesmo tópico SNS dos demais alarmes"
  }
  assert {
    condition = (aws_cloudwatch_metric_alarm.ingestion_subject_recheck_rearm_error.alarm_actions == toset([aws_sns_topic.alarms[0].arn])
    && aws_cloudwatch_metric_alarm.ingestion_subject_recheck_rearm_error.ok_actions == toset([aws_sns_topic.alarms[0].arn]))
    error_message = "o alarme do rearme usa o mesmo tópico SNS dos demais alarmes"
  }
}

# Logs: retenções distintas e preservação dos grupos de evidência num destroy.
run "grupos_de_log" {
  command = plan

  assert {
    condition = (aws_cloudwatch_log_group.app["technical"].retention_in_days < aws_cloudwatch_log_group.app["access"].retention_in_days
    && aws_cloudwatch_log_group.app["business"].retention_in_days == aws_cloudwatch_log_group.app["access"].retention_in_days)
    error_message = "técnico com retenção curta; negócio e acesso mais longos"
  }
  assert {
    condition     = alltrue([for g in aws_cloudwatch_log_group.app : g.skip_destroy])
    error_message = "logs de negócio e de acesso são evidência: um destroy não apaga os grupos"
  }
}

# Memória livre do RDS no painel: o alarme no widget "Alarmes" e o limiar dele como linha no gráfico do RDS.
run "memoria_livre_do_rds_no_painel" {
  command = plan

  assert {
    condition     = strcontains(aws_cloudwatch_dashboard.operational.dashboard_body, "arn:aws:cloudwatch:sa-east-1:123456789012:alarm:rds-freeable-memory")
    error_message = "o alarme de memória livre do RDS aparece no widget de alarmes do painel"
  }
  assert {
    condition = one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets :
      w.properties.annotations.horizontal[0].value if w.type == "metric" && w.properties.title == "RDS: armazenamento e memoria livres"
    ]) == aws_cloudwatch_metric_alarm.rds_freeable_memory.threshold
    error_message = "o limiar do alarme aparece como linha no gráfico de memória livre do RDS"
  }
  assert {
    condition = contains([for m in one([for w in jsondecode(aws_cloudwatch_dashboard.operational.dashboard_body).widgets :
      w.properties.metrics if w.type == "metric" && w.properties.title == "RDS: armazenamento e memoria livres"]) :
    m[length(m) - 1].stat if m[1] == "FreeableMemory"], aws_cloudwatch_metric_alarm.rds_freeable_memory.statistic)
    error_message = "o gráfico traz a memória livre na mesma estatística que o alarme avalia, para comparar com a linha"
  }
}

# Toda consulta do Metrics Insights do módulo com as dimensões entre aspas no SCHEMA e no WHERE: palavras reservadas
# (method, key, type, operation, source, action…) sem aspas fazem o PutMetricAlarm recusar a consulta no apply, o que o
# plan com provider simulado não pega. Lista: docs.aws.amazon.com/AmazonCloudWatch/latest/monitoring/
# cloudwatch-metrics-insights-reserved-keywords.html
# No WHERE, depois de WHERE, AND ou OR (em qualquer caixa) vem sempre aspas ou parêntese, e depois de parêntese aberto,
# aspas (ou aspas simples, na lista do IN): pega a dimensão sem aspas com qualquer operador (=, !=, IN, LIKE), com ou
# sem espaço antes dele, também dentro de parênteses. NOT não é conferido (nenhuma consulta usa).
# Alarme novo com SELECT … FROM SCHEMA, em qualquer arquivo do módulo, entra na lista abaixo na mesma mudança.
run "consultas_metrics_insights_com_dimensoes_entre_aspas" {
  command = plan

  assert {
    condition = alltrue([for e in flatten([
      [for a in concat(
        values(aws_cloudwatch_metric_alarm.debtor_portal),
        values(aws_cloudwatch_metric_alarm.provider),
        values(aws_cloudwatch_metric_alarm.company_registry),
        [
          aws_cloudwatch_metric_alarm.inbox_sla_breaches,
          aws_cloudwatch_metric_alarm.telephony_bridge_interrupted,
          aws_cloudwatch_metric_alarm.ingestion_subject_recheck_dead,
          aws_cloudwatch_metric_alarm.ingestion_subject_recheck_rearm_error,
        ],
      ) : [for q in a.metric_query : q.expression if strcontains(coalesce(q.expression, ""), "SCHEMA(")]],
      ]) :
      length(regexall("SCHEMA\\(\"[^\"]+\"(, \"[A-Za-z_]+\")+\\)", e)) == 1
      && length(regexall("(?i)(?:\\b(?:WHERE|AND|OR)\\s+|\\(\\s*)[^\"('\\s]", e)) == 0
    ])
    error_message = "dimensão sem aspas numa consulta do Metrics Insights (SCHEMA ou WHERE)"
  }
  assert {
    condition = length(flatten([for a in concat(values(aws_cloudwatch_metric_alarm.debtor_portal), values(aws_cloudwatch_metric_alarm.provider), values(aws_cloudwatch_metric_alarm.company_registry)) :
    [for q in a.metric_query : q if strcontains(coalesce(q.expression, ""), "SCHEMA(")]])) == 17
    error_message = "a guarda percorre os 12 alarmes do portal do devedor, os 3 dos provedores e os 2 da base do CNPJ"
  }
}
