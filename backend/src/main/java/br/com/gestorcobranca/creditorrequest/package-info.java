/**
 * Pedidos e mensagens da pessoa do credor com a assessoria (ADR 0016; docs/tecnico/desenho/creditorrequest.md). Na
 * fase C2, só as mensagens da contestação: conversa por contestação visível no portal (decisão 1423), documentos pela
 * quarentena própria (viram evidência só quando o analista aceita a juntada), "a assessoria responde até" em dias
 * úteis, tetos diários contados no banco, pendência "Mensagens do credor sem resposta" e a fila "Mensagens dos credores".
 * <p>
 * No Portal 3 (ADR 0018), as instruções do credor à assessoria (suspender, retomar, informação, situação do devedor,
 * outro) na mesma tabela, com o roteamento por tema e local ({@code RequestRouting}), a central "Pedidos dos credores" e
 * o registro da suspensão imediata — o efeito é gravado pelo dono, chamado pelo {@code creditorportal}.
 * <p>
 * No alto do grafo, logo abaixo do {@code creditorportal} (que declara {@code creditorrequest :: creditor}). Depende do
 * collection só por {@code collection :: requests} (contexto da contestação e do caso, juntada, sem duplicar a regra de
 * acesso), do debt só por {@code debt :: requests} (contexto e referência do título), da organização só pela carteira
 * ({@code organization :: usecases}),
 * do compliance só pelos feriados ({@code HolidayUseCases}) e pela retenção {@code CREDITOR_REQUESTS} (prazo lido em
 * {@code RetentionUseCases}, padrão informado por {@code compliance :: spi}), e do identity só pelos nomes dos usuários
 * internos ({@code UserDisplayNames}, inclusive a forma reduzida mostrada ao credor). O collection nunca conhece este módulo: as reações (contestação encerrada, pedido formal,
 * devedor anonimizado) chegam por eventos de {@code shared.events}. Nenhum caminho de IA lê este módulo.
 */
@ApplicationModule(displayName = "Creditor requests",
        allowedDependencies = {"shared", "collection :: requests", "debt :: requests", "organization :: usecases",
                "compliance :: usecases", "compliance :: spi", "identity :: usecases"})
package br.com.gestorcobranca.creditorrequest;

import org.springframework.modulith.ApplicationModule;
