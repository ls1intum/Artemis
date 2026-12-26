import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { CdkScrollable } from '@angular/cdk/scrolling';
import { FormControl, FormGroup, FormsModule, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { SystemNotification, SystemNotificationType } from 'app/admin/system-notification-management/system-notification.model';
import dayjs from 'dayjs/esm';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { DatePickerControlDirective } from 'app/shared-ui/date-picker-control/date-picker-control.directive';
import { AdminSystemNotificationService } from 'app/core/notification/system-notification/admin-system-notification.service';
import { AdminTitleBarTitleDirective } from 'app/admin/shared/admin-title-bar-title.directive';
import { cloneWith, deepClone } from 'app/foundation/util/deep-clone.util';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiDatePickerComponent } from '@tumaet/ui-angular/date-picker';
import { TumAetUiFormFieldComponent } from '@tumaet/ui-angular/form-field';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { FormFooterComponent } from 'app/shared-ui/form/form-footer/form-footer.component';
import { FormSectionComponent } from 'app/shared-ui/form/form-section/form-section.component';
import { formSectionKey } from 'app/shared-ui/form/form-section/form-section-status';
import { ValidationField, ValidationReason } from 'app/exercise/shared/entities/exercise/exercise.model';

/**
 * Form structure for system notification editing.
 * Note: FormControl values can be null when initialized with undefined.
 */
interface SystemNotificationForm {
    id: FormControl<number | null | undefined>;
    title: FormControl<string | null | undefined>;
    text: FormControl<string | null | undefined>;
    type: FormControl<SystemNotification['type'] | null | undefined>;
    notificationDate: FormControl<dayjs.Dayjs | null | undefined>;
    expireDate: FormControl<dayjs.Dayjs | null | undefined>;
}

/** The controls that can keep the notification from being saved, in the order of the form. */
const VALIDATED_FIELDS: readonly (ValidationField & { control: keyof SystemNotificationForm })[] = [
    { control: 'title', labelKey: 'artemisApp.systemNotification.title', elementId: 'title' },
    { control: 'type', labelKey: 'artemisApp.systemNotification.type', elementId: 'type' },
    { control: 'text', labelKey: 'artemisApp.systemNotification.text', elementId: 'text' },
    { control: 'notificationDate', labelKey: 'artemisApp.systemNotification.notificationDate', elementId: 'notificationDate' },
    { control: 'expireDate', labelKey: 'artemisApp.systemNotification.expireDate', elementId: 'expireDate' },
];

/**
 * Component for creating and updating system notifications.
 * Provides a form with validation for notification properties.
 */
