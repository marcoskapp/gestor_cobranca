package br.com.gestorcobranca.shared.events.organization;

import br.com.gestorcobranca.shared.events.IntegrationEvent;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A equipe da plataforma corrigiu o cadastro de uma assessoria. {@code tenantId} é o da assessoria. O {@code identity}
 * reage avisando por e-mail quem administra a assessoria, sem que o {@code organization} dependa dele.
 * <p>
 * Só os campos alterados: os valores e o motivo ficam na auditoria da assessoria. O identificador novo vai junto quando
 * muda, porque é o que as pessoas digitam para entrar (não é dado pessoal nem segredo).
 *
 * @param fields  campos alterados, entre {@link #LEGAL_NAME}, {@link #TRADE_NAME}, {@link #CNPJ} e {@link #SLUG}
 * @param newSlug identificador de acesso novo, só quando {@code fields} contém {@link #SLUG}
 */
public record TenantRegistrationCorrected(
        UUID eventId,
        UUID tenantId,
        Instant occurredAt,
        List<String> fields,
        String newSlug) implements IntegrationEvent {

    public static final String LEGAL_NAME = "LEGAL_NAME";
    public static final String TRADE_NAME = "TRADE_NAME";
    public static final String CNPJ = "CNPJ";
    public static final String SLUG = "SLUG";

    public TenantRegistrationCorrected {
        fields = List.copyOf(fields);
    }
}
