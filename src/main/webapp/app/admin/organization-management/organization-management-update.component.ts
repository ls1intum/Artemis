import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { CdkScrollable } from '@angular/cdk/scrolling';
import { ActivatedRoute } from '@angular/router';
import { Organization } from 'app/admin/organization-management/organization.model';
import { OrganizationManagementService } from 'app/admin/organization-management/organization-management.service';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { TumAetUiFormFieldComponent } from '@tumaet/ui-angular/form-field';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { CustomPatternValidatorDirective } from 'app/foundation/validators/custom-pattern-validator.directive';
import { AdminTitleBarTitleDirective } from 'app/admin/shared/admin-title-bar-title.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { FormFooterComponent } from 'app/shared-ui/form/form-footer/form-footer.component';
import { FormSectionComponent } from 'app/shared-ui/form/form-section/form-section.component';
import { formSectionKey } from 'app/shared-ui/form/form-section/form-section-status';
import { ValidationField, ValidationReason } from 'app/exercise/shared/entities/exercise/exercise.model';

const NAME_MAX_LENGTH = 100;
const SHORT_NAME_MAX_LENGTH = 50;

/** The controls that can keep the organization from being saved, in the order of the form. */
const VALIDATED_FIELDS: readonly (ValidationField & { control: string })[] = [
    { control: 'name', labelKey: 'artemisApp.organizationManagement.name', elementId: 'name' },
    { control: 'shortName', labelKey: 'artemisApp.organizationManagement.shortName', elementId: 'shortName' },
    { control: 'emailPattern', labelKey: 'artemisApp.organizationManagement.emailPattern', elementId: 'emailPattern' },
];

/**
 * Admin component for creating and updating organizations.
 */
@Component({
    selector: 'jhi-organization-management-update',
    templateUrl: './organization-management-update.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [
        ReactiveFormsModule,
        CdkScrollable,
        FormFooterComponent,
        FormSectionComponent,
        TumAetUiFormFieldComponent,
        TumAetUiInputDirective,
        TumAetUiMessageComponent,
        TranslateDirective,
        CustomPatternValidatorDirective,
        AdminTitleBarTitleDirective,
        ArtemisTranslatePipe,
    ],
})
export class OrganizationManagementUpdateComponent implements OnInit {
    private readonly route = inject(ActivatedRoute);
    private readonly organizationService = inject(OrganizationManagementService);

    /** The organization being edited */
    readonly organization = signal<Organization>(new Organization());
    /** Whether save is in progress */
    readonly isSaving = signal(false);

    protected readonly generalSectionKey = formSectionKey('general');
    protected readonly NAME_MAX_LENGTH = NAME_MAX_LENGTH;
    protected readonly SHORT_NAME_MAX_LENGTH = SHORT_NAME_MAX_LENGTH;

    readonly form = new FormGroup({
        name: new FormControl<string | undefined>(undefined, [Validators.required, Validators.maxLength(NAME_MAX_LENGTH)]),
        shortName: new FormControl<string | undefined>(undefined, [Validators.required, Validators.maxLength(SHORT_NAME_MAX_LENGTH), Validators.pattern(/^[A-Za-z0-9]*$/)]),
        url: new FormControl<string | undefined>(undefined),
        logoUrl: new FormControl<string | undefined>(undefined),
        description: new FormControl<string | undefined>(undefined),
        emailPattern: new FormControl<string | undefined>(undefined, [Validators.required]),
    });

    private readonly formEvent = toSignal(this.form.events);

    /** The fields that keep the organization from being saved, for the footer. */
    protected readonly invalidReasons = computed<ValidationReason[]>(() => {
        this.formEvent();
        return VALIDATED_FIELDS.filter(({ control }) => this.form.get(control)?.invalid).map((field) => ({ translateKey: field.labelKey, translateValues: {}, field }));
    });

    /**
     * Enable subscriptions to retrieve the organization based on the activated route on init
     */
    ngOnInit() {
        this.isSaving.set(false);
        // create a new organization and only overwrite it if we fetch an organization to edit
        this.organization.set(new Organization());
        this.route.parent!.data.subscribe(({ organization }) => {
            if (organization) {
                const organizationId = organization.body ? organization.body.id : organization.id;
                this.organizationService.getOrganizationById(organizationId).subscribe((data) => {
                    this.organization.set(data);
                    this.form.patchValue(data);
                });
            }
        });
    }

    /**
     * Navigate to the previous page when the user cancels the update process
     */
    previousState() {
        window.history.back();
    }

    /**
     * Creates the organization or updates the existing one
     */
    save() {
        this.isSaving.set(true);
        const organization = cloneWith(this.organization(), this.form.getRawValue() as Partial<Organization>);
        if (organization.id) {
            this.organizationService.update(organization).subscribe({
                next: () => this.onSaveSuccess(),
                error: () => this.onSaveError(),
            });
        } else {
            this.organizationService.add(organization).subscribe({
                next: () => this.onSaveSuccess(),
                error: () => this.onSaveError(),
            });
        }
    }

    /**
     * Set isSaving to false and navigate to previous page
     */
    private onSaveSuccess() {
        this.isSaving.set(false);
        this.previousState();
    }

    /**
     * Set isSaving to false
     */
    private onSaveError() {
        this.isSaving.set(false);
    }
}
