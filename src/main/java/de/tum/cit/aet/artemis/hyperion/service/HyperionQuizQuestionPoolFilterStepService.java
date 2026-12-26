package de.tum.cit.aet.artemis.hyperion.service;

import static de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolBuildService.FAILURE_FILTER_UNUSABLE;
import static de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolBuildService.FAILURE_NO_VALID_QUESTION;
import static de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolBuildService.FAILURE_PAGES_TOO_LONG;
import static de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolBuildService.MAX_ATTEMPTS;
import static de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolGenerationService.noValidQuestion;
import static de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolGenerationService.optionOrderSeed;
import static de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolGenerationService.withShuffledOptions;
import static de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolSections.firstPagesOf;
import static de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolSections.pageOf;
import static de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolSections.sectionOf;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.hyperion.config.HyperionEnabled;
import de.tum.cit.aet.artemis.hyperion.domain.HyperionCourseSettings;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItem;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItemState;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizAnswerOptionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizQuestionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionFilterDecisionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationType;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolItemRepository;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolBuildService.Counters;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterial.MaterialLine;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolPreparationService.AfterEachCall;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolPreparationService.ItemMaterial;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolPreparationService.Materials;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolQuestionMapper.MappedQuestion;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolQuestionMapper.PoolQuestionOutput;

/**
 * Has the filter check the generated questions of a quiz question pool build for {@link HyperionQuizQuestionPoolBuildService}, one filter call at a time:
 * {@link #claimJudgeBatch} claims generated items of one lecture unit, language and question type, and {@link #judge} evens out option lengths that give the answer
 * away, shows {@link HyperionQuizQuestionFilterService} the pages the questions are about and applies its verdicts. A question the filter rejects, or whose repair
 * fails the checks of a generated question, goes back to {@link HyperionQuizQuestionPoolGenerationService} while its item has generation attempts left.
 */
@Service
@Lazy
@Conditional(HyperionEnabled.class)
public class HyperionQuizQuestionPoolFilterStepService {

    private static final Logger log = LoggerFactory.getLogger(HyperionQuizQuestionPoolFilterStepService.class);

    private final HyperionQuizQuestionFilterService filterService;

    private final HyperionQuizQuestionPoolMaterialService materialService;

    private final HyperionQuizQuestionPoolGenerationService generationService;

    private final QuizQuestionPoolItemRepository itemRepository;

    public HyperionQuizQuestionPoolFilterStepService(HyperionQuizQuestionFilterService filterService, HyperionQuizQuestionPoolMaterialService materialService,
            HyperionQuizQuestionPoolGenerationService generationService, QuizQuestionPoolItemRepository itemRepository) {
        this.filterService = filterService;
        this.materialService = materialService;
        this.generationService = generationService;
        this.itemRepository = itemRepository;
    }

    /**
     * Claims up to {@link HyperionQuizQuestionFilterService#QUESTIONS_PER_CALL} generated items of the lecture unit, language and question type
     * the oldest generated item belongs to, so one filter call checks them all; the oldest comes first.
     */
    List<QuizQuestionPoolItem> claimJudgeBatch(long courseId) {
        List<QuizQuestionPoolItem> generated = itemRepository.findAllByCourseIdAndState(courseId, QuizQuestionPoolItemState.GENERATED, PageRequest.of(0, 1));
        if (generated.isEmpty()) {
            return List.of();
        }
        QuizQuestionPoolItem first = generated.getFirst();
        List<QuizQuestionPoolItem> candidates = itemRepository
                .findAllOfUnitWithState(courseId, first.getLectureUnitId(), first.getLanguage(), first.getQuestionType(), QuizQuestionPoolItemState.GENERATED).stream()
                .sorted(Comparator.comparing((QuizQuestionPoolItem item) -> !item.getId().equals(first.getId())).thenComparing(QuizQuestionPoolItem::getId))
                .limit(HyperionQuizQuestionFilterService.QUESTIONS_PER_CALL).toList();
        List<QuizQuestionPoolItem> claimed = new ArrayList<>();
        for (QuizQuestionPoolItem candidate : candidates) {
            if (generationService.claim(candidate, QuizQuestionPoolItemState.GENERATED, QuizQuestionPoolItemState.FILTERING)) {
                claimed.add(candidate);
            }
        }
        return claimed;
    }

