package de.tum.cit.aet.artemis.hyperion.service;

import static de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolBuildService.FAILURE_CALL_FAILED;
import static de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolBuildService.FAILURE_NO_VALID_QUESTION;
import static de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolBuildService.MAX_ATTEMPTS;
import static de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolSections.MIN_RANGE_LINES;
import static de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolSections.byMissingDifficulty;
import static de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolSections.inCourseOrder;
import static de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolSections.nextSection;
import static de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolSections.pageOf;
import static de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolSections.questionsPerSection;
import static de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolSections.rangeCount;
import static de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolSections.rangeName;
import static de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolSections.shareOf;
import static de.tum.cit.aet.artemis.hyperion.service.HyperionUtils.getSanitizedCourseDescription;
import static de.tum.cit.aet.artemis.hyperion.service.HyperionUtils.getSanitizedCourseTitle;
import static de.tum.cit.aet.artemis.hyperion.service.HyperionUtils.sanitizeExerciseContent;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.admin.service.LLMTokenUsageService;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.hyperion.config.HyperionEnabled;
import de.tum.cit.aet.artemis.hyperion.domain.HyperionCourseSettings;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItem;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizAnswerOptionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizQuestionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationLanguage;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationType;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolPendingUnitDTO;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolItemRepository;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolBuildService.BuildRun;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolBuildService.Counters;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterial.MaterialLine;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolModelService.Model;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolPreparationService.AfterEachCall;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolPreparationService.ItemMaterial;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolPreparationService.Materials;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolQuestionMapper.MappedQuestion;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolQuestionMapper.PoolQuestionsOutput;
import de.tum.cit.aet.artemis.hyperion.service.HyperionStructuredOutputs.Answer;
import de.tum.cit.aet.artemis.hyperion.service.HyperionStructuredOutputs.Reading;

/**
 * Generates the questions of a quiz question pool build for {@link HyperionQuizQuestionPoolBuildService}, one generation call at a time. A unit is cut, per question
 * type, into consecutive sections of whole pages with about the same number of testable lines (see {@link HyperionQuizQuestionPoolSections}); {@link #claimBatch}
 * claims the pending items of the next call and picks the section it asks about, and {@link #generate} asks the pool's generator model for their questions and stores
 * every usable one. The conditional writes of an item under the claim of a build, {@link #claim} and {@link #saveIfStillOwned}, are used by the build and by
 * {@link HyperionQuizQuestionPoolFilterStepService} as well, and a question the filter step discards goes back to the pool through {@link #recordFailedQuestion}.
 */
@Service
@Lazy
@Conditional(HyperionEnabled.class)
public class HyperionQuizQuestionPoolGenerationService {

    private static final Logger log = LoggerFactory.getLogger(HyperionQuizQuestionPoolGenerationService.class);

    /** The quiz editor's system prompt; the pool's user prompt adds the page range, the line IDs and the competencies of the unit. */
    private static final String PROMPT_GENERATE_POOL_SYSTEM = "/prompts/hyperion/generate_quiz_questions_system.st";

    private static final String PROMPT_GENERATE_POOL_USER = "/prompts/hyperion/generate_quiz_question_pool_user.st";

    private static final String GENERATION_PIPELINE_ID = "HYPERION_QUIZ_POOL_GENERATION";

