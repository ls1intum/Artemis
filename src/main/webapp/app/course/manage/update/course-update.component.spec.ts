import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { HttpErrorResponse, HttpResponse, provideHttpClient } from '@angular/common/http';
import { ApplicationRef } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { FormControl, FormGroup, FormsModule, ReactiveFormsModule } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { LoadedImage } from 'app/shared-ui/image-cropper/interfaces/loaded-image.interface';
import { LoadImageService } from 'app/shared-ui/image-cropper/services/load-image.service';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { CourseUpdateComponent } from 'app/course/manage/update/course-update.component';
import { Course, CourseInformationSharingConfiguration, isCommunicationEnabled, isMessagingEnabled } from 'app/course/shared/entities/course.model';
import { toCourseCreateDTO, toCourseUpdateDTO } from 'app/course/shared/entities/course-update-dto.model';
import { InitialCommitAuthorMode } from 'app/course/shared/entities/course-configuration.model';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { MockComponent, MockProvider } from 'ng-mocks';
import { of, throwError } from 'rxjs';
import { ImageCropperComponent } from 'app/shared-ui/image-cropper/component/image-cropper.component';
import { OrganizationManagementService } from 'app/admin/organization-management/organization-management.service';
import { Organization } from 'app/admin/organization-management/organization.model';
import dayjs from 'dayjs/esm';
import { RepositoryReopenService } from 'app/programming/shared/services/repository-reopen.service';
import { CourseAdminService } from 'app/course/manage/services/course-admin.service';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { CourseStorageService } from 'app/course/manage/services/course-storage.service';
import { CourseLinksComponent } from 'app/course/manage/course-links/course-links.component';
import { By } from '@angular/platform-browser';
import { typeIntoInputNumber } from 'src/test/javascript/spec/helpers/input-number-test-helpers';
import { EventManager } from 'app/foundation/service/event-manager.service';
import { AlertService, AlertType } from 'app/foundation/service/alert.service';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ImageCropperModalComponent } from 'app/course/manage/image-cropper-modal/image-cropper-modal.component';
import { FeatureToggle, FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';
import { MockFeatureToggleService } from 'test/helpers/mocks/service/mock-feature-toggle.service';
import { MODULE_FEATURE_ATLAS, MODULE_FEATURE_ATLASLLM, MODULE_FEATURE_LTI } from 'app/app.constants';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { MockActivatedRoute } from 'test/helpers/mocks/activated-route/mock-activated-route';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { ProgrammingLanguage } from 'app/programming/shared/entities/programming-exercise.model';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { ProfileInfo } from 'app/core/layouts/profiles/profile-info.model';
import { TemplateFileApi } from 'app/openapi/api/template-file-api';
import { CompetencyOrchestrationApi } from 'app/openapi/api/competency-orchestration-api';
import { deepClone } from 'app/foundation/util/deep-clone.util';
import { ArtemisNavigationUtilService } from 'app/foundation/util/navigation.utils';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';

// Stub the orchestrator-defaults fetch globally so the course-update form's ngOnInit never issues a
// real HTTP request when Atlas is active — otherwise the HttpTestingController.verify() blocks would
// see an unexpected GET /api/atlas/orchestrator/defaults. Individual tests re-spy for specific values.
beforeEach(() => {
    // jsdom does not lay out the page, so it cannot scroll to a field.
    Element.prototype.scrollTo = vi.fn();
    vi.spyOn(CompetencyOrchestrationApi.prototype, 'getDefaults').mockReturnValue(of({ debounceWindowSeconds: 1800, maxDailyOrchestrations: 10 }));
});

describe('Course Management Update Component', () => {
    let comp: CourseUpdateComponent;
    let fixture: ComponentFixture<CourseUpdateComponent>;
    let courseManagementService: CourseManagementService;
    let courseAdminService: CourseAdminService;
    let profileService: ProfileService;
    let organizationService: OrganizationManagementService;
    let loadImageService: LoadImageService;
    let accountService: AccountService;
    let course: Course;
    const validTimeZone = 'Europe/Berlin';
    let loadImageSpy: ReturnType<typeof vi.spyOn>;
    let eventManager: EventManager;
    let navigationUtilService: ArtemisNavigationUtilService;

    beforeEach(async () => {
        course = new Course();
        course.id = 123;
        course.title = 'testCourseTitle';
        course.shortName = 'testShortName';
        course.description = 'description';
        course.startDate = dayjs();
        course.endDate = dayjs();
        course.semester = 'testSemester';
        course.defaultProgrammingLanguage = ProgrammingLanguage.PYTHON;
        course.testCourse = true;
        course.onlineCourse = true;
        course.complaintsEnabled = true;
        course.requestMoreFeedbackEnabled = true;
        course.maxComplaints = 12;
        course.maxTeamComplaints = 13;
        course.maxComplaintTimeDays = 14;
        course.maxComplaintTextLimit = 500;
        course.maxComplaintResponseTextLimit = 1000;
        course.maxRequestMoreFeedbackTimeDays = 15;
        course.courseInformationSharingConfiguration = CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING;
        course.enrollmentEnabled = true;
        course.enrollmentConfirmationMessage = 'testEnrollmentConfirmationMessage';
        course.presentationScore = 16;
        course.color = 'testColor';
        course.courseIcon = 'testCourseIcon';
        course.courseIconPath = 'api/core/files/testCourseIcon';
        course.timeZone = 'Europe/London';
        course.learningPathsEnabled = true;
        course.presentationAssessmentsEnabled = true;

        const route = {
            data: of({ course }),
        } as any as ActivatedRoute;

        (Intl as any).supportedValuesOf = () => [validTimeZone];

        await TestBed.configureTestingModule({
            imports: [CourseUpdateComponent, ReactiveFormsModule, FormsModule, ImageCropperComponent],
            providers: [
                { provide: ActivatedRoute, useValue: route },
                LocalStorageService,
                SessionStorageService,
                { provide: AccountService, useClass: MockAccountService },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ProfileService, useClass: MockProfileService },
                { provide: Router, useClass: MockRouter },
                MockProvider(LoadImageService),
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        })
            .overrideComponent(CourseUpdateComponent, { remove: { imports: [ImageCropperModalComponent] }, add: { imports: [MockComponent(ImageCropperModalComponent)] } })
            .compileComponents();

        fixture = TestBed.createComponent(CourseUpdateComponent);
        comp = fixture.componentInstance;
        courseManagementService = TestBed.inject(CourseManagementService);
        courseAdminService = TestBed.inject(CourseAdminService);
        profileService = TestBed.inject(ProfileService);
        organizationService = TestBed.inject(OrganizationManagementService);
        loadImageService = TestBed.inject(LoadImageService);
        loadImageSpy = vi.spyOn(loadImageService, 'loadImageFile');
        accountService = TestBed.inject(AccountService);
        eventManager = TestBed.inject(EventManager);
        navigationUtilService = TestBed.inject(ArtemisNavigationUtilService);
    });

    afterEach(() => {
        vi.restoreAllMocks();
        (Intl as any).supportedValuesOf = undefined;
    });

    it('loads instructor welcome context and saves an intentional clear without dropping course configuration', () => {
        course.courseConfiguration = { studentWelcomeContext: 'Learn through practice.', gradeRelevant: false, dataRetentionHold: true };
        vi.spyOn(profileService, 'getProfileInfo').mockReturnValue({ ...profileService.getProfileInfo(), activeProfiles: [], activeModuleFeatures: [] });
        vi.spyOn(organizationService, 'getOrganizationsByCourse').mockReturnValue(of([]));
        comp.ngOnInit();
        fixture.detectChanges();
        expect(comp.courseForm.controls['studentWelcomeContext'].value).toBe('Learn through practice.');
        const update = vi.spyOn(courseManagementService, 'update').mockReturnValue(of(new HttpResponse({ body: course })));
        comp.courseForm.controls['studentWelcomeContext'].setValue('');
        comp.save();
        const saved = update.mock.calls[0][1];
        expect(toCourseUpdateDTO(saved).studentWelcomeContext).toBe('');
        expect(saved.courseConfiguration?.gradeRelevant).toBe(false);
        expect(saved.courseConfiguration?.dataRetentionHold).toBe(true);
    });

    describe('first commit author', () => {
        function open(configuration: Course['courseConfiguration']) {
            course.courseConfiguration = configuration;
            vi.spyOn(profileService, 'getProfileInfo').mockReturnValue({ ...profileService.getProfileInfo(), activeProfiles: [], activeModuleFeatures: [] });
            vi.spyOn(organizationService, 'getOrganizationsByCourse').mockReturnValue(of([]));
            comp.ngOnInit();
            fixture.detectChanges();
            return vi.spyOn(courseManagementService, 'update').mockReturnValue(of(new HttpResponse({ body: course })));
        }

        it('offers the setting for a stored course and keeps the exercise creator by default', () => {
            const update = open({ gradeRelevant: true });
            expect(fixture.nativeElement.querySelector('[data-testid="course-initial-commit-author"]')).not.toBeNull();

            comp.save();

            expect(toCourseUpdateDTO(update.mock.calls[0][1]).initialCommitAuthor).toEqual({ mode: InitialCommitAuthorMode.EXERCISE_CREATOR, name: undefined, email: undefined });
        });

        it('saves the stored custom identity and drops it when another mode is chosen', () => {
            const update = open({ gradeRelevant: true, initialCommitAuthor: { mode: InitialCommitAuthorMode.CUSTOM, name: 'Course Team', email: 'team@university.example' } });
            comp.courseForm.get('initialCommitAuthor.name')!.setValue('  Teaching Team ');

            comp.save();
            expect(toCourseUpdateDTO(update.mock.calls[0][1]).initialCommitAuthor).toEqual({
                mode: InitialCommitAuthorMode.CUSTOM,
                name: 'Teaching Team',
                email: 'team@university.example',
            });

            comp.courseForm.get('initialCommitAuthor.mode')!.setValue(InitialCommitAuthorMode.PLACEHOLDER);
            comp.save();
            expect(toCourseUpdateDTO(update.mock.calls[1][1]).initialCommitAuthor).toEqual({ mode: InitialCommitAuthorMode.PLACEHOLDER, name: undefined, email: undefined });
        });

        it('keeps the course from being saved while the custom identity is incomplete', () => {
            open({ gradeRelevant: true });
            comp.courseForm.get('initialCommitAuthor.mode')!.setValue(InitialCommitAuthorMode.CUSTOM);

            expect(comp.courseForm.get('initialCommitAuthor')!.invalid).toBe(true);
            expect(comp.issues().map((issue) => issue.targetId)).toEqual(expect.arrayContaining(['initialCommitAuthorName', 'initialCommitAuthorEmail']));
        });

        it('does not offer the setting while a course is created', () => {
            course.id = undefined;
            vi.spyOn(profileService, 'getProfileInfo').mockReturnValue({ ...profileService.getProfileInfo(), activeProfiles: [], activeModuleFeatures: [] });
            vi.spyOn(organizationService, 'getOrganizationsByCourse').mockReturnValue(of([]));
            comp.ngOnInit();
            fixture.detectChanges();

            expect(comp.courseForm.get('initialCommitAuthor')).toBeNull();
            expect(fixture.nativeElement.querySelector('[data-testid="course-initial-commit-author"]')).toBeNull();
        });
    });

    describe('previousState', () => {
        it('keeps canceled enrollment edits out of the resolved course used by the management shell', () => {
            vi.spyOn(organizationService, 'getOrganizationsByCourse').mockReturnValue(of([]));
            vi.spyOn(navigationUtilService, 'navigateBackWithOptional').mockImplementation(() => undefined);
            comp.ngOnInit();
            comp.changeOnlineCourse();
            comp.changeEnrollmentEnabled();
            expect(comp.course.onlineCourse).toBe(false);
            expect(comp.course.enrollmentEnabled).toBe(false);

            comp.previousState();

            expect(course.onlineCourse).toBe(true);
            expect(course.enrollmentEnabled).toBe(true);
        });

        it('should fall back to the management page when editing an existing course', () => {
            const navigateBackSpy = vi.spyOn(navigationUtilService, 'navigateBackWithOptional').mockImplementation(() => undefined);

            comp.course = course;
            comp.previousState();

            expect(navigateBackSpy).toHaveBeenCalledWith(['course-management'], '123');
        });

        it('should fall back to the course overview when creating a course', () => {
            const navigateBackSpy = vi.spyOn(navigationUtilService, 'navigateBackWithOptional').mockImplementation(() => undefined);
            comp.course = new Course();

            comp.previousState();

            expect(navigateBackSpy).toHaveBeenCalledWith(['courses'], undefined);
        });
    });

    describe('max points validation', () => {
        it('should invalidate the form and block submission when max points exceed the limit', () => {
            const profileInfo = { activeProfiles: [], activeModuleFeatures: [] } as unknown as ProfileInfo;
            vi.spyOn(profileService, 'getProfileInfo').mockReturnValue(profileInfo);
            vi.spyOn(organizationService, 'getOrganizationsByCourse').mockReturnValue(of([]));

            comp.ngOnInit();
            fixture.detectChanges();

            const maxPointsControl = comp.courseForm.get('maxPoints')!;
            maxPointsControl.setValue(10000);
            expect(maxPointsControl.hasError('max')).toBe(true);
            expect(comp.courseForm.invalid).toBe(true);

            maxPointsControl.setValue(9999);
            expect(maxPointsControl.hasError('max')).toBe(false);
        });

        it('should reject max points below the lower bound and non-integer values', () => {
            const profileInfo = { activeProfiles: [], activeModuleFeatures: [] } as unknown as ProfileInfo;
            vi.spyOn(profileService, 'getProfileInfo').mockReturnValue(profileInfo);
            vi.spyOn(organizationService, 'getOrganizationsByCourse').mockReturnValue(of([]));

            comp.ngOnInit();
            fixture.detectChanges();

            const maxPointsControl = comp.courseForm.get('maxPoints')!;

            maxPointsControl.setValue(0);
            expect(maxPointsControl.hasError('min')).toBe(true);

            maxPointsControl.setValue(10.5);
            expect(maxPointsControl.hasError('notInteger')).toBe(true);

            maxPointsControl.setValue(10);
            expect(maxPointsControl.hasError('notInteger')).toBe(false);
            expect(maxPointsControl.hasError('min')).toBe(false);
        });

        it('should write the typed max points into the form control and report a fractional value as not an integer', () => {
            const profileInfo = { activeProfiles: [], activeModuleFeatures: [] } as unknown as ProfileInfo;
            vi.spyOn(profileService, 'getProfileInfo').mockReturnValue(profileInfo);
            vi.spyOn(organizationService, 'getOrganizationsByCourse').mockReturnValue(of([]));

            comp.ngOnInit();
            fixture.detectChanges();

            const maxPointsInput = fixture.nativeElement.querySelector('#field_maxPoints') as HTMLInputElement;
            const maxPointsControl = comp.courseForm.get('maxPoints')!;

            typeIntoInputNumber(maxPointsInput, '120');
            expect(maxPointsControl.value).toBe(120);
            expect(maxPointsControl.valid).toBe(true);

            typeIntoInputNumber(maxPointsInput, '10.5');
            expect(maxPointsControl.value).toBe(10.5);
            expect(maxPointsControl.hasError('notInteger')).toBe(true);
        });
    });

    describe('ngOnInit', () => {
        it('should load a grade-relevance opt-out (gradeRelevant=false) as an unchecked control', () => {
            // A course that opted out of grade relevance must load unchecked, otherwise a later save would silently flip
            // it back to grade-relevant and extend its data-retention period.
            course.courseConfiguration = { gradeRelevant: false };
            vi.spyOn(profileService, 'getProfileInfo').mockReturnValue({ activeProfiles: [], activeModuleFeatures: [] } as unknown as ProfileInfo);
            vi.spyOn(organizationService, 'getOrganizationsByCourse').mockReturnValue(of([]));

            comp.ngOnInit();

            expect(comp.courseForm.get('gradeRelevant')?.value).toBe(false);
        });

        it('should default the grade-relevance control to checked when the course has no configuration', () => {
            course.courseConfiguration = undefined;
            vi.spyOn(profileService, 'getProfileInfo').mockReturnValue({ activeProfiles: [], activeModuleFeatures: [] } as unknown as ProfileInfo);
            vi.spyOn(organizationService, 'getOrganizationsByCourse').mockReturnValue(of([]));

            comp.ngOnInit();

            expect(comp.courseForm.get('gradeRelevant')?.value).toBe(true);
        });

        it('should load an active data-retention hold as a checked control', () => {
            // A course held because of a pending objection must load checked, otherwise saving the form would silently
            // lift the hold and expose the course to the automatic student-data reset again.
            course.courseConfiguration = { dataRetentionHold: true };
            vi.spyOn(profileService, 'getProfileInfo').mockReturnValue({ activeProfiles: [], activeModuleFeatures: [] } as unknown as ProfileInfo);
            vi.spyOn(organizationService, 'getOrganizationsByCourse').mockReturnValue(of([]));

            comp.ngOnInit();

            expect(comp.courseForm.get('dataRetentionHold')?.value).toBe(true);
        });

        it('should default the data-retention hold control to unchecked when the course has no configuration', () => {
            course.courseConfiguration = undefined;
            vi.spyOn(profileService, 'getProfileInfo').mockReturnValue({ activeProfiles: [], activeModuleFeatures: [] } as unknown as ProfileInfo);
            vi.spyOn(organizationService, 'getOrganizationsByCourse').mockReturnValue(of([]));

            comp.ngOnInit();

            expect(comp.courseForm.get('dataRetentionHold')?.value).toBe(false);
        });

        it('should get course, profile and fill the form', async () => {
            const profileInfo = { activeProfiles: [], activeModuleFeatures: [MODULE_FEATURE_ATLAS, MODULE_FEATURE_LTI] } as unknown as ProfileInfo;
            const getProfileStub = vi.spyOn(profileService, 'getProfileInfo').mockReturnValue(profileInfo);
            const organization = new Organization();
            organization.id = 12344;
            const getOrganizationsStub = vi.spyOn(organizationService, 'getOrganizationsByCourse').mockReturnValue(of([organization]));

            comp.ngOnInit();
            fixture.detectChanges();
            await Promise.resolve();
            expect(comp.course).toEqual(course);
            expect(comp.courseOrganizations()).toEqual([organization]);
            expect(getOrganizationsStub).toHaveBeenCalled();
            expect(getOrganizationsStub).toHaveBeenCalledWith(course.id);
            expect(getProfileStub).toHaveBeenCalled();
            expect(comp.courseForm.get(['id'])?.value).toBe(course.id);
            expect(comp.courseForm.get(['title'])?.value).toBe(course.title);
            expect(comp.shortName.value).toBe(course.shortName);
            expect(comp.courseForm.get(['startDate'])?.value).toEqual(course.startDate);
            expect(comp.courseForm.get(['endDate'])?.value).toEqual(course.endDate);
            expect(comp.courseForm.get(['semester'])?.value).toBe(course.semester);
            expect(comp.courseForm.get(['defaultProgrammingLanguage'])?.value).toBe(course.defaultProgrammingLanguage);
            expect(comp.courseForm.get(['testCourse'])?.value).toBe(course.testCourse);
            expect(comp.courseForm.get(['onlineCourse'])?.value).toBe(course.onlineCourse);
            expect(comp.complaintsEnabled()).toBe(course.complaintsEnabled);
            expect(comp.requestMoreFeedbackEnabled()).toBe(course.requestMoreFeedbackEnabled);
            expect(comp.courseForm.get(['maxComplaints'])?.value).toBe(course.maxComplaints);
            expect(comp.courseForm.get(['maxTeamComplaints'])?.value).toBe(course.maxTeamComplaints);
            expect(comp.courseForm.get(['maxComplaintTimeDays'])?.value).toBe(course.maxComplaintTimeDays);
            expect(comp.courseForm.get(['maxComplaintTextLimit'])?.value).toBe(course.maxComplaintTextLimit);
            expect(comp.courseForm.get(['maxComplaintResponseTextLimit'])?.value).toBe(course.maxComplaintResponseTextLimit);
            expect(comp.courseForm.get(['maxRequestMoreFeedbackTimeDays'])?.value).toBe(course.maxRequestMoreFeedbackTimeDays);
            expect(comp.messagingEnabled()).toBe(isMessagingEnabled(course));
            expect(comp.communicationEnabled()).toBe(isCommunicationEnabled(course));
            expect(comp.courseForm.get(['enrollmentEnabled'])?.value).toBe(course.enrollmentEnabled);
            expect(comp.courseForm.get(['enrollmentConfirmationMessage'])?.value).toBe(course.enrollmentConfirmationMessage);
            expect(comp.courseForm.get(['color'])?.value).toBe(course.color);
            expect(comp.courseForm.get(['courseIcon'])?.value).toBe(course.courseIcon);
            expect(comp.courseForm.get(['learningPathsEnabled'])?.value).toBe(course.learningPathsEnabled);
            expect(comp.courseForm.get(['presentationAssessmentsEnabled'])?.value).toBe(course.presentationAssessmentsEnabled);
        });
    });

    describe('shortName validation', () => {
        beforeEach(async () => {
            comp.ngOnInit();
            fixture.detectChanges();
            await Promise.resolve();
            // The shortName control is disabled when the course has an id; enable it so validators run for these tests.
            comp.shortName.enable();
        });

        it('should accept a 24-character short name (boundary)', () => {
            comp.shortName.setValue('a'.repeat(24));
            comp.shortName.updateValueAndValidity();
            expect(comp.shortName.errors?.maxlength).toBeUndefined();
        });

        it('should reject a 25-character short name', () => {
            comp.shortName.setValue('a'.repeat(25));
            comp.shortName.updateValueAndValidity();
            expect(comp.shortName.errors?.maxlength).toBeDefined();
        });
    });

    describe('description validation', () => {
        beforeEach(async () => {
            comp.ngOnInit();
            fixture.detectChanges();
            await Promise.resolve();
        });

        it('should accept a 2000-character description (boundary)', () => {
            comp.courseForm.get('description')!.setValue('a'.repeat(2000));
            comp.courseForm.get('description')!.updateValueAndValidity();
            expect(comp.courseForm.get('description')!.errors?.maxlength).toBeUndefined();
        });

        it('should reject a 2001-character description', () => {
            comp.courseForm.get('description')!.setValue('a'.repeat(2001));
            comp.courseForm.get('description')!.updateValueAndValidity();
            expect(comp.courseForm.get('description')!.errors?.maxlength).toBeDefined();
        });

        const counterElement = () => fixture.nativeElement.querySelector('[data-testid="course-description-counter"]') as HTMLElement;
        const descriptionTextarea = () => fixture.nativeElement.querySelector('#field_description') as HTMLTextAreaElement;
        const saveButton = () => fixture.nativeElement.querySelector('#save-entity') as HTMLButtonElement;

        it('should expose the live description length via the descriptionLength signal', () => {
            comp.courseForm.get('description')!.setValue('a'.repeat(1234));
            fixture.detectChanges();
            expect(comp.descriptionLength()).toBe(1234);
        });

        it('should render the character counter with the current length and the limit', () => {
            comp.courseForm.get('description')!.setValue('a'.repeat(1500));
            fixture.detectChanges();
            expect(counterElement().textContent).toContain('1500 / 2000');
        });

        it('should apply the danger token when over the limit and clear it when back within the limit', () => {
            comp.courseForm.get('description')!.setValue('a'.repeat(2001));
            fixture.detectChanges();
            expect(counterElement().classList).toContain('text-state-danger');
            expect(counterElement().classList).not.toContain('text-muted-color');

            comp.courseForm.get('description')!.setValue('a'.repeat(2000));
            fixture.detectChanges();
            expect(counterElement().classList).toContain('text-muted-color');
            expect(counterElement().classList).not.toContain('text-state-danger');
        });

        it('should show 0 / 2000 without the danger token for an empty description', () => {
            comp.courseForm.get('description')!.setValue('');
            fixture.detectChanges();
            expect(comp.descriptionLength()).toBe(0);
            expect(counterElement().textContent).toContain('0 / 2000');
            expect(counterElement().classList).not.toContain('text-state-danger');
        });

        it('should no longer hard-cap the textarea with a maxlength attribute', () => {
            expect(descriptionTextarea().getAttribute('maxlength')).toBeNull();
        });

        it('should update the counter through a real textarea input event (soft cap allows over-limit input)', () => {
            const textarea = descriptionTextarea();
            textarea.value = 'a'.repeat(2001);
            textarea.dispatchEvent(new Event('input'));
            fixture.detectChanges();
            expect(comp.descriptionLength()).toBe(2001);
            expect(counterElement().textContent).toContain('2001 / 2000');
            expect(counterElement().classList).toContain('text-state-danger');
        });

        it('should list the description as an issue and keep the save button aria-disabled (never hard disabled) when over the limit', () => {
            comp.courseForm.get('description')!.setValue('a'.repeat(2001));
            fixture.detectChanges();
            expect(comp.issues().some((issue) => issue.targetId === 'field_description')).toBe(true);
            expect(saveButton().getAttribute('aria-disabled')).toBe('true');
            expect(saveButton().hasAttribute('disabled')).toBe(false);
        });
    });

    describe('save', () => {
        it('should call update service on save for existing entity', async () => {
            // GIVEN
            const entity = new Course();
            entity.courseInformationSharingConfiguration = CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING;
            entity.id = 123;
            // save() maps the data-privacy and auto-orchestration form controls into the course configuration
            // (defaults: grade-relevant, no hold, pipeline disabled)
            entity.courseConfiguration = { gradeRelevant: true, dataRetentionHold: false, autoOrchestratorEnabled: false };
            // The Athena flags are not part of the settings form any more - they are written through
            // CourseAthenaConfigResource - so the saved course does not carry them either.
            delete entity.athenaGradingFeedbackEnabled;
            delete entity.athenaFormativeFeedbackEnabled;
            const updateStub = vi.spyOn(courseManagementService, 'update').mockReturnValue(of(new HttpResponse({ body: entity })));
            comp.course = entity;
            comp.courseForm = new FormGroup({
                id: new FormControl(entity.id),
                onlineCourse: new FormControl(entity.onlineCourse),
                enrollmentEnabled: new FormControl(entity.enrollmentEnabled),
                presentationAssessmentsEnabled: new FormControl(entity.presentationAssessmentsEnabled),
                presentationScore: new FormControl(entity.presentationScore),
                maxComplaints: new FormControl(entity.maxComplaints),
                accuracyOfScores: new FormControl(entity.accuracyOfScores),
                maxTeamComplaints: new FormControl(entity.maxTeamComplaints),
                maxComplaintTimeDays: new FormControl(entity.maxComplaintTimeDays),
                maxComplaintTextLimit: new FormControl(entity.maxComplaintTextLimit),
                maxComplaintResponseTextLimit: new FormControl(entity.maxComplaintResponseTextLimit),
                complaintsEnabled: new FormControl(entity.complaintsEnabled),
                requestMoreFeedbackEnabled: new FormControl(entity.requestMoreFeedbackEnabled),
                maxRequestMoreFeedbackTimeDays: new FormControl(entity.maxRequestMoreFeedbackTimeDays),
                isAtLeastTutor: new FormControl(entity.isAtLeastTutor),
                isAtLeastEditor: new FormControl(entity.isAtLeastEditor),
                isAtLeastInstructor: new FormControl(entity.isAtLeastInstructor),
            });
            // WHEN
            comp.save();
            fixture.detectChanges();
            await Promise.resolve();

            // THEN
            expect(updateStub).toHaveBeenCalledOnce();
            expect(updateStub).toHaveBeenCalledWith(entity.id, entity, undefined);
            expect(comp.isSaving()).toBe(false);
        });

        describe('with a changed end date', () => {
            const oldEndDate = dayjs('2030-01-01T10:00:00Z');
            const newEndDate = dayjs('2030-03-01T10:00:00Z');

            const saveWithEndDate = () => {
                const entity = new Course();
                entity.id = 123;
                entity.endDate = oldEndDate;
                entity.courseConfiguration = { gradeRelevant: true, dataRetentionHold: false, autoOrchestratorEnabled: false };
                // ngOnInit reads the loaded course from the route data and remembers its end date
                (comp as unknown as { originalEndDate?: dayjs.Dayjs }).originalEndDate = oldEndDate;
                comp.course = entity;
                comp.courseForm = new FormGroup({ id: new FormControl(entity.id), endDate: new FormControl(newEndDate) });
                comp.save();
            };

            it('should save the course once archived repositories are restored', () => {
                const prepareStub = vi.spyOn(TestBed.inject(RepositoryReopenService), 'prepareCourseEnd').mockReturnValue(of(true));
                const updateStub = vi.spyOn(courseManagementService, 'update').mockReturnValue(of(new HttpResponse({ body: new Course() })));

                saveWithEndDate();

                expect(prepareStub).toHaveBeenCalledWith(123, newEndDate, expect.anything());
                expect(updateStub).toHaveBeenCalledOnce();
            });

            it('should not save the course when the instructor declined to restore archived repositories', () => {
                vi.spyOn(TestBed.inject(RepositoryReopenService), 'prepareCourseEnd').mockReturnValue(of(false));
                const updateStub = vi.spyOn(courseManagementService, 'update');

                saveWithEndDate();

                expect(updateStub).not.toHaveBeenCalled();
                expect(comp.isSaving()).toBe(false);
            });
        });

        it('should call create service on save for new entity', async () => {
            // GIVEN
            const entity = new Course();
            entity.courseInformationSharingConfiguration = CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING;
            // save() maps the data-privacy and auto-orchestration form controls into the course configuration
            // (defaults: grade-relevant, no hold, pipeline disabled)
            entity.courseConfiguration = { gradeRelevant: true, dataRetentionHold: false, autoOrchestratorEnabled: false };
            // The Athena flags are not part of the settings form any more - they are written through
            // CourseAthenaConfigResource - so the saved course does not carry them either.
            delete entity.athenaGradingFeedbackEnabled;
            delete entity.athenaFormativeFeedbackEnabled;
            const createStub = vi.spyOn(courseAdminService, 'create').mockReturnValue(of(new HttpResponse({ body: { id: 42 } })));
            const navigateStub = vi.spyOn(TestBed.inject(Router), 'navigate');
            comp.course = entity;
            comp.courseForm = new FormGroup({
                onlineCourse: new FormControl(entity.onlineCourse),
                enrollmentEnabled: new FormControl(entity.enrollmentEnabled),
                presentationAssessmentsEnabled: new FormControl(entity.presentationAssessmentsEnabled),
                presentationScore: new FormControl(entity.presentationScore),
                maxComplaints: new FormControl(entity.maxComplaints),
                accuracyOfScores: new FormControl(entity.accuracyOfScores),
                maxTeamComplaints: new FormControl(entity.maxTeamComplaints),
                maxComplaintTimeDays: new FormControl(entity.maxComplaintTimeDays),
                maxComplaintTextLimit: new FormControl(entity.maxComplaintTextLimit),
                maxComplaintResponseTextLimit: new FormControl(entity.maxComplaintResponseTextLimit),
                complaintsEnabled: new FormControl(entity.complaintsEnabled),
                requestMoreFeedbackEnabled: new FormControl(entity.requestMoreFeedbackEnabled),
                maxRequestMoreFeedbackTimeDays: new FormControl(entity.maxRequestMoreFeedbackTimeDays),
                isAtLeastTutor: new FormControl(entity.isAtLeastTutor),
                isAtLeastEditor: new FormControl(entity.isAtLeastEditor),
                isAtLeastInstructor: new FormControl(entity.isAtLeastInstructor),
            }); // mocking reactive form
            // WHEN
            comp.save();
            fixture.detectChanges();
            await Promise.resolve();

            // THEN
            expect(createStub).toHaveBeenCalledOnce();
            expect(createStub).toHaveBeenCalledWith(entity, undefined);
            expect(navigateStub).toHaveBeenCalledExactlyOnceWith(['course-management', '42']);
            expect(comp.isSaving()).toBe(false);
        });

        it('should map the grade-relevance form control into the course configuration on save', async () => {
            // GIVEN
            const entity = new Course();
            entity.id = 123;
            comp.course = entity;
            const updateStub = vi.spyOn(courseManagementService, 'update').mockReturnValue(of(new HttpResponse({ body: entity })));
            comp.courseForm = new FormGroup({
                id: new FormControl(entity.id),
                // instructor opted out of grade relevance
                gradeRelevant: new FormControl(false),
            });

            // WHEN
            comp.save();
            fixture.detectChanges();
            await Promise.resolve();

            // THEN
            expect(updateStub).toHaveBeenCalledOnce();
            const savedCourse = updateStub.mock.calls[0][1];
            expect(savedCourse.courseConfiguration?.gradeRelevant).toBe(false);
        });

        it('should broadcast course modification on delete', async () => {
            // GIVEN
            const broadcastSpy = vi.spyOn(eventManager, 'broadcast');

            const previousCourse = new Course();
            previousCourse.id = 123;
            previousCourse.title = 'previous title';
            comp.course = previousCourse;

            const updatedCourse = deepClone(previousCourse);
            updatedCourse.title = 'updated title';
            comp.courseForm = new FormGroup({
                title: new FormControl(updatedCourse.title),
            });
            const updateStub = vi.spyOn(courseManagementService, 'update').mockReturnValue(of(new HttpResponse({ body: updatedCourse })));

            // WHEN
            comp.save();
            fixture.detectChanges();
            await Promise.resolve();

            // THEN
            expect(updateStub).toHaveBeenCalledOnce();
            expect(broadcastSpy).toHaveBeenCalledWith({
                name: 'courseModification',
                content: 'Changed a course',
            });
        });
    });

    describe('save organization sync', () => {
        const orgWithId = (id: number): Organization => {
            const organization = new Organization();
            organization.id = id;
            return organization;
        };

        it('should persist added and removed organizations via the dedicated admin endpoints on save', async () => {
            // GIVEN: admin loads a course initially assigned to organizations 1 and 2
            vi.spyOn(accountService, 'isAdmin').mockReturnValue(true);
            vi.spyOn(organizationService, 'getOrganizationsByCourse').mockReturnValue(of([orgWithId(1), orgWithId(2)]));
            comp.ngOnInit();
            fixture.detectChanges();
            await Promise.resolve();

            // change selection: keep 1, remove 2, add 3
            comp.courseOrganizations.set([orgWithId(1), orgWithId(3)]);

            const savedCourse = new Course();
            savedCourse.id = course.id;
            vi.spyOn(courseManagementService, 'update').mockReturnValue(of(new HttpResponse({ body: savedCourse })));
            const addStub = vi.spyOn(organizationService, 'addCourseToOrganization').mockReturnValue(of(new HttpResponse<void>({ status: 200 })));
            const removeStub = vi.spyOn(organizationService, 'removeCourseFromOrganization').mockReturnValue(of(new HttpResponse<void>({ status: 200 })));

            // WHEN
            comp.save();
            fixture.detectChanges();
            await Promise.resolve();

            // THEN
            expect(addStub).toHaveBeenCalledExactlyOnceWith(3, course.id);
            expect(removeStub).toHaveBeenCalledExactlyOnceWith(2, course.id);
            expect(comp.isSaving()).toBe(false);
        });

        it('should not call any organization endpoint when the selection is unchanged', async () => {
            // GIVEN
            vi.spyOn(accountService, 'isAdmin').mockReturnValue(true);
            vi.spyOn(organizationService, 'getOrganizationsByCourse').mockReturnValue(of([orgWithId(1)]));
            comp.ngOnInit();
            fixture.detectChanges();
            await Promise.resolve();

            const savedCourse = new Course();
            savedCourse.id = course.id;
            vi.spyOn(courseManagementService, 'update').mockReturnValue(of(new HttpResponse({ body: savedCourse })));
            const addStub = vi.spyOn(organizationService, 'addCourseToOrganization');
            const removeStub = vi.spyOn(organizationService, 'removeCourseFromOrganization');

            // WHEN
            comp.save();
            fixture.detectChanges();
            await Promise.resolve();

            // THEN
            expect(addStub).not.toHaveBeenCalled();
            expect(removeStub).not.toHaveBeenCalled();
            expect(comp.isSaving()).toBe(false);
        });

        it('should only re-issue the failed organization change after a partial failure on retry', async () => {
            // GIVEN: admin loads a course initially assigned to organizations 1 and 2
            vi.spyOn(accountService, 'isAdmin').mockReturnValue(true);
            vi.spyOn(organizationService, 'getOrganizationsByCourse').mockReturnValue(of([orgWithId(1), orgWithId(2)]));
            comp.ngOnInit();
            fixture.detectChanges();
            await Promise.resolve();

            // change selection: keep 1, remove 2, add 3
            comp.courseOrganizations.set([orgWithId(1), orgWithId(3)]);

            const savedCourse = new Course();
            savedCourse.id = course.id;
            vi.spyOn(courseManagementService, 'update').mockReturnValue(of(new HttpResponse({ body: savedCourse })));
            const addStub = vi.spyOn(organizationService, 'addCourseToOrganization').mockReturnValue(of(new HttpResponse<void>({ status: 200 })));
            // the removal fails on the first attempt and succeeds on the retry
            const removeStub = vi
                .spyOn(organizationService, 'removeCourseFromOrganization')
                .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 500 })))
                .mockReturnValue(of(new HttpResponse<void>({ status: 200 })));

            // WHEN: first save - the add succeeds, the remove fails
            comp.save();
            fixture.detectChanges();
            await Promise.resolve();

            // THEN: both were attempted once and saving is reset
            expect(addStub).toHaveBeenCalledExactlyOnceWith(3, course.id);
            expect(removeStub).toHaveBeenCalledExactlyOnceWith(2, course.id);
            expect(comp.isSaving()).toBe(false);

            // WHEN: the admin saves again
            comp.save();
            fixture.detectChanges();
            await Promise.resolve();

            // THEN: the already-succeeded add is not re-issued, only the failed removal is retried
            expect(addStub).toHaveBeenCalledOnce();
            expect(removeStub).toHaveBeenCalledTimes(2);
            expect(comp.isSaving()).toBe(false);
        });
    });

    describe('onSelectedColor', () => {
        it('should update form', () => {
            const selectedColor = 'testSelectedColor';
            comp.ngOnInit();
            comp.onSelectedColor(selectedColor);
            expect(comp.courseForm.get(['color'])?.value).toBe(selectedColor);
        });
    });

    describe('setCourseImage', () => {
        it('should change course image', () => {
            const file = new File([''], 'testFilename');
            const fileList = {
                0: file,
                length: 1,
                item: () => file,
            } as unknown as FileList;
            const event = { currentTarget: { files: fileList } } as unknown as Event;
            comp.setCourseImage(event);
            expect(comp.courseImageUploadFile).toEqual(file);
        });

        it('should trigger openCropper when a file is selected', async () => {
            const openCropperSpy = vi.spyOn(comp, 'openCropper');
            const file = new File([''], 'test-file.jpg', { type: 'image/jpeg' });
            const mockEvent = {
                target: {
                    files: [file],
                    value: '',
                },
                currentTarget: {
                    files: [file],
                },
            } as any;
            if (comp.setCourseImage) {
                comp.setCourseImage(mockEvent);
            }
            fixture.detectChanges();
            await Promise.resolve();
            expect(openCropperSpy).toHaveBeenCalled();
        });
    });

    describe('changeOnlineCourse', () => {
        it('should disable enrollment enabled if course becomes online', () => {
            comp.course = new Course();
            comp.course.onlineCourse = false;
            comp.course.enrollmentEnabled = true;
            comp.courseForm = new FormGroup({
                onlineCourse: new FormControl(false),
                enrollmentEnabled: new FormControl(true),
                enrollmentStartDate: new FormControl(),
                enrollmentEndDate: new FormControl(),
            });
            expect(comp.courseForm.controls['enrollmentEnabled'].value).toBe(true);
            expect(comp.courseForm.controls['onlineCourse'].value).toBe(false);
            comp.changeOnlineCourse();
            expect(comp.courseForm.controls['enrollmentEnabled'].value).toBe(false);
            expect(comp.courseForm.controls['onlineCourse'].value).toBe(true);
            expect(comp.course.onlineCourse).toBe(true);
        });
    });

    describe('changeEnrollmentEnabled', () => {
        it('should disable online course if enrollment becomes enabled', () => {
            comp.course = new Course();
            comp.course.enrollmentEnabled = false;
            comp.courseForm = new FormGroup({
                enrollmentEnabled: new FormControl(false),
                onlineCourse: new FormControl(true),
                enrollmentStartDate: new FormControl(),
                enrollmentEndDate: new FormControl(),
            });
            expect(comp.courseForm.controls['enrollmentEnabled'].value).toBe(false);
            expect(comp.courseForm.controls['onlineCourse'].value).toBe(true);
            comp.changeEnrollmentEnabled();
            expect(comp.courseForm.controls['onlineCourse'].value).toBe(false);
            expect(comp.courseForm.controls['enrollmentEnabled'].value).toBe(true);
            expect(comp.course.enrollmentEnabled).toBe(true);
        });

        it('should call unenrollmentEnabled', () => {
            const enabelunrollSpy = vi.spyOn(comp, 'changeUnenrollmentEnabled').mockReturnValue();
            comp.course = new Course();
            comp.course.enrollmentEnabled = true;
            comp.course.unenrollmentEnabled = true;
            comp.courseForm = new FormGroup({
                enrollmentEnabled: new FormControl(false),
                onlineCourse: new FormControl(true),
                enrollmentStartDate: new FormControl(),
                enrollmentEndDate: new FormControl(),
            });
            comp.changeEnrollmentEnabled();
            expect(enabelunrollSpy).toHaveBeenCalledOnce();
        });

        it('should set enrollment start and end date to undefined when enrollment is disabled', () => {
            comp.course = new Course();
            comp.course.enrollmentEnabled = true;
            comp.course.enrollmentStartDate = dayjs();
            comp.course.enrollmentEndDate = dayjs().add(1, 'day');
            comp.courseForm = new FormGroup({
                enrollmentEnabled: new FormControl(true),
                enrollmentStartDate: new FormControl(comp.course.enrollmentStartDate),
                enrollmentEndDate: new FormControl(comp.course.enrollmentEndDate),
            });
            comp.changeEnrollmentEnabled();
            expect(comp.courseForm.controls['enrollmentStartDate'].value).toBeUndefined();
            expect(comp.courseForm.controls['enrollmentEndDate'].value).toBeUndefined();
            expect(comp.course.enrollmentStartDate).toBeUndefined();
            expect(comp.course.enrollmentEndDate).toBeUndefined();
            expect(comp.courseForm.controls['enrollmentEnabled'].value).toBe(false);
        });

        it('should set undefined enrollment start and end date to course start and end date when enrollment is enabled', () => {
            comp.course = new Course();
            comp.course.startDate = dayjs();
            comp.course.endDate = dayjs().add(1, 'day');
            comp.course.enrollmentStartDate = undefined;
            comp.course.enrollmentEndDate = undefined;
            comp.course.enrollmentEnabled = false;
            const expectedEnrollmentEndDate = comp.course.endDate.subtract(1, 'minute');
            comp.courseForm = new FormGroup({
                onlineCourse: new FormControl(false),
                enrollmentEnabled: new FormControl(false),
                enrollmentStartDate: new FormControl(),
                enrollmentEndDate: new FormControl(),
            });
            comp.changeEnrollmentEnabled();
            expect(comp.course.enrollmentStartDate).toBe(comp.course.startDate);
            expect(comp.course.enrollmentEndDate).toStrictEqual(expectedEnrollmentEndDate);
            expect(comp.courseForm.controls['enrollmentStartDate'].value).toBe(comp.course.startDate);
            expect(comp.courseForm.controls['enrollmentEndDate'].value).toStrictEqual(expectedEnrollmentEndDate);
            expect(comp.courseForm.controls['enrollmentEnabled'].value).toBe(true);
        });
    });

    describe('updateCourseInformationSharingMessagingCodeOfConduct', () => {
        it('should update course information sharing code of conduct', () => {
            comp.course = new Course();
            comp.courseForm = new FormGroup({
                courseInformationSharingMessagingCodeOfConduct: new FormControl(),
            });
            comp.updateCourseInformationSharingMessagingCodeOfConduct('# Code of Conduct');
            expect(comp.courseForm.controls['courseInformationSharingMessagingCodeOfConduct'].value).toBe('# Code of Conduct');
        });

        it('should update course information sharing code of conduct when communication is enabled and messaging disabled', () => {
            comp.communicationEnabled.set(true);
            comp.messagingEnabled.set(false);
            comp.course = new Course();
            comp.courseForm = new FormGroup({
                courseInformationSharingMessagingCodeOfConduct: new FormControl(),
            });
            comp.updateCourseInformationSharingMessagingCodeOfConduct('# Code of Conduct');
            expect(comp.courseForm.controls['courseInformationSharingMessagingCodeOfConduct'].value).toBe('# Code of Conduct');
            // Verify the form control is editable
            expect(comp.courseForm.controls['courseInformationSharingMessagingCodeOfConduct'].enabled).toBe(true);
        });
    });

    describe('code of conduct length cap', () => {
        beforeEach(() => {
            vi.spyOn(profileService, 'getProfileInfo').mockReturnValue({ activeProfiles: [], activeModuleFeatures: [] } as unknown as ProfileInfo);
            vi.spyOn(organizationService, 'getOrganizationsByCourse').mockReturnValue(of([]));
        });

        it('reflects the live source length through the computed signal', () => {
            comp.ngOnInit();
            fixture.detectChanges();

            comp.updateCourseInformationSharingMessagingCodeOfConduct('abc');
            expect(comp.codeOfConductLength()).toBe(3);

            comp.updateCourseInformationSharingMessagingCodeOfConduct('');
            expect(comp.codeOfConductLength()).toBe(0);
        });

        it('keeps the control valid at the exact limit and marks it invalid one over', () => {
            comp.ngOnInit();
            fixture.detectChanges();
            const control = comp.courseForm.get('courseInformationSharingMessagingCodeOfConduct')!;

            comp.updateCourseInformationSharingMessagingCodeOfConduct('x'.repeat(comp.CODE_OF_CONDUCT_LIMIT));
            expect(control.hasError('maxlength')).toBe(false);
            expect(control.valid).toBe(true);

            comp.updateCourseInformationSharingMessagingCodeOfConduct('x'.repeat(comp.CODE_OF_CONDUCT_LIMIT + 1));
            expect(control.hasError('maxlength')).toBe(true);
            expect(control.valid).toBe(false);
        });

        it('reveals the inline error and invalid state on a user edit over the limit, before any save attempt', () => {
            comp.ngOnInit();
            fixture.detectChanges();
            const control = comp.courseForm.get('courseInformationSharingMessagingCodeOfConduct')!;

            // Baseline: an untouched, pristine control shows no error and is not flagged invalid.
            expect(control.dirty).toBe(false);
            expect(comp.showError('courseInformationSharingMessagingCodeOfConduct')).toBe(false);

            comp.updateCourseInformationSharingMessagingCodeOfConduct('x'.repeat(comp.CODE_OF_CONDUCT_LIMIT + 1));

            // A genuine user edit marks the control dirty, so the error and aria-invalid surface without pressing save.
            expect(control.dirty).toBe(true);
            expect(comp.submitAttempted()).toBe(false);
            expect(comp.showError('courseInformationSharingMessagingCodeOfConduct')).toBe(true);
        });

        it('does not flag an error on load before the user edits the code of conduct', () => {
            comp.ngOnInit();
            fixture.detectChanges();
            const control = comp.courseForm.get('courseInformationSharingMessagingCodeOfConduct')!;

            // The programmatic [(markdown)] load does not call the user-edit handler, so the control stays pristine
            // and no error is shown until the user actually edits.
            expect(control.dirty).toBe(false);
            expect(control.touched).toBe(false);
            expect(comp.showError('courseInformationSharingMessagingCodeOfConduct')).toBe(false);
        });

        it('surfaces the code-of-conduct issue in the footer list once the limit is exceeded', () => {
            comp.ngOnInit();
            fixture.detectChanges();

            comp.updateCourseInformationSharingMessagingCodeOfConduct('x'.repeat(comp.CODE_OF_CONDUCT_LIMIT + 1));
            fixture.detectChanges();

            const issueTargets = comp.issues().map((issue) => issue.targetId);
            expect(issueTargets).toContain('field_codeOfConduct');
        });

        it('blocks save through the submit guard when the code of conduct is over the limit', () => {
            comp.ngOnInit();
            fixture.detectChanges();
            comp.updateCourseInformationSharingMessagingCodeOfConduct('x'.repeat(comp.CODE_OF_CONDUCT_LIMIT + 1));
            fixture.detectChanges();

            const saveSpy = vi.spyOn(comp, 'save').mockImplementation(() => undefined);
            // jsdom does not implement scrollIntoView; onSubmit calls focusIssue which scrolls to the first issue.
            Element.prototype.scrollIntoView = vi.fn();

            comp.onSubmit();

            expect(saveSpy).not.toHaveBeenCalled();
        });

        it('flushes the debounced code-of-conduct editor before the submit guard reads the form state', () => {
            comp.ngOnInit();
            fixture.detectChanges();
            Element.prototype.scrollIntoView = vi.fn();
            const flushSpy = vi.fn();
            // Pretend the inline Monaco editor is wired up (it is mocked away in the test module).
            (comp as unknown as { codeOfConductEditor: () => { flushPendingTextChange: () => void } }).codeOfConductEditor = () => ({
                flushPendingTextChange: flushSpy,
            });

            comp.onSubmit();

            expect(flushSpy).toHaveBeenCalledOnce();
        });
    });

    describe('changeComplaintsEnabled', () => {
        it('should initialize values if enabled and reset if disabled', () => {
            comp.courseForm = new FormGroup({
                maxComplaints: new FormControl(2),
                maxTeamComplaints: new FormControl(2),
                maxComplaintTimeDays: new FormControl(2),
                maxComplaintTextLimit: new FormControl(2),
                maxComplaintResponseTextLimit: new FormControl(2),
            });
            comp.complaintsEnabled.set(false);
            comp.changeComplaintsEnabled();
            expect(comp.courseForm.controls['maxComplaints'].value).toBe(3);
            expect(comp.courseForm.controls['maxTeamComplaints'].value).toBe(3);
            expect(comp.courseForm.controls['maxComplaintTimeDays'].value).toBe(7);
            expect(comp.courseForm.controls['maxComplaintTextLimit'].value).toBe(2000);
            expect(comp.courseForm.controls['maxComplaintResponseTextLimit'].value).toBe(2000);
            expect(comp.complaintsEnabled()).toBe(true);
            comp.changeComplaintsEnabled();
            expect(comp.courseForm.controls['maxComplaints'].value).toBe(0);
            expect(comp.courseForm.controls['maxTeamComplaints'].value).toBe(0);
            expect(comp.courseForm.controls['maxComplaintTimeDays'].value).toBe(0);
            expect(comp.courseForm.controls['maxComplaintTextLimit'].value).toBe(2000);
            expect(comp.courseForm.controls['maxComplaintResponseTextLimit'].value).toBe(2000);
            expect(comp.complaintsEnabled()).toBe(false);
        });
    });

    describe('changeRequestMoreFeedbackEnabled', () => {
        it('should initialize value if enabled and reset if disabled', () => {
            comp.courseForm = new FormGroup({
                maxRequestMoreFeedbackTimeDays: new FormControl(2),
            });
            comp.requestMoreFeedbackEnabled.set(false);
            comp.changeRequestMoreFeedbackEnabled();
            expect(comp.courseForm.controls['maxRequestMoreFeedbackTimeDays'].value).toBe(7);
            expect(comp.requestMoreFeedbackEnabled()).toBe(true);
            comp.changeRequestMoreFeedbackEnabled();
            expect(comp.courseForm.controls['maxRequestMoreFeedbackTimeDays'].value).toBe(0);
            expect(comp.requestMoreFeedbackEnabled()).toBe(false);
        });
    });

    describe('changeUnenrollmentEnabled', () => {
        it('should toggle unenrollment enabled', () => {
            comp.course = new Course();
            comp.course.endDate = dayjs();
            comp.courseForm = new FormGroup({
                unenrollmentEnabled: new FormControl(false),
                unenrollmentEndDate: new FormControl(undefined),
            });
            comp.changeUnenrollmentEnabled();
            expect(comp.courseForm.controls['unenrollmentEnabled'].value).toBeTruthy();
            expect(comp.course.unenrollmentEndDate).toBe(comp.course.endDate);
        });
        it('should toggle unenrollment disabled', () => {
            comp.course = new Course();
            comp.course.endDate = dayjs();
            comp.course.unenrollmentEnabled = true;
            comp.course.unenrollmentEndDate = comp.course.endDate;
            comp.courseForm = new FormGroup({
                unenrollmentEnabled: new FormControl(true),
                unenrollmentEndDate: new FormControl(comp.course.endDate),
            });
            comp.changeUnenrollmentEnabled();
            expect(comp.courseForm.controls['unenrollmentEnabled'].value).toBeFalsy();
            expect(comp.course.unenrollmentEndDate).toBeUndefined();
        });
    });

    describe('changeTestCourseEnabled', () => {
        it('should toggle test course', () => {
            comp.course = new Course();
            comp.course.testCourse = true;
            expect(comp.course.testCourse).toBe(true);
            comp.changeTestCourseEnabled();
            expect(comp.course.testCourse).toBe(false);
            comp.changeTestCourseEnabled();
            expect(comp.course.testCourse).toBe(true);
        });
    });

    describe('isValidDate', () => {
        it('should handle valid dates', () => {
            comp.course = new Course();
            comp.course.startDate = dayjs().subtract(1, 'day');
            comp.course.endDate = dayjs().add(1, 'day');
            expect(comp.isValidDate).toBe(true);
        });

        it('should handle invalid dates', () => {
            comp.course = new Course();
            comp.course.startDate = dayjs().add(1, 'day');
            comp.course.endDate = dayjs().subtract(1, 'day');
            expect(comp.isValidDate).toBe(false);
        });
    });

    describe('isDateOrderInvalid', () => {
        it('should be false when both dates are empty, even though isValidDate is false', () => {
            comp.course = new Course();
            comp.course.startDate = undefined;
            comp.course.endDate = undefined;

            expect(comp.isDateOrderInvalid).toBe(false);
            expect(comp.isValidDate).toBe(false);
        });

        it('should be true when the start date is after the end date', () => {
            comp.course = new Course();
            comp.course.startDate = dayjs().add(1, 'day');
            comp.course.endDate = dayjs().subtract(1, 'day');

            expect(comp.isDateOrderInvalid).toBe(true);
        });
    });

    describe('isValidEnrollmentPeriod', () => {
        it('should handle valid dates', () => {
            comp.course = new Course();
            comp.course.startDate = dayjs().subtract(1, 'day');
            comp.course.endDate = dayjs().add(1, 'day');
            comp.course.enrollmentStartDate = dayjs().subtract(2, 'day');
            comp.course.enrollmentEndDate = dayjs();
            expect(comp.isValidEnrollmentPeriod).toBe(true);
        });

        it('should not be valid if course start and end date are not set', () => {
            comp.course = new Course();
            comp.course.enrollmentStartDate = dayjs().subtract(2, 'day');
            comp.course.enrollmentEndDate = dayjs();
            expect(comp.isValidEnrollmentPeriod).toBe(false);
        });

        it('should not be valid if course start date is not set', () => {
            comp.course = new Course();
            comp.course.endDate = dayjs().add(1, 'day');
            comp.course.enrollmentStartDate = dayjs().subtract(2, 'day');
            comp.course.enrollmentEndDate = dayjs();
            expect(comp.isValidEnrollmentPeriod).toBe(false);
        });

        it('should not be valid if course end date is not set', () => {
            comp.course = new Course();
            comp.course.startDate = dayjs().subtract(1, 'day');
            comp.course.enrollmentStartDate = dayjs().subtract(2, 'day');
            comp.course.enrollmentEndDate = dayjs();
            expect(comp.isValidEnrollmentPeriod).toBe(false);
        });

        it('should not be valid if course start and end date are not valid', () => {
            comp.course = new Course();
            comp.course.startDate = dayjs().add(1, 'day');
            comp.course.endDate = dayjs().subtract(1, 'day');
            comp.course.enrollmentStartDate = dayjs().subtract(2, 'day');
            comp.course.enrollmentEndDate = dayjs();
            expect(comp.isValidEnrollmentPeriod).toBe(false);
        });

        it('should handle invalid enrollment end date before enrollment start date', () => {
            comp.course = new Course();
            comp.course.startDate = dayjs().subtract(1, 'day');
            comp.course.endDate = dayjs().add(1, 'day');
            comp.course.enrollmentStartDate = dayjs().subtract(2, 'day');
            comp.course.enrollmentEndDate = dayjs().subtract(3, 'day');
            expect(comp.isValidEnrollmentPeriod).toBe(false);
        });

        it('should handle valid enrollment start date after course start date', () => {
            comp.course = new Course();
            comp.course.startDate = dayjs().subtract(2, 'day');
            comp.course.endDate = dayjs().add(1, 'day');
            comp.course.enrollmentStartDate = dayjs().subtract(1, 'day');
            comp.course.enrollmentEndDate = dayjs();
            expect(comp.isValidEnrollmentPeriod).toBe(true);
        });

        it('should handle invalid enrollment end date after course end date', () => {
            comp.course = new Course();
            comp.course.startDate = dayjs().subtract(1, 'day');
            comp.course.endDate = dayjs().add(1, 'day');
            comp.course.enrollmentStartDate = dayjs().subtract(2, 'day');
            comp.course.enrollmentEndDate = dayjs().add(2, 'day');
            expect(comp.isValidEnrollmentPeriod).toBe(false);
        });
    });

    describe('isValidUnenrollmentEndDate', () => {
        it('should handle valid dates', () => {
            comp.course = new Course();
            comp.course.startDate = dayjs().subtract(1, 'day');
            comp.course.endDate = dayjs().add(2, 'day');
            comp.course.enrollmentStartDate = dayjs().subtract(2, 'day');
            comp.course.enrollmentEndDate = dayjs();
            comp.course.unenrollmentEndDate = dayjs().add(1, 'day');
            expect(comp.isValidUnenrollmentEndDate).toBe(true);
        });

        it('should not be valid if enrollment start and end date are not set', () => {
            comp.course = new Course();
            comp.course = new Course();
            comp.course.startDate = dayjs().subtract(1, 'day');
            comp.course.endDate = dayjs().add(2, 'day');
            comp.course.unenrollmentEndDate = dayjs().add(1, 'day');
            expect(comp.isValidUnenrollmentEndDate).toBe(false);
        });

        it('should not be valid if enrollment start date is not set', () => {
            comp.course = new Course();
            comp.course.startDate = dayjs().subtract(1, 'day');
            comp.course.endDate = dayjs().add(2, 'day');
            comp.course.enrollmentEndDate = dayjs();
            comp.course.unenrollmentEndDate = dayjs().add(1, 'day');
            expect(comp.isValidUnenrollmentEndDate).toBe(false);
        });

        it('should not be valid if enrollment end date is not set', () => {
            comp.course = new Course();
            comp.course.startDate = dayjs().subtract(1, 'day');
            comp.course.endDate = dayjs().add(2, 'day');
            comp.course.enrollmentStartDate = dayjs().subtract(2, 'day');
            comp.course.unenrollmentEndDate = dayjs().add(1, 'day');
            expect(comp.isValidUnenrollmentEndDate).toBe(false);
        });

        it('should not be valid if enrollemnt start and end date are not valid', () => {
            comp.course = new Course();
            comp.course.startDate = dayjs().subtract(1, 'day');
            comp.course.endDate = dayjs().add(2, 'day');
            comp.course.enrollmentStartDate = dayjs();
            comp.course.enrollmentEndDate = dayjs().subtract(2, 'day');
            comp.course.unenrollmentEndDate = dayjs().add(1, 'day');
            expect(comp.isValidUnenrollmentEndDate).toBe(false);
        });

        it('should handle invalid unenrollment end date before enrollment end date', () => {
            comp.course = new Course();
            comp.course.startDate = dayjs().subtract(1, 'day');
            comp.course.endDate = dayjs().add(2, 'day');
            comp.course.enrollmentStartDate = dayjs().subtract(2, 'day');
            comp.course.enrollmentEndDate = dayjs().add(1, 'day');
            comp.course.unenrollmentEndDate = dayjs();
            expect(comp.isValidUnenrollmentEndDate).toBe(false);
        });

        it('should handle invalid unenrollment end date after course end date', () => {
            comp.course = new Course();
            comp.course.startDate = dayjs().subtract(1, 'day');
            comp.course.endDate = dayjs().add(1, 'day');
            comp.course.enrollmentStartDate = dayjs().subtract(2, 'day');
            comp.course.enrollmentEndDate = dayjs();
            comp.course.unenrollmentEndDate = dayjs().add(2, 'day');
            expect(comp.isValidUnenrollmentEndDate).toBe(false);
        });
    });

    describe('form date control syncing', () => {
        beforeEach(() => {
            comp.ngOnInit();
        });

        it('should sync all date form control changes back to course model', () => {
            const newStartDate = dayjs().subtract(10, 'day');
            const newEndDate = dayjs().add(10, 'day');
            const newEnrollmentStart = dayjs().subtract(5, 'day');
            const newEnrollmentEnd = dayjs().add(3, 'day');
            const newUnenrollmentEnd = dayjs().add(5, 'day');

            // Verify initial state: course model does not yet have these values
            expect(comp.course.startDate).not.toBe(newStartDate);
            expect(comp.course.endDate).not.toBe(newEndDate);
            expect(comp.course.enrollmentStartDate).not.toBe(newEnrollmentStart);
            expect(comp.course.enrollmentEndDate).not.toBe(newEnrollmentEnd);
            expect(comp.course.unenrollmentEndDate).not.toBe(newUnenrollmentEnd);

            // Set each date via form control and verify it syncs to course model
            comp.courseForm.controls['startDate'].setValue(newStartDate);
            expect(comp.course.startDate).toBe(newStartDate);

            comp.courseForm.controls['endDate'].setValue(newEndDate);
            expect(comp.course.endDate).toBe(newEndDate);

            comp.courseForm.controls['enrollmentStartDate'].setValue(newEnrollmentStart);
            expect(comp.course.enrollmentStartDate).toBe(newEnrollmentStart);

            comp.courseForm.controls['enrollmentEndDate'].setValue(newEnrollmentEnd);
            expect(comp.course.enrollmentEndDate).toBe(newEnrollmentEnd);

            comp.courseForm.controls['unenrollmentEndDate'].setValue(newUnenrollmentEnd);
            expect(comp.course.unenrollmentEndDate).toBe(newUnenrollmentEnd);

            // Verify all values are still correct after all updates
            expect(comp.course.startDate).toBe(newStartDate);
            expect(comp.course.endDate).toBe(newEndDate);
            expect(comp.course.enrollmentStartDate).toBe(newEnrollmentStart);
            expect(comp.course.enrollmentEndDate).toBe(newEnrollmentEnd);
            expect(comp.course.unenrollmentEndDate).toBe(newUnenrollmentEnd);
        });

        it('should sync undefined/null values back to course model when dates are cleared', () => {
            // Set initial dates on course model
            comp.course.startDate = dayjs().subtract(5, 'day');
            comp.course.endDate = dayjs().add(5, 'day');
            comp.course.enrollmentStartDate = dayjs().subtract(3, 'day');
            comp.course.enrollmentEndDate = dayjs().add(3, 'day');
            comp.course.unenrollmentEndDate = dayjs().add(4, 'day');

            // Clear each date via form control and verify it syncs undefined to course model
            comp.courseForm.controls['startDate'].setValue(undefined);
            expect(comp.course.startDate).toBeUndefined();

            comp.courseForm.controls['endDate'].setValue(undefined);
            expect(comp.course.endDate).toBeUndefined();

            comp.courseForm.controls['enrollmentStartDate'].setValue(null);
            expect(comp.course.enrollmentStartDate).toBeNull();

            comp.courseForm.controls['enrollmentEndDate'].setValue(undefined);
            expect(comp.course.enrollmentEndDate).toBeUndefined();

            comp.courseForm.controls['unenrollmentEndDate'].setValue(null);
            expect(comp.course.unenrollmentEndDate).toBeNull();
        });

        it('should keep form control and course model values consistent after multiple updates', () => {
            const date1 = dayjs().add(5, 'day');
            const date2 = dayjs().add(10, 'day');
            const date3 = dayjs().add(15, 'day');

            comp.courseForm.controls['endDate'].setValue(date1);
            expect(comp.course.endDate).toBe(date1);
            expect(comp.courseForm.controls['endDate'].value).toBe(date1);

            comp.courseForm.controls['endDate'].setValue(date2);
            expect(comp.course.endDate).toBe(date2);
            expect(comp.courseForm.controls['endDate'].value).toBe(date2);

            comp.courseForm.controls['endDate'].setValue(date3);
            expect(comp.course.endDate).toBe(date3);
            expect(comp.courseForm.controls['endDate'].value).toBe(date3);
        });

        it('should update isValidDate when startDate or endDate changes via form control', () => {
            // Set valid start/end dates directly on the model first
            comp.course.startDate = dayjs().subtract(5, 'day');
            comp.course.endDate = dayjs().add(5, 'day');
            expect(comp.isValidDate).toBe(true);

            // Move startDate after endDate via form control -> should become invalid
            const invalidStartDate = dayjs().add(10, 'day');
            comp.courseForm.controls['startDate'].setValue(invalidStartDate);
            expect(comp.course.startDate).toBe(invalidStartDate);
            expect(comp.isValidDate).toBe(false);

            // Fix by moving endDate further out via form control -> should become valid again
            const laterEndDate = dayjs().add(20, 'day');
            comp.courseForm.controls['endDate'].setValue(laterEndDate);
            expect(comp.course.endDate).toBe(laterEndDate);
            expect(comp.isValidDate).toBe(true);
        });

        it('should update isValidDate to false when endDate is cleared via form control', () => {
            comp.course.startDate = dayjs().subtract(5, 'day');
            comp.course.endDate = dayjs().add(5, 'day');
            expect(comp.isValidDate).toBe(true);

            // Clearing endDate: both dates are mandatory, so atLeastOneDateNotExisting() makes isValidDate false
            comp.courseForm.controls['endDate'].setValue(undefined);
            expect(comp.course.endDate).toBeUndefined();
            expect(comp.isValidDate).toBe(false);
        });

        it('should invalidate enrollment period when endDate is moved before enrollmentEndDate via form control', () => {
            comp.course.startDate = dayjs().subtract(5, 'day');
            comp.course.endDate = dayjs().add(5, 'day');
            comp.course.enrollmentStartDate = dayjs().subtract(3, 'day');
            comp.course.enrollmentEndDate = dayjs().add(3, 'day');
            expect(comp.isValidEnrollmentPeriod).toBe(true);
            expect(comp.isValidConfiguration).toBe(true);

            // Move endDate before enrollmentEndDate -> enrollment period should be invalid
            const newEndDate = dayjs().add(1, 'day');
            comp.courseForm.controls['endDate'].setValue(newEndDate);
            expect(comp.course.endDate).toBe(newEndDate);
            expect(comp.isValidEnrollmentPeriod).toBe(false);
            expect(comp.isValidConfiguration).toBe(false);
        });

        it('should keep enrollment period valid when extending endDate past enrollmentEndDate via form control', () => {
            comp.course.startDate = dayjs().subtract(5, 'day');
            comp.course.endDate = dayjs().add(5, 'day');
            comp.course.enrollmentStartDate = dayjs().subtract(3, 'day');
            comp.course.enrollmentEndDate = dayjs().add(3, 'day');
            expect(comp.isValidEnrollmentPeriod).toBe(true);
            expect(comp.isValidConfiguration).toBe(true);

            // Extend endDate further out -> enrollment period should remain valid
            const newEndDate = dayjs().add(10, 'day');
            comp.courseForm.controls['endDate'].setValue(newEndDate);
            expect(comp.course.endDate).toBe(newEndDate);
            expect(comp.isValidEnrollmentPeriod).toBe(true);
            expect(comp.isValidConfiguration).toBe(true);
        });

        it('should invalidate enrollment period when enrollmentStartDate is moved after enrollmentEndDate via form control', () => {
            comp.course.startDate = dayjs().subtract(5, 'day');
            comp.course.endDate = dayjs().add(5, 'day');
            comp.course.enrollmentStartDate = dayjs().subtract(3, 'day');
            comp.course.enrollmentEndDate = dayjs().add(3, 'day');
            expect(comp.isValidEnrollmentPeriod).toBe(true);

            // Move enrollmentStartDate after enrollmentEndDate -> invalid
            const invalidEnrollmentStart = dayjs().add(4, 'day');
            comp.courseForm.controls['enrollmentStartDate'].setValue(invalidEnrollmentStart);
            expect(comp.course.enrollmentStartDate).toBe(invalidEnrollmentStart);
            expect(comp.isValidEnrollmentPeriod).toBe(false);
            expect(comp.isValidConfiguration).toBe(false);
        });

        it('should invalidate enrollment period when enrollmentEndDate is moved after endDate via form control', () => {
            comp.course.startDate = dayjs().subtract(5, 'day');
            comp.course.endDate = dayjs().add(5, 'day');
            comp.course.enrollmentStartDate = dayjs().subtract(3, 'day');
            comp.course.enrollmentEndDate = dayjs().add(3, 'day');
            expect(comp.isValidEnrollmentPeriod).toBe(true);

            // Move enrollmentEndDate past endDate -> invalid
            const invalidEnrollmentEnd = dayjs().add(10, 'day');
            comp.courseForm.controls['enrollmentEndDate'].setValue(invalidEnrollmentEnd);
            expect(comp.course.enrollmentEndDate).toBe(invalidEnrollmentEnd);
            expect(comp.isValidEnrollmentPeriod).toBe(false);
            expect(comp.isValidConfiguration).toBe(false);
        });

        it('should update isValidUnenrollmentEndDate when unenrollmentEndDate changes via form control', () => {
            comp.course.startDate = dayjs().subtract(5, 'day');
            comp.course.endDate = dayjs().add(10, 'day');
            comp.course.enrollmentStartDate = dayjs().subtract(3, 'day');
            comp.course.enrollmentEndDate = dayjs().add(3, 'day');
            comp.course.unenrollmentEndDate = dayjs().add(5, 'day');
            expect(comp.isValidUnenrollmentEndDate).toBe(true);
            expect(comp.isValidConfiguration).toBe(true);

            // Move unenrollmentEndDate past endDate -> invalid
            const invalidUnenrollmentEnd = dayjs().add(15, 'day');
            comp.courseForm.controls['unenrollmentEndDate'].setValue(invalidUnenrollmentEnd);
            expect(comp.course.unenrollmentEndDate).toBe(invalidUnenrollmentEnd);
            expect(comp.isValidUnenrollmentEndDate).toBe(false);
            expect(comp.isValidConfiguration).toBe(false);
        });

        it('should invalidate unenrollmentEndDate when it is moved before enrollmentEndDate via form control', () => {
            comp.course.startDate = dayjs().subtract(5, 'day');
            comp.course.endDate = dayjs().add(10, 'day');
            comp.course.enrollmentStartDate = dayjs().subtract(3, 'day');
            comp.course.enrollmentEndDate = dayjs().add(3, 'day');
            comp.course.unenrollmentEndDate = dayjs().add(5, 'day');
            expect(comp.isValidUnenrollmentEndDate).toBe(true);

            // Move unenrollmentEndDate before enrollmentEndDate -> invalid
            const invalidUnenrollmentEnd = dayjs().add(1, 'day');
            comp.courseForm.controls['unenrollmentEndDate'].setValue(invalidUnenrollmentEnd);
            expect(comp.course.unenrollmentEndDate).toBe(invalidUnenrollmentEnd);
            expect(comp.isValidUnenrollmentEndDate).toBe(false);
            expect(comp.isValidConfiguration).toBe(false);
        });

        it('should invalidate unenrollmentEndDate when endDate is shortened past it via form control', () => {
            comp.course.startDate = dayjs().subtract(5, 'day');
            comp.course.endDate = dayjs().add(10, 'day');
            comp.course.enrollmentStartDate = dayjs().subtract(3, 'day');
            comp.course.enrollmentEndDate = dayjs().add(3, 'day');
            comp.course.unenrollmentEndDate = dayjs().add(8, 'day');
            expect(comp.isValidUnenrollmentEndDate).toBe(true);
            expect(comp.isValidConfiguration).toBe(true);

            // Shorten endDate so unenrollmentEndDate is now past it -> invalid
            const shortenedEndDate = dayjs().add(6, 'day');
            comp.courseForm.controls['endDate'].setValue(shortenedEndDate);
            expect(comp.course.endDate).toBe(shortenedEndDate);
            expect(comp.isValidUnenrollmentEndDate).toBe(false);
            expect(comp.isValidConfiguration).toBe(false);
        });

        it('should recover full valid configuration after fixing dates via form controls', () => {
            // Start with a fully valid configuration
            comp.course.startDate = dayjs().subtract(5, 'day');
            comp.course.endDate = dayjs().add(10, 'day');
            comp.course.enrollmentStartDate = dayjs().subtract(3, 'day');
            comp.course.enrollmentEndDate = dayjs().add(3, 'day');
            comp.course.unenrollmentEndDate = dayjs().add(5, 'day');
            expect(comp.isValidDate).toBe(true);
            expect(comp.isValidEnrollmentPeriod).toBe(true);
            expect(comp.isValidUnenrollmentEndDate).toBe(true);
            expect(comp.isValidConfiguration).toBe(true);

            // Break it: shorten endDate before enrollmentEndDate
            const brokenEndDate = dayjs().add(1, 'day');
            comp.courseForm.controls['endDate'].setValue(brokenEndDate);
            expect(comp.isValidEnrollmentPeriod).toBe(false);
            expect(comp.isValidConfiguration).toBe(false);

            // Fix it: extend endDate back out
            const fixedEndDate = dayjs().add(20, 'day');
            comp.courseForm.controls['endDate'].setValue(fixedEndDate);
            expect(comp.course.endDate).toBe(fixedEndDate);
            expect(comp.isValidDate).toBe(true);
            expect(comp.isValidEnrollmentPeriod).toBe(true);
            expect(comp.isValidUnenrollmentEndDate).toBe(true);
            expect(comp.isValidConfiguration).toBe(true);
        });
    });

    describe('removeOrganizationFromCourse', () => {
        it('should remove organization from component', () => {
            const organization = new Organization();
            organization.id = 123;
            const secondOrganization = new Organization();
            secondOrganization.id = 124;
            comp.courseOrganizations.set([organization, secondOrganization]);
            comp.removeOrganizationFromCourse(organization);
            expect(comp.courseOrganizations()).toEqual([secondOrganization]);
        });
    });

    describe('deleteIcon', () => {
        it('should create the delete button when croppedImage is present', () => {
            comp.croppedImage.set('some-image-url');
            fixture.changeDetectorRef.detectChanges();
            const deleteButton = getDeleteIconButton();
            expect(deleteButton).toBeTruthy();
        });

        it('should remove icon image and delete icon button from component', () => {
            const base64String = Buffer.from('testContent').toString('base64');
            loadImageSpy.mockImplementation(() => Promise.resolve({ transformed: { base64: base64String } } as LoadedImage));
            setIcon();
            let deleteIconButton = getDeleteIconButton();
            deleteIconButton.dispatchEvent(new Event('click'));
            fixture.changeDetectorRef.detectChanges();
            const iconImage = fixture.debugElement.nativeElement.querySelector('jhi-image');
            deleteIconButton = getDeleteIconButton();
            expect(iconImage).toBeNull();
            expect(deleteIconButton).toBeNull();
        });

        it('should not be able to delete icon if icon does not exist', () => {
            const iconImage = fixture.debugElement.nativeElement.querySelector('jhi-image');
            const deleteIconButton = getDeleteIconButton();
            expect(iconImage).toBeNull();
            expect(deleteIconButton).toBeNull();
        });

        function setIcon(): void {
            comp.courseImageUploadFile = new File([''], 'testFilename.png', { type: 'image/png' });
            comp.ngOnInit();
            fixture.detectChanges();
        }

        function getDeleteIconButton() {
            return fixture.debugElement.nativeElement.querySelector('#delete-course-icon');
        }
    });

    describe('editIcon', () => {
        it('should create the edit button when croppedImage is present', () => {
            comp.croppedImage.set('some-image-url');
            fixture.changeDetectorRef.detectChanges();
            const editButton = getEditIconButton();
            expect(editButton).toBeTruthy();
        });

        it('should not be able to edit icon if icon does not exist', () => {
            const iconImage = fixture.debugElement.nativeElement.querySelector('jhi-image');
            const editIconButton = getEditIconButton();
            expect(iconImage).toBeNull();
            expect(editIconButton).toBeNull();
        });

        it('should trigger triggerFileInput when edit button is clicked', () => {
            const triggerFileInputSpy = vi.spyOn(comp, 'triggerFileInput').mockImplementation(() => {});
            fixture.detectChanges();
            const editButton = getEditIconButton();
            editButton.dispatchEvent(new Event('click'));
            fixture.detectChanges();
            expect(triggerFileInputSpy).toHaveBeenCalled();
        });

        function getEditIconButton() {
            return fixture.debugElement.nativeElement.querySelector('#edit-course-icon');
        }
    });

    describe('noImagePlaceholder', () => {
        it('should trigger file input when no-image div is clicked', () => {
            const triggerFileInputSpy = vi.spyOn(comp, 'triggerFileInput').mockImplementation(() => {});
            fixture.detectChanges();
            comp.croppedImage.set(undefined);
            fixture.changeDetectorRef.detectChanges();
            const noImageDiv = fixture.debugElement.nativeElement.querySelector('#no-image-placeholder');
            noImageDiv.dispatchEvent(new Event('click'));
            fixture.detectChanges();
            expect(triggerFileInputSpy).toHaveBeenCalled();
        });
    });

    describe('openImageCropper', () => {
        it('shows the cropper for the selected file and keeps the image it hands back', () => {
            const croppedImageResult = 'data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAUA';
            comp.courseImageUploadFile = new File([''], 'filename.png', { type: 'image/png' });

            comp.openCropper();
            expect(comp.imageToCrop()).toBe(comp.courseImageUploadFile);
            fixture.detectChanges();
            const dialog = fixture.debugElement
                .queryAll(By.directive(TumAetUiDialogComponent))
                .map((debugElement) => debugElement.componentInstance as TumAetUiDialogComponent)
                .find((dialogComponent) => dialogComponent.header() === 'artemisApp.course.form.fields.courseIcon')!;
            expect(dialog.size()).toBe('small');

            comp.onImageCropped(croppedImageResult);
            expect(comp.imageToCrop()).toBeUndefined();
            expect(comp.croppedImage()).toBe(croppedImageResult);
        });
    });

    describe('changeOrganizations', () => {
        let organization: Organization;
        beforeEach(() => {
            organization = new Organization();
            organization.id = 12345;
            vi.spyOn(organizationService, 'getOrganizationsByCourse').mockReturnValue(of([organization]));
        });

        it('should allow adding / removing organizations if admin', () => {
            vi.spyOn(accountService, 'isAdmin').mockReturnValue(true);
            fixture.changeDetectorRef.detectChanges();

            const addButton = fixture.debugElement.query(By.css('#addOrganizationButton'));
            const removeButton = fixture.debugElement.query(By.css('#removeOrganizationButton-' + organization.id));

            expect(addButton).not.toBeNull();
            expect(removeButton).not.toBeNull();
        });

        it('should not allow adding / removing organizations if not admin', () => {
            vi.spyOn(accountService, 'isAdmin').mockReturnValue(false);
            fixture.changeDetectorRef.detectChanges();

            const addButton = fixture.debugElement.query(By.css('#addOrganizationButton'));
            const removeButton = fixture.debugElement.query(By.css('#removeOrganizationButton'));

            expect(addButton).toBeNull();
            expect(removeButton).toBeNull();
        });
    });

    it('should open organizations modal', () => {
        comp.openOrganizationsModal();
        expect(comp.orgSelectorVisible()).toBe(true);
    });

    it('should add the selected organization to the course', () => {
        comp.onOrgSelected(new Organization());
        expect(comp.courseOrganizations()).toHaveLength(1);
    });

    describe('changeCommunicationEnabled', () => {
        let httpMock: HttpTestingController;
        let templateFileApi: TemplateFileApi;

        beforeEach(() => {
            httpMock = TestBed.inject(HttpTestingController);
            templateFileApi = TestBed.inject(TemplateFileApi);
        });

        afterEach(() => {
            httpMock.verify();
        });

        it('should load code of conduct template when communication is enabled and code of conduct is not set', async () => {
            const codeOfConduct = '# Code of Conduct Template';
            vi.spyOn(templateFileApi, 'getCourseCodeOfConduct').mockImplementation(() => of(codeOfConduct));

            comp.communicationEnabled.set(true);
            comp.course = new Course();
            comp.course.courseInformationSharingMessagingCodeOfConduct = undefined;
            comp.courseForm = new FormGroup({
                courseInformationSharingMessagingCodeOfConduct: new FormControl(),
            });

            await comp.changeCommunicationEnabled();

            expect(comp.course.courseInformationSharingMessagingCodeOfConduct).toBe(codeOfConduct);
            expect(comp.courseForm.controls['courseInformationSharingMessagingCodeOfConduct'].value).toBe(codeOfConduct);
        });

        it('should not load code of conduct template when communication is enabled and code of conduct is already set', async () => {
            const existingCodeOfConduct = '# Existing Code of Conduct';
            const getTemplateSpy = vi.spyOn(templateFileApi, 'getCourseCodeOfConduct');

            comp.communicationEnabled.set(true);
            comp.course = new Course();
            comp.course.courseInformationSharingMessagingCodeOfConduct = existingCodeOfConduct;
            comp.courseForm = new FormGroup({
                courseInformationSharingMessagingCodeOfConduct: new FormControl(existingCodeOfConduct),
            });

            await comp.changeCommunicationEnabled();

            expect(getTemplateSpy).not.toHaveBeenCalled();
            expect(comp.course.courseInformationSharingMessagingCodeOfConduct).toBe(existingCodeOfConduct);
        });

        it('should disable messaging when communication is enabled', async () => {
            const disableMessagingSpy = vi.spyOn(comp, 'disableMessaging');

            comp.communicationEnabled.set(true);
            comp.messagingEnabled.set(true);
            comp.course = new Course();
            comp.course.courseInformationSharingMessagingCodeOfConduct = '# Code of Conduct';

            await comp.changeCommunicationEnabled();

            expect(disableMessagingSpy).toHaveBeenCalledOnce();
            expect(comp.messagingEnabled()).toBeFalsy();
        });

        it('should not disable messaging when communication is disabled', async () => {
            const disableMessagingSpy = vi.spyOn(comp, 'disableMessaging');

            comp.communicationEnabled.set(false);
            comp.messagingEnabled.set(true);
            comp.course = new Course();

            await comp.changeCommunicationEnabled();

            expect(disableMessagingSpy).not.toHaveBeenCalled();
        });
    });

    describe('required start date, end date and semester', () => {
        // The ActivatedRoute mock configured in the outer beforeEach always delivers the shared `course`
        // object to ngOnInit (which resets comp.course to a blank Course before applying it), so these
        // tests clear the relevant fields on that shared object rather than reassigning comp.course.
        it('marks the form invalid when a date or the semester is missing', () => {
            course.startDate = undefined;
            course.endDate = undefined;
            course.semester = undefined;
            comp.ngOnInit();

            expect(comp.courseForm.controls['startDate'].valid).toBe(false);
            expect(comp.courseForm.controls['endDate'].valid).toBe(false);
            expect(comp.courseForm.controls['semester'].valid).toBe(false);
            expect(comp.courseForm.invalid).toBe(true);
        });

        it('fills empty dates from the selected semester', () => {
            course.startDate = undefined;
            course.endDate = undefined;
            course.semester = undefined;
            comp.ngOnInit();

            comp.courseForm.controls['semester'].setValue('WS25/26');

            expect(comp.courseForm.controls['startDate'].value.format('YYYY-MM-DD')).toBe('2025-10-01');
            expect(comp.courseForm.controls['endDate'].value.format('YYYY-MM-DD')).toBe('2026-03-31');
        });

        it('replaces dates that are still the previous semester range', () => {
            course.startDate = undefined;
            course.endDate = undefined;
            course.semester = undefined;
            comp.ngOnInit();

            comp.courseForm.controls['semester'].setValue('WS25/26');
            comp.courseForm.controls['semester'].setValue('SS26');

            expect(comp.courseForm.controls['startDate'].value.format('YYYY-MM-DD')).toBe('2026-04-01');
            expect(comp.courseForm.controls['endDate'].value.format('YYYY-MM-DD')).toBe('2026-09-30');
        });

        it('keeps dates the user edited by hand', () => {
            course.startDate = undefined;
            course.endDate = undefined;
            course.semester = undefined;
            comp.ngOnInit();

            comp.courseForm.controls['semester'].setValue('WS25/26');
            const handPicked = dayjs('2025-11-05');
            comp.courseForm.controls['startDate'].setValue(handPicked);
            comp.courseForm.controls['semester'].setValue('SS26');

            expect(comp.courseForm.controls['startDate'].value.format('YYYY-MM-DD')).toBe('2025-11-05');
            // the untouched end date still follows the semester
            expect(comp.courseForm.controls['endDate'].value.format('YYYY-MM-DD')).toBe('2026-09-30');
        });

        it('keeps a legacy semester selectable', () => {
            course.semester = 'WS16/17';
            comp.ngOnInit();

            expect(comp.semesters()).toContain('WS16/17');
        });

        it('treats a missing date as an invalid configuration', () => {
            course.startDate = undefined;
            course.endDate = undefined;
            course.semester = undefined;
            comp.ngOnInit();

            expect(comp.isValidDate).toBe(false);
        });
    });

    describe('form issues and submission', () => {
        beforeEach(() => {
            // A course that can be saved as it is; each test breaks the part it is about.
            course.startDate = dayjs('2026-10-01T00:00:00');
            course.endDate = dayjs('2027-03-31T23:59:00');
            course.semester = 'WS26/27';
            course.timeZone = validTimeZone;
            course.onlineCourse = false;
            vi.spyOn(organizationService, 'getOrganizationsByCourse').mockReturnValue(of([]));
        });

        it('reports nothing for a course that can be saved', () => {
            comp.ngOnInit();

            expect(comp.issues()).toEqual([]);
        });

        it('lists the fields that keep the course from being saved in page order', () => {
            course.title = undefined;
            course.semester = undefined;
            course.endDate = undefined;
            comp.ngOnInit();

            expect(comp.issues().map((issue) => issue.targetId)).toEqual(['field_title', 'semester', 'field_endDate_input']);
        });

        it('reports a start date after the end date at the start date', () => {
            course.startDate = dayjs('2027-04-01T00:00:00');
            comp.ngOnInit();

            expect(comp.issues()).toEqual([expect.objectContaining({ section: 'schedule', targetId: 'field_startDate_input' })]);
        });

        it('follows the form as it changes', () => {
            comp.ngOnInit();
            expect(comp.issues()).toEqual([]);

            comp.courseForm.get('title')!.setValue('');

            expect(comp.issues().map((issue) => issue.targetId)).toEqual(['field_title']);
        });

        it('reveals every problem and focuses the first one instead of saving', () => {
            course.title = undefined;
            fixture.detectChanges();
            const saveSpy = vi.spyOn(comp, 'save');

            comp.onSubmit();
            fixture.detectChanges();

            expect(saveSpy).not.toHaveBeenCalled();
            expect(comp.submitAttempted()).toBe(true);
            expect(comp.courseForm.get('title')!.touched).toBe(true);
            expect(document.activeElement?.id).toBe('field_title');
            expect(fixture.nativeElement.querySelector('#field_title').closest('tumaet-ui-form-field').textContent).toContain('artemisApp.course.form.title.required');
        });

        it('commits a title that is still being typed before checking what is missing', () => {
            // Pressing Enter submits while the field still has the focus; the title only commits its value on blur.
            course.title = undefined;
            fixture.detectChanges();
            const saveSpy = vi.spyOn(comp, 'save').mockImplementation(() => {});
            const titleInput: HTMLInputElement = fixture.nativeElement.querySelector('#field_title');
            titleInput.focus();
            titleInput.value = 'Software Engineering';
            titleInput.dispatchEvent(new Event('input'));
            expect(comp.courseForm.get('title')!.value).toBeFalsy();

            comp.onSubmit();

            expect(comp.courseForm.get('title')!.value).toBe('Software Engineering');
            expect(saveSpy).toHaveBeenCalledOnce();
        });

        it('leaves text the date picker cannot parse to the picker instead of calling the date missing', () => {
            comp.ngOnInit();
            const startDate = comp.courseForm.get('startDate')!;
            startDate.markAsTouched();
            startDate.setErrors({ required: true, invalidDate: true });

            expect(comp.showError('startDate')).toBe(true);
            expect(comp.showDateMissing('startDate')).toBe(false);

            startDate.setErrors({ required: true });

            expect(comp.showDateMissing('startDate')).toBe(true);
        });

        it('saves when nothing keeps the course from being saved', () => {
            comp.ngOnInit();
            const saveSpy = vi.spyOn(comp, 'save').mockImplementation(() => {});

            comp.onSubmit();

            expect(saveSpy).toHaveBeenCalledOnce();
        });

        it('does not save twice while a save is running', () => {
            comp.ngOnInit();
            comp.isSaving.set(true);
            const saveSpy = vi.spyOn(comp, 'save').mockImplementation(() => {});

            comp.onSubmit();

            expect(saveSpy).not.toHaveBeenCalled();
        });

        it('keeps the save button focusable but marked as blocked, and names the fields in the footer', () => {
            course.title = undefined;
            fixture.detectChanges();

            const saveButton: HTMLButtonElement = fixture.nativeElement.querySelector('#save-entity');
            expect(saveButton.disabled).toBe(false);
            expect(saveButton.getAttribute('aria-disabled')).toBe('true');
            expect(saveButton.getAttribute('aria-describedby')).toBe('form-footer-invalid-reasons');
            expect(fixture.nativeElement.querySelector('[data-testid="form-footer-hint"]').textContent).toContain('artemisApp.course.title');
        });

        it('shows the missing fields when the blocked Save button receives keyboard focus', () => {
            course.title = undefined;
            course.semester = undefined;
            fixture.detectChanges();
            vi.useFakeTimers();
            try {
                const button = fixture.nativeElement.querySelector('#save-entity');
                button.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
                vi.advanceTimersByTime(300);
                TestBed.inject(ApplicationRef).tick();

                const reasons = Array.from(document.querySelectorAll('[role="tooltip"] li'), (item) => item.textContent?.trim());
                expect(reasons).toEqual(['artemisApp.course.title', 'artemisApp.course.semester']);
                expect(button.getAttribute('aria-describedby')).toBe('form-footer-invalid-reasons');
            } finally {
                vi.useRealTimers();
            }
        });

        it('says in the footer that there are unsaved changes, and asks before the page is left with them', () => {
            fixture.detectChanges();
            const unload = () => {
                const event = new Event('beforeunload', { cancelable: true });
                window.dispatchEvent(event);
                return event.defaultPrevented;
            };
            expect(comp.canDeactivate()).toBe(true);
            expect(unload()).toBe(false);
            expect(fixture.nativeElement.querySelector('[data-testid="form-footer-hint"]')).toBeNull();

            fixture.nativeElement.querySelector('[data-testid="field_presentationAssessmentsEnabled-disable"]').click();
            fixture.detectChanges();

            expect(comp.canDeactivate()).toBe(false);
            expect(unload()).toBe(true);
            expect(fixture.nativeElement.querySelector('[data-testid="form-footer-hint"]').textContent).toContain('artemisApp.exercise.form.footer.unsavedChanges');

            fixture.nativeElement.querySelector('[data-testid="field_presentationAssessmentsEnabled-enable"]').click();
            expect(comp.canDeactivate()).toBe(true);
        });

        it('treats an emptied field like one that was never filled, and organizations and communication as changes', () => {
            comp.ngOnInit();
            comp.courseForm.get('maxPoints')!.setValue(null);
            expect(comp.hasUnsavedChanges()).toBe(false);

            comp.messagingEnabled.set(false);
            expect(comp.hasUnsavedChanges()).toBe(true);
            comp.messagingEnabled.set(true);
            expect(comp.hasUnsavedChanges()).toBe(false);

            comp.onOrgSelected({ id: 7 } as Organization);
            expect(comp.hasUnsavedChanges()).toBe(true);
        });

        it('does not ask before leaving once the course is saved', () => {
            comp.ngOnInit();
            comp.courseForm.get('title')!.setValue('Software Architecture');
            expect(comp.canDeactivate()).toBe(false);
            vi.spyOn(courseManagementService, 'update').mockReturnValue(of(new HttpResponse({ body: course })));

            comp.save();

            expect(comp.canDeactivate()).toBe(true);
        });

        it('does not ask before leaving once a change of only the organizations is saved', () => {
            vi.spyOn(accountService, 'isAdmin').mockReturnValue(true);
            vi.spyOn(organizationService, 'addCourseToOrganization').mockReturnValue(of(new HttpResponse<void>()));
            vi.spyOn(courseManagementService, 'update').mockReturnValue(of(new HttpResponse({ body: course })));
            comp.ngOnInit();
            comp.onOrgSelected({ id: 7 } as Organization);
            expect(comp.canDeactivate()).toBe(false);

            comp.save();

            expect(comp.canDeactivate()).toBe(true);
        });

        it('saves a newly chosen previous course together with the course', () => {
            fixture.detectChanges();
            const links = fixture.debugElement.query(By.directive(CourseLinksComponent)).componentInstance as CourseLinksComponent;
            course.testCourse = false;
            const saveLinks = vi.spyOn(links, 'save').mockImplementation(() => {});
            const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
            vi.spyOn(courseManagementService, 'update').mockReturnValue(of(new HttpResponse({ body: course })));

            comp.save();
            expect(saveLinks).not.toHaveBeenCalled();
            expect(navigate).toHaveBeenCalledOnce();
            navigate.mockClear();

            Object.defineProperty(links, 'hasUnsavedChoice', { value: () => true });
            const updateStoredCourse = vi.spyOn(TestBed.inject(CourseStorageService), 'updateCourse');
            comp.save();
            expect(saveLinks).toHaveBeenCalledOnce();
            expect(navigate).not.toHaveBeenCalled();
            // The settings themselves are saved, so the rest of the application learns about them whatever happens to the link
            expect(updateStoredCourse).toHaveBeenCalledExactlyOnceWith(course);

            // The server refuses the choice: the page stays open and can be saved again
            saveLinks.mock.calls[0][0]!(false);
            expect(navigate).not.toHaveBeenCalled();
            expect(comp.isSaving()).toBe(false);
            expect(comp.canDeactivate()).toBe(false);

            comp.save();
            saveLinks.mock.calls[1][0]!(true);
            expect(navigate).toHaveBeenCalledOnce();
        });

        it('asks before the page is closed while a changed title still has the focus', () => {
            document.body.appendChild(fixture.nativeElement);
            fixture.detectChanges();
            const title = fixture.nativeElement.querySelector('#field_title') as HTMLInputElement;
            title.focus();
            title.value = 'Software Architecture';
            title.dispatchEvent(new Event('input'));

            const event = new Event('beforeunload', { cancelable: true });
            window.dispatchEvent(event);

            expect(event.defaultPrevented).toBe(true);
        });

        it('marks the sections that hold a problem', () => {
            course.title = undefined;
            course.semester = undefined;
            fixture.detectChanges();

            expect(
                comp['sections']()
                    .filter((section) => !section.valid)
                    .map((section) => section.title),
            ).toEqual(['artemisApp.course.form.sections.general', 'artemisApp.course.form.sections.schedule']);
        });

        it('does not keep an enrollment date that could not be parsed once enrollment is switched off', () => {
            // An unparseable entry leaves the course date empty but the control invalid; hiding the picker must not
            // leave that error behind, or the hidden field would keep blocking the save.
            course.enrollmentEnabled = true;
            course.enrollmentStartDate = undefined;
            course.enrollmentEndDate = undefined;
            course.unenrollmentEnabled = false;
            comp.ngOnInit();
            comp.courseForm.get('enrollmentStartDate')!.setErrors({ invalidDate: true });
            expect(comp.issues().map((issue) => issue.targetId)).toEqual(['field_enrollmentStartDate_input']);

            comp.changeEnrollmentEnabled();

            expect(comp.course.enrollmentEnabled).toBe(false);
            expect(comp.courseForm.get('enrollmentStartDate')!.valid).toBe(true);
            expect(comp.issues()).toEqual([]);
        });
    });

    describe('time zone of an existing course', () => {
        beforeEach(() => {
            vi.spyOn(organizationService, 'getOrganizationsByCourse').mockReturnValue(of([]));
            // Stored as Europe/London, which the browser list of this test does not contain.
            course.timeZone = 'Europe/London';
        });

        it('keeps a stored time zone valid while it is unchanged, but checks a new one', () => {
            comp.ngOnInit();
            const timeZone = comp.courseForm.get('timeZone')!;
            expect(timeZone.valid).toBe(true);

            timeZone.setValue('Mars/Olympus_Mons');
            expect(timeZone.hasError('invalidTimeZone')).toBe(true);

            timeZone.setValue('Europe/London');
            expect(timeZone.valid).toBe(true);
        });

        it('requires the time zone once the course has one, because the server keeps it', () => {
            fixture.detectChanges();
            const timeZone = comp.courseForm.get('timeZone')!;

            timeZone.setValue('');

            expect(timeZone.hasError('timeZoneRequired')).toBe(true);
            expect(comp.issues().map((issue) => issue.targetId)).toContain('timeZone');
        });

        it('sends no time zone rather than an empty one', () => {
            const updateStub = vi.spyOn(courseManagementService, 'update').mockReturnValue(of(new HttpResponse({ body: course })));
            comp.course = course;
            comp.courseForm = new FormGroup({ id: new FormControl(course.id), timeZone: new FormControl('') });

            comp.save();

            expect(updateStub.mock.calls[0][1].timeZone).toBeUndefined();
        });
    });

    describe('test course retention settings', () => {
        beforeEach(() => {
            vi.spyOn(organizationService, 'getOrganizationsByCourse').mockReturnValue(of([]));
        });

        it('hides grade relevance and data-retention hold for a test course, whose data is never deleted automatically', () => {
            course.testCourse = true;
            fixture.detectChanges();

            expect(fixture.nativeElement.querySelector('#field_gradeRelevant')).toBeNull();
            expect(fixture.nativeElement.querySelector('#field_dataRetentionHold')).toBeNull();
        });

        it('shows them again, with their values, once the course is no longer a test course', () => {
            course.testCourse = true;
            course.courseConfiguration = { gradeRelevant: false, dataRetentionHold: true };
            fixture.detectChanges();

            comp.courseForm.get('testCourse')!.setValue(false);
            fixture.detectChanges();

            expect(fixture.nativeElement.querySelector('#field_gradeRelevant')).not.toBeNull();
            expect(fixture.nativeElement.querySelector('#field_dataRetentionHold')).not.toBeNull();
            expect(comp.courseForm.get('gradeRelevant')!.value).toBe(false);
            expect(comp.courseForm.get('dataRetentionHold')!.value).toBe(true);
        });
    });

    describe('save errors', () => {
        it('shows the translated message when the server rejects removing the time zone', async () => {
            const alertService = TestBed.inject(AlertService);
            const addAlertSpy = vi.spyOn(alertService, 'addAlert');
            vi.spyOn(courseManagementService, 'update').mockReturnValue(
                throwError(() => new HttpErrorResponse({ status: 400, error: { errorKey: 'timeZoneCannotBeRemoved', title: 'You can not remove the time zone of a course' } })),
            );
            comp.ngOnInit();
            fixture.detectChanges();

            comp.save();
            await Promise.resolve();

            expect(addAlertSpy).toHaveBeenCalledExactlyOnceWith({ type: AlertType.DANGER, message: 'error.timeZoneCannotBeRemoved' });
            expect(alertService.alerts()).toHaveLength(1);
            expect(alertService.alerts()[0].type).toBe(AlertType.DANGER);
            expect(comp.isSaving()).toBe(false);
        });
    });
});

