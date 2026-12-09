/**
 * Portas que o negotiation <b>declara</b> e outros módulos <b>implementam</b> (inversão de dependência — ADR-0010).
 * Só módulos que já podem depender do negotiation pelo grafo ({@code docs/arquitetura/visao-geral.md} §2.1) declaram
 * {@code "negotiation :: spi"} para implementá-las; o negotiation nunca depende deles.
 * <p>
 * {@link br.com.gestorcobranca.negotiation.application.port.spi.TermReadingMessenger}: o communication envia ao
 * devedor o link de leitura do termo de acordo como mensagem transacional, pelo porteiro de contato.
 */
@NamedInterface("spi")
package br.com.gestorcobranca.negotiation.application.port.spi;

import org.springframework.modulith.NamedInterface;
