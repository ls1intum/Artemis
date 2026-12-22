package de.tum.cit.aet.jplag;

import java.util.List;
import java.util.Map;

/**
 * An analysis in Artemis units. Comparisons refer to submissions by their exported names so each token list is transferred only once.
 */
public record AnalysisResult(long duration, int[] similarityDistribution, List<Comparison> comparisons, Map<String, Submission> submissions) {

    public record Comparison(String first, String second, double similarity, List<Match> matches) {
    }

    public record Submission(int size, List<Element> elements) {
    }

    public record Match(int startA, int startB, int length) {
    }

    /** Positions use JPlag's native coordinates. Text submissions use a null filename. */
    public record Element(String file, int line, int column, int length, int endLine, int endColumn) {
    }
}