describe('Course Management Feature Toggle Update', () => {
    const validTimeZone = 'Europe/Berlin';
    let fixture: ComponentFixture<CourseUpdateComponent>;
    let featureToggleService: FeatureToggleService;
    let featureToggleSpy: ReturnType<typeof vi.spyOn>;
    let profileService: ProfileService;

    beforeEach(async () => {
        (Intl as any).supportedValuesOf = () => [validTimeZone];

        await TestBed.configureTestingModule({
            imports: [CourseUpdateComponent, ReactiveFormsModule, FormsModule, ImageCropperComponent],
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                LocalStorageService,
                SessionStorageService,
                { provide: AccountService, useClass: MockAccountService },
                { provide: FeatureToggleService, useClass: MockFeatureToggleService },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ActivatedRoute, useValue: new MockActivatedRoute() },
                { provide: ProfileService, useClass: MockProfileService },
                MockProvider(LoadImageService),
            ],
        })
            .overrideComponent(CourseUpdateComponent, { remove: { imports: [ImageCropperModalComponent] }, add: { imports: [MockComponent(ImageCropperModalComponent)] } })
            .compileComponents();

        fixture = TestBed.createComponent(CourseUpdateComponent);
        profileService = TestBed.inject(ProfileService);
        featureToggleService = TestBed.inject(FeatureToggleService);
        featureToggleSpy = vi.spyOn(featureToggleService, 'getFeatureToggleActive');
    });

    afterEach(() => {
        vi.restoreAllMocks();
        (Intl as any).supportedValuesOf = undefined;
    });

    it('should hide the learning paths form field when the feature is not toggled', () => {
        const featureToggleStub = featureToggleSpy.mockImplementation((feature: string) => {
            if (feature === FeatureToggle.LearningPaths) {
                return of(false);
            }
            return of(true);
        });

        // Run change detection to update the view
        fixture.changeDetectorRef.detectChanges();

        const formGroup = fixture.debugElement.query(By.css('#learning-paths-setting'));

        expect(featureToggleStub).toHaveBeenCalled();
        expect(formGroup.nativeElement.style.display).toBe('none');
    });
    it('should show the learning paths form field when the feature is toggled', () => {
        const profileInfo = { activeProfiles: [], activeModuleFeatures: [MODULE_FEATURE_ATLAS, MODULE_FEATURE_LTI] } as unknown as ProfileInfo;
        vi.spyOn(profileService, 'getProfileInfo').mockReturnValue(profileInfo);

        const featureToggleStub = featureToggleSpy.mockImplementation((feature: string) => {
            if (feature === FeatureToggle.LearningPaths) {
                return of(true);
            }
            return of(false);
        });

        // Run change detection to update the view
        fixture.changeDetectorRef.detectChanges();

        const formGroup = fixture.debugElement.query(By.css('#learning-paths-setting'));

        expect(featureToggleStub).toHaveBeenCalled();
        expect(formGroup.nativeElement.style.display).toBe('');
    });

    it('should hide the presentation assessments form field when the feature is not toggled', () => {
        featureToggleSpy.mockImplementation((feature: string) => of(feature !== FeatureToggle.PresentationAssessments));

        fixture.changeDetectorRef.detectChanges();

        const formGroup = fixture.debugElement.query(By.css('#presentation-assessments-setting'));

        expect(featureToggleSpy).toHaveBeenCalledWith(FeatureToggle.PresentationAssessments);
        expect(formGroup.nativeElement.style.display).toBe('none');
    });

    it('should show the presentation assessments form field when the feature is toggled', () => {
        featureToggleSpy.mockImplementation((feature: string) => of(feature === FeatureToggle.PresentationAssessments));

        fixture.changeDetectorRef.detectChanges();

        const formGroup = fixture.debugElement.query(By.css('#presentation-assessments-setting'));

        expect(featureToggleSpy).toHaveBeenCalledWith(FeatureToggle.PresentationAssessments);
        expect(formGroup.nativeElement.style.display).toBe('');
    });
});

