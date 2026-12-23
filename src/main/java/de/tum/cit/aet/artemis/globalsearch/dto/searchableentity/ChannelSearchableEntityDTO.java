package de.tum.cit.aet.artemis.globalsearch.dto.searchableentity;

import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.Map;

import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.globalsearch.config.schema.entityschemas.SearchableEntitySchema;
import de.tum.cit.aet.artemis.globalsearch.dto.ChannelSearchMetadataDTO;
import de.tum.cit.aet.artemis.globalsearch.dto.WeaviateDateUtil;

/**
 * Snapshot of the data needed to upsert a channel into the unified {@code SearchableEntities} Weaviate
 * collection.
 * <p>
 * Only {@link Channel} instances that are either course-wide or public are indexed; private non-course-wide
 * channels (and {@code OneToOneChat} / {@code GroupChat}) are not searchable in this PR. The description
 * is composed from {@link Channel#getTopic() topic} and {@link Channel#getDescription() description}.
 */
public record ChannelSearchableEntityDTO(Long channelId, Long courseId, String name, String description, boolean isCourseWide, boolean isPublic,
        ZonedDateTime visibleToStudentsFrom) {

    /**
     * Stored for a channel students may always see. Every channel row carries a date, so a row without one can only come
     * from before this field existed; the search hides such a row from students until it is rewritten.
     */
    public static final ZonedDateTime ALWAYS_VISIBLE = ZonedDateTime.parse("1970-01-01T00:00:00Z");

    /** Stored for a channel students never see, such as one of an exam exercise. */
    public static final ZonedDateTime NEVER_VISIBLE = ZonedDateTime.parse("9999-12-31T00:00:00Z");

    /**
     * Extracts all required data from a {@link Channel} entity.
     *
     * @param channel the channel entity (must have course relationship loaded)
     * @return the extracted data safe to use in an async context
     * @throws org.hibernate.LazyInitializationException if required relationships are not loaded
     */
    public static ChannelSearchableEntityDTO fromChannel(Channel channel) {
        var exercise = channel.getExercise();
        return fromMetadata(new ChannelSearchMetadataDTO(channel.getId(), channel.getCourse().getId(), channel.getName(), channel.getTopic(), channel.getDescription(),
                channel.getIsCourseWide(), channel.getIsPublic(), exercise != null, exercise != null && exercise.isExamExercise(),
                exercise == null ? null : exercise.getReleaseDate(), channel.getExam() == null ? null : channel.getExam().getVisibleDate()));
    }

    /**
     * @param channel projected fields of an indexable channel
     * @return the channel entry with its student visibility date and display description
     */
    public static ChannelSearchableEntityDTO fromMetadata(ChannelSearchMetadataDTO channel) {
        return new ChannelSearchableEntityDTO(channel.id(), channel.courseId(), channel.name(), buildDescription(channel.topic(), channel.description()), channel.courseWide(),
                channel.isPublic(), visibleToStudentsFrom(channel));
    }

    /**
     * Returns {@code true} iff the supplied channel is eligible for indexing (course-wide or public, and not archived).
     *
     * @param channel the channel to test
     * @return whether the channel should be synchronized to Weaviate
     */
    public static boolean isIndexable(Channel channel) {
        return !channel.getIsArchived() && (channel.getIsCourseWide() || channel.getIsPublic());
    }

    /**
     * When students may see the channel, as on the communication page ({@link Channel#isVisibleToStudents()}): the channel
     * of an exercise from its release, the channel of an exam from its visible date, any other channel always.
     */
    private static ZonedDateTime visibleToStudentsFrom(ChannelSearchMetadataDTO channel) {
        if (channel.exerciseChannel()) {
            if (channel.examExercise()) {
                return NEVER_VISIBLE;
            }
            return channel.releaseDate() == null ? ALWAYS_VISIBLE : channel.releaseDate();
        }
        return channel.examVisibleDate() == null ? ALWAYS_VISIBLE : channel.examVisibleDate();
    }

    private static String buildDescription(String topic, String description) {
        boolean hasTopic = topic != null && !topic.isBlank();
        boolean hasDescription = description != null && !description.isBlank();
        if (hasTopic && hasDescription) {
            return topic + "\n\n" + description;
        }
        if (hasTopic) {
            return topic;
        }
        if (hasDescription) {
            return description;
        }
        return null;
    }

    /**
     * Produces the Weaviate property map for this channel row.
     *
     * @return the property map keyed by {@link SearchableEntitySchema.Properties}
     */
    public Map<String, Object> toPropertyMap() {
        Map<String, Object> properties = new HashMap<>();
        properties.put(SearchableEntitySchema.Properties.TYPE, SearchableEntitySchema.TypeValues.CHANNEL);
        properties.put(SearchableEntitySchema.Properties.ENTITY_ID, channelId);
        properties.put(SearchableEntitySchema.Properties.COURSE_ID, courseId);
        properties.put(SearchableEntitySchema.Properties.TITLE, name);
        properties.put(SearchableEntitySchema.Properties.CHANNEL_IS_COURSE_WIDE, isCourseWide);
        properties.put(SearchableEntitySchema.Properties.CHANNEL_IS_PUBLIC, isPublic);
        properties.put(SearchableEntitySchema.Properties.RELEASE_DATE, WeaviateDateUtil.format(visibleToStudentsFrom));
        if (description != null) {
            properties.put(SearchableEntitySchema.Properties.DESCRIPTION, description);
        }
        return properties;
    }
}
