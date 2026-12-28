package de.tum.cit.aet.artemis.atlas.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.io.IOException;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.util.function.ThrowingBiFunction;

import de.tum.cit.aet.artemis.assessment.domain.GradingCriterion;
import de.tum.cit.aet.artemis.assessment.repository.GradingCriterionRepository;
import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyExerciseLink;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyLectureUnitLink;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyImportOptionsDTO;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyExerciseLinkRepository;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyLectureUnitLinkRepository;
import de.tum.cit.aet.artemis.atlas.repository.CourseCompetencyRepository;
import de.tum.cit.aet.artemis.atlas.service.competency.CompetencyWithTailRelation;
import de.tum.cit.aet.artemis.core.exception.ApiProfileNotPresentException;
import de.tum.cit.aet.artemis.core.exception.NoUniqueQueryException;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseSettingsDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseConfigurationService;
import de.tum.cit.aet.artemis.fileupload.api.FileUploadImportApi;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.lecture.api.LectureImportApi;
import de.tum.cit.aet.artemis.lecture.api.LectureRepositoryApi;
import de.tum.cit.aet.artemis.lecture.api.LectureUnitApi;
import de.tum.cit.aet.artemis.lecture.api.LectureUnitRepositoryApi;
import de.tum.cit.aet.artemis.lecture.config.LectureApiNotPresentException;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;
import de.tum.cit.aet.artemis.modeling.api.ModelingExerciseImportApi;
import de.tum.cit.aet.artemis.modeling.config.ModelingApiNotPresentException;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.submissionpolicy.SubmissionPolicy;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseTaskRepository;
import de.tum.cit.aet.artemis.programming.repository.SubmissionPolicyRepository;
import de.tum.cit.aet.artemis.programming.service.ProgrammingExerciseImportService;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.repository.QuizExerciseRepository;
import de.tum.cit.aet.artemis.quiz.service.QuizExerciseImportService;
import de.tum.cit.aet.artemis.text.api.TextExerciseImportApi;
import de.tum.cit.aet.artemis.text.config.TextApiNotPresentException;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

/**
 * Service for importing learning objects related to competencies.
 */
@Conditional(AtlasEnabled.class)
@Lazy
@Service
public class LearningObjectImportService {

    private static final Logger log = LoggerFactory.getLogger(LearningObjectImportService.class);

    private final ExerciseRepository exerciseRepository;

    private final ProgrammingExerciseRepository programmingExerciseRepository;

    private final ExerciseConfigurationService exerciseConfigurationService;

    private final ProgrammingExerciseImportService programmingExerciseImportService;

    private final Optional<FileUploadImportApi> fileUploadImportApi;

    private final Optional<ModelingExerciseImportApi> modelingExerciseImportApi;

    private final Optional<TextExerciseImportApi> textExerciseImportApi;

    private final QuizExerciseRepository quizExerciseRepository;

    private final QuizExerciseImportService quizExerciseImportService;

    private final Optional<LectureRepositoryApi> lectureRepositoryApi;

    private final Optional<LectureUnitRepositoryApi> lectureUnitRepositoryApi;

    private final Optional<LectureUnitApi> lectureUnitApi;

    private final Optional<LectureImportApi> lectureImportApi;

    private final CourseCompetencyRepository courseCompetencyRepository;

    private final ProgrammingExerciseTaskRepository programmingExerciseTaskRepository;

    private final GradingCriterionRepository gradingCriterionRepository;

    private final CompetencyExerciseLinkRepository competencyExerciseLinkRepository;

    private final CompetencyLectureUnitLinkRepository competencyLectureUnitLinkRepository;

    private final SubmissionPolicyRepository submissionPolicyRepository;