describe('Course Management Update Component Create', () => {
    const validTimeZone = 'Europe/Berlin';
    let component: CourseUpdateComponent;
    let fixture: ComponentFixture<CourseUpdateComponent>;
    let httpMock: HttpTestingController;

    beforeEach(async () => {
        (Intl as any).supportedValuesOf = () => [validTimeZone];

        await TestBed.configureTestingModule({
            imports: [CourseUpdateComponent, ReactiveFormsModule, FormsModule, ImageCropperComponent],
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                LocalStorageService,
                SessionStorageService,
                { provide: AccountService, useClass: MockAccountService },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ActivatedRoute, useValue: new MockActivatedRoute({ id: 123 }) },
                { provide: ProfileService, useClass: MockProfileService },
                MockProvider(LoadImageService),
            ],
        })
            .overrideComponent(CourseUpdateComponent, { remove: { imports: [ImageCropperModalComponent] }, add: { imports: [MockComponent(ImageCropperModalComponent)] } })
            .compileComponents();

        fixture = TestBed.createComponent(CourseUpdateComponent);
        component = fixture.componentInstance;
        httpMock = fixture.debugElement.injector.get(HttpTestingController);
    });

    afterEach(() => {
        vi.restoreAllMocks();
        (Intl as any).supportedValuesOf = undefined;
    });

    it('should get code of conduct template if a new course is created', () => {
        fixture.detectChanges();
        const req = httpMock.expectOne({ method: 'GET', url: '/api/core/files/templates/code-of-conduct' });
        expect(req.request.responseType).toBe('text');
        const codeOfConduct = 'Code of Conduct';
        req.flush(codeOfConduct);
        expect(component.course.courseInformationSharingMessagingCodeOfConduct).toEqual(codeOfConduct);
    });

    it('renders its own title bar and names the required fields of an empty course', () => {
        fixture.detectChanges();
        httpMock.expectOne((request) => request.url.endsWith('templates/code-of-conduct')).flush('');

        expect(fixture.nativeElement.querySelector('#course-create-title-bar #jhi-course-heading-create')).not.toBeNull();
        expect(fixture.nativeElement.querySelector('#course-create-body [data-testid="form-footer"]')).not.toBeNull();
        expect(component.issues().map((issue) => issue.targetId)).toEqual(['field_title', 'field_shortName', 'semester', 'field_startDate_input', 'field_endDate_input']);
    });

    it('offers and accepts the time zones of the server, including ones the browser lacks', () => {
        fixture.detectChanges();
        httpMock.expectOne((request) => request.url.endsWith('templates/code-of-conduct')).flush('');
        const timeZone = component.courseForm.get('timeZone')!;
        // The browser list of this test only knows Europe/Berlin.
        timeZone.setValue('UTC');
        expect(timeZone.hasError('invalidTimeZone')).toBe(true);

        httpMock.expectOne('api/course/time-zones').flush(['Europe/Berlin', 'Europe/Kiev', 'Europe/Kyiv', 'UTC']);

        expect(timeZone.valid).toBe(true);
        component.onTimeZoneSearch({ query: 'kyi' });
        expect(component.filteredTimeZones()).toEqual(['Europe/Kyiv']);
        timeZone.setValue('europe/berlin');
        expect(timeZone.hasError('invalidTimeZone')).toBe(true);
    });

    it('refreshes the suggestions of a search made before the server list arrived', () => {
        fixture.detectChanges();
        httpMock.expectOne((request) => request.url.endsWith('templates/code-of-conduct')).flush('');
        component.onTimeZoneSearch({ query: 'kyi' });
        expect(component.filteredTimeZones()).toEqual([]);

        httpMock.expectOne('api/course/time-zones').flush(['Europe/Berlin', 'Europe/Kyiv']);

        expect(component.filteredTimeZones()).toEqual(['Europe/Kyiv']);
    });

    it('keeps the browser time zones when the server list cannot be loaded', () => {
        fixture.detectChanges();
        httpMock.expectOne((request) => request.url.endsWith('templates/code-of-conduct')).flush('');

        httpMock.expectOne('api/course/time-zones').flush('Server error', { status: 500, statusText: 'Internal Server Error' });

        const timeZone = component.courseForm.get('timeZone')!;
        timeZone.setValue(validTimeZone);
        expect(timeZone.valid).toBe(true);
    });

    it('lets a new course leave the time zone empty', () => {
        fixture.detectChanges();
        httpMock.expectOne((request) => request.url.endsWith('templates/code-of-conduct')).flush('');

        component.courseForm.get('timeZone')!.setValue('');

        expect(component.courseForm.get('timeZone')!.valid).toBe(true);
        expect(fixture.nativeElement.querySelector('#timeZone').getAttribute('aria-required')).toBeNull();
    });

    it('does not show errors before the user touched a field or tried to save', () => {
        fixture.detectChanges();
        httpMock.expectOne((request) => request.url.endsWith('templates/code-of-conduct')).flush('');

        expect(component.showError('title')).toBe(false);
        expect(component.showDateMissing('startDate')).toBe(false);
        expect(fixture.nativeElement.querySelector('#field_startDate_input-error')).toBeNull();
    });

    describe('date pickers', () => {
        const pickerInput = (name: string) => fixture.nativeElement.querySelector(`tumaet-ui-date-picker#field_${name} input#field_${name}_input`) as HTMLInputElement;
        const type = (name: string, text: string) => {
            const input = pickerInput(name);
            input.value = text;
            input.dispatchEvent(new Event('input'));
            fixture.detectChanges();
        };
        const render = () => {
            fixture.detectChanges();
            httpMock.expectOne((request) => request.url.endsWith('templates/code-of-conduct')).flush('');
            fixture.detectChanges();
        };

        it('keeps the ids of the course date fields and labels the inputs by their form field', () => {
            render();

            for (const name of ['startDate', 'endDate']) {
                const input = pickerInput(name);
                expect(input).not.toBeNull();
                expect(input.getAttribute('aria-required')).toBe('true');
                const label = fixture.nativeElement.querySelector(`label[for="field_${name}_input"]`) as HTMLElement;
                expect(label).not.toBeNull();
                expect(input.getAttribute('aria-labelledby')).toBe(label.id);
            }
        });

        it('writes a typed start and end date to the form and the course', () => {
            render();

            type('startDate', '01.04.2030 08:00');
            type('endDate', '30.09.2030 18:30');

            expect(component.courseForm.get('startDate')!.value?.format('YYYY-MM-DD HH:mm')).toBe('2030-04-01 08:00');
            expect(component.course.startDate?.format('YYYY-MM-DD HH:mm')).toBe('2030-04-01 08:00');
            expect(component.course.endDate?.format('YYYY-MM-DD HH:mm')).toBe('2030-09-30 18:30');
            expect(component.isValidDate).toBe(true);
        });

        it('shows a date set on the form control', () => {
            render();

            component.courseForm.get('startDate')!.setValue(dayjs('2030-04-01T08:00'));
            fixture.detectChanges();

            expect(pickerInput('startDate').value).toBe('01.04.2030 08:00');
        });

        it('reports a missing required date after the field was left and describes the input with the message', () => {
            render();
            const input = pickerInput('startDate');
            expect(input.getAttribute('aria-invalid')).toBe('false');

            input.dispatchEvent(new Event('blur'));
            fixture.detectChanges();

            expect(component.showDateMissing('startDate')).toBe(true);
            expect(input.getAttribute('aria-invalid')).toBe('true');
            const error = fixture.nativeElement.querySelector('tumaet-ui-form-field [role="alert"]:not([hidden])') as HTMLElement;
            expect(error.textContent).toContain('artemisApp.course.form.startDate.required');
            expect(input.getAttribute('aria-describedby')).toBe(error.id);
        });

        it('leaves text that is not a date to the picker, keeps the control invalid and blocks saving', () => {
            render();

            type('startDate', '13.06.');

            expect(component.courseForm.get('startDate')!.hasError('invalidDate')).toBe(true);
            expect(component.courseForm.invalid).toBe(true);
            expect(fixture.nativeElement.querySelector('#field_startDate_input-error')).not.toBeNull();
            expect(pickerInput('startDate').getAttribute('aria-invalid')).toBe('true');
        });

        it('marks both pickers invalid when the end date is not after the start date', () => {
            render();

            type('startDate', '30.09.2030 18:00');
            type('endDate', '01.04.2030 08:00');

            expect(component.isDateOrderInvalid).toBe(true);
            expect(pickerInput('startDate').getAttribute('aria-invalid')).toBe('true');
            expect(pickerInput('endDate').getAttribute('aria-invalid')).toBe('true');

            type('endDate', '30.10.2030 18:00');

            expect(component.isDateOrderInvalid).toBe(false);
            expect(pickerInput('startDate').getAttribute('aria-invalid')).toBe('false');
            expect(pickerInput('endDate').getAttribute('aria-invalid')).toBe('false');
        });

        it('renders the enrollment and unenrollment pickers and marks them invalid outside the course period', () => {
            render();
            type('startDate', '01.04.2030 08:00');
            type('endDate', '30.09.2030 18:00');

            component.changeEnrollmentEnabled();
            component.changeUnenrollmentEnabled();
            fixture.detectChanges();

            expect(pickerInput('enrollmentStartDate').value).toBe('01.04.2030 08:00');
            expect(pickerInput('enrollmentEndDate').value).toBe('30.09.2030 17:59');
            expect(pickerInput('unenrollmentEndDate').value).toBe('30.09.2030 18:00');
            expect(pickerInput('enrollmentStartDate').getAttribute('aria-invalid')).toBe('false');

            type('enrollmentEndDate', '01.10.2030 08:00');

            expect(component.isValidEnrollmentPeriod).toBe(false);
            expect(pickerInput('enrollmentStartDate').getAttribute('aria-invalid')).toBe('true');
            expect(pickerInput('enrollmentEndDate').getAttribute('aria-invalid')).toBe('true');
            expect(pickerInput('unenrollmentEndDate').getAttribute('aria-invalid')).toBe('true');
        });
    });
});

