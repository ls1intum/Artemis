import { Component, computed, input, output } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { TumAetUiToggleSwitchComponent } from '@tumaet/ui-angular/toggle-switch';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { CourseNotificationComponent } from 'app/notification/course-notification/course-notification/course-notification.component';
import dayjs from 'dayjs/esm';
import { CourseNotification } from 'app/notification/shared/entities/course-notification/course-notification';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { CourseNotificationChannel } from 'app/notification/shared/entities/course-notification/course-notification-channel';
import { CourseNotificationSettingSpecification } from 'app/notification/shared/entities/course-notification/course-notification-setting-specification';
import { CourseNotificationCategory } from 'app/notification/shared/entities/course-notification/course-notification-category';
import { CourseNotificationViewingStatus } from 'app/notification/shared/entities/course-notification/course-notification-viewing-status';
import { CourseNotificationService } from 'app/notification/course-notification/course-notification.service';

/**
 * Component for configuring notification settings for a specific notification type.
 * Displays a preview notification and allows toggling different notification channels.
 */
@Component({
    selector: 'jhi-course-notification-setting-specification-card',
    imports: [TranslateDirective, CourseNotificationComponent, FormsModule, TumAetUiToggleSwitchComponent, ArtemisTranslatePipe],
    templateUrl: './course-notification-setting-specification-card.component.html',
    styleUrls: ['./course-notification-setting-specification-card.component.css'],
})
export class CourseNotificationSettingSpecificationCardComponent {
    readonly settingSpecification = input.required<CourseNotificationSettingSpecification>();

    readonly onOptionChanged = output<CourseNotificationSettingSpecification>();

    protected readonly possibleChannels = Object.values(CourseNotificationChannel);
    private readonly identifier = computed(() => this.settingSpecification().identifier);
    protected readonly titleLangKey = computed(() => 'artemisApp.courseNotification.' + this.identifier() + '.settingsTitle');

    // Channel updates replace every specification. Keep the preview stable so its asynchronous markdown
    // rendering does not temporarily collapse every card in the settings grid.
    protected readonly mockNotification = computed(
        () =>
            new CourseNotification(
                1,
                1,
                this.identifier(),
                CourseNotificationCategory.GENERAL,
                CourseNotificationViewingStatus.SEEN,
                dayjs(),
                'Patterns in Software Engineering',
                undefined,
                // A preview renders whichever notification type the card is for, so it offers a placeholder for
                // every type at once. The names below appear in one payload or another, which is why this is
                // accepted as one: it is a sample for the translation, never a notification the server sent.
                {
                    authorName: 'Maria Muster',
                    postMarkdownContent: 'Can anybody tell me how to bake chocolate cookies?',
                    replyMarkdownContent: 'Can anybody tell me how to bake chocolate cookies?',
                    channelName: 'tech-support',
                    exerciseTitle: 'Modeling 123',
                    unitName: 'Modeling 123',
                    groupTitle: 'Grp 123',
                    dockerImage: 'ls1tum/artemis-maven-template:java25-7',
                    downloadDetails: 'Gradle 9.8.1',
                    chatTitle: 'Exercise 1',
                    messagePreview: 'Sure! Let me help you with that exercise.',
                    appliedCount: 3,
                    exerciseCount: 2,
                },
                '/',
            ),
    );

    /** Customize a channel without mutating the shared preset. */
    optionChanged(channel: CourseNotificationChannel, enabled: boolean) {
        const { identifier, typeId, channelSetting } = this.settingSpecification();
        this.onOptionChanged.emit(new CourseNotificationSettingSpecification(identifier, typeId, cloneWith(channelSetting, { [channel]: enabled })));
    }

    /**
     * Determines if a specific notification channel should be disabled for this notification type.
     *
     * @param option - The notification channel to check
     * @param identifier - The notification type identifier
     * @returns Whether the channel option should be disabled
     */
    isDisabled(option: string, identifier: string) {
        return CourseNotificationService.DISABLE_NOTIFICATION_CHANNEL_TYPES[identifier]?.includes(option as CourseNotificationChannel) || false;
    }
}
