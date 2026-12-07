package br.com.gestorcobranca.shared.domain;

/**
 * Teto de uso esgotado na janela (ex.: mensagens por dia contadas no banco): o pedido só volta a ser aceito depois de
 * {@code retryAfterSeconds} (HTTP 429 com {@code Retry-After} e o {@code code} estável). Não é erro de dados nem de
 * estado: o mesmo pedido, repetido depois da janela, é aceito. O caso de uso pode declarar
 * {@code noRollbackFor = LimitExceededException.class} quando nada foi gravado no banco antes da recusa, para o evento
 * e a métrica da recusa ficarem na mesma transação (SEG-20261205-77).
 */
public class LimitExceededException extends RetryLaterException {

    public LimitExceededException(String code, String message, long retryAfterSeconds) {
        super(code, message, retryAfterSeconds);
    }
}
