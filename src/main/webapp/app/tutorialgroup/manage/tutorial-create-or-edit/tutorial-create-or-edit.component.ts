import { Component, computed, effect, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { CdkScrollable } from '@angular/cdk/scrolling';
import { ActivatedRoute, Router } from '@angular/router';
import { TutorialGroupDetailData, TutorialGroupTutor } from 'app/tutorialgroup/shared/entities/tutorial-group.model';
import { TutorialEditLanguagesInputComponent } from 'app/tutorialgroup/manage/tutorial-edit-languages-input/tutorial-edit-languages-input.component';
import dayjs from 'dayjs/esm';
import { TumAetUiConfirmDialogComponent, TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { TumAetUiDatePickerComponent } from '@tumaet/ui-angular/date-picker';
import { TumAetUiFormFieldComponent } from '@tumaet/ui-angular/form-field';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiInputNumberComponent } from '@tumaet/ui-angular/input-number';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { TumAetUiToggleSwitchComponent } from '@tumaet/ui-angular/toggle-switch';
import { CourseTitleBarTitleDirective } from 'app/course/shared/directives/course-title-bar-title.directive';
import { ValidationReason } from 'app/exercise/shared/entities/exercise/exercise.model';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TranslateService } from '@ngx-translate/core';
import { AlertService } from 'app/foundation/service/alert.service';
import { Validation, ValidationStatus } from 'app/foundation/util/validation';
import { FormFooterComponent } from 'app/shared-ui/form/form-footer/form-footer.component';
import { FormSectionNavigationComponent } from 'app/shared-ui/form/form-section-navigation/form-section-navigation.component';
import { FormSectionStatus, formSectionKey } from 'app/shared-ui/form/form-section/form-section-status';
import { FormSectionComponent } from 'app/shared-ui/form/form-section/form-section.component';
import { TutorialGroupApi } from 'app/openapi/api/tutorial-group-api';
import { CreateOrUpdateTutorialGroupRequest } from 'app/openapi/model/create-or-update-tutorial-group-request';
import { TutorialGroupSchedule } from 'app/openapi/model/tutorial-group-schedule';

enum Mode {
    ONLINE = 'Online',
    OFFLINE = 'Offline',
}

export interface CreateTutorialGroupEvent {
    courseId: number;
    createTutorialGroupDTO: CreateOrUpdateTutorialGroupRequest;
}

export interface UpdateTutorialGroupEvent {
    courseId: number;
    tutorialGroupId: number;
    updateTutorialGroupDTO: CreateOrUpdateTutorialGroupRequest;
}

@Component({
    selector: 'jhi-tutorial-edit',
    imports: [
        CdkScrollable,
        CourseTitleBarTitleDirective,
        FormFooterComponent,
        FormSectionComponent,
        FormSectionNavigationComponent,
        FormsModule,
        TumAetUiDatePickerComponent,
        TumAetUiFormFieldComponent,
        TumAetUiInputDirective,
        TumAetUiSelectComponent,
        TutorialEditLanguagesInputComponent,
        TumAetUiInputNumberComponent,
        TumAetUiToggleSwitchComponent,
        TumAetUiConfirmDialogComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
    ],
    providers: [TumAetUiConfirmationService],
    templateUrl: './tutorial-create-or-edit.component.html',
})
export class TutorialCreateOrEditComponent {
    private confirmationService = inject(TumAetUiConfirmationService);
    private tutorialGroupApiService = inject(TutorialGroupApi);
    private translateService = inject(TranslateService);
    private alertService = inject(AlertService);
    private router = inject(Router);
    private activatedRoute = inject(ActivatedRoute);

    private readonly titleRegex = /^[A-Za-z0-9][A-Za-z0-9: -]*$/;
    protected readonly ValidationStatus = ValidationStatus;
    protected readonly generalSectionKey = formSectionKey('general');
    protected readonly sessionScheduleSectionKey = 'artemisApp.pages.createOrEditTutorialGroup.sessionSchedule';
    /** The title of the page and the text of the save button while a group is created. */
    protected readonly createKey = 'artemisApp.pages.createOrEditTutorialGroup.title.create';

    courseId = input.required<number>();
    tutors = input.required<TutorialGroupTutor[]>();
    tutorialGroup = input<TutorialGroupDetailData>();
    schedule = input<TutorialGroupSchedule>();
    isSaving = input(false);

