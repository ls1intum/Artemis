package de.tum.cit.aet.artemis.atlas.service.practice.selection;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionPoolCandidateDTO;

/**
 * Allocation logic shared by the strategies that distribute the questions of a quiz over competencies.
 * <p>
 * A strategy groups the candidates by competency, ranks the competencies, allocates a number of questions to each with
 * {@link #roundRobin} and draws the questions with {@link #draw}.
 */
final class CompetencyAllocation {

    private CompetencyAllocation() {
    }

    /**
     * Groups the candidates by competency, keeping only competencies that have a state in the input. Candidates without a competency are skipped.
     * Each group is sorted by candidate ID, so that the result does not depend on the order of the input.
     *
     * @param input the input of the strategy
     * @return the candidates of each competency, sorted by candidate ID, keyed by competency ID in ascending order
     */
    static Map<Long, List<QuizQuestionPoolCandidateDTO>> groupByCompetency(PracticeQuestionSelectionInput input) {
        Set<Long> competenciesWithState = input.competencies().stream().map(PracticeCompetencyState::competencyId).collect(Collectors.toSet());
        Map<Long, List<QuizQuestionPoolCandidateDTO>> groups = new TreeMap<>();
        for (QuizQuestionPoolCandidateDTO candidate : input.candidates()) {
            Long competencyId = candidate.competencyId();
            if (competencyId != null && competenciesWithState.contains(competencyId)) {
                groups.computeIfAbsent(competencyId, _ -> new ArrayList<>()).add(candidate);
            }
        }
        groups.values().forEach(group -> group.sort(Comparator.comparingLong(QuizQuestionPoolCandidateDTO::id)));
        return groups;
    }

    /**
     * The state of each competency of the input.
     *
     * @param input the input of the strategy
     * @return the state of each competency, keyed by competency ID
     */
    static Map<Long, PracticeCompetencyState> statesById(PracticeQuestionSelectionInput input) {
        return input.competencies().stream().collect(Collectors.toMap(PracticeCompetencyState::competencyId, Function.identity()));
    }

    /**
     * The number of candidates of each competency.
     *
     * @param groups the candidates of each competency
     * @return the number of candidates of each competency
     */
    static Map<Long, Integer> capacities(Map<Long, List<QuizQuestionPoolCandidateDTO>> groups) {
        Map<Long, Integer> capacities = new LinkedHashMap<>();
        groups.forEach((competencyId, group) -> capacities.put(competencyId, group.size()));
        return capacities;
    }

    /**
     * Allocates the questions of a quiz round by round to the active competencies.
     * <p>
     * The first {@code maxActive} competencies of the ranking with capacity are active. Each round gives one question to every active
     * competency, in ranking order, until {@code quizSize} questions are allocated. A competency that reaches its capacity leaves the
     * active set, and the next waiting competency of the ranking joins from the next round on. The allocation stops early when no
     * competency has capacity left, so the quiz is then shorter.
     *
     * @param ranking    the competency IDs in ranking order
     * @param capacities the number of candidates of each competency; a competency without an entry has capacity 0
     * @param quizSize   the number of questions to allocate
     * @param maxActive  the maximum number of competencies that receive questions in the same round, at least 1
     * @return the number of questions of each competency, in the order the competencies first received a question
     */
    static Map<Long, Integer> roundRobin(List<Long> ranking, Map<Long, Integer> capacities, int quizSize, int maxActive) {
        if (maxActive < 1) {
            throw new IllegalArgumentException("At least one competency must be active, but maxActive was " + maxActive);
        }
        Deque<Long> waiting = buildWaitingQueue(ranking, capacities);
        Map<Long, Integer> counts = new LinkedHashMap<>();
        // Competencies join in ranking order, so the active list is always in ranking order
        List<Long> active = new ArrayList<>();
        int allocated = 0;
        while (allocated < quizSize) {
            while (active.size() < maxActive && !waiting.isEmpty()) {
                active.add(waiting.poll());
            }
            if (active.isEmpty()) {
                break;
            }
            Iterator<Long> iterator = active.iterator();
            while (iterator.hasNext() && allocated < quizSize) {
                Long competencyId = iterator.next();
                int count = counts.merge(competencyId, 1, Integer::sum);
                allocated++;
                if (count >= capacities.get(competencyId)) {
                    iterator.remove();
                }
            }
        }
        return counts;
    }

    /**
     * The competencies that can receive questions, in ranking order: each competency once, skipping those without capacity.
     *
     * @param ranking    the competency IDs in ranking order, possibly with duplicates
     * @param capacities the number of candidates of each competency; a competency without an entry has capacity 0
     * @return the competencies waiting to become active
     */
    private static Deque<Long> buildWaitingQueue(List<Long> ranking, Map<Long, Integer> capacities) {
        Deque<Long> waiting = new ArrayDeque<>();
        for (Long competencyId : new LinkedHashSet<>(ranking)) {
            if (capacities.getOrDefault(competencyId, 0) > 0) {
                waiting.add(competencyId);
            }
        }
        return waiting;
    }

    /**
     * Draws the allocated number of questions of each competency at random and shuffles the whole quiz, so that competencies are interleaved.
     *
     * @param allocation the number of questions of each competency, as {@link #roundRobin} returns it
     * @param groups     the candidates of each competency, as {@link #groupByCompetency} returns them
     * @param random     the source of randomness, created from the seed of the input
     * @return the questions of the quiz in quiz order
     */
    static List<QuizQuestionPoolCandidateDTO> draw(Map<Long, Integer> allocation, Map<Long, List<QuizQuestionPoolCandidateDTO>> groups, Random random) {
        List<QuizQuestionPoolCandidateDTO> quiz = new ArrayList<>();
        allocation.forEach((competencyId, count) -> {
            List<QuizQuestionPoolCandidateDTO> shuffled = new ArrayList<>(groups.get(competencyId));
            Collections.shuffle(shuffled, random);
            quiz.addAll(shuffled.subList(0, count));
        });
        Collections.shuffle(quiz, random);
        return List.copyOf(quiz);
    }
}
