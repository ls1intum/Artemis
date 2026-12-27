package de.tum.cit.aet.artemis.plagiarism.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;

import org.junit.jupiter.api.Test;

class PlagiarismMatchTest {

    private static PlagiarismMatch match(int startA, int startB, int length) {
        var match = new PlagiarismMatch();
        match.setStartA(startA);
        match.setStartB(startB);
        match.setLength(length);
        return match;
    }

    @Test
    void matchesWithTheSamePositionsAndLengthAreEqual() {
        var match = match(3, 7, 12);
        var samePositions = match(3, 7, 12);

        assertThat(match).isEqualTo(match);
        assertThat(match).isEqualTo(samePositions);
        assertThat(match).hasSameHashCodeAs(samePositions);
        assertThat(Set.of(match, match(1, 7, 12))).contains(samePositions);
    }

    @Test
    void matchesDifferingInAnyAttributeAreNotEqual() {
        var match = match(3, 7, 12);

        assertThat(match).isNotEqualTo(match(4, 7, 12));
        assertThat(match).isNotEqualTo(match(3, 8, 12));
        assertThat(match).isNotEqualTo(match(3, 7, 13));
        assertThat(match).isNotEqualTo("PlagiarismMatch{startA=3, startB=7, length=12}");
        assertThat(match).isNotEqualTo(null);
    }
}