    title = signal('');
    titleValidationResult = computed<Validation>(() => this.computeTitleValidation());
    titleInputTouched = signal(false);
    selectedTutorId = signal<number | undefined>(undefined);
    tutorValidationResult = computed<Validation>(() => this.computeTutorValidation());
    alreadyUsedLanguages = signal<string[]>([]);
    selectedLanguage = signal<string>('');
    languageValidationResult = signal<Validation>({ status: ValidationStatus.VALID });
    modes = Object.values(Mode);
    selectedMode = signal<Mode>(Mode.OFFLINE);
    campus = signal('');
    campusValidationResult = computed<Validation>(() => this.computeCampusValidation());
    capacity = signal<number | undefined>(undefined);
    additionalInformation = signal('');
    additionalInformationValidationResult = computed<Validation>(() => this.computeAdditionalInformationValidation());

    // The session schedule is behind a toggle: off by default, and when on the schedule fields below are shown and
    // all four required.
    configureSessionPlan = signal(false);
    firstSessionStart = signal<dayjs.Dayjs | undefined>(undefined);
    firstSessionStartInputTouched = signal(false);
    // The picker keeps its last committed value when the text is unparseable, so track that validity separately.
    firstSessionStartInputValid = signal(true);
    firstSessionStartValidationResult = computed<Validation>(() => this.computeFirstSessionStartValidation());
    firstSessionEnd = signal<dayjs.Dayjs | undefined>(undefined);
    firstSessionEndInputTouched = signal(false);
    firstSessionEndInputValid = signal(true);
    firstSessionEndValidationResult = computed<Validation>(() => this.computeFirstSessionEndValidation());
    repetitionFrequency = signal<number>(1);
    tutorialPeriodEnd = signal<dayjs.Dayjs | undefined>(undefined);
    tutorialPeriodEndInputTouched = signal(false);
    tutorialPeriodEndInputValid = signal(true);
    tutorialPeriodEndValidationResult = computed<Validation>(() => this.computeTeachingPeriodEndValidation());
    location = signal('');
    locationInputTouched = signal(false);
    locationValidationResult = computed<Validation>(() => this.computeLocationValidation());
    scheduleChangeOverwritesSessions = computed<boolean>(() => this.computeIfScheduleChangeOverwritesSessions());

    onUpdate = output<UpdateTutorialGroupEvent>();
    onCreate = output<CreateTutorialGroupEvent>();
    private generalInvalidReasons = computed<ValidationReason[]>(() => [
        ...this.toReasons(this.titleValidationResult(), 'title', 'title-input'),
        ...this.toReasons(this.tutorValidationResult(), 'tutor', 'tutor-input'),
        ...this.toReasons(this.languageValidationResult(), 'language', 'tutorial-edit-language-input'),
        ...this.toReasons(this.campusValidationResult(), 'campus', 'campus-input'),
        ...this.toReasons(this.additionalInformationValidationResult(), 'additionalInformation', 'additional-information-input'),
    ]);
    private sessionScheduleInvalidReasons = computed<ValidationReason[]>(() => {
        if (!this.configureSessionPlan()) {
            return [];
        }
        return [
            ...this.toReasons(this.firstSessionStartValidationResult(), 'firstSessionStart', 'first-session-start-input'),
            ...this.toReasons(this.firstSessionEndValidationResult(), 'firstSessionEnd', 'first-session-end-input'),
            ...this.toReasons(this.tutorialPeriodEndValidationResult(), 'tutorialPeriodEnd', 'tutorial-period-end-input'),
            ...this.toReasons(this.locationValidationResult(), 'location', 'location-input'),
        ];
    });
    // What the user has to correct before saving, in the order of the page. The footer names the first field and jumps to it.
    invalidReasons = computed<ValidationReason[]>(() => [...this.generalInvalidReasons(), ...this.sessionScheduleInvalidReasons()]);
    formSections = computed<FormSectionStatus[]>(() => [
        { title: this.generalSectionKey, valid: !this.generalInvalidReasons().length },
        { title: this.sessionScheduleSectionKey, valid: !this.sessionScheduleInvalidReasons().length, empty: !this.configureSessionPlan() },
    ]);
    isEditMode = computed<boolean>(() => this.tutorialGroup() !== undefined);

