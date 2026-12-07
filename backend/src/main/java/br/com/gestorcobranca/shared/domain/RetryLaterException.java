package br.com.gestorcobranca.shared.domain;

/**
 * O pedido é válido, mas não pode ser atendido agora: volta a ser aceito depois de {@code retryAfterSeconds} (HTTP 429
 * com {@code Retry-After} e o {@code code} estável). Ex.: muitos envios simultâneos disputando a mesma trava
 * ({@code creditor_request.busy}). A transação é desfeita; o teto esgotado é o caso particular
 * {@link LimitExceededException}.
 */
public class RetryLaterException extends DomainException {

    private final long retryAfterSeconds;

    public RetryLaterException(String code, String message, long retryAfterSeconds) {
        super(code, message);
        this.retryAfterSeconds = Math.max(1, retryAfterSeconds);
    }

    public long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
