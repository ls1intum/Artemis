package de.tum.cit.aet.artemis.exam;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.dto.ExamUpdateDTO;

class ExamModeWireNamesTest {

    private static ExamMode readExamMode(String examMode) {
        String json = """
                {"title":"Exam", "examMode":"%s", "visibleDate":"2026-10-01T10:00:00Z", "startDate":"2026-10-01T11:00:00Z", "endDate":"2026-10-01T12:00:00Z"}
                """.formatted(examMode);
        return JsonObjectMapper.get().readValue(json, ExamUpdateDTO.class).examMode();
    }

    @Test
    void readsTheNames() {
        assertThat(readExamMode("REAL")).isEqualTo(ExamMode.REAL);
        assertThat(readExamMode("PRACTICE")).isEqualTo(ExamMode.PRACTICE);
        assertThat(readExamMode("PRACTICE_WITH_SUPERVISED_SESSION")).isEqualTo(ExamMode.PRACTICE_WITH_SUPERVISED_SESSION);
    }

    @Test
    void rejectsTheFormerNames() {
        assertThatThrownBy(() -> readExamMode("TEST")).hasMessageContaining("TEST");
        assertThatThrownBy(() -> readExamMode("TEST_WITH_SUPERVISED_SESSION")).hasMessageContaining("TEST_WITH_SUPERVISED_SESSION");
    }

    @Test
    void writesTheNames() {
        var mapper = JsonObjectMapper.get();
        assertThat(mapper.writeValueAsString(ExamMode.PRACTICE)).isEqualTo("\"PRACTICE\"");
        assertThat(mapper.writeValueAsString(ExamMode.PRACTICE_WITH_SUPERVISED_SESSION)).isEqualTo("\"PRACTICE_WITH_SUPERVISED_SESSION\"");
    }
}
