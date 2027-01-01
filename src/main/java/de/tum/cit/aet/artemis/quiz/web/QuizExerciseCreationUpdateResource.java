package de.tum.cit.aet.artemis.quiz.web;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.HashSet;
import java.util.List;

import jakarta.validation.Valid;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.atlas.dto.metrics.ExerciseProgressSnapshotDTO;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.ManualConfig;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastEditorInCourse;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInExercise.EnforceAtLeastEditorInExercise;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.core.util.HeaderUtil;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.course.service.CourseService;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exercise.service.ExerciseService;
import de.tum.cit.aet.artemis.exercise.service.ExerciseVariantGroupService;
import de.tum.cit.aet.artemis.exercise.service.ExerciseVersionService;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.dto.exercise.QuizExerciseCreateDTO;
import de.tum.cit.aet.artemis.quiz.dto.exercise.QuizExerciseDetailsDTO;
import de.tum.cit.aet.artemis.quiz.dto.exercise.QuizExerciseEditDTO;
import de.tum.cit.aet.artemis.quiz.dto.exercise.QuizExerciseReEvaluateDTO;
import de.tum.cit.aet.artemis.quiz.dto.exercise.UpdateQuizExerciseDTO;
import de.tum.cit.aet.artemis.quiz.repository.QuizExerciseRepository;
import de.tum.cit.aet.artemis.quiz.service.QuizExerciseService;

/**
 * REST controller for creating and updating quiz exercises.
 */
@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.QUIZ_AUTHORING)
@RestController
@RequestMapping("api/quiz/")
public class QuizExerciseCreationUpdateResource {

    private static final Logger log = LoggerFactory.getLogger(QuizExerciseCreationUpdateResource.class);

    private static final String ENTITY_NAME = "quizExercise";

    private final QuizExerciseService quizExerciseService;

    private final CourseService courseService;

    private final AuthorizationCheckService authCheckService;

    private final CourseRepository courseRepository;

    private final QuizExerciseRepository quizExerciseRepository;

    private final ExerciseVersionService exerciseVersionService;

    private final ExerciseVariantGroupService exerciseVariantGroupService;

    private final ExerciseService exerciseService;

    private final UserRepository userRepository;

    @Value("${jhipster.clientApp.name}")
    private String applicationName;

    public QuizExerciseCreationUpdateResource(QuizExerciseService quizExerciseService, QuizExerciseRepository quizExerciseRepository, CourseService courseService,
            AuthorizationCheckService authCheckService, CourseRepository courseRepository, ExerciseVersionService exerciseVersionService,
            ExerciseVariantGroupService exerciseVariantGroupService, ExerciseService exerciseService, UserRepository userRepository) {
        this.quizExerciseService = quizExerciseService;
        this.quizExerciseRepository = quizExerciseRepository;
        this.courseService = courseService;
        this.authCheckService = authCheckService;
        this.courseRepository = courseRepository;
        this.exerciseVersionService = exerciseVersionService;
        this.exerciseVariantGroupService = exerciseVariantGroupService;
        this.exerciseService = exerciseService;
        this.userRepository = userRepository;
    }