    /**
     * How the generator builds the wrong options of single- and multiple-choice questions, so that they need the lecture to rule out: a wrong
     * option that the question refutes or nobody would choose, a question that describes the answer and an option set in which only the correct
     * option differs in form let students answer without knowing the material.
     */
    private static final String WRONG_OPTION_INSTRUCTIONS = " Build each wrong option from one specific mistake that a student who knows the lecture only partly would "
            + "make, such as confusing the concept with a related one from the lecture, a true statement that does not answer the question, or a misreading of code, "
            + "a formula, a figure or a definition; "
            + "in a question that involves a calculation, a wrong option can be the result of a plausible miscalculation or of a logical flaw in the calculation "
            + "that a student could reasonably make. A wrong option must not be refuted by the question itself and must not be a choice that a student would rule "
            + "out without knowing the lecture. The question must not describe or name what a correct option says, and no correct option may reuse the wording "
            + "of the question. Write all options in the same form and formatting. When a question asks for advantages, causes, symptoms or remedies, make each "
            + "wrong option something of the same kind that belongs elsewhere, such as an advantage of another concept or a remedy for another problem, never the "
            + "opposite, such as a drawback or a harmful measure. Describe a situation in a question through its circumstances, not through the term, the defining "
            + "phrase or the emphasis that the lecture uses for the answer, and do not let the title hint at the answer. Before you output a question, check each "
            + "wrong option against the question text and replace it if the question itself rules it out or if it stands apart in form from the other options, such "
            + "as the only option without a reason or a set of \"only A\", \"only B\" and \"both\" options.";

    /**
     * How long the options of single- and multiple-choice questions are: about equally long, so that the length of an option gives the answer
     * away in neither direction. An instruction that wants the wrong options longer turns the cue around, and students then pick the shortest.
     */
    private static final String EQUAL_LENGTH_INSTRUCTION = " Write all options with about the same length and level of detail, so that the length of an option gives "
            + "nothing away: no option, correct or wrong, may stand out as clearly longer or shorter than the others.";

    /** A competency label of the generation prompt, {@code C} and the competency's position counted from 1. */
    private static final Pattern COMPETENCY_LABEL = Pattern.compile("[Cc](\\d{1,3})");

    private final HyperionQuizQuestionPoolModelService modelService;

    private final HyperionPromptTemplateService templateService;

    private final HyperionQuizQuestionPoolMaterialService materialService;

    private final LLMTokenUsageService llmTokenUsageService;

    private final QuizQuestionPoolItemRepository itemRepository;

    /** The questions one generation call asks for at most, the same {@code generation-batch-size} the build plans with and checks to be at least 1. */
    private final int generationBatchSize;

    public HyperionQuizQuestionPoolGenerationService(HyperionQuizQuestionPoolModelService modelService, HyperionPromptTemplateService templateService,
            HyperionQuizQuestionPoolMaterialService materialService, LLMTokenUsageService llmTokenUsageService, QuizQuestionPoolItemRepository itemRepository,
            @Value("${artemis.hyperion.quiz-pool.generation-batch-size:10}") int generationBatchSize) {
        this.modelService = modelService;
        this.templateService = templateService;
        this.materialService = materialService;
        this.llmTokenUsageService = llmTokenUsageService;
        this.itemRepository = itemRepository;
        this.generationBatchSize = generationBatchSize;
    }

    /**
     * The items one generation call serves and the section of their lecture unit it asks about.
     *
     * @param items   the claimed items, in the order the call lists their difficulties
     * @param section the lines of the section; empty when the unit's material cannot be read
     */
    record Batch(List<QuizQuestionPoolItem> items, List<MaterialLine> section) {
    }

    /**
     * A section of a lecture unit for the questions of one language and type, named by its first page, which stays the same while the settings
     * of a build do.
     *
     * @param lectureUnitId the lecture unit
     * @param language      the language of the questions
     * @param questionType  the question type
     * @param firstPage     the first page (or paragraph) of the section
     */
    record SectionOfUnit(long lectureUnitId, QuizQuestionGenerationLanguage language, QuizQuestionGenerationType questionType, int firstPage) {
    }