    public LearningObjectImportService(ExerciseRepository exerciseRepository, ProgrammingExerciseRepository programmingExerciseRepository,
            ProgrammingExerciseImportService programmingExerciseImportService, Optional<FileUploadImportApi> fileUploadImportApi,
            Optional<ModelingExerciseImportApi> modelingExerciseImportApi, Optional<TextExerciseImportApi> textExerciseImportApi, QuizExerciseRepository quizExerciseRepository,
            QuizExerciseImportService quizExerciseImportService, Optional<LectureRepositoryApi> lectureRepositoryApi, Optional<LectureUnitRepositoryApi> lectureUnitRepositoryApi,
            Optional<LectureUnitApi> lectureUnitApi, Optional<LectureImportApi> lectureImportApi, CourseCompetencyRepository courseCompetencyRepository,
            ProgrammingExerciseTaskRepository programmingExerciseTaskRepository, GradingCriterionRepository gradingCriterionRepository,
            CompetencyExerciseLinkRepository competencyExerciseLinkRepository, CompetencyLectureUnitLinkRepository competencyLectureUnitLinkRepository,
            ExerciseConfigurationService exerciseConfigurationService, SubmissionPolicyRepository submissionPolicyRepository) {
        this.exerciseRepository = exerciseRepository;
        this.exerciseConfigurationService = exerciseConfigurationService;
        this.programmingExerciseRepository = programmingExerciseRepository;
        this.programmingExerciseImportService = programmingExerciseImportService;
        this.fileUploadImportApi = fileUploadImportApi;
        this.modelingExerciseImportApi = modelingExerciseImportApi;
        this.textExerciseImportApi = textExerciseImportApi;
        this.quizExerciseRepository = quizExerciseRepository;
        this.quizExerciseImportService = quizExerciseImportService;
        this.lectureRepositoryApi = lectureRepositoryApi;
        this.lectureUnitRepositoryApi = lectureUnitRepositoryApi;
        this.lectureUnitApi = lectureUnitApi;
        this.lectureImportApi = lectureImportApi;
        this.courseCompetencyRepository = courseCompetencyRepository;
        this.programmingExerciseTaskRepository = programmingExerciseTaskRepository;
        this.gradingCriterionRepository = gradingCriterionRepository;
        this.competencyExerciseLinkRepository = competencyExerciseLinkRepository;
        this.competencyLectureUnitLinkRepository = competencyLectureUnitLinkRepository;
        this.submissionPolicyRepository = submissionPolicyRepository;
    }

    /**
     * Imports the related learning objects from the source course competencies into the course to import into and links them to the imported competencies.
     *
     * @param sourceCourseCompetencies The source course competencies to import from.
     * @param idToImportedCompetency   A map from the source competency IDs to the imported competencies.
     * @param courseToImportInto       The course to import the learning objects into.
     * @param importOptions            The import options.
     */
    public void importRelatedLearningObjects(Collection<? extends CourseCompetency> sourceCourseCompetencies, Map<Long, CompetencyWithTailRelation> idToImportedCompetency,
            Course courseToImportInto, CompetencyImportOptionsDTO importOptions) {
        Set<CourseCompetency> importedCourseCompetencies = idToImportedCompetency.values().stream().map(CompetencyWithTailRelation::competency).collect(Collectors.toSet());

        Set<Exercise> importedExercises = new HashSet<>();
        if (importOptions.importExercises()) {
            importOrLoadExercises(sourceCourseCompetencies, idToImportedCompetency, courseToImportInto, importedExercises);
        }
        Map<String, Lecture> titleToImportedLectures = new HashMap<>();
        Set<LectureUnit> importedLectureUnits = new HashSet<>();
        if (importOptions.importLectures()) {
            importOrLoadLectureUnits(sourceCourseCompetencies, idToImportedCompetency, courseToImportInto, titleToImportedLectures, importedLectureUnits);
        }
        Set<Lecture> importedLectures = new HashSet<>(titleToImportedLectures.values());

        if (importOptions.referenceDate().isPresent()) {
            setAllDates(importedExercises, importedLectures, importedLectureUnits, importedCourseCompetencies, importOptions.referenceDate().get(), importOptions.isReleaseDate());
        }

        courseCompetencyRepository.saveAll(importedCourseCompetencies);
        exerciseRepository.saveAll(importedExercises);
        LectureRepositoryApi api = lectureRepositoryApi.orElseThrow(() -> new LectureApiNotPresentException(LectureRepositoryApi.class));
        api.saveAll(importedLectures);
    }

