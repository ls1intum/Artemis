import { Component, OnDestroy, OnInit, inject, signal } from '@angular/core';
import { faSpinner } from '@fortawesome/free-solid-svg-icons/faSpinner';
import { GlobalNotificationSettingApi } from 'app/openapi/api/global-notification-setting-api';
import { GlobalNotificationSetting } from 'app/openapi/model/global-notification-setting';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { FormsModule } from '@angular/forms';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MODULE_FEATURE_PASSKEY } from 'app/app.constants';
import { AlertService } from 'app/foundation/service/alert.service';
import { onError } from 'app/foundation/util/global.utils';
import { Subscription } from 'rxjs';
import { RouterLink } from '@angular/router';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { TumAetUiListComponent, TumAetUiListItemDirective } from '@tumaet/ui-angular/list';
import { TumAetUiToggleSwitchComponent } from '@tumaet/ui-angular/toggle-switch';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

type GlobalNotificationType = GlobalNotificationSetting['notificationType'];

export const GLOBAL_NOTIFICATION_TYPES = {
    NEW_LOGIN: 'NEW_LOGIN',
    NEW_PASSKEY_ADDED: 'NEW_PASSKEY_ADDED',
    VCS_TOKEN_EXPIRED: 'VCS_TOKEN_EXPIRED',
    SSH_KEY_EXPIRED: 'SSH_KEY_EXPIRED',
    MAINTENANCE: 'MAINTENANCE',
    MAVEN_CENTRAL_RATE_LIMIT: 'MAVEN_CENTRAL_RATE_LIMIT',
    PASSWORD_CHANGED: 'PASSWORD_CHANGED',
    CREDENTIALS_REVOKED: 'CREDENTIALS_REVOKED',
} as const satisfies Record<GlobalNotificationType, GlobalNotificationType>;

interface NotificationTypeLink {
    type: GlobalNotificationType;
    routerLink: string[];
    translationKey: string;
}

@Component({
    selector: 'jhi-email-notifications-settings',
    imports: [TranslateDirective, FaIconComponent, FormsModule, RouterLink, TumAetUiListComponent, TumAetUiListItemDirective, TumAetUiToggleSwitchComponent, ArtemisTranslatePipe],
    templateUrl: './global-notifications-settings.component.html',
    styleUrls: ['../../user-settings.css'],
})
export class GlobalNotificationsSettingsComponent implements OnInit, OnDestroy {
    private globalNotificationSettingApi = inject(GlobalNotificationSettingApi);
    private profileService = inject(ProfileService);
    private alertService = inject(AlertService);

    protected readonly faSpinner = faSpinner;
    protected readonly notificationTypes = Object.values(GLOBAL_NOTIFICATION_TYPES);
    protected readonly filteredNotificationTypes = signal<GlobalNotificationType[]>([]);
    protected readonly notificationLabels = signal<Partial<Record<GlobalNotificationType, string>>>({});

    public readonly notificationTypeLinks: NotificationTypeLink[] = [
        {
            type: GLOBAL_NOTIFICATION_TYPES.NEW_PASSKEY_ADDED,
            routerLink: ['/user-settings', 'credentials'],
            translationKey: 'artemisApp.userSettings.globalNotificationSettings.viewPasskeySettings',
        },
        {
            type: GLOBAL_NOTIFICATION_TYPES.VCS_TOKEN_EXPIRED,
            routerLink: ['/user-settings', 'credentials'],
            translationKey: 'artemisApp.userSettings.globalNotificationSettings.viewVcsTokenSettings',
        },
        {
            type: GLOBAL_NOTIFICATION_TYPES.SSH_KEY_EXPIRED,
            routerLink: ['/user-settings', 'credentials'],
            translationKey: 'artemisApp.userSettings.globalNotificationSettings.viewSshKeySettings',
        },
    ];
    readonly notificationSettings = signal<{ [key: string]: boolean } | undefined>(undefined);

    private getAllSub?: Subscription;
    private updateSub?: Subscription;

    isPasskeyEnabled = false;

    ngOnInit(): void {
        this.isPasskeyEnabled = this.profileService.isModuleFeatureActive(MODULE_FEATURE_PASSKEY);
        this.filteredNotificationTypes.set(this.notificationTypes.filter((type) => this.isSettingAvailable(type)));
        this.notificationLabels.set(Object.fromEntries(this.filteredNotificationTypes().map((type) => [type, this.getNotificationTypeLabel(type)])));
        this.loadSettings();
    }

    ngOnDestroy(): void {
        this.getAllSub?.unsubscribe();
        this.updateSub?.unsubscribe();
    }

    /**
     * Loads all notification settings for the current user
     */
    loadSettings(): void {
        this.getAllSub?.unsubscribe();
        this.getAllSub = this.globalNotificationSettingApi.getGlobalNotificationSettings().subscribe({
            next: (settings) => {
                this.notificationSettings.set(settings);
            },
            error: (error) => {
                onError(this.alertService, error);
            },
        });
    }

    /**
     * Updates a specific notification setting
     * @param type - The notification type to update
     * @param enabled - Whether the notification should be enabled
     */
    updateSetting(type: GlobalNotificationType, enabled: boolean): void {
        this.updateSub?.unsubscribe();
        this.updateSub = this.globalNotificationSettingApi.updateGlobalNotificationSetting(type, { enabled }).subscribe({
            next: () => {
                const current = this.notificationSettings();
                if (current) {
                    this.notificationSettings.set(cloneWith(current, { [type]: enabled }));
                }
                this.alertService.success('artemisApp.userSettings.globalNotificationSettings.updateSuccess');
            },
            error: (error) => onError(this.alertService, error),
        });
    }

    /**
     * Gets the translation key for a notification type label
     * @param type - The notification type
     * @returns The translation key string
     */
    getNotificationTypeLabel(type: GlobalNotificationType): string {
        return `artemisApp.userSettings.globalNotificationSettings.options.${type}`;
    }

    /**
     * Checks if a notification type should be available based on feature flags
     * @param type - The notification type to check
     * @returns true if the notification type should be displayed
     */
    isSettingAvailable(type: GlobalNotificationType): boolean {
        return type !== GLOBAL_NOTIFICATION_TYPES.NEW_PASSKEY_ADDED || this.isPasskeyEnabled;
    }
}
