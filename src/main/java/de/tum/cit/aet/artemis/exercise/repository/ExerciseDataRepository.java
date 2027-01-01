package de.tum.cit.aet.artemis.exercise.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import de.tum.cit.aet.artemis.core.dto.SearchResultPageDTO;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseDataDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseDataRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseGroupContextDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseIdDTO;
import de.tum.cit.aet.artemis.lecture.dto.CompetencyLinkDTO;

/** Reads exercises with their course or exam for responses, without loading any entity. */
@Profile(PROFILE_CORE)
@Lazy
@org.springframework.stereotype.Repository
public interface ExerciseDataRepository extends Repository<Exercise, Long> {

    // Every exercise belongs either to a course or, through its exercise group, to an exam with a course.
    @Query("""
            SELECT NEW de.tum.cit.aet.artemis.exercise.dto.ExerciseDataRowDTO(
                NEW de.tum.cit.aet.artemis.exercise.dto.ExerciseFieldsDTO(
                    e.id, TYPE(e), e.title, e.shortName, e.problemStatement, e.gradingInstructions, e.releaseDate, e.startDate, e.dueDate,
                    e.assessmentDueDate, e.exampleSolutionPublicationDate, e.maxPoints, e.bonusPoints, e.assessmentType, e.difficulty, e.mode,
                    e.includedInOverallScore, e.allowComplaintsForAutomaticAssessments, e.presentationScoreEnabled, e.secondCorrectionEnabled,
                    p.allowOnlineEditor, p.allowOfflineIde, p.allowOnlineIde, p.staticCodeAnalysisEnabled, p.maxStaticCodeAnalysisPenalty,
                    p.showTestNamesToStudents, p.buildAndTestStudentSubmissionsAfterDueDate, p.releaseTestsWithExampleSolution, p.programmingLanguage,
                    p.projectType, p.packageName, p.projectKey, p.testRepositoryUri, p.testCasesChanged,
                    q.randomizeQuestionOrder, q.quizMode, q.duration, t.exampleSolution, f.exampleSolution, f.filePattern,
                    m.diagramType, m.exampleSolutionModel, m.exampleSolutionExplanation),
                NEW de.tum.cit.aet.artemis.exercise.dto.ExerciseCourseDTO(
                    c.id, c.title, c.description, c.shortName, c.startDate, c.endDate, c.enrollmentStartDate, c.enrollmentEndDate,
                    c.unenrollmentEndDate, c.semester, c.testCourse, c.language, c.defaultProgrammingLanguage, c.onlineCourse, c.accuracyOfScores,
                    c.maxComplaints, c.maxTeamComplaints, c.maxComplaintTimeDays, c.maxComplaintTextLimit, c.maxComplaintResponseTextLimit,
                    c.maxRequestMoreFeedbackTimeDays, c.presentationScore, c.maxPoints, c.timeZone, c.color, c.courseIcon, c.enrollmentEnabled,
                    c.enrollmentConfirmationMessage, c.unenrollmentEnabled, c.onboardingDone, c.learningPathsEnabled, c.courseArchivePath,
                    c.courseInformationSharingConfiguration, c.courseInformationSharingMessagingCodeOfConduct),
                eg.id,
                NEW de.tum.cit.aet.artemis.exercise.dto.ExerciseVariantGroupReferenceDTO(
                    g.id, g.title, g.maxPoints, g.releaseDate, g.startDate, g.dueDate, g.assessmentDueDate, g.exampleSolutionPublicationDate))
            FROM Exercise e
                LEFT JOIN e.exerciseGroup eg
                LEFT JOIN eg.exam x
                JOIN Course c ON c.id = COALESCE(e.course.id, x.course.id)
                LEFT JOIN e.exerciseVariantGroup g
                LEFT JOIN ProgrammingExercise p ON p.id = e.id
                LEFT JOIN QuizExercise q ON q.id = e.id
                LEFT JOIN TextExercise t ON t.id = e.id
                LEFT JOIN FileUploadExercise f ON f.id = e.id
                LEFT JOIN ModelingExercise m ON m.id = e.id
            WHERE e.id IN :exerciseIds
            """)
    List<ExerciseDataRowDTO> findRowsByIds(@Param("exerciseIds") Collection<Long> exerciseIds);