    /**
     * Returns a claimed item to the state it was claimed from, without counting an attempt, when the build stops before it works on the item; the
     * version check of the save leaves an item alone that another build took over meanwhile.
     */
    private void giveBack(QuizQuestionPoolItem item, QuizQuestionPoolItemState state) {
        item.setState(state);
        item.setClaimedAt(null);
        item.setUpdatedAt(ZonedDateTime.now(ZoneId.systemDefault()));
        generationService.saveIfStillOwned(item);
    }

    /** Removes a question that is generated again from its item, with everything a build or the filter recorded about it. */
    private static void discardQuestion(QuizQuestionPoolItem item) {
        item.setQuestion(null);
        item.setCompetencyIds(Set.of());
        item.setTestedLines(null);
        item.setSectionFirstPage(null);
        item.setSectionLastPage(null);
        item.setDecision(null);
        item.setAccepted(null);
        item.setGeneratorModel(null);
        item.setFilterAttempts(0);
    }

    /**
     * Checks a batch of generated items of one lecture unit with one filter call. The call shows the pages the questions are about: for each
     * question the two pages most of its named lines lie on, each with its neighbours, or the pages of its section when it names no line. When
     * the pages of all questions do not fit into the prompt's character budget, the questions whose pages no longer fit go back to wait for the
     * next filter call. An
     * accepted question is stored as it is and a repaired one in its repaired form, once it passes the checks of a generated question; a
     * rejected question, or one whose repair fails those checks, is generated again while its item has generation attempts left. Before the
     * filter call, the questions whose correct option is longer than every wrong option get their wrong options lengthened in one call; the
     * filter then checks the rewritten questions. When the build lost its lease, nothing more is stored and the items keep their claims.
     *
     * @param leaseKept renews the build's lease after every model call and stops further calls once a renewal failed
     */
    void judge(Course course, @Nullable Long userId, List<QuizQuestionPoolItem> batch, Materials materials, HyperionCourseSettings settings, Counters counters,
            AfterEachCall leaseKept) {
        ItemMaterial material = materials.materialFor(batch.getFirst().getLectureUnitId());
        if (material.stopped()) {
            if (!leaseKept.stopped()) {
                batch.forEach(item -> giveBack(item, QuizQuestionPoolItemState.GENERATED));
            }
            return;
        }
        List<QuizQuestionPoolItem> toCheck = checkable(batch, material, counters);
        if (toCheck.isEmpty()) {
            return;
        }
        boolean slides = material.lines().getFirst().part() == HyperionQuizQuestionPoolMaterial.Part.SLIDES;
        Map<Long, SortedSet<Integer>> pagesOfItem = pagesShown(toCheck, material, settings, counters);
        List<QuizQuestionPoolItem> shownItems = toCheck.stream().filter(item -> pagesOfItem.containsKey(item.getId())).toList();
        SortedSet<Integer> shownPages = new TreeSet<>();
        pagesOfItem.values().forEach(shownPages::addAll);
        List<MaterialLine> shownLines = material.lines().stream().filter(line -> shownPages.contains(line.page())).toList();
        String pagesBlock = HyperionQuizQuestionPoolMaterial.groundingBlock(material.unit(),
                HyperionQuizQuestionPoolMaterial.render(shownLines, materialService.maxMaterialCharacters(), material.notAssessable()));
        List<QuizQuestionPoolItem> toJudge = withoutLengthCues(course, userId, shownItems, pagesBlock, settings, counters, leaseKept);
        if (toJudge.isEmpty() || leaseKept.stopped()) {
            return;
        }
        List<HyperionQuizQuestionFilterService.Candidate> candidates = toJudge.stream()
                .map(item -> new HyperionQuizQuestionFilterService.Candidate(item.getQuestion(), item.getDifficulty(), pagesName(pagesOfItem.get(item.getId()), slides))).toList();
        List<HyperionQuizQuestionFilterService.@Nullable Verdict> verdicts = filterService.judge(course, userId, material.competencyBlock(), pagesBlock, candidates, leaseKept);
        if (leaseKept.stopped()) {
            log.warn("Quiz question pool of course [{}]: the build lost its lease during the filter call for {} questions; their verdicts are discarded", course.getId(),
                    toJudge.size());
            return;
        }
        for (int index = 0; index < toJudge.size(); index++) {
            applyVerdict(toJudge.get(index), verdicts.get(index), settings, counters);
        }
    }

