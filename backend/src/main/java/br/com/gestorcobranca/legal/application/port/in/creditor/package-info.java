/**
 * Interface do legal para o portal do credor (ficha "Devedor", ADR 0020): só as fases do jurídico do devedor no credor
 * do ator {@code CREDITOR} (encaminhado, medida extrajudicial, ação ajuizada, encerrado) — nunca o número do processo,
 * o escritório, as custas, a viabilidade, os prazos ou os documentos. Só o {@code creditorportal} declara
 * {@code legal :: creditor}; como o {@code legal :: usecases} alcança os subpacotes de {@code port.in}, a proteção real é
 * a regra do ArchUnit ({@code creditorPortsAreUsedOnlyByTheCreditorPortalAndTheirOwners}).
 */
@NamedInterface("creditor")
package br.com.gestorcobranca.legal.application.port.in.creditor;

import org.springframework.modulith.NamedInterface;
