package de.tum.cit.aet.artemis.lecture.repository;

import java.util.Optional;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.lecture.config.LectureEnabled;
import de.tum.cit.aet.artemis.lecture.domain.InteractiveSlides;

/**
 * Spring Data JPA repository for the {@link InteractiveSlides} entity, which is read through the id of its unit because the unit has no association to it.
 */
@Conditional(LectureEnabled.class)
@Lazy
@Repository
public interface InteractiveSlidesRepository extends ArtemisJpaRepository<InteractiveSlides, Long> {

    /**
     * Finds the interactive slides of an attachment video unit.
     *
     * @param attachmentVideoUnitId the id of the unit
     * @return the slides, or empty if the unit has none
     */
    @Query("""
            SELECT slides
            FROM InteractiveSlides slides
            WHERE slides.attachmentVideoUnit.id = :attachmentVideoUnitId
            """)
    Optional<InteractiveSlides> findByAttachmentVideoUnitId(@Param("attachmentVideoUnitId") long attachmentVideoUnitId);

    /**
     * The version of the current upload of the interactive slides of a unit. Every request for a file of the slides asks for it, so it reads one column instead of the entity.
     *
     * @param attachmentVideoUnitId the id of the unit
     * @return the version, or empty if the unit has no slides
     */
    @Query("""
            SELECT slides.version
            FROM InteractiveSlides slides
            WHERE slides.attachmentVideoUnit.id = :attachmentVideoUnitId
            """)
    Optional<String> findVersionByAttachmentVideoUnitId(@Param("attachmentVideoUnitId") long attachmentVideoUnitId);

    /**
     * Removes the interactive slides of an attachment video unit.
     *
     * @param attachmentVideoUnitId the id of the unit
     * @return the number of removed rows, 0 if the unit had no slides
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM InteractiveSlides slides
            WHERE slides.attachmentVideoUnit.id = :attachmentVideoUnitId
            """)
    int deleteByAttachmentVideoUnitId(@Param("attachmentVideoUnitId") long attachmentVideoUnitId);
}
