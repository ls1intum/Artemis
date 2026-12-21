package de.tum.cit.aet.artemis.hyperion.service;

import java.time.ZonedDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionDifficulty;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItem;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationType;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolPendingUnitDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolQuestionSectionDTO;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolItemRepository;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterial.MaterialLine;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolPreparationService.ItemMaterial;

/**
 * The sections of a lecture unit that the generation calls of a quiz question pool build go to, as {@link HyperionQuizQuestionPoolGenerationService} plans them: the
 * order in which a build works through the course ({@link #inCourseOrder}), into how many sections a unit is cut for the questions of one type ({@link #rangeCount}),
 * the share of the unit's target each section is to hold ({@link #shareOf}), the section a question counts for ({@link #sectionOf}), the section the next call goes to
 * ({@link #nextSection}) and the pending items that call takes ({@link #byMissingDifficulty}).
 */
final class HyperionQuizQuestionPoolSections {

    /** The fewest testable lines a section of a lecture unit holds, so that a call's questions find enough different lines to test. */
    static final int MIN_RANGE_LINES = 25;

    private HyperionQuizQuestionPoolSections() {
    }

    /**
     * Orders the lecture units and question types with pending items as a build works through them: the units by the start date of their
     * lecture, lectures without a start date last, then by lecture, by their place in the lecture and by id, and the question types of a unit in
     * the order of {@link QuizQuestionGenerationType}.
     *
     * @param units the lecture units, languages and question types with pending items
     * @return them in the order of the course
     */
    static List<QuizQuestionPoolPendingUnitDTO> inCourseOrder(Collection<QuizQuestionPoolPendingUnitDTO> units) {
        return units.stream()
                .sorted(Comparator.comparing(QuizQuestionPoolPendingUnitDTO::lectureStartDate, Comparator.nullsLast(Comparator.comparing(ZonedDateTime::toInstant)))
                        .thenComparingLong(QuizQuestionPoolPendingUnitDTO::lectureId).thenComparingInt(QuizQuestionPoolPendingUnitDTO::lectureUnitOrder)
                        .thenComparingLong(QuizQuestionPoolPendingUnitDTO::lectureUnitId).thenComparing(QuizQuestionPoolPendingUnitDTO::questionType)
                        .thenComparing(QuizQuestionPoolPendingUnitDTO::language))
                .toList();
    }

    /** The page (or paragraph) of every line of a unit's material, by line ID. */
    static Map<String, Integer> pageOf(ItemMaterial material) {
        return material.lines().stream().collect(Collectors.toMap(MaterialLine::id, MaterialLine::page, (first, second) -> first));
    }

    /**
     * Returns into how many sections a lecture unit is cut for the questions of one type: one per call of {@code questionsPerCall}
     * questions, but no more than leave every section {@link #MIN_RANGE_LINES} testable lines, and at least one. A unit too small for its
     * questions thus gets fewer sections, each with a larger share.
     *
     * @param questions        the questions of the type the plan gives the unit, a multiple of {@code questionsPerCall}
     * @param testableLines    the unit's lines that hold something to test
     * @param questionsPerCall the questions one generation call asks for at most
     * @return the number of sections
     */
    static int rangeCount(int questions, int testableLines, int questionsPerCall) {
        return Math.clamp(Math.ceilDiv(questions, questionsPerCall), 1, Math.max(1, testableLines / MIN_RANGE_LINES));
    }

    /**
     * Returns the share of one section of a unit's target: the target split as evenly as possible over the sections, later sections taking
     * the remainder.
     *
     * @param section  the index of the section, from 0
     * @param sections the number of sections
     * @param target   the questions of the type the plan gives the unit
     * @return the questions the section is to hold
     */
    static int shareOf(int section, int sections, int target) {
        return (int) ((long) (section + 1) * target / sections - (long) section * target / sections);
    }

    /**
     * Returns the section the next call of a lecture unit and question type goes to: the first that holds fewer questions than its share,
     * leaving out the sections the build gave up on. When every section holds its share while items are pending, as when the course lowered its
     * questions per 10 slides with items left to generate, the call goes to the section with the fewest questions for its share, the earlier one on
     * a tie. When only sections the build gave up on fall short, the pending items wait for the next build rather than overfill another section.
     *
     * @param questions the questions of every section, see {@link #questionsPerSection}
     * @param target    the questions of the type the plan gives the unit
     * @param givenUp   the indices of the sections the build gave up on
     * @return the index of the section, from 0, or -1 when the call has no section to go to
     */
    static int nextSection(int[] questions, int target, Set<Integer> givenUp) {
        int fewest = -1;
        boolean shortButGivenUp = false;
        for (int section = 0; section < questions.length; section++) {
            int missing = shareOf(section, questions.length, target) - questions[section];
            if (givenUp.contains(section)) {
                shortButGivenUp |= missing > 0;
            }
            else if (missing > 0) {
                return section;
            }
            else if (fewest < 0 || missing > shareOf(fewest, questions.length, target) - questions[fewest]) {
                fewest = section;
            }
        }
        return shortButGivenUp ? -1 : fewest;
    }

