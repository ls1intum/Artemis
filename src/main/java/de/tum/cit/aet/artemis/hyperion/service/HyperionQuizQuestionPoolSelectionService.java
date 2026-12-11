package de.tum.cit.aet.artemis.hyperion.service;

import java.time.ZonedDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.hyperion.config.HyperionEnabled;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionDifficulty;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolItem;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationType;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolSelectionCandidateDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolSelectionRequestDTO;
import de.tum.cit.aet.artemis.hyperion.repository.QuizQuestionPoolItemRepository;

/**
 * Draws questions from a course's quiz question pool for a new quiz.
 * <p>
 * A draw is deterministic and involves no model call. It takes questions round-robin over the requested competencies, within a
 * competency over the lecture units and within a unit over the question types and difficulties. A question counts for a competency when
 * it assesses the competency and its lecture unit is still linked to it; a question that counts for several requested competencies is
 * drawn at most once. At every level the round-robin starts
 * with the queue holding the question drawn least often and longest ago, and within each queue it takes those questions first, so
 * consecutive draws move on to other questions even when every cell holds only one. Eligible are the questions in use: those the filter
 * accepted, repaired ones included, that no instructor excluded and, while the course uses only reviewed questions, that an instructor marked as
 * reviewed; a question the filter rejected never takes part. Every drawn question's
 * selection count and time are updated, so repeated draws rotate through the pool.
 */
@Conditional(HyperionEnabled.class)
@Lazy
@Service
public class HyperionQuizQuestionPoolSelectionService {

    /** Least often drawn first, then never drawn before longest ago, then by id. */
    static final Comparator<QuizQuestionPoolItem> DRAW_ORDER = Comparator.comparingInt(QuizQuestionPoolItem::getSelectionCount)
            .thenComparing(QuizQuestionPoolItem::getLastSelectedAt, Comparator.nullsFirst(Comparator.naturalOrder())).thenComparingLong(QuizQuestionPoolItem::getId);

    private final QuizQuestionPoolItemRepository itemRepository;

    private final HyperionQuizQuestionPoolMaterialService materialService;

    public HyperionQuizQuestionPoolSelectionService(QuizQuestionPoolItemRepository itemRepository, HyperionQuizQuestionPoolMaterialService materialService) {
        this.itemRepository = itemRepository;
        this.materialService = materialService;
    }

    /**
     * The outcome of one draw.
     *
     * @param items                         the drawn items in draw order, fewer than requested when the pool held fewer eligible ones
     * @param competencyIdsWithoutQuestions requested competencies for which the pool holds no eligible question
     */
    public record Selection(List<QuizQuestionPoolItem> items, List<Long> competencyIdsWithoutQuestions) {
    }

    /**
     * Draws questions for one quiz and records the draw on every drawn item.
     *
     * @param courseId the course whose pool to draw from
     * @param request  the competencies, lecture units, count, question types and difficulties to draw
     * @return the drawn items and the competencies that yielded nothing
     */
    public Selection select(long courseId, QuizQuestionPoolSelectionRequestDTO request) {
        List<Long> competencyIds = request.competencyIds().stream().distinct().toList();
        List<QuizQuestionPoolItem> eligible = itemRepository.findAllForSelection(courseId, competencyIds).stream()
                .filter(item -> matches(request.lectureUnitIds(), item.getLectureUnitId())).filter(item -> matches(request.questionTypes(), item.getQuestionType()))
                .filter(item -> matches(request.difficulties(), item.getDifficulty())).sorted(DRAW_ORDER).toList();
        Map<Long, Set<Long>> competenciesPerItem = itemRepository.findCompetencyIdsPerItem(eligible.stream().map(QuizQuestionPoolItem::getId).toList());
        Map<Long, Set<Long>> linkedUnitIds = materialService.findLinkedUnitIds(competencyIds);
        Map<Long, List<Long>> countsFor = new HashMap<>();
        for (QuizQuestionPoolItem item : eligible) {
            countsFor.put(item.getId(), competenciesPerItem.getOrDefault(item.getId(), Set.of()).stream()
                    .filter(competencyId -> linkedUnitIds.getOrDefault(competencyId, Set.of()).contains(item.getLectureUnitId())).toList());
        }
        List<QuizQuestionPoolItem> drawn = draw(eligible, countsFor, competencyIds, request.count());
        ZonedDateTime now = ZonedDateTime.now();
        for (QuizQuestionPoolItem item : drawn) {
            item.setSelectionCount(item.getSelectionCount() + 1);
            item.setLastSelectedAt(now);
            item.setUpdatedAt(now);
        }
        if (!drawn.isEmpty()) {
            itemRepository.recordSelection(drawn.stream().map(QuizQuestionPoolItem::getId).toList(), now);
        }
        List<Long> empty = competencyIds.stream().filter(competencyId -> countsFor.values().stream().noneMatch(competencies -> competencies.contains(competencyId))).toList();
        return new Selection(drawn, empty);
    }

