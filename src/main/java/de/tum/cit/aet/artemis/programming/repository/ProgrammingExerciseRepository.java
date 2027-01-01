package de.tum.cit.aet.artemis.programming.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static de.tum.cit.aet.artemis.core.config.Constants.PROGRAMMING_EXERCISE_SHORT_NAME_MAX_LENGTH;
import static de.tum.cit.aet.artemis.core.config.Constants.SHORT_NAME_PATTERN;
import static de.tum.cit.aet.artemis.core.config.Constants.TITLE_NAME_PATTERN;
import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.stream.Stream;

import org.hibernate.Hibernate;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Visibility;
import de.tum.cit.aet.artemis.assessment.dto.dashboard.ExerciseMapEntryDTO;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyExerciseLink;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.deimos.dto.DeimosExerciseRouteDTO;
import de.tum.cit.aet.artemis.deimos.dto.DeimosExerciseScopeInfoDTO;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseCategoryDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseVariantGroupReferenceDTO;
import de.tum.cit.aet.artemis.lecture.dto.CompetencyLinkDTO;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseStudentParticipation;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTask;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCase;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.SolutionProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.domain.StaticCodeAnalysisCategory;
import de.tum.cit.aet.artemis.programming.domain.TemplateProgrammingExerciseParticipation;
import de.tum.cit.aet.artemis.programming.dto.ArchiveExerciseDTO;
import de.tum.cit.aet.artemis.programming.dto.ExerciseAndCourseTitlesDTO;
import de.tum.cit.aet.artemis.programming.dto.GitRepositoryAccessDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseChatDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseCourseDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseDetailsDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseExamGroupDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseExamGroupDTO.ProgrammingExerciseExamDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseListItemDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseNamesDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseResponseDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingSubmissionWithResultsDTO;
import de.tum.cit.aet.artemis.programming.dto.ResultResponseDTO;
import de.tum.cit.aet.artemis.programming.dto.TemplateSolutionParticipationDTO;

