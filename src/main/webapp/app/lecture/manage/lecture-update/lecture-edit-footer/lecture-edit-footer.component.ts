import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faBan } from '@fortawesome/free-solid-svg-icons/faBan';
import { faCheck } from '@fortawesome/free-solid-svg-icons/faCheck';
import { faSave } from '@fortawesome/free-solid-svg-icons/faSave';
import { faSpinner } from '@fortawesome/free-solid-svg-icons/faSpinner';
import { faXmark } from '@fortawesome/free-solid-svg-icons/faXmark';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { getCurrentLocaleSignal } from 'app/foundation/util/global.utils';
import { ValidationReason } from 'app/exercise/shared/entities/exercise/exercise.model';
import { translateValidationReasons } from 'app/exercise/util/exercise-validation.util';
import { FormFooterHintComponent } from 'app/shared-ui/form/form-footer/form-footer-hint.component';
import { SaveShortcutDirective } from 'app/shared-ui/form/form-footer/save-shortcut.directive';
import { FormSectionStatus } from 'app/shared-ui/form/form-section/form-section-status';
import dayjs from 'dayjs/esm';

/**
 * The footer of the lecture editor. It keeps Save in view wherever the user is on the page and says what Save covers: the lecture details
 * (title, description, tutorial flag and schedule). Its secondary button reads Close while nothing needs saving and Cancel once something does.
 */
@Component({
    selector: 'jhi-lecture-edit-footer',
    templateUrl: './lecture-edit-footer.component.html',
    imports: [
        FaIconComponent,
        TumAetUiButtonDirective,
        TumAetUiTooltipDirective,
        TranslateDirective,
        ArtemisTranslatePipe,
        ArtemisDatePipe,
        FormFooterHintComponent,
        SaveShortcutDirective,
    ],
    changeDetection: ChangeDetectionStrategy.OnPush,
    host: { 'data-testid': 'lecture-edit-footer' },
})
export class LectureEditFooterComponent {
    private readonly translateService = inject(TranslateService);
    private readonly currentLocale = getCurrentLocaleSignal(this.translateService);

    protected readonly faBan = faBan;
    protected readonly faXmark = faXmark;
    protected readonly faSave = faSave;
    protected readonly faSpinner = faSpinner;
    protected readonly faCheck = faCheck;

    /** The lecture details differ from what was last saved. */
    readonly hasChanges = input(false);
    readonly isSaving = input(false);
    readonly allowLeaveWhileSaving = input(false);
    readonly saveLabel = input('entity.action.save');
    /** Why the details cannot be saved, such as a missing title, in the order of the page; empty while they can. */
    readonly invalidReasons = input<ValidationReason[]>([]);
    /** The sections of the page, one of which the footer names when a reason has no field. */
    readonly sections = input<FormSectionStatus[]>([]);
    /** When the details were last saved on this page; shown until the next change. */
    readonly savedAt = input<dayjs.Dayjs>();
    /** Translation keys of the sections that hold unsaved changes. */
    readonly changedSections = input<string[]>([]);
    /** Content that could not be saved, or a new item that was not added yet; Save does not cover it, but leaving would lose it. */
    readonly hasUnsavedContent = input(false);
    /** Content that is still being saved; the content saves itself, so Save does not cover it, and leaving asks first. */
    readonly isSavingContent = input(false);
    /** Whether the form of a new content item is open, which has its own button to save it. */
    readonly isAddingContent = input(false);
    /** Whether the lecture already exists, so its content can be edited on the page. */
    readonly isEditMode = input(false);

    readonly save = output<void>();
    /** Close while nothing needs saving, Cancel otherwise; the page decides what leaving means. */
    readonly leave = output<void>();

    protected readonly isSaveBlocked = computed(() => !this.hasChanges() || !!this.invalidReasons().length || this.isSaving());

    protected readonly saveBlockedTexts = computed<string[]>(() => {
        this.currentLocale();
        if (this.isSaving()) {
            return [];
        }
        const invalidReasons = this.invalidReasons();
        // A new lecture has no saved state to compare with, so what is missing explains more there.
        if (!this.hasChanges() && (this.isEditMode() || !invalidReasons.length)) {
            return [this.translateService.instant(this.isAddingContent() ? 'artemisApp.lecture.editFooter.newItemHint' : 'artemisApp.lecture.editFooter.nothingToSave')];
        }
        return translateValidationReasons(invalidReasons, this.translateService);
    });

    protected readonly hintKey = computed(() => {
        if (!this.isEditMode()) {
            return 'artemisApp.lecture.editFooter.createHint';
        }
        return this.isAddingContent() ? 'artemisApp.lecture.editFooter.newItemHint' : 'artemisApp.lecture.editFooter.contentHint';
    });

    /** Whether leaving would drop something, which makes the button a Cancel. */
    protected readonly leavingDiscards = computed(() => this.hasChanges() || this.hasUnsavedContent());

    // The save button is aria-disabled rather than disabled, so it stays focusable and can explain itself, which leaves it clickable.
    protected onSave(): void {
        if (!this.isSaveBlocked()) {
            this.save.emit();
        }
    }
}