    private void importOrLoadExercises(Collection<? extends CourseCompetency> sourceCourseCompetencies, Map<Long, CompetencyWithTailRelation> idToImportedCompetency,
            Course courseToImportInto, Set<Exercise> importedExercises) {
        for (CourseCompetency sourceCourseCompetency : sourceCourseCompetencies) {
            sourceCourseCompetency.getExerciseLinks().forEach(sourceExerciseLink -> {
                try {
                    Exercise importedExercise = importOrLoadExercise(sourceExerciseLink.getExercise(), courseToImportInto);

                    importedExercises.add(importedExercise);

                    CourseCompetency importedCompetency = idToImportedCompetency.get(sourceCourseCompetency.getId()).competency();
                    CompetencyExerciseLink link = new CompetencyExerciseLink(importedCompetency, importedExercise, sourceExerciseLink.getWeight());
                    link.setGeneratedByAi(sourceExerciseLink.isGeneratedByAi());
                    link = competencyExerciseLinkRepository.save(link);
                    importedExercise.getCompetencyLinks().add(link);
                    importedCompetency.getExerciseLinks().add(link);
                }
                catch (Exception e) {
                    log.error("Failed to import exercise with title {} together with its competency with id {}", sourceExerciseLink.getExercise().getTitle(),
                            sourceCourseCompetency.getId(), e);
                }
            });
        }
    }

    private Exercise importOrLoadExercise(Exercise sourceExercise, Course course) {
        return switch (sourceExercise) {
            case ProgrammingExercise programmingExercise -> importOrLoadProgrammingExercise(programmingExercise, course);
            case FileUploadExercise fileUploadExercise -> {
                FileUploadImportApi api = fileUploadImportApi.orElseThrow(() -> new ApiProfileNotPresentException(FileUploadImportApi.class, PROFILE_CORE));
                yield importOrLoadExercise(fileUploadExercise, course, api::findUniqueWithCompetenciesByTitleAndCourseId, api::findWithGradingCriteriaByIdElseThrow,
                        FileUploadExercise::new, api::importFileUploadExercise);
            }
            case ModelingExercise modelingExercise -> {
                var api = modelingExerciseImportApi.orElseThrow(() -> new ModelingApiNotPresentException(ModelingExerciseImportApi.class));
                yield importOrLoadExercise(modelingExercise, course, api::findUniqueWithCompetenciesByTitleAndCourseId, api::findByIdWithExampleSubmissionsAndResultsElseThrow,
                        ModelingExercise::new, api::importModelingExercise);
            }
            case TextExercise textExercise -> {
                var api = textExerciseImportApi.orElseThrow(() -> new TextApiNotPresentException(TextExerciseImportApi.class));
                yield importOrLoadExercise(textExercise, course, api::findUniqueWithCompetenciesByTitleAndCourseId,
                        api::findByIdWithExampleSubmissionsAndResultsAndGradingCriteriaElseThrow, TextExercise::new, api::importTextExercise);
            }
            case QuizExercise quizExercise -> importOrLoadExercise(quizExercise, course, quizExerciseRepository::findUniqueWithCompetenciesByTitleAndCourseId,
                    quizExerciseRepository::findByIdWithQuestionsAndCompetenciesAndBatchesAndGradingCriteriaElseThrow, QuizExercise::new, (newQuizExercise, source) -> {
                        try {
                            return quizExerciseImportService.importQuizExercise(newQuizExercise, source, null);
                        }
                        catch (IOException e) {
                            throw new RuntimeException(e);
                        }
                    });
            default -> throw new IllegalStateException("Unexpected value: " + sourceExercise);
        };
    }

