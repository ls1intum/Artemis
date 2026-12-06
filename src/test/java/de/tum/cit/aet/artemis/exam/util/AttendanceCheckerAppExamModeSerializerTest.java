package de.tum.cit.aet.artemis.exam.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.dto.ActiveExamDTO;
import de.tum.cit.aet.artemis.exam.dto.room.AttendanceCheckerAppExamInformationDTO;

/**
 * The exam attendance checker app decodes the exam mode strictly and does not know the names of the practice modes since the rename, so the two responses it reads must keep
 * the old names.
 */
class AttendanceCheckerAppExamModeSerializerTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @ParameterizedTest
    @CsvSource({ "REAL, REAL", "PRACTICE, TEST", "PRACTICE_WITH_SUPERVISED_SESSION, TEST_WITH_SUPERVISED_SESSION" })
    void shouldWriteTheNamesTheAppKnowsInTheActiveExams(ExamMode examMode, String expected) {
        var dto = new ActiveExamDTO(1L, "Exam", ZonedDateTime.now(), ZonedDateTime.now().plusHours(1), examMode, 2L, "Course");

        JsonNode json = jsonMapper.readTree(jsonMapper.writeValueAsString(dto));

        assertThat(json.get("examMode").asString()).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({ "REAL, REAL", "PRACTICE, TEST", "PRACTICE_WITH_SUPERVISED_SESSION, TEST_WITH_SUPERVISED_SESSION" })
    void shouldWriteTheNamesTheAppKnowsInTheAttendanceCheckerInformation(ExamMode examMode, String expected) {
        var course = new Course();
        course.setId(2L);
        course.setTitle("Course");
        var exam = new Exam();
        exam.setId(1L);
        exam.setTitle("Exam");
        exam.setStartDate(ZonedDateTime.now());
        exam.setEndDate(ZonedDateTime.now().plusHours(1));
        exam.setExamMode(examMode);
        exam.setCourse(course);

        JsonNode json = jsonMapper.readTree(jsonMapper.writeValueAsString(AttendanceCheckerAppExamInformationDTO.from(exam, Set.of())));

        assertThat(json.get("examMode").asString()).isEqualTo(expected);
    }

    @Test
    void shouldStillReadTheNewNamesBack() {
        var json = "{\"id\":1,\"title\":\"Exam\",\"examMode\":\"PRACTICE\",\"course\":{\"id\":2,\"title\":\"Course\"}}";

        assertThat(jsonMapper.readValue(json, ActiveExamDTO.class).examMode()).isEqualTo(ExamMode.PRACTICE);
    }
}