    /**
     * POST /exercise-groups/{exerciseGroupId}/quiz-exercises : Create a new
     * quizExercise for an exam.
     *
     * @param exerciseGroupId the id of the exercise group to which the quiz
     *                            exercise should be added
     * @param quizExerciseDTO the quizExercise DTO to create
     * @param files           the files for drag and drop questions to upload
     *                            (optional). The original file name must equal the file
     *                            path of the image in {@code quizExerciseDTO}
     * @return the ResponseEntity with status 201 (Created) and with body the new
     *         quizExercise, or with status 400 (Bad Request) if the quizExercise is
     *         not valid
     * @throws IOException if there is an error handling the files
     */
    @PostMapping(value = "exercise-groups/{exerciseGroupId}/quiz-exercises", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @EnforceAtLeastStudent
    @ManualConfig
    public ResponseEntity<QuizExerciseDetailsDTO> createExamQuizExercise(@PathVariable Long exerciseGroupId, @Valid @RequestPart("exercise") QuizExerciseCreateDTO quizExerciseDTO,
            @RequestPart(value = "files", required = false) List<MultipartFile> files) throws IOException, URISyntaxException {
        log.info("REST request to create QuizExercise in exam exercise group {}", exerciseGroupId);
        QuizExercise quizExercise = quizExerciseDTO.toDomainObject();
        // Competency links are passed separately for proper two-phase persistence
        quizExercise.setCompetencyLinks(new HashSet<>());

        // We create a new ExerciseGroup with the given id
        // The exercise group is replaced when retrieveCourseOverExerciseGroupOrCourseId
        // is called below
        // This approach avoids an additional database call
        ExerciseGroup exerciseGroup = new ExerciseGroup();
        exerciseGroup.setId(exerciseGroupId);
        quizExercise.setExerciseGroup(exerciseGroup);

        Course course = courseService.retrieveCourseOverExerciseGroupOrCourseId(quizExercise);
        authCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.EDITOR, course, null);

        QuizExercise result = quizExerciseService.createQuizExercise(quizExercise, quizExerciseDTO.channelName(), files, true, quizExerciseDTO.competencyLinks());
        exerciseVersionService.createExerciseVersion(result);
        QuizExerciseDetailsDTO resultDTO = QuizExerciseDetailsDTO.of(result, quizExerciseDTO.channelName());
        return ResponseEntity.created(new URI("/api/quiz/quiz-exercises/" + result.getId()))
                .headers(HeaderUtil.createEntityCreationAlert(applicationName, true, ENTITY_NAME, result.getId().toString())).body(resultDTO);
    }