    /**
     * The items of a batch the filter can check: an item whose unit's material cannot be read, or that holds no question, fails without another
     * attempt.
     */
    private List<QuizQuestionPoolItem> checkable(List<QuizQuestionPoolItem> batch, ItemMaterial material, Counters counters) {
        List<QuizQuestionPoolItem> toCheck = new ArrayList<>();
        for (QuizQuestionPoolItem item : batch) {
            if (material.failure() != null) {
                recordFilterFailure(item, material.failure(), counters);
            }
            else if (item.getQuestion() == null) {
                recordFilterFailure(item, FAILURE_NO_VALID_QUESTION, counters);
            }
            else {
                toCheck.add(item);
            }
        }
        return toCheck;
    }

    /**
     * Picks the pages one filter call shows for the items to check, see {@link #judge}: the questions are taken in order as long as their pages fit
     * into the prompt's character budget together with those of the questions before them. A question whose pages with their neighbours do not fit
     * is shown its named pages only. A question that names no line is judged alone on as much of its section as fits; one whose named pages alone
     * do not fit fails, and the others wait for the next filter call.
     *
     * @return the pages shown for each item the call judges, by item id; the items whose pages do not fit have no entry
     */
    private Map<Long, SortedSet<Integer>> pagesShown(List<QuizQuestionPoolItem> toCheck, ItemMaterial material, HyperionCourseSettings settings, Counters counters) {
        QuizQuestionGenerationType questionType = toCheck.getFirst().getQuestionType();
        List<List<MaterialLine>> sections = generationService.sectionsOf(material, questionType, settings);
        List<Integer> firstPages = firstPagesOf(sections);
        Map<String, Integer> pageOf = pageOf(material);
        Map<Long, SortedSet<Integer>> pagesOfItem = new HashMap<>();
        SortedSet<Integer> shownPages = new TreeSet<>();
        for (QuizQuestionPoolItem item : toCheck) {
            List<MaterialLine> section = sections.get(sectionOf(item.getTestedLines(), item.getSectionFirstPage(), item.getSectionLastPage(), firstPages, pageOf));
            SortedSet<Integer> pages = contextPages(item.getTestedLines(), pageOf, section);
            SortedSet<Integer> together = new TreeSet<>(shownPages);
            together.addAll(pages);
            if (!fitsTheBudget(material, together)) {
                // the neighbours of the pages a question names are a help, its named pages are required
                pages = citedPages(item.getTestedLines(), pageOf, section);
                together = new TreeSet<>(shownPages);
                together.addAll(pages);
            }
            // a question that names no line, from before questions named them, is judged alone on as much of its section as fits
            if (fitsTheBudget(material, together) || (pagesOfItem.isEmpty() && (item.getTestedLines() == null || item.getTestedLines().isEmpty()))) {
                shownPages.addAll(pages);
                pagesOfItem.put(item.getId(), pages);
            }
            else if (pagesOfItem.isEmpty()) {
                // not even the pages this question names fit into a prompt, so the filter cannot judge it against them
                recordFilterFailure(item, FAILURE_PAGES_TOO_LONG, counters);
            }
            else {
                // The pages of the questions so far and of this one do not fit into one prompt together; this question waits for the next filter
                // call, which shows its pages, so that no question is checked without the material it is about.
                giveBack(item, QuizQuestionPoolItemState.GENERATED);
            }
        }
        return pagesOfItem;
    }

    /** Whether the given pages of a unit's material fit into a prompt's character budget as a whole, see {@link HyperionQuizQuestionPoolMaterial#render}. */
    private boolean fitsTheBudget(ItemMaterial material, SortedSet<Integer> pages) {
        List<MaterialLine> lines = material.lines().stream().filter(line -> pages.contains(line.page())).toList();
        return HyperionQuizQuestionPoolMaterial.render(lines, Integer.MAX_VALUE, material.notAssessable()).length() < materialService.maxMaterialCharacters();
    }