describe('Course Management Update Component Atlas Auto-Orchestration', () => {
    const validTimeZone = 'Europe/Berlin';
    let comp: CourseUpdateComponent;
    let fixture: ComponentFixture<CourseUpdateComponent>;
    let profileService: ProfileService;
    let organizationService: OrganizationManagementService;

    // Build a course with the new per-course Atlas auto-orchestration fields explicitly set.
    function buildCourse(autoOrchestratorEnabled: boolean, debounceWindowSecondsOverride?: number, maxDailyOrchestrationOverride?: number): Course {
        const course = new Course();
        course.id = 123;
        course.title = 'testCourseTitle';
        course.shortName = 'testShortName';
        course.maxComplaintTimeDays = 7;
        course.maxRequestMoreFeedbackTimeDays = 7;
        course.maxComplaintTextLimit = 2000;
        course.maxComplaintResponseTextLimit = 2000;
        course.learningPathsEnabled = false;
        course.courseConfiguration = { autoOrchestratorEnabled, debounceWindowSecondsOverride, maxDailyOrchestrationOverride };
        return course;
    }

    async function setupWithCourse(course: Course, activeModuleFeatures: string[] = [MODULE_FEATURE_ATLAS, MODULE_FEATURE_ATLASLLM]): Promise<void> {
        const route = { data: of({ course }) } as any as ActivatedRoute;
        (Intl as any).supportedValuesOf = () => [validTimeZone];

        await TestBed.configureTestingModule({
            imports: [CourseUpdateComponent, ReactiveFormsModule, FormsModule, ImageCropperComponent],
            providers: [
                { provide: ActivatedRoute, useValue: route },
                LocalStorageService,
                SessionStorageService,
                { provide: AccountService, useClass: MockAccountService },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ProfileService, useClass: MockProfileService },
                { provide: Router, useClass: MockRouter },
                MockProvider(LoadImageService),
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        })
            .overrideComponent(CourseUpdateComponent, { remove: { imports: [ImageCropperModalComponent] }, add: { imports: [MockComponent(ImageCropperModalComponent)] } })
            .compileComponents();

        fixture = TestBed.createComponent(CourseUpdateComponent);
        comp = fixture.componentInstance;
        profileService = TestBed.inject(ProfileService);
        organizationService = TestBed.inject(OrganizationManagementService);

        const profileInfo = { activeProfiles: [], activeModuleFeatures } as unknown as ProfileInfo;
        vi.spyOn(profileService, 'getProfileInfo').mockReturnValue(profileInfo);
        vi.spyOn(organizationService, 'getOrganizationsByCourse').mockReturnValue(of([]));

        fixture.detectChanges();
        await Promise.resolve();
    }

    afterEach(() => {
        vi.restoreAllMocks();
        (Intl as any).supportedValuesOf = undefined;
    });

    it('should populate the auto-orchestration form controls from the course', async () => {
        await setupWithCourse(buildCourse(true, 600, 5));

        expect(comp.courseForm.get(['autoOrchestratorEnabled'])?.value).toBe(true);
        expect(comp.courseForm.get(['debounceWindowSecondsOverride'])?.value).toBe(600);
        expect(comp.courseForm.get(['maxDailyOrchestrationOverride'])?.value).toBe(5);
    });

    it('should default the kill switch to false and leave overrides empty when unset', async () => {
        await setupWithCourse(buildCourse(false));

        expect(comp.courseForm.get(['autoOrchestratorEnabled'])?.value).toBe(false);
        expect(comp.courseForm.get(['debounceWindowSecondsOverride'])?.value ?? undefined).toBeUndefined();
        expect(comp.courseForm.get(['maxDailyOrchestrationOverride'])?.value ?? undefined).toBeUndefined();
    });

    it('should reject override values below 1', async () => {
        await setupWithCourse(buildCourse(true, 600, 5));

        const debounceControl = comp.courseForm.get(['debounceWindowSecondsOverride']);
        debounceControl?.setValue(0);
        expect(debounceControl?.valid).toBe(false);

        debounceControl?.setValue(1);
        expect(debounceControl?.valid).toBe(true);
    });

    it('should keep the form savable when auto-orchestration is enabled with empty overrides', async () => {
        // Enabling the kill switch and leaving both overrides empty resolves to the global defaults;
        // this must not block Save. Build an otherwise-valid course so the overrides are the only variable.
        const course = buildCourse(true);
        course.maxComplaints = 3;
        course.maxTeamComplaints = 3;
        course.onlineCourse = false;
        course.enrollmentEnabled = false;
        course.startDate = dayjs().subtract(1, 'day');
        course.endDate = dayjs().add(30, 'day');
        course.semester = 'WS25/26';
        await setupWithCourse(course);

        expect(comp.courseForm.get(['autoOrchestratorEnabled'])?.value).toBe(true);
        expect(comp.courseForm.get(['debounceWindowSecondsOverride'])?.valid).toBe(true);
        expect(comp.courseForm.get(['maxDailyOrchestrationOverride'])?.valid).toBe(true);
        expect(comp.courseForm.valid).toBe(true);
    });

    /**
     * Mirrors what {@link CourseUpdateComponent#save} hands to the DTO mappers: the raw form value with the flat
     * auto-orchestration controls folded into the nested course configuration the mappers read. The folding itself is
     * covered by the save tests above; these cases pin the mapper end of the contract.
     */
    function formValueAsSubmittedCourse(): Course {
        const rawValue = comp.courseForm.getRawValue();
        const course = rawValue as Course;
        course.courseConfiguration = {
            autoOrchestratorEnabled: rawValue.autoOrchestratorEnabled ?? false,
            debounceWindowSecondsOverride: rawValue.debounceWindowSecondsOverride ?? undefined,
            maxDailyOrchestrationOverride: rawValue.maxDailyOrchestrationOverride ?? undefined,
        };
        return course;
    }

    it('should map the auto-orchestration fields into the update DTO', async () => {
        await setupWithCourse(buildCourse(true, 900, 3));
        const dto = toCourseUpdateDTO(formValueAsSubmittedCourse());

        expect(dto.autoOrchestratorEnabled).toBe(true);
        expect(dto.debounceWindowSecondsOverride).toBe(900);
        expect(dto.maxDailyOrchestrationOverride).toBe(3);
    });

    it('should map the auto-orchestration fields into the create DTO', async () => {
        // The create route posts through toCourseCreateDTO, so the settings must survive the very first save rather
        // than only taking effect after a subsequent edit.
        await setupWithCourse(buildCourse(true, 900, 3));
        const dto = toCourseCreateDTO(formValueAsSubmittedCourse());

        expect(dto.autoOrchestratorEnabled).toBe(true);
        expect(dto.debounceWindowSecondsOverride).toBe(900);
        expect(dto.maxDailyOrchestrationOverride).toBe(3);
    });

    it('should map empty overrides to undefined in the update DTO', async () => {
        await setupWithCourse(buildCourse(true));
        const dto = toCourseUpdateDTO(formValueAsSubmittedCourse());

        expect(dto.autoOrchestratorEnabled).toBe(true);
        expect(dto.debounceWindowSecondsOverride).toBeUndefined();
        expect(dto.maxDailyOrchestrationOverride).toBeUndefined();
    });

    it('should reset the hidden override inputs when auto-orchestration is turned off', async () => {
        await setupWithCourse(buildCourse(true, 600, 5));

        // Simulate the checkbox being unticked, then run the change handler the template wires up.
        comp.courseForm.controls['autoOrchestratorEnabled'].setValue(false);
        comp.changeAutoOrchestratorEnabled();

        expect(comp.courseForm.get(['debounceWindowSecondsOverride'])?.value ?? undefined).toBeUndefined();
        expect(comp.courseForm.get(['maxDailyOrchestrationOverride'])?.value ?? undefined).toBeUndefined();

        // getRawValue() (the snapshot saved to the server) must no longer carry the stale overrides.
        const dto = toCourseUpdateDTO(comp.courseForm.getRawValue() as Course);
        expect(dto.autoOrchestratorEnabled).toBe(false);
        expect(dto.debounceWindowSecondsOverride).toBeUndefined();
        expect(dto.maxDailyOrchestrationOverride).toBeUndefined();
    });

    it('should load the global orchestration defaults to back the override placeholders when auto orchestration is available', async () => {
        vi.spyOn(CompetencyOrchestrationApi.prototype, 'getDefaults').mockReturnValue(of({ debounceWindowSeconds: 1800, maxDailyOrchestrations: 10 }));
        await setupWithCourse(buildCourse(false));
        await Promise.resolve();

        expect(comp.debounceWindowSecondsDefault()).toBe(1800);
        expect(comp.maxDailyOrchestrationDefault()).toBe(10);
    });

    it('should request the global orchestration defaults and show them as the placeholders of the empty overrides', async () => {
        vi.mocked(CompetencyOrchestrationApi.prototype.getDefaults).mockRestore();
        await setupWithCourse(buildCourse(true));
        // The mock returns only the key, so the value that the instructor reads has to be added here.
        vi.spyOn(TestBed.inject(TranslateService), 'instant').mockImplementation((key, params) => (params ? `${key} ${JSON.stringify(params)}` : String(key)));

        const request = TestBed.inject(HttpTestingController).expectOne({ method: 'GET', url: '/api/atlas/orchestrator/defaults' });
        request.flush({ debounceWindowSeconds: 2700, maxDailyOrchestrations: 4 });
        await Promise.resolve();
        await Promise.resolve();
        fixture.detectChanges();

        const placeholder = (id: string) => (fixture.nativeElement.querySelector(id) as HTMLInputElement).placeholder;
        expect(placeholder('#field_debounceWindowSecondsOverride')).toBe('artemisApp.course.autoOrchestration.overridePlaceholderWithValue {"value":2700}');
        expect(placeholder('#field_maxDailyOrchestrationOverride')).toBe('artemisApp.course.autoOrchestration.overridePlaceholderWithValue {"value":4}');
    });

    it('should not ask for the orchestration defaults when Atlas is active but AtlasLLM is not', async () => {
        // CompetencyOrchestrationResource is not registered without AtlasLLM, so the request would fail on every
        // course-edit load and be swallowed by the best-effort catch, leaving no trace of why the page is slow.
        const getDefaultsSpy = vi.spyOn(CompetencyOrchestrationApi.prototype, 'getDefaults');
        await setupWithCourse(buildCourse(false), [MODULE_FEATURE_ATLAS]);
        await Promise.resolve();

        expect(getDefaultsSpy).not.toHaveBeenCalled();
        expect(comp.debounceWindowSecondsDefault()).toBeUndefined();
    });

    it('should hide the auto orchestration settings when Atlas is active but AtlasLLM is not', async () => {
        await setupWithCourse(buildCourse(false), [MODULE_FEATURE_ATLAS]);
        await Promise.resolve();

        // Administrators must not be offered settings for a pipeline this instance cannot run.
        expect(comp.atlasLLMEnabled()).toBe(false);
        expect(fixture.nativeElement.querySelector('#field_autoOrchestratorEnabled')).toBeNull();
    });
});
