package de.tum.cit.aet.artemis.communication.test_repository;

import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.time.Instant;
import java.util.List;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.communication.domain.Faq;
import de.tum.cit.aet.artemis.communication.domain.FaqState;
import de.tum.cit.aet.artemis.communication.repository.FaqRepository;

@Lazy
@Repository
@Primary
public interface FaqTestRepository extends FaqRepository {

    @EntityGraph(type = LOAD, attributePaths = "categories")
    List<Faq> findAllByCourseIdAndFaqStateOrderByCreatedDateDesc(Long courseId, FaqState faqState);

    @Transactional
    @Modifying
    @Query("UPDATE Faq f SET f.createdDate=:date WHERE f.id=:id")
    void setCreationDate(@Param("id") long id, @Param("date") Instant date);
}
