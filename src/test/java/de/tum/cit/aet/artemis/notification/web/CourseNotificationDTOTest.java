package de.tum.cit.aet.artemis.notification.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.time.ZonedDateTime;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.notification.domain.UserCourseNotificationStatusType;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.CourseNotificationCategory;
import de.tum.cit.aet.artemis.notification.dto.CourseNotificationDTO;
import de.tum.cit.aet.artemis.notification.dto.CourseNotificationSerializedDTO;
import de.tum.cit.aet.artemis.notification.dto.payload.CourseNotificationPayloadDTO;
import de.tum.cit.aet.artemis.notification.dto.payload.NewAnnouncementPayloadDTO;
import de.tum.cit.aet.artemis.notification.dto.payload.NewPostPayloadDTO;
import de.tum.cit.aet.artemis.notification.service.notifications.push_notifications.PushNotificationDataDTO;

/**
 * Guards the flat {@code parameters} map that {@link CourseNotificationDTO} keeps writing alongside its typed payload.
 * <p>
 * Released iOS versions decode {@code parameters} as a required key of every notification the REST list returns, so
 * dropping it fails the decode of the whole page rather than of the one value they cannot read. The map is derived
 * from the payload rather than stored, which is what keeps it out of the distributed store, and that is precisely the
 * kind of property no other test would notice losing: the shim has no caller inside the application.
 */
class CourseNotificationDTOTest {

    private static final JsonMapper MAPPER = new JsonMapper();

    private static final NewPostPayloadDTO PAYLOAD = new NewPostPayloadDTO(90037L, "content", 12L, "channel", "LECTURE", "Author", "image.url", 7L, false);

    private static CourseNotificationDTO notification(NewPostPayloadDTO payload) {
        return new CourseNotificationDTO("newPostNotification", 1L, 42L, ZonedDateTime.now(), CourseNotificationCategory.COMMUNICATION, "Course Title", "icon.url", payload,
                UserCourseNotificationStatusType.UNSEEN, "/courses/42/communication");
    }

    @Test
    void shouldWriteTheFlatParametersAlongsideTheTypedPayload() throws Exception {
        JsonNode json = MAPPER.valueToTree(notification(PAYLOAD));

        // The typed shape a migrated client narrows on its notificationType
        assertThat(json.path("payload").path("postId").asLong()).isEqualTo(90037L);
        assertThat(json.path("courseTitle").asString()).isEqualTo("Course Title");

        // The flat shape a client that has not migrated reads, which carries both at the same level
        JsonNode parameters = json.path("parameters");
        assertThat(parameters.path("postId").asLong()).isEqualTo(90037L);
        assertThat(parameters.path("channelName").asString()).isEqualTo("channel");
        assertThat(parameters.path("authorName").asString()).isEqualTo("Author");
        assertThat(parameters.path("courseTitle").asString()).isEqualTo("Course Title");
        assertThat(parameters.path("courseIconUrl").asString()).isEqualTo("icon.url");
    }

    @Test
    void shouldSendTheTypedPayloadInThePushBody() {
        CourseNotificationDTO notification = notification(PAYLOAD);

        JsonNode fromRest = MAPPER.valueToTree(notification);
        JsonNode data = JsonObjectMapper.get().valueToTree(new PushNotificationDataDTO(new CourseNotificationSerializedDTO(notification)));
        JsonNode fromPush = data.path("courseNotificationDTO");

        // The apps read version 2 as the typed payload with the title and the icon of the course beside it
        assertThat(data.path("version").asInt()).isEqualTo(2);
        assertThat(fromPush.path("payload").path("postId").asLong()).isEqualTo(90037L);
        assertThat(fromPush.path("payload")).isEqualTo(fromRest.path("payload"));
        assertThat(fromPush.path("courseTitle").asString()).isEqualTo("Course Title");
        assertThat(fromPush.path("courseIconUrl").asString()).isEqualTo("icon.url");
        assertThat(fromPush.has("parameters")).isFalse();
    }

