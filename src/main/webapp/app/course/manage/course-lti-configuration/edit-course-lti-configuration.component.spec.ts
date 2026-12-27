import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { HttpResponse, provideHttpClient } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { of } from 'rxjs';
import { MockComponent, MockDirective, MockModule, MockPipe, MockProvider } from 'ng-mocks';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { EditCourseLtiConfigurationComponent } from 'app/course/manage/course-lti-configuration/edit-course-lti-configuration.component';
import { Course } from 'app/course/shared/entities/course.model';
import { OnlineCourseConfiguration } from 'app/lti/shared/entities/online-course-configuration.model';
import { LtiPlatformConfiguration } from 'app/lti/shared/entities/lti-configuration.model';
import { LtiConfigurationService } from 'app/admin/lti-configuration/lti-configuration.service';
import { mockedActivatedRoute } from 'test/helpers/mocks/activated-route/mock-activated-route-query-param-map';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { Router } from '@angular/router';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { regexValidator } from 'app/shared-ui/form/shortname-validator.directive';
import { LOGIN_PATTERN, LTI_USER_PREFIX_MAX_LENGTH } from 'app/foundation/constants/input.constants';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { FormFooterComponent } from 'app/shared-ui/form/form-footer/form-footer.component';
import { FormSectionComponent } from 'app/shared-ui/form/form-section/form-section.component';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';

