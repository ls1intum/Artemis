package de.tum.cit.aet.artemis.exam.util;

import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;

import de.tum.cit.aet.artemis.exam.domain.ExamMode;

/**
 * Writes an {@link ExamMode} with the names the exam attendance checker app knows.
 * <p>
 * The practice modes were called {@code TEST} and {@code TEST_WITH_SUPERVISED_SESSION} before they were renamed. The app decodes the mode strictly, so a name it does not know
 * makes it fail to read the exam list at all. It is released separately from the server, so it keeps receiving the old names until it knows the new ones. Remove this serializer
 * together with the old names.
 */
public class AttendanceCheckerAppExamModeSerializer extends ValueSerializer<ExamMode> {

    @Override
    public void serialize(ExamMode value, JsonGenerator generator, SerializationContext context) {
        generator.writeString(switch (value) {
            case REAL -> "REAL";
            case PRACTICE -> "TEST";
            case PRACTICE_WITH_SUPERVISED_SESSION -> "TEST_WITH_SUPERVISED_SESSION";
        });
    }
}