    /**
     * Rewrites, in one call, the questions whose option lengths separate the correct from the wrong options, so that the length of an option
     * no longer gives the answer away in either direction. The options of a rewritten question replace those of the stored one when it is the
     * same question, passes the checks of a generated question, keeps which options are correct and no longer has that cue (see
     * {@link #usableLengthRepair}); otherwise its item is generated again while it has generation attempts left. A call that fails, or whose answer
     * cannot be read, says nothing about the questions: like a filter call that failed, it leaves each item its question for another attempt (see
     * {@link #applyVerdict}).
     *
     * @return the items to judge: those without the length cue and those whose rewritten question replaced the stored one; none when the build lost
     *         its lease during the call, which then stores nothing
     */
    private List<QuizQuestionPoolItem> withoutLengthCues(Course course, @Nullable Long userId, List<QuizQuestionPoolItem> items, String pagesBlock, HyperionCourseSettings settings,
            Counters counters, AfterEachCall leaseKept) {
        List<QuizQuestionPoolItem> cued = items.stream().filter(item -> HyperionQuizQuestionChecks.optionLengthsGiveAnswerAway(item.getQuestion())).toList();
        if (cued.isEmpty()) {
            return items;
        }
        List<@Nullable PoolQuestionOutput> rewritten = filterService.repairLength(course, userId, pagesBlock, cued.stream().map(QuizQuestionPoolItem::getQuestion).toList(),
                leaseKept);
        if (leaseKept.stopped()) {
            return List.of();
        }
        if (rewritten == null) {
            cued.forEach(item -> applyVerdict(item, null, settings, counters));
            log.info("Quiz question pool of course [{}]: the length repair call for {} questions failed; they keep their questions for another attempt", course.getId(),
                    cued.size());
            return items.stream().filter(item -> !cued.contains(item)).toList();
        }
        Set<Long> failed = new HashSet<>();
        for (int index = 0; index < cued.size(); index++) {
            QuizQuestionPoolItem item = cued.get(index);
            if (rewritten.get(index) == null) {
                // an answer without this question says nothing about it: as after a failed call, it keeps its question for another attempt
                failed.add(item.getId());
                applyVerdict(item, null, settings, counters);
                continue;
            }
            GeneratedQuizQuestionDTO repaired = usableLengthRepair(item.getQuestion(), rewritten.get(index), settings);
            if (repaired == null) {
                failed.add(item.getId());
                if (item.getGenerationAttempts() < MAX_ATTEMPTS) {
                    // the question is generated again, so the filter attempts of the discarded one do not count against the next
                    discardQuestion(item);
                }
                generationService.recordFailedQuestion(item, noValidQuestion(HyperionQuizQuestionChecks.Defect.CONSPICUOUS_LENGTH), true, counters);
            }
            else {
                item.setQuestion(repaired);
                counters.lengthRepaired++;
            }
        }
        log.info("Quiz question pool of course [{}]: evened out the option lengths of {} of {} questions whose option lengths gave the answer away", course.getId(),
                cued.size() - failed.size(), cued.size());
        return items.stream().filter(item -> !failed.contains(item.getId())).toList();
    }

    /**
     * Returns the original question with the rewritten options when the rewrite can replace them: it passes the checks of a generated question,
     * keeps the title and the stem of the original apart from case and whitespace, marks the same options correct in the same order and its
     * option lengths no longer separate the correct from the wrong options. A rewrite of another question, such as another one of the same call,
     * is not used, and the rewrite changes nothing but the options.
     *
     * @param original  the stored question
     * @param rewritten the question as the length repair wrote it, or {@code null}
     * @param settings  the course's settings
     * @return the original question with the rewritten options, or {@code null} when the rewrite cannot be used
     */
    static @Nullable GeneratedQuizQuestionDTO usableLengthRepair(GeneratedQuizQuestionDTO original, @Nullable PoolQuestionOutput rewritten, HyperionCourseSettings settings) {
        if (rewritten == null) {
            return null;
        }
        GeneratedQuizQuestionDTO question = HyperionQuizQuestionPoolQuestionMapper
                .mapRepair(rewritten, original.type(), settings.multipleChoiceMinCorrectOptions(), settings.multipleChoiceMaxCorrectOptions()).question();
        if (question == null || HyperionQuizQuestionChecks.optionLengthsGiveAnswerAway(question)
                || !HyperionQuizQuestionChecks.normalise(question.title()).equals(HyperionQuizQuestionChecks.normalise(original.title()))
                || !HyperionQuizQuestionChecks.normalise(question.questionText()).equals(HyperionQuizQuestionChecks.normalise(original.questionText()))) {
            return null;
        }
        List<Boolean> keyed = original.options().stream().map(GeneratedQuizAnswerOptionDTO::correct).toList();
        if (!question.options().stream().map(GeneratedQuizAnswerOptionDTO::correct).toList().equals(keyed)) {
            return null;
        }
        return new GeneratedQuizQuestionDTO(original.type(), original.title(), original.questionText(), question.options(), original.hint(), original.explanation());
    }

