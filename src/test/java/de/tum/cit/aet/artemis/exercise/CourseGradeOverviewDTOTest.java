package de.tum.cit.aet.artemis.exercise;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.dto.CourseGradeInformationDTO;
import de.tum.cit.aet.artemis.exercise.dto.CourseGradeOverviewDTO;
import de.tum.cit.aet.artemis.exercise.dto.CourseGradeOverviewDTO.CourseGradeOverviewRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.CourseGradeScoreDTO;

class CourseGradeOverviewDTOTest {

    @Test
    void tiedResultsKeepBothGradesButCountThePresentationOnceForEachTeamMember() {
        var grades = List.of(new CourseGradeScoreDTO(11, 1, 100, 50, true, 75.0, ExerciseType.TEXT), new CourseGradeScoreDTO(11, 1, 100, 80, true, 75.0, ExerciseType.TEXT),
                new CourseGradeScoreDTO(11, 2, 100, 50, true, 75.0, ExerciseType.TEXT), new CourseGradeScoreDTO(11, 2, 100, 80, true, 75.0, ExerciseType.TEXT),
                new CourseGradeScoreDTO(12, 1, 100, 80, true, 75.0, ExerciseType.TEXT));

        var rows = CourseGradeOverviewDTO.of(new CourseGradeInformationDTO(grades, List.of(), Map.of(), Map.of())).gradeScores();

        assertThat(rows).extracting(CourseGradeOverviewRowDTO::score).containsExactly(50.0, 80.0, 50.0, 80.0, 80.0);
        assertThat(rows.stream().filter(row -> row.userId() == 1).map(CourseGradeOverviewRowDTO::presentationScore).filter(Objects::nonNull)).containsExactly(75.0, 75.0);
        assertThat(rows.stream().filter(row -> row.userId() == 2).map(CourseGradeOverviewRowDTO::presentationScore).filter(Objects::nonNull)).containsExactly(75.0);
    }
}