describe('Edit Course LTI Configuration Component', () => {
    let comp: EditCourseLtiConfigurationComponent;
    let fixture: ComponentFixture<EditCourseLtiConfigurationComponent>;
    let courseService: CourseManagementService;

    const router = new MockRouter();

    const onlineCourseConfiguration = {
        id: 1,
        userPrefix: 'prefix',
        requireExistingUser: false,
    } satisfies OnlineCourseConfiguration;
    let courseData: Course;

    beforeEach(async () => {
        courseData = {
            id: 123,
            title: 'Course Title',
            isAtLeastInstructor: true,
            onlineCourseConfiguration,
        } as Course;
        await TestBed.configureTestingModule({
            imports: [EditCourseLtiConfigurationComponent],
            providers: [
                MockProvider(CourseManagementService),
                { provide: Router, useValue: router },
                mockedActivatedRoute(
                    {},
                    {},
                    {
                        course: courseData,
                    },
                    {},
                ),
                { provide: AccountService, useClass: MockAccountService },
                { provide: TranslateService, useClass: MockTranslateService },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        })
            .overrideComponent(EditCourseLtiConfigurationComponent, {
                set: {
                    imports: [
                        MockModule(ReactiveFormsModule),
                        MockDirective(TranslateDirective),
                        MockPipe(ArtemisTranslatePipe),
                        MockComponent(FormFooterComponent),
                        MockComponent(FormSectionComponent),
                        MockComponent(HelpIconComponent),
                        MockComponent(TumAetUiMessageComponent),
                    ],
                },
            })
            .compileComponents();

        fixture = TestBed.createComponent(EditCourseLtiConfigurationComponent);
        comp = fixture.componentInstance;
        courseService = TestBed.inject(CourseManagementService);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize', () => {
        fixture.detectChanges();
        expect(EditCourseLtiConfigurationComponent).not.toBeNull();
    });

    describe('OnInit', () => {
        it('should load course with online course configuration', () => {
            comp.ngOnInit();

            expect(comp.course()).toEqual(courseData);
            expect(comp.onlineCourseConfiguration()).toEqual(courseData.onlineCourseConfiguration);
            expect(comp.onlineCourseConfigurationForm.get(['id'])?.value).toBe(onlineCourseConfiguration.id);
            expect(comp.onlineCourseConfigurationForm.get(['userPrefix'])?.value).toBe(onlineCourseConfiguration.userPrefix);
            expect(comp.onlineCourseConfigurationForm.get(['requireExistingUser'])?.value).toBe(onlineCourseConfiguration.requireExistingUser);
        });
    });

    it('should save upon form submission and navigate', () => {
        fixture.detectChanges();

        const changedConfiguration = { ...onlineCourseConfiguration };

        comp.onlineCourseConfigurationForm = new FormGroup({
            id: new FormControl(changedConfiguration.id),
            userPrefix: new FormControl(changedConfiguration.userPrefix, { validators: [regexValidator(LOGIN_PATTERN)] }),
            requireExistingUser: new FormControl(changedConfiguration.requireExistingUser),
        });

        const updatedStub = vi.spyOn(courseService, 'updateOnlineCourseConfiguration').mockReturnValue(of(changedConfiguration));
        const navigateSpy = vi.spyOn(router, 'navigate');

        expect(comp.isSaving()).toBe(false);

        comp.save();

        expect(updatedStub).toHaveBeenCalledOnce();
        expect(updatedStub).toHaveBeenCalledWith(123, changedConfiguration);
        expect(navigateSpy).toHaveBeenCalledOnce();
        expect(navigateSpy).toHaveBeenCalledWith(['course-management', courseData.id!.toString(), 'lti-configuration']);
    });

    describe('loading the LTI platforms', () => {
        it('should load the platforms for administrators', () => {
            const querySpy = vi
                .spyOn(TestBed.inject(LtiConfigurationService), 'query')
                .mockReturnValue(of(new HttpResponse<LtiPlatformConfiguration[]>({ body: [], status: 200 })));

            fixture.detectChanges();

            expect(querySpy).toHaveBeenCalled();
        });

        it('should not request the platforms for users who are not administrators', () => {
            (TestBed.inject(AccountService) as unknown as MockAccountService).isAdmin.set(false);
            const querySpy = vi.spyOn(TestBed.inject(LtiConfigurationService), 'query');

            fixture.detectChanges();

            expect(querySpy).not.toHaveBeenCalled();
        });
    });

    describe('choosing the LTI platform', () => {
        const moodle = { id: 1, customName: 'Moodle', originalUrl: 'https://moodle.example.edu' } as LtiPlatformConfiguration;
        const edx = { id: 2, originalUrl: 'https://edx.example.edu' } as LtiPlatformConfiguration;

        const loadPlatforms = (platforms: LtiPlatformConfiguration[]) =>
            vi.spyOn(TestBed.inject(LtiConfigurationService), 'query').mockReturnValue(of(new HttpResponse<LtiPlatformConfiguration[]>({ body: platforms, status: 200 })));

        it('should offer the platforms with their name and URL', () => {
            loadPlatforms([moodle, edx]);

            fixture.detectChanges();

            expect(comp.platformOptions()).toEqual([
                { platform: moodle, label: 'Moodle https://moodle.example.edu' },
                { platform: edx, label: 'https://edx.example.edu' },
            ]);
        });

        it('should offer the platform of the course once, as the object the form holds', () => {
            const current = { ...edx } as LtiPlatformConfiguration;
            courseData.onlineCourseConfiguration = { ...onlineCourseConfiguration, ltiPlatformConfiguration: current };
            loadPlatforms([moodle, edx]);

            fixture.detectChanges();

            expect(comp.platformOptions().map(({ platform }) => platform.id)).toEqual([2, 1]);
            expect(comp.platformOptions()[0].platform).toBe(comp.onlineCourseConfigurationForm.get('ltiPlatformConfiguration')?.value);
        });
    });

    it('should show a message instead of the form for a course without a configuration', () => {
        courseData.onlineCourseConfiguration = undefined;
        const querySpy = vi.spyOn(TestBed.inject(LtiConfigurationService), 'query');

        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('[data-testid="no-lti-configuration"]')).not.toBeNull();
        expect(fixture.nativeElement.querySelector('form')).toBeNull();
        expect(querySpy).not.toHaveBeenCalled();
    });

    it('should name the user prefix as what keeps the form from being saved', () => {
        fixture.detectChanges();
        const reasonKeys = () => comp['invalidReasons'].map((reason) => reason.translateKey);
        expect(reasonKeys()).toEqual([]);

        comp.userPrefix.setValue('');
        expect(reasonKeys()).toEqual(['entity.validation.required']);
        expect(comp['invalidReasons'][0].field?.elementId).toBe('field_userPrefix');

        comp.userPrefix.setValue('no spaces');
        expect(reasonKeys()).toEqual(['artemisApp.lti.edit.form.userPrefix.forbidden']);

        comp.userPrefix.setValue('p'.repeat(LTI_USER_PREFIX_MAX_LENGTH + 1));
        expect(reasonKeys()).toEqual(['artemisApp.lti.edit.form.userPrefix.maxlength']);
    });

    describe('userPrefix getter', () => {
        it('should return the userPrefix form control', () => {
            fixture.detectChanges();

            const userPrefixControl = comp.userPrefix;

            expect(userPrefixControl).toBeDefined();
            expect(userPrefixControl.value).toBe(onlineCourseConfiguration.userPrefix);
        });

        it('should accept a user prefix up to the maximum length and reject a longer one', () => {
            fixture.detectChanges();
            const userPrefixControl = comp.userPrefix;

            userPrefixControl.setValue('p'.repeat(LTI_USER_PREFIX_MAX_LENGTH));
            expect(userPrefixControl.errors).toBeNull();

            userPrefixControl.setValue('p'.repeat(LTI_USER_PREFIX_MAX_LENGTH + 1));
            expect(userPrefixControl.errors?.['maxlength']).toBeDefined();
            expect(comp.onlineCourseConfigurationForm.invalid).toBe(true);
        });
    });
});
