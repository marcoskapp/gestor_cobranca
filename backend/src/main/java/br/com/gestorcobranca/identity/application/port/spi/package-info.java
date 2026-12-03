/**
 * Portas que o identity <b>declara</b> e outros módulos <b>implementam</b> (inversão de dependência — ADR-0010). Só
 * módulos que já podem depender do identity pelo grafo ({@code docs/arquitetura/visao-geral.md} §2.1) declaram
 * {@code "identity :: spi"} para implementá-las; o identity nunca depende deles.
 * <p>
 * {@link br.com.gestorcobranca.identity.application.port.spi.DebtorPortalBrands}: o portal informa a marca do portal do
 * devedor de um credor, para "Usar a marca do portal do devedor" na marca própria do portal do credor (decisão 1703).
 */
@NamedInterface("spi")
package br.com.gestorcobranca.identity.application.port.spi;

import org.springframework.modulith.NamedInterface;