    private Exercise importOrLoadProgrammingExercise(ProgrammingExercise programmingExercise, Course course) {
        Optional<ProgrammingExercise> foundByTitle = programmingExerciseRepository.findWithCompetenciesByTitleAndCourseId(programmingExercise.getTitle(), course.getId());
        Optional<ProgrammingExercise> foundByShortName = programmingExerciseRepository.findByShortNameAndCourseIdWithCompetencies(programmingExercise.getShortName(),
                course.getId());

        if (foundByTitle.isPresent() && foundByShortName.isPresent() && !foundByTitle.get().equals(foundByShortName.get())) {
            throw new IllegalArgumentException("Two programming exercises with the title or short name already exist in the course");
        }

        if (foundByTitle.isPresent()) {
            return foundByTitle.get();
        }
        else if (foundByShortName.isPresent()) {
            return foundByShortName.get();
        }
        else {
            programmingExercise = programmingExerciseRepository.findByIdForImportElseThrow(programmingExercise.getId());
            // Fetching the tasks separately, as putting it in the query above leads to Hibernate duplicating the tasks.
            var templateTasks = programmingExerciseTaskRepository.findByExerciseIdWithTestCases(programmingExercise.getId());
            programmingExercise.setTasks(new ArrayList<>(templateTasks));
            Set<GradingCriterion> gradingCriteria = gradingCriterionRepository.findByExerciseIdWithEagerGradingCriteria(programmingExercise.getId());
            programmingExercise.setGradingCriteria(gradingCriteria);

            ProgrammingExercise newExercise = programmingExerciseRepository
                    .findByIdWithTemplateAndSolutionParticipationCategoriesAndCompetenciesElseThrow(programmingExercise.getId());
            // The team assignment and plagiarism detection settings and the submission policy are not part of the exercise, so they
            // are read here for the import to copy; without them the copy would silently get the defaults and no policy.
            SubmissionPolicy submissionPolicy = submissionPolicyRepository.findByProgrammingExerciseId(programmingExercise.getId());
            ExerciseSettingsDTO settings = exerciseConfigurationService.loadConfigurations(newExercise);
            newExercise.setCourse(course);
            newExercise.forceNewProjectKey();

            clearProgrammingExerciseAttributes(newExercise);

            return programmingExerciseImportService.importProgrammingExercise(programmingExercise, newExercise, submissionPolicy, settings, false, false);
        }
    }

    private void clearProgrammingExerciseAttributes(ProgrammingExercise programmingExercise) {
        programmingExercise.setTasks(null);
        programmingExercise.setTestCases(new HashSet<>());
        programmingExercise.setStaticCodeAnalysisCategories(new HashSet<>());
        programmingExercise.setTeams(new HashSet<>());
        programmingExercise.setGradingCriteria(new HashSet<>());
        programmingExercise.setStudentParticipations(new HashSet<>());
        programmingExercise.setTutorParticipations(new HashSet<>());
        programmingExercise.setExampleParticipations(new HashSet<>());
        programmingExercise.setPlagiarismCases(new HashSet<>());
        programmingExercise.setCompetencyLinks(new HashSet<>());
    }

