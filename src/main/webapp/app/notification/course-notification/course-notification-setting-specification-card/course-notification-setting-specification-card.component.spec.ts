import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { CourseNotificationSettingSpecificationCardComponent } from 'app/notification/course-notification/course-notification-setting-specification-card/course-notification-setting-specification-card.component';
import { CourseNotificationSettingSpecification } from 'app/notification/shared/entities/course-notification/course-notification-setting-specification';
import { CourseNotificationChannel } from 'app/notification/shared/entities/course-notification/course-notification-channel';
import { FormsModule } from '@angular/forms';
import { By } from '@angular/platform-browser';
import { MockComponent } from 'ng-mocks';
import { CourseNotificationComponent } from 'app/notification/course-notification/course-notification/course-notification.component';
import { MockDirective } from 'ng-mocks';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { CourseNotificationChannelSetting } from 'app/notification/shared/entities/course-notification/course-notification-channel-setting';
import { TranslateService } from '@ngx-translate/core';

describe('CourseNotificationSettingSpecificationCardComponent', () => {
    let component: CourseNotificationSettingSpecificationCardComponent;
    let fixture: ComponentFixture<CourseNotificationSettingSpecificationCardComponent>;

    const testChannelSetting: CourseNotificationChannelSetting = {
        [CourseNotificationChannel.PUSH]: true,
        [CourseNotificationChannel.EMAIL]: false,
        [CourseNotificationChannel.WEBAPP]: true,
    };

    const testSpecification = new CourseNotificationSettingSpecification('newPostNotification', 1, testChannelSetting);

    afterEach(() => {
        vi.restoreAllMocks();
    });

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [CourseNotificationSettingSpecificationCardComponent, FormsModule, MockDirective(TranslateDirective), MockComponent(CourseNotificationComponent)],
            providers: [{ provide: TranslateService, useValue: { instant: vi.fn((key: string) => key), get: vi.fn() } }],
        });
        TestBed.overrideComponent(CourseNotificationSettingSpecificationCardComponent, {
            remove: { imports: [TranslateDirective, CourseNotificationComponent] },
            add: { imports: [MockDirective(TranslateDirective), MockComponent(CourseNotificationComponent)] },
        });
        fixture = TestBed.createComponent(CourseNotificationSettingSpecificationCardComponent);
        component = fixture.componentInstance;

        fixture.componentRef.setInput('settingSpecification', testSpecification);

        fixture.detectChanges();
    });

    it('should create', () => {
        expect(component).toBeTruthy();
    });

    it('should initialize component properties from the input specification', () => {
        expect(component['titleLangKey']()).toBe('artemisApp.courseNotification.newPostNotification.settingsTitle');
        expect(component.settingSpecification().typeId).toBe(1);
        expect(component.settingSpecification().channelSetting).toEqual(testChannelSetting);

        expect(component['mockNotification']()).toBeDefined();
        expect(component['mockNotification']().notificationType).toBe('newPostNotification');
        expect(component['mockNotification']().notificationId).toBe(1);
    });

    it('should render notification preview using CourseNotificationComponent', () => {
        const notificationComponent = fixture.debugElement.query(By.directive(CourseNotificationComponent));
        expect(notificationComponent).not.toBeNull();

        const courseNotification = notificationComponent.componentInstance.courseNotification;
        const value = typeof courseNotification === 'function' ? courseNotification() : courseNotification;
        expect(value).toBe(component['mockNotification']());
    });

    it('should disable channels based on CourseNotificationService.DISABLE_NOTIFICATION_CHANNEL_TYPES', () => {
        fixture.detectChanges();

        expect(component['isDisabled'](CourseNotificationChannel.EMAIL, 'newPostNotification')).toBe(true);
        expect(component['isDisabled'](CourseNotificationChannel.PUSH, 'newPostNotification')).toBe(false);
        expect(component['isDisabled'](CourseNotificationChannel.WEBAPP, 'newPostNotification')).toBe(false);

        const isDisabledSpy = vi.spyOn(component as any, 'isDisabled');

        fixture.detectChanges();

        expect(isDisabledSpy).toHaveBeenCalledWith(CourseNotificationChannel.EMAIL, 'newPostNotification');
        expect(isDisabledSpy).toHaveBeenCalledWith(CourseNotificationChannel.PUSH, 'newPostNotification');
        expect(isDisabledSpy).toHaveBeenCalledWith(CourseNotificationChannel.WEBAPP, 'newPostNotification');
    });

    it('updates channels without reinitializing the asynchronous notification preview', () => {
        const preview = component['mockNotification']();
        const changed = { ...testChannelSetting, [CourseNotificationChannel.PUSH]: false };
        fixture.componentRef.setInput('settingSpecification', new CourseNotificationSettingSpecification('newPostNotification', 1, changed));
        fixture.detectChanges();

        expect(component['mockNotification']()).toBe(preview);
        fixture.componentRef.setInput('settingSpecification', new CourseNotificationSettingSpecification('newAnswerNotification', 2, changed));
        fixture.detectChanges();
        expect(component['mockNotification']().notificationType).toBe('newAnswerNotification');
    });

    it('emits the changed channel under the notification identifier without changing the preset', () => {
        const emitSpy = vi.spyOn(component.onOptionChanged, 'emit');
        component.optionChanged(CourseNotificationChannel.PUSH, false);

        expect(emitSpy).toHaveBeenCalledExactlyOnceWith(
            new CourseNotificationSettingSpecification('newPostNotification', 1, { ...testChannelSetting, [CourseNotificationChannel.PUSH]: false }),
        );
        expect(testChannelSetting[CourseNotificationChannel.PUSH]).toBe(true);
    });
});
