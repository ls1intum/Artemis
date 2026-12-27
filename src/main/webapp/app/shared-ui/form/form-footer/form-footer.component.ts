import { Component, computed, inject, input, output } from '@angular/core';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { ValidationReason } from 'app/exercise/shared/entities/exercise/exercise.model';
import { FormSectionStatus } from 'app/shared-ui/form/form-section/form-section-status';
import { FormFooterHintComponent } from 'app/shared-ui/form/form-footer/form-footer-hint.component';
import { SaveShortcutDirective } from 'app/shared-ui/form/form-footer/save-shortcut.directive';
import { translateValidationReasons } from 'app/exercise/util/exercise-validation.util';
import { getCurrentLocaleSignal } from 'app/foundation/util/global.utils';
import { faBan } from '@fortawesome/free-solid-svg-icons/faBan';
import { faSave } from '@fortawesome/free-solid-svg-icons/faSave';
import { faSpinner } from '@fortawesome/free-solid-svg-icons/faSpinner';
import { ExerciseUpdateNotificationComponent } from 'app/exercise/exercise-update-notification/exercise-update-notification.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

@Component({
    selector: 'jhi-form-footer',
    templateUrl: 'form-footer.component.html',
    imports: [
        FormFooterHintComponent,
        SaveShortcutDirective,
        TumAetUiTagComponent,
        ExerciseUpdateNotificationComponent,
        TranslateDirective,
        FaIconComponent,
        TumAetUiButtonDirective,
        TumAetUiTooltipDirective,
        ArtemisTranslatePipe,
    ],
})
export class FormFooterComponent {
    private readonly translateService = inject(TranslateService);
    private readonly currentLocale = getCurrentLocaleSignal(this.translateService);

    protected readonly faSave = faSave;
    protected readonly faBan = faBan;
    protected readonly faSpinner = faSpinner;

    isSaving = input(false);
    isDisabled = input(false);
    invalidReasons = input<ValidationReason[]>([]);
    /**
     * Reads the reasons from the current state of the form. The displayed {@link invalidReasons} come from the last change
     * detection pass and can lag behind a form that mutates through template-driven fields (for instance while a date
     * picker still processes a blur and a selection), so a click that they block is checked against the form again.
     */
    revalidate = input<(() => ValidationReason[]) | undefined>();
    /** The sections of the form. The hint names the first invalid one if the first reason does not name its field. */
    sections = input<FormSectionStatus[]>([]);
    notificationText = input<string | undefined>();
    /** Whether an existing entity can be saved with a message to the students. Only exercises have one. */
    hasNotification = input(true);
    isImport = input<boolean>();
    isCreation = input<boolean>();
    /** The text of the save button while something new is created. */
    createKey = input('artemisApp.exercise.form.create');
    /** What the footer says once a new entry can be created. */
    readonly readyToCreateKey = input('artemisApp.exercise.form.footer.readyToCreate');
    /** Whether the form differs from what is saved, which the footer then says. */
    readonly hasUnsavedChanges = input(false);
    /** Whether Enter in a single-line field of the surrounding form saves as well. */
    readonly submitsWithEnter = input(false);

    notificationTextChange = output<string>();
    save = output<void>();
    onCancel = output<void>();

    saveTitle = computed<string>(() => (this.isImport() ? 'entity.action.import' : this.isCreation() ? this.createKey() : 'entity.action.save'));

    isSubmitDisabled = computed<boolean>(() => !!this.invalidReasons().length || this.isDisabled() || this.isSaving());

    /** Target of the submit buttons' aria-describedby; the reason list is rendered under this id. */
    protected readonly invalidReasonsId = 'form-footer-invalid-reasons';

    protected readonly invalidReasonTexts = computed<string[]>(() => {
        this.currentLocale();
        return translateValidationReasons(this.invalidReasons(), this.translateService);
    });

    protected readonly readyKey = computed<string | undefined>(() => {
        if (this.isSubmitDisabled()) {
            return undefined;
        }
        if (this.isImport()) {
            return 'artemisApp.exercise.form.footer.readyToImport';
        }
        if (this.isCreation()) {
            return this.readyToCreateKey();
        }
        return this.hasUnsavedChanges() ? 'artemisApp.exercise.form.footer.unsavedChanges' : undefined;
    });

    // The submit buttons are aria-disabled rather than disabled, so they stay focusable and can explain
    // themselves. That leaves them clickable, hence the guards.
    onSave() {
        if (!this.isBlocked()) {
            this.save.emit();
        }
    }

    /**
     * Whether a click on a submit button is held back. Reasons that block it are confirmed against the form first, so that a
     * valid form can always be submitted. Everything else that blocks it (a running save, a disabled footer) is not
     * something a fresh read of the form could change.
     */
    private isBlocked(): boolean {
        if (this.isDisabled() || this.isSaving()) {
            return true;
        }
        if (!this.invalidReasons().length) {
            return false;
        }
        const freshReasons = this.revalidate()?.();
        return freshReasons === undefined || freshReasons.length > 0;
    }
}