    constructor() {
        effect(() => {
            const tutorialGroup = this.tutorialGroup();
            this.title.set(tutorialGroup?.title ?? '');
            this.selectedTutorId.set(tutorialGroup?.tutorId);
            this.selectedLanguage.set(tutorialGroup?.language ?? '');
            this.selectedMode.set(tutorialGroup?.isOnline ? Mode.ONLINE : Mode.OFFLINE);
            this.campus.set(tutorialGroup?.campus ?? '');
            this.capacity.set(tutorialGroup?.capacity);
            this.additionalInformation.set(tutorialGroup?.additionalInformation ?? '');
            this.titleInputTouched.set(false);
        });
        effect(() => {
            const schedule = this.schedule();
            this.firstSessionStart.set(schedule ? dayjs(schedule.firstSessionStart) : undefined);
            this.firstSessionEnd.set(schedule ? dayjs(schedule.firstSessionEnd) : undefined);
            this.repetitionFrequency.set(schedule?.repetitionFrequency ?? 1);
            this.tutorialPeriodEnd.set(schedule ? dayjs(schedule.tutorialPeriodEnd) : undefined);
            this.location.set(schedule?.location ?? '');
            this.configureSessionPlan.set(!!schedule);
            this.firstSessionStartInputTouched.set(false);
            this.firstSessionEndInputTouched.set(false);
            this.tutorialPeriodEndInputTouched.set(false);
            this.locationInputTouched.set(false);
            this.firstSessionStartInputValid.set(true);
            this.firstSessionEndInputValid.set(true);
            this.tutorialPeriodEndInputValid.set(true);
        });
        effect(() => {
            this.tutorialGroupApiService.getUniqueLanguageValues(this.courseId()).subscribe({
                next: (languages) => {
                    this.alreadyUsedLanguages.set(languages);
                },
                error: () => {
                    this.alertService.addErrorAlert('artemisApp.pages.createOrEditTutorialGroup.networkError.fetchLanguages');
                },
            });
        });
    }

    save() {
        // The footer only saves a valid form, so there is a tutor; reading it here narrows the type for the request.
        const tutorId = this.selectedTutorId();
        if (tutorId === undefined) {
            return;
        }
        const courseId = this.courseId();
        const request = this.assembleCreateOrUpdateTutorialGroupRequest(tutorId);
        const tutorialGroup = this.tutorialGroup();
        if (tutorialGroup) {
            const tutorialGroupId = tutorialGroup.id;
            if (!tutorialGroupId) return;
            // The update replaces the tutor and schedule, which another editor may have changed since we loaded the form.
            if (!this.hasChanges(tutorialGroup)) {
                void this.router.navigate(['/course-management', courseId, 'tutorial-groups']);
                return;
            }
            if (this.scheduleChangeOverwritesSessions()) {
                this.confirmScheduleChangingSave(courseId, tutorialGroupId, request);
            } else {
                this.onUpdate.emit({ courseId: courseId, tutorialGroupId: tutorialGroupId, updateTutorialGroupDTO: request });
            }
        } else {
            this.onCreate.emit({ courseId: courseId, createTutorialGroupDTO: request });
        }
    }

    protected cancel() {
        void this.router.navigate(['..'], { relativeTo: this.activatedRoute });
    }

    private hasChanges(group: TutorialGroupDetailData): boolean {
        return (
            this.title() !== group.title ||
            this.selectedTutorId() !== group.tutorId ||
            this.selectedLanguage() !== group.language ||
            (this.selectedMode() === Mode.ONLINE) !== group.isOnline ||
            this.campus() !== (group.campus ?? '') ||
            this.capacity() !== group.capacity ||
            this.additionalInformation() !== (group.additionalInformation ?? '') ||
            this.configureSessionPlan() !== !!this.schedule() ||
            this.scheduleChangeOverwritesSessions()
        );
    }

    private confirmScheduleChangingSave(courseId: number, tutorialGroupId: number, updateTutorialGroupRequest: CreateOrUpdateTutorialGroupRequest) {
        this.confirmationService.confirm({
            header: this.translateService.instant('artemisApp.pages.createOrEditTutorialGroup.confirmSaveDialog.header'),
            message: this.translateService.instant('artemisApp.pages.createOrEditTutorialGroup.confirmSaveDialog.message'),
            acceptLabel: this.translateService.instant('artemisApp.pages.createOrEditTutorialGroup.confirmSaveDialog.acceptButtonLabel'),
            rejectLabel: this.translateService.instant('entity.action.cancel'),
            acceptSeverity: 'danger',
            rejectSeverity: 'secondary',
            accept: () => this.onUpdate.emit({ courseId, tutorialGroupId, updateTutorialGroupDTO: updateTutorialGroupRequest }),
        });
    }

    private assembleCreateOrUpdateTutorialGroupRequest(tutorId: number): CreateOrUpdateTutorialGroupRequest {
        return {
            title: this.title().trim(),
            tutorId: tutorId,
            language: this.selectedLanguage().trim(),
            isOnline: this.selectedMode() === Mode.ONLINE,
            campus: this.campus().trim() || undefined,
            capacity: this.capacity(),
            additionalInformation: this.additionalInformation().trim() || undefined,
            tutorialGroupSchedule: this.buildSchedule(),
        };
    }

