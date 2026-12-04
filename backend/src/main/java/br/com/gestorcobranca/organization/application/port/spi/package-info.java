/**
 * Portas que o organization <b>declara</b> e outros módulos <b>implementam</b> (inversão de dependência — ADR-0010). Só
 * módulos que já podem depender do organization pelo grafo ({@code docs/arquitetura/visao-geral.md} §2.1) declaram
 * {@code "organization :: spi"} para implementá-las; o organization nunca depende deles.
 * <p>
 * {@link br.com.gestorcobranca.organization.application.port.spi.TenantUsage}: o identity informa se a assessoria já
 * teve uso (usuários, sessões, portal do credor), condição para a plataforma trocar o identificador de acesso.
 */
@NamedInterface("spi")
package br.com.gestorcobranca.organization.application.port.spi;

import org.springframework.modulith.NamedInterface;
