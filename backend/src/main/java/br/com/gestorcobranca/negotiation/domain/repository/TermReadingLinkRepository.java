package br.com.gestorcobranca.negotiation.domain.repository;

import br.com.gestorcobranca.negotiation.domain.model.term.TermReadingLink;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Links de leitura do termo de acordo. */
public interface TermReadingLinkRepository {

    TermReadingLink save(TermReadingLink link);

    Optional<TermReadingLink> findById(UUID id);

    /** Link travado para a abertura pública (contagem de aberturas sem corrida). */
    Optional<TermReadingLink> findForOpening(UUID id);

    /** Links da proposta, do mais recente para o mais antigo. */
    List<TermReadingLink> findByProposal(UUID proposalId);

    /** Links do devedor (anonimização). */
    List<TermReadingLink> findByDebtor(UUID debtorId);

    /** Links pela mensagem de envio (situação da entrega). */
    Optional<TermReadingLink> findByMessageId(UUID messageId);

    /** Links que ainda guardam o arquivo e venceram ou foram revogados antes do instante (expurgo). */
    List<TermReadingLink> findFileExpired(Instant before);
}