    // Undefined unless the schedule toggle is on and all dates are set.
    private buildSchedule(): TutorialGroupSchedule | undefined {
        const firstSessionStart = this.firstSessionStart();
        const firstSessionEnd = this.firstSessionEnd();
        const tutorialPeriodEnd = this.tutorialPeriodEnd();
        if (!this.configureSessionPlan() || !firstSessionStart || !firstSessionEnd || !tutorialPeriodEnd) {
            return undefined;
        }
        const original = this.schedule();
        return {
            firstSessionStart: this.serializeUnchangedOrFormatted(firstSessionStart, original?.firstSessionStart),
            firstSessionEnd: this.serializeUnchangedOrFormatted(firstSessionEnd, original?.firstSessionEnd),
            repetitionFrequency: this.repetitionFrequency(),
            tutorialPeriodEnd: tutorialPeriodEnd.format('YYYY-MM-DD'),
            location: this.location(),
        };
    }

    // Keep the server's exact date-time string when the field has not changed, so a round-trip never rewrites it. Reformatting a
    // value whose local time falls in a DST gap would otherwise normalize it to a different hour and silently move the sessions.
    private serializeUnchangedOrFormatted(value: dayjs.Dayjs, original: string | undefined): string {
        if (original !== undefined && dayjs(original).valueOf() === value.valueOf()) {
            return original;
        }
        return value.format('YYYY-MM-DDTHH:mm:ss');
    }

    private computeTitleValidation(): Validation {
        const title = this.title();
        if (!title.match(this.titleRegex)) {
            return {
                status: ValidationStatus.INVALID,
                message: 'artemisApp.pages.createOrEditTutorialGroup.validationError.titleContent',
            };
        }
        const trimmedTitle = title.trim();
        if (trimmedTitle.length > 19) {
            return {
                status: ValidationStatus.INVALID,
                message: 'artemisApp.pages.createOrEditTutorialGroup.validationError.titleLength',
            };
        }
        return {
            status: ValidationStatus.VALID,
        };
    }

    private computeTutorValidation(): Validation {
        const selectedTutorId = this.selectedTutorId();
        if (selectedTutorId) return { status: ValidationStatus.VALID };
        return {
            status: ValidationStatus.INVALID,
            message: 'artemisApp.pages.createOrEditTutorialGroup.validationError.tutorRequired',
        };
    }

    private computeCampusValidation(): Validation {
        const trimmedCampus = this.campus().trim();
        if (trimmedCampus && trimmedCampus.length > 255) {
            return {
                status: ValidationStatus.INVALID,
                message: 'artemisApp.pages.createOrEditTutorialGroup.validationError.campusLength',
            };
        }
        return { status: ValidationStatus.VALID };
    }

    private computeAdditionalInformationValidation(): Validation {
        const trimmedAdditionalInformation = this.additionalInformation().trim();
        if (trimmedAdditionalInformation && trimmedAdditionalInformation.length > 255) {
            return {
                status: ValidationStatus.INVALID,
                message: 'artemisApp.pages.createOrEditTutorialGroup.validationError.additionalInformationLength',
            };
        }
        return { status: ValidationStatus.VALID };
    }

    private computeFirstSessionStartValidation(): Validation {
        if (!this.firstSessionStartInputValid()) {
            return {
                status: ValidationStatus.INVALID,
                message: 'artemisApp.pages.createOrEditTutorialGroup.validationError.firstSessionStartInvalid',
            };
        }
        return this.firstSessionStart()
            ? { status: ValidationStatus.VALID }
            : {
                  status: ValidationStatus.INVALID,
                  message: 'artemisApp.pages.createOrEditTutorialGroup.validationError.firstSessionStartRequired',
              };
    }

