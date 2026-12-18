package de.tum.cit.aet.artemis.hyperion.service;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.atlas.api.CourseCompetencyApi;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.exception.ApiConditionNotPresentException;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.hyperion.config.HyperionEnabled;
import de.tum.cit.aet.artemis.hyperion.domain.HyperionCourseSettings;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionDifficulty;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItem;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolLectureUnit;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationLanguage;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationType;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCellCountDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolItemUnitCompetencyDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolLectureUnitSummaryDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolPlanDTO;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolFigureDescriptionRepository;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolItemRepository;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolLectureUnitRepository;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterialService.SlideCount;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;

/**
 * Plans a course's quiz question pool: one cell per combination of lecture unit linked to a competency, language, question type and
 * difficulty, sized by the unit's slides and the course's settings. A unit linked to several competencies has one set of cells; the
 * generator names the competencies each of its questions assesses. Before planning, every lecture unit is reconciled with the material it
 * was last built from: the questions of a unit whose material changed or disappeared are deleted and generated anew, except those an
 * instructor edited or reviewed, which are kept, count towards their cells, lose their review mark and are marked as written for the earlier
 * material; the screening of the earlier material is cleared and the unit's slides are counted again.
 */
@Service
@Lazy
@Conditional(HyperionEnabled.class)
public class HyperionQuizQuestionPoolPlanService {

    private static final Logger log = LoggerFactory.getLogger(HyperionQuizQuestionPoolPlanService.class);

    private final HyperionQuizQuestionPoolMaterialService materialService;

    private final Optional<CourseCompetencyApi> courseCompetencyApi;

    private final QuizQuestionPoolItemRepository itemRepository;

    private final HyperionCourseSettingsService settingsService;

    private final QuizQuestionPoolLectureUnitRepository lectureUnitRepository;

    private final QuizQuestionPoolFigureDescriptionRepository figureDescriptionRepository;

    public HyperionQuizQuestionPoolPlanService(HyperionQuizQuestionPoolMaterialService materialService, Optional<CourseCompetencyApi> courseCompetencyApi,
            QuizQuestionPoolItemRepository itemRepository, HyperionCourseSettingsService settingsService, QuizQuestionPoolLectureUnitRepository lectureUnitRepository,
            QuizQuestionPoolFigureDescriptionRepository figureDescriptionRepository) {
        this.materialService = materialService;
        this.courseCompetencyApi = courseCompetencyApi;
        this.itemRepository = itemRepository;
        this.settingsService = settingsService;
        this.lectureUnitRepository = lectureUnitRepository;
        this.figureDescriptionRepository = figureDescriptionRepository;
    }

    /**
     * One cell of the pool grid.
     */
    public record Cell(long lectureUnitId, QuizQuestionGenerationLanguage language, QuizQuestionGenerationType questionType, QuizQuestionDifficulty difficulty) {
    }

    /**
     * Plans the target size of every cell of the grid, in a fixed order: for each lecture unit, its single-choice target and, while
     * multiple-choice questions are enabled, its multiple-choice target (see {@link #targetOf}) are split over the difficulties by the course's
     * shares. A difficulty whose share comes to no question gets no cell, and a unit without slides gets no cells at all.
     *
     * @param slidesByUnit the slides of every groundable lecture unit linked to at least one competency, by unit
     * @param language     the language to generate in
     * @param settings     the course's settings
     * @param batchSize    the questions one generation call asks for at most
     * @return the target per cell, ordered by lecture unit, question type, then difficulty
     */
    static Map<Cell, Integer> planCells(Map<Long, Integer> slidesByUnit, QuizQuestionGenerationLanguage language, HyperionCourseSettings settings, int batchSize) {
        List<QuizQuestionGenerationType> questionTypes = settings.multipleChoiceEnabled()
                ? List.of(QuizQuestionGenerationType.SINGLE_CHOICE, QuizQuestionGenerationType.MULTIPLE_CHOICE)
                : List.of(QuizQuestionGenerationType.SINGLE_CHOICE);
        QuizQuestionDifficulty[] difficulties = QuizQuestionDifficulty.values();
        Map<Cell, Integer> targets = new LinkedHashMap<>();
        for (Map.Entry<Long, Integer> unit : new TreeMap<>(slidesByUnit).entrySet()) {
            for (QuizQuestionGenerationType questionType : questionTypes) {
                int[] perDifficulty = perDifficulty(targetOf(unit.getValue(), questionType, settings, batchSize), settings);
                for (int index = 0; index < difficulties.length; index++) {
                    if (perDifficulty[index] > 0) {
                        targets.put(new Cell(unit.getKey(), language, questionType, difficulties[index]), perDifficulty[index]);
                    }
                }
            }
        }
        return targets;
    }

