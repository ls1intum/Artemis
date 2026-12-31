package de.tum.cit.aet.artemis.lti.repository;

import java.util.Collection;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.NonNull;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.lti.config.LtiEnabled;
import de.tum.cit.aet.artemis.lti.domain.LtiResourceLaunch;

@Conditional(LtiEnabled.class)
@Lazy
@Repository
public interface Lti13ResourceLaunchRepository extends ArtemisJpaRepository<LtiResourceLaunch, Long> {

    Optional<LtiResourceLaunch> findByIssAndSubAndDeploymentIdAndResourceLinkId(@NonNull String iss, @NonNull String sub, @NonNull String deploymentId,
            @NonNull String resourceLinkId);

    Collection<LtiResourceLaunch> findByUserAndExercise(User user, Exercise exercise);

    @Query("""
            SELECT launch.exercise.id
            FROM LtiResourceLaunch launch
            WHERE launch.user.id = :userId
                AND launch.exercise.id IN :exerciseIds
            """)
    Set<Long> findLaunchedExerciseIds(long userId, Set<Long> exerciseIds);
}