/**
 * Spring Data JPA repository for the ProgrammingExercise entity.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface ProgrammingExerciseRepository extends ArtemisJpaRepository<ProgrammingExercise, Long>, JpaSpecificationExecutor<ProgrammingExercise> {

    /**
     * Commits draft preparation before its authoring job can be dispatched.
     * The callback validates the source and claims coordination; repository copies and builds run after commit.
     *
     * @param prepareAndReserve draft initialization followed by its exclusive authoring reservation
     * @param <T>               prepared authoring result
     * @return the prepared result after commit
     */
    @Transactional
    default <T> T prepareAuthoringDraft(java.util.function.Supplier<T> prepareAndReserve) {
        return prepareAndReserve.get();
    }

    /**
     * Checks whether an exercise is outside whole-exercise generation's course-only scope.
     *
     * @param exerciseId exercise to inspect
     * @return whether the exercise belongs to an exam
     */
    boolean existsByIdAndExerciseGroupIsNotNull(long exerciseId);

    /**
     * Atomically couples the metadata compare-and-set with its database-only task synchronization.
     *
     * @param exerciseId               the exercise to update
     * @param targetProblemStatement   new statement
     * @param targetTitle              new title
     * @param expectedProblemStatement expected current statement
     * @param expectedTitle            expected current title
     * @param synchronizeTasks         database-only task update, run only after a matching compare-and-set
     * @return zero on a stale expected value, otherwise one
     */
    @Transactional
    default int updateProblemStatementAndTitleIfUnchanged(long exerciseId, String targetProblemStatement, String targetTitle, String expectedProblemStatement, String expectedTitle,
            Runnable synchronizeTasks) {
        int updated = updateProblemStatementAndTitleIfUnchanged(exerciseId, targetProblemStatement, targetTitle, expectedProblemStatement, expectedTitle);
        if (updated == 1) {
            synchronizeTasks.run();
        }
        return updated;
    }

    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE ProgrammingExercise pe
            SET pe.problemStatement = :targetProblemStatement,
                pe.title = :targetTitle
            WHERE pe.id = :exerciseId
                AND (
                    (
                        (pe.problemStatement = :expectedProblemStatement OR (:expectedProblemStatement IS NULL AND pe.problemStatement IS NULL))
                        AND (pe.title = :expectedTitle OR (:expectedTitle IS NULL AND pe.title IS NULL))
                    )
                    OR (
                        (pe.problemStatement = :targetProblemStatement OR (:targetProblemStatement IS NULL AND pe.problemStatement IS NULL))
                        AND (pe.title = :targetTitle OR (:targetTitle IS NULL AND pe.title IS NULL))
                    )
                )
            """)
    int updateProblemStatementAndTitleIfUnchanged(@Param("exerciseId") long exerciseId, @Param("targetProblemStatement") String targetProblemStatement,
            @Param("targetTitle") String targetTitle, @Param("expectedProblemStatement") String expectedProblemStatement, @Param("expectedTitle") String expectedTitle);

    @Query("""
            SELECT CASE WHEN COUNT(pe) > 0 THEN TRUE ELSE FALSE END
            FROM ProgrammingExercise pe
            WHERE pe.id = :exerciseId
                AND pe.course IS NOT NULL
                AND pe.exerciseGroup IS NULL
                AND (pe.releaseDate IS NULL OR pe.releaseDate > CURRENT_TIMESTAMP)
                AND NOT EXISTS (
                    SELECT participation.id
                    FROM ProgrammingExerciseStudentParticipation participation
                    WHERE participation.exercise.id = pe.id
                )
            """)
    boolean isUnreleasedAndWithoutStudentParticipations(@Param("exerciseId") long exerciseId);

    @EntityGraph(type = LOAD, attributePaths = { "templateParticipations" })
    Optional<ProgrammingExercise> findWithTemplateParticipationById(long exerciseId);

    /**
     * Sets the flag that marks the exercise as having changed test cases, but only when it does not already hold that
     * value.
     * <p>
     * Deliberately a modifying query. The flag is a single boolean, and reading the exercise in order to change it
     * meant fetching the whole exercise together with the course it eagerly brings along, then merging all of it back,
     * which is two wide statements for one column. Guarding on the current value inside the statement also means the
     * previous value does not have to be read: the affected row count answers whether anything changed.
     *
     * @param exerciseId       the exercise whose flag should be set
     * @param testCasesChanged the value to set the flag to
     * @return 1 if the flag was changed, 0 if it already held that value or no such exercise exists
     */
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE ProgrammingExercise exercise
            SET exercise.testCasesChanged = :testCasesChanged
            WHERE exercise.id = :exerciseId
                AND exercise.testCasesChanged <> :testCasesChanged
            """)
    int updateTestCasesChanged(@Param("exerciseId") long exerciseId, @Param("testCasesChanged") boolean testCasesChanged);

    @EntityGraph(type = LOAD, attributePaths = { "templateParticipations", "solutionParticipations", "categories", "auxiliaryRepositories" })
    Optional<ProgrammingExercise> findWithTemplateAndSolutionParticipationCategoriesById(long exerciseId);

    @EntityGraph(type = LOAD, attributePaths = { "templateParticipations", "solutionParticipations", "categories", "competencyLinks.competency", "auxiliaryRepositories" })
    Optional<ProgrammingExercise> findWithTemplateAndSolutionParticipationCategoriesAndCompetenciesById(long exerciseId);

    @EntityGraph(type = LOAD, attributePaths = { "templateParticipations", "solutionParticipations", "auxiliaryRepositories" })
    Optional<ProgrammingExercise> findWithTemplateAndSolutionParticipationAndAuxiliaryRepositoriesById(long exerciseId);

    @EntityGraph(type = LOAD, attributePaths = { "templateParticipations", "solutionParticipations" })
    Optional<ProgrammingExercise> findWithTemplateAndSolutionParticipationById(long exerciseId);

    @Query("""
            SELECT COALESCE(bc.timeoutSeconds, 0)
            FROM ProgrammingExerciseBuildConfig bc
            WHERE bc.programmingExercise.id = :exerciseId
            """)
    Optional<Integer> findBuildTimeoutSecondsByExerciseId(@Param("exerciseId") long exerciseId);

    /**
     * Internal part of {@link #findForCreationById}: everything except the grading criteria and the competency links.
     * Call {@link #findForCreationById} instead, which completes this graph.
     *
     * @param exerciseId of the programming exercise
     * @return the programming exercise without its grading criteria and competency links
     */
    @EntityGraph(type = LOAD, attributePaths = { "course", "categories", "templateParticipations.submissions.results", "solutionParticipations.submissions.results",
            "auxiliaryRepositories", "templateParticipations", "solutionParticipations" })
    Optional<ProgrammingExercise> findForCreationMainGraphById(long exerciseId);

    /**
     * Initializes the managed grading-criteria collection and its instructions without replacing its orphan-removal wrapper.
     *
     * @param exerciseId programming exercise
     * @return exercise with initialized grading criteria
     */
    @EntityGraph(type = LOAD, attributePaths = { "gradingCriteria", "gradingCriteria.structuredGradingInstructions" })
    Optional<ProgrammingExercise> findForCreationGradingCriteriaById(long exerciseId);

    /**
     * Initializes the managed competency links and their competencies in the creation transaction.
     *
     * @param exerciseId programming exercise
     * @return exercise with initialized competency links
     */
    @EntityGraph(type = LOAD, attributePaths = { "competencyLinks", "competencyLinks.competency" })
    Optional<ProgrammingExercise> findForCreationCompetencyLinksById(long exerciseId);

    /**
     * Finds a programming exercise by its id with the whole graph a freshly created (or imported) exercise needs:
     * template and solution participation (with submissions and results), team assignment config, categories, auxiliary
     * repositories, plagiarism detection config, submission policy, grading criteria (with their
     * structured instructions) and competency links.
     * <p>
     * Three queries initialize the main graph, grading criteria and competency links separately. This avoids a Cartesian
     * product between independent collections and preserves managed collection wrappers. The queries share a persistence
     * context and initialize its managed collections, including when this read joins an import's write transaction.
     *
     * @param exerciseId of the programming exercise
     * @return the programming exercise with its complete creation graph initialized
     */
    @Transactional(readOnly = true) // ok because it only reads; the queries share a persistence context and initialize managed collections
    default Optional<ProgrammingExercise> findForCreationById(long exerciseId) {
        Optional<ProgrammingExercise> optionalExercise = findForCreationMainGraphById(exerciseId);
        if (optionalExercise.isPresent()) {
            findForCreationGradingCriteriaById(exerciseId);
            findForCreationCompetencyLinksById(exerciseId);
        }
        return optionalExercise;
    }

    @EntityGraph(type = LOAD, attributePaths = "testCases")
    Optional<ProgrammingExercise> findWithTestCasesById(long exerciseId);

    @EntityGraph(type = LOAD, attributePaths = "auxiliaryRepositories")
    Optional<ProgrammingExercise> findWithAuxiliaryRepositoriesById(long exerciseId);

    @EntityGraph(type = LOAD, attributePaths = { "course", "templateParticipations", "solutionParticipations", "auxiliaryRepositories", "competencyLinks.competency", "categories",
            "gradingCriteria", "gradingCriteria.structuredGradingInstructions", "exampleParticipations" })
    Optional<ProgrammingExercise> findForUpdateById(long exerciseId);

    List<ProgrammingExercise> findAllByProjectKey(String projectKey);

    /**
     * @param courseId the course whose staff tokens are being cleaned up
     * @return IDs of programming exercises directly assigned to the course, excluding exam exercises
     */
    @Query("""
            SELECT e.id
            FROM ProgrammingExercise e
            WHERE e.course.id = :courseId
            """)
    List<Long> findIdsByCourseId(long courseId);

    /** The id of an exercise that matches a search, for the query that filters, sorts and pages. */
    record SearchedExerciseId(Long id) {
    }

    /** The fields of a programming exercise in the course list and in the search. */
    record ListExercise(Long id, String title, String shortName, ProgrammingLanguage programmingLanguage, ZonedDateTime releaseDate, ZonedDateTime startDate, ZonedDateTime dueDate,
            ZonedDateTime assessmentDueDate, ZonedDateTime exampleSolutionPublicationDate, ZonedDateTime buildAndTestStudentSubmissionsAfterDueDate, AssessmentType assessmentType,
            Double maxPoints, Double bonusPoints, IncludedInOverallScore includedInOverallScore, Boolean presentationScoreEnabled, ExerciseMode mode, Boolean testCasesChanged,
            Boolean allowOfflineIde, Boolean allowOnlineEditor, Boolean allowOnlineIde, String projectKey) {

        /**
         * @param categories    the categories, null if the list does not show them
         * @param course        the course of a course exercise, null if the list does not show it
         * @param exerciseGroup the exercise group of an exam exercise
         * @param template      the template participation, null if there is none or the list does not show it
         * @param solution      the solution participation, null if there is none or the list does not show it
         * @param variantGroup  the variant group, null if there is none or the list does not show it
         * @return the list entry with the same defaults as the getters of the exercise
         */
        public ProgrammingExerciseListItemDTO toListItem(@Nullable Set<String> categories, @Nullable ProgrammingExerciseCourseDTO course,
                @Nullable ProgrammingExerciseExamGroupDTO exerciseGroup, @Nullable TemplateSolutionParticipationDTO template, @Nullable TemplateSolutionParticipationDTO solution,
                @Nullable ExerciseVariantGroupReferenceDTO variantGroup) {
            return new ProgrammingExerciseListItemDTO(id, ProgrammingExerciseResponseDTO.TYPE, title, shortName, programmingLanguage, categories, releaseDate, startDate, dueDate,
                    assessmentDueDate, exampleSolutionPublicationDate, buildAndTestStudentSubmissionsAfterDueDate,
                    Objects.requireNonNullElse(assessmentType, AssessmentType.AUTOMATIC), maxPoints, bonusPoints, includedInOverallScore, presentationScoreEnabled, mode,
                    mode == ExerciseMode.TEAM, Boolean.TRUE.equals(testCasesChanged), allowOfflineIde, allowOnlineEditor, allowOnlineIde, projectKey, course, exerciseGroup,
                    template, solution, variantGroup);
        }
    }

    String LIST_EXERCISE = """
            new de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository$ListExercise(
                e.id, e.title, e.shortName, e.programmingLanguage, e.releaseDate, e.startDate, e.dueDate, e.assessmentDueDate, e.exampleSolutionPublicationDate,
                e.buildAndTestStudentSubmissionsAfterDueDate, e.assessmentType, e.maxPoints, e.bonusPoints, e.includedInOverallScore, e.presentationScoreEnabled, e.mode,
                e.testCasesChanged, e.allowOfflineIde, e.allowOnlineEditor, e.allowOnlineIde, e.projectKey)
            """;

    /** The course {@code c} as the responses show it. */
    String COURSE = """
            new de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseCourseDTO(
                c.id, c.title, c.description, c.shortName, c.startDate, c.endDate, c.enrollmentStartDate, c.enrollmentEndDate, c.unenrollmentEndDate, c.semester,
                c.testCourse, c.language, c.defaultProgrammingLanguage, c.onlineCourse, c.courseInformationSharingConfiguration, c.maxComplaints, c.maxTeamComplaints,
                c.maxComplaintTimeDays, c.maxRequestMoreFeedbackTimeDays, c.maxComplaintTextLimit, c.maxComplaintResponseTextLimit, c.accuracyOfScores, c.presentationScore,
                c.enrollmentEnabled, c.unenrollmentEnabled, c.onboardingDone, c.learningPathsEnabled, c.color, c.courseIcon, c.enrollmentConfirmationMessage,
                c.courseArchivePath, c.maxPoints, c.timeZone, c.courseInformationSharingMessagingCodeOfConduct)
            """;

    /** The exam {@code exam} as the responses show it, without its course. */
    String EXAM = """
            new de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseExamGroupDTO$ProgrammingExerciseExamDTO(
                exam.id, exam.title, exam.examMode, exam.examWithAttendanceCheck, exam.visibleDate, exam.startDate, exam.endDate, exam.publishResultsDate,
                exam.examStudentReviewStart, exam.examStudentReviewEnd, exam.examSummaryPublicationDate, exam.exampleSolutionPublicationDate, exam.gracePeriod,
                exam.workingTime, exam.startText, exam.endText, exam.confirmationStartText, exam.confirmationEndText, exam.examMaxPoints, exam.numberOfExercisesInExam,
                exam.numberOfCorrectionRoundsInExam, exam.randomizeExerciseOrder, exam.examiner, exam.moduleNumber, exam.courseName, exam.examArchivePath)
            """;

    /** The exercise {@code e} as the responses show it, with its course {@code c}, its exercise group {@code g}, its {@code exam} and its variant group {@code v}. */
    String DETAILS = """
            new de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseDetailsDTO(
                e.id, e.title, e.shortName, e.problemStatement, e.difficulty, e.mode, e.maxPoints, e.bonusPoints, e.includedInOverallScore, e.releaseDate, e.startDate,
                e.dueDate, e.assessmentDueDate, e.exampleSolutionPublicationDate, e.buildAndTestStudentSubmissionsAfterDueDate, e.assessmentType,
                e.allowComplaintsForAutomaticAssessments, e.presentationScoreEnabled, e.secondCorrectionEnabled, e.gradingInstructions, e.programmingLanguage,
                e.packageName, e.projectType, e.projectKey, e.testRepositoryUri, e.staticCodeAnalysisEnabled, e.maxStaticCodeAnalysisPenalty, e.showTestNamesToStudents,
                e.releaseTestsWithExampleSolution, e.testCasesChanged, e.allowOnlineEditor, e.allowOfflineIde, e.allowOnlineIde,
                """ + COURSE + """
            , g.id, g.title, g.isMandatory,
                """ + EXAM + """
            , new de.tum.cit.aet.artemis.exercise.dto.ExerciseVariantGroupReferenceDTO(
                    v.id, v.title, v.maxPoints, v.releaseDate, v.startDate, v.dueDate, v.assessmentDueDate, v.exampleSolutionPublicationDate))
            """;

    record ListParticipations(Long templateId, String templateUri, String templatePlan, InitializationState templateState, Long solutionId, String solutionUri, String solutionPlan,
            InitializationState solutionState) {
    }

    /** An exercise in the list of a course. The fields of the variant group are null if the exercise has none. */
    record CourseListExercise(ListExercise exercise, ListParticipations participations, ExerciseVariantGroupReferenceDTO variantGroup) {
    }

    /**
     * Project the exercises of a course with both participations and the variant group, without loading any of them as entities.
     *
     * @param courseId the course to list
     * @return one row per exercise
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository$CourseListExercise(
                """ + LIST_EXERCISE + """
                , new de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository$ListParticipations(
                    t.id, t.repositoryUri, t.buildPlanId, t.initializationState, s.id, s.repositoryUri, s.buildPlanId, s.initializationState),
                new de.tum.cit.aet.artemis.exercise.dto.ExerciseVariantGroupReferenceDTO(
                    g.id, g.title, g.maxPoints, g.releaseDate, g.startDate, g.dueDate, g.assessmentDueDate, g.exampleSolutionPublicationDate))
            FROM ProgrammingExercise e
                LEFT JOIN e.templateParticipations t
                LEFT JOIN e.solutionParticipations s
                LEFT JOIN e.exerciseVariantGroup g
            WHERE e.course.id = :courseId
            ORDER BY e.id
            """)
    List<CourseListExercise> findCourseListExercises(@Param("courseId") long courseId);

    /**
     * Fetched separately, so that the categories do not multiply the rows of the exercises.
     *
     * @param courseId the course to list
     * @return one row per exercise and category
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.ExerciseCategoryDTO(e.id, category)
            FROM ProgrammingExercise e
                JOIN e.categories category
            WHERE e.course.id = :courseId
            """)
    List<ExerciseCategoryDTO> findCategoriesByCourseId(@Param("courseId") long courseId);

    /** A search result. The course is the one of the exam for an exam exercise. The fields of the exercise group and the exam are null for a course exercise. */
    record SearchedExercise(ListExercise exercise, ProgrammingExerciseCourseDTO course, Long exerciseGroupId, String exerciseGroupTitle, Boolean exerciseGroupMandatory,
            ProgrammingExerciseExamDTO exam) {

        /**
         * @return the list entry, which shows the course either directly or below the exam
         */
        public ProgrammingExerciseListItemDTO toListItem() {
            if (exerciseGroupId == null) {
                return exercise.toListItem(null, course, null, null, null, null);
            }
            var exerciseGroup = new ProgrammingExerciseExamGroupDTO(exerciseGroupId, exerciseGroupTitle, exerciseGroupMandatory, exam.withCourse(course));
            return exercise.toListItem(null, null, exerciseGroup, null, null, null);
        }
    }

    /**
     * Project the exercises on one page of a search together with their course and exam.
     *
     * @param exerciseIds the exercises on the page
     * @return one row per exercise, in no particular order
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository$SearchedExercise(
                """ + LIST_EXERCISE + """
            , """ + COURSE + """
            , g.id, g.title, g.isMandatory, """ + EXAM + ")" + """
            FROM ProgrammingExercise e
                LEFT JOIN e.exerciseGroup g
                LEFT JOIN g.exam exam
                JOIN Course c ON c.id = COALESCE(e.course.id, exam.course.id)
            WHERE e.id IN :exerciseIds
            """)
    List<SearchedExercise> findSearchedExercises(@Param("exerciseIds") Collection<Long> exerciseIds);

    /** An exercise with everything the pages of a single exercise show, except for its collections. The fields of a participation are null if the exercise has none. */
    record DetailedExercise(ProgrammingExerciseDetailsDTO exercise, ListParticipations participations) {

        /**
         * @return the ids of both participations
         */
        public List<Long> participationIds() {
            return Stream.of(participations.templateId(), participations.solutionId()).filter(Objects::nonNull).toList();
        }

        /**
         * @param submissions the submissions to report, null if they are not loaded
         * @return the template participation, null if there is none
         */
        public @Nullable TemplateSolutionParticipationDTO templateParticipation(@Nullable List<ProgrammingSubmissionWithResultsDTO> submissions) {
            return participations.templateId() == null ? null
                    : new TemplateSolutionParticipationDTO(participations.templateId(), TemplateSolutionParticipationDTO.TYPE_TEMPLATE, participations.templateUri(),
                            participations.templatePlan(), participations.templateState(), submissions);
        }

        /**
         * @param submissions the submissions to report, null if they are not loaded
         * @return the solution participation, null if there is none
         */
        public @Nullable TemplateSolutionParticipationDTO solutionParticipation(@Nullable List<ProgrammingSubmissionWithResultsDTO> submissions) {
            return participations.solutionId() == null ? null
                    : new TemplateSolutionParticipationDTO(participations.solutionId(), TemplateSolutionParticipationDTO.TYPE_SOLUTION, participations.solutionUri(),
                            participations.solutionPlan(), participations.solutionState(), submissions);
        }
    }

    /**
     * Selects an exercise with its course or exam, its variant group and both participations.
     *
     * @param exerciseId the id of the exercise
     * @return the exercise, or empty if it does not exist
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository$DetailedExercise(
                """ + DETAILS + """
                , new de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository$ListParticipations(
                    t.id, t.repositoryUri, t.buildPlanId, t.initializationState, s.id, s.repositoryUri, s.buildPlanId, s.initializationState))
            FROM ProgrammingExercise e
                LEFT JOIN e.exerciseGroup g
                LEFT JOIN g.exam exam
                JOIN Course c ON c.id = COALESCE(e.course.id, exam.course.id)
                LEFT JOIN e.exerciseVariantGroup v
                LEFT JOIN e.templateParticipations t
                LEFT JOIN e.solutionParticipations s
            WHERE e.id = :exerciseId
            """)
    Optional<DetailedExercise> findDetailsById(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT category
            FROM ProgrammingExercise e
                JOIN e.categories category
            WHERE e.id = :exerciseId
            """)
    Set<String> findCategoriesByExerciseId(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.lecture.dto.CompetencyLinkDTO(
                new de.tum.cit.aet.artemis.lecture.dto.CompetencyDTO(competency.id, competency.title), link.weight, link.generatedByAi)
            FROM ProgrammingExercise e
                JOIN e.competencyLinks link
                JOIN link.competency competency
            WHERE e.id = :exerciseId
            """)
    Set<CompetencyLinkDTO> findCompetencyLinksByExerciseId(@Param("exerciseId") long exerciseId);

    /** Only the latest submission and result fields shown in the exercise list. */
    record LatestSubmission(long participationId, Long id, SubmissionType type, Boolean submitted, ZonedDateTime date, String commitHash, boolean buildFailed, Long resultId,
            ZonedDateTime completionDate, Boolean successful, Double score, Boolean rated, AssessmentType assessmentType, Integer correctionRound, Boolean hasComplaint,
            Integer testCaseCount, Integer passedTestCaseCount, Integer codeIssueCount) {

        /**
         * @return the same nested submission as the exercise response, without loading result entities
         */
        public ProgrammingSubmissionWithResultsDTO toDto() {
            var results = resultId == null ? null
                    : List.of(new ResultResponseDTO(resultId, completionDate, successful, score, Boolean.TRUE.equals(rated), null, null, null, assessmentType, correctionRound,
                            hasComplaint, testCaseCount, passedTestCaseCount, codeIssueCount));
            return new ProgrammingSubmissionWithResultsDTO(id, ProgrammingSubmissionWithResultsDTO.SUBMISSION_EXERCISE_TYPE, type, Boolean.TRUE.equals(submitted), date, commitHash,
                    buildFailed, results);
        }
    }

    /**
     * Fetch both participation types together, retaining submissions that have no result yet.
     * Ignore running automatic builds in both joins so a rebuild cannot hide the previous finished result.
     *
     * @param ids the template and solution participation ids
     * @return the latest submission per participation where one exists
     */
    @Query("""
            SELECT s.participation.id, s.id, s.type, s.submitted, s.submissionDate, s.commitHash, s.buildFailed,
                r.id, r.completionDate, r.successful, r.score, r.rated, r.assessmentType, r.correctionRound,
                r.hasComplaint, r.testCaseCount, r.passedTestCaseCount, r.codeIssueCount
            FROM ProgrammingSubmission s
                LEFT JOIN s.results r ON (r.assessmentType IS NULL OR r.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC OR r.completionDate IS NOT NULL)
                LEFT JOIN s.results newer ON newer.id > r.id
                AND (newer.assessmentType IS NULL OR newer.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC OR newer.completionDate IS NOT NULL)
            WHERE newer.id IS NULL
                AND s.id IN (
                    SELECT MAX(submission.id)
                    FROM Submission submission
                    WHERE submission.participation.id IN :ids
                    GROUP BY submission.participation.id
                )
            """)
    List<LatestSubmission> findLatestSubmissions(@Param("ids") Set<Long> ids);

    @EntityGraph(type = LOAD, attributePaths = { "templateParticipations", "solutionParticipations", "auxiliaryRepositories" })
    List<ProgrammingExercise> findAllWithTemplateAndSolutionParticipationAndAuxiliaryRepositoriesByCourseId(long courseId);

    /**
     * The exercise behind a project key, with everything the git request path reads from it.
     * <p>
     * Written as explicit fetches rather than an entity graph because of the last one. Hibernate joins an eager
     * {@code @ManyToOne} of the root entity by itself, which already covers the course, the exercise group and its
     * exam - but not the exam's own course, one hop further out, which an exam exercise then pays as a secondary
     * select on every clone, fetch and push. Naming it here makes the whole lookup a single query.
     *
     * @param projectKey the project key taken from the repository URI
     * @return the matching exercises, which the caller expects to be exactly one
     */
    @Query("""
            SELECT pe
            FROM ProgrammingExercise pe
                LEFT JOIN FETCH pe.course
                LEFT JOIN FETCH pe.exerciseGroup eg
                LEFT JOIN FETCH eg.exam e
                LEFT JOIN FETCH e.course
            WHERE pe.projectKey = :projectKey
            """)
    List<ProgrammingExercise> findWithCourseAndExamByProjectKey(@Param("projectKey") String projectKey);

    /**
     * The id of the course of an exercise, taken from the exercise group when there is one, as {@code Exercise#getCourseViaExerciseGroupOrCourseMember()} does.
     *
     * @param exerciseId the id of the exercise
     * @return the id of the course, or empty if the exercise does not exist
     */
    @Query("""
            SELECT CASE WHEN eg.id IS NOT NULL THEN ec.id ELSE c.id END
            FROM ProgrammingExercise pe
                LEFT JOIN pe.course c
                LEFT JOIN pe.exerciseGroup eg
                LEFT JOIN eg.exam e
                LEFT JOIN e.course ec
            WHERE pe.id = :exerciseId
            """)
    Optional<Long> findCourseIdById(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT e.id, e.title, e.programmingLanguage, e.problemStatement, e.releaseDate, e.dueDate, e.mode, e.exerciseGroup.id
            FROM ProgrammingExercise e
            WHERE e.id = :exerciseId
            """)
    Optional<ProgrammingExerciseChatDTO> findChatMetadataById(@Param("exerciseId") long exerciseId);

    /**
     * The values the git request path needs to authorize a repository access, for one project key.
     * <p>
     * A projection rather than the exercise: this runs on every clone, fetch and push, twice per git operation, and
     * the entity brought its course with it - for an exam exercise the course twice, since it is reachable both
     * directly and through the exercise group's exam. The course is reduced to its id because the role checks read
     * nothing else from it.
     * <p>
     * An exercise names a course or an exercise group, never both: the exam exercise belongs to the course of its exam. The course is therefore taken from the exercise group when
     * there is one, exactly as {@link de.tum.cit.aet.artemis.exercise.domain.Exercise#getCourseViaExerciseGroupOrCourseMember()} takes it. A {@code COALESCE} over the two ids
     * would read the same for every well-formed exercise and authorize against the wrong course for one that broke the rule.
     *
     * @param projectKey the project key taken from the repository URI
     * @return the matching projections, which the caller expects to be exactly one
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.GitRepositoryAccessDTO(
                pe.id,
                CASE WHEN eg.id IS NOT NULL THEN ec.id ELSE c.id END,
                CASE WHEN eg.id IS NOT NULL THEN ec.endDate ELSE c.endDate END,
                pe.mode,
                pe.allowOfflineIde,
                pe.startDate,
                pe.releaseDate,
                pe.dueDate,
                pe.assessmentType,
                e.id,
                e.startDate,
                e.examMode)
            FROM ProgrammingExercise pe
                LEFT JOIN pe.course c
                LEFT JOIN pe.exerciseGroup eg
                LEFT JOIN eg.exam e
                LEFT JOIN e.course ec
            WHERE pe.projectKey = :projectKey
            """)
    List<GitRepositoryAccessDTO> findAccessProjectionByProjectKey(@Param("projectKey") String projectKey);

    /**
     * Reads, in the order of their ids, the programming exercises after the given id that may have repositories to archive: those whose course or exam ended or whose due date
     * passed before the threshold. This is only the first filter, {@code RepositoryArchivePolicy} decides for each repository. The course is taken from the exercise group's
     * exam when there is one, as for the access projection.
     *
     * @param afterId   the id of the last exercise of the previous page, 0 for the first page
     * @param threshold the latest date that has to be past, the current time minus the margin
     * @param pageable  the size of the page
     * @return the exercises of the page
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.ArchiveExerciseDTO(
                pe.id,
                pe.projectKey,
                pe.dueDate,
                CASE WHEN eg.id IS NOT NULL THEN ec.endDate ELSE c.endDate END,
                e.endDate,
                e.examMode)
            FROM ProgrammingExercise pe
                LEFT JOIN pe.course c
                LEFT JOIN pe.exerciseGroup eg
                LEFT JOIN eg.exam e
                LEFT JOIN e.course ec
            WHERE pe.id > :afterId
                AND pe.projectKey IS NOT NULL
                AND (c.endDate < :threshold OR ec.endDate < :threshold OR pe.dueDate < :threshold OR e.endDate < :threshold)
            ORDER BY pe.id
            """)
    List<ArchiveExerciseDTO> findArchiveCandidatesAfter(@Param("afterId") long afterId, @Param("threshold") ZonedDateTime threshold, Pageable pageable);

    /**
     * Reads the archive dates of the programming exercises of a course, including the exercises of its exams.
     *
     * @param courseId the course
     * @return the exercises of the course
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.ArchiveExerciseDTO(
                pe.id,
                pe.projectKey,
                pe.dueDate,
                CASE WHEN eg.id IS NOT NULL THEN ec.endDate ELSE c.endDate END,
                e.endDate,
                e.examMode)
            FROM ProgrammingExercise pe
                LEFT JOIN pe.course c
                LEFT JOIN pe.exerciseGroup eg
                LEFT JOIN eg.exam e
                LEFT JOIN e.course ec
            WHERE (c.id = :courseId OR ec.id = :courseId)
                AND pe.projectKey IS NOT NULL
            """)
    List<ArchiveExerciseDTO> findArchiveExercisesByCourseId(@Param("courseId") long courseId);

    /**
     * Reads the archive dates of one programming exercise.
     *
     * @param exerciseId the exercise
     * @return the exercise, empty if it does not exist or has no project key
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.ArchiveExerciseDTO(
                pe.id,
                pe.projectKey,
                pe.dueDate,
                CASE WHEN eg.id IS NOT NULL THEN ec.endDate ELSE c.endDate END,
                e.endDate,
                e.examMode)
            FROM ProgrammingExercise pe
                LEFT JOIN pe.course c
                LEFT JOIN pe.exerciseGroup eg
                LEFT JOIN eg.exam e
                LEFT JOIN e.course ec
            WHERE pe.id = :exerciseId
                AND pe.projectKey IS NOT NULL
            """)
    Optional<ArchiveExerciseDTO> findArchiveExerciseById(@Param("exerciseId") long exerciseId);

    /**
     * Reads the titles of an exercise and of its course, for messages that name the exercise a user accessed. As for the access projection, the course is taken from the
     * exercise group's exam when there is one.
     *
     * @param exerciseId the exercise
     * @return the titles, or empty if the exercise does not exist
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.ExerciseAndCourseTitlesDTO(
                pe.title,
                CASE WHEN eg.id IS NOT NULL THEN ec.title ELSE c.title END)
            FROM ProgrammingExercise pe
                LEFT JOIN pe.course c
                LEFT JOIN pe.exerciseGroup eg
                LEFT JOIN eg.exam e
                LEFT JOIN e.course ec
            WHERE pe.id = :exerciseId
            """)
    Optional<ExerciseAndCourseTitlesDTO> findExerciseAndCourseTitlesById(@Param("exerciseId") long exerciseId);

    /**
     * Finds a ProgrammingExercise with all data necessary for exercise versioning.
     * Only includes core configuration data, NOT submissions, results, or participation data.
     * <p>
     * The required data spans several independent {@code @OneToMany} collections (testCases, tasks with their
     * test cases, staticCodeAnalysisCategories, auxiliaryRepositories, competencyLinks, categories, gradingCriteria).
     * Fetching the large ones with a single {@code @EntityGraph} produces a Cartesian product: the number of rows the
     * database has to materialize is the product of the collection sizes, so an exercise with a few dozen test cases,
     * as many task-test-case links and a handful of SCA categories already reaches tens of thousands of rows, which
     * Hibernate then de-duplicates in memory. That made this the dominant application slow query.
     * <p>
     * Instead, the large independent collections (testCases, tasks with their test cases, staticCodeAnalysisCategories)
     * are each selected on their own, by the id of the exercise, and put on the base exercise in Java. This avoids the
     * Cartesian product entirely, and the exercise and its course are not read again for every collection. The queries
     * run in one read-only transaction, so that what the collections point back at is found in the session. It is
     * portable across MySQL and PostgreSQL as it only uses standard JPQL.
     *
     * @param exerciseId the id of the exercise to be found
     * @return the programming exercise
     */
    @Transactional(readOnly = true) // ok because it only reads, and the queries share one session so that the exercise and its course are read once
    default Optional<ProgrammingExercise> findForVersioningById(long exerciseId) {
        // Base query loads the exercise, all to-one associations and the small collections whose mutual product stays
        // small (aux repositories, competency links, categories, grading criteria).
        Optional<ProgrammingExercise> exerciseOptional = findForVersioningBaseById(exerciseId);
        if (exerciseOptional.isEmpty()) {
            return exerciseOptional;
        }
        ProgrammingExercise exercise = exerciseOptional.get();
        // Select each large independent collection with a query of its own and put it on the base exercise. Merging in
        // Java keeps every query free of a Cartesian product between independent collections.
        exercise.setTestCases(findTestCasesByExerciseId(exerciseId));
        exercise.setTasks(findTasksWithTestCasesByExerciseId(exerciseId));
        exercise.setStaticCodeAnalysisCategories(findStaticCodeAnalysisCategoriesByExerciseId(exerciseId));
        return Optional.of(exercise);
    }

    /**
     * Loads the complete import source in one persistence context.
     *
     * @param exerciseId protected source exercise
     * @return the initialized source, if it exists
     */
    @Transactional(readOnly = true)
    default Optional<ProgrammingExercise> findForAuthoringImportById(long exerciseId) {
        var source = findForVersioningBaseById(exerciseId);
        if (source.isPresent()) {
            // Import joins a write transaction: initialize managed collections without replacing orphan-removal wrappers.
            findWithTestCasesById(exerciseId);
            findForAuthoringTasksById(exerciseId);
            findForAuthoringStaticCodeAnalysisCategoriesById(exerciseId);
        }
        return source;
    }

    @EntityGraph(type = LOAD, attributePaths = { "tasks", "tasks.testCases" })
    Optional<ProgrammingExercise> findForAuthoringTasksById(long exerciseId);

    @EntityGraph(type = LOAD, attributePaths = "staticCodeAnalysisCategories")
    Optional<ProgrammingExercise> findForAuthoringStaticCodeAnalysisCategoriesById(long exerciseId);

    @EntityGraph(type = LOAD, attributePaths = { "course", "templateParticipations", "solutionParticipations", "auxiliaryRepositories", "competencyLinks.competency", "categories",
            "gradingCriteria" })
    Optional<ProgrammingExercise> findForVersioningBaseById(long exerciseId);

    @Query("""
            SELECT testCase
            FROM ProgrammingExerciseTestCase testCase
            WHERE testCase.exercise.id = :exerciseId
            """)
    Set<ProgrammingExerciseTestCase> findTestCasesByExerciseId(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT DISTINCT task
            FROM ProgrammingExerciseTask task
                LEFT JOIN FETCH task.testCases
            WHERE task.exercise.id = :exerciseId
            """)
    List<ProgrammingExerciseTask> findTasksWithTestCasesByExerciseId(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT category
            FROM StaticCodeAnalysisCategory category
            WHERE category.exercise.id = :exerciseId
            """)
    Set<StaticCodeAnalysisCategory> findStaticCodeAnalysisCategoriesByExerciseId(@Param("exerciseId") long exerciseId);

    /**
     * Finds one programming exercise by its project key.
     *
     * @param projectKey        the project key of the programming exercise.
     * @param withCourseAndExam whether the course and, for an exam exercise, the exam should be read by the same query.
     * @return the programming exercise.
     * @throws EntityNotFoundException if no programming exercise or multiple exercises with the given project key exist.
     */
    default ProgrammingExercise findOneByProjectKeyOrThrow(String projectKey, boolean withCourseAndExam) throws EntityNotFoundException {
        List<ProgrammingExercise> exercises;
        if (withCourseAndExam) {
            exercises = findWithCourseAndExamByProjectKey(projectKey);
        }
        else {
            exercises = findAllByProjectKey(projectKey);
        }
        if (exercises.size() != 1) {
            throw new EntityNotFoundException("No exercise or multiple exercises found for the given project key: " + projectKey);
        }
        return exercises.getFirst();
    }

    /**
     * Get all programming exercise IDs that need to be scheduled based on their own dates (not individual participation dates).
     * This is the first step in an optimized two-query approach.
     *
     * @param now the current time
     * @return Set of exercise IDs that need scheduling based on exercise-level dates
     */
    @Query("""
            SELECT pe.id
            FROM ProgrammingExercise pe
            WHERE pe.releaseDate > :now
                OR pe.buildAndTestStudentSubmissionsAfterDueDate > :now
                OR pe.dueDate > :now
            """)
    Set<Long> findAllExerciseIdsToBeScheduledByExerciseDates(@Param("now") ZonedDateTime now);

    /**
     * Get all programming exercise IDs that have participations with individual due dates in the future.
     * This is used in combination with findAllExerciseIdsToBeScheduledByExerciseDates for complete scheduling.
     *
     * @param now the current time
     * @return Set of exercise IDs with future individual due dates
     */
    @Query("""
            SELECT DISTINCT p.exercise.id
            FROM StudentParticipation p
            WHERE TYPE(p.exercise) = ProgrammingExercise
                AND p.individualDueDate IS NOT NULL
                AND p.individualDueDate > :now
            """)
    Set<Long> findAllExerciseIdsWithIndividualDueDatesAfter(@Param("now") ZonedDateTime now);

    /**
     * Get programming exercises by IDs without fetching participations.
     * Use this for exercises that don't need participation data for scheduling.
     *
     * @param exerciseIds the exercise IDs
     * @return List of programming exercises
     */
    @Query("""
            SELECT pe
            FROM ProgrammingExercise pe
            WHERE pe.id IN :exerciseIds
            """)
    List<ProgrammingExercise> findAllByIdIn(@Param("exerciseIds") Set<Long> exerciseIds);

    /**
     * Get all programming exercises that need to be scheduled: Those must satisfy one of the following requirements:
     * <ul>
     * <li>The release date is in the future</li>
     * <li>The build and test student submissions after due date is in the future</li>
     * <li>The due date is in the future</li>
     * <li>There are participations in the exercise with individual due dates in the future</li>
     * </ul>
     * NOTE: This query can be slow on large datasets (7+ seconds observed) because it eagerly fetches all participations.
     * For better performance, consider using the optimized multi-query approach:
     * 1. Call findAllExerciseIdsToBeScheduledByExerciseDates to get exercises by exercise-level dates
     * 2. Call findAllExerciseIdsWithIndividualDueDatesAfter to get exercises with individual due dates
     * 3. Combine the IDs and load exercises using findAllByIdIn
     * 4. Lazy-load participations only when actually needed for scheduling
     *
     * @param now the current time
     * @return List of the exercises that should be scheduled
     */
    @Query("""
            SELECT DISTINCT pe
            FROM ProgrammingExercise pe
                LEFT JOIN FETCH pe.studentParticipations participation
                LEFT JOIN FETCH participation.team team
                LEFT JOIN FETCH team.students
            WHERE pe.releaseDate > :now
                OR pe.buildAndTestStudentSubmissionsAfterDueDate > :now
                OR pe.dueDate > :now
                OR (participation.individualDueDate IS NOT NULL AND participation.individualDueDate > :now)
            """)
    List<ProgrammingExercise> findAllToBeScheduled(@Param("now") ZonedDateTime now);

    @Query("""
            SELECT DISTINCT pe
            FROM ProgrammingExercise pe
            WHERE pe.course IS NOT NULL
                AND :endDate1 <= pe.course.endDate
                AND pe.course.endDate <= :endDate2
            """)
    List<ProgrammingExercise> findAllByRecentCourseEndDate(@Param("endDate1") ZonedDateTime endDate1, @Param("endDate2") ZonedDateTime endDate2);

    @Query("""
            SELECT DISTINCT pe
            FROM ProgrammingExercise pe
            WHERE pe.exerciseGroup IS NOT NULL
                AND :endDate1 <= pe.exerciseGroup.exam.endDate
                AND pe.exerciseGroup.exam.endDate <= :endDate2
            """)
    List<ProgrammingExercise> findAllByRecentExamEndDate(@Param("endDate1") ZonedDateTime endDate1, @Param("endDate2") ZonedDateTime endDate2);

    @Query("""
            SELECT pe
            FROM ProgrammingExercise pe
                LEFT JOIN FETCH pe.studentParticipations pep
                LEFT JOIN FETCH pep.student
                LEFT JOIN FETCH pep.team t
                LEFT JOIN FETCH t.students
                LEFT JOIN FETCH pep.submissions s
            WHERE pe.id = :exerciseId
            """)
    Optional<ProgrammingExercise> findWithEagerStudentParticipationsStudentAndSubmissionsById(@Param("exerciseId") long exerciseId);

    @EntityGraph(type = LOAD, attributePaths = { "templateParticipations", "solutionParticipations", "studentParticipations.team.students" })
    Optional<ProgrammingExercise> findWithAllParticipationsById(long exerciseId);

    @Query("""
            SELECT pe
            FROM ProgrammingExercise pe
                LEFT JOIN pe.studentParticipations spep
            WHERE spep.id = :participationId
            """)
    Optional<ProgrammingExercise> findByStudentParticipationId(@Param("participationId") long participationId);

    @Query("""
            SELECT pe
            FROM ProgrammingExercise pe
                JOIN pe.templateParticipations p
            WHERE p.id = :participationId
            """)
    Optional<ProgrammingExercise> findByTemplateParticipationId(@Param("participationId") long participationId);

    @Query("""
            SELECT pe
            FROM ProgrammingExercise pe
                JOIN pe.solutionParticipations p
            WHERE p.id = :participationId
            """)
    Optional<ProgrammingExercise> findBySolutionParticipationId(@Param("participationId") long participationId);

    @Query("""
            SELECT pe
            FROM ProgrammingExercise pe
                LEFT JOIN pe.studentParticipations pep
                LEFT JOIN FETCH pe.templateParticipations tp
            WHERE pep.id = :participationId
            """)
    Optional<ProgrammingExercise> findByStudentParticipationIdWithTemplateParticipation(@Param("participationId") long participationId);

    @Query("""
            SELECT p
            FROM ProgrammingExercise p
                LEFT JOIN FETCH p.testCases tc
                LEFT JOIN FETCH p.staticCodeAnalysisCategories
                LEFT JOIN FETCH p.templateParticipations
                LEFT JOIN FETCH p.solutionParticipations
                LEFT JOIN FETCH p.auxiliaryRepositories
                LEFT JOIN FETCH p.categories
            WHERE p.id = :exerciseId
            """)
    Optional<ProgrammingExercise> findByIdWithEagerTestCasesStaticCodeAnalysisCategoriesTemplateAndSolutionParticipationsAndAuxReposAndCategories(
            @Param("exerciseId") long exerciseId);

    @Query("""
            SELECT p
            FROM ProgrammingExercise p
                LEFT JOIN FETCH p.testCases tc
                LEFT JOIN FETCH p.staticCodeAnalysisCategories
                LEFT JOIN FETCH p.templateParticipations
                LEFT JOIN FETCH p.solutionParticipations
                LEFT JOIN FETCH p.auxiliaryRepositories
                LEFT JOIN FETCH p.gradingCriteria
            WHERE p.id = :exerciseId
            """)
    Optional<ProgrammingExercise> findByIdWithEagerTestCasesStaticCodeAnalysisCategoriesAndTemplateAndSolutionParticipationsAndAuxReposAndGradingCriteria(
            @Param("exerciseId") long exerciseId);

    @Query("""
            SELECT p
            FROM ProgrammingExercise p
                LEFT JOIN FETCH p.testCases tc
                LEFT JOIN FETCH p.staticCodeAnalysisCategories
                LEFT JOIN FETCH p.templateParticipations
                LEFT JOIN FETCH p.solutionParticipations
                LEFT JOIN FETCH p.auxiliaryRepositories
                LEFT JOIN FETCH p.gradingCriteria
            WHERE p.id = :exerciseId
            """)
    Optional<ProgrammingExercise> findByIdForImport(@Param("exerciseId") long exerciseId);

    default ProgrammingExercise findByIdForImportElseThrow(long exerciseId) throws EntityNotFoundException {
        return getValueElseThrow(findByIdForImport(exerciseId), exerciseId);
    }

    /**
     * Returns all programming exercises that have a due date after {@code now} and have tests marked with
     * {@link Visibility#AFTER_DUE_DATE} but no buildAndTestStudentSubmissionsAfterDueDate.
     *
     * @param now the time after which the due date of the exercise has to be
     * @return List<ProgrammingExercise> (can be empty)
     */
    @Query("""
            SELECT DISTINCT pe
            FROM ProgrammingExercise pe
                LEFT JOIN pe.testCases tc
            WHERE pe.dueDate > :now
                AND pe.buildAndTestStudentSubmissionsAfterDueDate IS NULL
                AND tc.visibility = de.tum.cit.aet.artemis.assessment.domain.Visibility.AFTER_DUE_DATE
            """)
    List<ProgrammingExercise> findAllByDueDateAfterDateWithTestsAfterDueDateWithoutBuildStudentSubmissionsDate(@Param("now") ZonedDateTime now);

    /**
     * Returns the programming exercises that are part of an exam with an end date after than the provided date.
     * This method also fetches the exercise group and exam.
     *
     * @param dateTime ZonedDatetime object.
     * @return List<ProgrammingExercise> (can be empty)
     */
    @Query("""
            SELECT pe
            FROM ProgrammingExercise pe
                LEFT JOIN FETCH pe.exerciseGroup eg
                LEFT JOIN FETCH eg.exam e
            WHERE e.endDate > :dateTime
            """)
    List<ProgrammingExercise> findAllWithEagerExamByExamEndDateAfterDate(@Param("dateTime") ZonedDateTime dateTime);

    /**
     * Returns the programming exercise with its course eagerly fetched, both directly ({@code course}) and via the exam path ({@code exerciseGroup → exam → course}), so that
     * callers can resolve the course via {@code getCourseViaExerciseGroupOrCourseMember} outside a Hibernate session (open-session-in-view is disabled).
     *
     * @param exerciseId the id of the programming exercise to load
     * @return the programming exercise with its course and exam eagerly loaded (empty if the exercise does not exist)
     */
    @Query("""
            SELECT pe
            FROM ProgrammingExercise pe
                LEFT JOIN FETCH pe.course
                LEFT JOIN FETCH pe.exerciseGroup eg
                LEFT JOIN FETCH eg.exam e
                LEFT JOIN FETCH e.course
            WHERE pe.id = :exerciseId
            """)
    Optional<ProgrammingExercise> findWithEagerCourseAndExamById(@Param("exerciseId") long exerciseId);

    /** What a list of generation runs shows of an exercise and needs to check the access to it. */
    record ExerciseTitleAndCourse(long exerciseId, String title, long courseId) {
    }

    /**
     * Resolves authorization-relevant destinations for a bounded history page in one query.
     *
     * @param exerciseIds destination ids
     * @return the titles of the exercises with the course that owns each of them, directly or through its exam
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository$ExerciseTitleAndCourse(pe.id, pe.title, COALESCE(pe.course.id, e.course.id))
            FROM ProgrammingExercise pe
                LEFT JOIN pe.exerciseGroup eg
                LEFT JOIN eg.exam e
            WHERE pe.id IN :exerciseIds
            """)
    List<ExerciseTitleAndCourse> findTitlesAndCoursesByIdIn(@Param("exerciseIds") Set<Long> exerciseIds);

    /**
     * In distinction to other exercise types, students can have multiple submissions in a programming exercise.
     * We therefore have to check here that a submission exists, that was submitted before the due date.
     * Should be used for exam dashboard to ignore test run submissions.
     *
     * @param exerciseId the exercise id we are interested in
     * @return the number of distinct submissions belonging to the exercise id
     */
    @Query("""
            SELECT COUNT (DISTINCT p)
            FROM ProgrammingExerciseStudentParticipation p
                JOIN p.submissions s
            WHERE p.exercise.id = :exerciseId
                AND p.testRun = FALSE
                AND s.submitted = TRUE
            """)
    long countSubmissionsByExerciseIdSubmittedIgnoreTestRunSubmissions(@Param("exerciseId") long exerciseId);

    /**
     * In distinction to other exercise types, students can have multiple submissions in a programming exercise.
     * We therefore have to check here that a submission exists, that was submitted before the due date.
     * Should be used for exam dashboard to ignore test run submissions.
     *
     * @param exerciseIds the exercise ids we are interested in
     * @return list of exercises with the count of distinct submissions belonging to the exercise id
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.assessment.dto.dashboard.ExerciseMapEntryDTO(
                p.exercise.id,
                count(DISTINCT p)
            )
            FROM ProgrammingExerciseStudentParticipation p
                JOIN p.submissions s
            WHERE p.exercise.id IN :exerciseIds
                AND p.testRun = FALSE
                AND s.submitted = TRUE
            GROUP BY p.exercise.id
            """)
    List<ExerciseMapEntryDTO> countSubmissionsByExerciseIdsSubmittedIgnoreTestRun(@Param("exerciseIds") Set<Long> exerciseIds);

    /**
     * Programming assessments count distinct participations with a completed assessment on a submitted build.
     * Unlike other course exercises, the rated flag and submission date do not restrict this count.
     *
     * @param exerciseIds programming exercises to include
     * @return counts by exercise, omitting exercises with no assessments
     */
    @Query("""
            SELECT p.exercise.id, COUNT(DISTINCT p.id)
            FROM ProgrammingExerciseStudentParticipation p
                JOIN p.submissions s
                JOIN s.results r
            WHERE p.exercise.id IN :exerciseIds
                AND p.testRun = FALSE
                AND s.submitted = TRUE
                AND r.assessor IS NOT NULL
                AND r.completionDate IS NOT NULL
            GROUP BY p.exercise.id
            """)
    List<ExerciseMapEntryDTO> countSubmittedAssessmentsByExercise(@Param("exerciseIds") Set<Long> exerciseIds);

    @Query("""
            SELECT COUNT (DISTINCT p)
            FROM ProgrammingExerciseStudentParticipation p
                LEFT JOIN p.submissions s
                LEFT JOIN s.results r
            WHERE p.exercise.id IN :exerciseIds
                AND p.testRun = FALSE
                AND r.submission.submitted = TRUE
                AND r.assessor IS NOT NULL
                AND r.completionDate IS NOT NULL
            """)
    long countAssessmentsByExerciseIdsSubmittedIgnoreTestRunSubmissions(@Param("exerciseIds") Set<Long> exerciseIds);

    /**
     * In distinction to other exercise types, students can have multiple submissions in a programming exercise.
     * We therefore have to check here if any submission of the student was submitted before the due date.
     *
     * @param exerciseIds the exercise ids to count the submissions for
     * @return the number of the latest submissions belonging to a participation belonging to the exam id, which have the submitted flag set to true and the submission date before
     *         the exercise due date, or no exercise due date at all (only exercises with manual or semi-automatic correction are considered)
     */
    @Query("""
            SELECT COUNT (DISTINCT p)
            FROM ProgrammingExerciseStudentParticipation p
                JOIN p.submissions s
            WHERE p.exercise.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC
                AND p.exercise.id IN :exerciseIds
            """)
    long countSubmissionsByExerciseIdsSubmitted(@Param("exerciseIds") Collection<Long> exerciseIds);

    /**
     * In distinction to other exercise types, students can have multiple submissions in a programming exercise.
     * We therefore have to check here if any submission of the student was submitted before the due date.
     *
     * @param exerciseIds the exercise ids of the course we are interested in
     * @return the number of submissions belonging to the course id, which have the submitted flag set to true (only exercises with manual or semi-automatic correction are
     *         considered)
     */
    @Query("""
            SELECT COUNT (DISTINCT p)
            FROM ProgrammingExerciseStudentParticipation p
                JOIN p.submissions s
            WHERE p.exercise.assessmentType <> de.tum.cit.aet.artemis.assessment.domain.AssessmentType.AUTOMATIC
                AND p.exercise.id IN :exerciseIds
                AND p.testRun = FALSE
                AND s.submitted = TRUE
            """)
    long countAllSubmissionsByExerciseIdsSubmitted(@Param("exerciseIds") Set<Long> exerciseIds);

    @Query("""
            SELECT COUNT(p)
            FROM ProgrammingExerciseStudentParticipation p
            WHERE p.exercise.id = :exerciseId
            """)
    long countStudentParticipationsByExerciseId(@Param("exerciseId") long exerciseId);

    long countByShortNameAndCourse(String shortName, Course course);

    long countByTitleAndCourse(String shortName, Course course);

    long countByShortNameAndExerciseGroupExamCourse(String shortName, Course course);

    long countByTitleAndExerciseGroupExamCourse(String shortName, Course course);

    /**
     * Counts the exercises already using a project key. The project key is derived from the course and exercise short names and identifies the exercise's projects and
     * repositories instance-wide, so this is the instance-wide counterpart to the course-scoped short-name checks above.
     *
     * @param projectKey the project key to look for, in the upper-case form {@link ProgrammingExercise#generateAndSetProjectKey()} produces
     * @return how many programming exercises already carry that project key
     */
    long countByProjectKey(String projectKey);

    /**
     * Finds the branch for the given exercise id.
     *
     * @param exerciseId the exercise id to find the branch for
     * @return the branch name, potentially null if no branch is set or if the exercise does not exist
     */
    @Nullable
    @Query("""
            SELECT DISTINCT b.branch
            FROM ProgrammingExerciseBuildConfig b
            WHERE b.programmingExercise.id = :exerciseId
            """)
    String findBranchByExerciseId(@Param("exerciseId") long exerciseId);

    /**
     * Find a programming exercise by its id, with grading criteria loaded, and throw an EntityNotFoundException if it cannot be found
     *
     * @param exerciseId of the programming exercise.
     * @return The programming exercise related to the given id
     */
    @Query("""
            SELECT DISTINCT e
            FROM ProgrammingExercise e
                LEFT JOIN FETCH e.gradingCriteria
            WHERE e.id = :exerciseId
            """)
    Optional<ProgrammingExercise> findByIdWithGradingCriteria(@Param("exerciseId") long exerciseId);

    @Query("""
            SELECT e
            FROM ProgrammingExercise e
                LEFT JOIN FETCH e.competencyLinks
            WHERE e.title = :title
                AND e.course.id = :courseId
            """)
    Optional<ProgrammingExercise> findWithCompetenciesByTitleAndCourseId(@Param("title") String title, @Param("courseId") long courseId);

    @Query("""
            SELECT e
            FROM ProgrammingExercise e
                LEFT JOIN FETCH e.competencyLinks
            WHERE e.shortName = :shortName
                AND e.course.id = :courseId
            """)
    Optional<ProgrammingExercise> findByShortNameAndCourseIdWithCompetencies(@Param("shortName") String shortName, @Param("courseId") long courseId);

    default ProgrammingExercise findByIdWithGradingCriteriaElseThrow(long exerciseId) {
        return getValueElseThrow(findByIdWithGradingCriteria(exerciseId), exerciseId);
    }

    /**
     * Find a programming exercise with auxiliary repositories by its id and throw an EntityNotFoundException if it cannot be found
     *
     * @param programmingExerciseId of the programming exercise.
     * @return The programming exercise related to the given id
     */
    @NonNull
    default ProgrammingExercise findByIdWithAuxiliaryRepositoriesElseThrow(long programmingExerciseId) throws EntityNotFoundException {
        return getValueElseThrow(findWithAuxiliaryRepositoriesById(programmingExerciseId), programmingExerciseId);
    }

    /**
     * Find a programming exercise with auxiliary repositories and competencies by its id and throw an {@link EntityNotFoundException} if it cannot be found
     *
     * @param programmingExerciseId of the programming exercise.
     * @return The programming exercise related to the given id
     */
    @NonNull
    default ProgrammingExercise findForUpdateByIdElseThrow(long programmingExerciseId) throws EntityNotFoundException {
        return getValueElseThrow(findForUpdateById(programmingExerciseId), programmingExerciseId);
    }

    /**
     * Find a programming exercise by its id, including template and solution but without results.
     * TODO: we should remove this method later on and use 'findByIdWithTemplateAndSolutionParticipationCategoriesElseThrow' in all places,
     * they have same functionality.
     *
     * @param programmingExerciseId of the programming exercise.
     * @return The programming exercise related to the given id
     * @throws EntityNotFoundException the programming exercise could not be found.
     */
    @NonNull
    // TODO: rename, this method does more than it promises
    default ProgrammingExercise findByIdWithTemplateAndSolutionParticipationElseThrow(long programmingExerciseId) throws EntityNotFoundException {
        return getValueElseThrow(findWithTemplateAndSolutionParticipationCategoriesById(programmingExerciseId), programmingExerciseId);
    }

    /**
     * Find a programming exercise by its id, including its template participation.
     *
     * @param programmingExerciseId of the programming exercise.
     * @return The programming exercise related to the given id
     * @throws EntityNotFoundException the programming exercise could not be found.
     */
    @NonNull
    default ProgrammingExercise findByIdWithTemplateParticipationElseThrow(long programmingExerciseId) throws EntityNotFoundException {
        return getValueElseThrow(findWithTemplateParticipationById(programmingExerciseId), programmingExerciseId);
    }

    /**
     * Find a programming exercise by its id, including auxiliary repositories, template and solution participation and
     * their latest results.
     *
     * @param programmingExerciseId of the programming exercise.
     * @return The programming exercise related to the given id
     * @throws EntityNotFoundException the programming exercise could not be found.
     */
    @NonNull
    default ProgrammingExercise findByIdWithTemplateAndSolutionParticipationAndAuxiliaryRepositoriesElseThrow(long programmingExerciseId) throws EntityNotFoundException {
        return getValueElseThrow(findWithTemplateAndSolutionParticipationAndAuxiliaryRepositoriesById(programmingExerciseId), programmingExerciseId);
    }

    /**
     * Find a programming exercise by its id, including auxiliary repositories, template and solution participation and
     * their latest results.
     *
     * @param programmingExerciseId of the programming exercise.
     * @return The programming exercise related to the given id
     * @throws EntityNotFoundException the programming exercise could not be found.
     */
    @NonNull
    default ProgrammingExercise findWithTemplateAndSolutionParticipationAndAuxiliaryRepositoriesElseThrow(long programmingExerciseId) throws EntityNotFoundException {
        Optional<ProgrammingExercise> programmingExercise = findWithTemplateAndSolutionParticipationAndAuxiliaryRepositoriesById(programmingExerciseId);
        return getValueElseThrow(programmingExercise, programmingExerciseId);
    }

    /**
     * Find a programming exercise by its id, with eagerly loaded template and solution participation and auxiliary repositories
     *
     * @param programmingExerciseId of the programming exercise.
     * @return The programming exercise related to the given id
     * @throws EntityNotFoundException the programming exercise could not be found.
     */
    @NonNull
    default ProgrammingExercise findByIdWithStudentParticipationsAndSubmissionsElseThrow(long programmingExerciseId) throws EntityNotFoundException {
        return getValueElseThrow(findWithEagerStudentParticipationsStudentAndSubmissionsById(programmingExerciseId), programmingExerciseId);
    }

    /**
     * @param exerciseId the exercise we are interested in
     * @return the number of programming submissions which should be assessed
     *         We don't need to check for the submission date, because students cannot participate in programming exercises with manual assessment after their due date
     */
    default long countSubmissionsByExerciseIdSubmitted(long exerciseId) {
        return countSubmissionsByExerciseIdSubmittedIgnoreTestRunSubmissions(exerciseId);
    }

    /**
     * @param exerciseId the exercise we are interested in
     * @return the number of assessed programming submissions
     *         We don't need to check for the submission date, because students cannot participate in programming exercises with manual assessment after their due date
     */
    default long countAssessmentsByExerciseIdSubmitted(long exerciseId) {
        return countSubmittedAssessmentsByExercise(Set.of(exerciseId)).stream().mapToLong(ExerciseMapEntryDTO::value).sum();
    }

    /**
     * Find a programming exercise by its id, with eagerly loaded template and solution participation, team assignment config and categories
     *
     * @param programmingExerciseId of the programming exercise.
     * @return The programming exercise related to the given id
     * @throws EntityNotFoundException the programming exercise could not be found.
     */
    @NonNull
    default ProgrammingExercise findByIdWithTemplateAndSolutionParticipationCategoriesElseThrow(long programmingExerciseId) throws EntityNotFoundException {
        return getValueElseThrow(findWithTemplateAndSolutionParticipationCategoriesById(programmingExerciseId), programmingExerciseId);
    }

    @NonNull
    default ProgrammingExercise findByIdWithTemplateAndSolutionParticipationCategoriesAndCompetenciesElseThrow(long programmingExerciseId) throws EntityNotFoundException {
        return getValueElseThrow(findWithTemplateAndSolutionParticipationCategoriesAndCompetenciesById(programmingExerciseId), programmingExerciseId);
    }

    /**
     * Finds a programming exercise by its id with the complete creation graph initialized, see
     * {@link #findForCreationById}, or throws if it does not exist. This is used to return a fully initialized exercise
     * after creation or import, both of which run without an open session and would otherwise expose uninitialized
     * proxies.
     *
     * @param programmingExerciseId of the programming exercise.
     * @return The programming exercise related to the given id
     * @throws EntityNotFoundException the programming exercise could not be found.
     */
    @NonNull
    default ProgrammingExercise findForCreationByIdElseThrow(long programmingExerciseId) throws EntityNotFoundException {
        return getValueElseThrow(findForCreationById(programmingExerciseId), programmingExerciseId);
    }

    /**
     * Stores the test repository of a new exercise without merging and reloading its entire graph. The project key and
     * auxiliary URLs are already stored by the initial insert, and the base participations name the exercise themselves.
     *
     * @param exercise the newly stored exercise with its initialized repository metadata
     */
    @Modifying
    @Transactional // ok because of the modifying query
    @Query("""
            UPDATE ProgrammingExercise exercise
            SET exercise.testRepositoryUri = :#{#exercise.testRepositoryUri}
            WHERE exercise.id = :#{#exercise.id}
            """)
    void updateRepositoryMetadataForCreation(@Param("exercise") ProgrammingExercise exercise);

    /**
     * Attach new links to the managed collection after the exercise has an ID. Cascade persist can insert
     * them directly without merging the detached exercise and looking up every composite key.
     *
     * @param exerciseId the newly created exercise
     * @param links      the resolved links to persist
     */
    @Transactional
    default void addLinksToNewExercise(long exerciseId, Set<CompetencyExerciseLink> links) {
        var exercise = getValueElseThrow(findForCreationCompetencyLinksById(exerciseId), exerciseId);
        for (var link : links) {
            link.setExercise(exercise);
            exercise.getCompetencyLinks().add(link);
        }
    }

    /**
     * Saves the given programming exercise to the database.
     * <p>
     * When saving a programming exercise Hibernates returns an exercise with references to proxy objects.
     * Thus, we need to load the objects referenced by the programming exercise again.
     *
     * @param exercise The programming exercise that should be saved.
     * @return The saved programming exercise.
     */
    default ProgrammingExercise saveForCreation(ProgrammingExercise exercise) {
        this.saveAndFlush(exercise);
        return this.findForCreationByIdElseThrow(exercise.getId());
    }

    /**
     * Retrieves the associated ProgrammingExercise for a given ProgrammingExerciseParticipation.
     * If the ProgrammingExercise is not already loaded, it is fetched from the database and linked
     * to the specified participation. This method handles different types of participation
     * (template, solution, student) to optimize database queries and avoid performance bottlenecks.
     *
     * @param participation the programming exercise participation object; must not be null
     * @return the linked ProgrammingExercise, or null if not found or the participation is not initialized
     */
    @Nullable
    default ProgrammingExercise getProgrammingExerciseFromParticipation(ProgrammingExerciseParticipation participation) {
        // Note: if this participation was retrieved as Participation (abstract super class) from the database, the programming exercise might not be correctly initialized
        if (participation.getProgrammingExercise() == null || !Hibernate.isInitialized(participation.getProgrammingExercise())) {
            // Find the programming exercise for the given participation
            // NOTE: we use different methods to find the programming exercise based on the participation type on purpose to avoid slow database queries
            long participationId = participation.getId();
            Optional<ProgrammingExercise> optionalProgrammingExercise = switch (participation) {
                case TemplateProgrammingExerciseParticipation ignored -> findByTemplateParticipationId(participationId);
                case SolutionProgrammingExerciseParticipation ignored -> findBySolutionParticipationId(participationId);
                case ProgrammingExerciseStudentParticipation ignored -> findByStudentParticipationId(participationId);
                default -> Optional.empty();
            };
            if (optionalProgrammingExercise.isEmpty()) {
                return null;
            }
            participation.setProgrammingExercise(optionalProgrammingExercise.get());
        }
        return participation.getProgrammingExercise();
    }

    /**
     * Retrieve the programming exercise from a programming exercise participation.
     *
     * @param participation The programming exercise participation for which to retrieve the programming exercise.
     * @return The programming exercise of the provided participation.
     */
    @NonNull
    default ProgrammingExercise getProgrammingExerciseFromParticipationElseThrow(ProgrammingExerciseParticipation participation) {
        ProgrammingExercise programmingExercise = getProgrammingExerciseFromParticipation(participation);
        if (programmingExercise == null) {
            throw new EntityNotFoundException("No programming exercise found for the participation with id " + participation.getId());
        }
        return programmingExercise;
    }

    /**
     * Validate the programming exercise title.
     * 1. Check presence and length of exercise title
     * 2. Find forbidden patterns in exercise title
     *
     * @param programmingExercise Programming exercise to be validated
     * @param course              Course of the programming exercise
     */
    default void validateTitle(ProgrammingExercise programmingExercise, Course course) {
        // Check if exercise title is set
        if (programmingExercise.getTitle() == null || programmingExercise.getTitle().length() < 3) {
            throw new BadRequestAlertException("The title of the programming exercise is too short", "Exercise", "programmingExerciseTitleInvalid");
        }

        // Check if the exercise title matches regex
        Matcher titleMatcher = TITLE_NAME_PATTERN.matcher(programmingExercise.getTitle());
        if (!titleMatcher.matches()) {
            throw new BadRequestAlertException("The title is invalid", "Exercise", "titleInvalid");
        }

        // Check that the exercise title is unique among all programming exercises in the course, otherwise the corresponding project in the VCS system cannot be generated
        long numberOfProgrammingExercisesWithSameTitle = countByTitleAndCourse(programmingExercise.getTitle(), course)
                + countByTitleAndExerciseGroupExamCourse(programmingExercise.getTitle(), course);
        if (numberOfProgrammingExercisesWithSameTitle > 0) {
            throw new BadRequestAlertException("A programming exercise with the same title already exists. Please choose a different title.", "Exercise", "titleAlreadyExists");
        }
    }

    /**
     * Validates the course and programming exercise short name.
     * 1. Check presence and length of exercise short name
     * 2. Check presence and length of course short name
     * 3. Find forbidden patterns in exercise short name
     * 4. Check that the short name doesn't already exist withing course or exam exercises
     *
     * @param programmingExercise Programming exercise to be validated
     * @param course              Course of the programming exercise
     */
    default void validateCourseAndExerciseShortName(ProgrammingExercise programmingExercise, Course course) {
        // Check if exercise shortname is set
        if (programmingExercise.getShortName() == null || programmingExercise.getShortName().length() < 3) {
            throw new BadRequestAlertException("The shortname of the programming exercise is not set or too short", "Exercise", "programmingExerciseShortnameInvalid");
        }

        // Check if the course shortname is set
        if (course.getShortName() == null || course.getShortName().length() < 3) {
            throw new BadRequestAlertException("The shortname of the course is not set or too short", "Exercise", "courseShortnameInvalid");
        }

        // Check if exercise shortname matches regex
        Matcher shortNameMatcher = SHORT_NAME_PATTERN.matcher(programmingExercise.getShortName());
        if (!shortNameMatcher.matches()) {
            throw new BadRequestAlertException("The shortname is invalid", "Exercise", "shortnameInvalid");
        }

        // Programming exercise short names are immutable after creation, so this check only applies to newly created or imported exercises.
        // It guards against student repository URLs exceeding the participation.repository_url column / NAME_MAX limits.
        if (programmingExercise.getShortName().length() > PROGRAMMING_EXERCISE_SHORT_NAME_MAX_LENGTH) {
            throw new BadRequestAlertException("The shortname must not exceed " + PROGRAMMING_EXERCISE_SHORT_NAME_MAX_LENGTH + " characters", "Exercise",
                    "programmingExerciseShortnameTooLong");
        }

        // NOTE: we have to cover two cases here: exercises directly stored in the course and exercises indirectly stored in the course (exercise -> exerciseGroup -> exam ->
        // course)
        long numberOfProgrammingExercisesWithSameShortName = countByShortNameAndCourse(programmingExercise.getShortName(), course)
                + countByShortNameAndExerciseGroupExamCourse(programmingExercise.getShortName(), course);
        if (numberOfProgrammingExercisesWithSameShortName > 0) {
            throw new BadRequestAlertException("A programming exercise with the same short name already exists. Please choose a different short name.", "Exercise",
                    "shortnameAlreadyExists");
        }
    }

    /**
     * Validate the general course settings.
     * 1. Validate the title
     * 2. Validate the course and programming exercise short name.
     *
     * @param programmingExercise Programming exercise to be validated
     * @param course              Course of the programming exercise
     */
    default void validateCourseSettings(ProgrammingExercise programmingExercise, Course course) {
        validateTitle(programmingExercise, course);
        validateCourseAndExerciseShortName(programmingExercise, course);
    }

    /**
     * Find the names of a programming exercise by its id.
     * This method returns a DTO containing the short name of the programming exercise and the short name of the course.
     * We need the left join as otherwise an implicit inner join is performed due to the COALESCE function filtering out
     * programming exercises where not both a course and an exercise group are set, which implies all are filtered out.
     *
     * @param programmingExerciseId the id of the programming exercise
     * @return a DTO containing the short name of the programming exercise and the short name of the course
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseNamesDTO(
                p.shortName,
                COALESCE(c.shortName, ec.shortName))
            FROM ProgrammingExercise p
                LEFT JOIN p.course c
                LEFT JOIN p.exerciseGroup eg
                LEFT JOIN eg.exam  e
                LEFT JOIN e.course ec
            WHERE p.id = :programmingExerciseId
            """)
    ProgrammingExerciseNamesDTO findNames(@Param("programmingExerciseId") long programmingExerciseId);

    /**
     * Resolve the exercise and owning course metadata for Deimos manual exercise-scope runs.
     * Supports both regular course exercises and exam exercises.
     * <p>
     * Both course values are taken from the same branch, so they always describe one course: an exam exercise is owned by the course of its exam, and a row that named both
     * would otherwise pair that course's id with the other course's title.
     *
     * @param exerciseId the id of the programming exercise
     * @return projection containing exercise and course metadata
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.deimos.dto.DeimosExerciseScopeInfoDTO(
                p.title,
                CASE WHEN eg.id IS NOT NULL THEN ec.id ELSE c.id END,
                CASE WHEN eg.id IS NOT NULL THEN ec.title ELSE c.title END)
            FROM ProgrammingExercise p
                LEFT JOIN p.course c
                LEFT JOIN p.exerciseGroup eg
                LEFT JOIN eg.exam e
                LEFT JOIN e.course ec
            WHERE p.id = :exerciseId
            """)
    Optional<DeimosExerciseScopeInfoDTO> findDeimosExerciseScopeInfoById(@Param("exerciseId") long exerciseId);

    /**
     * Resolve all reported exercises in a single query, excluding exercises deleted or moved out of the course during analysis.
     *
     * @param courseId    the course receiving the report
     * @param exerciseIds the exercise ids with findings
     * @return route segments for each exercise that still belongs to the course
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.deimos.dto.DeimosExerciseRouteDTO(p.id, e.id, eg.id)
            FROM ProgrammingExercise p
                LEFT JOIN p.course c
                LEFT JOIN p.exerciseGroup eg
                LEFT JOIN eg.exam e
            WHERE p.id IN :exerciseIds
                AND (CASE WHEN eg.id IS NOT NULL THEN e.course.id ELSE c.id END) = :courseId
            """)
    List<DeimosExerciseRouteDTO> findDeimosExerciseRoutes(@Param("courseId") long courseId, @Param("exerciseIds") Set<Long> exerciseIds);

    /**
     * Find a programming exercise by its id and throw an Exception if it cannot be found
     *
     * @param programmingExerciseId of the programming exercise.
     * @return The programming exercise related to the given id
     */
    default ProgrammingExercise findByIdElseThrow(long programmingExerciseId) {
        return getValueElseThrow(findById(programmingExerciseId));
    }

    /**
     * Find a programming exercise by its id, including its test cases, and throw an Exception if it cannot be found.
     *
     * @param exerciseId of the programming exercise.
     * @return The programming exercise with the associated test cases related to the given id.
     * @throws EntityNotFoundException if the programming exercise with the given id cannot be found.
     */
    default ProgrammingExercise findWithTestCasesByIdElseThrow(Long exerciseId) {
        return getArbitraryValueElseThrow(findWithTestCasesById(exerciseId), Long.toString(exerciseId));
    }

    @EntityGraph(type = LOAD, attributePaths = { "templateParticipations", "solutionParticipations", "categories", "auxiliaryRepositories", "exerciseGroup.exam.course" })
    List<ProgrammingExercise> findForExamPreparationByIdIn(Collection<Long> exerciseIds);
}