    /**
     * POST /courses/{courseId}/quiz-exercises : Create a new quizExercise for a
     * course.
     *
     * @param courseId        the id of the course to which the quiz exercise should
     *                            be added
     * @param quizExerciseDTO the quizExercise DTO to create
     * @param files           the files for drag and drop questions to upload
     *                            (optional). The original file name must equal the file
     *                            path of the image in {@code quizExerciseDTO}
     * @return the ResponseEntity with status 201 (Created) and with body the new
     *         quizExercise, or with status 400 (Bad Request) if the quizExercise is
     *         not valid
     * @throws IOException if there is an error handling the files
     */
    @PostMapping(value = "courses/{courseId}/quiz-exercises", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @EnforceAtLeastEditorInCourse
    public ResponseEntity<QuizExerciseDetailsDTO> createCourseQuizExercise(@PathVariable Long courseId, @Valid @RequestPart("exercise") QuizExerciseCreateDTO quizExerciseDTO,
            @RequestPart(value = "files", required = false) List<MultipartFile> files) throws IOException, URISyntaxException {
        log.info("REST request to create QuizExercise in course {}", courseId);
        Course course = courseRepository.findByIdElseThrow(courseId);
        QuizExercise quizExercise = quizExerciseDTO.toDomainObject();
        quizExercise.setCourse(course);
        // Competency links are passed separately to createQuizExercise for proper two-phase persistence;
        // clear them from the exercise to prevent cascading detached entity references during the first save
        quizExercise.setCompetencyLinks(new HashSet<>());

        QuizExercise result = quizExerciseService.createQuizExercise(quizExercise, quizExerciseDTO.channelName(), files, false, quizExerciseDTO.competencyLinks());

        exerciseVersionService.createExerciseVersion(result);

        QuizExerciseDetailsDTO resultDTO = QuizExerciseDetailsDTO.of(result, quizExerciseDTO.channelName());
        return ResponseEntity.created(new URI("/api/quiz/quiz-exercises/" + result.getId()))
                .headers(HeaderUtil.createEntityCreationAlert(applicationName, true, ENTITY_NAME, result.getId().toString())).body(resultDTO);
    }

    /**
     * PUT /quiz-exercises/:exerciseId : Edit an existing quizExercise. Before the quiz starts, editors can update everything. After it has ended, instructors can correct it, which
     * recalculates the results if a change affects them.
     *
     * @param exerciseId       the id of the quizExercise to edit
     * @param quizExerciseDTO  the update or the re-evaluation of the quizExercise
     * @param files            the new files for drag and drop questions to upload (optional). The original file name must equal the file path of the image in
     *                             {@code quizExerciseDTO}
     * @param notificationText about the quiz exercise update that should be displayed to the students, ignored for a re-evaluation
     * @return the ResponseEntity with status 200 (OK) and with body the edited quizExercise, with status 400 (Bad Request) if the quizExercise is not valid or a quiz that has not
     *         ended should be re-evaluated, or with status 403 (Forbidden) if the user may not make this edit or a quiz that has started should be updated
     */
    @PutMapping(value = "quiz-exercises/{exerciseId}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @EnforceAtLeastEditorInExercise
    public ResponseEntity<QuizExerciseDetailsDTO> updateQuizExercise(@PathVariable Long exerciseId, @RequestPart("exercise") @Valid QuizExerciseEditDTO quizExerciseDTO,
            @RequestPart(value = "files", required = false) List<MultipartFile> files, @RequestParam(value = "notificationText", required = false) String notificationText)
            throws IOException {
        List<MultipartFile> nullsafeFiles = files != null ? files : List.of();
        QuizExerciseDetailsDTO resultDTO = switch (quizExerciseDTO) {
            case UpdateQuizExerciseDTO updateDTO -> updateBeforeStart(exerciseId, updateDTO, nullsafeFiles, notificationText);
            case QuizExerciseReEvaluateDTO reEvaluateDTO -> reEvaluateAfterEnd(exerciseId, reEvaluateDTO, nullsafeFiles);
        };
        return ResponseEntity.ok(resultDTO);
    }

    private QuizExerciseDetailsDTO updateBeforeStart(Long exerciseId, UpdateQuizExerciseDTO updateQuizExerciseDTO, List<MultipartFile> files, String notificationText)
            throws IOException {
        log.info("REST request to update quiz exercise : {}", exerciseId);
        QuizExercise quizBase = quizExerciseRepository.findByIdWithQuestionsAndCompetenciesAndBatchesAndGradingCriteriaElseThrow(exerciseId);

        // Capture mastery inputs before mergeDTOIntoDomainObject() mutates the entity (L1 cache)
        var originalProgress = ExerciseProgressSnapshotDTO.of(quizBase);

        QuizExercise originalQuiz = quizExerciseService.copyFieldsForUpdate(quizBase);

        quizExerciseService.mergeDTOIntoDomainObject(quizBase, updateQuizExerciseDTO);

        // A variant group owns its members' timeline, so pin the dates back to the group before performUpdate() validates.
        // The guard lives here, not in QuizExerciseService: injecting ExerciseVariantGroupService there would close a bean
        // cycle (examService -> exerciseDeletionService -> quizExerciseService -> ... -> examService).
        exerciseVariantGroupService.applyOwningGroupTimeline(quizBase);

        var result = quizExerciseService.performUpdate(originalQuiz, quizBase, updateQuizExerciseDTO.channelName(), files, notificationText, originalProgress);

        exerciseVersionService.createExerciseVersion(result.quizExercise());

        return QuizExerciseDetailsDTO.of(result.quizExercise(), result.channelName());
    }

    private QuizExerciseDetailsDTO reEvaluateAfterEnd(Long exerciseId, QuizExerciseReEvaluateDTO reEvaluateDTO, List<MultipartFile> files) throws IOException {
        log.info("REST request to re-evaluate quiz exercise : {}", exerciseId);
        authCheckService.checkIsAtLeastRoleInExerciseElseThrow(Role.INSTRUCTOR, exerciseId);
        QuizExercise quizExercise = quizExerciseRepository.findByIdWithQuestionsAndBatchesElseThrow(exerciseId);

        if (!quizExerciseService.hasQuizEnded(quizExercise)) {
            if (quizExercise.isExamExercise()) {
                throw new BadRequestAlertException("The exam of the quiz exercise has not ended yet. Re-evaluation is only allowed after an exam has ended.", ENTITY_NAME,
                        "examOfQuizExerciseNotEnded");
            }
            throw new BadRequestAlertException("The quiz exercise has not ended yet. Re-evaluation is only allowed after a quiz has ended.", ENTITY_NAME, "quizExerciseNotEnded");
        }

        var user = userRepository.getUserWithAuthorities();

        quizExercise = quizExerciseService.reEvaluate(reEvaluateDTO, quizExercise, files);
        exerciseService.logUpdate(quizExercise, quizExercise.getCourseViaExerciseGroupOrCourseMember(), user);

        quizExercise.validateScoreSettings();
        exerciseVersionService.createExerciseVersion(quizExercise, user);
        quizExerciseService.setVisibleQuizBatches(user, quizExercise);
        // The end of an exam quiz is the end of the exam, which the quiz itself does not know.
        return QuizExerciseDetailsDTO.of(quizExercise, null, quizExerciseService.isEditable(quizExercise), true, !quizExercise.isPracticeExamExercise(), false);
    }
}
