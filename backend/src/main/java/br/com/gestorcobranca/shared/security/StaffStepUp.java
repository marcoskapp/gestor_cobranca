package br.com.gestorcobranca.shared.security;

import java.time.Instant;

/**
 * Nova verificação do MFA do usuário interno <b>na própria requisição da ação</b> (ADR 0019; SEG-20261207-10): o código
 * vai no corpo e é conferido na transação da ação, antes de qualquer efeito, pelo próprio módulo que executa a ação —
 * sem comprovante intermediário nem "sessão elevada" reutilizável. Só vale para finalidade de audiência
 * {@link StepUpPurpose.Audience#STAFF}. Código já usado (mesmo passo do autenticador) é recusado; código inválido soma
 * ao bloqueio da conta numa transação própria e, no limite, as sessões da pessoa são revogadas. Usuário sem MFA ativo
 * é recusado. Só o {@code identity} implementa ({@code ArchitectureTest}).
 * <p>
 * Quem chama não pode ter travado nem alterado a linha do usuário ({@code identity.app_user}) antes, na mesma transação.
 */
public interface StaffStepUp {

    /**
     * Exige a transação da ação (propagação {@code MANDATORY}).
     *
     * @param subjectRef alvo da ação (ex.: ação, mês e versão esperada), só para o log de acesso e a auditoria do dono
     * @return instante da verificação, para gravar junto da ação
     * @throws br.com.gestorcobranca.shared.domain.BusinessRuleException código inválido ou repetido, ou sem MFA ativo
     */
    Instant verify(String code, StepUpPurpose purpose, String subjectRef);
}
