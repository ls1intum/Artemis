package de.tum.cit.aet.artemis.exercise.service.team;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.util.Pair;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.exercise.dto.TeamImportDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamImportDTO.StudentIdentifierDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamImportStrategyType;
import de.tum.cit.aet.artemis.exercise.dto.TeamSearchUserDTO;
import de.tum.cit.aet.artemis.exercise.exception.StudentsAppearMultipleTimesException;
import de.tum.cit.aet.artemis.exercise.exception.StudentsNotFoundException;
import de.tum.cit.aet.artemis.exercise.repository.TeamRepository;
import de.tum.cit.aet.artemis.exercise.service.ParticipationDeletionService;
import de.tum.cit.aet.artemis.exercise.web.TeamResource;

@Profile(PROFILE_CORE)
@Lazy
@Service
public class TeamService {

    private final TeamRepository teamRepository;

    private final UserRepository userRepository;

    private final ParticipationDeletionService participationDeletionService;

    public TeamService(TeamRepository teamRepository, UserRepository userRepository, ParticipationDeletionService participationDeletionService) {
        this.teamRepository = teamRepository;
        this.userRepository = userRepository;
        this.participationDeletionService = participationDeletionService;
    }

    /**
     * Search for users by login or name in course
     *
     * @param course      Course in which to search students
     * @param exercise    Exercise in which the student might be added to a team
     * @param loginOrName Login or name by which to search students
     * @return users whose login matched
     */
    public List<TeamSearchUserDTO> searchByLoginOrNameInCourseForExerciseTeam(Course course, Exercise exercise, String loginOrName) {
        return teamRepository.searchStudentsWithTeam(course.getId(), exercise.getId(), loginOrName);
    }

    /**
     * Imports the given teams into exercise using the given strategy
     *
     * @param exercise           Exercise in which to import the given teams
     * @param teams              Teams that will be added to exercise
     * @param importStrategyType Type of strategy used to import teams (relevant for conflicts)
     * @return list of all teams that are now in the exercise
     */
    public List<Team> importTeamsFromTeamListIntoExerciseUsingStrategy(Exercise exercise, List<Team> teams, TeamImportStrategyType importStrategyType) {
        TeamImportStrategy teamImportStrategy = getTeamImportStrategy(importStrategyType);
        teamImportStrategy.importTeams(exercise, teams);
        return teamRepository.findAllByExerciseId(exercise.getId());
    }

    /**
     * Imports the teams from the source exercise into destination exercise using the given strategy
     *
     * @param sourceExercise      Exercise from which to copy the existing teams
     * @param destinationExercise Exercise in which to copy the teams from source exercise
     * @param importStrategyType  Type of strategy used to import teams (relevant for conflicts)
     * @return list of all teams that are now in the destination exercise
     */
    public List<Team> importTeamsFromSourceExerciseIntoDestinationExerciseUsingStrategy(Exercise sourceExercise, Exercise destinationExercise,
            TeamImportStrategyType importStrategyType) {
        TeamImportStrategy teamImportStrategy = getTeamImportStrategy(importStrategyType);
        teamImportStrategy.importTeams(sourceExercise, destinationExercise);
        return teamRepository.findAllByExerciseId(destinationExercise.getId());
    }