    /**
     * Returns how many questions of one type the pool plans for a lecture unit: its slides times the course's questions of that type per 10
     * slides, divided by 10 and rounded up to whole generation calls of {@code batchSize} questions, since a unit had better get a few
     * questions too many than too few. A text unit counts its paragraphs as slides. The plan sizes the unit's cells with it, and the build cuts the unit into sections by it and
     * gives every section its share.
     *
     * @param slides       the slides of the unit's material, see {@link HyperionQuizQuestionPoolMaterialService#slideCount}
     * @param questionType the question type
     * @param settings     the course's settings
     * @param batchSize    the questions one generation call asks for at most
     * @return the target, a multiple of {@code batchSize}; 0 for a unit without slides
     */
    static int targetOf(int slides, QuizQuestionGenerationType questionType, HyperionCourseSettings settings, int batchSize) {
        int perTenSlides = questionType == QuizQuestionGenerationType.MULTIPLE_CHOICE ? settings.multipleChoiceQuestionsPerTenSlides()
                : settings.singleChoiceQuestionsPerTenSlides();
        // Whole numbers keep the division exact: 100 slides at 3 questions per 10 slides come to 30 questions, three calls of ten.
        int calls = Math.ceilDiv(slides * perTenSlides, 10 * batchSize);
        return calls * batchSize;
    }

    /**
     * Splits the questions of one type that the pool plans for a lecture unit over the difficulties by the course's shares, see
     * {@link #splitByWeights}.
     *
     * @param count    the questions of the type planned for the unit, see {@link #targetOf}
     * @param settings the course's settings
     * @return the questions per difficulty, in the order of {@link QuizQuestionDifficulty#values()}
     */
    static int[] perDifficulty(int count, HyperionCourseSettings settings) {
        QuizQuestionDifficulty[] difficulties = QuizQuestionDifficulty.values();
        int[] percents = new int[difficulties.length];
        for (int index = 0; index < difficulties.length; index++) {
            percents[index] = settings.percentOf(difficulties[index]);
        }
        return splitByWeights(count, percents);
    }

    /**
     * Splits a count over parts in proportion to their weights so that the parts add up to the count: every part receives the whole number of
     * its share, and the remainder goes one by one to the parts with the largest fractions, earlier parts first on a tie. A part without weight
     * receives nothing.
     *
     * @param count   the count to split
     * @param weights the weights of the parts, such as shares in percent; all parts stay empty when they add up to 0
     * @return one part per weight, in the order of the weights
     */
    static int[] splitByWeights(int count, int[] weights) {
        long total = Arrays.stream(weights).asLongStream().sum();
        int[] parts = new int[weights.length];
        if (total == 0) {
            return parts;
        }
        long[] fractions = new long[weights.length];
        int assigned = 0;
        for (int index = 0; index < weights.length; index++) {
            long scaled = (long) count * weights[index];
            parts[index] = (int) (scaled / total);
            fractions[index] = scaled % total;
            assigned += parts[index];
        }
        for (int remainder = count - assigned; remainder > 0; remainder--) {
            int largest = 0;
            for (int index = 1; index < weights.length; index++) {
                if (fractions[index] > fractions[largest]) {
                    largest = index;
                }
            }
            parts[largest]++;
            fractions[largest] = -1;
        }
        return parts;
    }

