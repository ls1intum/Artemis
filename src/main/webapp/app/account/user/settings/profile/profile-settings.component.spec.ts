import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { MODULE_FEATURE_ATLAS } from 'app/app.constants';
import { AccountInformationComponent } from 'app/account/user/settings/profile/account-information/account-information.component';
import { GlobalNotificationsSettingsComponent } from 'app/account/user/settings/profile/global-notifications-settings/global-notifications-settings.component';
import { ScienceSettingsComponent } from 'app/account/user/settings/profile/science-settings/science-settings.component';
import { IdeSettingsComponent } from 'app/account/user/settings/exercises/ide-preferences/ide-settings.component';
import { QuizTrainingSettingsComponent } from 'app/account/user/settings/exercises/quiz-training-settings/quiz-training-settings.component';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { ProfileSettingsComponent } from './profile-settings.component';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

@Component({ selector: 'jhi-account-information', template: '' })
class MockAccountInformationComponent {}

@Component({ selector: 'jhi-email-notifications-settings', template: '' })
class MockGlobalNotificationsSettingsComponent {}

@Component({ selector: 'jhi-science-settings', template: '' })
class MockScienceSettingsComponent {}

@Component({ selector: 'jhi-ide-preferences', template: '' })
class MockIdeSettingsComponent {}

@Component({ selector: 'jhi-quiz-training-settings', template: '' })
class MockQuizTrainingSettingsComponent {}

describe('ProfileSettingsComponent', () => {
    let fixture: ComponentFixture<ProfileSettingsComponent>;
    let profileService: { isModuleFeatureActive: ReturnType<typeof vi.fn> };

    beforeEach(async () => {
        profileService = { isModuleFeatureActive: vi.fn().mockReturnValue(false) };

        await TestBed.configureTestingModule({
            imports: [ProfileSettingsComponent],
            providers: [
                { provide: ProfileService, useValue: profileService },
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        })
            .overrideComponent(ProfileSettingsComponent, {
                remove: {
                    imports: [AccountInformationComponent, GlobalNotificationsSettingsComponent, ScienceSettingsComponent, QuizTrainingSettingsComponent, IdeSettingsComponent],
                },
                add: {
                    imports: [
                        MockAccountInformationComponent,
                        MockGlobalNotificationsSettingsComponent,
                        MockScienceSettingsComponent,
                        MockQuizTrainingSettingsComponent,
                        MockIdeSettingsComponent,
                    ],
                },
            })
            .compileComponents();
    });

    const createComponent = (): void => {
        fixture = TestBed.createComponent(ProfileSettingsComponent);
        fixture.detectChanges();
    };

    it('renders Account Information, Notifications, Privacy, and IDE Preferences in that order', () => {
        createComponent();

        expect(fixture.nativeElement.querySelector('jhi-account-information')).toBeTruthy();
        expect(fixture.nativeElement.querySelector('jhi-email-notifications-settings')).toBeTruthy();
        const sections = Array.from(fixture.nativeElement.querySelectorAll('section')).map((section: Element) => section.firstElementChild?.tagName.toLowerCase());
        expect(sections).toEqual(['jhi-account-information', 'jhi-email-notifications-settings', 'h2', 'jhi-ide-preferences']);
        expect(fixture.nativeElement.querySelector('jhi-quiz-training-settings')).toBeTruthy();
    });

    it('does not instantiate Data Sharing when Atlas is unavailable', () => {
        createComponent();

        expect(fixture.nativeElement.querySelector('jhi-science-settings')).toBeFalsy();
    });

    it('renders Data Sharing when Atlas is available', () => {
        profileService.isModuleFeatureActive.mockImplementation((feature) => feature === MODULE_FEATURE_ATLAS);

        createComponent();

        expect(fixture.nativeElement.querySelector('jhi-science-settings')).toBeTruthy();
        const privacySection = fixture.nativeElement.querySelectorAll('section')[2];
        expect(Array.from(privacySection.children, (element: Element) => element.tagName.toLowerCase())).toEqual(['h2', 'jhi-science-settings', 'jhi-quiz-training-settings']);
    });
});