    @Test
    void shouldIgnoreParametersWhenReadingANotificationBack() {
        // No payload here: the sealed payload interface carries no type information, so a reader of this record only
        // ever gets the values every notification has. What matters is that the derived key does not fail the read,
        // which it would without an explicitly read only mapping, since the record has no such component.
        String json = """
                {"notificationType":"newPostNotification","notificationId":1,"courseId":42,"category":"COMMUNICATION",
                 "courseTitle":"Course Title","status":"UNSEEN","parameters":{"postId":90037,"courseTitle":"Course Title"}}
                """;

        assertThatCode(() -> {
            CourseNotificationDTO read = MAPPER.readValue(json, CourseNotificationDTO.class);
            assertThat(read.courseTitle()).isEqualTo("Course Title");
            assertThat(read.payload()).isNull();
        }).doesNotThrowAnyException();
    }

    @Test
    void shouldWriteThePayloadKeyEvenWhenEveryComponentIsNull() {
        // A client narrows on the presence of this key to tell a notification of this release from one of an earlier
        // one, so NON_EMPTY must not drop it for a notification whose payload happens to carry nothing.
        JsonNode json = MAPPER.valueToTree(notification(new NewPostPayloadDTO(null, null, null, null, null, null, null, null, false)));

        assertThat(json.has("payload")).isTrue();
    }

    @Test
    void shouldStillWriteTheSharedValuesWhenThePayloadIsAbsent() {
        JsonNode parameters = MAPPER.valueToTree(notification(null)).path("parameters");

        assertThat(parameters.path("courseTitle").asString()).isEqualTo("Course Title");
        assertThat(parameters.path("courseIconUrl").asString()).isEqualTo("icon.url");
    }

    @Test
    void shouldRetainPrimitiveZerosAndFalseInEveryPayloadVariant() throws Exception {
        for (Class<?> type : CourseNotificationPayloadDTO.class.getPermittedSubclasses()) {
            var fields = type.getRecordComponents();
            Object[] values = Arrays.stream(fields).map(field -> field.getType() == boolean.class ? false : field.getType() == int.class ? 0 : null).toArray();
            Object payload = type.getDeclaredConstructor(Arrays.stream(fields).map(field -> field.getType()).toArray(Class<?>[]::new)).newInstance(values);
            JsonNode json = MAPPER.valueToTree(payload);
            for (var field : fields) {
                if (field.getType().isPrimitive()) {
                    assertThat(json.has(field.getName())).as(type.getSimpleName() + "." + field.getName()).isTrue();
                    assertThat(json.path(field.getName())).isEqualTo(MAPPER.valueToTree(field.getType() == boolean.class ? false : 0));
                }
                else {
                    assertThat(json.has(field.getName())).as(type.getSimpleName() + "." + field.getName()).isFalse();
                }
            }
        }
    }

    @Test
    void shouldKeepEmptyAndAbsentPayloadsAndNullableLegacyIcon() {
        var empty = new CourseNotificationDTO("newAnnouncementNotification", 1, 42, ZonedDateTime.parse("2026-03-29T01:30:00Z"), CourseNotificationCategory.COMMUNICATION, "Course",
                null, new NewAnnouncementPayloadDTO(null, null, null, null, null, null, null), UserCourseNotificationStatusType.UNSEEN, null);
        JsonNode json = MAPPER.valueToTree(empty);
        assertThat(json.path("payload").isObject()).isTrue();
        assertThat(json.path("payload").isEmpty()).isTrue();
        assertThat(json.path("parameters").has("courseIconUrl")).isTrue();
        assertThat(json.path("parameters").path("courseIconUrl").isNull()).isTrue();
        JsonNode push = JsonObjectMapper.get().valueToTree(new CourseNotificationSerializedDTO(empty));
        // The iOS app cannot read a notification without the payload key, so an empty payload has to be sent as well
        assertThat(push.path("payload").isObject()).isTrue();
        assertThat(push.path("payload").isEmpty()).isTrue();
        assertThat(push.path("creationDate").asString()).isEqualTo(empty.creationDate().toString());
        assertThat(MAPPER.valueToTree(notification(null)).has("payload")).isFalse();
    }

}