    /**
     * Creates teams from an imported list and finds their students in the database.
     * Login is used as primary identifier and registration number is used as fallback
     *
     * @param course Course in which the users will be searched
     * @param teams  imported teams whose students are described only by login or registration number
     * @return list of all teams with the users found in the database
     * @throws BadRequestAlertException             if two teams have the same short name or if there is any student without login and registration number
     * @throws StudentsNotFoundException            if there is any student does not exist in course's students
     * @throws StudentsAppearMultipleTimesException if a student appears in multiple teams
     */
    public List<Team> convertToTeamsWithUsersInDatabase(Course course, List<TeamImportDTO> teams) {
        List<String> shortNames = teams.stream().map(TeamImportDTO::shortName).toList();
        if (new HashSet<>(shortNames).size() != shortNames.size()) {
            throw new BadRequestAlertException("Several teams have the same short name", TeamResource.ENTITY_NAME, "duplicateTeamShortName", true);
        }

        // Put the identifiers of all students from given team list into a list
        List<StudentIdentifierDTO> students = teams.stream().flatMap(team -> team.studentsOrEmpty().stream()).toList();
        // Put logins of students which have login information into a list
        List<String> logins = students.stream().map(StudentIdentifierDTO::login).filter(Objects::nonNull).toList();
        // Put registration numbers of students which have no login information but have registration number into a list
        List<String> registrationNumbers = students.stream().filter(student -> student.login() == null && student.visibleRegistrationNumber() != null)
                .map(StudentIdentifierDTO::visibleRegistrationNumber).toList();
        // If number of students is not same with number of logins and registration numbers combined throw BadRequestAlertException
        // In other words, if there is at least one student without any identifier throw an exception
        if (students.size() != logins.size() + registrationNumbers.size()) {
            throw new BadRequestAlertException("Students do not have an identifier", TeamResource.ENTITY_NAME, "studentIdentifierNotFound", true);
        }

        // Get list of users which has the logins of the students and list of logins with which no user could be found
        // Search course students via UserCourseRole to only find students of given course
        Pair<List<User>, List<String>> existingStudentsAndNotFoundLoginsPair = getUsersFromLogins(logins, course.getId());
        List<User> existingStudentsWithLogin = existingStudentsAndNotFoundLoginsPair.getFirst();
        List<String> notFoundLogins = existingStudentsAndNotFoundLoginsPair.getSecond();

        // Get list of users which has the registration numbers of the students and list of registration numbers with which no user could be found
        // Give logins as argument to not find the same user again
        // Search course students via UserCourseRole to only find students of given course
        Pair<List<User>, List<String>> existingStudentsAndNotFoundRegistrationNumbersPair = getUsersFromRegistrationNumbers(registrationNumbers, logins, course.getId());
        List<User> existingStudentsWithRegistrationNumber = existingStudentsAndNotFoundRegistrationNumbersPair.getFirst();
        List<String> notFoundRegistrationNumbers = existingStudentsAndNotFoundRegistrationNumbersPair.getSecond();

        // If there is an identifier with which no user could be found,
        // throw StudentsNotFoundException with list of corresponding logins and registration numbers
        if (!notFoundLogins.isEmpty() || !notFoundRegistrationNumbers.isEmpty()) {
            throw new StudentsNotFoundException(notFoundRegistrationNumbers, notFoundLogins);
        }

        // Create a map of logins and corresponding users to efficiently pick up users when replacing the students
        Map<String, User> studentsWithLogin = existingStudentsWithLogin.stream().collect(Collectors.toMap(User::getLogin, Function.identity()));
        // Create a map of registration numbers and corresponding users to efficiently pick up users when replacing the students
        Map<String, User> studentsWithRegistrationNumber = existingStudentsWithRegistrationNumber.stream()
                .collect(Collectors.toMap(User::getRegistrationNumber, Function.identity()));

        // Create the teams with existing users in database that we have put in maps
        return convertToTeamsWithUsersInMaps(teams, studentsWithLogin, studentsWithRegistrationNumber);
    }

    /**
     * Returns both students enrolled in the course that have the given logins, and logins with which no user could be found.
     * <p>
     * This is used to find the complete information of users of which we only know logins.
     * It also returns the logins with which no user could be found so that the caller of the function can be informed that
     * the given user does not exist or login is wrong.
     *
     * @param logins   logins to find users with
     * @param courseId ID of the course in which to search for students
     * @return list of users with given logins
     */
    private Pair<List<User>, List<String>> getUsersFromLogins(List<String> logins, long courseId) {
        // Create initial empty list for found students
        List<User> existingStudentsWithLogin = new ArrayList<>();
        // Create initial empty list for logins with which no user could be found
        List<String> notFoundLogins = new ArrayList<>();
        // Check a list of logins is given and it is not empty
        if (logins != null && !logins.isEmpty()) {
            // Find all course students whose login is in the given login list
            existingStudentsWithLogin = userRepository.findAllByCourseIdAndRoleAndLoginIn(courseId, CourseRole.STUDENT, new HashSet<>(logins));
            // Get the list of logins of found users
            Set<String> existingLogins = existingStudentsWithLogin.stream().map(User::getLogin).collect(Collectors.toCollection(HashSet::new));
            // Add logins that are in given login list but not in found users to notFoundLogins
            notFoundLogins = logins.stream().filter(login -> !existingLogins.contains(login)).toList();
        }
        // Return both found users and not found logins
        return Pair.of(existingStudentsWithLogin, notFoundLogins);
    }

