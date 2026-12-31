package de.tum.cit.aet.artemis.exercise.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static de.tum.cit.aet.artemis.core.config.Constants.SHORT_NAME_PATTERN;
import static de.tum.cit.aet.artemis.core.util.StringUtil.stripIllegalCharacters;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.audit.AuditEvent;
import org.springframework.boot.actuate.audit.AuditEventRepository;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.atlas.api.CompetencyProgressApi;
import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastTutorInCourse;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastEditorInExercise;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastInstructorInExercise;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastTutorInExercise;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.util.HeaderUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.AssessmentQueueTeamDTO;
import de.tum.cit.aet.artemis.exercise.dto.CourseWithTeamExercisesDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamImportDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamImportStrategyType;
import de.tum.cit.aet.artemis.exercise.dto.TeamInputDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamResponseDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamSearchUserDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.repository.StudentParticipationRepository;
import de.tum.cit.aet.artemis.exercise.repository.TeamRepository;
import de.tum.cit.aet.artemis.exercise.service.ParticipationDeletionService;
import de.tum.cit.aet.artemis.exercise.service.SubmissionService;
import de.tum.cit.aet.artemis.exercise.service.team.TeamAssessmentService;
import de.tum.cit.aet.artemis.exercise.service.team.TeamService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

/**
 * REST controller for managing Teams.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.TEAM_EXERCISES)
@RestController
@RequestMapping("api/exercise/")
public class TeamResource {

    private static final Logger log = LoggerFactory.getLogger(TeamResource.class);

    /** Everything a team short name may not contain. */
    private static final Pattern NON_SHORT_NAME_CHARACTER = Pattern.compile("[^0-9a-z]");

    public static final String ENTITY_NAME = "team";

    private static final Set<CourseRole> STUDENT_ROLES = Set.of(CourseRole.STUDENT);

    // A team owner is usually a tutor, but the deletion of accounts also hands a team over to one of its students, so any member of the course is accepted
    private static final Set<CourseRole> OWNER_ROLES = Set.of(CourseRole.STUDENT, CourseRole.TEACHING_ASSISTANT, CourseRole.EDITOR, CourseRole.INSTRUCTOR);

    @Value("${jhipster.clientApp.name}")
    private String applicationName;

    private final TeamRepository teamRepository;

    private final TeamService teamService;

    private final TeamWebsocketService teamWebsocketService;

    private final CourseRepository courseRepository;

    private final ExerciseRepository exerciseRepository;

    private final UserRepository userRepository;

    private final AuthorizationCheckService authCheckService;

    private final ParticipationDeletionService participationDeletionService;

    private final SubmissionService submissionService;

    private final AuditEventRepository auditEventRepository;

    private final StudentParticipationRepository studentParticipationRepository;

    private final TeamAssessmentService teamAssessmentService;

    private final Optional<CompetencyProgressApi> competencyProgressApi;

    public TeamResource(TeamRepository teamRepository, TeamService teamService, TeamWebsocketService teamWebsocketService, CourseRepository courseRepository,
            ExerciseRepository exerciseRepository, UserRepository userRepository, AuthorizationCheckService authCheckService,
            ParticipationDeletionService participationDeletionService, SubmissionService submissionService, AuditEventRepository auditEventRepository,
            StudentParticipationRepository studentParticipationRepository, TeamAssessmentService teamAssessmentService, Optional<CompetencyProgressApi> competencyProgressApi) {
        this.competencyProgressApi = competencyProgressApi;
        this.teamAssessmentService = teamAssessmentService;
        this.teamRepository = teamRepository;
        this.teamService = teamService;
        this.teamWebsocketService = teamWebsocketService;
        this.courseRepository = courseRepository;
        this.exerciseRepository = exerciseRepository;
        this.userRepository = userRepository;
        this.authCheckService = authCheckService;
        this.participationDeletionService = participationDeletionService;
        this.submissionService = submissionService;
        this.auditEventRepository = auditEventRepository;
        this.studentParticipationRepository = studentParticipationRepository;
    }

    /**
     * POST /exercises/{exerciseId}/teams : Create a new team for an exercise.
     *
     * @param dto        the team DTO to create
     * @param exerciseId the exercise id for which to create a team
     * @return the ResponseEntity with status 201 (Created) and with body the new team, or with status 400 (Bad Request) if the team already has an ID
     * @throws URISyntaxException if the Location URI syntax is incorrect
     */
    @Operation(summary = "Create a team", description = "Adds the team to a team exercise. A tutor always becomes the owner of the new team. Only an instructor can name another owner.")
    @ApiResponse(responseCode = "201", description = "The created team")
    @ApiResponse(responseCode = "400", description = "The request contains a team ID, the exercise is not a team exercise, the short name is invalid or already used in the course, a user is not in the course with the expected role, or a student already has a team in the exercise.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not at least a tutor in the course of the exercise.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The exercise does not exist.", content = @Content)
    @PostMapping("exercises/{exerciseId}/teams")
    @EnforceAtLeastTutorInExercise
    public ResponseEntity<TeamResponseDTO> createTeam(@RequestBody TeamInputDTO dto, @PathVariable long exerciseId) throws URISyntaxException {
        log.debug("REST request to save Team : {}", dto);
        if (dto.id() != null) {
            throw new BadRequestAlertException("A new team cannot already have an ID", ENTITY_NAME, "idExists");
        }
        User user = userRepository.getUserWithAuthorities();
        Exercise exercise = exerciseRepository.findByIdElseThrow(exerciseId);
        if (!exercise.isTeamMode()) {
            throw new BadRequestAlertException("A team cannot be created for an exercise that is not team-based.", ENTITY_NAME, "exerciseNotTeamBased");
        }
        if (teamRepository.existsByExerciseCourseIdAndShortName(exercise.getCourseViaExerciseGroupOrCourseMember().getId(), dto.shortName())) {
            throw new BadRequestAlertException("A team with this short name already exists in the course.", ENTITY_NAME, "teamShortNameAlreadyExistsInCourse");
        }
        // Remove all special characters and check if the resulting shortname is valid
        var shortName = NON_SHORT_NAME_CHARACTER.matcher(dto.shortName()).replaceAll("").toLowerCase(Locale.ROOT);
        Matcher shortNameMatcher = SHORT_NAME_PATTERN.matcher(shortName);
        if (!shortNameMatcher.matches()) {
            throw new BadRequestAlertException("The team name must start with a letter.", ENTITY_NAME, "teamShortNameInvalid");
        }

        // Build the team entity from DTO
        Team team = new Team();
        team.setName(stripIllegalCharacters(dto.name()));
        team.setShortName(dto.shortName());
        team.setImage(dto.image());

        // Resolve student IDs to User entities of the course
        Course course = exercise.getCourseViaExerciseGroupOrCourseMember();
        team.setStudents(findCourseUsersByIdElseThrow(course, STUDENT_ROLES, dto.studentsOrEmpty(), "studentNotInCourse"));

        // Tutors can only create teams for themselves while instructors can select any tutor as the team owner
        if (!authCheckService.isAtLeastInstructorForExercise(exercise, user)) {
            team.setOwner(user);
        }
        else if (dto.ownerId() != null) {
            team.setOwner(findTeamOwnerElseThrow(course, dto.ownerId()));
        }

        Team savedTeam = teamRepository.save(exercise, team);
        savedTeam.filterSensitiveInformation();
        teamWebsocketService.sendTeamAssignmentUpdate(exercise, null, savedTeam);
        return ResponseEntity.created(new URI("/api/teams/" + savedTeam.getId()))
                .headers(HeaderUtil.createEntityCreationAlert(applicationName, true, ENTITY_NAME, savedTeam.getId().toString()))
                .body(TeamResponseDTO.ofWithRegistrationNumbers(savedTeam));
    }

    /**
     * Resolves the given user ids to users that hold one of the given roles in the course.
     *
     * @param course   the course the users have to belong to
     * @param roles    the accepted course roles
     * @param userIds  the user ids to resolve
     * @param errorKey the error key used if an id does not refer to such a user
     * @return the resolved users
     */
    private Set<User> findCourseUsersByIdElseThrow(Course course, Set<CourseRole> roles, Set<Long> userIds, String errorKey) {
        if (userIds.isEmpty()) {
            return new HashSet<>();
        }
        Set<User> users = new HashSet<>(userRepository.findAllByCourseIdAndRoleInAndIdIn(course.getId(), roles, userIds));
        if (users.size() != userIds.size()) {
            Set<Long> resolvedIds = users.stream().map(User::getId).collect(Collectors.toSet());
            Set<Long> unresolvedIds = new TreeSet<>(userIds);
            unresolvedIds.removeAll(resolvedIds);
            throw new BadRequestAlertException("The users with the ids " + unresolvedIds + " are not members of the course with the expected role.", ENTITY_NAME, errorKey);
        }
        return users;
    }

    private User findTeamOwnerElseThrow(Course course, long ownerId) {
        return findCourseUsersByIdElseThrow(course, OWNER_ROLES, Set.of(ownerId), "ownerNotInCourse").iterator().next();
    }

    /**
     * PUT /exercises/:exerciseId/teams/:id : Updates an existing team.
     *
     * @param dto        the team DTO to update
     * @param exerciseId the id of the exercise that the team belongs to
     * @param teamId     the id of the team which to update
     * @return the ResponseEntity with status 200 (OK) and with body the updated team, or with status 400 (Bad Request) if the team is not valid, or with status 500 (Internal
     *         Server Error) if the team couldn't be updated
     */
    @Operation(summary = "Update a team", description = "Replaces the name, the image, the students and the owner. The short name cannot change. A new owner also becomes the owner of the teams with the same short name in the course.")
    @ApiResponse(responseCode = "200", description = "The updated team")
    @ApiResponse(responseCode = "400", description = "The team ID in the request is missing or differs from the path, the team belongs to another exercise, the short name differs, a new user is not in the course with the expected role, or a student already has another team in the exercise.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is neither an instructor of the course nor the tutor who owns the team, or a tutor tries to change the owner.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The team does not exist.", content = @Content)
    @PutMapping("exercises/{exerciseId}/teams/{teamId}")
    @EnforceAtLeastTutorInExercise
    public ResponseEntity<TeamResponseDTO> updateTeam(@RequestBody TeamInputDTO dto, @PathVariable long exerciseId, @PathVariable long teamId) {
        log.debug("REST request to update Team : {}", dto);
        if (dto.id() == null) {
            throw new BadRequestAlertException("Invalid id", ENTITY_NAME, "idNull");
        }
        if (!dto.id().equals(teamId)) {
            throw new BadRequestAlertException("The team has an incorrect id.", ENTITY_NAME, "wrongId");
        }
        Optional<Team> optionalExistingTeam = teamRepository.findWithStudentsById(teamId);
        if (optionalExistingTeam.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        Team existingTeam = optionalExistingTeam.get();
        if (!existingTeam.getExercise().getId().equals(exerciseId)) {
            throw new BadRequestAlertException("The team does not belong to the specified exercise id.", ENTITY_NAME, "wrongExerciseId");
        }
        if (!dto.shortName().equals(existingTeam.getShortName())) {
            throw new BadRequestAlertException("The team's short name cannot be changed after the team has been created.", ENTITY_NAME, "shortNameChangeNotAllowed");
        }

        // Prepare auth checks
        User user = userRepository.getUserWithAuthorities();
        Exercise exercise = exerciseRepository.findByIdElseThrow(exerciseId);
        final boolean isAtLeastInstructor = authCheckService.isAtLeastInstructorForExercise(exercise, user);
        final boolean isAtLeastTeachingAssistantAndOwner = authCheckService.isAtLeastTeachingAssistantForExercise(exercise, user)
                && authCheckService.isOwnerOfTeam(existingTeam, user);

        // User must be (1) at least instructor or (2) TA but the owner of the team
        if (!isAtLeastInstructor && !isAtLeastTeachingAssistantAndOwner) {
            throw new AccessForbiddenException();
        }

        // Resolve the new owner from DTO. An owner that already owns the team stays valid, only a newly chosen owner has to be a member of the course.
        Course course = exercise.getCourseViaExerciseGroupOrCourseMember();
        User existingOwner = existingTeam.getOwner();
        User newOwner;
        if (dto.ownerId() == null) {
            newOwner = null;
        }
        else if (existingOwner != null && dto.ownerId().equals(existingOwner.getId())) {
            newOwner = existingOwner;
        }
        else {
            newOwner = findTeamOwnerElseThrow(course, dto.ownerId());
        }

        // The team owner can only be changed by instructors
        final boolean ownerWasChanged = !Objects.equals(existingTeam.getOwner(), newOwner);
        if (!isAtLeastInstructor && ownerWasChanged) {
            throw new AccessForbiddenException();
        }

        // Create a copy of existing team for websocket notification (before modifications)
        Team existingTeamCopy = new Team(existingTeam);
        existingTeamCopy.setId(existingTeam.getId());

        // Update only the fields that should be changed from client data on the existing managed entity
        existingTeam.setName(stripIllegalCharacters(dto.name()));
        existingTeam.setImage(dto.image());

        // Students who are already part of the team stay valid, only newly added students have to be students of the course
        Set<Long> requestedStudentIds = dto.studentsOrEmpty();
        Set<User> students = existingTeam.getStudents().stream().filter(student -> requestedStudentIds.contains(student.getId())).collect(Collectors.toCollection(HashSet::new));
        Set<Long> keptStudentIds = students.stream().map(User::getId).collect(Collectors.toSet());
        Set<Long> addedStudentIds = requestedStudentIds.stream().filter(studentId -> !keptStudentIds.contains(studentId)).collect(Collectors.toSet());
        students.addAll(findCourseUsersByIdElseThrow(course, STUDENT_ROLES, addedStudentIds, "studentNotInCourse"));
        existingTeam.setStudents(students);
        existingTeam.setOwner(newOwner);

        // Save the existing managed team (includes check for conflicts that no student is assigned to multiple teams for an exercise)
        Team savedTeam = teamRepository.save(exercise, existingTeam);

        // Propagate team owner change to other instances of this team in the course
        if (ownerWasChanged) {
            List<Team> teamInstances = teamRepository.findAllByExerciseCourseIdAndShortName(course.getId(), savedTeam.getShortName());
            teamInstances.forEach(teamInstance -> teamInstance.setOwner(savedTeam.getOwner()));
            teamRepository.saveAll(teamInstances);
        }

        savedTeam.filterSensitiveInformation();
        var participationsOfSavedTeam = studentParticipationRepository.findWithTeamStudentsAndSubmissionsAndResultsByExerciseIdAndTeamId(exercise.getId(), savedTeam.getId());
        // A membership change moves the existing team results without modifying their timestamps.
        if (!participationsOfSavedTeam.isEmpty() && (!addedStudentIds.isEmpty() || keptStudentIds.size() != existingTeamCopy.getStudents().size())) {
            var changedStudents = new HashSet<>(existingTeamCopy.getStudents());
            changedStudents.addAll(students);
            changedStudents.removeIf(student -> keptStudentIds.contains(student.getId()));
            competencyProgressApi.ifPresent(api -> api.updateProgressByLearningObjectForUsersAsync(exercise, changedStudents));
        }
        participationsOfSavedTeam.forEach(exercise::filterResultsForStudents);
        teamWebsocketService.sendTeamAssignmentUpdate(exercise, existingTeamCopy, savedTeam, participationsOfSavedTeam);
        return ResponseEntity.ok().headers(HeaderUtil.createEntityUpdateAlert(applicationName, true, ENTITY_NAME, dto.id().toString()))
                .body(TeamResponseDTO.ofWithRegistrationNumbers(savedTeam));
    }

    /**
     * GET /exercises/:exerciseId/teams/:id : get the "id" team.
     *
     * @param exerciseId the id of the exercise that the team belongs to
     * @param teamId     the id of the team to retrieve
     * @return the ResponseEntity with status 200 (OK) and with body the team, or with status 404 (Not Found)
     */
    @Operation(summary = "Get a team", description = "Returns the team without the registration numbers of its students.")
    @ApiResponse(responseCode = "200", description = "The team")
    @ApiResponse(responseCode = "400", description = "The team belongs to another exercise.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is neither at least a tutor in the course nor a student of the team.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The team does not exist.", content = @Content)
    @GetMapping("exercises/{exerciseId}/teams/{teamId}")
    @EnforceAtLeastStudent
    public ResponseEntity<TeamResponseDTO> getTeam(@PathVariable long exerciseId, @PathVariable long teamId) {
        log.debug("REST request to get Team : {}", teamId);
        Team team = teamRepository.findWithStudentsByIdElseThrow(teamId);
        if (team.getExercise() != null && !team.getExercise().getId().equals(exerciseId)) {
            throw new BadRequestAlertException("The team does not belong to the specified exercise id.", ENTITY_NAME, "wrongExerciseId");
        }
        User user = userRepository.getUserWithAuthorities();
        Exercise exercise = exerciseRepository.findByIdElseThrow(exerciseId);
        if (!authCheckService.isAtLeastTeachingAssistantForExercise(exercise, user) && !team.hasStudent(user)) {
            throw new AccessForbiddenException();
        }
        team.filterSensitiveInformation();
        return ResponseEntity.ok().body(TeamResponseDTO.of(team));
    }

    /**
     * GET /exercises/:exerciseId/teams : get all the teams of an exercise for the exercise administration page
     *
     * @param exerciseId  the exerciseId of the exercise for which all teams should be returned
     * @param teamOwnerId the user id of the team owner for which to filter the teams by (optional)
     * @return the ResponseEntity with status 200 (OK) and the list of teams in body
     */
    @Operation(summary = "List the teams of an exercise")
    @ApiResponse(responseCode = "200", description = "The teams of the exercise, or only those of the given owner")
    @ApiResponse(responseCode = "403", description = "The caller is not at least a tutor in the course of the exercise.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The exercise does not exist.", content = @Content)
    @GetMapping("exercises/{exerciseId}/teams")
    @EnforceAtLeastTutorInExercise
    public ResponseEntity<List<TeamResponseDTO>> getTeamsForExercise(@PathVariable long exerciseId,
            @Parameter(description = "Return only the teams that this user owns") @RequestParam(value = "teamOwnerId", required = false) Long teamOwnerId) {
        log.debug("REST request to get all Teams for the exercise with id : {}", exerciseId);
        Exercise exercise = exerciseRepository.findByIdElseThrow(exerciseId);
        List<Team> teams = teamRepository.findAllByExerciseIdWithEagerStudents(exercise, teamOwnerId);
        teams.forEach(Team::filterSensitiveInformation);
        return ResponseEntity.ok().body(TeamResponseDTO.ofWithRegistrationNumbers(teams));
    }

    /**
     * Lists all eligible submissions and existing assessments for the caller's teams, without claiming them.
     *
     * @param exerciseId      the exercise whose queue is displayed
     * @param correctionRound the requested assessment round
     * @return one queue entry per participating team
     */
    @Operation(summary = "List the submissions of teams for the assessment dashboard", description = "Lists the teams with the submission to assess. Does not lock a submission.")
    @ApiResponse(responseCode = "200", description = "The teams with their submissions")
    @ApiResponse(responseCode = "400", description = "The exercise is not a team exercise of a course, or it does not have the correction round.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not at least a tutor in the course of the exercise.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The exercise does not exist.", content = @Content)
    @GetMapping("exercises/{exerciseId}/assessment-queue-teams")
    @EnforceAtLeastTutorInExercise
    public ResponseEntity<List<AssessmentQueueTeamDTO>> getAssessmentQueueTeams(@PathVariable long exerciseId,
            @Parameter(description = "The first correction round is 0.") @RequestParam(value = "correction-round", defaultValue = "0") int correctionRound) {
        Exercise exercise = exerciseRepository.findByIdElseThrow(exerciseId);
        if (!exercise.isTeamMode() || exercise.isExamExercise()) {
            throw new BadRequestAlertException("The exercise is not a course team exercise", "exercise", "notTeamExercise");
        }
        submissionService.checkCorrectionRoundIsValidElseThrow(exercise, correctionRound);
        return ResponseEntity.ok(teamAssessmentService.getAssessmentQueue(exercise, correctionRound));
    }

    /**
     * DELETE /exercises/:exerciseId/teams/:id : delete the "id" team.
     *
     * @param exerciseId the id of the exercise that the team belongs to
     * @param teamId     the id of the team to delete
     * @return the ResponseEntity with status 200 (OK)
     */
    @Operation(summary = "Delete a team", description = "Also deletes the participations of the team.")
    @ApiResponse(responseCode = "200", description = "The response has no body.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The team belongs to another exercise.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not an instructor in the course of the exercise.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The team does not exist.", content = @Content)
    @DeleteMapping("exercises/{exerciseId}/teams/{teamId}")
    @EnforceAtLeastInstructorInExercise
    public ResponseEntity<Void> deleteTeam(@PathVariable long exerciseId, @PathVariable long teamId) {
        log.info("REST request to delete Team with id {} in exercise with id {}", teamId, exerciseId);
        User user = userRepository.getUserWithAuthorities();
        String login = user.getLogin();
        Team team = teamRepository.findWithStudentsByIdElseThrow(teamId);
        if (team.getExercise() != null && !team.getExercise().getId().equals(exerciseId)) {
            throw new BadRequestAlertException("The team does not belong to the specified exercise id.", ENTITY_NAME, "wrongExerciseId");
        }
        Exercise exercise = exerciseRepository.findByIdElseThrow(exerciseId);
        // Create audit event for team delete action
        var logMessage = "Delete Team with id " + teamId + " in exercise with id " + exerciseId;
        var auditEvent = new AuditEvent(login, Constants.DELETE_TEAM, logMessage);
        auditEventRepository.add(auditEvent);
        // Delete all participations of the team first and then the team itself
        participationDeletionService.deleteAllByTeamId(teamId);

        teamWebsocketService.sendTeamAssignmentUpdate(exercise, team, null);

        teamRepository.delete(team);
        return ResponseEntity.ok().headers(HeaderUtil.createEntityDeletionAlert(applicationName, true, ENTITY_NAME, Long.toString(teamId))).build();
    }

    /**
     * GET /courses/{courseId}/teams/exists?shortName={shortName} : get boolean flag whether team with shortName exists for course
     *
     * @param courseId  the id of the course for which to check teams
     * @param shortName the shortName of the team to check for existence
     * @return Response with status 200 (OK) and boolean flag in the body
     */
    @Operation(summary = "Check whether a team short name is used in a course")
    @ApiResponse(responseCode = "200", description = "True if a team in the course has the short name")
    @ApiResponse(responseCode = "403", description = "The caller is not at least a tutor in the course.", content = @Content)
    @GetMapping("courses/{courseId}/teams/exists")
    @EnforceAtLeastTutorInCourse
    public ResponseEntity<Boolean> existsTeamByShortName(@PathVariable long courseId, @RequestParam("shortName") String shortName) {
        log.debug("REST request to check Team existence for course with id {} for shortName : {}", courseId, shortName);
        return ResponseEntity.ok().body(teamRepository.existsByExerciseCourseIdAndShortName(courseId, shortName));
    }

    /**
     * GET /courses/:courseId/exercises/:exerciseId/team-search-users : find the team of a login/name in a given exercise and course.
     *
     * @param courseId    the id of the course for which to search users
     * @param exerciseId  the id of the exercise for which to search users to join a team
     * @param loginOrName the login or name by which to search users
     * @return the ResponseEntity with status 200 (OK) and with body all users
     */
    @Operation(summary = "Search students for a team", description = "Searches the students of the course by login or name. A student who has a team in the exercise comes with the ID of that team.")
    @ApiResponse(responseCode = "200", description = "The students found")
    @ApiResponse(responseCode = "400", description = "The search text has fewer than three characters, or the exercise belongs to another course.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not at least a tutor in the course.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The course or the exercise does not exist.", content = @Content)
    @GetMapping("courses/{courseId}/exercises/{exerciseId}/team-search-users")
    @EnforceAtLeastTutorInCourse
    public ResponseEntity<List<TeamSearchUserDTO>> searchTeamInExercise(@PathVariable long courseId, @PathVariable long exerciseId,
            @Parameter(description = "At least three characters") @RequestParam("loginOrName") String loginOrName) {
        log.debug("REST request to search Users for {} in course with id : {}", loginOrName, courseId);
        // restrict result size by only allowing reasonable searches
        if (loginOrName.length() < 3) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Query param 'loginOrName' must be three characters or longer.");
        }
        Course course = courseRepository.findByIdElseThrow(courseId);
        Exercise exercise = exerciseRepository.findByIdElseThrow(exerciseId);
        // the role of the user in the course only covers the exercise if it belongs to the course
        if (courseId != exercise.getCourseViaExerciseGroupOrCourseMemberElseThrow().getId()) {
            throw new BadRequestAlertException("The exercise does not belong to the course.", ENTITY_NAME, "exerciseCourseMismatch");
        }
        return ResponseEntity.ok().body(teamService.searchByLoginOrNameInCourseForExerciseTeam(course, exercise, loginOrName));
    }

    /**
     * PUT /exercises/:destinationExerciseId/teams/import-from-file : add given teams into exercise
     *
     * @param exerciseId         the exercise id of the exercise for which to import teams
     * @param teamDTOs           team DTOs whose students have login or registration number as identifiers
     * @param importStrategyType the import strategy to use when importing the teams
     * @return the ResponseEntity with status 200 (OK) and the list of created teams in body
     */
    @Operation(summary = "Import teams from a list", description = "Finds each student by login or registration number.")
    @ApiResponse(responseCode = "200", description = "All teams of the exercise after the import")
    @ApiResponse(responseCode = "400", description = "The exercise is not a team exercise, a student has neither a login nor a registration number, a student is not found among the students of the course, or the same student is listed by login and by registration number.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not at least an editor in the course of the exercise.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The exercise does not exist.", content = @Content)
    @PutMapping("exercises/{exerciseId}/teams/import-from-list")
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<List<TeamResponseDTO>> importTeamsFromList(@PathVariable long exerciseId, @RequestBody List<TeamImportDTO> teamDTOs,
            @RequestParam TeamImportStrategyType importStrategyType) {
        log.debug("REST request import given teams into destination exercise with id {}", exerciseId);

        User user = userRepository.getUserWithAuthorities();
        Exercise exercise = exerciseRepository.findByIdElseThrow(exerciseId);

        if (!exercise.isTeamMode()) {
            throw new BadRequestAlertException("The exercise must be a team-based exercise.", ENTITY_NAME, "destinationExerciseNotTeamBased");
        }

        List<Team> filledTeams = teamService.convertToTeamsWithUsersInDatabase(exercise.getCourseViaExerciseGroupOrCourseMember(), teamDTOs);

        // Create audit event for team import action
        var logMessage = "Import teams from team list into exercise '" + exercise.getTitle() + "' (id: " + exercise.getId() + ") ";
        var auditEvent = new AuditEvent(user.getLogin(), Constants.IMPORT_TEAMS, logMessage);
        auditEventRepository.add(auditEvent);

        // Import teams and return the teams that now belong to the destination exercise
        List<Team> destinationTeams = teamService.importTeamsFromTeamListIntoExerciseUsingStrategy(exercise, filledTeams, importStrategyType);
        destinationTeams.forEach(Team::filterSensitiveInformation);

        // Send out team assignment update via websockets
        sendTeamAssignmentUpdates(exercise, destinationTeams);

        return ResponseEntity.ok().body(TeamResponseDTO.ofWithRegistrationNumbers(destinationTeams));
    }

    /**
     * PUT /exercises/:destinationExerciseId/teams/import-from-exercise : copy teams from source exercise into destination exercise
     *
     * @param destinationExerciseId the exercise id of the exercise for which to import teams (= destination exercise)
     * @param sourceExerciseId      the exercise id of the exercise from which to copy the teams (= source exercise)
     * @param importStrategyType    the import strategy to use when importing the teams
     * @return the ResponseEntity with status 200 (OK) and the list of created teams in body
     */
    @Operation(summary = "Copy the teams of another exercise", description = "Both exercises must belong to the same course.")
    @ApiResponse(responseCode = "200", description = "All teams of the destination exercise after the import")
    @ApiResponse(responseCode = "400", description = "Both exercises are the same, one of them is not a team exercise, or they belong to different courses.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not at least an editor in the course of the destination exercise, or not at least a tutor in the course of the source exercise.", content = @Content)
    @ApiResponse(responseCode = "404", description = "One of the exercises does not exist.", content = @Content)
    @PutMapping("exercises/{exerciseId}/teams/import-from-exercise")
    @EnforceAtLeastEditorInExercise(resourceIdFieldName = "destinationExerciseId")
    public ResponseEntity<List<TeamResponseDTO>> importTeamsFromSourceExercise(@PathVariable("exerciseId") long destinationExerciseId, @RequestParam long sourceExerciseId,
            @RequestParam TeamImportStrategyType importStrategyType) {
        log.debug("REST request import all teams from source exercise with id {} into destination exercise with id {}", sourceExerciseId, destinationExerciseId);

        User user = userRepository.getUserWithAuthorities();
        String login = user.getLogin();
        Exercise destinationExercise = exerciseRepository.findByIdElseThrow(destinationExerciseId);

        if (destinationExerciseId == sourceExerciseId) {
            throw new BadRequestAlertException("The source and destination exercise must be different.", ENTITY_NAME, "sourceDestinationExerciseNotDifferent");
        }
        if (!destinationExercise.isTeamMode()) {
            throw new BadRequestAlertException("The destination exercise must be a team-based exercise.", ENTITY_NAME, "destinationExerciseNotTeamBased");
        }
        Exercise sourceExercise = exerciseRepository.findByIdElseThrow(sourceExerciseId);
        // the teams of the source exercise are copied, so the user must be allowed to see them
        authCheckService.checkHasAtLeastRoleForExerciseElseThrow(Role.TEACHING_ASSISTANT, sourceExercise, user);
        // the teams are copied together with their students, who have to be members of the course of the destination exercise
        if (!Objects.equals(sourceExercise.getCourseViaExerciseGroupOrCourseMemberElseThrow().getId(),
                destinationExercise.getCourseViaExerciseGroupOrCourseMemberElseThrow().getId())) {
            throw new BadRequestAlertException("The source and destination exercise must belong to the same course.", ENTITY_NAME, "sourceDestinationCourseMismatch");
        }
        if (!sourceExercise.isTeamMode()) {
            throw new BadRequestAlertException("The source exercise must be a team-based exercise.", ENTITY_NAME, "sourceExerciseNotTeamBased");
        }

        // Create audit event for team import action
        var logMessage = "Import teams from source exercise '" + sourceExercise.getTitle() + "' (id: " + sourceExercise.getId() + ") into destination exercise '"
                + destinationExercise.getTitle() + "' (id: " + destinationExercise.getId() + ") using strategy " + importStrategyType;
        var auditEvent = new AuditEvent(login, Constants.IMPORT_TEAMS, logMessage);
        auditEventRepository.add(auditEvent);

        // Import teams and return the teams that now belong to the destination exercise
        List<Team> destinationTeams = teamService.importTeamsFromSourceExerciseIntoDestinationExerciseUsingStrategy(sourceExercise, destinationExercise, importStrategyType);
        destinationTeams.forEach(Team::filterSensitiveInformation);
        // Send out team assignment update via websockets
        sendTeamAssignmentUpdates(destinationExercise, destinationTeams);

        return ResponseEntity.ok().body(TeamResponseDTO.ofWithRegistrationNumbers(destinationTeams));
    }

    /**
     * GET /courses/:courseId/teams/:teamShortName/with-exercises-and-participations : get course "id" with all released exercises in which the team "teamShortName" exists
     * together with its participations for those exercises (and the latest submission for those if the user is an instructor or the team tutor)
     *
     * @param courseId      id of the course
     * @param teamShortName short name of the team (all teams with the short name in the course are seen as the same team)
     * @return Course with exercises and participations (and latest submissions) for the team
     */
    @Operation(summary = "Get the exercises of a team for its students", description = "Returns the visible exercises of the course for which the team exists. Leaves out the submissions.")
    @ApiResponse(responseCode = "200", description = "The course with the exercises and participations of the team")
    @ApiResponse(responseCode = "403", description = "The caller is not a student of the team.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The course does not exist.", content = @Content)
    @GetMapping("courses/{courseId}/teams/{teamShortName}/with-exercises-and-participations")
    @EnforceAtLeastStudent
    public ResponseEntity<CourseWithTeamExercisesDTO> getCourseWithExercisesAndParticipationsForTeam(@PathVariable Long courseId, @PathVariable String teamShortName) {
        return getTeamCourseOverview(courseId, teamShortName, false);
    }

    /**
     * Returns all matching team exercises for course staff, retaining team owner result restrictions.
     *
     * @param courseId      the course whose team exercises to load
     * @param teamShortName the short name shared by the matching team instances
     * @return the course with matching team exercises and permitted participation details
     */
    @Operation(summary = "Get the exercises of a team for course staff", description = "Returns all exercises of the course for which the team exists. Only instructors and the owner of the team get the latest submissions.")
    @ApiResponse(responseCode = "200", description = "The course with the exercises and participations of the team")
    @ApiResponse(responseCode = "403", description = "The caller is not at least a tutor in the course.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The course does not exist.", content = @Content)
    @GetMapping("courses/{courseId}/teams/{teamShortName}/with-exercises-and-participations/for-staff")
    @EnforceAtLeastTutorInCourse
    public ResponseEntity<CourseWithTeamExercisesDTO> getCourseWithExercisesAndParticipationsForTeamForStaff(@PathVariable Long courseId, @PathVariable String teamShortName) {
        return getTeamCourseOverview(courseId, teamShortName, true);
    }

    private ResponseEntity<CourseWithTeamExercisesDTO> getTeamCourseOverview(Long courseId, String teamShortName, boolean staff) {
        log.debug("REST request to get Course {} with exercises and participations for Team with short name {}", courseId, teamShortName);
        Course course = courseRepository.findByIdElseThrow(courseId);
        User user = userRepository.getUserWithAuthorities();
        if (!staff && !authCheckService.isStudentInTeam(course, teamShortName, user)) {
            throw new AccessForbiddenException();
        }

        // Get all team instances in course with the given team short name
        Set<Exercise> exercises = exerciseRepository.findAllTeamExercisesByCourseId(course.getId());
        List<Team> teams = teamRepository.findAllByExerciseCourseIdAndShortName(course.getId(), teamShortName);
        Map<Long, Team> exerciseTeamMap = teams.stream().collect(Collectors.toMap(team -> team.getExercise().getId(), team -> team));

        // Filter course exercises by: team needs to exist for exercise
        exercises = exercises.stream().filter(exercise -> exerciseTeamMap.containsKey(exercise.getId())).collect(Collectors.toSet());

        // For students: Filter course exercises by their visibility to students
        if (!staff) {
            exercises = exercises.stream().filter(Exercise::isVisibleToStudents).collect(Collectors.toSet());
        }

        // Set teams on exercises
        exercises.forEach(exercise -> exercise.setTeams(Set.of(exerciseTeamMap.get(exercise.getId()))));

        // Fetch participations for team
        List<StudentParticipation> participations;
        if (staff && (authCheckService.isAtLeastInstructorInCourse(course, user) || teams.stream().map(Team::getOwner).allMatch(user::equals))) {
            // fetch including submissions and results for team tutor and instructors
            participations = studentParticipationRepository.findAllByCourseIdAndTeamShortNameWithEagerSubmissionsResult(course.getId(), teamShortName);
            submissionService.reduceParticipationSubmissionsToLatest(participations, false);
        }
        else {
            // for other tutors and for students: submissions not needed, hide results
            participations = studentParticipationRepository.findAllByCourseIdAndTeamShortName(course.getId(), teamShortName);
        }

        Map<Long, Integer> submissionCounts = studentParticipationRepository.countSubmissionsPerParticipationByCourseIdAndTeamShortNameAsMap(courseId, teamShortName);

        // Set studentParticipations on all exercises
        List<StudentParticipation> finalParticipations = participations;
        exercises.forEach(exercise -> {
            Optional<StudentParticipation> studentParticipation = finalParticipations.stream().filter(participation -> participation.getExercise().equals(exercise)).findAny();
            studentParticipation.ifPresent(participation -> exercise.setStudentParticipations(Set.of(participation)));
        });

        // Filter sensitive information
        exercises.forEach(Exercise::filterSensitiveInformation);

        return ResponseEntity.ok(CourseWithTeamExercisesDTO.of(course, exercises, submissionCounts));
    }

    /**
     * Sends students in each team an update about their assignments to the teams
     * Along with participation if they have any
     *
     * @param exercise Exercise which students will receive team update
     * @param teams    Teams of exercise
     */
    private void sendTeamAssignmentUpdates(Exercise exercise, List<Team> teams) {
        // Get participation to given exercise into a map which participation identifiers as key and a lists of all participation with that identifier as value
        Map<String, List<StudentParticipation>> participationsMap = studentParticipationRepository.findByExerciseIdAndTestRunWithEagerSubmissionsResult(exercise.getId(), false)
                .stream().collect(Collectors.toMap(StudentParticipation::getParticipantIdentifier, List::of, (a, b) -> Stream.concat(a.stream(), b.stream()).toList()));

        // Send out team assignment update via websockets to each team
        teams.forEach(team -> teamWebsocketService.sendTeamAssignmentUpdate(exercise, null, team, participationsMap.getOrDefault(team.getParticipantIdentifier(), List.of())));
    }
}
