/**
 * Interface do creditorrequest para o portal do credor (ADR 0011 e 0016): a conversa da contestação, o envio de mensagem
 * com documentos e o download, só para o ator {@code CREDITOR} e sempre com o credor do ator. Só o
 * {@code creditorportal} declara {@code creditorrequest :: creditor}
 * ({@code ArchitectureTest.creditorPortsAreUsedOnlyByTheCreditorPortalAndTheirOwners}).
 */
@NamedInterface("creditor")
package br.com.gestorcobranca.creditorrequest.application.port.in.creditor;

import org.springframework.modulith.NamedInterface;
