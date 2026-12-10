package de.tum.cit.aet.artemis.hyperion.service;

import static de.tum.cit.aet.artemis.hyperion.service.HyperionUtils.sanitizeInput;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.atlas.api.CourseCompetencyApi;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.hyperion.config.HyperionEnabled;
import de.tum.cit.aet.artemis.hyperion.domain.HyperionCourseSettings;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItem;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolScreening;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolLectureUnitRepository;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterial.MaterialLine;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterialService.NumberedMaterial;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;

/**
 * Prepares the material of the lecture units a quiz question pool build works on: the competency an item assesses, its lecture unit, and the
 * unit's numbered material as the prompts show it. The first time a build renders a unit, a material that was never screened, or changed
 * since, is screened for lines that hold nothing to test (see {@link HyperionQuizQuestionPoolScreeningService}); those lines are shown as
 * marker lines, and the slide pages left with something to test are stored with the unit. When the course has visual analysis on, the
 * description of the figure on every page of a unit with slides is added to the page (see {@link HyperionQuizQuestionPoolFigureService}).
 * When the course uses transcripts, the speech of a unit with slides is then attached to the pages it explains; the screening remains that of
 * the slides.
 */
@Service
@Lazy
@Conditional(HyperionEnabled.class)
public class HyperionQuizQuestionPoolPreparationService {

    private final HyperionQuizQuestionPoolMaterialService materialService;

    private final HyperionQuizQuestionPoolScreeningService screeningService;

    private final HyperionQuizQuestionPoolFigureService figureService;

    private final Optional<CourseCompetencyApi> courseCompetencyApi;

    private final QuizQuestionPoolLectureUnitRepository lectureUnitRepository;

    public HyperionQuizQuestionPoolPreparationService(HyperionQuizQuestionPoolMaterialService materialService, HyperionQuizQuestionPoolScreeningService screeningService,
            HyperionQuizQuestionPoolFigureService figureService, Optional<CourseCompetencyApi> courseCompetencyApi, QuizQuestionPoolLectureUnitRepository lectureUnitRepository) {
        this.materialService = materialService;
        this.screeningService = screeningService;
        this.figureService = figureService;
        this.courseCompetencyApi = courseCompetencyApi;
        this.lectureUnitRepository = lectureUnitRepository;
    }

    /**
     * Starts the material of one build, which resolves every competency, lecture unit and numbered material at most once.
     *
     * @param course        the course the build works on
     * @param userId        the user the token usage of the screening and the figure descriptions is attributed to; may be {@code null}
     * @param settings      the settings the build runs with, which say whether the material holds transcripts and descriptions of figures
     * @param afterEachCall runs after every model call of the screening and the figure descriptions and tells whether the build may go on
     * @return the material of the build
     */
    Materials materialsOf(Course course, @Nullable Long userId, HyperionCourseSettings settings, AfterEachCall afterEachCall) {
        return new Materials(course, userId, settings, afterEachCall);
    }

    /**
     * The prompt inputs of one item.
     *
     * @param competencyBlock the competency's title, cognitive level and description; {@code null} when {@code failure} is set or {@code stopped}
     * @param groundingBlock  the fenced material of the item's lecture unit; {@code null} when {@code failure} is set or {@code stopped}
     * @param failure         why no prompt can be built for the item, or {@code null} when it can
     * @param stopped         whether the build may not go on, so that it stopped while it prepared the material
     */
    record ItemMaterial(@Nullable String competencyBlock, @Nullable String groundingBlock, @Nullable String failure, boolean stopped) {

        static ItemMaterial failed(String failure) {
            return new ItemMaterial(null, null, failure, false);
        }

        static ItemMaterial whenStopped() {
            return new ItemMaterial(null, null, null, true);
        }
    }

    /**
     * Runs after every model call that prepares a unit's material and tells whether the build may go on, as the build's check says. Once it
     * answers no, it keeps answering no without asking the check again, so that every further step of the preparation stops; the build loop
     * then ends the build for the same reason.
     */
    static final class AfterEachCall implements BooleanSupplier {

        private final BooleanSupplier mayGoOn;

        private boolean stopped;

        /**
         * @param mayGoOn renews the build's lease and tells whether the build may go on: while it holds its lease, was not asked to stop and has
         *                    not reached its deadline
         */
        AfterEachCall(BooleanSupplier mayGoOn) {
            this.mayGoOn = mayGoOn;
        }

        @Override
        public boolean getAsBoolean() {
            if (!stopped) {
                stopped = !mayGoOn.getAsBoolean();
            }
            return !stopped;
        }

        /** Whether a model call was told that the build may not go on. */
        boolean stopped() {
            return stopped;
        }
    }

    /**
     * Competencies, lecture units and their numbered material of one build, each resolved at most once. When the build may not go on after a
     * model call of the screening or the figure descriptions, the preparation stops and stores nothing more.
     */
    final class Materials {

        private final Course course;

        @Nullable
        private final Long userId;

