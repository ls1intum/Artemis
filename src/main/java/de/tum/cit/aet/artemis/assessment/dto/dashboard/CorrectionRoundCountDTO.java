package de.tum.cit.aet.artemis.assessment.dto.dashboard;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.dto.DueDateStat;

/** Participations of an exam exercise, counted for the first and for the second correction round. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CorrectionRoundCountDTO(long exerciseId, long firstRound, long secondRound) {

    /**
     * @param rounds      configured number of correction rounds, including zero for practice exams
     * @param firstRound  participations counted for the first round
     * @param secondRound participations counted for the second round
     * @return the counts for the configured rounds
     */
    public static DueDateStat[] forRounds(int rounds, long firstRound, long secondRound) {
        return switch (rounds) {
            case 0 -> new DueDateStat[0];
            case 1 -> new DueDateStat[] { new DueDateStat(firstRound, 0) };
            case 2 -> new DueDateStat[] { new DueDateStat(firstRound, 0), new DueDateStat(secondRound, 0) };
            default -> throw new IllegalArgumentException("Invalid number of correction rounds: " + rounds);
        };
    }
}