    /**
     * Reconciles the course's lecture units with the material they were last built from and tops every cell of the pool up to its
     * target, creating the missing items in state {@link QuizQuestionPoolItemState#PENDING}. Cells exist for every lecture unit that is
     * linked to a competency, carries readable material and is not excluded. A unit whose material changed loses the items no instructor edited
     * or reviewed and the screening of its earlier material; an excluded unit loses all of its items and gets no cells. The slides of a new
     * unit, of a unit whose material changed and of a unit whose record lacks them are counted and stored.
     * New items take the indices above the highest index of their cell, so a cell whose items were partly deleted gets no duplicate index.
     *
     * @param course    the course
     * @param settings  the settings to plan the cells with
     * @param batchSize the questions one generation call asks for at most
     * @return the number of items created
     */
    public int enqueue(Course course, HyperionCourseSettings settings, int batchSize) {
        CourseCompetencyApi api = courseCompetencyApi.orElseThrow(() -> new ApiConditionNotPresentException(CourseCompetencyApi.class, "artemis.atlas.enabled"));
        List<Long> competencyIds = api.findAllForCourse(course.getId()).stream().map(CourseCompetency::getId).sorted().toList();
        Map<Long, QuizQuestionPoolLectureUnit> poolUnits = lectureUnitRepository.findAllByCourseId(course.getId()).stream()
                .collect(Collectors.toMap(QuizQuestionPoolLectureUnit::getLectureUnitId, Function.identity(), (first, second) -> first));
        ZonedDateTime now = ZonedDateTime.now();
        Map<Long, Integer> slidesByUnit = new TreeMap<>();
        Set<Long> reconciled = new HashSet<>();
        Map<Reconciliation, Integer> reconciliations = new EnumMap<>(Reconciliation.class);
        Map<Long, Set<Long>> linkedCompetencies = new HashMap<>();
        for (Map.Entry<Long, List<LectureUnit>> unitsOfCompetency : materialService.findGroundableUnits(competencyIds).entrySet()) {
            for (LectureUnit unit : unitsOfCompetency.getValue()) {
                linkedCompetencies.computeIfAbsent(unit.getId(), unitId -> new HashSet<>()).add(unitsOfCompetency.getKey());
                if (reconciled.add(unit.getId())) {
                    reconciliations.merge(reconcile(course, unit, poolUnits, slidesByUnit, now), 1, Integer::sum);
                }
            }
        }
        for (QuizQuestionPoolLectureUnit poolUnit : poolUnits.values()) {
            if (!reconciled.contains(poolUnit.getLectureUnitId()) && poolUnit.getId() != null && !poolUnit.isExcluded() && poolUnit.getFingerprint() != null) {
                reconciliations.merge(reconcileRemovedMaterial(course, poolUnit.getLectureUnitId(), now), 1, Integer::sum);
            }
        }
        lectureUnitRepository.saveAll(poolUnits.values().stream().filter(poolUnit -> poolUnit.getId() == null).toList());
        deleteItemsOfUnlinkedCompetencies(course.getId(), linkedCompetencies);
        Map<Cell, Integer> targets = planCells(slidesByUnit, languageOf(course), settings, batchSize);
        List<QuizQuestionPoolItem> created = missingItems(course, targets, countsByCell(course.getId()));
        itemRepository.saveAll(created);
        log.info("Quiz question pool of course [{}]: {} lecture units of {} competencies have lecture material, {} slides, {} cells, {} new items, units {}", course.getId(),
                slidesByUnit.size(), competencyIds.size(), slidesByUnit.values().stream().mapToInt(Integer::intValue).sum(), targets.size(), created.size(), reconciliations);
        return created.size();
    }

    /**
     * The items that top every cell up to its target, unsaved; they take the indices above the highest index of their cell.
     *
     * @param targets        the target of every cell
     * @param existingByCell the items of every cell and the highest item index of the cell
     * @return the new items
     */
    private static List<QuizQuestionPoolItem> missingItems(Course course, Map<Cell, Integer> targets, Map<Cell, QuizQuestionPoolCellCountDTO> existingByCell) {
        List<QuizQuestionPoolItem> created = new ArrayList<>();
        for (Map.Entry<Cell, Integer> target : targets.entrySet()) {
            Cell cell = target.getKey();
            QuizQuestionPoolCellCountDTO counts = existingByCell.get(cell);
            int existing = counts == null ? 0 : (int) counts.count();
            int nextIndex = counts == null ? 0 : Math.max(existing, counts.highestIndex() + 1);
            for (int index = nextIndex; index < nextIndex + target.getValue() - existing; index++) {
                QuizQuestionPoolItem item = new QuizQuestionPoolItem();
                item.setCourse(course);
                item.setLectureUnitId(cell.lectureUnitId());
                item.setLanguage(cell.language());
                item.setQuestionType(cell.questionType());
                item.setDifficulty(cell.difficulty());
                item.setItemIndex(index);
                created.add(item);
            }
        }
        return created;
    }

