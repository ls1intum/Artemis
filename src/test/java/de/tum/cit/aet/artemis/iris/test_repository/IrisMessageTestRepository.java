package de.tum.cit.aet.artemis.iris.test_repository;

import java.util.List;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.iris.config.IrisEnabled;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;
import de.tum.cit.aet.artemis.iris.repository.IrisMessageRepository;

@Lazy
@Repository
@Primary
@Conditional(IrisEnabled.class)
public interface IrisMessageTestRepository extends IrisMessageRepository {

    List<IrisMessage> findAllBySessionIdOrderBySentAtAscIdAsc(long sessionId);
}
