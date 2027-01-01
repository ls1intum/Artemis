package de.tum.cit.aet.artemis.localvc.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.repository.TeamRepository;
import de.tum.cit.aet.artemis.programming.domain.StudentGitToken;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseStudentParticipationRepository;
import de.tum.cit.aet.artemis.programming.repository.StudentGitTokenRepository;

@Profile(PROFILE_CORE)
@Lazy
@Service
public class StudentGitTokenService {

    private static final String ENTITY_NAME = "studentGitToken";

    private final StudentGitTokenRepository studentGitTokenRepository;

    private final ProgrammingExerciseStudentParticipationRepository programmingExerciseStudentParticipationRepository;

    private final TeamRepository teamRepository;

    public StudentGitTokenService(StudentGitTokenRepository studentGitTokenRepository,
            ProgrammingExerciseStudentParticipationRepository programmingExerciseStudentParticipationRepository, TeamRepository teamRepository) {
        this.studentGitTokenRepository = studentGitTokenRepository;
        this.programmingExerciseStudentParticipationRepository = programmingExerciseStudentParticipationRepository;
        this.teamRepository = teamRepository;
    }

    /**
     * Creates a student git token for a user-participation pair and stores it in the database.
     *
     * @param user          the user which is owner of the token
     * @param participation the participation which belongs to the token
     * @return the newly created StudentGitToken
     */
    public StudentGitToken createStudentGitToken(User user, StudentParticipation participation) {
        StudentGitToken studentGitToken = new StudentGitToken();
        studentGitToken.setUser(user);
        studentGitToken.setParticipation(participation);
        studentGitToken.setToken(GitTokenGenerationService.generateSecureGitToken());
        return studentGitTokenRepository.save(studentGitToken);
    }

    /**
     * Retrieves the student git token for a user-participation pair if it exists and if the user owns the participation.
     *
     * @param user            the user which is owner of the token
     * @param participationId the participation's id which the token belongs to
     * @return the secret of the student git token
     */
    public String findTokenByUserAndParticipationIdOrElseThrow(User user, long participationId) {
        var participation = programmingExerciseStudentParticipationRepository.findByIdElseThrow(participationId);
        loadTeamStudentsForTeamExercise(participation);
        if (participation.isOwnedBy(user)) {
            return studentGitTokenRepository.findTokenByUserIdAndParticipationId(user.getId(), participationId).orElseThrow(() -> new EntityNotFoundException("StudentGitToken"));
        }
        else {
            throw new AccessForbiddenException("Participation not owned by user");
        }
    }

    /**
     * Creates a new student git token for a user-participation pair, if the user owns the participation and does not own a token for it yet. Creating a second token is
     * rejected rather than returning the existing one, because the caller is expected to fetch an existing token instead of creating one.
     *
     * @param user            the user which is owner of the token
     * @param participationId the participation's id which the token belongs to
     * @return the newly created student git token
     */
    public StudentGitToken createStudentGitTokenForUserAndParticipationIdOrElseThrow(User user, long participationId) {
        var participation = programmingExerciseStudentParticipationRepository.findByIdElseThrow(participationId);
        loadTeamStudentsForTeamExercise(participation);
        if (!participation.isOwnedBy(user)) {
            throw new AccessForbiddenException("Participation not owned by user");
        }
        if (studentGitTokenRepository.existsByUserIdAndParticipationId(user.getId(), participationId)) {
            throw new ConflictException("A student git token for this participation already exists", ENTITY_NAME, "studentGitTokenAlreadyExists");
        }
        try {
            return createStudentGitToken(user, participation);
        }
        catch (DataIntegrityViolationException e) {
            // A concurrent request for the same (user, participation) inserted the token first and tripped the unique constraint. Report the same conflict as the check above
            // instead of failing with an internal server error, but only if the token really is the reason, so unrelated constraint violations still surface.
            if (studentGitTokenRepository.existsByUserIdAndParticipationId(user.getId(), participationId)) {
                throw new ConflictException("A student git token for this participation already exists", ENTITY_NAME, "studentGitTokenAlreadyExists");
            }
            throw e;
        }
    }

    /**
     * Loads the team students of a participation's team, if it has a team
     *
     * @param participation the participation which team's students are not loaded yet
     */
    private void loadTeamStudentsForTeamExercise(StudentParticipation participation) {
        if (participation.getTeam().isPresent()) {
            Team team = participation.getTeam().get();
            Team teamWithStudents = teamRepository.findWithStudentsByIdElseThrow(team.getId());
            participation.getTeam().get().setStudents(teamWithStudents.getStudents());
        }
    }

    /**
     * Deletes the token connected to a participation
     *
     * @param participationId the participation id for which the token should get deleted
     */
    public void deleteByParticipationId(long participationId) {
        studentGitTokenRepository.deleteByParticipationId(participationId);
    }

    /**
     * Deletes all student git tokens of a user.
     *
     * @param userId The user's id
     */
    public void deleteAllByUserId(long userId) {
        studentGitTokenRepository.deleteAllByUserId(userId);
    }
}