    /**
     * Lists the questions a draw may take: the questions in use, those the filter accepted that no instructor excluded and, while the course uses
     * only reviewed questions, that an instructor marked as reviewed. A question is listed under every competency it assesses whose link to its
     * lecture unit still exists.
     *
     * @param courseId the course
     * @return one candidate per such question and competency
     */
    public List<QuizQuestionPoolSelectionCandidateDTO> candidates(long courseId) {
        List<QuizQuestionPoolSelectionCandidateDTO> candidates = itemRepository.findSelectionCandidates(courseId);
        Map<Long, Set<Long>> linkedUnitIds = materialService.findLinkedUnitIds(candidates.stream().map(QuizQuestionPoolSelectionCandidateDTO::competencyId).distinct().toList());
        return candidates.stream().filter(candidate -> linkedUnitIds.getOrDefault(candidate.competencyId(), Set.of()).contains(candidate.lectureUnitId())).toList();
    }

    private static <T> boolean matches(@Nullable Collection<T> wanted, T value) {
        return wanted == null || wanted.isEmpty() || wanted.contains(value);
    }

    /**
     * Takes up to {@code count} items round-robin over the competencies, within a competency over its lecture units and within a unit
     * over its cells of question type and difficulty. Every level visits its queues in the order in which their first item appears in
     * {@code eligible}, and every queue holds its items in that order. An item queued for several competencies is taken once, from the
     * first of its queues the round-robin reaches.
     *
     * @param eligible      the items to draw from, already in draw order
     * @param countsFor     the competencies each item counts for, by item id
     * @param competencyIds the competencies to draw from
     * @param count         how many items to take at most
     * @return the drawn items in draw order
     */
    static List<QuizQuestionPoolItem> draw(List<QuizQuestionPoolItem> eligible, Map<Long, List<Long>> countsFor, List<Long> competencyIds, int count) {
        Source root = roundRobinOver(queuesOf(eligible, countsFor, new HashSet<>(competencyIds)));
        List<QuizQuestionPoolItem> drawn = new ArrayList<>();
        while (drawn.size() < count) {
            QuizQuestionPoolItem item = root.next();
            if (item == null) {
                break;
            }
            drawn.add(item);
        }
        return drawn;
    }

    /**
     * Queues the items to draw from by competency, lecture unit and cell, every level in the order in which its first item appears in
     * {@code eligible}; an item is queued for each of the requested competencies it counts for.
     */
    private static Map<Long, Map<Long, Map<Cell, Deque<QuizQuestionPoolItem>>>> queuesOf(List<QuizQuestionPoolItem> eligible, Map<Long, List<Long>> countsFor,
            Set<Long> requested) {
        Map<Long, Map<Long, Map<Cell, Deque<QuizQuestionPoolItem>>>> queues = new LinkedHashMap<>();
        for (QuizQuestionPoolItem item : eligible) {
            for (Long competencyId : countsFor.getOrDefault(item.getId(), List.of())) {
                if (requested.contains(competencyId)) {
                    queues.computeIfAbsent(competencyId, id -> new LinkedHashMap<>()).computeIfAbsent(item.getLectureUnitId(), unitId -> new LinkedHashMap<>())
                            .computeIfAbsent(new Cell(item.getQuestionType(), item.getDifficulty()), cell -> new ArrayDeque<>()).add(item);
                }
            }
        }
        return queues;
    }

    /** Draws round-robin over the competencies of the queues, within a competency over its lecture units and within a unit over its cells. */
    private static Source roundRobinOver(Map<Long, Map<Long, Map<Cell, Deque<QuizQuestionPoolItem>>>> queues) {
        Set<Long> taken = new HashSet<>();
        List<Source> competencies = new ArrayList<>();
        for (Map<Long, Map<Cell, Deque<QuizQuestionPoolItem>>> units : queues.values()) {
            List<Source> unitSources = new ArrayList<>();
            for (Map<Cell, Deque<QuizQuestionPoolItem>> cells : units.values()) {
                List<Source> cellSources = new ArrayList<>();
                for (Deque<QuizQuestionPoolItem> cell : cells.values()) {
                    cellSources.add(untakenOf(cell, taken));
                }
                unitSources.add(new RoundRobin(cellSources));
            }
            competencies.add(new RoundRobin(unitSources));
        }
        return new RoundRobin(competencies);
    }

    /** The items of a cell's queue in order, skipping those that were taken from another queue already; an item it returns counts as taken. */
    private static Source untakenOf(Deque<QuizQuestionPoolItem> cell, Set<Long> taken) {
        return () -> {
            QuizQuestionPoolItem item = cell.pollFirst();
            while (item != null && !taken.add(item.getId())) {
                item = cell.pollFirst();
            }
            return item;
        };
    }

    /** The question type and difficulty of a cell within a lecture unit. */
    private record Cell(QuizQuestionGenerationType type, QuizQuestionDifficulty difficulty) {
    }

    /** A queue of items; {@link #next()} returns {@code null} once it is exhausted. */
    @FunctionalInterface
    private interface Source {

        @Nullable
        QuizQuestionPoolItem next();
    }

    /** Visits its sources in turn, skipping exhausted ones, and is exhausted once all of them are. */
    private static final class RoundRobin implements Source {

        private final List<Source> sources;

        private int cursor;

        private RoundRobin(List<Source> sources) {
            this.sources = sources;
        }

        @Override
        @Nullable
        public QuizQuestionPoolItem next() {
            for (int attempt = 0; attempt < sources.size(); attempt++) {
                Source source = sources.get(cursor);
                cursor = (cursor + 1) % sources.size();
                QuizQuestionPoolItem item = source.next();
                if (item != null) {
                    return item;
                }
            }
            return null;
        }
    }
}