    /**
     * Claims the items of the next generation call. The build works through the course in its order (see {@link HyperionQuizQuestionPoolSections#inCourseOrder}) and serves the
     * first lecture unit and question type with pending items. Of the unit's sections (see {@link #sectionsOf}), the call goes to the first that
     * holds fewer questions than its share of the unit's target (see {@link HyperionQuizQuestionPoolSections#nextSection}) and asks for the missing ones, at most
     * {@link #generationBatchSize} and no more than {@code maxItems}, so that a build never generates more items than its limit allows. The
     * questions are counted by the lines they test (see {@link HyperionQuizQuestionPoolSections#questionsPerSection}), so a section that the questions of an earlier layout
     * already cover, as after the course raised its questions per 10 slides, receives only what it still lacks. The call takes pending items of the
     * unit and type whose difficulties follow the unit's missing questions (see {@link HyperionQuizQuestionPoolSections#byMissingDifficulty}). The choice depends only on the
     * stored items, so a call that failed is repeated with the same items. A section whose batch failed for good as a whole, such as one whose
     * calls the generator kept rejecting, is left to the next build, and so is a unit and type whose only short sections are such sections. When the unit's material cannot be
     * read, pending items
     * are claimed without a section and {@link #generate} records why they fail.
     *
     * @param run      the build, which serves its course with its material and settings and leaves the sections it gave up on to the next build
     * @param maxItems the most items the call may take
     */
    Batch claimBatch(BuildRun run, int maxItems) {
        int limit = Math.min(generationBatchSize, maxItems);
        for (QuizQuestionPoolPendingUnitDTO unit : inCourseOrder(itemRepository.findPendingUnits(run.courseId))) {
            Batch batch = claimBatchOf(run, unit, limit);
            if (batch != null) {
                return batch;
            }
        }
        return new Batch(List.of(), List.of());
    }

    /**
     * Claims the items of the next generation call of one lecture unit and question type, see {@link #claimBatch}.
     *
     * @param limit the most items the call may take
     * @return the batch, or {@code null} when the unit and type have no pending items or no section to go to
     */
    @Nullable
    private Batch claimBatchOf(BuildRun run, QuizQuestionPoolPendingUnitDTO unit, int limit) {
        long courseId = run.courseId;
        HyperionCourseSettings settings = run.settings;
        List<QuizQuestionPoolItem> pending = itemRepository.findAllOfUnitWithState(courseId, unit.lectureUnitId(), unit.language(), unit.questionType(),
                QuizQuestionPoolItemState.PENDING);
        if (pending.isEmpty()) {
            return null;
        }
        ItemMaterial material = run.materials.materialFor(unit.lectureUnitId());
        if (material.stopped()) {
            return new Batch(List.of(), List.of());
        }
        if (material.failure() != null) {
            return new Batch(claimAll(byMissingDifficulty(pending, limit)), List.of());
        }
        List<List<MaterialLine>> sections = sectionsOf(material, unit.questionType(), settings);
        int target = targetOf(material, unit.questionType(), settings);
        int[] questions = questionsPerSection(itemRepository.findQuestionSections(courseId, unit.lectureUnitId(), unit.language(), unit.questionType()), sections,
                pageOf(material));
        Set<Integer> givenUpHere = IntStream.range(0, sections.size())
                .filter(index -> run.givenUp.contains(new SectionOfUnit(unit.lectureUnitId(), unit.language(), unit.questionType(), sections.get(index).getFirst().page()))).boxed()
                .collect(Collectors.toSet());
        int section = nextSection(questions, target, givenUpHere);
        if (section < 0) {
            return null;
        }
        int missing = shareOf(section, sections.size(), target) - questions[section];
        if (log.isDebugEnabled()) {
            log.debug("Quiz question pool of course [{}]: lecture unit [{}], {}, section {} of {} ({}) holds {} of its {} questions", courseId, unit.lectureUnitId(),
                    unit.questionType(), section + 1, sections.size(), rangeName(sections.get(section)), questions[section], questions[section] + missing);
        }
        return new Batch(claimAll(byMissingDifficulty(pending, missing > 0 ? Math.min(missing, limit) : limit)), sections.get(section));
    }

