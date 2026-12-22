import { AfterViewInit, Component, OnDestroy, OnInit, computed, effect, input, model, signal, viewChild } from '@angular/core';
import { ControlContainer, FormsModule, NgForm, NgModel } from '@angular/forms';
import { Subscription } from 'rxjs';
import { ProgrammingExerciseInputField } from 'app/programming/manage/update/programming-exercise-update.helper';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { CustomNotIncludedInValidatorDirective } from 'app/foundation/validators/custom-not-included-in-validator.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faQuestionCircle } from '@fortawesome/free-solid-svg-icons/faQuestionCircle';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { showAdvancedField } from 'app/shared-ui/form/advanced-field-visibility';
import { generateUuid } from 'app/foundation/util/crypto.utils';

@Component({
    selector: 'jhi-title-channel-name',
    templateUrl: './title-channel-name.component.html',
    viewProviders: [{ provide: ControlContainer, useExisting: NgForm }],
    host: { '[class.contents]': 'fieldsInParentGrid()' },
    imports: [TranslateDirective, FormsModule, CustomNotIncludedInValidatorDirective, FaIconComponent, ArtemisTranslatePipe, TumAetUiInputDirective, TumAetUiTooltipDirective],
})
export class TitleChannelNameComponent implements AfterViewInit, OnDestroy, OnInit {
    protected readonly faQuestionCircle = faQuestionCircle;
    protected readonly titleErrorId = `title-error-${generateUuid()}`;
    protected readonly channelNameErrorId = `channel-name-error-${generateUuid()}`;

    title = model<string | undefined>(undefined);
    channelName = model<string | undefined>(undefined);
    channelNamePrefix = input<string | undefined>('');
    /** Validates the whole title; a RegExp is used as it is, so it must anchor both ends itself. */
    titlePattern = input<RegExp>();
    hideTitleLabel = input<boolean>(false);
    hideChannelNameLabel = input<boolean>(false);
    titleHelpIconText = input<string>();
    channelNameHelpIconText = input<string>('artemisApp.programmingExercise.channelNameTooltip');
    minTitleLength = input<number>();
    maxTitleLength = input<number>();
    /** Localized validation messages supplied by the containing form, rendered with their corresponding input. */
    titleValidationMessage = input<string>();
    channelNameValidationMessage = input<string>();
    initChannelName = input<boolean>(true);
    hideChannelName = input<boolean>();
    simpleMode = input(false);
    /** The fields are items of the grid (`form-fields`) around this component, where content of the component comes between them. */
    fieldsInParentGrid = input(false);
    readonly showChannelDetails = showAdvancedField(this.simpleMode, () => !!this.title() && !this.channelName());
    isEditFieldDisplayedRecord = input<Record<ProgrammingExerciseInputField, boolean>>();
    alreadyUsedTitles = input<Set<string>>(new Set());
    /** Renders a * next to the title and channel-name labels. Opt-in so lectures and exams are unaffected. */
    showRequiredMarker = input<boolean>(false);

    titleOnPageLoad = signal<string | undefined>(undefined);

    private readonly fieldTitle = viewChild<NgModel>('field_title');
    private readonly fieldChannelName = viewChild<NgModel>('field_channel_name');

    get field_title(): NgModel {
        return this.fieldTitle()!;
    }

    get field_channel_name(): NgModel {
        return this.fieldChannelName()!;
    }

    isValid = signal<boolean>(false);

    fieldTitleSubscription?: Subscription;
    fieldChannelNameSubscription?: Subscription;

    /**
     * Whether the title is one of the {@link alreadyUsedTitles}, as the title field's validator decides it, but as a signal so
     * that a host's computed() follows it. The title the form was opened with does not count, as the field does not count it.
     */
    readonly isTitleDisallowed = computed(() => {
        const title = this.title();
        return title !== undefined && title !== this.titleOnPageLoad() && this.alreadyUsedTitles().has(title);
    });

    isChannelFieldDisplayed = computed(() => {
        return !this.hideChannelName() && (!this.isEditFieldDisplayedRecord() || this.isEditFieldDisplayedRecord()?.channelName);
    });