    /**
     * Deletes the items of the groundable lecture units whose competencies all lost their link to the unit, such as when the unit moved to
     * another competency: no draw takes them, yet they fill the unit's cells, so the build generates them anew for the competencies the unit
     * is linked to now. A generated question that assesses no competency any more, as after the only competency it assessed was deleted, goes as
     * well; pending items, which assess no competency yet, stay. Edited questions are deleted too, on purpose unlike a change of the material,
     * which keeps them tagged as outdated: a question that no competency linked to its unit can draw would otherwise stay in the pool forever.
     *
     * @param courseId           the course
     * @param linkedCompetencies the competencies of every groundable lecture unit, by lecture unit
     */
    private void deleteItemsOfUnlinkedCompetencies(long courseId, Map<Long, Set<Long>> linkedCompetencies) {
        Map<Long, List<QuizQuestionPoolItemUnitCompetencyDTO>> competenciesByItem = itemRepository.findCompetenciesOfItemsByCourseId(courseId).stream()
                .filter(row -> linkedCompetencies.containsKey(row.lectureUnitId())).collect(Collectors.groupingBy(QuizQuestionPoolItemUnitCompetencyDTO::itemId));
        List<Long> unlinked = new ArrayList<>(competenciesByItem.entrySet().stream()
                .filter(item -> item.getValue().stream().noneMatch(row -> linkedCompetencies.get(row.lectureUnitId()).contains(row.competencyId()))).map(Map.Entry::getKey)
                .toList());
        if (!linkedCompetencies.isEmpty()) {
            unlinked.addAll(itemRepository.findIdsOfQuestionsWithoutCompetencies(courseId, linkedCompetencies.keySet()));
        }
        if (!unlinked.isEmpty()) {
            int deleted = itemRepository.deleteAllByIdIn(unlinked);
            log.info("Quiz question pool of course [{}]: {} items whose competencies are no longer linked to their lecture unit deleted", courseId, deleted);
        }
    }

    private enum Reconciliation {
        NEW, UNCHANGED, CHANGED, MATERIAL_REMOVED, EXCLUDED
    }

    /**
     * Computes the pool a build would plan with the course's stored settings, without creating items. Excluded lecture units get no cells; a
     * change of a unit's material is only detected when a build reconciles the unit. The slides of a unit come from its record; a recorded
     * unit without a count gets its slides counted and stored, and a unit without a record is counted on every call until a build records
     * it, since a record created here could collide with the one a build creates for the unit at the same time.
     *
     * @param course    the course
     * @param batchSize the questions one generation call asks for at most
     * @return how many questions the pool holds once such a build is complete, and how many that build would add
     */
    public QuizQuestionPoolPlanDTO plan(Course course, int batchSize) {
        Map<Cell, Integer> targets = targetsOf(course, settingsService.getSettings(course.getId()), batchSize);
        Map<Cell, QuizQuestionPoolCellCountDTO> existingByCell = countsByCell(course.getId());
        int planned = 0;
        int missing = 0;
        for (Map.Entry<Cell, Integer> target : targets.entrySet()) {
            QuizQuestionPoolCellCountDTO counts = existingByCell.get(target.getKey());
            planned += target.getValue();
            missing += Math.max(0, target.getValue() - (counts == null ? 0 : (int) counts.count()));
        }
        return new QuizQuestionPoolPlanDTO(planned, missing);
    }

    /** The target of every cell under the given settings, over the groundable lecture units linked to a competency that are not excluded. */
    private Map<Cell, Integer> targetsOf(Course course, HyperionCourseSettings settings, int batchSize) {
        CourseCompetencyApi api = courseCompetencyApi.orElseThrow(() -> new ApiConditionNotPresentException(CourseCompetencyApi.class, "artemis.atlas.enabled"));
        List<Long> competencyIds = api.findAllForCourse(course.getId()).stream().map(CourseCompetency::getId).sorted().toList();
        Map<Long, QuizQuestionPoolLectureUnitSummaryDTO> summaries = lectureUnitRepository.findSummariesByCourseId(course.getId()).stream()
                .collect(Collectors.toMap(QuizQuestionPoolLectureUnitSummaryDTO::lectureUnitId, Function.identity(), (first, second) -> first));
        Map<Long, Integer> slidesByUnit = new TreeMap<>();
        for (List<LectureUnit> units : materialService.findGroundableUnits(competencyIds).values()) {
            for (LectureUnit unit : units) {
                QuizQuestionPoolLectureUnitSummaryDTO unitRecord = summaries.get(unit.getId());
                if (unitRecord == null || !unitRecord.excluded()) {
                    slidesByUnit.computeIfAbsent(unit.getId(), unitId -> recordedSlidesOf(course, unit, unitRecord));
                }
            }
        }
        return planCells(slidesByUnit, languageOf(course), settings, batchSize);
    }