        private final HyperionCourseSettings settings;

        private final AfterEachCall afterEachCall;

        private final Map<Long, CourseCompetency> competencies;

        private final Map<Long, Optional<LectureUnit>> units = new HashMap<>();

        private final Map<Long, String> unitTexts = new HashMap<>();

        private Materials(Course course, @Nullable Long userId, HyperionCourseSettings settings, AfterEachCall afterEachCall) {
            this.course = course;
            this.userId = userId;
            this.settings = settings;
            this.afterEachCall = afterEachCall;
            Set<CourseCompetency> courseCompetencies = courseCompetencyApi.map(api -> api.findAllForCourse(course.getId())).orElse(Set.of());
            this.competencies = courseCompetencies.stream().collect(Collectors.toMap(CourseCompetency::getId, Function.identity(), (first, second) -> first));
        }

        /**
         * Returns the prompt inputs of an item, preparing its lecture unit's material the first time.
         *
         * @param item the item
         * @return the prompt inputs, why there are none, or that the build stopped while it prepared them
         */
        ItemMaterial materialFor(QuizQuestionPoolItem item) {
            CourseCompetency competency = competencies.get(item.getCompetencyId());
            if (competency == null) {
                return ItemMaterial.failed(HyperionQuizQuestionPoolBuildService.FAILURE_COMPETENCY_MISSING);
            }
            Optional<LectureUnit> unit = units.computeIfAbsent(item.getLectureUnitId(), id -> Optional.ofNullable(materialService.findUnits(List.of(id)).get(id)));
            if (unit.isEmpty()) {
                return ItemMaterial.failed(HyperionQuizQuestionPoolBuildService.FAILURE_LECTURE_UNIT_MISSING);
            }
            String text = unitTexts.get(item.getLectureUnitId());
            if (text == null) {
                text = numberedText(unit.get());
                if (text == null) {
                    return ItemMaterial.whenStopped();
                }
                unitTexts.put(item.getLectureUnitId(), text);
            }
            if (text.isBlank()) {
                return ItemMaterial.failed(HyperionQuizQuestionPoolBuildService.FAILURE_NO_MATERIAL);
            }
            return new ItemMaterial(competencyBlock(competency), HyperionQuizQuestionPoolMaterial.groundingBlock(unit.get(), text), null, false);
        }

        /**
         * Numbers, screens and completes the unit's material and renders it within the prompt's character budget. The material is read once;
         * what the build stores about it, its screening, the descriptions of its figures and its testable pages, is stored on the fingerprint of
         * that read: the screening and the testable pages reach the unit's record only while the record names the same material, and the
         * descriptions are read back only for the same material.
         *
         * @return the rendered material, or {@code null} when the build may not go on after a model call of the screening or the figure descriptions;
         *         the testable pages are not stored then
         */
        private @Nullable String numberedText(LectureUnit unit) {
            NumberedMaterial material = materialService.numberedMaterial(unit);
            List<MaterialLine> numbered = material.lines();
            QuizQuestionPoolScreening screening = numbered.isEmpty() ? null : screeningService.screeningOf(course, userId, unit, material, afterEachCall);
            if (afterEachCall.stopped()) {
                return null;
            }
            Map<String, String> notAssessable = HyperionQuizQuestionPoolMaterial.screenedOut(screening, numbered);
            List<MaterialLine> lines = numbered;
            if (settings.visualAnalysisEnabled() && unit instanceof AttachmentVideoUnit slideUnit && !numbered.isEmpty()
                    && numbered.getFirst().part() == HyperionQuizQuestionPoolMaterial.Part.SLIDES) {
                lines = HyperionQuizQuestionPoolMaterial.withFigures(numbered, figureService.descriptionsOf(course, userId, slideUnit, material, afterEachCall));
                if (afterEachCall.stopped()) {
                    return null;
                }
            }
            if (settings.transcriptsEnabled()) {
                lines = materialService.withTranscript(unit, lines, notAssessable);
            }
            lectureUnitRepository.updateTestablePages(course.getId(), unit.getId(), material.fingerprint(),
                    HyperionQuizQuestionPoolMaterial.testableSlidePages(lines, notAssessable), ZonedDateTime.now(ZoneId.systemDefault()));
            return HyperionQuizQuestionPoolMaterial.render(lines, materialService.maxMaterialCharacters(), notAssessable);
        }
    }

    private static String competencyBlock(CourseCompetency competency) {
        String description = competency.getDescription() != null && !competency.getDescription().isBlank() ? "\n" + sanitizeInput(competency.getDescription()) : "";
        return "Competency: " + sanitizeInput(competency.getTitle()) + "\nIntended cognitive level: " + cognitiveLevel(competency) + description;
    }

    /** The competency's Bloom level as the prompts name it; a competency without a level counts as UNDERSTAND. */
    private static String cognitiveLevel(CourseCompetency competency) {
        return competency.getTaxonomy() != null ? competency.getTaxonomy().name() : "UNDERSTAND";
    }
}