    /**
     * Counts the questions of one lecture unit and question type per section, each for the section {@link #sectionOf} names.
     *
     * @param questions where the questions lie, see {@link QuizQuestionPoolItemRepository#findQuestionSections}
     * @param sections  the unit's current sections, in order
     * @param pageOf    the page of every line of the unit's material, by line ID
     * @return the questions of every section, in the order of the sections
     */
    static int[] questionsPerSection(List<QuizQuestionPoolQuestionSectionDTO> questions, List<List<MaterialLine>> sections, Map<String, Integer> pageOf) {
        List<Integer> firstPages = firstPagesOf(sections);
        int[] counts = new int[sections.size()];
        for (QuizQuestionPoolQuestionSectionDTO question : questions) {
            counts[sectionOf(question.testedLines(), question.sectionFirstPage(), question.sectionLastPage(), firstPages, pageOf)]++;
        }
        return counts;
    }

    /**
     * Returns the section a question counts for: the section that holds most of the lines it tests, the earlier one on a tie; for a question
     * that tests no line of the material, the section that holds the middle of the section it was generated on; and for a question without
     * either, the first section. Only the current sections matter, so the questions are counted correctly after the sections changed, as when
     * the course raised its questions per 10 slides.
     *
     * @param testedLines      the IDs of the lines the question tests, or {@code null}
     * @param sectionFirstPage the first page of the section the question was generated on, or {@code null}
     * @param sectionLastPage  the last page of that section, or {@code null}
     * @param firstPages       the first page of every current section, in ascending order
     * @param pageOf           the page of every line of the material, by line ID
     * @return the index of the section, from 0
     */
    static int sectionOf(@Nullable List<String> testedLines, @Nullable Integer sectionFirstPage, @Nullable Integer sectionLastPage, List<Integer> firstPages,
            Map<String, Integer> pageOf) {
        int[] lines = new int[firstPages.size()];
        if (testedLines != null) {
            testedLines.stream().map(pageOf::get).filter(Objects::nonNull).forEach(page -> lines[sectionOfPage(page, firstPages)]++);
        }
        int most = 0;
        for (int section = 1; section < lines.length; section++) {
            if (lines[section] > lines[most]) {
                most = section;
            }
        }
        if (lines[most] > 0) {
            return most;
        }
        if (sectionFirstPage != null && sectionLastPage != null) {
            return sectionOfPage((sectionFirstPage + sectionLastPage) / 2, firstPages);
        }
        return 0;
    }

    /** The section a page lies in: the last section that starts at or before it, or the first section. */
    private static int sectionOfPage(int page, List<Integer> firstPages) {
        int section = 0;
        while (section + 1 < firstPages.size() && firstPages.get(section + 1) <= page) {
            section++;
        }
        return section;
    }

    /** The first page of every section, in order. */
    static List<Integer> firstPagesOf(List<List<MaterialLine>> sections) {
        return sections.stream().map(section -> section.getFirst().page()).toList();
    }

    /**
     * Picks the pending items of one lecture unit and question type that a call generates, so that their difficulties follow the unit's missing
     * questions: the call's questions are split over the difficulties in proportion to the pending items of each (see
     * {@link HyperionQuizQuestionPoolPlanService#splitByWeights}) and listed round-robin, the easier first, so that one call mixes the
     * difficulties. Of each difficulty, the items with the lowest index come first.
     *
     * @param pending the pending items of the unit and question type
     * @param count   how many items to pick; no more than are pending
     * @return the picked items, in the order the call lists them
     */
    static List<QuizQuestionPoolItem> byMissingDifficulty(List<QuizQuestionPoolItem> pending, int count) {
        QuizQuestionDifficulty[] difficulties = QuizQuestionDifficulty.values();
        List<Deque<QuizQuestionPoolItem>> queues = new ArrayList<>();
        int[] weights = new int[difficulties.length];
        for (QuizQuestionDifficulty difficulty : difficulties) {
            Deque<QuizQuestionPoolItem> queue = pending.stream().filter(item -> item.getDifficulty() == difficulty)
                    .sorted(Comparator.comparingInt(QuizQuestionPoolItem::getItemIndex).thenComparing(QuizQuestionPoolItem::getId))
                    .collect(Collectors.toCollection(ArrayDeque::new));
            queues.add(queue);
            weights[difficulty.ordinal()] = queue.size();
        }
        int[] quotas = HyperionQuizQuestionPoolPlanService.splitByWeights(Math.min(count, pending.size()), weights);
        List<QuizQuestionPoolItem> picked = new ArrayList<>();
        boolean picking = true;
        while (picking) {
            picking = false;
            for (int index = 0; index < difficulties.length; index++) {
                if (quotas[index] > 0) {
                    picked.add(queues.get(index).removeFirst());
                    quotas[index]--;
                    picking = true;
                }
            }
        }
        return picked;
    }

    /**
     * Names a page range as the prompt refers to it, such as {@code pages 3 to 17} of slides or {@code paragraphs 2 to 5} of a text.
     *
     * @param range the lines of the range, not empty
     * @return the name
     */
    static String rangeName(List<MaterialLine> range) {
        boolean slides = range.getFirst().part() == HyperionQuizQuestionPoolMaterial.Part.SLIDES;
        int from = range.getFirst().page();
        int to = range.getLast().page();
        if (from == to) {
            return (slides ? "page " : "paragraph ") + from;
        }
        return (slides ? "pages " : "paragraphs ") + from + " to " + to;
    }
}