    /**
     * The slides of a unit as its record holds them; counted from the unit's material when the record holds none, and then stored on the record
     * while the record names the material they were counted from, so that a count of material a build reconciled since never lands beside the
     * fingerprint of the newer material.
     */
    private int recordedSlidesOf(Course course, LectureUnit unit, @Nullable QuizQuestionPoolLectureUnitSummaryDTO unitRecord) {
        if (unitRecord != null && hasSlides(unitRecord.slideCount())) {
            return unitRecord.slideCount();
        }
        SlideCount counted = materialService.slideCount(unit);
        if (unitRecord != null) {
            lectureUnitRepository.updateSlideCount(course.getId(), unit.getId(), counted.fingerprint(), counted.slides(), ZonedDateTime.now(ZoneId.systemDefault()));
        }
        return counted.slides();
    }

    /** The count to store beside the given fingerprint: the counted slides when they were counted from that material, otherwise none. */
    private static @Nullable Integer storedCount(SlideCount counted, @Nullable String fingerprint) {
        return counted.fingerprint().equals(fingerprint) ? counted.slides() : null;
    }

    /**
     * Whether the count a record holds gives slides to plan with. A count of none is counted again, since it may stem from material that could not
     * be read for a while, and the fingerprint of the unchanged material would keep it otherwise.
     */
    private static boolean hasSlides(@Nullable Integer slideCount) {
        return slideCount != null && slideCount > 0;
    }

    /** The items of every cell and the highest item index of the cell. */
    private Map<Cell, QuizQuestionPoolCellCountDTO> countsByCell(long courseId) {
        return itemRepository.countByCellForCourse(courseId).stream()
                .collect(Collectors.toMap(count -> new Cell(count.lectureUnitId(), count.language(), count.questionType(), count.difficulty()), Function.identity()));
    }

    /**
     * Compares one lecture unit with the record of its last build and applies the consequences to the pool. A missing record is created
     * in {@code poolUnits}, unsaved, for the caller to insert; an existing one is updated through
     * {@link QuizQuestionPoolLectureUnitRepository#updateBuildState}, or {@link QuizQuestionPoolLectureUnitRepository#replaceMaterial} once the
     * questions of changed material are replaced, both leaving the exclusion an instructor may change meanwhile untouched.
     * The slides of a unit that is not excluded go to {@code slidesByUnit}: counted for a new unit, a unit whose material changed, a unit whose
     * fingerprint is brought to the current form and a unit whose record lacks them, and otherwise taken from its record. A count is stored only when it was counted from the
     * material the recorded
     * fingerprint names; a count of other material, such as the transcript a build fell back to while the unit's PDF could not be read, plans
     * this build only, and the next build counts again.
     */
    private Reconciliation reconcile(Course course, LectureUnit unit, Map<Long, QuizQuestionPoolLectureUnit> poolUnits, Map<Long, Integer> slidesByUnit, ZonedDateTime now) {
        long unitId = unit.getId();
        QuizQuestionPoolLectureUnit poolUnit = poolUnits.get(unitId);
        if (poolUnit == null) {
            SlideCount counted = materialService.slideCount(unit);
            poolUnit = new QuizQuestionPoolLectureUnit();
            poolUnit.setCourse(course);
            poolUnit.setLectureUnitId(unitId);
            poolUnit.setFingerprint(materialService.fingerprintOf(unit, null));
            poolUnit.setSlideCount(storedCount(counted, poolUnit.getFingerprint()));
            poolUnit.setLastBuiltAt(now);
            poolUnit.setUpdatedAt(now);
            poolUnits.put(unitId, poolUnit);
            slidesByUnit.put(unitId, counted.slides());
            return Reconciliation.NEW;
        }
        if (poolUnit.isExcluded()) {
            itemRepository.deleteAllByLectureUnit(course.getId(), unitId);
            return Reconciliation.EXCLUDED;
        }
        String fingerprint = materialService.fingerprintOf(unit, poolUnit.getFingerprint());
        Reconciliation reconciliation = Reconciliation.UNCHANGED;
        if (poolUnit.getFingerprint() == null) {
            reconciliation = Reconciliation.NEW;
        }
        // a fingerprint in the form of an earlier version that still describes the unit's material is brought to the current form below
        else if (!fingerprint.equals(poolUnit.getFingerprint()) && !materialService.isEarlierFingerprint(poolUnit.getFingerprint(), fingerprint)) {
            reconciliation = Reconciliation.CHANGED;
        }
        int slides;
        Integer storedSlides;
        // a count is kept only beside the fingerprint it was counted under; a fingerprint brought to the current form gets its slides counted again
        if (reconciliation == Reconciliation.UNCHANGED && fingerprint.equals(poolUnit.getFingerprint()) && hasSlides(poolUnit.getSlideCount())) {
            slides = poolUnit.getSlideCount();
            storedSlides = slides;
        }
        else {
            SlideCount counted = materialService.slideCount(unit);
            slides = counted.slides();
            storedSlides = storedCount(counted, fingerprint);
        }
        slidesByUnit.put(unitId, slides);
        // Material that returns after it was removed replaces what is left of the earlier one as well; a unit that was only excluded has nothing
        // left.
        if (reconciliation == Reconciliation.CHANGED || reconciliation == Reconciliation.NEW) {
            replaceQuestions(course.getId(), unitId, now, reconciliation == Reconciliation.CHANGED ? "changed" : "got material again");
            lectureUnitRepository.replaceMaterial(course.getId(), unitId, fingerprint, storedSlides, now);
            figureDescriptionRepository.deleteAllOfOtherMaterial(course.getId(), unitId);
        }
        else {
            lectureUnitRepository.updateBuildState(course.getId(), unitId, fingerprint, storedSlides, now);
        }
        return reconciliation;
    }