@Component({
    selector: 'jhi-system-notification-management-update',
    templateUrl: './system-notification-management-update.component.html',
    imports: [
        FormsModule,
        ReactiveFormsModule,
        TranslateDirective,
        TumAetUiDatePickerComponent,
        DatePickerControlDirective,
        AdminTitleBarTitleDirective,
        ArtemisTranslatePipe,
        CdkScrollable,
        FormFooterComponent,
        FormSectionComponent,
        TumAetUiFormFieldComponent,
        TumAetUiCheckboxComponent,
        TumAetUiInputDirective,
        TumAetUiSelectComponent,
        TumAetUiMessageComponent,
    ],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SystemNotificationManagementUpdateComponent implements OnInit {
    private readonly systemNotificationService = inject(AdminSystemNotificationService);
    private readonly route = inject(ActivatedRoute);
    private readonly router = inject(Router);

    /** The notification being edited */
    private notification = new SystemNotification();

    /** Whether the form is currently being submitted */
    readonly isSaving = signal(false);

    /** Whether to send maintenance email to instructors when creating */
    readonly sendMaintenanceEmail = signal(false);

    /** Number of instructors who would receive the maintenance email */
    readonly recipientCount = signal<number | undefined>(undefined);

    /** Available notification types for the dropdown */
    protected readonly systemNotificationTypes = [
        { name: 'INFO', value: SystemNotificationType.INFO },
        { name: 'WARNING', value: SystemNotificationType.WARNING },
    ];

    /** The reactive form for editing notification properties */
    readonly form = new FormGroup<SystemNotificationForm>(
        {
            id: new FormControl<number | undefined>(undefined),
            title: new FormControl<string | undefined>(undefined, [Validators.required, Validators.minLength(1), Validators.maxLength(255)]),
            text: new FormControl<string | undefined>(undefined, [Validators.maxLength(2000)]),
            type: new FormControl<SystemNotification['type'] | undefined>(undefined, [Validators.required]),
            notificationDate: new FormControl<dayjs.Dayjs | undefined>(undefined, [Validators.required]),
            expireDate: new FormControl<dayjs.Dayjs | undefined>(undefined, [Validators.required]),
        },
        { validators: this.validateDates.bind(this) },
    );

    protected readonly titleControl = this.form.controls.title;
    protected readonly textControl = this.form.controls.text;
    protected readonly expireDateControl = this.form.controls.expireDate;

    protected readonly generalSectionKey = formSectionKey('general');
    protected readonly scheduleSectionKey = formSectionKey('schedule');
    protected readonly currentTimeZone = Intl.DateTimeFormat().resolvedOptions().timeZone;

    private readonly formEvent = toSignal(this.form.events);

    /** The fields that keep the notification from being saved, for the footer. */
    protected readonly invalidReasons = computed<ValidationReason[]>(() => {
        this.formEvent();
        return VALIDATED_FIELDS.filter(({ control }) => this.form.controls[control].invalid).map((field) => ({ translateKey: field.labelKey, translateValues: {}, field }));
    });

    /**
     * Loads notification from route data and initializes the form.
     */
    ngOnInit(): void {
        this.route.parent!.data.subscribe(({ notification }) => {
            if (notification) {
                this.notification = notification;
                this.form.patchValue({
                    id: this.notification.id,
                    title: this.notification.title,
                    text: this.notification.text,
                    type: this.notification.type,
                    notificationDate: this.notification.notificationDate,
                    expireDate: this.notification.expireDate,
                });
            } else {
                this.loadRecipientCount();
            }
        });
    }

    /**
     * Loads the count of instructors who would receive the maintenance email.
     */
    private loadRecipientCount(): void {
        this.systemNotificationService.getMaintenanceRecipientsCount().subscribe({
            next: (count) => this.recipientCount.set(count),
            error: () => this.recipientCount.set(undefined),
        });
    }

    /**
     * Validates that the expire date is after the notification date. The error is set on the expire date, which the form then marks.
     */
    private validateDates(): null {
        const notificationDate = this.form?.controls.notificationDate.value;
        const expireDateControl = this.form?.controls.expireDate;
        const expireDate = expireDateControl?.value;

        if (notificationDate && expireDate && !expireDate.isAfter(notificationDate)) {
            expireDateControl.setErrors(cloneWith(expireDateControl.errors ?? {}, { expireMustBeAfterNotification: true }));
        } else if (expireDateControl?.hasError('expireMustBeAfterNotification')) {
            // Keep the other errors: the picker holds its last valid date while the typed text is not a date.
            const errors = deepClone(expireDateControl.errors!);
            delete errors['expireMustBeAfterNotification'];
            expireDateControl.setErrors(Object.keys(errors).length ? errors : null);
        }
        return null;
    }

    /**
     * Navigates back to the system notifications overview.
     */
    goToOverview(): void {
        void this.router.navigate(['admin', 'system-notification-management']);
    }

    /**
     * Saves the notification (creates new or updates existing).
     * Navigates to overview on success.
     */
    save(): void {
        this.isSaving.set(true);
        const formValues = this.form.getRawValue();
        const toSave: SystemNotification = cloneWith(this.notification, {
            id: formValues.id ?? undefined,
            title: formValues.title ?? undefined,
            text: formValues.text ?? undefined,
            type: formValues.type ?? undefined,
            notificationDate: formValues.notificationDate ?? undefined,
            expireDate: formValues.expireDate ?? undefined,
        });

        const saveOperation = this.notification.id ? this.systemNotificationService.update(toSave) : this.systemNotificationService.create(toSave, this.sendMaintenanceEmail());

        saveOperation.subscribe({
            next: () => this.onSaveSuccess(),
            error: () => this.onSaveError(),
        });
    }

    /**
     * Handles successful save by resetting state and navigating to overview.
     */
    private onSaveSuccess(): void {
        this.isSaving.set(false);
        this.goToOverview();
    }

    /**
     * Handles save error by resetting the saving state.
     */
    private onSaveError(): void {
        this.isSaving.set(false);
    }
}
