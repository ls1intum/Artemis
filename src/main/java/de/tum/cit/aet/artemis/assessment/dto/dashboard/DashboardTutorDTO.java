package de.tum.cit.aet.artemis.assessment.dto.dashboard;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorParticipationStatus;

/** Tutor state and examples for one exercise. Only the exam dashboard uses the two example lists. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record DashboardTutorDTO(@Nullable Long id, @Nullable Long tutorId, TutorParticipationStatus status, List<ExampleRowDTO> trainedExamples, List<ExampleRowDTO> examples) {

    /** The course dashboard omits training details. Exam rows include one optional trained example. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ParticipationRowDTO(long exerciseId, long id, TutorParticipationStatus status, @Nullable Long exampleId, @Nullable Boolean usedForTutorial) {
    }

    /** The training graph only compares IDs and whether the tutor must assess or review the example. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ExampleRowDTO(long exerciseId, long id, boolean usedForTutorial) {
    }

    /**
     * @param tutorId  requesting tutor
     * @param rows     participation rows for one exercise and tutor
     * @param examples examples with an assessment, independent of the tutor's training state
     * @return the tutor state, defaulting to NOT_PARTICIPATED for exercises where the tutor has not started
     */
    public static DashboardTutorDTO of(long tutorId, List<ParticipationRowDTO> rows, List<ExampleRowDTO> examples) {
        if (rows.isEmpty()) {
            return new DashboardTutorDTO(null, null, TutorParticipationStatus.NOT_PARTICIPATED, List.of(), examples);
        }
        var participation = rows.getFirst();
        var trained = rows.stream().filter(row -> row.id() == participation.id() && row.exampleId() != null)
                .map(row -> new ExampleRowDTO(row.exerciseId(), row.exampleId(), Boolean.TRUE.equals(row.usedForTutorial()))).toList();
        return new DashboardTutorDTO(participation.id(), tutorId, participation.status(), trained, examples);
    }
}
