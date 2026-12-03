package br.com.gestorcobranca.identity.application.port.spi;

import java.util.Optional;
import java.util.UUID;

/**
 * Marca do portal do devedor de um credor, declarada pelo identity e implementada pelo portal (ADR-0010, decisão 1703):
 * a cópia para a marca própria do portal do credor sem o identity depender do portal. Roda na transação e no tenant de
 * quem chama e <b>não</b> confere permissão nem escopo: o identity já conferiu {@code CREDITOR_PORTAL_MANAGE} e o credor
 * no escopo, e decide pela {@link DebtorBrand#published()} e pela permissão {@code PORTAL_MANAGE} se pode copiar (RS-155).
 */
public interface DebtorPortalBrands {

    /** Marca configurada no portal do devedor do credor; vazio se o credor não tem portal do devedor. */
    Optional<DebtorBrand> brandOf(UUID creditorId);

    /** Bytes do logotipo (relidos do armazenamento a cada chamada; quem chama revalida); vazio sem logotipo. */
    Optional<byte[]> logoOf(UUID creditorId);

    /**
     * @param published portal do devedor ligado (a marca já é pública para os devedores)
     * @param hasLogo   há logotipo cadastrado
     */
    record DebtorBrand(boolean published, String primaryColor, String accentColor, boolean hasLogo) {
    }
}