    /** Claims the given pending items for generation, in their order; an item that changed since it was read is left out. */
    private List<QuizQuestionPoolItem> claimAll(List<QuizQuestionPoolItem> items) {
        List<QuizQuestionPoolItem> claimed = new ArrayList<>();
        for (QuizQuestionPoolItem item : items) {
            if (claim(item, QuizQuestionPoolItemState.PENDING, QuizQuestionPoolItemState.GENERATING)) {
                claimed.add(item);
            }
        }
        return claimed;
    }

    /**
     * The sections a unit's material is cut into for the questions of one type, one per call of the type's target (see {@link HyperionQuizQuestionPoolSections#rangeCount}), each
     * with at least {@link HyperionQuizQuestionPoolSections#MIN_RANGE_LINES} testable lines; fewer when the testable lines do not allow that many.
     */
    List<List<MaterialLine>> sectionsOf(ItemMaterial material, QuizQuestionGenerationType questionType, HyperionCourseSettings settings) {
        return HyperionQuizQuestionPoolMaterial.pageRanges(material.lines(), material.notAssessable(),
                rangeCount(targetOf(material, questionType, settings), testableLines(material), generationBatchSize), MIN_RANGE_LINES);
    }

    /**
     * The number of questions of one type the plan gave the item's lecture unit, from the slides the plan counted, see
     * {@link HyperionQuizQuestionPoolPlanService#targetOf}.
     */
    private int targetOf(ItemMaterial material, QuizQuestionGenerationType questionType, HyperionCourseSettings settings) {
        return HyperionQuizQuestionPoolPlanService.targetOf(material.slides(), questionType, settings, generationBatchSize);
    }

    /**
     * The unit's lines that hold something to test, not counting speech attached to a page or the description of a figure on a page with lines
     * to test of its own, so that a unit's sections do not depend on its transcript or visual analysis (see
     * {@link HyperionQuizQuestionPoolMaterial#countedLines}).
     */
    private static int testableLines(ItemMaterial material) {
        return HyperionQuizQuestionPoolMaterial.countedLines(material.lines(), material.notAssessable()).size();
    }

    boolean claim(QuizQuestionPoolItem item, QuizQuestionPoolItemState from, QuizQuestionPoolItemState to) {
        ZonedDateTime now = ZonedDateTime.now(ZoneId.systemDefault());
        if (itemRepository.claim(item.getId(), from, to, now, item.getVersion()) != 1) {
            return false;
        }
        item.setState(to);
        item.setClaimedAt(now);
        item.setUpdatedAt(now);
        item.setVersion(item.getVersion() + 1);
        return true;
    }