    /**
     * Returns both students enrolled in the course that have the given registration numbers, and registration numbers with which no user could be found.
     * <p>
     * This is used to find the complete information of users of which we only know registration numbers.
     * It gets login list as argument as well since registration number is used as a fallback identifier and the same user could be found by login and registration number.
     * It throws exception if such a user is found.
     * Additionally, it returns registration numbers with which no users could be found so that the caller can be informed that
     * the given user does not exist or registration number is wrong.
     *
     * @param registrationNumbers registration numbers to find users with
     * @param logins              logins to check if any user was already found by login (throws if so)
     * @param courseId            ID of the course in which to search for students
     * @return list of users with given registration numbers
     * @throws StudentsAppearMultipleTimesException if any user has one of the given logins
     */
    private Pair<List<User>, List<String>> getUsersFromRegistrationNumbers(List<String> registrationNumbers, List<String> logins, long courseId) {
        // Create initial empty list for found students
        List<User> existingStudentsWithRegistrationNumber = new ArrayList<>();
        // Create initial empty list for registration numbers with which no user could be found
        List<String> notFoundRegistrationNumbers = new ArrayList<>();
        // Check list of logins is given, list of registration numbers is given and it is not empty
        if (logins != null && registrationNumbers != null && !registrationNumbers.isEmpty()) {
            // Find all course students whose registration number is in the given list
            existingStudentsWithRegistrationNumber = userRepository.findAllByCourseIdAndRoleAndRegistrationNumberIn(courseId, CourseRole.STUDENT,
                    new HashSet<>(registrationNumbers));
            // Find users whose login is in given logins
            Set<String> loginsSet = new HashSet<>(logins);
            List<User> usersWhoAppearsMoreThanOnce = existingStudentsWithRegistrationNumber.stream().filter(student -> loginsSet.contains(student.getLogin())).toList();
            // If there is a user whose login is in given logins, throw StudentsAppearMultipleTimesException
            if (!usersWhoAppearsMoreThanOnce.isEmpty()) {
                throw new StudentsAppearMultipleTimesException(usersWhoAppearsMoreThanOnce);
            }
            // Get the list of registration numbers of found users
            Set<String> existingRegistrationNumbers = existingStudentsWithRegistrationNumber.stream().map(User::getRegistrationNumber)
                    .collect(Collectors.toCollection(HashSet::new));
            // Add registration numbers that are in given registration number list but not in found users to notFoundRegistrationNumbers
            notFoundRegistrationNumbers = registrationNumbers.stream().filter(registrationNumber -> !existingRegistrationNumbers.contains(registrationNumber)).toList();
        }
        // Return both found users and not found registration numbers
        return Pair.of(existingStudentsWithRegistrationNumber, notFoundRegistrationNumbers);
    }

    /**
     * Creates teams whose students are taken from the given maps by login or registration number
     *
     * @param teams                          imported teams whose students are described only by login or registration number
     * @param studentsWithLogin              A map that contains logins as keys and users as values
     * @param studentsWithRegistrationNumber A map that contains registration numbers as keys and users as values
     * @return list of teams with students in given maps
     */
    private List<Team> convertToTeamsWithUsersInMaps(List<TeamImportDTO> teams, Map<String, User> studentsWithLogin, Map<String, User> studentsWithRegistrationNumber) {
        return teams.stream().map(team -> {
            // Login is used if the student has one, otherwise the registration number
            Set<User> students = team.studentsOrEmpty().stream()
                    .map(student -> student.login() != null ? studentsWithLogin.get(student.login()) : studentsWithRegistrationNumber.get(student.visibleRegistrationNumber()))
                    .filter(Objects::nonNull).collect(Collectors.toCollection(HashSet::new));
            return team.toTeam(students);
        }).toList();
    }

    /**
     * Returns an instance of TeamImportStrategy based on the given import strategy type (enum)
     *
     * @param importStrategyType Type for which to instantiate a strategy
     * @return an instance of TeamImportStrategy based on the given import strategy type
     */
    private TeamImportStrategy getTeamImportStrategy(TeamImportStrategyType importStrategyType) {
        return switch (importStrategyType) {
            case PURGE_EXISTING -> new PurgeExistingStrategy(teamRepository, participationDeletionService);
            case CREATE_ONLY -> new CreateOnlyStrategy(teamRepository);
        };
    }
}
