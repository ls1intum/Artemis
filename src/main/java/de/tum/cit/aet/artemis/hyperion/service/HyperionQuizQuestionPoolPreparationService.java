package de.tum.cit.aet.artemis.hyperion.service;

import static de.tum.cit.aet.artemis.hyperion.service.HyperionUtils.sanitizeInput;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.jsoup.Jsoup;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.atlas.api.CourseCompetencyApi;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.hyperion.config.HyperionEnabled;
import de.tum.cit.aet.artemis.hyperion.domain.HyperionCourseSettings;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolLectureUnit;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolScreening;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolLectureUnitRepository;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterial.MaterialLine;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterialService.NumberedMaterial;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;

/**
 * Prepares the material of the lecture units a quiz question pool build works on: the competencies linked to a unit, the unit, and its
 * numbered material as the prompts show it. The first time a build renders a unit, a material that was never screened, or changed since, is
 * screened for lines that hold nothing to test (see {@link HyperionQuizQuestionPoolScreeningService}); those lines are shown as marker lines,
 * and the slide pages left with something to test are stored with the unit. When the course has visual analysis on, the description of the
 * figure on every page of a unit with slides is added to the page (see {@link HyperionQuizQuestionPoolFigureService}), which makes a page
 * testable whose own lines hold nothing to test. When the course uses transcripts, the speech of a unit with slides is then attached to the
 * pages it explains; the screening remains that of the slides. The slides of a unit are those its record holds, which the plan counted when
 * the build enqueued the unit's items, so that the build cuts the unit into the sections of the target the plan gave it; a unit whose record
 * holds none has the slides of its numbered material counted the same way.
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
     * Starts the material of one build, which resolves the competencies, the lecture unit and the numbered material of every unit at most once.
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
     * @param unit            the item's lecture unit; {@code null} when {@code failure} is set or {@code stopped}
     * @param competencies    the competencies linked to the item's lecture unit, in the order the prompt lists them; empty when {@code failure} is set
     * @param competencyBlock the labelled title, cognitive level and description of each of them; {@code null} when {@code failure} is set
     * @param lines           the numbered material of the item's lecture unit; empty when {@code failure} is set
     * @param notAssessable   why lines of the material hold nothing to test, by line ID
     * @param slides          the slides the plan sized the unit's cells by; 0 when {@code failure} is set
     * @param groundingBlock  the fenced material of the item's lecture unit; {@code null} when {@code failure} is set
     * @param failure         why no prompt can be built for the item, or {@code null} when it can
     * @param stopped         whether the build may not go on, so that it stopped while it prepared the material
     */
    record ItemMaterial(@Nullable LectureUnit unit, List<CourseCompetency> competencies, @Nullable String competencyBlock, List<MaterialLine> lines,
            Map<String, String> notAssessable, int slides, @Nullable String groundingBlock, @Nullable String failure, boolean stopped) {

        static ItemMaterial failed(String failure) {
            return new ItemMaterial(null, List.of(), null, List.of(), Map.of(), 0, null, failure, false);
        }

        static ItemMaterial whenStopped() {
            return new ItemMaterial(null, List.of(), null, List.of(), Map.of(), 0, null, null, true);
        }
    }

    /**
     * The numbered material of a lecture unit as the build shows it.
     *
     * @param lines         the numbered lines
     * @param notAssessable why lines hold nothing to test, by line ID
     * @param slides        the slides the plan sized the unit's cells by, or the pages of the material read when the plan counted another version
     * @param text          the rendered lines within the prompt's character budget
     */
    private record UnitText(List<MaterialLine> lines, Map<String, String> notAssessable, int slides, String text) {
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

        private final Map<Long, List<CourseCompetency>> competenciesByUnit = new HashMap<>();

        private final Map<Long, Optional<LectureUnit>> units = new HashMap<>();

        private final Map<Long, UnitText> unitTexts = new HashMap<>();

        /** The records of the course's lecture units that hold a slide count, by lecture unit. */
        private final Map<Long, QuizQuestionPoolLectureUnit> countedRecords = new HashMap<>();

        private Materials(Course course, @Nullable Long userId, HyperionCourseSettings settings, AfterEachCall afterEachCall) {
            this.course = course;
            this.userId = userId;
            this.settings = settings;
            this.afterEachCall = afterEachCall;
            for (QuizQuestionPoolLectureUnit unitRecord : lectureUnitRepository.findAllByCourseId(course.getId())) {
                if (unitRecord.getSlideCount() != null) {
                    countedRecords.put(unitRecord.getLectureUnitId(), unitRecord);
                }
            }
            Map<Long, CourseCompetency> competencies = courseCompetencyApi.map(api -> api.findAllForCourse(course.getId())).orElse(Set.of()).stream()
                    .collect(Collectors.toMap(CourseCompetency::getId, Function.identity(), (first, second) -> first));
            new TreeMap<>(materialService.findLinkedUnitIds(competencies.keySet())).forEach(
                    (competencyId, unitIds) -> unitIds.forEach(unitId -> competenciesByUnit.computeIfAbsent(unitId, id -> new ArrayList<>()).add(competencies.get(competencyId))));
        }

        /**
         * Returns the prompt inputs of a lecture unit's items, preparing the unit's material the first time.
         *
         * @param lectureUnitId the lecture unit
         * @return the prompt inputs, why there are none, or that the build stopped while it prepared them
         */
        ItemMaterial materialFor(long lectureUnitId) {
            List<CourseCompetency> competencies = competenciesByUnit.getOrDefault(lectureUnitId, List.of());
            if (competencies.isEmpty()) {
                return ItemMaterial.failed(HyperionQuizQuestionPoolBuildService.FAILURE_COMPETENCY_MISSING);
            }
            Optional<LectureUnit> unit = units.computeIfAbsent(lectureUnitId, id -> Optional.ofNullable(materialService.findUnits(List.of(id)).get(id)));
            if (unit.isEmpty()) {
                return ItemMaterial.failed(HyperionQuizQuestionPoolBuildService.FAILURE_LECTURE_UNIT_MISSING);
            }
            UnitText unitText = unitTexts.get(lectureUnitId);
            if (unitText == null) {
                unitText = unitTextOf(lectureUnitId, unit.get());
                if (unitText == null) {
                    return ItemMaterial.whenStopped();
                }
                unitTexts.put(lectureUnitId, unitText);
            }
            if (unitText.text().isBlank() || HyperionQuizQuestionPoolMaterial.countedLines(unitText.lines(), unitText.notAssessable()).isEmpty()) {
                return ItemMaterial.failed(HyperionQuizQuestionPoolBuildService.FAILURE_NO_MATERIAL);
            }
            return new ItemMaterial(unit.get(), competencies, competencyBlock(competencies), unitText.lines(), unitText.notAssessable(), unitText.slides(),
                    HyperionQuizQuestionPoolMaterial.groundingBlock(unit.get(), unitText.text()), null, false);
        }

        /**
         * Numbers, screens and completes the unit's material and renders it within the prompt's character budget. The material is read once;
         * what the build stores about it, its screening, the descriptions of its figures and its testable pages, is stored on the fingerprint of
         * that read: the screening and the testable pages reach the unit's record only while the record names the same material, and the
         * descriptions are read back only for the same material.
         *
         * @return the unit's material, or {@code null} when the build may not go on after a model call of the screening or the figure
         *         descriptions; the testable pages are not stored then
         */
        private @Nullable UnitText unitTextOf(long lectureUnitId, LectureUnit unit) {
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
            lectureUnitRepository.updateTestablePages(course.getId(), lectureUnitId, material.fingerprint(),
                    HyperionQuizQuestionPoolMaterial.testableSlidePages(lines, notAssessable), ZonedDateTime.now(ZoneId.systemDefault()));
            // the plan's count holds only for the material it was counted from; material read in another version is counted as it was read
            QuizQuestionPoolLectureUnit countedRecord = countedRecords.get(lectureUnitId);
            int slides = countedRecord != null && material.fingerprint().equals(countedRecord.getFingerprint()) ? countedRecord.getSlideCount()
                    : HyperionQuizQuestionPoolMaterial.pageCount(numbered);
            return new UnitText(lines, notAssessable, slides, HyperionQuizQuestionPoolMaterial.render(lines, materialService.maxMaterialCharacters(), notAssessable));
        }
    }

    /**
     * Lists the competencies with the labels C1, C2, … in the given order, each with its title, cognitive level and description. A description
     * is edited as rich text and may hold HTML, of which only the text is shown.
     */
    static String competencyBlock(List<CourseCompetency> competencies) {
        List<String> blocks = new ArrayList<>();
        for (int index = 0; index < competencies.size(); index++) {
            CourseCompetency competency = competencies.get(index);
            String text = competency.getDescription() == null ? "" : sanitizeInput(Jsoup.parse(competency.getDescription()).text());
            String description = text.isBlank() ? "" : "\n" + text;
            blocks.add("[C" + (index + 1) + "] Competency: " + sanitizeInput(competency.getTitle()) + "\nIntended cognitive level: " + cognitiveLevel(competency) + description);
        }
        return String.join("\n\n", blocks);
    }

    /** The competency's Bloom level as the prompts name it; a competency without a level counts as UNDERSTAND. */
    private static String cognitiveLevel(CourseCompetency competency) {
        return competency.getTaxonomy() != null ? competency.getTaxonomy().name() : "UNDERSTAND";
    }
}