    /**
     * Generates the questions of a batch with one call and stores every usable one; an item without one goes back to the pool while it has attempts left.
     * A question tests the lines it names of the requested section; one that names lines but none of the section, such as lines of another section
     * or IDs the material does not have, is no usable question, since it would count for another section. A question that names no line counts
     * for the section it was generated on. When the build lost its lease during the call, nothing is stored and
     * the items keep their claims.
     *
     * @param leaseKept renews the build's lease after every model call and stops further calls once a renewal failed
     * @return whether the generator answered the call; {@code false} when the call failed, the build lost its lease or the unit's material could not be read
     */
    boolean generate(Course course, @Nullable Long userId, Batch claimed, Materials materials, HyperionCourseSettings settings, Counters counters, AfterEachCall leaseKept) {
        List<QuizQuestionPoolItem> batch = claimed.items();
        QuizQuestionPoolItem first = batch.getFirst();
        ItemMaterial material = materials.materialFor(first.getLectureUnitId());
        if (material.failure() != null) {
            log.warn("Quiz question pool of course [{}]: {} items of lecture unit [{}] cannot be generated: {}", course.getId(), batch.size(), first.getLectureUnitId(),
                    material.failure());
            batch.forEach(item -> recordGenerationFailure(item, material.failure(), false, counters));
            return false;
        }

        String systemPrompt = templateService.render(PROMPT_GENERATE_POOL_SYSTEM, Map.of());
        String userPrompt = userPrompt(course, claimed, material, settings);

        Answer<PoolQuestionsOutput> answer;
        try {
            answer = askGenerator(course, userId, systemPrompt, userPrompt, leaseKept);
            if (answer.reading() == Reading.EMPTY || answer.reading() == Reading.CUT_OFF) {
                // The generator answered, so a failure of the call asked once more does not say that it is unavailable.
                counters.callAnswered();
                // A reasoning model sometimes spends its whole answer on reasoning and returns no text; the same prompt usually succeeds when asked once more.
                log.info("Quiz question pool of course [{}]: the generation answer for lecture unit [{}] was {}; asking once more", course.getId(), first.getLectureUnitId(),
                        answer.reading());
                answer = askGenerator(course, userId, systemPrompt, userPrompt, leaseKept);
            }
        }
        catch (Exception e) {
            log.warn("Generation of {} pool questions for lecture unit [{}] in course [{}] failed", batch.size(), first.getLectureUnitId(), course.getId(), e);
            counters.callFailed(batch.stream().map(QuizQuestionPoolItem::getId).toList());
            batch.forEach(item -> recordGenerationFailure(item, FAILURE_CALL_FAILED, true, counters));
            return false;
        }
        if (answer.reading() == Reading.STOPPED) {
            log.warn("Quiz question pool of course [{}]: the build lost its lease during the generation call for lecture unit [{}]; its {} questions are discarded", course.getId(),
                    first.getLectureUnitId(), batch.size());
            return false;
        }
        counters.callAnswered();
        if (answer.reading() != Reading.STRICT) {
            log.info("Quiz question pool of course [{}]: the generation answer for lecture unit [{}] was read as {}", course.getId(), first.getLectureUnitId(), answer.reading());
        }

        List<MappedQuestion> questions = HyperionQuizQuestionPoolQuestionMapper.mapQuestions(answer, first.getQuestionType(), course.getId(),
                batch.stream().map(item -> correctOptionCountFor(item, settings)).toList(), settings.multipleChoiceMaxCorrectOptions());
        // A question counts for the section of the lines it tests (see sectionOf), so it tests only the lines of the requested section.
        Set<String> sectionLineIds = claimed.section().stream().map(MaterialLine::id).collect(Collectors.toSet());
        int usable = 0;
        int otherDifficulty = 0;
        for (int index = 0; index < batch.size(); index++) {
            QuizQuestionPoolItem item = batch.get(index);
            MappedQuestion mapped = questions.get(index);
            if (storeGenerated(item, mapped, claimed.section(), sectionLineIds, material, course.getId(), counters)) {
                usable++;
                if (namesOtherDifficulty(mapped, item)) {
                    otherDifficulty++;
                }
            }
        }
        if (usable < batch.size()) {
            log.warn("Generation for lecture unit [{}] in course [{}] yielded {} usable questions for {} items", first.getLectureUnitId(), course.getId(), usable, batch.size());
        }
        if (otherDifficulty > 0) {
            log.info("Quiz question pool of course [{}]: {} of {} questions for lecture unit [{}] name another difficulty than their position asked for", course.getId(),
                    otherDifficulty, usable, first.getLectureUnitId());
        }
        return true;
    }

    /** Whether a generated question names another difficulty than the position of its item asked for; one that names none does not. */
    private static boolean namesOtherDifficulty(MappedQuestion mapped, QuizQuestionPoolItem item) {
        return mapped.difficulty() != null && mapped.difficulty() != item.getDifficulty().getPromptValue();
    }

