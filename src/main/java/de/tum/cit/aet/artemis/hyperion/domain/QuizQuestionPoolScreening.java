package de.tum.cit.aet.artemis.hyperion.domain;

import java.io.Serializable;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Which ranges of a lecture unit's material offer nothing to test, as the pool's judge model found them, stored as JSON with the unit's
 * record: title pages, schedules, outlines, learning goals, references, organisational notes and closing slides. Such lines stay in the
 * material a prompt shows, collapsed into one marker line per range. The screening belongs to one version of the material: a change of the
 * material clears it, and the next build screens the material again.
 *
 * @param ranges the ranges that offer nothing to test, empty when every line offers something
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record QuizQuestionPoolScreening(List<Range> ranges) implements Serializable {

    public QuizQuestionPoolScreening {
        ranges = ranges == null ? List.of() : ranges;
    }

    /**
     * One range of consecutive lines that offers nothing to test.
     *
     * @param from     the ID of its first line, such as {@code p2.1}
     * @param to       the ID of its last line, inclusive; the same as {@code from} for a single line
     * @param category what the range holds
     * @param reason   why it offers nothing to test, in one sentence
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Range(String from, String to, @Nullable Category category, @Nullable String reason) implements Serializable {
    }

    /** What a range that offers nothing to test holds. */
    public enum Category {
        TITLE, SCHEDULE, OUTLINE, LEARNING_GOALS, REFERENCES, ORGANISATIONAL, CLOSING, OTHER
    }
}