    @Query("""
            SELECT category
            FROM Exercise e
                JOIN e.categories category
            WHERE e.id = :exerciseId
            """)
    Set<String> findCategoriesById(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT NEW de.tum.cit.aet.artemis.lecture.dto.CompetencyLinkDTO(
                NEW de.tum.cit.aet.artemis.lecture.dto.CompetencyDTO(competency.id, competency.title), link.weight, link.generatedByAi)
            FROM Exercise e
                JOIN e.competencyLinks link
                JOIN link.competency competency
            WHERE e.id = :exerciseId
            """)
    Set<CompetencyLinkDTO> findCompetencyLinksById(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT NEW de.tum.cit.aet.artemis.exercise.dto.ExerciseGroupContextDTO(
                eg.id, eg.title, eg.isMandatory,
                NEW de.tum.cit.aet.artemis.exercise.dto.ExerciseGroupContextDTO$ExamContextDTO(
                    x.id, x.title, x.examMode, x.examWithAttendanceCheck, x.numberOfCorrectionRoundsInExam, x.numberOfExercisesInExam,
                    x.visibleDate, x.startDate, x.endDate, x.publishResultsDate, x.examStudentReviewStart, x.examStudentReviewEnd,
                    x.examSummaryPublicationDate, x.exampleSolutionPublicationDate, x.gracePeriod, x.workingTime, x.examMaxPoints,
                    x.randomizeExerciseOrder, x.startText, x.endText, x.confirmationStartText, x.confirmationEndText, x.examiner,
                    x.moduleNumber, x.courseName, x.examArchivePath))
            FROM ExerciseGroup eg
                JOIN eg.exam x
            WHERE eg.id IN :exerciseGroupIds
            """)
    List<ExerciseGroupContextDTO> findExerciseGroupsByIds(@Param("exerciseGroupIds") Collection<Long> exerciseGroupIds);

    /**
     * Reads an exercise of any type with its course or exam, its variant group and its categories.
     *
     * @param exerciseId the id of the exercise
     * @return the exercise
     * @throws EntityNotFoundException if there is no such exercise
     */
    default ExerciseDataDTO findByIdElseThrow(long exerciseId) {
        return findRowsByIds(List.of(exerciseId)).stream().findFirst().map(this::complete).orElseThrow(() -> new EntityNotFoundException("Exercise", exerciseId));
    }

    /**
     * Reads an exercise of one type with its course or exam, its variant group and its categories.
     *
     * @param exerciseId   the id of the exercise
     * @param exerciseType the type the exercise must have
     * @return the exercise
     * @throws EntityNotFoundException if there is no such exercise of this type
     */
    default ExerciseDataDTO findByIdElseThrow(long exerciseId, Class<? extends Exercise> exerciseType) {
        return findRowsByIds(List.of(exerciseId)).stream().filter(row -> row.fields().type() == ExerciseType.getExerciseTypeFromClass(exerciseType)).findFirst().map(this::complete)
                .orElseThrow(() -> new EntityNotFoundException(exerciseType.getSimpleName(), exerciseId));
    }

    /**
     * Reads the exercises of a search result with their course or exam. A search result reports neither the variant group nor the categories.
     *
     * @param page the ids of the exercises on the requested page
     * @return the exercises in the order of the page
     */
    default SearchResultPageDTO<ExerciseDataDTO> findSearchResults(Page<ExerciseIdDTO> page) {
        if (page.isEmpty()) {
            return new SearchResultPageDTO<>(List.of(), page.getTotalPages());
        }
        Map<Long, ExerciseDataRowDTO> rows = findRowsByIds(page.map(ExerciseIdDTO::id).toList()).stream().collect(Collectors.toMap(row -> row.fields().id(), Function.identity()));
        Map<Long, ExerciseGroupContextDTO> exerciseGroups = findExerciseGroups(rows.values());
        List<ExerciseDataDTO> exercises = page.stream().map(exercise -> rows.get(exercise.id())).filter(Objects::nonNull)
                .map(row -> row.toData(exerciseGroups.get(row.exerciseGroupId()), null).withoutExerciseVariantGroup()).toList();
        return new SearchResultPageDTO<>(exercises, page.getTotalPages());
    }

    private ExerciseDataDTO complete(ExerciseDataRowDTO row) {
        // A plain hash set keeps the order in which the categories of a loaded exercise are reported.
        return row.toData(findExerciseGroups(List.of(row)).get(row.exerciseGroupId()), new HashSet<>(findCategoriesById(row.fields().id())));
    }

    private Map<Long, ExerciseGroupContextDTO> findExerciseGroups(Collection<ExerciseDataRowDTO> rows) {
        Set<Long> exerciseGroupIds = rows.stream().map(ExerciseDataRowDTO::exerciseGroupId).filter(Objects::nonNull).collect(Collectors.toSet());
        // a course exercise has no group, so the map must accept a lookup with null
        Map<Long, ExerciseGroupContextDTO> exerciseGroups = new HashMap<>();
        if (!exerciseGroupIds.isEmpty()) {
            findExerciseGroupsByIds(exerciseGroupIds).forEach(exerciseGroup -> exerciseGroups.put(exerciseGroup.id(), exerciseGroup));
        }
        return exerciseGroups;
    }
}
