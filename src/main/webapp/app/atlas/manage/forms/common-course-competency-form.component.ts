import { CdkScrollable } from '@angular/cdk/scrolling';
import { Component, DestroyRef, computed, effect, inject, input, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { TranslateService } from '@ngx-translate/core';
import { CompetencyTaxonomy, CourseCompetency, CourseCompetencyValidators } from 'app/atlas/shared/entities/competency.model';
import { Subscription, filter, finalize, merge, take, takeUntil } from 'rxjs';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiDatePickerComponent } from '@tumaet/ui-angular/date-picker';
import { TumAetUiFormFieldComponent } from '@tumaet/ui-angular/form-field';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { ValidationReason } from 'app/exercise/shared/entities/exercise/exercise.model';
import { FormFooterComponent } from 'app/shared-ui/form/form-footer/form-footer.component';
import { formSectionKey } from 'app/shared-ui/form/form-section/form-section-status';
import { FormSectionComponent } from 'app/shared-ui/form/form-section/form-section.component';
import { DatePickerControlDirective } from 'app/shared-ui/date-picker-control/date-picker-control.directive';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TaxonomySelectComponent } from 'app/atlas/manage/taxonomy-select/taxonomy-select.component';
import { MarkdownEditorMonacoComponent } from 'app/editor/markdown-editor/monaco/markdown-editor-monaco.component';

@Component({
    selector: 'jhi-common-course-competency-form',
    templateUrl: './common-course-competency-form.component.html',
    imports: [
        CdkScrollable,
        FormFooterComponent,
        FormSectionComponent,
        ReactiveFormsModule,
        TumAetUiDatePickerComponent,
        DatePickerControlDirective,
        TaxonomySelectComponent,
        MarkdownEditorMonacoComponent,
        HelpIconComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
        TumAetUiCheckboxComponent,
        TumAetUiFormFieldComponent,
        TumAetUiInputDirective,
    ],
})
export class CommonCourseCompetencyFormComponent {
    private translateService = inject(TranslateService);
    private destroyRef = inject(DestroyRef);

    isEditMode = input(false);
    isSaving = input(false);
    averageStudentScore = input<number>();
    form = input.required<FormGroup>();
    courseCompetency = input.required<CourseCompetency>();

    /** The user saves a form that is valid, including the check of the server that the title is unique. */
    submitForm = output<void>();
    cancelForm = output<void>();

    protected readonly generalSectionKey = formSectionKey('general');
    protected readonly competencyValidators = CourseCompetencyValidators;
    /** The lowest value the field accepts. */
    protected readonly MASTERY_THRESHOLD_MIN = 1;

    /** Competencies and prerequisites have their own texts. */
    protected readonly translationBase = computed(() => `artemisApp.${this.courseCompetency()?.type}`);

    readonly suggestedTaxonomies = signal<string[]>([]);

    /** Whether the user has saved while the server still checks the title. */
    protected readonly isAwaitingValidation = signal(false);
    private awaitedSubmission?: Subscription;

    /** A reactive form is no signal: this counts its events, so that the reasons follow its values and the result of the title check. */
    private readonly formEvents = signal(0);

    /** What the user has to correct before saving, in the order of the page. */
    readonly invalidReasons = computed<ValidationReason[]>(() => {
        this.formEvents();
        const base = this.translationBase();
        const { TITLE_MAX, DESCRIPTION_MAX, MASTERY_THRESHOLD_MAX } = CourseCompetencyValidators;
        const titleField = { labelKey: 'artemisApp.courseCompetency.title', elementId: 'title' };
        const reasons: ValidationReason[] = [];
        if (this.titleControl?.hasError('required')) {
            reasons.push({ translateKey: `${base}.create.titleRequiredValidationError`, translateValues: {}, field: titleField });
        }
        if (this.titleControl?.hasError('maxlength')) {
            reasons.push({ translateKey: `${base}.create.titleMaxLengthValidationError`, translateValues: { max: TITLE_MAX }, field: titleField });
        }
        if (this.titleControl?.hasError('titleUnique')) {
            reasons.push({ translateKey: 'artemisApp.courseCompetency.create.titleUniqueValidationError', translateValues: {}, field: titleField });
        }
        if (this.descriptionControl?.invalid) {
            reasons.push({
                translateKey: `${base}.create.descriptionMaxLengthValidationError`,
                translateValues: { max: DESCRIPTION_MAX },
                field: { labelKey: 'artemisApp.courseCompetency.description', elementId: 'description' },
            });
        }
        if (this.form().get('softDueDate')?.invalid) {
            reasons.push({
                translateKey: 'artemisApp.courseCompetency.create.softDueDateValidationError',
                translateValues: {},
                field: { labelKey: `${base}.create.softDueDate`, elementId: 'softDueDate-input' },
            });
        }
        if (this.masteryThresholdControl?.invalid) {
            reasons.push({
                translateKey: 'artemisApp.courseCompetency.create.masteryThresholdValidationError',
                translateValues: { min: this.MASTERY_THRESHOLD_MIN, max: MASTERY_THRESHOLD_MAX },
                field: { labelKey: 'artemisApp.courseCompetency.masteryThreshold', elementId: 'masteryThreshold' },
            });
        }
        return reasons;
    });

