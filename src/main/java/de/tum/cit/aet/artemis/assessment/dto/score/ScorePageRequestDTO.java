package de.tum.cit.aet.artemis.assessment.dto.score;

import java.util.Locale;
import java.util.UUID;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Zero-based paging. Search terms may contain personal data, so they travel in the request body. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ScorePageRequestDTO(@Min(0) int page, @Min(1) @Max(100) int size, @NotBlank @Size(max = 100) String sort, boolean ascending, @Nullable @Size(max = 255) String search,
        @Nullable Double minScore, @Nullable Double maxScore, @Nullable Boolean submitted, @Nullable UUID snapshot) {

    /** Both bounds are inclusive. Scores above 100% are possible when exercises award bonus points. */
    public boolean matches(String name, String login, @Nullable String email, @Nullable String registrationNumber, @Nullable Double score) {
        if ((minScore != null && (score == null || score < minScore)) || (maxScore != null && (score == null || score > maxScore))) {
            return false;
        }
        if (search == null || search.isBlank()) {
            return true;
        }
        var term = search.strip().toLowerCase(Locale.ROOT);
        return contains(name, term) || contains(login, term) || contains(email, term) || contains(registrationNumber, term);
    }

    private static boolean contains(@Nullable String value, String term) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(term);
    }
}
