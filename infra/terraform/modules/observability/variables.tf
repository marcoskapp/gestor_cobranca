variable "name_prefix" {
  description = "Prefixo dos nomes dos recursos."
  type        = string
}

variable "environment" {
  description = "Nome do ambiente (dimensão env das métricas e nome dos grupos de log)."
  type        = string
}

variable "region" {
  description = "Região AWS (painel)."
  type        = string
}

variable "account_id" {
  description = "ID da conta AWS."
  type        = string
}

variable "application_name" {
  description = "Valor da dimensão application das métricas (spring.application.name)."
  type        = string
  default     = "gestor-cobranca"
}

variable "metrics_namespace" {
  description = "Namespace das métricas da aplicação."
  type        = string
  default     = "GestorCobranca"
}

variable "host_metrics_namespace" {
  description = "Namespace das métricas do CloudWatch Agent."
  type        = string
  default     = "GestorCobranca/Host"
}

# --- Retenções ---------------------------------------------------------------------------

variable "technical_retention_days" {
  description = "Retenção do log técnico (dias)."
  type        = number
  default     = 30
}

variable "business_retention_days" {
  description = "Retenção do log de negócio (13 meses ≈ 400 dias)."
  type        = number
  default     = 400
}

variable "access_retention_days" {
  description = "Retenção do log de acesso no CloudWatch (13 meses); o arquivo de 5 anos fica no S3."
  type        = number
  default     = 400
}

variable "logs_kms_key_arn" {
  description = "Chave KMS gerenciada pelo cliente para os grupos de log (REQUER APROVAÇÃO). null usa a criptografia padrão."
  type        = string
  default     = null
}

variable "retain_log_groups_on_destroy" {
  description = "Mantém os grupos de log na conta quando removidos do Terraform (evidência de rastreabilidade)."
  type        = bool
  default     = true
}

# --- Recursos monitorados ----------------------------------------------------------------

variable "alb_arn_suffix" {
  description = "Sufixo do ARN do ALB."
  type        = string
}

variable "target_group_arn_suffix" {
  description = "Sufixo do ARN do target group."
  type        = string
}

variable "autoscaling_group_name" {
  description = "Nome do ASG."
  type        = string
}

variable "db_instance_identifier" {
  description = "Identificador da instância RDS."
  type        = string
}

variable "db_allocated_storage_gib" {
  description = "Armazenamento alocado do RDS (limiar de 20% livre)."
  type        = number
}

variable "db_max_connections" {
  description = "max_connections do RDS (limiar de 80%)."
  type        = number
}

# --- Limiares ------------------------------------------------------------------------------

variable "alb_5xx_rate_threshold_percent" {
  description = "Percentual de respostas 5xx que dispara o alarme."
  type        = number
  default     = 1
}

variable "alb_5xx_min_requests" {
  description = "Mínimo de requisições em 5 min para avaliar a taxa de 5xx (evita alarme com tráfego irrisório)."
  type        = number
  default     = 50
}

variable "latency_p95_threshold_seconds" {
  description = "Latência p95 que dispara o alarme (segundos)."
  type        = number
  default     = 1.5
}

variable "login_failure_anomaly_band" {
  description = "Largura da banda de detecção de anomalia (desvios-padrão) para logins negados."
  type        = number
  default     = 3
}

variable "creditor_debtor_name_anomaly_band" {
  description = "Largura da banda de detecção de anomalia (desvios-padrão) para os nomes de devedor mostrados no portal do credor (Portal 2)."
  type        = number
  default     = 3
}

variable "creditor_debtor_analysis_anomaly_band" {
  description = "Largura da banda de detecção de anomalia (desvios-padrão) para as fichas do devedor abertas no portal do credor (ADR 0020)."
  type        = number
  default     = 3
}

variable "creditor_immediate_suspensions_threshold" {
  description = "Suspensões na hora pelo portal do credor (título e caso somados) em 1 hora que disparam o alarme (Portal 3)."
  type        = number
  default     = 10
}

variable "inbox_sla_breaches_threshold" {
  description = "Conversas que estouraram a meta de primeira resposta em 15 min que disparam o alarme (todas as assessorias e canais)."
  type        = number
  default     = 10
}

# --- Notificação ---------------------------------------------------------------------------

variable "enable_sns_notifications" {
  description = "REQUER APROVAÇÃO (SNS). Cria tópico SNS e o associa a todos os alarmes."
  type        = bool
  default     = false
}

variable "sns_kms_key_id" {
  description = "Chave KMS do tópico SNS (alias/aws/sns ou chave do cliente)."
  type        = string
  default     = "alias/aws/sns"
}

variable "alarm_email_endpoints" {
  description = "E-mails assinantes do tópico de alarmes (cada assinatura precisa ser confirmada)."
  type        = list(string)
  default     = []
}

variable "extra_alarm_action_arns" {
  description = "Ações adicionais dos alarmes (ARNs existentes)."
  type        = list(string)
  default     = []
}

variable "messaging_provider_rejected_threshold" {
  description = "Mensagens recusadas pelo provedor (WhatsApp, e-mail) em 15 min que disparam o alarme (todas as assessorias, canais e provedores; decisão 1716). Para mudar num ambiente, exponha a variável em envs/<ambiente>."
  type        = number
  default     = 50

  validation {
    condition     = var.messaging_provider_rejected_threshold >= 1
    error_message = "O limiar precisa ser 1 ou mais (o alarme usa >=; 0 dispararia com contagem zero)."
  }
}

variable "messaging_provider_transient_threshold" {
  description = "Falhas transitórias de envio ao provedor de mensagens por período de 15 min, em 2 períodos seguidos, que disparam o alarme (cada nova tentativa conta; decisão 1716). Para mudar num ambiente, exponha a variável em envs/<ambiente>."
  type        = number
  default     = 20

  validation {
    condition     = var.messaging_provider_transient_threshold >= 1
    error_message = "O limiar precisa ser 1 ou mais (o alarme usa >=; 0 dispararia com contagem zero)."
  }
}

variable "payment_provider_failed_threshold" {
  description = "Cobranças Pix encerradas como FAILED no registro em 15 min que disparam o alarme (decisão 1716). Para mudar num ambiente, exponha a variável em envs/<ambiente>."
  type        = number
  default     = 3

  validation {
    condition     = var.payment_provider_failed_threshold >= 1
    error_message = "O limiar precisa ser 1 ou mais (o alarme usa >=; 0 dispararia com contagem zero)."
  }
}

variable "debtor_portal_codes_sent_threshold" {
  description = "Códigos de acesso ao portal do devedor enviados em 15 min (todas as assessorias e canais) que disparam o alarme debtor-codes-sent (SEG-20261204-35, decisão 1810). Valor inicial provisório: recalibrar na homologação e no começo da produção pelo tráfego real e expor em envs/<ambiente>."
  type        = number
  default     = 100

  validation {
    condition     = var.debtor_portal_codes_sent_threshold >= 1
    error_message = "O limiar precisa ser 1 ou mais (o alarme usa >=; 0 dispararia com contagem zero)."
  }
}

variable "company_registry_max_age_days" {
  description = "Idade máxima (dias desde o mês de referência) da base aberta do CNPJ antes do alarme (companyregistry.md §9)."
  type        = number
  default     = 50

  validation {
    condition     = var.company_registry_max_age_days >= 35 && var.company_registry_max_age_days <= 90
    error_message = "Use de 35 a 90 dias: a Receita publica uma vez por mês."
  }
}