    protected readonly competencyTaxonomy = CompetencyTaxonomy;

    get titleControl() {
        return this.form().get('title');
    }

    get descriptionControl() {
        return this.form().get('description');
    }

    get masteryThresholdControl() {
        return this.form().get('masteryThreshold');
    }

    get taxonomyControl() {
        return this.form().get('taxonomy') as FormControl;
    }

    /**
     * Updates description form on markdown change
     * @param content markdown content
     */
    updateDescriptionControl(content: string) {
        this.descriptionControl?.setValue(content);
        this.descriptionControl?.markAsDirty();
    }

    constructor() {
        effect((onCleanup) => {
            const titleCtrl = this.titleControl;
            const descCtrl = this.descriptionControl;
            if (titleCtrl && descCtrl) {
                const subscription: Subscription = merge(titleCtrl.valueChanges, descCtrl.valueChanges).subscribe(() => {
                    this.suggestTaxonomies();
                });
                onCleanup(() => subscription.unsubscribe());
            }
        });
        effect((onCleanup) => {
            const subscription = this.form().events.subscribe(() => this.formEvents.update((count) => count + 1));
            onCleanup(() => subscription.unsubscribe());
        });
    }

    protected reasonFor(elementId: string): ValidationReason | undefined {
        return this.invalidReasons().find((reason) => reason.field?.elementId === elementId);
    }

    /**
     * Submits the form once the server has checked the title. If the title is already used, nothing is saved and the footer says so.
     * A change made in the meantime takes the submission back, because the user has not finished yet.
     */
    protected submitWhenValidated() {
        const form = this.form();
        if (!form.pending) {
            this.submitIfValid();
            return;
        }
        this.isAwaitingValidation.set(true);
        this.awaitedSubmission = form.statusChanges
            .pipe(
                filter((status) => status !== 'PENDING'),
                take(1),
                takeUntil(form.valueChanges),
                takeUntilDestroyed(this.destroyRef),
                finalize(() => this.isAwaitingValidation.set(false)),
            )
            .subscribe(() => this.submitIfValid());
    }

    /** Saving leaves the page by itself, which would otherwise take the user back from wherever they went. */
    protected cancel() {
        if (!this.isSaving()) {
            this.awaitedSubmission?.unsubscribe();
            this.cancelForm.emit();
        }
    }

    private submitIfValid() {
        if (this.form().valid) {
            this.submitForm.emit();
        }
    }

    /**
     * Suggest some taxonomies based on keywords used in the title or description.
     * Triggered after the user changes the title or description input field.
     */
    suggestTaxonomies() {
        const suggestedTaxonomies: string[] = [];
        const title = this.titleControl?.value?.toLowerCase() ?? '';
        const description = this.descriptionControl?.value?.toLowerCase() ?? '';
        for (const taxonomy in this.competencyTaxonomy) {
            const keywords = this.translateService.instant('artemisApp.courseCompetency.keywords.' + taxonomy).split(', ');
            const taxonomyName = this.translateService.instant('artemisApp.courseCompetency.taxonomies.' + taxonomy);
            keywords.push(taxonomyName);
            if (keywords.map((keyword: string) => keyword.toLowerCase()).some((keyword: string) => title.includes(keyword) || description.includes(keyword))) {
                suggestedTaxonomies.push(taxonomyName);
            }
        }
        this.suggestedTaxonomies.set(suggestedTaxonomies);
    }
}