    /**
     * Stores the question a generation call returned for an item when it is usable, see {@link #generate}: a question that names lines, but
     * none of the requested section, is no usable question; its item records why.
     *
     * @param section        the lines of the section the call asked about
     * @param sectionLineIds the IDs of those lines
     * @return whether the question was usable and stored
     */
    private boolean storeGenerated(QuizQuestionPoolItem item, MappedQuestion mapped, List<MaterialLine> section, Set<String> sectionLineIds, ItemMaterial material, long courseId,
            Counters counters) {
        if (mapped.question() == null) {
            recordGenerationFailure(item, noValidQuestion(mapped.defect()), true, counters);
            return false;
        }
        List<String> testedLines = mapped.lines().stream().filter(sectionLineIds::contains).distinct().toList();
        if (!mapped.lines().isEmpty() && testedLines.isEmpty()) {
            recordGenerationFailure(item, noValidQuestion(HyperionQuizQuestionChecks.Defect.OUTSIDE_SECTION), true, counters);
            return false;
        }
        int attempt = item.getGenerationAttempts() + 1;
        item.setQuestion(withShuffledOptions(mapped.question(), optionOrderSeed(item.getId(), attempt)));
        item.setCompetencyIds(competencyIdsOf(mapped.competencyLabels(), material.competencies(), courseId, item.getLectureUnitId()));
        item.setTestedLines(testedLines);
        item.setSectionFirstPage(section.getFirst().page());
        item.setSectionLastPage(section.getLast().page());
        item.setGeneratorModel(modelService.generatorModel());
        item.setGenerationAttempts(attempt);
        item.setFailure(null);
        item.setState(QuizQuestionPoolItemState.GENERATED);
        item.setClaimedAt(null);
        item.setUpdatedAt(ZonedDateTime.now(ZoneId.systemDefault()));
        if (saveIfStillOwned(item)) {
            counters.generated++;
        }
        return true;
    }

    /** The user prompt of the generation call for a batch: the material of its unit, the range of its section and the questions it asks for. */
    private String userPrompt(Course course, Batch claimed, ItemMaterial material, HyperionCourseSettings settings) {
        List<QuizQuestionPoolItem> batch = claimed.items();
        QuizQuestionPoolItem first = batch.getFirst();
        String range = HyperionQuizQuestionPoolMaterial.render(claimed.section(), materialService.maxMaterialCharacters(), material.notAssessable());
        // the range leaves out the lines that hold nothing to test, such as a title on its first page, so the focus names the lines it shows
        List<String> shownEnds = HyperionQuizQuestionPoolMaterial.firstAndLastShown(range);
        String firstLine = shownEnds.isEmpty() ? claimed.section().getFirst().id() : shownEnds.getFirst();
        String lastLine = shownEnds.isEmpty() ? claimed.section().getLast().id() : shownEnds.getLast();
        return templateService.renderObject(PROMPT_GENERATE_POOL_USER,
                Map.ofEntries(Map.entry("courseTitle", getSanitizedCourseTitle(course)), Map.entry("courseDescription", getSanitizedCourseDescription(course)),
                        Map.entry("groundingBlock", material.groundingBlock()), Map.entry("competencies", material.competencyBlock()),
                        Map.entry("rangeName", rangeName(claimed.section())), Map.entry("firstLine", firstLine), Map.entry("lastLine", lastLine),
                        Map.entry("range", sanitizeExerciseContent(range)), Map.entry("language", first.getLanguage().getValue()),
                        Map.entry("questionType", first.getQuestionType().getValue()), Map.entry("numberOfQuestions", batch.size()),
                        Map.entry("optionCount", HyperionQuizQuestionChecks.optionCountFor(first.getQuestionType())),
                        Map.entry("correctOptionCounts", correctOptionCounts(batch, settings)), Map.entry("optionInstructions", optionInstructions(first.getQuestionType())),
                        Map.entry("difficulties", batch.stream().map(item -> String.valueOf(item.getDifficulty().getPromptValue())).collect(Collectors.joining(", "))),
                        Map.entry("format", HyperionQuizQuestionPoolQuestionMapper.OUTPUT.format())));
    }

    private Answer<PoolQuestionsOutput> askGenerator(Course course, @Nullable Long userId, String systemPrompt, String userPrompt, BooleanSupplier afterEachCall) {
        return modelService.ask(Model.GENERATOR, systemPrompt, userPrompt, HyperionQuizQuestionPoolQuestionMapper.OUTPUT,
                HyperionQuizQuestionPoolModelService.usageTracker(llmTokenUsageService, GENERATION_PIPELINE_ID, course.getId(), userId), afterEachCall);
    }

