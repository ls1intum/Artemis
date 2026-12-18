package de.tum.cit.aet.artemis.plagiarism.domain;

import java.util.Collection;
import java.util.Comparator;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

public enum PlagiarismVerdict {

    // Warning: The ordering of the enum values are important, they should be ordered from the most severe to least severe.
    // See findMostSevereVerdict method below.
    PLAGIARISM, POINT_DEDUCTION, WARNING, NO_PLAGIARISM;

    /**
     * Orders verdicts from the least to the most severe, as defined by the order of the enum constants. A case without a verdict counts as less severe than any verdict.
     */
    public static final Comparator<PlagiarismVerdict> BY_SEVERITY = Comparator.nullsFirst(Comparator.comparing(PlagiarismVerdict::ordinal, Comparator.reverseOrder()));

    /**
     * Finds the most severe plagiarism verdict where severity is defined by the order of the enum constants in {@link PlagiarismVerdict}
     * (The first enum constant is the most severe).
     * <p>
     * In the intended usage scenario, all members of the plagiarismVerdicts should belong to the same student and in the same course or exam.
     *
     * @param plagiarismVerdicts an iterable of plagiarism verdicts.
     * @return the most servere verdict for the student or null if there is none
     */
    public static PlagiarismVerdict findMostSevereVerdict(Collection<PlagiarismVerdict> plagiarismVerdicts) {
        return plagiarismVerdicts.stream().filter(Objects::nonNull).min(Comparator.comparing(PlagiarismVerdict::ordinal)).orElse(null);
    }

    /**
     * The percentage a case with the given verdict deducts from the exercise score. Only a point deduction verdict deducts points. Earlier versions kept the
     * percentage of a point deduction when an instructor changed the verdict to another one, so the stored percentage of any other verdict carries no meaning.
     *
     * @param verdict              the verdict of the case, null if there is none yet
     * @param storedPointDeduction the percentage stored with the case
     * @return the stored percentage for a point deduction verdict, 0 for any other verdict or no verdict
     */
    public static int pointDeductionOf(@Nullable PlagiarismVerdict verdict, int storedPointDeduction) {
        return verdict == POINT_DEDUCTION ? storedPointDeduction : 0;
    }
}