    /**
     * Imports or loads an exercise.
     *
     * @param exercise            The source exercise for the import
     * @param course              The course to import the exercise into
     * @param findFunction        The function to find an existing exercise by title
     * @param loadForImport       The function to load the source exercise (with its content) for import
     * @param newExerciseSupplier Supplier for a fresh target exercise of the concrete type
     * @param importFunction      The function to import the exercise: {@code (newExercise, sourceExercise)}
     * @return The imported or loaded exercise
     * @param <E> The type of the exercise
     */
    private <E extends Exercise> Exercise importOrLoadExercise(E exercise, Course course, ThrowingBiFunction<String, Long, Optional<E>> findFunction,
            Function<Long, E> loadForImport, Supplier<E> newExerciseSupplier, BiFunction<E, E, E> importFunction) {
        Optional<E> foundByTitle = findFunction.apply(exercise.getTitle(), course.getId());
        if (foundByTitle.isPresent()) {
            return foundByTitle.get();
        }
        E sourceExercise = loadForImport.apply(exercise.getId());
        // Build a fresh target carrying the destination and the fields the import service's backfill cannot recover from
        // a fresh entity (non-null defaults on a new exercise); all remaining content is copied from the source by the
        // import service. newExercise and sourceExercise must be distinct instances so copying children does not mutate
        // the source's collections in place.
        E newExercise = newExerciseSupplier.get();
        newExercise.setCourse(course);
        // The fresh target has no grading criteria of its own; null asks the import service to deep-copy the source's (an
        // initialized empty collection would count as "the caller wants none", see ExerciseImportService#copyExerciseBasis).
        newExercise.setGradingCriteria(null);
        newExercise.setTitle(sourceExercise.getTitle());
        newExercise.setMaxPoints(sourceExercise.getMaxPoints());
        newExercise.setBonusPoints(sourceExercise.getBonusPoints());
        newExercise.setIncludedInOverallScore(sourceExercise.getIncludedInOverallScore());
        // presentationScoreEnabled has a non-null default (false) on a fresh exercise, so the import service's backfill
        // cannot recover it; copy it explicitly so a source with presentation scoring enabled is not silently disabled.
        newExercise.setPresentationScoreEnabled(sourceExercise.getPresentationScoreEnabled());
        // mode also has a non-null default, so the import service's backfill cannot recover it; copy it explicitly so a
        // TEAM source is not silently imported as INDIVIDUAL (the import service then copies the team config).
        newExercise.setMode(sourceExercise.getMode());
        // Competency import replicates the source dates (they are optionally shifted afterwards, relative to the new
        // reference date), unlike the other import paths that intentionally reset dates. The import service keeps the
        // dates already present on newExercise, so copy them from the source here.
        newExercise.setReleaseDate(sourceExercise.getReleaseDate());
        newExercise.setStartDate(sourceExercise.getStartDate());
        newExercise.setDueDate(sourceExercise.getDueDate());
        newExercise.setAssessmentDueDate(sourceExercise.getAssessmentDueDate());
        return importFunction.apply(newExercise, sourceExercise);
    }

    /**
     * Imports or loads a lecture unit. If the lecture unit needs to be imported, the lecture is imported or loaded as well.
     *
     * @param sourceCourseCompetencies The source course competencies to import from
     * @param idToImportedCompetency   A map from the source competency IDs to the imported competencies
     * @param courseToImportInto       The course to import the lecture unit into
     * @param titleToImportedLectures  A map from the source lecture titles to the imported lectures
     * @param importedLectureUnits     The set of imported lecture units
     */
    private void importOrLoadLectureUnits(Collection<? extends CourseCompetency> sourceCourseCompetencies, Map<Long, CompetencyWithTailRelation> idToImportedCompetency,
            Course courseToImportInto, Map<String, Lecture> titleToImportedLectures, Set<LectureUnit> importedLectureUnits) {
        for (CourseCompetency sourceCourseCompetency : sourceCourseCompetencies) {
            for (CompetencyLectureUnitLink sourceLectureUnitLink : sourceCourseCompetency.getLectureUnitLinks()) {
                try {
                    importOrLoadLectureUnit(sourceLectureUnitLink, sourceCourseCompetency, idToImportedCompetency, courseToImportInto, titleToImportedLectures,
                            importedLectureUnits);
                }
                catch (Exception e) {
                    log.error("Failed to import lecture unit with name {} together with its competency with id {}", sourceLectureUnitLink.getLectureUnit().getName(),
                            sourceCourseCompetency.getId(), e);
                }
            }
        }
    }

