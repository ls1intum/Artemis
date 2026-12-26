package de.tum.cit.aet.artemis.atlas.service.practice;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryExerciseDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.MasteryResultDTO;
import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeCompetencyInfoDTO;
import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeCompetencyProgressDTO;
import de.tum.cit.aet.artemis.atlas.dto.practice.PracticeExerciseScoreDTO;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyProgressRepository;
import de.tum.cit.aet.artemis.atlas.repository.CourseCompetencyRepository;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.PracticeCompetencyState;

/**
 * Loads the competency states that a practice question selection strategy receives.
 */
@Service
@Conditional(AtlasEnabled.class)
@Lazy
public class PracticeCompetencyStateService {

    private final CourseCompetencyRepository courseCompetencyRepository;

    private final CompetencyProgressRepository competencyProgressRepository;

    public PracticeCompetencyStateService(CourseCompetencyRepository courseCompetencyRepository, CompetencyProgressRepository competencyProgressRepository) {
        this.courseCompetencyRepository = courseCompetencyRepository;
        this.competencyProgressRepository = competencyProgressRepository;
    }

    /**
     * Loads the state of every competency of a course for a student.
     *
     * @param courseId     the ID of the course
     * @param user         the student
     * @param signalSource the data the signals are calculated from
     * @param withSignals  whether to calculate the signals; if not, every signal is 0 and no student data is loaded
     * @return one state per competency of the course
     */
    public List<PracticeCompetencyState> loadCompetencyStates(long courseId, User user, SignalSource signalSource, boolean withSignals) {
        List<PracticeCompetencyInfoDTO> competencies = courseCompetencyRepository.findAllPracticeCompetencyInfoByCourseId(courseId);
        ToDoubleFunction<PracticeCompetencyInfoDTO> signals = withSignals ? loadSignals(courseId, user, signalSource, competencies) : _ -> 0.0;
        return competencies.stream().map(info -> new PracticeCompetencyState(info.competencyId(), signals.applyAsDouble(info), releaseDate(info))).toList();
    }

    private ToDoubleFunction<PracticeCompetencyInfoDTO> loadSignals(long courseId, User user, SignalSource signalSource, List<PracticeCompetencyInfoDTO> competencies) {
        return switch (signalSource) {
            case MASTERY -> {
                Map<Long, PracticeCompetencyProgressDTO> progress = loadProgress(courseId, user);
                yield info -> {
                    PracticeCompetencyProgressDTO entry = progress.get(info.competencyId());
                    return entry == null ? 0.0 : PracticeSignalCalculator.mastery(entry.progress(), entry.confidence(), info.masteryThreshold());
                };
            }
            case PROGRESS -> {
                Map<Long, PracticeCompetencyProgressDTO> progress = loadProgress(courseId, user);
                yield info -> {
                    PracticeCompetencyProgressDTO entry = progress.get(info.competencyId());
                    return entry == null ? 0.0 : PracticeSignalCalculator.progress(entry.progress());
                };
            }
            case RECENT_SCORE -> {
                Map<Long, List<PracticeExerciseScoreDTO>> scores = loadExerciseScores(user, competencies);
                yield info -> PracticeSignalCalculator.recentScore(scores.getOrDefault(info.competencyId(), List.of()));
            }
        };
    }

    /**
     * Loads the latest released score of the student in each exercise linked to the competencies, with the same queries as the mastery calculation.
     */
    private Map<Long, List<PracticeExerciseScoreDTO>> loadExerciseScores(User user, List<PracticeCompetencyInfoDTO> competencies) {
        Set<Long> competencyIds = competencies.stream().map(PracticeCompetencyInfoDTO::competencyId).collect(Collectors.toSet());
        List<MasteryExerciseDTO> links = courseCompetencyRepository.findMasteryExercises(competencyIds);
        Set<Long> exerciseIds = links.stream().map(MasteryExerciseDTO::exerciseId).collect(Collectors.toSet());
        Map<Long, List<MasteryResultDTO>> results = courseCompetencyRepository.findMasteryResults(exerciseIds, Set.of(user.getId())).stream()
                .collect(Collectors.groupingBy(MasteryResultDTO::exerciseId));
        return links.stream()
                .flatMap(link -> results.getOrDefault(link.exerciseId(), List.of()).stream()
                        .map(result -> new PracticeExerciseScoreDTO(link.competencyId(), link.exerciseId(), link.weight(), result.score(), result.completed().toInstant())))
                .collect(Collectors.groupingBy(PracticeExerciseScoreDTO::competencyId));
    }

    private Map<Long, PracticeCompetencyProgressDTO> loadProgress(long courseId, User user) {
        return competencyProgressRepository.findAllPracticeProgressByCourseIdAndUserId(courseId, user.getId()).stream()
                .collect(Collectors.toMap(PracticeCompetencyProgressDTO::competencyId, Function.identity()));
    }

    /**
     * When the material of a competency became or becomes available. A linked lecture unit without a release date is visible from the start,
     * which gives {@link Instant#EPOCH}. Otherwise it is the earliest release date of the linked lecture units, then the soft due date.
     *
     * @param info the competency
     * @return the release date, or {@code null} if the competency has none of these dates
     */
    static @Nullable Instant releaseDate(PracticeCompetencyInfoDTO info) {
        if (info.lectureUnitsWithoutReleaseDate() != null && info.lectureUnitsWithoutReleaseDate() > 0) {
            return Instant.EPOCH;
        }
        if (info.earliestLectureUnitReleaseDate() != null) {
            return info.earliestLectureUnitReleaseDate().toInstant();
        }
        if (info.softDueDate() != null) {
            return info.softDueDate().toInstant();
        }
        return null;
    }
}
