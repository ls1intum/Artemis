import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { LearnerProfileComponent } from './learner-profile.component';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { AlertService } from 'app/foundation/service/alert.service';
import { MockAlertService } from 'test/helpers/mocks/service/mock-alert.service';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { MockProvider } from 'ng-mocks';
import { CourseLearnerProfileApi } from 'app/openapi/api/course-learner-profile-api';
import { LearnerProfileApi } from 'app/openapi/api/learner-profile-api';
import { of, throwError } from 'rxjs';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { MODULE_FEATURE_ATLAS, MODULE_FEATURE_IRIS } from 'app/app.constants';

describe('LearnerProfileComponent', () => {
    let component: LearnerProfileComponent;
    let fixture: ComponentFixture<LearnerProfileComponent>;
    let profileService: ProfileService;
    let learnerProfileApi: LearnerProfileApi;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [LearnerProfileComponent],
            providers: [
                SessionStorageService,
                { provide: AlertService, useClass: MockAlertService },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ProfileService, useClass: MockProfileService },
                MockProvider(LearnerProfileApi),
                MockProvider(CourseLearnerProfileApi),
                MockProvider(CourseManagementService),
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(LearnerProfileComponent);
        component = fixture.componentInstance;
        profileService = TestBed.inject(ProfileService);
        learnerProfileApi = TestBed.inject(LearnerProfileApi);
        fixture.detectChanges();
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should create', () => {
        expect(component).toBeTruthy();
    });

    it('should render the component', () => {
        const compiled = fixture.nativeElement;
        expect(compiled).toBeTruthy();
    });

    describe('module gating', () => {
        /** Marks exactly the given module features active, so a test states the whole module configuration it means. */
        const setActiveModules = (features: string[]) => vi.spyOn(profileService, 'isModuleFeatureActive').mockImplementation((feature) => features.includes(feature));

        const render = async () => {
            await component['initializeLearnerProfileComponent']();
            fixture.detectChanges();
        };

        const query = (selector: string) => fixture.nativeElement.querySelector(selector);

        const sectionSeparator = () => query('[data-testid="learning-settings-sections"] > hr');

        it('should not request the learner profile nor render the atlas sections when the atlas module is inactive', async () => {
            const getLearnerProfile = vi.spyOn(learnerProfileApi, 'getOrCreateLearnerProfile');
            setActiveModules([MODULE_FEATURE_IRIS]);

            await render();

            expect(component.atlasEnabled()).toBe(false);
            // Both endpoints are @Conditional(AtlasEnabled) on the server, so any request would answer 404
            expect(getLearnerProfile).not.toHaveBeenCalled();
            expect(query('jhi-feedback-learner-profile')).toBeFalsy();
            expect(query('jhi-course-learner-profile')).toBeFalsy();
            expect(sectionSeparator()).toBeFalsy();
        });

        it('should request the learner profile and render every section when the atlas module is active', async () => {
            const getLearnerProfile = vi.spyOn(learnerProfileApi, 'getOrCreateLearnerProfile').mockReturnValue(of({ id: 1, feedbackDetail: 2, feedbackFormality: 2 }));
            vi.spyOn(TestBed.inject(CourseLearnerProfileApi), 'getCourseLearnerProfiles').mockReturnValue(of([]));
            setActiveModules([MODULE_FEATURE_ATLAS, MODULE_FEATURE_IRIS]);

            await render();

            expect(component.atlasEnabled()).toBe(true);
            expect(component.coursePanelEnabled()).toBe(true);
            expect(getLearnerProfile).toHaveBeenCalled();
            expect(query('jhi-feedback-learner-profile')).toBeTruthy();
            expect(query('jhi-course-learner-profile')).toBeTruthy();
            expect(sectionSeparator()).toBeFalsy();
        });

        it('should report a failing atlas request as information and still open the course panel', async () => {
            vi.spyOn(learnerProfileApi, 'getOrCreateLearnerProfile').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500, statusText: 'Internal Server Error' })));
            vi.spyOn(TestBed.inject(CourseLearnerProfileApi), 'getCourseLearnerProfiles').mockReturnValue(of([]));
            setActiveModules([MODULE_FEATURE_ATLAS]);
            const info = vi.spyOn(TestBed.inject(AlertService), 'info');

            await render();

            expect(info).toHaveBeenCalledWith('artemisApp.learnerProfile.loadFailed');
            // A failed base request must not keep the course section from loading on its own
            expect(component.coursePanelEnabled()).toBe(true);
        });
    });
});