    private void importOrLoadLectureUnit(CompetencyLectureUnitLink sourceLectureUnitLink, CourseCompetency sourceCourseCompetency,
            Map<Long, CompetencyWithTailRelation> idToImportedCompetency, Course courseToImportInto, Map<String, Lecture> titleToImportedLectures,
            Set<LectureUnit> importedLectureUnits) throws NoUniqueQueryException {
        if (lectureUnitApi.isEmpty() || lectureUnitRepositoryApi.isEmpty()) {
            return;
        }
        LectureUnitApi api = lectureUnitApi.get();
        LectureUnitRepositoryApi repositoryApi = lectureUnitRepositoryApi.get();

        LectureUnit sourceLectureUnit = sourceLectureUnitLink.getLectureUnit();
        Lecture sourceLecture = sourceLectureUnit.getLecture();
        Lecture newLecture = importOrLoadLecture(sourceLecture, courseToImportInto, titleToImportedLectures);

        Optional<LectureUnit> foundLectureUnit = repositoryApi.findByNameAndLectureTitleAndCourseIdWithCompetencies(sourceLectureUnit.getName(), sourceLecture.getTitle(),
                courseToImportInto.getId());
        LectureUnit importedLectureUnit;
        if (foundLectureUnit.isEmpty()) {
            importedLectureUnit = api.importLectureUnit(sourceLectureUnit, newLecture);

            newLecture.addLectureUnit(importedLectureUnit);
        }
        else {
            importedLectureUnit = foundLectureUnit.get();
        }

        importedLectureUnits.add(importedLectureUnit);

        CourseCompetency importedCompetency = idToImportedCompetency.get(sourceCourseCompetency.getId()).competency();
        CompetencyLectureUnitLink link = new CompetencyLectureUnitLink(importedCompetency, importedLectureUnit, sourceLectureUnitLink.getWeight());
        link.setGeneratedByAi(sourceLectureUnitLink.isGeneratedByAi());
        link = competencyLectureUnitLinkRepository.save(link);
        importedLectureUnit.getCompetencyLinks().add(link);
        importedCompetency.getLectureUnitLinks().add(link);
    }

    private Lecture importOrLoadLecture(Lecture sourceLecture, Course courseToImportInto, Map<String, Lecture> titleToImportedLectures) throws NoUniqueQueryException {
        LectureImportApi importApi = lectureImportApi.orElseThrow(() -> new LectureApiNotPresentException(LectureImportApi.class));
        LectureRepositoryApi repositoryApi = lectureRepositoryApi.orElseThrow(() -> new LectureApiNotPresentException(LectureRepositoryApi.class));

        Optional<Lecture> foundLecture = Optional.ofNullable(titleToImportedLectures.get(sourceLecture.getTitle()));
        if (foundLecture.isEmpty()) {
            foundLecture = repositoryApi.findUniqueByTitleAndCourseIdWithLectureUnitsElseThrow(sourceLecture.getTitle(), courseToImportInto.getId());
        }
        Lecture newLecture = foundLecture.orElseGet(() -> importApi.importLecture(sourceLecture, courseToImportInto, false));
        titleToImportedLectures.put(newLecture.getTitle(), newLecture);

        return newLecture;
    }

    private void setAllDates(Set<Exercise> importedExercises, Set<Lecture> importedLectures, Set<LectureUnit> importedLectureUnits,
            Set<CourseCompetency> importedCourseCompetencies, ZonedDateTime referenceDate, boolean isReleaseDate) {
        long timeOffset = determineTimeOffset(importedExercises, importedLectures, importedLectureUnits, importedCourseCompetencies, referenceDate, isReleaseDate);
        if (timeOffset == 0) {
            return;
        }

        importedExercises.forEach(exercise -> setAllExerciseDates(exercise, timeOffset));
        importedLectures.forEach(lecture -> setAllLectureDates(lecture, timeOffset));
        importedLectureUnits.forEach(lectureUnit -> setAllLectureUnitDates(lectureUnit, timeOffset));
        importedCourseCompetencies.forEach(competency -> setAllCompetencyDates(competency, timeOffset));
    }

