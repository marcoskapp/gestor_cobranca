package br.com.gestorcobranca.creditorrequest.infrastructure.persistence;

import br.com.gestorcobranca.creditorrequest.domain.model.RequestMessage;
import br.com.gestorcobranca.creditorrequest.domain.repository.RequestMessageRepository;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

interface RequestMessageJpaRepository extends JpaRepository<RequestMessage, UUID>, RequestMessageRepository {
}
