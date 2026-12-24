package de.tum.cit.aet.artemis.globalsearch.dto.searchableentity;

import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.Map;

import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.dto.ExamSearchMetadataDTO;
import de.tum.cit.aet.artemis.globalsearch.config.schema.entityschemas.SearchableEntitySchema;
import de.tum.cit.aet.artemis.globalsearch.dto.WeaviateDateUtil;

/**
 * Snapshot of the data needed to upsert an exam into the unified {@code SearchableEntities} Weaviate collection.
 * <p>
 * The {@link Exam} entity has no dedicated description column. {@code description} is composed from
 * {@link Exam#getStartText() startText} and {@link Exam#getEndText() endText} — the texts shown to
 * students before / after the exam — concatenated with a blank line separator. Both are typically
 * short or empty.
 */
public record ExamSearchableEntityDTO(Long examId, Long courseId, String examTitle, String description, ZonedDateTime visibleDate, ZonedDateTime startDate, ZonedDateTime endDate,
        boolean isPracticeExam) {

    /**
     * Extracts all required data from an {@link Exam} entity.
     *
     * @param exam the exam entity (must have course relationship loaded)
     * @return the extracted data safe to use in an async context
     * @throws org.hibernate.LazyInitializationException if required relationships are not loaded
     */
    public static ExamSearchableEntityDTO fromExam(Exam exam) {
        return fromMetadata(new ExamSearchMetadataDTO(exam.getId(), exam.getCourse().getId(), exam.getTitle(), exam.getStartText(), exam.getEndText(), exam.getVisibleDate(),
                exam.getStartDate(), exam.getEndDate(), exam.getExamMode()));
    }

    /**
     * @param exam projected exam fields
     * @return the same description and practice flag used when the exam is first indexed
     */
    public static ExamSearchableEntityDTO fromMetadata(ExamSearchMetadataDTO exam) {
        return new ExamSearchableEntityDTO(exam.id(), exam.courseId(), exam.title(), buildDescription(exam.startText(), exam.endText()), exam.visibleDate(), exam.startDate(),
                exam.endDate(), !exam.examMode().isReal());
    }

    private static String buildDescription(String start, String end) {
        boolean hasStart = start != null && !start.isBlank();
        boolean hasEnd = end != null && !end.isBlank();
        if (hasStart && hasEnd) {
            return start + "\n\n" + end;
        }
        if (hasStart) {
            return start;
        }
        if (hasEnd) {
            return end;
        }
        return null;
    }

    /**
     * Produces the Weaviate property map for this exam row.
     *
     * @return the property map keyed by {@link SearchableEntitySchema.Properties}
     */
    public Map<String, Object> toPropertyMap() {
        Map<String, Object> properties = new HashMap<>();
        properties.put(SearchableEntitySchema.Properties.TYPE, SearchableEntitySchema.TypeValues.EXAM);
        properties.put(SearchableEntitySchema.Properties.ENTITY_ID, examId);
        properties.put(SearchableEntitySchema.Properties.COURSE_ID, courseId);
        properties.put(SearchableEntitySchema.Properties.TITLE, examTitle);
        properties.put(SearchableEntitySchema.Properties.TEST_EXAM, isPracticeExam);
        if (description != null) {
            properties.put(SearchableEntitySchema.Properties.DESCRIPTION, description);
        }
        if (visibleDate != null) {
            properties.put(SearchableEntitySchema.Properties.VISIBLE_DATE, WeaviateDateUtil.format(visibleDate));
        }
        if (startDate != null) {
            properties.put(SearchableEntitySchema.Properties.START_DATE, WeaviateDateUtil.format(startDate));
        }
        if (endDate != null) {
            properties.put(SearchableEntitySchema.Properties.END_DATE, WeaviateDateUtil.format(endDate));
        }
        return properties;
    }
}