    /**
     * Finds the earliest relevant time and determines the time offset to apply to the dates of the imported learning objects.
     *
     * @param importedExercises          The imported exercises
     * @param importedLectures           The imported lectures
     * @param importedLectureUnits       The imported lecture units
     * @param importedCourseCompetencies The imported competencies
     * @param referenceDate              The reference date to calculate the offset from
     * @param isReleaseDate              Whether the offset is for the release date or the due date
     * @return The time offset to apply
     */
    private long determineTimeOffset(Set<Exercise> importedExercises, Set<Lecture> importedLectures, Set<LectureUnit> importedLectureUnits,
            Set<CourseCompetency> importedCourseCompetencies, ZonedDateTime referenceDate, boolean isReleaseDate) {
        Optional<ZonedDateTime> earliestTime;

        if (isReleaseDate) {
            Stream<ZonedDateTime> exerciseDates = importedExercises.stream().map(Exercise::getReleaseDate);
            Stream<ZonedDateTime> lectureUnitDates = importedLectureUnits.stream().map(LectureUnit::getReleaseDate);
            earliestTime = Stream.concat(exerciseDates, lectureUnitDates).filter(Objects::nonNull).min(Comparator.naturalOrder());
        }
        else {
            Stream<ZonedDateTime> exerciseDates = importedExercises.stream().map(Exercise::getDueDate);
            Stream<ZonedDateTime> lectureDates = importedLectures.stream().map(Lecture::getEndDate);
            Stream<ZonedDateTime> competencyDates = importedCourseCompetencies.stream().map(CourseCompetency::getSoftDueDate);
            earliestTime = Stream.concat(exerciseDates, Stream.concat(lectureDates, competencyDates)).filter(Objects::nonNull).min(Comparator.naturalOrder());
        }

        return earliestTime.map(zonedDateTime -> referenceDate.toEpochSecond() - zonedDateTime.toEpochSecond()).orElse(0L);
    }

    private void setAllExerciseDates(Exercise exercise, long timeOffset) {
        if (exercise.getReleaseDate() != null) {
            exercise.setReleaseDate(exercise.getReleaseDate().plusSeconds(timeOffset));
        }
        if (exercise.getStartDate() != null) {
            exercise.setStartDate(exercise.getStartDate().plusSeconds(timeOffset));
        }
        if (exercise.getDueDate() != null) {
            exercise.setDueDate(exercise.getDueDate().plusSeconds(timeOffset));
        }
        if (exercise.getAssessmentDueDate() != null) {
            exercise.setAssessmentDueDate(exercise.getAssessmentDueDate().plusSeconds(timeOffset));
        }
        if (exercise.getExampleSolutionPublicationDate() != null) {
            exercise.setExampleSolutionPublicationDate(exercise.getExampleSolutionPublicationDate().plusSeconds(timeOffset));
        }

        if (exercise instanceof QuizExercise quizExercise && !quizExercise.getQuizBatches().isEmpty()) {
            quizExercise.getQuizBatches().forEach(batch -> {
                if (batch.getStartTime() != null) {
                    batch.setStartTime(batch.getStartTime().plusSeconds(timeOffset));
                }
            });
        }

        if (exercise instanceof ProgrammingExercise programmingExercise && programmingExercise.getBuildAndTestStudentSubmissionsAfterDueDate() != null) {
            programmingExercise.setBuildAndTestStudentSubmissionsAfterDueDate(programmingExercise.getBuildAndTestStudentSubmissionsAfterDueDate().plusSeconds(timeOffset));
        }
    }

    private void setAllLectureDates(Lecture lecture, long timeOffset) {
        if (lecture.getStartDate() != null) {
            lecture.setStartDate(lecture.getStartDate().plusSeconds(timeOffset));
        }
        if (lecture.getEndDate() != null) {
            lecture.setEndDate(lecture.getEndDate().plusSeconds(timeOffset));
        }
    }

    private void setAllLectureUnitDates(LectureUnit lectureUnit, long timeOffset) {
        if (lectureUnit.getReleaseDate() != null) {
            lectureUnit.setReleaseDate(lectureUnit.getReleaseDate().plusSeconds(timeOffset));
        }
    }

    private void setAllCompetencyDates(CourseCompetency competency, long timeOffset) {
        if (competency.getSoftDueDate() != null) {
            competency.setSoftDueDate(competency.getSoftDueDate().plusSeconds(timeOffset));
        }
    }
}
