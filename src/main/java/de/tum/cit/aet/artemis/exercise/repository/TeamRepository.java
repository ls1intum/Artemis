package de.tum.cit.aet.artemis.exercise.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.util.Pair;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseTeamAssignmentDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamMemberDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamMemberRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamResponseDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamSearchUserDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamStudentDTO;
import de.tum.cit.aet.artemis.exercise.exception.StudentsAlreadyAssignedException;

/**
 * Spring Data repository for the Team entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface TeamRepository extends ArtemisJpaRepository<Team, Long> {

    @EntityGraph(type = LOAD, attributePaths = "students")
    List<Team> findAllByExerciseId(Long exerciseId);

    @EntityGraph(type = LOAD, attributePaths = "students")
    List<Team> findAllWithStudentsByIdIn(Collection<Long> teamIds);

    List<Team> findAllByExerciseCourseIdAndShortName(Long courseId, String shortName);

    /**
     * Fetches the number of teams created for an exercise
     *
     * @param exerciseId the id of the exercise to get the number of teams for
     * @return the amount of teams for an exercise
     */
    @Query("""
            SELECT COUNT(DISTINCT team)
            FROM Team team
            WHERE team.exercise.id = :exerciseId
            """)
    Integer getNumberOfTeamsForExercise(@Param("exerciseId") Long exerciseId);

    @Query("""
            SELECT team.shortName
            FROM Team team
                JOIN team.students student
            WHERE team.exercise.course.id = :courseId
                AND student.id = :userId
            ORDER BY team.id DESC
            LIMIT 1
            """)
    Optional<String> findLatestTeamShortName(long courseId, long userId);

    boolean existsByExerciseCourseIdAndShortName(Long courseId, String shortName);

    @Query("""
            SELECT team
            FROM Team team
                LEFT JOIN team.students student
            WHERE team.exercise.id = :exerciseId
                AND student.id = :userId
            """)
    Optional<Team> findOneByExerciseIdAndUserId(@Param("exerciseId") Long exerciseId, @Param("userId") Long userId);

    /**
     * The student's team for an exercise, with its members.
     * <p>
     * Joined twice on purpose: the first join finds the team the student belongs to, the second fetches all of its members.
     * Filtering on the fetched alias would return the team carrying only the student that matched.
     *
     * @param exerciseId the id of the exercise
     * @param userId     the id of the student
     * @return the team with its students, or empty when the student is in none
     */
    @Query("""
            SELECT team
            FROM Team team
                JOIN team.students teamMember
                LEFT JOIN FETCH team.students
            WHERE team.exercise.id = :exerciseId
                AND teamMember.id = :userId
            """)
    Optional<Team> findOneWithStudentsByExerciseIdAndUserId(@Param("exerciseId") Long exerciseId, @Param("userId") Long userId);

    /**
     * Finds the requesting student's team for every given team exercise in one projection query.
     *
     * @param exerciseIds the team exercises shown in the course overview
     * @param userId      the requesting student
     * @return one assignment per exercise in which the student has a team
     */
    @Query("""
            SELECT NEW de.tum.cit.aet.artemis.exercise.dto.ExerciseTeamAssignmentDTO(team.exercise.id, team.id)
            FROM Team team
                JOIN team.students student
            WHERE team.exercise.id IN :exerciseIds
                AND student.id = :userId
            """)
    List<ExerciseTeamAssignmentDTO> findAssignmentsForCourseOverview(@Param("exerciseIds") Collection<Long> exerciseIds, @Param("userId") long userId);

    @Query("""
            SELECT u.id, u.login, u.firstName, u.lastName, u.email, assignment.teamId
            FROM UserCourseRole membership
                JOIN membership.user u
                LEFT JOIN (
                    SELECT student.id AS studentId, team.id AS teamId
                    FROM Team team
                        JOIN team.students student
                    WHERE team.exercise.id = :exerciseId
                ) assignment ON assignment.studentId = u.id
            WHERE membership.course.id = :courseId
                AND membership.role = de.tum.cit.aet.artemis.core.domain.CourseRole.STUDENT
                AND u.deleted = FALSE
                AND (
                    LOWER(u.login) LIKE CONCAT(LOWER(CAST(:loginOrName AS string)), '%')
                    OR LOWER(CONCAT(u.firstName, ' ', u.lastName)) LIKE CONCAT('%', LOWER(CAST(:loginOrName AS string)), '%')
                )
            """)
    List<TeamSearchUserDTO> searchStudentsWithTeam(@Param("courseId") long courseId, @Param("exerciseId") long exerciseId, @Param("loginOrName") String loginOrName);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.TeamResponseDTO(team.id, team.name, team.shortName, team.image, team.createdBy, team.createdDate, team.lastModifiedBy,
                team.lastModifiedDate, owner.id, owner.login, owner.firstName, owner.lastName, owner.email)
            FROM Team team
                LEFT JOIN team.owner owner
            WHERE team.exercise.id = :exerciseId
                AND (:teamOwnerId IS NULL OR owner.id = :teamOwnerId)
            ORDER BY team.id
            """)
    List<TeamResponseDTO> findResponsesWithoutStudents(@Param("exerciseId") long exerciseId, @Param("teamOwnerId") @Nullable Long teamOwnerId);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.TeamStudentDTO(team.id, student.id, student.login, student.firstName, student.lastName, student.email,
                student.registrationNumber)
            FROM Team team
                JOIN team.students student
            WHERE team.exercise.id = :exerciseId
                AND (:teamOwnerId IS NULL OR team.owner.id = :teamOwnerId)
            ORDER BY student.id
            """)
    List<TeamStudentDTO> findStudentsOfTeams(@Param("exerciseId") long exerciseId, @Param("teamOwnerId") @Nullable Long teamOwnerId);

    /**
     * Selects the members of teams.
     *
     * @param teamIds the team ids
     * @return one row per member, ordered by user
     */
    @Query("""
            SELECT team.id, student.id, student.login, student.firstName, student.lastName
            FROM Team team
                JOIN team.students student
            WHERE team.id IN :teamIds
            ORDER BY student.id
            """)
    List<TeamMemberRowDTO> findMembersByTeamIds(@Param("teamIds") Collection<Long> teamIds);

    @EntityGraph(type = LOAD, attributePaths = "students")
    Optional<Team> findWithStudentsById(Long teamId);

    @Query("""
            SELECT COUNT(student) > 0
            FROM Team team
                JOIN team.students student
            WHERE team.id = :teamId
                AND student.login = :login
            """)
    boolean isMemberOfTeam(@Param("teamId") long teamId, @Param("login") String login);

    /**
     * Returns all teams for an exercise (optionally filtered for a specific tutor who owns the teams), with the registration numbers of the members, which only course staff may
     * see.
     *
     * @param exerciseId  the id of the exercise for which to return all teams
     * @param teamOwnerId Optional user id by which to filter teams on their owner
     * @return the teams with their members, both ordered by id
     */
    default List<TeamResponseDTO> findAllWithRegistrationNumbers(long exerciseId, @Nullable Long teamOwnerId) {
        Map<Long, List<TeamMemberDTO>> studentsByTeam = findStudentsOfTeams(exerciseId, teamOwnerId).stream()
                .collect(Collectors.groupingBy(TeamStudentDTO::teamId, Collectors.mapping(TeamStudentDTO::student, Collectors.toCollection(ArrayList::new))));
        return findResponsesWithoutStudents(exerciseId, teamOwnerId).stream().map(team -> team.withStudents(studentsByTeam.getOrDefault(team.id(), List.of()))).toList();
    }

    /**
     * Deletes a team and its memberships. Its participations must be deleted before.
     *
     * @param teamId the id of the team
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM Team team
            WHERE team.id = :teamId
            """)
    void deleteTeam(@Param("teamId") long teamId);

    /**
     * Deletes all teams of an exercise and their memberships. The participations of the teams must be deleted before.
     *
     * @param exerciseId the id of the exercise
     */
    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM Team team
            WHERE team.exercise.id = :exerciseId
            """)
    void deleteAllByExerciseId(@Param("exerciseId") long exerciseId);

    /**
     * Saves a team to the database (and verifies before that none of the students is already assigned to another team)
     *
     * @param exercise Exercise which the team belongs to
     * @param team     Team to be saved
     * @return saved Team
     */
    default Team save(Exercise exercise, Team team) {
        // verify that students are not assigned yet to another team for this exercise
        List<Pair<User, Team>> conflicts = findStudentTeamConflicts(exercise, team);
        if (!conflicts.isEmpty()) {
            throw new StudentsAlreadyAssignedException(conflicts);
        }
        team.setExercise(exercise);
        team = save(team);
        return findWithStudentsByIdElseThrow(team.getId());
    }

    /**
     * Checks for each student in the given team whether they already belong to a different team
     *
     * @param exercise Exercise which the team belongs to
     * @param team     Team whose students should be checked for conflicts with other teams
     * @return list of conflict pairs <student, team> where team is a different team than in the argument
     */
    private List<Pair<User, Team>> findStudentTeamConflicts(Exercise exercise, Team team) {
        List<Pair<User, Team>> conflicts = new ArrayList<>();
        team.getStudents().forEach(student -> {
            Optional<Team> assignedTeam = findOneByExerciseIdAndUserId(exercise.getId(), student.getId());
            if (assignedTeam.isPresent() && !assignedTeam.get().equals(team)) {
                conflicts.add(Pair.of(student, assignedTeam.get()));
            }
        });
        return conflicts;
    }

    default Team findWithStudentsByIdElseThrow(long teamId) throws EntityNotFoundException {
        return getValueElseThrow(findWithStudentsById(teamId), teamId);
    }
}
