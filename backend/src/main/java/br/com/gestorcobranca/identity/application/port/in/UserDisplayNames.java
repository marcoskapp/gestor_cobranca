package br.com.gestorcobranca.identity.application.port.in;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Nomes de exibição de usuários da própria assessoria, para telas operacionais que mostram quem
 * fez algo (autor de interação, quem publicou uma política, quem anexou uma evidência). Devolve
 * <b>somente</b> id e nome — nunca e-mail, perfis, escopo ou situação — e nada de outras
 * assessorias (RLS). Ids inexistentes são omitidos, sem erro.
 */
public interface UserDisplayNames {

    /** Limite de ids por chamada. */
    int MAX_IDS = 100;

    /** @param userIds até {@value #MAX_IDS} ids (repetidos são ignorados) */
    List<UserName> resolve(Collection<UUID> userIds);

    /**
     * Forma reduzida do nome para quem está <b>fora</b> da assessoria (a pessoa do credor, decisão 1893): primeiro nome e
     * inicial do último sobrenome ("Ana S."), saneada (NFC, sem caracteres de controle nem de direção do texto) e com
     * até 40 caracteres; usuário desativado continua com a mesma forma (é o histórico de quem respondeu). Nunca e-mail
     * nem nome completo. Ids inexistentes ou de outra assessoria são omitidos — o chamador mostra "Assessoria".
     *
     * @param userIds até {@value #MAX_IDS} ids (repetidos são ignorados)
     */
    List<UserName> shortNamesForCreditor(Collection<UUID> userIds);

    record UserName(UUID id, String name) {
    }
}