    readonly hasCustomChannelName = computed(() => this.isChannelFieldDisplayed() && !!this.channelName() && this.channelName() !== this.channelNameFromTitle());

    constructor() {
        effect(() => {
            this.isEditFieldDisplayedRecord(); // triggers effect on change
            this.registerChangeListeners();
        });

        effect(() => {
            const titleOnPageLoad = this.titleOnPageLoad();
            if (titleOnPageLoad) {
                this.alreadyUsedTitles().delete(titleOnPageLoad);
            }
        });
    }

    ngAfterViewInit() {
        this.registerChangeListeners();
    }

    ngOnInit(): void {
        if (this.initChannelName()) {
            // Defer updating the channel name into the next change detection cycle to avoid the
            // "NG0100: Expression has changed after it was checked" error
            setTimeout(() => {
                if (this.simpleMode() && this.channelName()) {
                    return;
                }
                this.updateChannelName();
            });
        }

        this.titleOnPageLoad.set(this.title());
    }

    private registerChangeListeners() {
        this.fieldTitleSubscription?.unsubscribe();
        this.fieldChannelNameSubscription?.unsubscribe();
        this.fieldTitleSubscription = this.fieldTitle()?.valueChanges?.subscribe(() => this.calculateFormValid());
        this.fieldChannelNameSubscription = this.fieldChannelName()?.valueChanges?.subscribe(() => this.calculateFormValid());
    }

    ngOnDestroy() {
        this.fieldTitleSubscription?.unsubscribe();
        this.fieldChannelNameSubscription?.unsubscribe();
    }

    calculateFormValid(): void {
        const updatedFormValidValue = Boolean(this.fieldTitle()?.valid && (!this.isChannelFieldDisplayed() || this.fieldChannelName()?.valid));
        this.isValid.set(updatedFormValidValue);
    }

    updateTitle(newTitle: string) {
        // The channel field is collapsed in Simple mode. A title edit should only change a name
        // that still follows the title, leaving the instructor's custom channel untouched.
        const keepChannelName = this.simpleMode() && this.hasCustomChannelName();
        this.title.set(newTitle);
        if (!keepChannelName) {
            this.updateChannelName();
        }
    }

    updateChannelName() {
        this.channelName.set(this.channelNameFromTitle());
    }

    private channelNameFromTitle(): string {
        return this.normalizeChannelName((this.channelNamePrefix() ?? '') + (this.title() ?? ''), false, !!this.title());
    }

    /**
     * Formats a channel name by applying specific transformations based on the provided options.
     *
     * @param {string} newName - The new channel name to be formatted.
     * @param {boolean} [allowDuplicateHyphens=true] - Flag indicating whether duplicate hyphens should be allowed in the formatted name.
     * @param {boolean} [removeTrailingHyphens=false] - Flag indicating whether trailing hyphens should be removed from the formatted name.
     * @return {void} This method does not return a value but emits the formatted channel name.
     */
    formatChannelName(newName: string, allowDuplicateHyphens: boolean = true, removeTrailingHyphens: boolean = false): void {
        this.channelName.set(this.normalizeChannelName(newName, allowDuplicateHyphens, removeTrailingHyphens));
    }

    private normalizeChannelName(newName: string, allowDuplicateHyphens: boolean, removeTrailingHyphens: boolean): string {
        const REMOVE_SPECIAL_CHARACTERS_ALLOW_HYPHENS = /[^a-z0-9-]+/g;
        const REMOVE_SPECIAL_CHARACTERS_NO_HYPHENS = /[^a-z0-9]+/g;
        const TRAILING_HYPHENS = /-$/;
        const removeSpecialCharactersRegEx: RegExp = allowDuplicateHyphens ? REMOVE_SPECIAL_CHARACTERS_ALLOW_HYPHENS : REMOVE_SPECIAL_CHARACTERS_NO_HYPHENS;

        const nameWithoutSpecialCharacters = newName.toLowerCase().replaceAll(removeSpecialCharactersRegEx, '-');
        const formattedName = removeTrailingHyphens ? nameWithoutSpecialCharacters.replace(TRAILING_HYPHENS, '') : nameWithoutSpecialCharacters;

        return formattedName.slice(0, 30);
    }
}
