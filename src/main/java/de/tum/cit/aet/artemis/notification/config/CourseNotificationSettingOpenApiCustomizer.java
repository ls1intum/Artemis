package de.tum.cit.aet.artemis.notification.config;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.LinkedHashSet;
import java.util.List;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import de.tum.cit.aet.artemis.notification.domain.NotificationChannelOption;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.BooleanSchema;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;

/** Describes enum-keyed channel maps as closed objects, retaining the different read and partial-write contracts. */
@Component
@Profile(PROFILE_CORE)
@Lazy
public class CourseNotificationSettingOpenApiCustomizer implements OpenApiCustomizer {

    private static final String TYPE_ID_KEYS = "Notification type ids (decimal Short values) as JSON object keys";

    private static final List<ChannelMap> CHANNEL_MAPS = List.of(new ChannelMap("CourseNotificationSettingInfo", "notificationTypeChannels", TYPE_ID_KEYS, Flags.ALL),
            new ChannelMap("CourseNotificationSettingSpecificationRequest", "notificationTypeChannels", TYPE_ID_KEYS, Flags.PARTIAL),
            new ChannelMap("UserCourseNotificationSettingPreset", "presetMap", "Readable notification type names as JSON object keys", Flags.ALL));

    @Override
    public void customise(OpenAPI openApi) {
        for (ChannelMap map : CHANNEL_MAPS) {
            for (Schema<?> settings : NotificationOpenApiSchemas.properties(openApi, map.schemaName(), map.property())) {
                settings.setDescription(map.keyDescription());
                settings.setAdditionalProperties(channels(map.flags()));
            }
        }
    }

    private static Schema<?> channels(Flags flags) {
        var channels = new ObjectSchema();
        channels.setAdditionalProperties(false);
        channels.setDescription(flags.description);
        for (NotificationChannelOption option : NotificationChannelOption.values()) {
            Schema<?> flag = new BooleanSchema();
            if (flags == Flags.ALL) {
                channels.addRequiredItem(option.name());
            }
            else {
                flag.setType(null);
                // Ordered, so that every generation of the specification writes the two types in the same order.
                flag.setTypes(new LinkedHashSet<>(List.of("boolean", "null")));
            }
            channels.addProperty(option.name(), flag);
        }
        return channels;
    }

    /** Which channel flags a map value carries. */
    private enum Flags {

        /** Responses carry every flag. */
        ALL("All effective channel flags"),
        /** Partial writes carry only the flags to change. */
        PARTIAL("Partial channel overrides; omitted or null values leave existing flags unchanged");

        private final String description;

        Flags(String description) {
            this.description = description;
        }
    }

    /** A schema property that maps notification types to channel flags. */
    private record ChannelMap(String schemaName, String property, String keyDescription, Flags flags) {
    }
}
