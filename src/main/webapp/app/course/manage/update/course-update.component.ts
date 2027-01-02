import { CourseHomeWelcomeContextFormComponent } from './course-home-welcome-context-form.component';
import { InitialCommitAuthor, InitialCommitAuthorMode } from 'app/course/shared/entities/course-configuration.model';
import { CourseInitialCommitAuthorFormComponent, InitialCommitAuthorFormGroup, createInitialCommitAuthorFormGroup } from './course-initial-commit-author-form.component';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { CourseLinksComponent } from 'app/course/manage/course-links/course-links.component';
import { Component, DestroyRef, ElementRef, OnInit, computed, inject, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { AbstractControl, FormControl, FormGroup, ReactiveFormsModule, ValidatorFn, Validators } from '@angular/forms';
import { HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { AlertService, AlertType } from 'app/foundation/service/alert.service';
import { EMPTY, Observable, firstValueFrom, forkJoin, of, switchMap, tap } from 'rxjs';
import { regexValidator } from 'app/shared-ui/form/shortname-validator.directive';
import { integerValidator } from 'app/shared-ui/form/integer-validator.directive';
import { Course, CourseInformationSharingConfiguration, isCommunicationEnabled, isMessagingEnabled, unsetCourseIcon } from 'app/course/shared/entities/course.model';
import { CourseManagementService } from '../services/course-management.service';
import { ColorSelectorComponent } from 'app/shared-ui/color-selector/color-selector.component';
import { ARTEMIS_DEFAULT_COLOR, MODULE_FEATURE_ATLAS, MODULE_FEATURE_ATLASLLM, MODULE_FEATURE_LTI } from 'app/app.constants';
import { ImageComponent } from 'app/shared-ui/image/image.component';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import dayjs from 'dayjs/esm';
import { deepClone } from 'app/foundation/util/deep-clone.util';
import { ArtemisNavigationUtilService } from 'app/foundation/util/navigation.utils';
import { COURSE_SHORT_NAME_MAX_LENGTH, MAX_GRADING_POINTS, SHORT_NAME_PATTERN } from 'app/foundation/constants/input.constants';
import { Organization } from 'app/admin/organization-management/organization.model';
import { OrganizationManagementService } from 'app/admin/organization-management/organization-management.service';
import { OrganizationSelectorComponent } from 'app/admin/organization-selector/organization-selector.component';
import { TumAetUiAutoCompleteComponent, TumAetUiAutoCompleteSearchEvent } from '@tumaet/ui-angular/autocomplete';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiChipComponent } from '@tumaet/ui-angular/chip';
import { TumAetUiDatePickerComponent } from '@tumaet/ui-angular/date-picker';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiFormFieldComponent } from '@tumaet/ui-angular/form-field';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { faPen } from '@fortawesome/free-solid-svg-icons/faPen';
import { faPlus } from '@fortawesome/free-solid-svg-icons/faPlus';
import { faWandMagicSparkles } from '@fortawesome/free-solid-svg-icons/faWandMagicSparkles';
import { faTrash } from '@fortawesome/free-solid-svg-icons/faTrash';
import { base64StringToBlob } from 'app/foundation/util/blob-util';
import { ProgrammingLanguage } from 'app/programming/shared/entities/programming-exercise.model';
import { CourseAdminService } from 'app/course/manage/services/course-admin.service';
import { FeatureToggle, FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';
import { CompetencyOrchestrationApi } from 'app/openapi/api/competency-orchestration-api';
import { AccountService } from 'app/core/auth/account.service';
import { EventManager } from 'app/foundation/service/event-manager.service';
import { onError } from 'app/foundation/util/global.utils';
import { applySemesterToDates, getSemesters } from 'app/foundation/util/semester-utils';
import { ImageCropperModalComponent } from 'app/course/manage/image-cropper-modal/image-cropper-modal.component';
import { scrollToTopOfPage } from 'app/foundation/util/utils';
import { CourseStorageService } from 'app/course/manage/services/course-storage.service';
import { RepositoryReopenService } from 'app/programming/shared/services/repository-reopen.service';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { NgTemplateOutlet } from '@angular/common';
import { DatePickerControlDirective } from 'app/shared-ui/date-picker-control/date-picker-control.directive';
import { MarkdownEditorMonacoComponent } from 'app/editor/markdown-editor/monaco/markdown-editor-monaco.component';
import { FeatureToggleHideDirective } from 'app/foundation/feature-toggle/feature-toggle-hide.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { FeatureOverlayComponent } from 'app/shared-ui/components/feature-overlay/feature-overlay.component';
import { TemplateFileApi } from 'app/openapi/api/template-file-api';
import { CdkScrollable } from '@angular/cdk/scrolling';
import { ComponentCanDeactivate } from 'app/foundation/guard/can-deactivate.model';
import { ValidationReason } from 'app/exercise/shared/entities/exercise/exercise.model';
import { CourseTitleBarActionsDirective } from 'app/course/shared/directives/course-title-bar-actions.directive';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { FormFooterComponent } from 'app/shared-ui/form/form-footer/form-footer.component';
import { scrollToFormField, scrollToFormSection } from 'app/shared-ui/form/form-section/form-section-scroll';
import { FormSectionStatus } from 'app/shared-ui/form/form-section/form-section-status';
import { FormSectionComponent } from 'app/shared-ui/form/form-section/form-section.component';
import { FormSectionNavigationComponent } from 'app/shared-ui/form/form-section-navigation/form-section-navigation.component';
import { FormToggleComponent } from 'app/shared-ui/form/form-toggle/form-toggle.component';
import { PointsInputComponent } from 'app/shared-ui/tum-aet-ui-integration/points-input/points-input.component';

/** The sections of the form in page order. */
const SECTIONS = ['general', 'schedule', 'exercises', 'features', 'enrollment'] as const;
type CourseFormSection = (typeof SECTIONS)[number];

/** Something that keeps the course from being saved. The footer counts these and names the first one. */
export interface CourseFormIssue {
    section: CourseFormSection;
    /** Translation key of the label of the field that needs attention. */
    labelKey: string;
    /** Id of the element that receives the focus. Left out for a rule that belongs to no single field. */
    targetId?: string;
}

/**
 * The form controls whose own validators can block saving, in the order they appear on the page.
 * The rules spanning several dates are added in {@link CourseUpdateComponent}.
 */
const CONTROL_ISSUES: readonly (Required<CourseFormIssue> & { control: string })[] = [
    { section: 'general', control: 'title', labelKey: 'artemisApp.course.title', targetId: 'field_title' },
    { section: 'general', control: 'shortName', labelKey: 'artemisApp.course.form.fields.shortName', targetId: 'field_shortName' },
    { section: 'general', control: 'description', labelKey: 'artemisApp.course.form.fields.description', targetId: 'field_description' },
    { section: 'schedule', control: 'semester', labelKey: 'artemisApp.course.semester', targetId: 'semester' },
    { section: 'schedule', control: 'startDate', labelKey: 'artemisApp.course.startDate', targetId: 'field_startDate_input' },
    { section: 'schedule', control: 'endDate', labelKey: 'artemisApp.course.endDate', targetId: 'field_endDate_input' },
    { section: 'schedule', control: 'timeZone', labelKey: 'artemisApp.course.form.fields.timeZone', targetId: 'timeZone' },
    { section: 'exercises', control: 'maxPoints', labelKey: 'artemisApp.course.form.fields.maxPoints', targetId: 'field_maxPoints' },
    { section: 'exercises', control: 'accuracyOfScores', labelKey: 'artemisApp.course.form.fields.accuracyOfScores', targetId: 'field_accuracyOfScores' },
    { section: 'exercises', control: 'initialCommitAuthor.name', labelKey: 'artemisApp.course.initialCommitAuthor.name.label', targetId: 'initialCommitAuthorName' },
    { section: 'exercises', control: 'initialCommitAuthor.email', labelKey: 'artemisApp.course.initialCommitAuthor.email.label', targetId: 'initialCommitAuthorEmail' },
    { section: 'exercises', control: 'maxComplaints', labelKey: 'artemisApp.course.form.fields.maxComplaints', targetId: 'field_maxComplaints' },
    { section: 'exercises', control: 'maxTeamComplaints', labelKey: 'artemisApp.course.form.fields.maxTeamComplaints', targetId: 'field_maxTeamComplaints' },
    { section: 'exercises', control: 'maxComplaintTimeDays', labelKey: 'artemisApp.course.form.fields.maxComplaintTimeDays', targetId: 'field_maxComplaintTimeDays' },
    { section: 'exercises', control: 'maxComplaintTextLimit', labelKey: 'artemisApp.course.form.fields.maxComplaintTextLimit', targetId: 'field_maxComplaintTextLimit' },
    {
        section: 'exercises',
        control: 'maxComplaintResponseTextLimit',
        labelKey: 'artemisApp.course.form.fields.maxComplaintResponseTextLimit',
        targetId: 'field_maxComplaintResponseTextLimit',
    },
    {
        section: 'exercises',
        control: 'maxRequestMoreFeedbackTimeDays',
        labelKey: 'artemisApp.course.form.fields.maxRequestMoreFeedbackTimeDays',
        targetId: 'field_maxRequestMoreFeedbackTimeDays',
    },
    {
        section: 'features',
        control: 'debounceWindowSecondsOverride',
        labelKey: 'artemisApp.course.autoOrchestration.debounceWindowSecondsOverride.label',
        targetId: 'field_debounceWindowSecondsOverride',
    },
    {
        section: 'features',
        control: 'maxDailyOrchestrationOverride',
        labelKey: 'artemisApp.course.autoOrchestration.maxDailyOrchestrationOverride.label',
        targetId: 'field_maxDailyOrchestrationOverride',
    },
    { section: 'features', control: 'courseInformationSharingMessagingCodeOfConduct', labelKey: 'artemisApp.course.form.fields.codeOfConduct', targetId: 'field_codeOfConduct' },
    { section: 'enrollment', control: 'enrollmentStartDate', labelKey: 'artemisApp.course.form.fields.enrollmentStartDate', targetId: 'field_enrollmentStartDate_input' },
    { section: 'enrollment', control: 'enrollmentEndDate', labelKey: 'artemisApp.course.form.fields.enrollmentEndDate', targetId: 'field_enrollmentEndDate_input' },
    {
        section: 'enrollment',
        control: 'enrollmentConfirmationMessage',
        labelKey: 'artemisApp.course.form.fields.enrollmentConfirmationMessage',
        targetId: 'field_enrollmentConfirmationMessage',
    },
    { section: 'enrollment', control: 'unenrollmentEndDate', labelKey: 'artemisApp.course.form.fields.unenrollmentEndDate', targetId: 'field_unenrollmentEndDate_input' },
];

@Component({
    selector: 'jhi-course-update',
    templateUrl: './course-update.component.html',
    styleUrls: ['./course-update.component.css'],
    host: { '(window:beforeunload)': 'onBeforeUnload($event)' },
    imports: [
        CdkScrollable,
        CourseTitleBarActionsDirective,
        FormFooterComponent,
        FormSectionComponent,
        FormSectionNavigationComponent,
        FormToggleComponent,
        HelpIconComponent,
        ReactiveFormsModule,
        CourseLinksComponent,
        ImageComponent,
        FaIconComponent,
        TranslateDirective,
        ColorSelectorComponent,
        TumAetUiDatePickerComponent,
        DatePickerControlDirective,
        MarkdownEditorMonacoComponent,
        FeatureToggleHideDirective,
        NgTemplateOutlet,
        ArtemisTranslatePipe,
        FeatureOverlayComponent,
        RouterLink,
        TumAetUiDialogComponent,
        TumAetUiCheckboxComponent,
        TumAetUiTooltipDirective,
        TumAetUiButtonDirective,
        TumAetUiMessageComponent,
        TumAetUiChipComponent,
        TumAetUiAutoCompleteComponent,
        TumAetUiInputDirective,
        TumAetUiFormFieldComponent,
        TumAetUiSelectComponent,
        PointsInputComponent,
        ImageCropperModalComponent,
        OrganizationSelectorComponent,
        CourseHomeWelcomeContextFormComponent,
        CourseInitialCommitAuthorFormComponent,
    ],
})
export class CourseUpdateComponent implements OnInit, ComponentCanDeactivate {
    private readonly eventManager = inject(EventManager);
    private readonly courseManagementService = inject(CourseManagementService);
    private readonly courseAdminService = inject(CourseAdminService);
    private readonly repositoryReopenService = inject(RepositoryReopenService);
    private readonly activatedRoute = inject(ActivatedRoute);
    private readonly templateFileApi = inject(TemplateFileApi);
    private readonly alertService = inject(AlertService);
    private readonly profileService = inject(ProfileService);
    private readonly featureToggleService = inject(FeatureToggleService);
    private readonly organizationService = inject(OrganizationManagementService);
    private readonly navigationUtilService = inject(ArtemisNavigationUtilService);
    private readonly router = inject(Router);
    private readonly accountService = inject(AccountService);
    private readonly competencyOrchestrationApi = inject(CompetencyOrchestrationApi);
    private readonly destroyRef = inject(DestroyRef);
    private courseStorageService = inject(CourseStorageService);

    protected readonly ProgrammingLanguage = ProgrammingLanguage;
    protected readonly ARTEMIS_DEFAULT_COLOR = ARTEMIS_DEFAULT_COLOR;
    protected readonly COURSE_SHORT_NAME_MAX_LENGTH = COURSE_SHORT_NAME_MAX_LENGTH;
    protected readonly MAX_GRADING_POINTS = MAX_GRADING_POINTS;

    protected readonly faTrash = faTrash;
    protected readonly faWandMagicSparkles = faWandMagicSparkles;
    protected readonly faPen = faPen;
    protected readonly faPlus = faPlus;

    /** Options of the default programming language select, sorted like the previous native select; clearing it leaves the course without a default. */
    protected readonly programmingLanguageOptions = Object.values(ProgrammingLanguage).sort((a, b) => a.localeCompare(b));

    readonly fileInput = viewChild.required<ElementRef<HTMLInputElement>>('fileInput');
    readonly colorSelector = viewChild.required(ColorSelectorComponent);
    private readonly courseLinks = viewChild(CourseLinksComponent);

    timeZones: string[] = [];
    readonly filteredTimeZones = signal<string[]>([]);
    /** The latest time zone search, kept to refresh the suggestions once the server's list arrives. */
    private timeZoneQuery = '';
    /** The time zone the course was loaded with; a course keeps it once set, so the field is required from then on. */
    readonly originalTimeZone = signal<string | undefined>(undefined);

    /** The end date the course had when it was loaded, to notice whether saving moves it. */
    private originalEndDate?: dayjs.Dayjs;

    /** The browser's time zone, in which the course dates are entered. */
    protected readonly currentTimeZone = Intl.DateTimeFormat().resolvedOptions().timeZone;

    protected readonly studentWelcomeContext = new FormControl('', { nonNullable: true, validators: [Validators.maxLength(2000)] });

    /** Who authors the first commit of new programming exercises. Only a stored course has it: a new one starts with the exercise creator, the default. */
    protected readonly initialCommitAuthorGroup = signal<InitialCommitAuthorFormGroup | undefined>(undefined);

    courseForm!: FormGroup; // built in ngOnInit()
    // `course` is a deep object two-way bound via [(ngModel)]/[(markdown)]="course.X" in the template.
    // It is backed by a signal through a getter/setter facade so template reads stay reactive under zoneless,
    // while the template (and specs) keep reading/writing `course` and `course.X` unchanged. After deep
    // mutations performed outside a synchronous template event handler (e.g. in a subscribe/promise),
    // call commitCourse() to rebuild the reference so the signal fires.
    private readonly _course = signal<Course>(undefined!, { equal: () => false });
    get course(): Course {
        return this._course();
    }
    set course(value: Course) {
        this._course.set(value);
    }
    private commitCourse(): void {
        // No copy: `_course` is declared with `equal: () => false`, so re-setting the same reference emits. Copying the
        // course here would detach the nested associations (organizations, exercises, …) that are two-way bound into
        // child components, and it would do so on every keystroke in a date field.
        this._course.set(this._course());
    }
    readonly isSaving = signal<boolean>(undefined!);
    courseImageUploadFile?: File;
    readonly croppedImage = signal<string | undefined>(undefined);
    readonly complaintsEnabled = signal(true);
    readonly requestMoreFeedbackEnabled = signal(true);
    readonly courseOrganizations = signal<Organization[]>(undefined!);
    /** Controls visibility of the declarative organization-selector dialog. */
    readonly orgSelectorVisible = signal(false);
    /** Snapshot of the organization ids loaded from the server, used to diff add/remove on save. */
    private initialOrganizationIds = new Set<number>();
    readonly isAdmin = signal(false);
    readonly isAtLeastInstructor = signal(false);

    readonly communicationEnabled = signal(true);
    readonly messagingEnabled = signal(true);
    readonly athenaFeedbackEnabled = signal(false);
    readonly atlasEnabled = signal(false);
    /**
     * Whether autonomous orchestration exists on this instance. Separate from {@link atlasEnabled}, because Atlas
     * carries competencies and learning paths on its own: the orchestrator and its settings endpoint only exist where
     * a chat model is configured, so the settings below would otherwise be editable for a pipeline that cannot run.
     */
    readonly atlasLLMEnabled = signal(false);
    readonly ltiEnabled = signal(false);
    // Global auto-orchestration defaults, fetched when auto orchestration is available, shown as the override-field
    // placeholders so instructors see what an empty override resolves to. `undefined` until loaded
    // (or if the fetch fails) — the template falls back to a plain "Use default" label.
    readonly debounceWindowSecondsDefault = signal<number | undefined>(undefined);
    readonly maxDailyOrchestrationDefault = signal<number | undefined>(undefined);

    // Bound directly in the template, so it must be a signal for zoneless change detection to pick up the
    // ngOnInit assignment (the course, and therefore the semester list, is only known once ngOnInit runs).
    readonly semesters = signal<string[]>([]);

    private previousSemester?: string;

    /**
     * Bumped on every value, status and touched change of {@link courseForm}. The reactive form is not signal-based,
     * so this is what lets {@link issues} follow it.
     */
    private readonly formRevision = signal(0);

    /** Set by the first attempt to save, from then on every problem is shown, not just the ones in touched fields. */
    readonly submitAttempted = signal(false);

    /** Everything that currently keeps the course from being saved, in page order. */
    readonly issues = computed<CourseFormIssue[]>(() => {
        this.formRevision();
        this._course();
        return this.collectIssues();
    });

    /** The issues as the footer shows them. */
    protected readonly invalidReasons = computed<ValidationReason[]>(() => this.issues().map(toValidationReason));

    protected readonly sections = computed<FormSectionStatus[]>(() =>
        SECTIONS.map((section) => ({ title: sectionKey(section), valid: this.issues().every((issue) => issue.section !== section) })),
    );

    /** The settings that were loaded, or saved last, to tell whether the user changed any. */
    private readonly savedState = signal<string | undefined>(undefined);

    readonly hasUnsavedChanges = computed(() => {
        this.formRevision();
        if (this.savedState() === undefined) {
            return false;
        }
        const organizationIds = this.toOrganizationIdSet(this.courseOrganizations() ?? []);
        const organizationsChanged = organizationIds.size !== this.initialOrganizationIds.size || [...organizationIds].some((id) => !this.initialOrganizationIds.has(id));
        return this.currentState() !== this.savedState() || organizationsChanged || !!this.courseLinks()?.hasUnsavedChoice();
    });

    /** Live character count of the description control, for the inline counter. Bridged to reactive-form changes via formRevision. */
    readonly descriptionLength = computed(() => {
        this.formRevision();
        return this.courseForm.get('description')?.value?.length ?? 0;
    });

    // NOTE: These constants are used to define the maximum length of complaints and complaint responses.
    // This is the maximum value allowed in our database. These values must be the same as in Constants.java
    // Currently set to 65535 as this is the limit of TEXT
    readonly COMPLAINT_RESPONSE_TEXT_LIMIT = 65535;
    readonly COMPLAINT_TEXT_LIMIT = 65535;
    readonly COURSE_TITLE_LIMIT = 255;
    readonly COURSE_DESCRIPTION_LIMIT = 2000;
    readonly CODE_OF_CONDUCT_LIMIT = 10000;

    /**
     * Live source-length of the code-of-conduct markdown. Readback counts UTF-16 code units,
     * matching the server-side @Size(max = 10000) on CourseUpdateDTO so the client preview
     * and the server rejection never disagree.
     */
    readonly codeOfConductLength = computed(() => {
        this.formRevision();
        return (this.courseForm.get('courseInformationSharingMessagingCodeOfConduct')?.value as string | null | undefined)?.length ?? 0;
    });

    /**
     * Reference to the Code of Conduct markdown editor so {@link onSubmit} can flush its debounced textChanged
     * emission before the submit guard reads the form state.
     */
    private readonly codeOfConductEditor = viewChild<MarkdownEditorMonacoComponent>('codeOfConductEditor');

    ngOnInit() {
        this.timeZones = (Intl as typeof Intl & { supportedValuesOf(key: string): string[] }).supportedValuesOf('timeZone');
        this.isSaving.set(false);
        // create a new course, and only overwrite it if we fetch a course to edit
        this.course = new Course();
        this.activatedRoute.data.subscribe(({ course }) => {
            if (course) {
                // The management shell also uses the resolved course. Keep form edits local until Save.
                this.course = deepClone(course);
                this.croppedImage.set(course.courseIconPath);
                this.organizationService.getOrganizationsByCourse(course.id).subscribe((organizations) => {
                    this.initialOrganizationIds = this.toOrganizationIdSet(organizations);
                    this.courseOrganizations.set(organizations);
                });
                this.originalTimeZone.set(this.course.timeZone);
                this.originalEndDate = this.course.endDate;
                // complaints are only enabled when at least one complaint is allowed and the complaint duration is positive
                this.complaintsEnabled.set(
                    (this.course.maxComplaints! > 0 || this.course.maxTeamComplaints! > 0) &&
                        this.course.maxComplaintTimeDays! > 0 &&
                        this.course.maxComplaintTextLimit! > 0 &&
                        this.course.maxComplaintResponseTextLimit! > 0,
                );
                this.requestMoreFeedbackEnabled.set(this.course.maxRequestMoreFeedbackTimeDays! > 0);
            } else {
                this.templateFileApi.getCourseCodeOfConduct().subscribe({
                    next: (codeOfConduct) => {
                        if (codeOfConduct) {
                            const wasUnchanged = !this.hasUnsavedChanges();
                            this.course.courseInformationSharingMessagingCodeOfConduct = codeOfConduct;
                            this.commitCourse();
                            // Mirror the template content into the FormControl so the length counter and the
                            // Validators.maxLength check inspect the content the editor is actually showing.
                            this.courseForm.controls['courseInformationSharingMessagingCodeOfConduct'].setValue(codeOfConduct);
                            if (wasUnchanged) {
                                this.rememberSavedState();
                            }
                        }
                    },
                    error: (res: HttpErrorResponse) => onError(this.alertService, res),
                });
            }
        });

        this.atlasEnabled.set(this.profileService.isModuleFeatureActive(MODULE_FEATURE_ATLAS));
        this.atlasLLMEnabled.set(this.profileService.isModuleFeatureActive(MODULE_FEATURE_ATLASLLM));
        this.ltiEnabled.set(this.profileService.isModuleFeatureActive(MODULE_FEATURE_LTI));
        // Load the global auto-orchestration defaults to display as override placeholders. Best-effort:
        // if the feature toggle is off or the request fails, the placeholders stay on the plain
        // "Use default" label.
        if (this.atlasLLMEnabled()) {
            // Two gates, and both are needed. The endpoint lives on CompetencyOrchestrationResource, which is not
            // registered at all without AtlasLLM, so asking there would fail on every course-edit load and be
            // swallowed by the catch below. FeatureToggle.AtlasAgent then 403s when off, and hides the same controls.
            firstValueFrom(this.featureToggleService.getFeatureToggleActive(FeatureToggle.AtlasAgent))
                .then((atlasAgentActive) => {
                    if (!atlasAgentActive) {
                        return undefined;
                    }
                    return firstValueFrom(this.competencyOrchestrationApi.getDefaults()).then((defaults) => {
                        this.debounceWindowSecondsDefault.set(defaults.debounceWindowSeconds);
                        this.maxDailyOrchestrationDefault.set(defaults.maxDailyOrchestrations);
                    });
                })
                .catch(() => {
                    // Defaults are non-essential; leave the placeholders on the generic label.
                });
        }

        this.communicationEnabled.set(isCommunicationEnabled(this.course));
        this.messagingEnabled.set(isMessagingEnabled(this.course));
        this.athenaFeedbackEnabled.set(!!(this.course.athenaGradingFeedbackEnabled || this.course.athenaFormativeFeedbackEnabled));

        this.studentWelcomeContext.setValue(this.course.courseConfiguration?.studentWelcomeContext ?? '');
        this.initialCommitAuthorGroup.set(this.course.id ? createInitialCommitAuthorFormGroup(this.course.courseConfiguration?.initialCommitAuthor) : undefined);
        this.courseForm = new FormGroup(
            {
                id: new FormControl(this.course.id),
                title: new FormControl(this.course.title, {
                    validators: [Validators.required, Validators.maxLength(this.COURSE_TITLE_LIMIT)],
                    updateOn: 'blur',
                }),
                shortName: new FormControl(
                    { value: this.course.shortName, disabled: !!this.course.id },
                    {
                        validators: [Validators.required, Validators.minLength(3), Validators.maxLength(COURSE_SHORT_NAME_MAX_LENGTH), regexValidator(SHORT_NAME_PATTERN)],
                        updateOn: 'blur',
                    },
                ),
                description: new FormControl(this.course.description, {
                    validators: [Validators.maxLength(this.COURSE_DESCRIPTION_LIMIT)],
                }),
                studentWelcomeContext: this.studentWelcomeContext,
                courseInformationSharingMessagingCodeOfConduct: new FormControl(this.course.courseInformationSharingMessagingCodeOfConduct, {
                    validators: [Validators.maxLength(this.CODE_OF_CONDUCT_LIMIT)],
                }),
                startDate: new FormControl(this.course.startDate, { validators: [Validators.required] }),
                endDate: new FormControl(this.course.endDate, { validators: [Validators.required] }),
                semester: new FormControl(this.course.semester, { validators: [Validators.required] }),
                testCourse: new FormControl(this.course.testCourse),
                gradeRelevant: new FormControl(this.course.courseConfiguration?.gradeRelevant ?? true),
                dataRetentionHold: new FormControl(this.course.courseConfiguration?.dataRetentionHold ?? false),
                learningPathsEnabled: new FormControl(this.course.learningPathsEnabled),
                presentationAssessmentsEnabled: new FormControl(this.course.presentationAssessmentsEnabled ?? false),
                autoOrchestratorEnabled: new FormControl(this.course.courseConfiguration?.autoOrchestratorEnabled ?? false),
                // Seconds / daily run counts: reject fractional values in addition to the lower bound.
                debounceWindowSecondsOverride: new FormControl(this.course.courseConfiguration?.debounceWindowSecondsOverride, {
                    validators: [Validators.min(1), Validators.pattern(/^\d+$/)],
                }),
                maxDailyOrchestrationOverride: new FormControl(this.course.courseConfiguration?.maxDailyOrchestrationOverride, {
                    validators: [Validators.min(1), Validators.pattern(/^\d+$/)],
                }),
                onlineCourse: new FormControl(this.course.onlineCourse),
                maxPoints: new FormControl(this.course.maxPoints, {
                    validators: [Validators.min(1), Validators.max(MAX_GRADING_POINTS), integerValidator()],
                }),
                accuracyOfScores: new FormControl(this.course.accuracyOfScores, {
                    validators: [Validators.min(1)],
                }),
                defaultProgrammingLanguage: new FormControl(this.course.defaultProgrammingLanguage),
                maxComplaints: new FormControl(this.course.maxComplaints, {
                    validators: [Validators.required, Validators.min(0)],
                }),
                maxTeamComplaints: new FormControl(this.course.maxTeamComplaints, {
                    validators: [Validators.required, Validators.min(0)],
                }),
                maxComplaintTimeDays: new FormControl(this.course.maxComplaintTimeDays, {
                    validators: [Validators.required, Validators.min(0)],
                }),
                maxComplaintTextLimit: new FormControl(this.course.maxComplaintTextLimit, {
                    validators: [Validators.required, Validators.min(0), Validators.max(this.COMPLAINT_TEXT_LIMIT)],
                }),
                maxComplaintResponseTextLimit: new FormControl(this.course.maxComplaintResponseTextLimit, {
                    validators: [Validators.required, Validators.min(0), Validators.max(this.COMPLAINT_RESPONSE_TEXT_LIMIT)],
                }),
                maxRequestMoreFeedbackTimeDays: new FormControl(this.course.maxRequestMoreFeedbackTimeDays, {
                    validators: [Validators.required, Validators.min(0)],
                }),
                enrollmentEnabled: new FormControl(this.course.enrollmentEnabled),
                enrollmentStartDate: new FormControl(this.course.enrollmentStartDate),
                enrollmentEndDate: new FormControl(this.course.enrollmentEndDate),
                enrollmentConfirmationMessage: new FormControl(this.course.enrollmentConfirmationMessage, {
                    validators: [Validators.maxLength(2000)],
                }),
                unenrollmentEnabled: new FormControl(this.course.unenrollmentEnabled),
                unenrollmentEndDate: new FormControl(this.course.unenrollmentEndDate),
                color: new FormControl(this.course.color),
                courseIcon: new FormControl(this.course.courseIcon),
                timeZone: new FormControl(this.course.timeZone, { validators: [this.validTimeZoneValidator] }),
            },
            { validators: CourseValidator },
        );
        const initialCommitAuthorGroup = this.initialCommitAuthorGroup();
        if (initialCommitAuthorGroup) {
            this.courseForm.addControl('initialCommitAuthor', initialCommitAuthorGroup);
        }
        this.courseForm.events.pipe(takeUntilDestroyed(this.destroyRef)).subscribe(() => this.formRevision.update((revision) => revision + 1));
        // The form was replaced, so anything derived from the previous one is stale.
        this.formRevision.update((revision) => revision + 1);
        this.submitAttempted.set(false);

        this.semesters.set(getSemesters(this.course.semester));
        this.previousSemester = this.course.semester;
        this.courseForm.controls['semester'].valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((semester) => {
            this.applySemesterDateRange(semester ?? undefined);
        });

        // Sync form date control values back to this.course so that validation getters
        // (isValidDate, isValidEnrollmentPeriod, isValidUnenrollmentEndDate) reflect
        // the current form state and the Save button is properly enabled/disabled.
        const dateFields: (keyof Pick<Course, 'startDate' | 'endDate' | 'enrollmentStartDate' | 'enrollmentEndDate' | 'unenrollmentEndDate'>)[] = [
            'startDate',
            'endDate',
            'enrollmentStartDate',
            'enrollmentEndDate',
            'unenrollmentEndDate',
        ];
        for (const field of dateFields) {
            this.courseForm.controls[field].valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((value) => {
                this.course[field] = value;
                this.commitCourse();
            });
        }

        this.isAdmin.set(this.accountService.isAdmin());
        this.isAtLeastInstructor.set(this.accountService.isAtLeastInstructorInCourse(this.course));
        this.loadSupportedTimeZones();
        this.rememberSavedState();
    }

    canDeactivate(): boolean {
        return !this.hasUnsavedChanges();
    }

    /** Lets the browser ask before the page is closed or reloaded with unsaved changes. */
    protected onBeforeUnload(event: BeforeUnloadEvent): void {
        this.commitFocusedField();
        if (this.hasUnsavedChanges()) {
            event.preventDefault();
        }
    }

    /**
     * Title and short name only commit their value on blur, and pressing Enter submits while one of them still has the focus.
     * Leaving the field first commits what was typed, so it is neither reported missing, saved stale nor taken for unchanged.
     * Only text fields need this; the Save button keeps the focus, so it is still there after a failed save.
     */
    private commitFocusedField(): void {
        const active = document.activeElement;
        if (active instanceof HTMLInputElement || active instanceof HTMLTextAreaElement) {
            active.blur();
        }
    }

    private rememberSavedState(): void {
        this.savedState.set(this.currentState());
        // The saved organizations are no signal, so a save that changed nothing else has to be announced
        this.formRevision.update((revision) => revision + 1);
    }

    /** Everything the user can change, except for the organizations. An empty field is the same as a missing value, whatever its control uses for it. */
    private currentState(): string {
        const state = [this.courseForm.getRawValue(), this.communicationEnabled(), this.messagingEnabled(), this.croppedImage()];
        return JSON.stringify(state, (_key, value) => (value === null || value === '' || value === false ? undefined : value));
    }

    /**
     * Replaces the browser's time zones with the server's. The server interprets the course's time zone, and browsers
     * leave out names it accepts, such as `UTC` or `Europe/Kyiv`. Until the list arrives, or if it cannot be loaded, the
     * browser's list stays in use: every name in it is one the server accepts too.
     */
    private loadSupportedTimeZones(): void {
        this.courseManagementService
            .getSupportedTimeZones()
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (timeZones) => {
                    this.timeZones = timeZones;
                    this.courseForm.controls['timeZone'].updateValueAndValidity();
                    // A search made before the list arrived showed only the browser's matches.
                    this.filterTimeZones();
                },
                error: () => {
                    // The browser's list is a working, if shorter, fallback, and the server still checks the time zone on save.
                },
            });
    }

    onTimeZoneSearch(event: TumAetUiAutoCompleteSearchEvent): void {
        this.timeZoneQuery = event.query;
        this.filterTimeZones();
    }

    private filterTimeZones(): void {
        const term = this.timeZoneQuery;
        this.filteredTimeZones.set(term.length < 3 ? [] : this.timeZones.filter((tz) => tz.toLowerCase().includes(term.toLowerCase())));
    }

    /**
     * Accepts the time zones the server supports. The server keeps a course's time zone once one is set, so it cannot be
     * cleared again, and a stored time zone the server no longer knows stays valid as long as it is kept.
     */
    private readonly validTimeZoneValidator: ValidatorFn = (control: AbstractControl) => {
        const value = control.value;
        if (!value) {
            return this.originalTimeZone() ? { timeZoneRequired: true } : null;
        }
        return value === this.originalTimeZone() || this.timeZones.includes(value) ? null : { invalidTimeZone: true };
    };

    get timeZoneChanged() {
        const originalTimeZone = this.originalTimeZone();
        return this.course?.id && originalTimeZone && originalTimeZone !== this.courseForm.value.timeZone;
    }

    /**
     * Returns to previous state (same as back button in the browser)
     * Returns to the detail page if there is no previous state, and we edited an existing course
     * Returns to the overview page if there is no previous state, and we created a new course
     */
    previousState() {
        if (this.course.id) {
            this.navigationUtilService.navigateBackWithOptional(['course-management'], this.course.id.toString());
        } else {
            this.navigationUtilService.navigateBackWithOptional(['courses'], undefined);
        }
    }

    /** Saves the course, unless a save is running or something keeps it from being saved. */
    onSubmit() {
        if (!this.isSaving() && this.checkBeforeSave().length === 0) {
            this.save();
        }
    }

    /**
     * Commits what is still being typed and checks the form. While something keeps the course from being saved, it reveals every problem and
     * moves the focus to the first one, so pressing Save always answers with what is missing.
     */
    protected readonly checkBeforeSave = (): ValidationReason[] => {
        this.commitFocusedField();
        // The Code of Conduct markdown editor debounces its textChanged emission by 200 ms. Pressing Save inside that
        // window would otherwise let issues() and save() read the pre-edit value and persist stale content. Flush the
        // pending edit synchronously so both see the current text.
        this.codeOfConductEditor()?.flushPendingTextChange();
        const firstIssue = this.issues()[0];
        if (firstIssue) {
            this.submitAttempted.set(true);
            this.courseForm.markAllAsTouched();
            if (!firstIssue.targetId || !scrollToFormField(firstIssue.targetId)) {
                scrollToFormSection(sectionKey(firstIssue.section));
            }
        }
        return this.invalidReasons();
    };

    /**
     * Whether the given control should show its error: once it was edited or left, or after an attempt to save.
     * @param controlName the name of the control in {@link courseForm}
     */
    showError(controlName: string): boolean {
        const control = this.courseForm.get(controlName);
        return !!control?.invalid && (control.touched || control.dirty || this.submitAttempted());
    }

    /**
     * Whether a required date is missing. Text the picker cannot parse also leaves the control empty, but the picker
     * explains that case itself, so it does not count as missing here.
     * @param controlName the name of the date control in {@link courseForm}
     */
    showDateMissing(controlName: 'startDate' | 'endDate'): boolean {
        const control = this.courseForm.get(controlName);
        return this.showError(controlName) && !!control?.hasError('required') && !control.hasError('invalidDate');
    }

    private collectIssues(): CourseFormIssue[] {
        if (!this.courseForm) {
            return [];
        }
        // The date rules span several fields, so each is reported on the field its inline message is shown at.
        const crossFieldIssues: Record<string, boolean> = {
            startDate: this.isDateOrderInvalid,
            enrollmentStartDate: !this.isValidEnrollmentPeriod,
            unenrollmentEndDate: !this.isValidUnenrollmentEndDate,
        };
        const issues: CourseFormIssue[] = CONTROL_ISSUES.filter(({ control }) => this.courseForm.get(control)?.invalid || crossFieldIssues[control]);
        // Keep the footer truthful when a rule without a field of its own fails, such as the group-level validator.
        if (issues.length === 0 && (this.courseForm.invalid || !this.isValidConfiguration)) {
            issues.push({ section: 'enrollment', labelKey: 'artemisApp.course.form.invalidForm' });
        }
        return issues;
    }

    /** The identity belongs to the custom mode only; the other modes send none, so the server stores none of a person's data. */
    private toInitialCommitAuthor(value: { mode: InitialCommitAuthorMode; name: string; email: string }): InitialCommitAuthor {
        const custom = value.mode === InitialCommitAuthorMode.CUSTOM;
        return { mode: value.mode, name: custom ? value.name.trim() : undefined, email: custom ? value.email.trim() : undefined };
    }

    /**
     * Save the changes on a course
     * This function is called by pressing save after creating or editing a course
     */
    save() {
        this.isSaving.set(true);
        let file = undefined;
        const croppedImage = this.croppedImage();
        if (this.courseImageUploadFile && croppedImage) {
            const base64Data = croppedImage.replace('data:image/png;base64,', '');
            file = base64StringToBlob(base64Data, 'image/*');
        }

        const rawValue = this.courseForm.getRawValue();
        const course = rawValue as Course;
        // An emptied time zone field holds an empty string, which is not a time zone; the course then has none.
        course.timeZone = rawValue.timeZone || undefined;
        // NOTE: prevent overriding this value accidentally
        // TODO: move presentationScore to gradingScale to avoid this
        course.presentationScore = this.course.presentationScore;

        // Map the flat data-privacy and auto-orchestration form controls into the nested course configuration expected by
        // the update DTO mapper.
        course.courseConfiguration = {
            id: this.course.courseConfiguration?.id,
            gradeRelevant: rawValue.gradeRelevant ?? true,
            studentWelcomeContext: rawValue.studentWelcomeContext,
            initialCommitAuthor: this.initialCommitAuthorGroup() ? this.toInitialCommitAuthor(rawValue.initialCommitAuthor) : undefined,
            dataRetentionHold: rawValue.dataRetentionHold ?? false,
            autoOrchestratorEnabled: rawValue.autoOrchestratorEnabled ?? false,
            debounceWindowSecondsOverride: rawValue.debounceWindowSecondsOverride ?? undefined,
            maxDailyOrchestrationOverride: rawValue.maxDailyOrchestrationOverride ?? undefined,
        };

        if (this.communicationEnabled() && this.messagingEnabled()) {
            course.courseInformationSharingConfiguration = CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING;
        } else if (this.communicationEnabled()) {
            course.courseInformationSharingConfiguration = CourseInformationSharingConfiguration.COMMUNICATION_ONLY;
        } else {
            course.courseInformationSharingConfiguration = CourseInformationSharingConfiguration.DISABLED;
        }

        if (!course.enrollmentEnabled) {
            course.enrollmentConfirmationMessage = undefined;
        }

        const courseId = this.course.id;
        if (courseId !== undefined) {
            // A later end date can make archived repositories writable again, so they are restored before the date is saved.
            const endDateChanged = !!course.endDate && !course.endDate.isSame(this.originalEndDate);
            const readyToSave = endDateChanged ? this.repositoryReopenService.prepareCourseEnd(courseId, course.endDate, this.destroyRef) : of(true);
            readyToSave
                .pipe(
                    switchMap((ready) => {
                        if (!ready) {
                            // The instructor declined to restore the repositories, so nothing is saved.
                            this.isSaving.set(false);
                            return EMPTY;
                        }
                        return this.courseManagementService.update(courseId, course, file);
                    }),
                )
                .subscribe({
                    next: (response) => this.completeSave(response.body?.id, response.body ?? undefined),
                    error: (res: HttpErrorResponse) => this.onSaveError(res),
                });
        } else {
            this.courseAdminService.create(course, file).subscribe({
                next: (response) => this.completeSave(response.body?.id),
                error: (res: HttpErrorResponse) => this.onSaveError(res),
            });
        }
    }

    openColorSelector(event: MouseEvent) {
        this.colorSelector().openColorSelector(event);
    }

    onSelectedColor(selectedColor: string) {
        this.courseForm.patchValue({ color: selectedColor });
    }

    /**
     * Action on successful course creation or edit.
     * Organization assignments are persisted via dedicated admin endpoints (the course payloads
     * intentionally do not carry organizations), so the diff is synced here before finalizing.
     * @param courseId the id of the saved course
     * @param updatedCourse the course the update endpoint returned; absent after a create, which returns only the id
     */
    private completeSave(courseId: number | undefined, updatedCourse?: Course) {
        if (courseId !== undefined && this.isAdmin()) {
            this.syncCourseOrganizations(courseId).subscribe({
                next: () => this.finalizeSave(courseId, updatedCourse),
                error: (res: HttpErrorResponse) => this.onSaveError(res),
            });
        } else {
            this.finalizeSave(courseId, updatedCourse);
        }
    }

    /**
     * Persists the difference between the initially loaded organizations and the current selection by
     * calling the dedicated admin endpoints. Completes once all add/remove requests have finished.
     * Each request updates the initial snapshot on success, so a retry after a partial failure only
     * re-issues the operations that did not yet succeed.
     * @param courseId the id of the saved course
     */
    private syncCourseOrganizations(courseId: number): Observable<HttpResponse<void>[]> {
        const currentOrganizationIds = this.toOrganizationIdSet(this.courseOrganizations() ?? []);

        const requests: Observable<HttpResponse<void>>[] = [];
        currentOrganizationIds.forEach((organizationId) => {
            if (!this.initialOrganizationIds.has(organizationId)) {
                requests.push(this.organizationService.addCourseToOrganization(organizationId, courseId).pipe(tap(() => this.initialOrganizationIds.add(organizationId))));
            }
        });
        this.initialOrganizationIds.forEach((organizationId) => {
            if (!currentOrganizationIds.has(organizationId)) {
                requests.push(this.organizationService.removeCourseFromOrganization(organizationId, courseId).pipe(tap(() => this.initialOrganizationIds.delete(organizationId))));
            }
        });

        return requests.length > 0 ? forkJoin(requests) : of([]);
    }

    /**
     * Collects the ids of the given organizations into a set, skipping any without an id.
     * @param organizations the organizations to collect the ids from
     */
    private toOrganizationIdSet(organizations: Organization[]): Set<number> {
        return new Set(organizations.map((organization) => organization.id).filter((id): id is number => id !== undefined));
    }

    /**
     * Broadcasts the modification, updates the local course store when the server returned the course,
     * and navigates to the course.
     */
    private finalizeSave(courseId: number | undefined, updatedCourse?: Course) {
        this.rememberSavedState();

        this.eventManager.broadcast({
            name: 'courseModification',
            content: 'Changed a course',
        });
        this.courseStorageService.updateCourse(updatedCourse);

        const courseLinks = this.courseLinks();
        if (!courseLinks?.hasUnsavedChoice()) {
            this.leaveAfterSave(courseId);
            return;
        }
        courseLinks.save((saved) => {
            if (saved) {
                this.leaveAfterSave(courseId);
            } else {
                // The server refuses, for example, courses of different series. The page stays open, so the user can choose another course
                this.isSaving.set(false);
            }
        });
    }

    private leaveAfterSave(courseId: number | undefined): void {
        this.isSaving.set(false);
        void this.router.navigate(['course-management', courseId?.toString()]);
        scrollToTopOfPage();
    }

    /**
     * @function set course icon
     * @param event {object} Event object which contains the uploaded file
     */
    setCourseImage(event: Event): void {
        const element = event.currentTarget as HTMLInputElement;
        if (element.files && element.files.length > 0) {
            this.courseImageUploadFile = element.files[0];
            this.openCropper();
        }
        element.value = '';
    }

    /**
     * Action on unsuccessful course creation or edit
     * @param error The error for providing feedback
     */
    private onSaveError(error: HttpErrorResponse) {
        if (error.error?.errorKey === 'timeZoneCannotBeRemoved') {
            // The server skips its own alert for this error, and its title is English only: another instructor set the time zone after this form was loaded
            this.alertService.addAlert({ type: AlertType.DANGER, message: 'error.timeZoneCannotBeRemoved' });
            this.isSaving.set(false);
            window.scrollTo(0, 0);
            return;
        }
        const errorMessage = error.error ? error.error.title : error.headers?.get('x-artemisapp-alert');
        if (errorMessage) {
            this.alertService.addAlert({
                type: AlertType.DANGER,
                message: errorMessage,
                disableTranslation: true,
            });
        }

        this.isSaving.set(false);
        window.scrollTo(0, 0);
    }

    get shortName() {
        return this.courseForm.get('shortName')!;
    }

    /**
     * Enable or disable online course
     */
    changeOnlineCourse() {
        this.course.onlineCourse = !this.course.onlineCourse;
        // Students of an online course come from another platform, so they cannot enroll themselves
        if (this.course.onlineCourse && this.course.enrollmentEnabled) {
            this.changeEnrollmentEnabled();
        }
        this.courseForm.controls['onlineCourse'].setValue(this.course.onlineCourse);
    }
    /**
     * Enable or disable student course enrollment
     */
    changeEnrollmentEnabled() {
        this.course.enrollmentEnabled = !this.course.enrollmentEnabled;
        if (this.course.enrollmentEnabled) {
            // online course cannot be activated if enrollment enabled is set
            this.course.onlineCourse = false;
            this.courseForm.controls['onlineCourse'].setValue(false);
            if (!this.course.enrollmentStartDate) {
                this.course.enrollmentStartDate = this.course.startDate;
                // Note: the valueChanges subscription in ngOnInit also syncs this back to this.course
                this.courseForm.controls['enrollmentStartDate'].setValue(this.course.startDate);
            }
            if (!this.course.enrollmentEndDate) {
                // default unenrollment end date would be set as course end date (when enabled)
                // therefore default enrollment end date should be before unenrollment end date to be valid
                const defaultEnrollmentEndDate = this.course.endDate?.subtract(1, 'minute');
                this.course.enrollmentEndDate = defaultEnrollmentEndDate;
                // Note: the valueChanges subscription in ngOnInit also syncs this back to this.course
                this.courseForm.controls['enrollmentEndDate'].setValue(defaultEnrollmentEndDate);
            }
        } else {
            // Reset both controls even when the course holds no date: text the picker could not parse leaves the
            // course date empty but the control invalid, and once the picker is hidden nothing would clear that
            // error again, so the hidden field would keep blocking the save. Resetting runs while the picker still
            // exists, which also resets its own parse state.
            this.course.enrollmentStartDate = undefined;
            this.course.enrollmentEndDate = undefined;
            // Note: the valueChanges subscription in ngOnInit also syncs these back to this.course
            this.courseForm.controls['enrollmentStartDate'].setValue(undefined);
            this.courseForm.controls['enrollmentEndDate'].setValue(undefined);
            if (this.course.unenrollmentEnabled) {
                this.changeUnenrollmentEnabled();
            }
        }
        this.courseForm.controls['enrollmentEnabled'].setValue(this.course.enrollmentEnabled);
    }

    /**
     * Enable or disable student course unenrollment
     */
    changeUnenrollmentEnabled() {
        this.course.unenrollmentEnabled = !this.course.unenrollmentEnabled;
        this.courseForm.controls['unenrollmentEnabled'].setValue(this.course.unenrollmentEnabled);
        if (this.course.unenrollmentEnabled && !this.course.unenrollmentEndDate) {
            this.course.unenrollmentEndDate = this.course.endDate;
            // Note: the valueChanges subscription in ngOnInit also syncs this back to this.course
            this.courseForm.controls['unenrollmentEndDate'].setValue(this.course.unenrollmentEndDate);
        } else if (!this.course.unenrollmentEnabled) {
            // Reset even without a date, for the same reason as the enrollment dates in changeEnrollmentEnabled.
            this.course.unenrollmentEndDate = undefined;
            // Note: the valueChanges subscription in ngOnInit also syncs this back to this.course
            this.courseForm.controls['unenrollmentEndDate'].setValue(undefined);
        }
    }

    /**
     * Enable or disable complaints
     */
    changeComplaintsEnabled() {
        if (!this.complaintsEnabled()) {
            this.complaintsEnabled.set(true);
            this.courseForm.controls['maxComplaints'].setValue(3);
            this.courseForm.controls['maxTeamComplaints'].setValue(3);
            this.courseForm.controls['maxComplaintTimeDays'].setValue(7);
            this.courseForm.controls['maxComplaintTextLimit'].setValue(2000);
            this.courseForm.controls['maxComplaintResponseTextLimit'].setValue(2000);
        } else {
            this.complaintsEnabled.set(false);
            this.courseForm.controls['maxComplaints'].setValue(0);
            this.courseForm.controls['maxTeamComplaints'].setValue(0);
            this.courseForm.controls['maxComplaintTimeDays'].setValue(0);
            this.courseForm.controls['maxComplaintTextLimit'].setValue(2000);
            this.courseForm.controls['maxComplaintResponseTextLimit'].setValue(2000);
        }
    }

    /**
     * Enable or disable complaints
     */
    changeRequestMoreFeedbackEnabled() {
        if (!this.requestMoreFeedbackEnabled()) {
            this.requestMoreFeedbackEnabled.set(true);
            this.courseForm.controls['maxRequestMoreFeedbackTimeDays'].setValue(7);
        } else {
            this.requestMoreFeedbackEnabled.set(false);
            this.courseForm.controls['maxRequestMoreFeedbackTimeDays'].setValue(0);
        }
    }

    /**
     * Enable or disable test course
     */
    changeTestCourseEnabled() {
        this.course.testCourse = !this.course.testCourse;
    }

    /**
     * Switches a feature that is nothing but a value of the form.
     * @param controlName the name of the control in {@link courseForm}
     * @param enabled whether the feature is on
     */
    protected setFeature(controlName: 'learningPathsEnabled' | 'presentationAssessmentsEnabled' | 'autoOrchestratorEnabled', enabled: boolean) {
        this.courseForm.controls[controlName].setValue(enabled);
    }

    /**
     * Reset the per-course override inputs when auto-orchestration is turned off. The override fields
     * are hidden by an @if on the toggle, so without this they would retain stale values that
     * getRawValue() would still carry into the update DTO. Clearing them keeps the saved config in
     * sync with what the instructor can see.
     */
    changeAutoOrchestratorEnabled() {
        if (!this.courseForm.controls['autoOrchestratorEnabled'].value) {
            this.courseForm.controls['debounceWindowSecondsOverride'].setValue(undefined);
            this.courseForm.controls['maxDailyOrchestrationOverride'].setValue(undefined);
        }
    }

    /**
     * Opens the organizations modal used to select an organization to add
     */
    openOrganizationsModal() {
        this.orgSelectorVisible.set(true);
    }

    /**
     * Adds the organization chosen in the selector dialog to the course.
     * @param organization the organization selected in the dialog
     */
    onOrgSelected(organization: Organization) {
        this.courseOrganizations.set([...(this.courseOrganizations() ?? []), organization]);
    }

    /**
     * Removes an organization from the course
     * @param organization to remove
     */
    removeOrganizationFromCourse(organization: Organization) {
        this.courseOrganizations.set(this.courseOrganizations().filter((o) => o.id !== organization.id));
    }

    /**
     * Updates enrollmentConfirmationMessage on markdown change
     * @param message new enrollmentConfirmationMessage
     */
    updateEnrollmentConfirmationMessage(message: string) {
        this.courseForm.controls['enrollmentConfirmationMessage'].setValue(message);
    }

    /**
     * Updates courseInformationSharingMessagingCodeOfConduct on markdown change
     * @param message new courseInformationSharingMessagingCodeOfConduct
     */
    updateCourseInformationSharingMessagingCodeOfConduct(message: string) {
        const control = this.courseForm.controls['courseInformationSharingMessagingCodeOfConduct'];
        control.setValue(message);
        // markdownChange only fires on genuine user edits (never on the programmatic [(markdown)] load), so marking the
        // control dirty here lets showError reveal the length error and aria-invalid while typing, not only after a save attempt.
        control.markAsDirty();
    }

    /**
     * Returns whether the dates are valid or not. Both dates are mandatory, so a missing one is invalid.
     * @return true if the dates are valid
     */
    get isValidDate(): boolean {
        if (this.atLeastOneDateNotExisting()) {
            return false;
        }
        return dayjs(this.course.startDate).isBefore(this.course.endDate);
    }

    /**
     * Whether both dates are set but in the wrong order. Kept separate from a missing date, which the date picker
     * reports itself through its required-field message.
     *
     * @return true when both dates exist and the start date is not before the end date
     */
    get isDateOrderInvalid(): boolean {
        return !this.atLeastOneDateNotExisting() && !dayjs(this.course.startDate).isBefore(this.course.endDate);
    }

    /**
     * Returns whether the enrollment start and end dates are valid
     * @return true if the dates are valid
     */
    get isValidEnrollmentPeriod(): boolean {
        // allow instructors to set enrollment dates later
        if (!this.course.enrollmentStartDate || !this.course.enrollmentEndDate) {
            return true;
        }

        // enrollment period requires a valid start and end date of the course
        if (!this.isValidDate) {
            return false;
        }

        return dayjs(this.course.enrollmentStartDate).isBefore(this.course.enrollmentEndDate) && !dayjs(this.course.enrollmentEndDate).isAfter(this.course.endDate);
    }

    /**
     * Returns whether the unenrollment end date is valid or not
     * @return true if the date is valid
     */
    get isValidUnenrollmentEndDate(): boolean {
        // allow instructors to set unenrollment end date later
        if (!this.course.unenrollmentEndDate) {
            return true;
        }

        // course enrollment period is required to configure unenrollment end date
        if (!this.course.enrollmentStartDate || !this.course.enrollmentEndDate || !this.isValidEnrollmentPeriod) {
            return false;
        }

        return !dayjs(this.course.unenrollmentEndDate).isBefore(this.course.enrollmentEndDate) && !dayjs(this.course.unenrollmentEndDate).isAfter(this.course.endDate);
    }

    /**
     * Auxiliary method checking if at least one date is not set or simply deleted by the user
     */
    private atLeastOneDateNotExisting(): boolean {
        // we need to take into account that the date is only deleted by the user, which leads to a invalid state of the date
        return !this.course.startDate || !this.course.endDate || !this.course.startDate.isValid() || !this.course.endDate.isValid();
    }

    /**
     * Applies the date range of the newly selected semester to the start and end date controls, unless the user has
     * picked a date by hand. Once a date is set by hand, later semester changes leave it alone, so editing an
     * existing course never discards its real dates.
     *
     * @param semester the newly selected semester
     */
    private applySemesterDateRange(semester: string | undefined): void {
        const { startDate, endDate } = applySemesterToDates(
            semester,
            this.previousSemester,
            this.courseForm.controls['startDate'].value,
            this.courseForm.controls['endDate'].value,
        );
        this.previousSemester = semester;
        this.courseForm.controls['startDate'].setValue(startDate);
        this.courseForm.controls['endDate'].setValue(endDate);
    }

    get isValidConfiguration(): boolean {
        return this.isValidDate && this.isValidEnrollmentPeriod && this.isValidUnenrollmentEndDate;
    }

    /**
     * Deletes the course icon
     */
    deleteCourseIcon() {
        unsetCourseIcon(this.course);
        this.croppedImage.set(undefined);
        this.courseForm.controls['courseIcon'].setValue(undefined);
    }

    protected readonly FeatureToggle = FeatureToggle;

    triggerFileInput() {
        this.fileInput().nativeElement.click();
    }

    /** File the cropper dialog is working on; the dialog is shown while it is set. */
    readonly imageToCrop = signal<File | undefined>(undefined);

    openCropper(): void {
        this.imageToCrop.set(this.courseImageUploadFile);
    }

    onImageCropped(croppedImage: string): void {
        this.imageToCrop.set(undefined);
        this.croppedImage.set(croppedImage);
    }

    /**
     * Enable or disable communication
     */
    async changeCommunicationEnabled() {
        if (this.communicationEnabled() && !this.course.courseInformationSharingMessagingCodeOfConduct) {
            try {
                const codeOfConduct = await firstValueFrom(this.templateFileApi.getCourseCodeOfConduct());
                if (codeOfConduct) {
                    this.course.courseInformationSharingMessagingCodeOfConduct = codeOfConduct;
                    this.commitCourse();
                    this.courseForm.controls['courseInformationSharingMessagingCodeOfConduct'].setValue(codeOfConduct);
                }
            } catch (err) {
                onError(this.alertService, err);
            }
        }

        if (this.communicationEnabled()) {
            this.disableMessaging();
        }
    }

    disableMessaging() {
        this.messagingEnabled.set(false);
    }
}

/** The translation key of the title of a section, which is also the id of its heading. */
function sectionKey(section: CourseFormSection): string {
    return `artemisApp.course.form.sections.${section}`;
}

function toValidationReason({ labelKey, targetId }: CourseFormIssue): ValidationReason {
    return { translateKey: labelKey, translateValues: {}, field: targetId ? { labelKey, elementId: targetId } : undefined };
}

const CourseValidator: ValidatorFn = (control: AbstractControl) => {
    const formGroup = control as FormGroup;
    const onlineCourse = formGroup.controls['onlineCourse'].value;
    const enrollmentEnabled = formGroup.controls['enrollmentEnabled'].value;
    // it cannot be the case that both values are true
    return onlineCourse != undefined && enrollmentEnabled != undefined && !(onlineCourse && enrollmentEnabled) ? null : { range: true };
};