    /**
     * Resolves the competency labels the model gave a question to the competencies linked to the question's lecture unit; the call listed
     * them as {@code C1}, {@code C2}, … in this order. Labels that name none of them are ignored, and a question left without a competency
     * assesses all of them.
     *
     * @param labels        the labels the model gave the question
     * @param competencies  the competencies linked to the unit, in the order the call listed them
     * @param courseId      the course, for logging
     * @param lectureUnitId the unit, for logging
     * @return the ids of the competencies the question assesses
     */
    static Set<Long> competencyIdsOf(List<String> labels, List<CourseCompetency> competencies, long courseId, long lectureUnitId) {
        Set<Long> ids = new TreeSet<>();
        for (String label : labels) {
            int index = competencyIndexOf(label);
            if (index >= 0 && index < competencies.size()) {
                ids.add(competencies.get(index).getId());
            }
        }
        if (ids.isEmpty()) {
            log.info("Quiz question pool of course [{}]: a question of lecture unit [{}] named none of the unit's competencies ({}); it assesses all of them", courseId,
                    lectureUnitId, labels);
            competencies.forEach(competency -> ids.add(competency.getId()));
        }
        return ids;
    }

    /** The zero-based position a label such as {@code C2} or {@code c2} names, or -1 for anything else. */
    private static int competencyIndexOf(@Nullable String label) {
        if (label == null) {
            return -1;
        }
        Matcher matcher = COMPETENCY_LABEL.matcher(label.strip());
        return matcher.matches() ? Integer.parseInt(matcher.group(1)) - 1 : -1;
    }

    /**
     * Returns how many answer options a question generated for the item must mark correct: one for single-choice and true-false
     * items, and for multiple-choice items every count of the course's range in turn over the pool's items, so that a unit's
     * multiple-choice questions vary in their number of correct options.
     *
     * @param item     a persisted item
     * @param settings the course's settings, whose correct-option range applies to multiple-choice items
     * @return the number of correct options
     */
    static int correctOptionCountFor(QuizQuestionPoolItem item, HyperionCourseSettings settings) {
        if (item.getQuestionType() != QuizQuestionGenerationType.MULTIPLE_CHOICE) {
            return 1;
        }
        int range = settings.multipleChoiceMaxCorrectOptions() - settings.multipleChoiceMinCorrectOptions() + 1;
        return settings.multipleChoiceMinCorrectOptions() + (int) (item.getId() % range);
    }

    /**
     * Returns the failure of an item for which the model wrote no usable question, naming the defect.
     *
     * @param defect why the item's question was discarded
     * @return {@code NO_VALID_QUESTION:<defect>}
     */
    static String noValidQuestion(HyperionQuizQuestionChecks.Defect defect) {
        return FAILURE_NO_VALID_QUESTION + ":" + defect.name();
    }

    /**
     * Returns the seed of the option order of an item's question: the same item and generation attempt give the same order, and every
     * new attempt gives a new one.
     *
     * @param itemId  the item
     * @param attempt the generation attempt that wrote the question, counted from 1
     * @return the seed
     */
    static long optionOrderSeed(long itemId, int attempt) {
        return 31 * itemId + attempt;
    }

    /**
     * Returns the question with its answer options in random order; every option keeps its text, its correctness and its explanation. Models
     * tend to write the correct options first, so a question is shuffled once after it passes the structural checks, and the filter,
     * reviewers and quizzes see this order.
     *
     * @param question a question that passed the structural checks
     * @param seed     the seed of the order, see {@link #optionOrderSeed(long, int)}
     * @return the question with shuffled options
     */
    static GeneratedQuizQuestionDTO withShuffledOptions(GeneratedQuizQuestionDTO question, long seed) {
        List<GeneratedQuizAnswerOptionDTO> options = new ArrayList<>(question.options());
        Collections.shuffle(options, new SplittableRandom(seed));
        return new GeneratedQuizQuestionDTO(question.type(), question.title(), question.questionText(), List.copyOf(options), question.hint(), question.explanation());
    }

