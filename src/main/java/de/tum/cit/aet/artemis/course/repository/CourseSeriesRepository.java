package de.tum.cit.aet.artemis.course.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.course.domain.CourseSeries;

/**
 * Spring Data JPA repository for the {@link CourseSeries} entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface CourseSeriesRepository extends ArtemisJpaRepository<CourseSeries, Long> {
}
