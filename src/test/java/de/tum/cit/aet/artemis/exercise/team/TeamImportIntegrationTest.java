package de.tum.cit.aet.artemis.exercise.team;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.SoftAssertions.assertSoftly;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.util.Pair;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.dto.TeamImportDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamImportDTO.StudentIdentifierDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamImportStrategyType;
import de.tum.cit.aet.artemis.exercise.dto.TeamMemberDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamResponseDTO;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.repository.TeamRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.SubmissionTestRepository;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;

class TeamImportIntegrationTest extends AbstractSpringIntegrationIndependentBatchTest {

    @Autowired
    private TeamRepository teamRepo;

    @Autowired
    private TeamUtilService teamUtilService;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private SubmissionTestRepository submissionRepository;

    private enum ImportType {
        FROM_EXERCISE, FROM_LIST
    }

    private Course course;

    private Exercise sourceExercise;

    private Exercise destinationExercise;

    private List<Team> importedTeams;

    private List<Team> importedTeamsBody;

    private User tutor;

    private static final String TEST_PREFIX = "tiitest";

    private static final String REGISTRATION_NUMBER_PREFIX = "tii";

    private String fromExerciseEndpointUrl() {
        return "/api/exercise/exercises/" + destinationExercise.getId() + "/teams/import-from-exercise?sourceExerciseId=";
    }

    private String importFromExerciseUrl(Exercise exercise, TeamImportStrategyType importStrategyType) {
        return fromExerciseEndpointUrl() + exercise.getId() + "&importStrategyType=" + importStrategyType;
    }

    private String importFromExerciseUrl(Exercise exercise) {
        return fromExerciseEndpointUrl() + exercise.getId() + "&importStrategyType=" + TeamImportStrategyType.CREATE_ONLY;
    }

    private String importFromSourceExerciseUrl(TeamImportStrategyType importStrategyType) {
        return importFromExerciseUrl(sourceExercise, importStrategyType);
    }

    private String importFromSourceExerciseUrl() {
        return importFromSourceExerciseUrl(TeamImportStrategyType.CREATE_ONLY);
    }

    private String fromListEndpointUrl() {
        return "/api/exercise/exercises/" + destinationExercise.getId() + "/teams/import-from-list";
    }

    private String importFromListUrl(TeamImportStrategyType importStrategyType) {
        return fromListEndpointUrl() + "?importStrategyType=" + importStrategyType;
    }

    private String importFromListUrl() {
        return fromListEndpointUrl() + "?importStrategyType=" + TeamImportStrategyType.CREATE_ONLY;
    }

    @BeforeEach
    void initTestCase() {
        userUtilService.addUsers(TEST_PREFIX, 0, 1, 0, 1);
        course = courseUtilService.addEnrolledCourseWithModelingAndTextExercise(TEST_PREFIX);

        // Make both source and destination exercise team exercises
        sourceExercise = ExerciseUtilService.findModelingExerciseWithTitle(course.getExercises(), "Modeling");
        sourceExercise.setMode(ExerciseMode.TEAM);
        sourceExercise = exerciseRepository.save(sourceExercise);
        destinationExercise = ExerciseUtilService.findTextExerciseWithTitle(course.getExercises(), "Text");
        destinationExercise.setMode(ExerciseMode.TEAM);
        destinationExercise = exerciseRepository.save(destinationExercise);
        Pair<List<Team>, List<Team>> importedTeamsWithBody = getImportedTeamsAndBody("import", TEST_PREFIX + "student", REGISTRATION_NUMBER_PREFIX + "R");
        importedTeams = importedTeamsWithBody.getFirst();
        importedTeamsBody = importedTeamsWithBody.getSecond();
        // Select a tutor for the teams
        tutor = userTestRepository.findOneByLogin(TEST_PREFIX + "tutor1").orElseThrow();
    }