    /**
     * Returns the sentences of the generation prompt about the answer options, each with a leading space: every wrong option stems from a
     * mistake a student who knows the lecture only partly would make, neither the question nor the form of the options gives the answer away,
     * all options are about equally long, so that length hints at the answer in neither direction, and a multiple-choice question must not say
     * how many of its options are correct,
     * which the prompt lists per question. True-false questions, whose options are "True" and "False", get none.
     *
     * @param questionType the question type of the batch
     * @return the sentences
     */
    static String optionInstructions(QuizQuestionGenerationType questionType) {
        return switch (questionType) {
            case SINGLE_CHOICE -> WRONG_OPTION_INSTRUCTIONS + EQUAL_LENGTH_INSTRUCTION;
            case MULTIPLE_CHOICE -> WRONG_OPTION_INSTRUCTIONS + EQUAL_LENGTH_INSTRUCTION + " Never say in a question how many of its options are correct (not \"Which two "
                    + "statements ...\", not \"(2 answers)\", and no singular such as \"Which statement ...\" or \"the single best ...\"): students must judge every option "
                    + "on its own.";
            case TRUE_FALSE -> "";
        };
    }

    /** The number of correct options of every question of the batch, as the prompt states it: one line per question. */
    static String correctOptionCounts(List<QuizQuestionPoolItem> batch, HyperionCourseSettings settings) {
        if (batch.getFirst().getQuestionType() != QuizQuestionGenerationType.MULTIPLE_CHOICE) {
            return "- every question: exactly 1 correct option";
        }
        int optionCount = HyperionQuizQuestionChecks.optionCountFor(QuizQuestionGenerationType.MULTIPLE_CHOICE);
        List<String> lines = new ArrayList<>();
        for (int index = 0; index < batch.size(); index++) {
            int correct = correctOptionCountFor(batch.get(index), settings);
            lines.add("- question " + (index + 1) + ": exactly " + correct + " of its " + optionCount + " options correct, " + (optionCount - correct) + " wrong");
        }
        return String.join("\n", lines);
    }

    /**
     * Saves an item this worker claimed. The version check in the save detects that another node released the claim as stale and took the
     * item over in the meantime; this worker's result is then discarded and the stored row stays as the other node left it.
     *
     * @param item the claimed item with this worker's result
     * @return {@code true} when the item was saved, {@code false} when the claim was lost
     */
    boolean saveIfStillOwned(QuizQuestionPoolItem item) {
        try {
            itemRepository.save(item);
            return true;
        }
        catch (OptimisticLockingFailureException _) {
            log.warn("Quiz question pool item [{}] was taken over by another node while this node worked on it; discarding this node's result", item.getId());
            return false;
        }
    }

    private void recordGenerationFailure(QuizQuestionPoolItem item, String failure, boolean retryable, Counters counters) {
        item.setGenerationAttempts(item.getGenerationAttempts() + 1);
        recordFailedQuestion(item, failure, retryable, counters);
    }

    /** Records that the item's question failed, with the generation attempt that wrote it counted already. */
    void recordFailedQuestion(QuizQuestionPoolItem item, String failure, boolean retryable, Counters counters) {
        item.setFailure(failure);
        item.setState(retryable && item.getGenerationAttempts() < MAX_ATTEMPTS ? QuizQuestionPoolItemState.PENDING : QuizQuestionPoolItemState.FAILED_GENERATION);
        item.setClaimedAt(null);
        item.setUpdatedAt(ZonedDateTime.now(ZoneId.systemDefault()));
        if (saveIfStillOwned(item) && item.getState() == QuizQuestionPoolItemState.FAILED_GENERATION) {
            counters.failed(failure);
        }
    }
}