    /** Records that an item cannot be checked at all; it fails without another attempt. */
    private void recordFilterFailure(QuizQuestionPoolItem item, String failure, Counters counters) {
        item.setFilterAttempts(item.getFilterAttempts() + 1);
        item.setFailure(failure);
        item.setState(QuizQuestionPoolItemState.FAILED_FILTER);
        item.setClaimedAt(null);
        item.setUpdatedAt(ZonedDateTime.now(ZoneId.systemDefault()));
        if (generationService.saveIfStillOwned(item)) {
            counters.failed(failure);
        }
    }

    /** Applies the filter's verdict, or its absence, to one item and saves it. */
    private void applyVerdict(QuizQuestionPoolItem item, HyperionQuizQuestionFilterService.@Nullable Verdict verdict, HyperionCourseSettings settings, Counters counters) {
        int attempts = item.getFilterAttempts() + 1;
        item.setFilterAttempts(attempts);
        boolean repaired = false;
        if (verdict == null) {
            item.setFailure(FAILURE_FILTER_UNUSABLE);
            item.setState(attempts < MAX_ATTEMPTS ? QuizQuestionPoolItemState.GENERATED : QuizQuestionPoolItemState.FAILED_FILTER);
        }
        else {
            repaired = applyDecision(item, verdict, settings);
        }
        item.setClaimedAt(null);
        item.setUpdatedAt(ZonedDateTime.now(ZoneId.systemDefault()));
        if (generationService.saveIfStillOwned(item)) {
            countVerdict(item, repaired, counters);
        }
    }

    /**
     * Applies a verdict of the filter to an item: an accepted question, or a repaired one in its repaired form, is filtered; a rejected one, or one
     * whose repair cannot be taken, is generated again while its item has generation attempts left, see {@link #applyVerdict}.
     *
     * @return whether the item now holds the filter's repaired question
     */
    private boolean applyDecision(QuizQuestionPoolItem item, HyperionQuizQuestionFilterService.Verdict verdict, HyperionCourseSettings settings) {
        QuizQuestionFilterDecisionDTO decision = verdict.decision();
        boolean repaired = false;
        if (verdict.outcome() == HyperionQuizQuestionFilterService.Outcome.REPAIR) {
            MappedQuestion repair = HyperionQuizQuestionPoolQuestionMapper.mapRepair(verdict.repaired(), item.getQuestionType(), settings.multipleChoiceMinCorrectOptions(),
                    settings.multipleChoiceMaxCorrectOptions());
            if (repair.question() != null && HyperionQuizQuestionChecks.optionLengthsGiveAnswerAway(repair.question())) {
                // the length cue is evened out before the filter call; a repair that brings it back is not taken
                decision = verdict.rejectedRepair("The repaired question gives the answer away by the lengths of its options.");
            }
            else if (repair.question() != null) {
                item.setQuestion(withShuffledOptions(repair.question(), repairOrderSeed(item.getId(), item.getGenerationAttempts())));
                repaired = true;
            }
            else {
                decision = verdict.rejectedRepair("The repaired question was discarded: " + repair.defect() + ".");
            }
        }
        if (!decision.accepted() && item.getGenerationAttempts() < MAX_ATTEMPTS) {
            log.debug("Quiz question pool item [{}]: the filter rejected generation attempt {}, generating another question", item.getId(), item.getGenerationAttempts());
            discardQuestion(item);
            item.setFailure(null);
            item.setState(QuizQuestionPoolItemState.PENDING);
        }
        else {
            item.setDecision(decision);
            item.setAccepted(decision.accepted());
            item.setJudgeModel(filterService.getJudgeModel().isEmpty() ? null : filterService.getJudgeModel());
            item.setFailure(null);
            item.setState(QuizQuestionPoolItemState.FILTERED);
        }
        return repaired;
    }