    private computeFirstSessionEndValidation(): Validation {
        if (!this.firstSessionEndInputValid()) {
            return {
                status: ValidationStatus.INVALID,
                message: 'artemisApp.pages.createOrEditTutorialGroup.validationError.firstSessionEndInvalid',
            };
        }
        const firstSessionEnd = this.firstSessionEnd();
        if (!firstSessionEnd) {
            return {
                status: ValidationStatus.INVALID,
                message: 'artemisApp.pages.createOrEditTutorialGroup.validationError.firstSessionEndRequired',
            };
        }
        const firstSessionStart = this.firstSessionStart();
        if (firstSessionStart && !firstSessionEnd.isAfter(firstSessionStart)) {
            return {
                status: ValidationStatus.INVALID,
                message: 'artemisApp.pages.createOrEditTutorialGroup.validationError.firstSessionEndNotAfterStart',
            };
        }
        if (firstSessionStart && !firstSessionStart.isSame(firstSessionEnd, 'day')) {
            return {
                status: ValidationStatus.INVALID,
                message: 'artemisApp.pages.createOrEditTutorialGroup.validationError.firstSessionEndNotOnSameDayAsStart',
            };
        }
        return { status: ValidationStatus.VALID };
    }

    private computeTeachingPeriodEndValidation(): Validation {
        if (!this.tutorialPeriodEndInputValid()) {
            return {
                status: ValidationStatus.INVALID,
                message: 'artemisApp.pages.createOrEditTutorialGroup.validationError.tutorialPeriodEndInvalid',
            };
        }
        const teachingPeriodEnd = this.tutorialPeriodEnd();
        if (!teachingPeriodEnd) {
            return {
                status: ValidationStatus.INVALID,
                message: 'artemisApp.pages.createOrEditTutorialGroup.validationError.teachingPeriodRequired',
            };
        }
        const firstSessionStart = this.firstSessionStart();
        if (firstSessionStart && !teachingPeriodEnd.isAfter(firstSessionStart)) {
            return {
                status: ValidationStatus.INVALID,
                message: 'artemisApp.pages.createOrEditTutorialGroup.validationError.teachingPeriodNotAfterFirstSessionStart',
            };
        }
        if (firstSessionStart && teachingPeriodEnd.isAfter(firstSessionStart.add(2, 'year'))) {
            return {
                status: ValidationStatus.INVALID,
                message: 'artemisApp.pages.createOrEditTutorialGroup.validationError.teachingPeriodMoreThanTwoYearsAfterFirstSessionStart',
            };
        }
        const firstSessionEnd = this.firstSessionEnd();
        if (firstSessionEnd && !teachingPeriodEnd.isAfter(firstSessionEnd)) {
            return {
                status: ValidationStatus.INVALID,
                message: 'artemisApp.pages.createOrEditTutorialGroup.validationError.teachingPeriodNotAfterFirstSessionEnd',
            };
        }
        return { status: ValidationStatus.VALID };
    }

    private computeLocationValidation(): Validation {
        const trimmedLocation = this.location().trim();
        if (!trimmedLocation) {
            return {
                status: ValidationStatus.INVALID,
                message: 'artemisApp.pages.createOrEditTutorialGroup.validationError.locationRequired',
            };
        }
        if (trimmedLocation.length > 255) {
            return {
                status: ValidationStatus.INVALID,
                message: 'artemisApp.pages.createOrEditTutorialGroup.validationError.locationLength',
            };
        }
        return { status: ValidationStatus.VALID };
    }

    // Compare instants, not formatted strings: the server serializes LocalDateTime without trailing zero seconds
    // (e.g. 10:15, not 10:15:00), so a formatted comparison would always differ and warn on every edit.
    private scheduleFieldsChanged(schedule: TutorialGroupSchedule): boolean {
        const firstSessionStartChanged = this.firstSessionStart()?.valueOf() !== dayjs(schedule.firstSessionStart).valueOf();
        const firstSessionEndChanged = this.firstSessionEnd()?.valueOf() !== dayjs(schedule.firstSessionEnd).valueOf();
        const repetitionFrequencyChanged = this.repetitionFrequency() !== schedule.repetitionFrequency;
        const tutorialPeriodEndChanged = this.tutorialPeriodEnd()?.valueOf() !== dayjs(schedule.tutorialPeriodEnd).valueOf();
        const locationChanged = this.location() !== schedule.location;
        return firstSessionStartChanged || firstSessionEndChanged || repetitionFrequencyChanged || tutorialPeriodEndChanged || locationChanged;
    }

    private computeIfScheduleChangeOverwritesSessions(): boolean {
        const schedule = this.schedule();
        if (!schedule) return false;
        if (!this.configureSessionPlan()) return true;
        return this.scheduleFieldsChanged(schedule);
    }

    private toReasons(validation: Validation, label: string, elementId: string): ValidationReason[] {
        if (validation.status !== ValidationStatus.INVALID || !validation.message) {
            return [];
        }
        const field = { labelKey: `artemisApp.pages.createOrEditTutorialGroup.inputLabel.${label}`, elementId };
        return [{ translateKey: validation.message, translateValues: {}, field }];
    }
}