    private void testImportTeamsIntoExercise(ImportType type, TeamImportStrategyType importStrategyType, List<Team> body, List<Team> addedTeams) throws Exception {
        TeamImportStrategyType importStrategy = TeamImportStrategyType.CREATE_ONLY;
        if (importStrategyType != null) {
            importStrategy = importStrategyType;
        }
        String url = importFromSourceExerciseUrl(importStrategy);
        if (type == ImportType.FROM_LIST) {
            url = importFromListUrl(importStrategy);
        }
        List<TeamResponseDTO> destinationTeamsAfter = request.putWithResponseBodyList(url, body == null ? null : toRequest(body), TeamResponseDTO.class, HttpStatus.OK);
        assertCorrectnessOfImport(addedTeams, destinationTeamsAfter);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @EnumSource(TeamImportStrategyType.class)
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testImportTeamsFromExerciseIntoEmptyExercise(TeamImportStrategyType importStrategyType) throws Exception {
        List<Team> sourceTeams = teamUtilService.addTeamsForExercise(sourceExercise, 3, tutor);
        testImportTeamsIntoExercise(ImportType.FROM_EXERCISE, importStrategyType, null, sourceTeams);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testImportTeamsFromExerciseWithoutRequestBody() throws Exception {
        teamUtilService.addTeamsForExercise(sourceExercise, 2, tutor);
        request.performMvcRequest(put(new URI(importFromSourceExerciseUrl()))).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @EnumSource(TeamImportStrategyType.class)
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testImportTeamsFromListIntoEmptyExercise(TeamImportStrategyType importStrategyType) throws Exception {
        testImportTeamsIntoExercise(ImportType.FROM_LIST, importStrategyType, importedTeamsBody, importedTeams);
    }

    private void testImportTeamsIntoExerciseWithNoConflictsUsingPurgeExistingStrategy(ImportType type, List<Team> body, List<Team> addedTeams) throws Exception {
        TeamImportStrategyType strategyType = TeamImportStrategyType.PURGE_EXISTING;
        teamUtilService.addTeamsForExercise(destinationExercise, 4, tutor);
        testImportTeamsIntoExercise(type, strategyType, body, addedTeams);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testImportTeamsFromExerciseIntoExerciseWithNoConflictsUsingPurgeExistingStrategy() throws Exception {
        List<Team> sourceTeams = teamUtilService.addTeamsForExercise(sourceExercise, TEST_PREFIX + "sT", 2, tutor);
        testImportTeamsIntoExerciseWithNoConflictsUsingPurgeExistingStrategy(ImportType.FROM_EXERCISE, null, sourceTeams);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testImportTeamsFromListWithNoConflictsUsingPurgeExistingStrategy() throws Exception {
        testImportTeamsIntoExerciseWithNoConflictsUsingPurgeExistingStrategy(ImportType.FROM_LIST, importedTeamsBody, importedTeams);
    }

    private void testImportTeamsIntoExerciseWithNoConflictsUsingCreateOnlyStrategy(ImportType type, List<Team> body, List<Team> addedTeams) throws Exception {
        TeamImportStrategyType strategyType = TeamImportStrategyType.CREATE_ONLY;
        List<Team> destinationTeamsBefore = teamUtilService.addTeamsForExercise(destinationExercise, 1, tutor);
        // destination teams before + source teams = destination teams after
        testImportTeamsIntoExercise(type, strategyType, body, addLists(destinationTeamsBefore, addedTeams));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testImportTeamsFromExerciseIntoExerciseWithNoConflictsUsingCreateOnlyStrategy() throws Exception {
        List<Team> sourceTeams = teamUtilService.addTeamsForExercise(sourceExercise, TEST_PREFIX + "sourceTeam", 3, tutor);
        // destination teams before + source teams = destination teams after
        testImportTeamsIntoExerciseWithNoConflictsUsingCreateOnlyStrategy(ImportType.FROM_EXERCISE, null, sourceTeams);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testImportTeamsFromListIntoExerciseWithNoConflictsUsingCreateOnlyStrategy() throws Exception {
        // destination teams before + imported teams = destination teams after
        testImportTeamsIntoExerciseWithNoConflictsUsingCreateOnlyStrategy(ImportType.FROM_LIST, importedTeamsBody, importedTeams);
    }

    private void testImportTeamsIntoExerciseWithConflictsUsingPurgeExistingStrategy(ImportType type, List<Team> body, List<Team> addedTeams) throws Exception {
        TeamImportStrategyType strategyType = TeamImportStrategyType.PURGE_EXISTING;
        teamUtilService.addTeamsForExercise(destinationExercise, TEST_PREFIX + "ssn", 2, tutor);
        // imported source teams = destination teams after
        testImportTeamsIntoExercise(type, strategyType, body, addedTeams);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testImportTeamsFromExerciseIntoExerciseWithConflictsUsingPurgeExistingStrategy() throws Exception {
        List<Team> sourceTeams = teamUtilService.addTeamsForExercise(sourceExercise, TEST_PREFIX + "ssn", TEST_PREFIX + "o", 3, tutor);
        testImportTeamsIntoExerciseWithConflictsUsingPurgeExistingStrategy(ImportType.FROM_EXERCISE, null, sourceTeams);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testImportFromListIntoExerciseWithConflictsUsingPurgeExistingStrategy() throws Exception {
        Pair<List<Team>, List<Team>> importedTeamsWithBody = getImportedTeamsAndBody(TEST_PREFIX + "ssn", TEST_PREFIX + "o", REGISTRATION_NUMBER_PREFIX + "O");
        importedTeams = importedTeamsWithBody.getFirst();
        importedTeamsBody = importedTeamsWithBody.getSecond();
        testImportTeamsIntoExerciseWithConflictsUsingPurgeExistingStrategy(ImportType.FROM_LIST, importedTeamsBody, importedTeams);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testImportTeamsFromListWithDuplicateShortNamesKeepsExistingTeamsAndSubmissions() {
        List<Team> existingTeams = teamUtilService.addTeamsForExercise(destinationExercise, TEST_PREFIX + "ssn", 2, tutor);
        StudentParticipation participation = participationUtilService.addTeamParticipationForExercise(destinationExercise, existingTeams.getFirst().getId());
        Submission submission = participationUtilService.addSubmission(participation, ParticipationFactory.generateTextSubmission("Team text", Language.ENGLISH, true));
        importedTeamsBody.get(0).name("Red Team").shortName("redteam");
        importedTeamsBody.get(1).name("Red-Team").shortName("redteam");

        assertSoftly(softly -> {
            softly.assertThatCode(() -> request.put(importFromListUrl(TeamImportStrategyType.PURGE_EXISTING), toRequest(importedTeamsBody), HttpStatus.BAD_REQUEST))
                    .doesNotThrowAnyException();
            softly.assertThat(teamRepo.findAllByExerciseId(destinationExercise.getId())).as("existing teams").containsExactlyInAnyOrderElementsOf(existingTeams);
            softly.assertThat(submissionRepository.findById(submission.getId())).as("submission of an existing team").isPresent();
        });
    }

    private void testImportTeamsIntoExerciseWithTeamShortNameConflictsUsingCreateOnlyStrategy(ImportType type, List<Team> body, List<Team> teamsWithoutConflict) throws Exception {
        TeamImportStrategyType strategyType = TeamImportStrategyType.CREATE_ONLY;
        List<Team> destinationTeamsBefore = teamUtilService.addTeamsForExercise(destinationExercise, TEST_PREFIX + "ssn", 3, tutor);
        // destination teams before + conflict-free source teams = destination teams after
        testImportTeamsIntoExercise(type, strategyType, body, addLists(destinationTeamsBefore, teamsWithoutConflict));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testImportTeamsFromExerciseIntoExerciseWithTeamShortNameConflictsUsingCreateOnlyStrategy() throws Exception {
        List<Team> sourceTeamsWithoutConflict = teamUtilService.addTeamsForExercise(sourceExercise, TEST_PREFIX + "st", 1, tutor);
        teamUtilService.addTeamsForExercise(sourceExercise, TEST_PREFIX + "ssn", TEST_PREFIX + "o", 2, tutor);
        testImportTeamsIntoExerciseWithTeamShortNameConflictsUsingCreateOnlyStrategy(ImportType.FROM_EXERCISE, null, sourceTeamsWithoutConflict);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testImportFromListIntoExerciseWithTeamShortNameConflictsUsingCreateOnlyStrategy() throws Exception {
        Pair<List<Team>, List<Team>> importedTeamsWithConflictAndBody = getImportedTeamsAndBody(TEST_PREFIX + "ssn", TEST_PREFIX + "o", "O");
        List<Team> importedTeamsWithConflictBody = importedTeamsWithConflictAndBody.getSecond();
        testImportTeamsIntoExerciseWithTeamShortNameConflictsUsingCreateOnlyStrategy(ImportType.FROM_LIST, addLists(importedTeamsWithConflictBody, importedTeamsBody),
                importedTeams);
    }

    private void testImportTeamsIntoExerciseWithStudentConflictsUsingCreateOnlyStrategy(ImportType type, List<Team> body, List<Team> teamsWithoutConflict,
            List<Team> teamsWithConflicts) throws Exception {
        TeamImportStrategyType strategyType = TeamImportStrategyType.CREATE_ONLY;
        List<Team> destinationTeamsBefore = teamRepo
                .saveAll(teamsWithConflicts.stream().map(team -> team.exercise(destinationExercise).shortName(TEST_PREFIX + "other" + team.getShortName())).toList());
        // destination teams before + conflict-free source teams = destination teams after
        testImportTeamsIntoExercise(type, strategyType, body, addLists(destinationTeamsBefore, teamsWithoutConflict));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testImportTeamsFromExerciseIntoExerciseWithStudentConflictsUsingCreateOnlyStrategy() throws Exception {
        List<Team> sourceTeamsWithoutConflict = teamUtilService.addTeamsForExercise(sourceExercise, TEST_PREFIX + "sto", 1, tutor);
        List<Team> sourceTeamsWithStudentConflict = teamUtilService.addTeamsForExercise(sourceExercise, TEST_PREFIX + "st", 3, tutor);
        // destination teams before + conflict-free source teams = destination teams after
        testImportTeamsIntoExerciseWithStudentConflictsUsingCreateOnlyStrategy(ImportType.FROM_EXERCISE, null, sourceTeamsWithoutConflict, sourceTeamsWithStudentConflict);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testImportTeamsFromListIntoExerciseWithStudentConflictsUsingCreateOnlyStrategy() throws Exception {
        Pair<List<Team>, List<Team>> importedTeamsWithStudentConflictAndBody = getImportedTeamsAndBody(TEST_PREFIX + "wc", TEST_PREFIX + "im", REGISTRATION_NUMBER_PREFIX + "X");
        List<Team> importedTeamsWithStudentConflict = importedTeamsWithStudentConflictAndBody.getFirst();
        List<Team> importedTeamsWithStudentConflictBody = importedTeamsWithStudentConflictAndBody.getSecond();
        // destination teams before + conflict-free imported teams = destination teams after
        testImportTeamsIntoExerciseWithStudentConflictsUsingCreateOnlyStrategy(ImportType.FROM_LIST, addLists(importedTeamsWithStudentConflictBody, importedTeamsBody),
                importedTeams, importedTeamsWithStudentConflict);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testImportTeamsFromExerciseBadRequests() throws Exception {
        // Specifying the destination exercise to also be the source exercise should fail
        request.put(importFromExerciseUrl(destinationExercise), null, HttpStatus.BAD_REQUEST);

        // If the destination exercise is not a team exercise, the request should fail
        destinationExercise.setMode(ExerciseMode.INDIVIDUAL);
        exerciseRepository.save(destinationExercise);
        request.put(importFromSourceExerciseUrl(), null, HttpStatus.BAD_REQUEST);

        destinationExercise.setMode(ExerciseMode.TEAM);
        exerciseRepository.save(destinationExercise);
        // If the source exercise is not a team exercise, the request should fail
        sourceExercise.setMode(ExerciseMode.INDIVIDUAL);
        exerciseRepository.save(sourceExercise);
        request.put(importFromSourceExerciseUrl(), null, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testImportTeamsFromListBadRequests() throws Exception {
        // If the destination exercise is not a team exercise, the request should fail
        destinationExercise.setMode(ExerciseMode.INDIVIDUAL);
        exerciseRepository.save(destinationExercise);
        request.put(importFromListUrl(), toRequest(importedTeamsBody), HttpStatus.BAD_REQUEST);
        destinationExercise.setMode(ExerciseMode.TEAM);
        exerciseRepository.save(destinationExercise);

        // If user with given registration number does not exist, the request should fail
        List<Team> teams = new ArrayList<>();
        Team team = TeamFactory.generateTeamForExercise(destinationExercise, TEST_PREFIX + "failTeam", TEST_PREFIX + "fail", 1, null);
        // If students not added with user repo then they do not exist so it should fail
        teams.add(team);
        request.put(importFromListUrl(), toRequest(getTeamsIntoRegistrationNumberOnlyTeams(teams)), HttpStatus.BAD_REQUEST);

        // If user with given login does not exist, the request should fail
        request.put(importFromListUrl(), toRequest(getTeamsIntoLoginOnlyTeams(teams)), HttpStatus.BAD_REQUEST);

        // If user does not have an identifier: registration number or login, the request should fail
        userTestRepository.saveAll(teams.stream().map(Team::getStudents).flatMap(Collection::stream).toList());
        request.put(importFromListUrl(), toRequest(getTeamsIntoOneIdentifierTeams(teams, null)), HttpStatus.BAD_REQUEST);

        // If user's registration number points to same user with a login in request, it should fail
        request.put(importFromListUrl(), toRequest(addLists(getTeamsIntoLoginOnlyTeams(teams), getTeamsIntoRegistrationNumberOnlyTeams(teams))), HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testImportTeamsFromExerciseForbiddenAsTutor() throws Exception {
        request.put(importFromSourceExerciseUrl(), null, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testImportTeamsFromListForbiddenAsTutor() throws Exception {
        request.put(importFromListUrl(), toRequest(importedTeamsBody), HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testImportTeamsFromExerciseForbiddenAsInstructorOfOtherCourse() throws Exception {
        User instructor1 = userTestRepository.findOneByLogin(TEST_PREFIX + "instructor1").orElseThrow();
        userUtilService.unenrollUserFromCourse(instructor1, course);
        request.put(importFromSourceExerciseUrl(), null, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testImportTeamsFromListForbiddenAsInstructorOfOtherCourse() throws Exception {
        User instructor1 = userTestRepository.findOneByLogin(TEST_PREFIX + "instructor1").orElseThrow();
        userUtilService.unenrollUserFromCourse(instructor1, course);
        request.put(importFromListUrl(), toRequest(importedTeamsBody), HttpStatus.FORBIDDEN);
    }

    /**
     * Verifies that the teams including their students were correctly imported in the destination exercise according to the expectations
     *
     * @param expectedTeamsAfterImport List of teams that are expected to be in the destination exercise now after the import
     * @param actualTeamsAfterImport   List of teams that are actually in the destination exercise after the import according to response
     */
    private void assertCorrectnessOfImport(List<Team> expectedTeamsAfterImport, List<TeamResponseDTO> actualTeamsAfterImport) {
        List<Team> destinationTeamsInDatabase = teamRepo.findAllByExerciseId(destinationExercise.getId());
        // Keyed by id rather than compared as two sets, so that a response which carries the right ids and the right
        // team data but pairs them up wrongly fails here.
        assertThat(actualTeamsAfterImport.stream().collect(Collectors.toMap(TeamResponseDTO::id, TeamImportIntegrationTest::signatureOf)))
                .as("Imported teams were persisted into destination exercise, each response id carrying that team's data.")
                .isEqualTo(destinationTeamsInDatabase.stream().collect(Collectors.toMap(Team::getId, TeamImportIntegrationTest::signatureOf)));

        assertThat(actualTeamsAfterImport.stream().map(TeamImportIntegrationTest::signatureOf).toList()).as("Teams were correctly imported.")
                .containsExactlyInAnyOrderElementsOf(expectedTeamsAfterImport.stream().map(TeamImportIntegrationTest::signatureOf).toList());
    }

    /**
     * The identity of an imported team as the import must preserve it: what it is called, who is in it and who owns it.
     *
     * @param name          the team name
     * @param shortName     the team short name
     * @param image         the team image, which the import carries over as well
     * @param studentLogins the logins of the team members
     * @param ownerLogin    the login of the owning tutor, or null when the team has none
     */
    private record TeamSignature(String name, String shortName, String image, Set<String> studentLogins, String ownerLogin) {
    }

    private static TeamSignature signatureOf(TeamResponseDTO team) {
        return new TeamSignature(team.name(), team.shortName(), team.image(), team.students().stream().map(TeamMemberDTO::login).collect(Collectors.toSet()),
                team.owner() == null ? null : team.owner().login());
    }

    private static TeamSignature signatureOf(Team team) {
        return new TeamSignature(team.getName(), team.getShortName(), team.getImage(), team.getStudents().stream().map(User::getLogin).collect(Collectors.toSet()),
                team.getOwner() == null ? null : team.getOwner().getLogin());
    }

    private static List<TeamImportDTO> toRequest(List<Team> teams) {
        return teams.stream()
                .map(team -> new TeamImportDTO(team.getName(), team.getShortName(), team.getImage(),
                        team.getStudents().stream().map(student -> new StudentIdentifierDTO(student.getLogin(), student.getRegistrationNumber())).collect(Collectors.toSet())))
                .toList();
    }

    static <T> List<T> addLists(List<T> a, List<T> b) {
        return Stream.of(a, b).flatMap(Collection::stream).toList();
    }

    private Pair<List<Team>, List<Team>> getImportedTeamsAndBody(String shortNamePrefix, String loginPrefix, String registrationPrefix) {
        List<Team> generatedTeams = teamUtilService.generateTeamsForExercise(destinationExercise, shortNamePrefix, loginPrefix, 3, null, registrationPrefix);
        var users = generatedTeams.stream().map(Team::getStudents).flatMap(Collection::stream).toList();
        users.forEach(u -> userUtilService.cleanUpRegistrationNumberForUser(u));
        userTestRepository.saveAll(users);
        users.forEach(u -> userUtilService.enrollUserInCourse(u, course, CourseRole.STUDENT));
        List<Team> teamsWithLogins = getTeamsIntoLoginOnlyTeams(generatedTeams.subList(0, 2));
        List<Team> teamsWithRegistrationNumbers = getTeamsIntoRegistrationNumberOnlyTeams(generatedTeams.subList(2, 3));
        List<Team> body = Stream.concat(teamsWithLogins.stream(), teamsWithRegistrationNumbers.stream()).toList();
        return Pair.of(generatedTeams, body);
    }

    private List<Team> getTeamsIntoLoginOnlyTeams(List<Team> teams) {
        return getTeamsIntoOneIdentifierTeams(teams, TEST_PREFIX + "login");
    }

    private List<Team> getTeamsIntoRegistrationNumberOnlyTeams(List<Team> teams) {
        return getTeamsIntoOneIdentifierTeams(teams, TEST_PREFIX + "registrationNumber");
    }

    private List<Team> getTeamsIntoOneIdentifierTeams(List<Team> teams, String identifier) {
        return teams.stream().map(team -> {
            Team newTeam = new Team();
            newTeam.setName(team.getName());
            newTeam.setShortName(team.getShortName());
            newTeam.setOwner(team.getOwner());
            List<User> newStudents = team.getStudents().stream().map(student -> {
                User newStudent = new User();
                newStudent.setFirstName(student.getFirstName());
                newStudent.setLastName(student.getLastName());
                if ((TEST_PREFIX + "login").equals(identifier)) {
                    newStudent.setLogin(student.getLogin());
                }
                else if ((TEST_PREFIX + "registrationNumber").equals(identifier)) {
                    newStudent.setRegistrationNumber(student.getRegistrationNumber());
                }
                return newStudent;
            }).toList();
            newTeam.setStudents(new HashSet<>(newStudents));
            return newTeam;
        }).toList();
    }
}
