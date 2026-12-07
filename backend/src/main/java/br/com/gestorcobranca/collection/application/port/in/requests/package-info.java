/**
 * Interface do collection para as mensagens do credor na contestação (fase C2, ADR 0016): o contexto da contestação com
 * a mesma regra de acesso das portas do credor e da assessoria e a juntada de um documento da mensagem como evidência.
 * Separada de {@code usecases}: só o módulo {@code creditorrequest} a declara ({@code collection :: requests}), e fora
 * do collection ninguém mais depende dela ({@code ArchitectureTest.onlyCreditorRequestUsesDisputeRequestContexts}). O
 * collection nunca conhece o {@code creditorrequest}.
 */
@NamedInterface("requests")
package br.com.gestorcobranca.collection.application.port.in.requests;

import org.springframework.modulith.NamedInterface;
