import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { CdkScrollable } from '@angular/cdk/scrolling';
import { ActivatedRoute, Router } from '@angular/router';
import { Course } from 'app/course/shared/entities/course.model';
import { finalize } from 'rxjs';
import { OnlineCourseConfiguration } from 'app/lti/shared/entities/online-course-configuration.model';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { regexValidator } from 'app/shared-ui/form/shortname-validator.directive';
import { LOGIN_PATTERN, LTI_USER_PREFIX_MAX_LENGTH } from 'app/foundation/constants/input.constants';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { LtiPlatformConfiguration } from 'app/lti/shared/entities/lti-configuration.model';
import { LtiConfigurationService } from 'app/admin/lti-configuration/lti-configuration.service';
import { ValidationReason } from 'app/exercise/shared/entities/exercise/exercise.model';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiFormFieldComponent } from '@tumaet/ui-angular/form-field';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { FormFooterComponent } from 'app/shared-ui/form/form-footer/form-footer.component';
import { formSectionKey } from 'app/shared-ui/form/form-section/form-section-status';
import { FormSectionComponent } from 'app/shared-ui/form/form-section/form-section.component';
import { AccountService } from 'app/core/auth/account.service';

/** How many platforms the select offers. */
const PLATFORM_LIMIT = 100;

const userPrefixReason = (translateKey: string): ValidationReason[] => [
    { translateKey, translateValues: {}, field: { labelKey: 'artemisApp.lti.userPrefix', elementId: 'field_userPrefix' } },
];

// Constants, so that the footer gets the same array as long as the reason stays the same.
const NO_REASONS: ValidationReason[] = [];
const USER_PREFIX_MISSING = userPrefixReason('entity.validation.required');
const USER_PREFIX_FORBIDDEN = userPrefixReason('artemisApp.lti.edit.form.userPrefix.forbidden');
const USER_PREFIX_TOO_LONG = userPrefixReason('artemisApp.lti.edit.form.userPrefix.maxlength');

@Component({
    selector: 'jhi-edit-course-lti-configuration',
    templateUrl: './edit-course-lti-configuration.component.html',
    imports: [
        ReactiveFormsModule,
        CdkScrollable,
        TranslateDirective,
        TumAetUiCheckboxComponent,
        TumAetUiFormFieldComponent,
        TumAetUiInputDirective,
        TumAetUiMessageComponent,
        TumAetUiSelectComponent,
        ArtemisTranslatePipe,
        HelpIconComponent,
        FormFooterComponent,
        FormSectionComponent,
    ],
})
export class EditCourseLtiConfigurationComponent implements OnInit {
    private readonly route = inject(ActivatedRoute);
    private readonly courseService = inject(CourseManagementService);
    private readonly router = inject(Router);
    private readonly ltiConfigurationService = inject(LtiConfigurationService);
    private readonly accountService = inject(AccountService);

    protected readonly generalSectionKey = formSectionKey('general');

    readonly course = signal<Course>(undefined!);
    /** Missing for a course that is not an online course. There is nothing to edit then. */
    readonly onlineCourseConfiguration = signal<OnlineCourseConfiguration | undefined>(undefined);
    onlineCourseConfigurationForm!: FormGroup; // built in ngOnInit() if there is a configuration

    /** Only administrators choose the LTI platform, and only they may list the platforms. */
    protected readonly isAdmin = this.accountService.isAdmin;
    private readonly platforms = signal<LtiPlatformConfiguration[]>([]);

    /** The platforms to choose from. The one of the course comes first as the object that the form holds, so that the select shows it. */
    readonly platformOptions = computed(() => {
        const current = this.onlineCourseConfiguration()?.ltiPlatformConfiguration;
        const platforms = current ? [current, ...this.platforms().filter((platform) => platform.id !== current.id)] : this.platforms();
        return platforms.map((platform) => ({ platform, label: `${platform.customName ?? ''} ${platform.originalUrl ?? ''}`.trim() }));
    });

    readonly isSaving = signal(false);

    /**
     * Gets the configuration for the course encoded in the route and prepares the form
     */
    ngOnInit() {
        this.route.data.subscribe(({ course }) => {
            if (course) {
                this.course.set(course);
                this.onlineCourseConfiguration.set(course.onlineCourseConfiguration);
            }
        });

        const onlineCourseConfiguration = this.onlineCourseConfiguration();
        if (!onlineCourseConfiguration) {
            return;
        }
        this.onlineCourseConfigurationForm = new FormGroup({
            id: new FormControl(onlineCourseConfiguration.id),
            userPrefix: new FormControl(onlineCourseConfiguration.userPrefix, {
                validators: [Validators.required, regexValidator(LOGIN_PATTERN), Validators.maxLength(LTI_USER_PREFIX_MAX_LENGTH)],
            }),
            requireExistingUser: new FormControl(onlineCourseConfiguration.requireExistingUser),
            ltiPlatformConfiguration: new FormControl(onlineCourseConfiguration.ltiPlatformConfiguration ?? null),
        });

        if (this.isAdmin()) {
            this.ltiConfigurationService.query({ page: 0, size: PLATFORM_LIMIT, sort: ['id', 'asc'] }).subscribe((res) => this.platforms.set(res.body ?? []));
        }
    }

    /**
     * Save the changes to the online course configuration
     */
    save() {
        this.isSaving.set(true);
        const onlineCourseConfiguration = this.onlineCourseConfigurationForm.getRawValue();
        this.courseService
            .updateOnlineCourseConfiguration(this.course().id!, onlineCourseConfiguration)
            .pipe(
                finalize(() => {
                    this.isSaving.set(false);
                }),
            )
            .subscribe({
                next: () => this.navigateToLtiConfigurationPage(),
            });
    }

    /**
     * Gets the user prefix
     */
    get userPrefix() {
        return this.onlineCourseConfigurationForm.get('userPrefix')!;
    }

    /** What keeps the form from being saved. Only the user prefix can be invalid. */
    protected get invalidReasons(): ValidationReason[] {
        const errors = this.userPrefix.errors;
        if (!errors) {
            return NO_REASONS;
        }
        if (errors.required) {
            return USER_PREFIX_MISSING;
        }
        return errors.maxlength ? USER_PREFIX_TOO_LONG : USER_PREFIX_FORBIDDEN;
    }

    /**
     * Returns to the lti configuration page
     */
    navigateToLtiConfigurationPage() {
        void this.router.navigate(['course-management', this.course().id!.toString(), 'lti-configuration']);
    }
}
