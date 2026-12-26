import { AlertService } from 'app/foundation/service/alert.service';
import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';
import { finalize } from 'rxjs';
import { FormControl, FormGroup, FormsModule, ReactiveFormsModule, Validators } from '@angular/forms';
import { faBan } from '@fortawesome/free-solid-svg-icons/faBan';
import { faSave } from '@fortawesome/free-solid-svg-icons/faSave';
import { LtiPlatformConfiguration } from 'app/lti/shared/entities/lti-configuration.model';
import { LtiPlatformConfigurationUpdate } from 'app/openapi/model/lti-platform-configuration-update';
import { LtiConfigurationService } from 'app/admin/lti-configuration/lti-configuration.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TumAetUiButtonComponent, TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { AdminTitleBarTitleDirective } from 'app/admin/shared/admin-title-bar-title.directive';
import { LTI_PLATFORM_CUSTOM_NAME_MAX_LENGTH, LTI_PLATFORM_FIELD_MAX_LENGTH } from 'app/foundation/constants/input.constants';

/**
 * Admin component for creating and editing LTI platform configurations.
 */
@Component({
    selector: 'jhi-edit-lti-configuration',
    templateUrl: './edit-lti-configuration.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [
        FormsModule,
        ReactiveFormsModule,
        TranslateDirective,
        HelpIconComponent,
        FaIconComponent,
        TumAetUiInputDirective,
        TumAetUiButtonComponent,
        TumAetUiButtonDirective,
        TumAetUiCheckboxComponent,
        TumAetUiMessageComponent,
        AdminTitleBarTitleDirective,
    ],
})
export class EditLtiConfigurationComponent implements OnInit {
    private readonly route = inject(ActivatedRoute);
    private readonly ltiConfigurationService = inject(LtiConfigurationService);
    private readonly router = inject(Router);
    private readonly alertService = inject(AlertService);

    readonly platform = signal<LtiPlatformConfiguration>(undefined!);
    platformConfigurationForm!: FormGroup; // initialized in ngOnInit() via initializeForm()

    /** Whether save is in progress */
    readonly isSaving = signal(false);

    /** Whether we're in edit mode (editing existing configuration) */
    readonly isEditMode = signal(false);

    /** Whether loading the configuration failed in edit mode */
    readonly loadFailed = signal(false);

    protected readonly fieldMaxLength = LTI_PLATFORM_FIELD_MAX_LENGTH;
    protected readonly customNameMaxLength = LTI_PLATFORM_CUSTOM_NAME_MAX_LENGTH;
    protected readonly faBan = faBan;
    protected readonly faSave = faSave;

    /**
     * Gets the configuration for the course encoded in the route and prepares the form
     */
    ngOnInit() {
        // Always initialize the form first with empty values
        this.initializeForm();

        const platformId = this.route.snapshot.paramMap.get('platformId');
        if (platformId) {
            // Edit mode: load data and patch form values
            this.isEditMode.set(true);
            this.ltiConfigurationService.getLtiPlatformById(Number(platformId)).subscribe({
                next: (data) => {
                    this.platform.set(data);
                    this.patchFormValues();
                },
                error: (error) => {
                    this.loadFailed.set(true);
                    this.alertService.error(error);
                },
            });
        }
    }

    /**
     * Create or update lti platform configuration
     */
    save() {
        // If we're in edit mode but loading failed, don't allow save
        if (this.isEditMode() && this.loadFailed()) {
            this.alertService.error('artemisApp.lti.editConfiguration.loadError');
            return;
        }
        this.isSaving.set(true);
        const platformConfiguration = this.platformConfigurationForm.getRawValue();
        if (this.platform()?.id) {
            this.updateLtiConfiguration(platformConfiguration);
        } else {
            this.addLtiConfiguration(platformConfiguration);
        }
    }

    /**
     * Update existing platform configuration
     */
    updateLtiConfiguration(platformConfiguration: LtiPlatformConfigurationUpdate) {
        this.ltiConfigurationService
            .updateLtiPlatformConfiguration(platformConfiguration)
            .pipe(
                finalize(() => {
                    this.isSaving.set(false);
                }),
            )
            .subscribe({
                next: () => this.onSaveSuccess(),
                error: (error) => {
                    this.alertService.error(error);
                },
            });
    }

    /**
     * Create new platform configuration
     */
    addLtiConfiguration(platformConfiguration: LtiPlatformConfigurationUpdate) {
        this.ltiConfigurationService
            .addLtiPlatformConfiguration(platformConfiguration)
            .pipe(
                finalize(() => {
                    this.isSaving.set(false);
                }),
            )
            .subscribe({
                next: () => this.onSaveSuccess(),
                error: (error) => {
                    this.alertService.error(error);
                },
            });
    }

    /**
     * Action on successful online course configuration or edit
     */
    private onSaveSuccess() {
        this.isSaving.set(false);
        this.navigateToLtiConfigurationPage();
    }

    private initializeForm() {
        this.platformConfigurationForm = new FormGroup({
            id: new FormControl(null),
            registrationId: new FormControl({ value: '', disabled: true }),
            originalUrl: new FormControl(''),
            // the pattern rejects a whitespace-only name, which the server rejects as blank as well
            customName: new FormControl('', [Validators.required, Validators.pattern(/\S/), Validators.maxLength(LTI_PLATFORM_CUSTOM_NAME_MAX_LENGTH)]),
            clientId: new FormControl('', [Validators.required]),
            authorizationUri: new FormControl('', [Validators.required]),
            tokenUri: new FormControl('', [Validators.required]),
            jwkSetUri: new FormControl('', [Validators.required]),
            oidcSignIn: new FormControl(false),
        });
    }

    /**
     * Check if a form field is invalid and has been touched
     */
    isFieldInvalid(fieldName: string): boolean {
        const field = this.platformConfigurationForm.get(fieldName);
        return !!(field && field.invalid && (field.dirty || field.touched));
    }

    private patchFormValues() {
        const platform = this.platform();
        if (platform && this.platformConfigurationForm) {
            this.platformConfigurationForm.patchValue({
                id: platform.id,
                registrationId: platform.registrationId,
                originalUrl: platform.originalUrl ?? '',
                customName: platform.customName ?? '',
                clientId: platform.clientId,
                authorizationUri: platform.authorizationUri,
                tokenUri: platform.tokenUri,
                jwkSetUri: platform.jwkSetUri,
                oidcSignIn: !!platform.oidcSignIn,
            });
        }
    }

    /**
     * Returns to the lti configuration page
     */
    navigateToLtiConfigurationPage() {
        void this.router.navigate(['admin', 'lti-configuration']);
    }
}
