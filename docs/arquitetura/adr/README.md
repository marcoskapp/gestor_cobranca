# Registros de decisão de arquitetura (ADR)

Cada decisão estrutural fica registrada com contexto, decisão e consequências. Uma decisão só muda por um novo ADR que substitua o anterior.

| ADR | Decisão | Situação |
| --- | --- | --- |
| [0001](0001-monolito-modular.md) | Monólito modular com Spring Modulith | Aceita |
| [0002](0002-multi-tenancy-rls.md) | Multi-tenancy em schema compartilhado com Row Level Security | Aceita |
| [0003](0003-jpa-no-dominio.md) | Anotações JPA no modelo de domínio | Aceita |
| [0004](0004-eventos-e-fila-no-postgresql.md) | Eventos de integração e fila de jobs no PostgreSQL | Aceita |
| [0005](0005-autenticacao-propria-jwt.md) | Autenticação própria com JWT, refresh rotativo e MFA | Aceita |
| [0006](0006-spring-boot-4.md) | Spring Boot 4 / Java 21 | Aceita |
| [0007](0007-frontend-servido-pelo-backend.md) | Frontend Angular servido pelo backend | Aceita |
| [0008](0008-tempo-real-sse-listen-notify.md) | Tempo real da caixa de entrada: SSE por instância e LISTEN/NOTIFY do PostgreSQL | Aceita |
| [0009](0009-assistente-gera-pix-pelo-payment.md) | O assistente gera o Pix da conversa pela interface pública do payment (`assistant → payment`) | Aceita |
| [0010](0010-negotiation-declara-porta-implementada-pelo-payment.md) | O negotiation declara a porta de pagamentos em revisão e o payment a implementa (`negotiation :: spi`) | Aceita |
| [0011](0011-portal-do-credor-ator-creditor.md) | Portal do credor: ator `CREDITOR`, audiência e API próprias, API interna só para o usuário da assessoria e módulo `creditorportal` | Aceita |
| [0012](0012-anonimizacao-do-titular-por-modulo-dono.md) | Anonimização do titular pelo módulo dono de cada dado: consumidores de `DebtorAnonymized`, neutralização no lugar, exceções estreitas de imutabilidade e arquivos apagados na transação | Aceita |
| [0013](0013-settlement-le-referencia-do-titulo-pelo-debt.md) | O settlement lê a referência de exibição do título pelo debt (`debt :: references`), só para o arquivo de baixas e a ficha do demonstrativo do portal do credor | Aceita |
| [0014](0014-base-aberta-do-cnpj-em-tabela-global-de-referencia.md) | Base aberta do CNPJ em tabela global de referência, minimizada, no módulo `companyregistry` (qualificação do devedor PJ, F2) | Aceita |
| [0015](0015-forma-canonica-do-documento-cnpj-alfanumerico.md) | Forma canônica do documento (CPF e CNPJ alfanumérico, maiúsculas antes do DV e do HMAC) e detector único de documento em texto | Aceita |
| [0016](0016-modulo-creditorrequest-para-mensagens-do-credor.md) | Módulo `creditorrequest` para as mensagens do credor (fase C2), com o collection exposto só por `collection :: requests` | Aceita |
| [0017](0017-consulta-de-titulos-no-portal-do-credor.md) | Consulta de títulos no portal do credor: composição por portas `:: creditor` com minimização no dono e cotas diárias no banco | Aceita |
| [0018](0018-instrucoes-do-credor-e-acao-imediata-no-portal.md) | Instruções do credor no `creditorrequest` e ação imediata (suspensão) orquestrada pelo `creditorportal` com comandos `:: creditor` nos donos | Aceita |
| [0019](0019-operacao-da-plataforma-sobre-a-base-do-cnpj.md) | Operação da plataforma sobre a base do CNPJ: pedido em tabela própria aplicado pelo executor do job, guarda da plataforma e nova verificação do MFA | Aceita |
| [0020](0020-analise-por-devedor-no-portal-do-credor.md) | Análise por devedor no portal do credor: composição sobre portas `:: creditor` dos donos, linha do tempo montada na leitura e abertura ancorada no título | Aceita |
| [0021](0021-estado-guardado-da-qualificacao-pj.md) | Estado guardado da qualificação do devedor PJ como fonte única do resumo: só o calculador grava, recálculo na transação de cada gatilho e conferência diária | Aceita |
| [0022](0022-conversa-da-contestacao-na-anonimizacao-e-retencao.md) | Conversa da contestação mantida na anonimização do devedor (só os nomes de arquivo saem) e retenção por prazo `CREDITOR_REQUESTS` aplicada pelo `creditorrequest` | Aceita |
| [0023](0023-fila-restrita-pela-situacao-da-empresa.md) | Fila restrita pela situação da empresa: visibilidade pela permissão `DEBTOR_QUALIFY_VIEW` num ponto único, marca no caso e discador fora das filas restritas | Aceita |