    /**
     * Applies the removal of a lecture unit's material: a unit that was built before but no longer yields readable material, or is no longer
     * linked to any competency, loses the items no instructor edited or reviewed, as {@link #replaceQuestions} describes, and its slide count, and
     * gets no cells until it has material again.
     */
    private Reconciliation reconcileRemovedMaterial(Course course, long unitId, ZonedDateTime now) {
        replaceQuestions(course.getId(), unitId, now, "lost its material");
        lectureUnitRepository.replaceMaterial(course.getId(), unitId, null, null, now);
        figureDescriptionRepository.deleteAllOfOtherMaterial(course.getId(), unitId);
        return Reconciliation.MATERIAL_REMOVED;
    }

    /**
     * Deletes the unit's items, which were generated from its earlier material, so the next build generates its questions anew. A question an
     * instructor edited or marked as reviewed is kept, since that work must not be lost when the slides are uploaded again; it is marked as
     * written for the earlier material and loses its review mark, which a new review gives back. The mark keeps it from later replacements as
     * well, so only an instructor deletes it. The questions left are marked after the others
     * are deleted, so that a question whose first edit or review mark is stored in between is either deleted before it, which then fails, or
     * marked after it, and a question whose edit is reverted or whose review mark is removed in between is marked as well. The caller records the new material afterwards with
     * {@link QuizQuestionPoolLectureUnitRepository#replaceMaterial}, which also clears what was read from the earlier material: each write
     * commits on its own, and a failure in between leaves the earlier fingerprint, so the next build finds the change again and repeats the
     * replacement, which deletes and marks only what is left: a reviewed question whose review the first attempt removed keeps its mark and stays.
     */
    private void replaceQuestions(long courseId, long unitId, ZonedDateTime now, String reason) {
        int deleted = itemRepository.deleteUneditedUnreviewedByLectureUnit(courseId, unitId);
        int kept = itemRepository.markMaterialChangedOfRemainingItems(courseId, unitId, now);
        log.info("Lecture unit [{}] of course [{}] {}: {} items deleted, {} edited or reviewed questions kept", unitId, courseId, reason, deleted, kept);
    }

    static QuizQuestionGenerationLanguage languageOf(Course course) {
        return course.getLanguage() == Language.GERMAN ? QuizQuestionGenerationLanguage.DE : QuizQuestionGenerationLanguage.EN;
    }

}
