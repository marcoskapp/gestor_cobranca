/**
 * API de negócio do portal do credor (ADR 0011; docs/tecnico/desenho/portal-credor.md): o que a pessoa do credor vê e
 * responde — prestação de contas (fatia 4), contestações (fatia 5), pagamento direto informado (fatia 6), o Início com
 * os indicadores do credor e o "Aguardando você", a própria atividade (fatia 7) e as mensagens da contestação (fase C2,
 * {@code creditorrequest :: creditor}, ADR 0016). No topo do grafo, como o {@code publicapi}: só consome casos de uso dos módulos donos (métodos
 * próprios do credor, que exigem o ator {@code CREDITOR}) e a nova verificação do MFA do {@code identity :: creditor} — nunca as portas da assessoria
 * ({@code settlement :: creditor}, não {@code usecases}).
 * <p>
 * Respostas por lista de campos permitidos: os records desta porta e da web são próprios (nunca os de {@code port/in}
 * dos outros módulos — {@code ArchitectureTest}), para que um campo novo num módulo dono não chegue ao credor sem
 * decisão. Primeira tabela própria no Portal 2: a cota diária por pessoa ({@code creditorportal.usage_quota}, V2600;
 * faixa V2600–V2699). A consulta de títulos (Portal 2, ADR 0017) compõe também {@code debt :: creditor} e
 * {@code negotiation :: creditor}. As instruções do Portal 3 (ADR 0018) usam {@code creditorrequest :: creditor} e
 * orquestram a suspensão imediata com os comandos {@code debt :: creditor} e {@code collection :: creditor}, na mesma
 * transação da nova verificação do MFA. A ficha "Devedor" (ADR 0020) compõe, só para leitura, as portas
 * {@code :: creditor} do debt, collection, negotiation, payment, creditorrequest e legal (esta só com as fases), com a
 * cota diária por pessoa e por credor ({@code creditorportal.creditor_usage_quota}, V2601).
 */
@ApplicationModule(displayName = "Creditor portal",
        allowedDependencies = {"shared", "identity :: creditor", "settlement :: creditor", "collection :: creditor",
                "payment :: creditor", "analytics :: creditor", "creditorrequest :: creditor", "debt :: creditor",
                "negotiation :: creditor", "legal :: creditor"})
package br.com.gestorcobranca.creditorportal;

import org.springframework.modulith.ApplicationModule;
