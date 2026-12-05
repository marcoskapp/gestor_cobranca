/**
 * Portas que o debt <b>declara</b> e outros módulos <b>implementam</b> (inversão de dependência — ADR-0010).
 * Só módulos que já podem depender do debt pelo grafo ({@code docs/arquitetura/visao-geral.md} §2.1) declaram
 * {@code "debt :: spi"} para implementá-las; o debt nunca depende deles.
 * <p>
 * {@link br.com.gestorcobranca.debt.application.port.spi.TitleAgreementGuard}: o negotiation informa se um título está
 * num acordo em vigor (a correção manual do valor fica impedida até renegociar ou cancelar o acordo).
 * <p>
 * {@link br.com.gestorcobranca.debt.application.port.spi.ErasedSubjects}: o compliance informa se o documento é de
 * titular eliminado a pedido (decisão 1471) — o devedor e o coobrigado não são criados de novo.
 * <p>
 * {@link br.com.gestorcobranca.debt.application.port.spi.TitleDisputeReferences}: o collection informa a contestação
 * citada na correção de valor e o que o credor autorizou nela (decisões 1864–1865).
 */
@NamedInterface("spi")
package br.com.gestorcobranca.debt.application.port.spi;

import org.springframework.modulith.NamedInterface;