    /** Counts the verdict that a saved item received, by the state the verdict left it in. */
    private static void countVerdict(QuizQuestionPoolItem item, boolean repaired, Counters counters) {
        if (item.getState() == QuizQuestionPoolItemState.FILTERED) {
            counters.judged++;
            if (Boolean.TRUE.equals(item.getAccepted())) {
                counters.accepted++;
                if (repaired) {
                    counters.repaired++;
                }
            }
            else {
                counters.rejected++;
            }
        }
        else if (item.getState() == QuizQuestionPoolItemState.FAILED_FILTER) {
            counters.failed(item.getFailure());
        }
        else if (item.getState() == QuizQuestionPoolItemState.PENDING) {
            counters.regenerated++;
        }
    }

    /**
     * Returns the pages (or paragraphs) a question is about: the pages its named lines lie on, each with its neighbours that the material has;
     * without named lines on the material's pages, the pages of its section.
     *
     * @param testedLines the IDs of the lines the question names, or {@code null}
     * @param pageOf      the page of every line of the material, by line ID
     * @param section     the lines of the section the question counts for, see {@link HyperionQuizQuestionPoolSections#sectionOf}
     * @return the pages in order
     */
    static SortedSet<Integer> contextPages(@Nullable List<String> testedLines, Map<String, Integer> pageOf, List<MaterialLine> section) {
        SortedSet<Integer> cited = citedPages(testedLines, pageOf, section);
        if (testedLines == null || testedLines.stream().noneMatch(pageOf::containsKey)) {
            return cited;
        }
        Set<Integer> existing = new HashSet<>(pageOf.values());
        SortedSet<Integer> pages = new TreeSet<>();
        cited.forEach(page -> List.of(page - 1, page, page + 1).stream().filter(existing::contains).forEach(pages::add));
        return pages;
    }

    /** The pages a question is about without their neighbours, see {@link #contextPages}: the material the filter must see to judge it. */
    static SortedSet<Integer> citedPages(@Nullable List<String> testedLines, Map<String, Integer> pageOf, List<MaterialLine> section) {
        SortedSet<Integer> pages = new TreeSet<>();
        if (testedLines != null) {
            testedLines.stream().map(pageOf::get).filter(Objects::nonNull).forEach(pages::add);
        }
        if (pages.isEmpty()) {
            section.forEach(line -> pages.add(line.page()));
        }
        return pages;
    }

    /**
     * Names pages as the filter prompt refers to them, joining consecutive pages, such as {@code pages 3 to 5 and 12 to 14} or {@code paragraph 2}.
     *
     * @param pages  the pages, not empty
     * @param slides whether the pages are slides rather than paragraphs of a text
     * @return the name
     */
    static String pagesName(SortedSet<Integer> pages, boolean slides) {
        List<String> runs = new ArrayList<>();
        Integer start = null;
        Integer previous = null;
        for (int page : pages) {
            if (start != null && page != previous + 1) {
                runs.add(pageRunName(start, previous));
                start = null;
            }
            if (start == null) {
                start = page;
            }
            previous = page;
        }
        runs.add(pageRunName(start, previous));
        return pagesNoun(pages.size() > 1, slides) + String.join(" and ", runs);
    }

    /** Names a run of consecutive pages, such as {@code 3 to 5}, or a single page. */
    private static String pageRunName(int start, int end) {
        return start == end ? String.valueOf(start) : start + " to " + end;
    }

    /** The word {@link #pagesName} puts before the pages, followed by a space. */
    private static String pagesNoun(boolean several, boolean slides) {
        if (slides) {
            return several ? "pages " : "page ";
        }
        return several ? "paragraphs " : "paragraph ";
    }

    /**
     * Returns the seed of the option order of a repaired question, another order than the one the question was generated with, so that the
     * repair's own order of its options, which may put a re-keyed option first, does not reach students.
     *
     * @param itemId  the item
     * @param attempt the generation attempt the repaired question replaces
     * @return the seed
     */
    static long repairOrderSeed(long itemId, int attempt) {
        return -optionOrderSeed(itemId, attempt);
    }
}
