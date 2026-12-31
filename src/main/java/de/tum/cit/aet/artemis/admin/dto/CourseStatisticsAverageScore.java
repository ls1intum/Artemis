package de.tum.cit.aet.artemis.admin.dto;

import java.time.ZonedDateTime;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The average score of one exercise in the statistics of its course.
 * <p>
 * The schema name ends with DTO because only DTO schemas are part of the OpenAPI specification.
 */
@Schema(name = "CourseStatisticsAverageScoreDTO")
@JsonInclude(JsonInclude.Include.NON_EMPTY)
// TODO: convert to record
public class CourseStatisticsAverageScore {

    @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
    private final long exerciseId;

    @Nullable
    private final String exerciseName;

    @Nullable
    private final ZonedDateTime releaseDate;

    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = "The average score in percent.")
    private double averageScore;

    @Schema(requiredMode = Schema.RequiredMode.REQUIRED)
    private ExerciseType exerciseType;

    @ArraySchema(uniqueItems = true, schema = @Schema(description = "A category serialized as JSON, e.g. {\"category\":\"Exams\",\"color\":\"#123456\"}"))
    @Nullable
    private Set<String> categories;

    public CourseStatisticsAverageScore(long exerciseId, String exerciseName, ZonedDateTime releaseDate, double averageScore) {
        this.exerciseId = exerciseId;
        this.exerciseName = exerciseName;
        this.releaseDate = releaseDate;
        this.averageScore = averageScore;
    }

    public CourseStatisticsAverageScore() {
        this.exerciseId = 0L;
        this.exerciseName = "";
        this.releaseDate = null;
        this.averageScore = 0.0;
        this.exerciseType = null;
    }

    public String getExerciseName() {
        return exerciseName;
    }

    public long getExerciseId() {
        return exerciseId;
    }

    public ZonedDateTime getReleaseDate() {
        return releaseDate;
    }

    public double getAverageScore() {
        return averageScore;
    }

    public ExerciseType getExerciseType() {
        return exerciseType;
    }

    public Set<String> getCategories() {
        return categories;
    }

    public void setAverageScore(double averageScore) {
        this.averageScore = averageScore;
    }

    public void setExerciseType(ExerciseType exerciseType) {
        this.exerciseType = exerciseType;
    }

    public void setCategories(Set<String> categories) {
        this.categories = categories;
    }
}
