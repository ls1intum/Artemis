package de.tum.cit.aet.artemis.localvc.service.ssh;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_LOCALVC;

import org.apache.sshd.common.AttributeRepository;
import org.springframework.context.annotation.Profile;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.localvc.service.AccessLogSubject;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseParticipation;

@Profile(PROFILE_LOCALVC)
public class SshConstants {

    public static final AttributeRepository.AttributeKey<Boolean> IS_BUILD_AGENT_KEY = new AttributeRepository.AttributeKey<>();

    /**
     * The short name of the build agent whose public key authenticated this session.
     * <p>
     * Derived from the key match rather than claimed by the client, and it is what lets the repository check ask which
     * build jobs this particular agent is running instead of treating every agent as interchangeable.
     */
    public static final AttributeRepository.AttributeKey<String> BUILD_AGENT_NAME_KEY = new AttributeRepository.AttributeKey<>();

    public static final AttributeRepository.AttributeKey<User> USER_KEY = new AttributeRepository.AttributeKey<>();

    /**
     * Set once the client of this session was told that one of its keys is of a type that is no longer accepted, so that it is told only once.
     */
    public static final AttributeRepository.AttributeKey<Boolean> LEGACY_KEY_NOTICE_SENT_KEY = new AttributeRepository.AttributeKey<>();

    public static final AttributeRepository.AttributeKey<ProgrammingExercise> REPOSITORY_EXERCISE_KEY = new AttributeRepository.AttributeKey<>();

    public static final AttributeRepository.AttributeKey<AccessLogSubject> ACCESS_LOG_SUBJECT_KEY = new AttributeRepository.AttributeKey<>();

    public static final AttributeRepository.AttributeKey<ProgrammingExerciseParticipation> PARTICIPATION_KEY = new AttributeRepository.AttributeKey<>();
}
