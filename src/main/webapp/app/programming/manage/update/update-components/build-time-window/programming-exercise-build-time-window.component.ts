import { ChangeDetectionStrategy, Component, computed, input, linkedSignal, output, signal } from '@angular/core';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiDatePickerComponent } from '@tumaet/ui-angular/date-picker';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import dayjs from 'dayjs/esm';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { FormFoldComponent } from 'app/shared-ui/form/form-section/form-fold.component';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { BuildTimeWindow } from 'app/programming/shared/entities/programming-exercise-build-advanced-settings';
import { BUILD_TIME_WINDOW_ERROR_TRANSLATION_KEYS, BuildTimeWindowError, normalizeBuildTimeWindow } from 'app/programming/shared/utils/build-time-window.utils';

/**
 * Edits the optional build time window of a programming exercise. Pushes of students outside the window are saved,
 * but not built. Either bound may stay empty. The exercise is edited in place, like in the other update components.
 *
 * The parent derives the validation error from the exercise dates (which this component does not observe) and passes it in.
 */
@Component({
    selector: 'jhi-programming-exercise-build-time-window',
    templateUrl: './programming-exercise-build-time-window.component.html',
    imports: [
        FormFoldComponent,
        TranslateDirective,
        ArtemisDatePipe,
        ArtemisTranslatePipe,
        HelpIconComponent,
        TumAetUiButtonDirective,
        TumAetUiDatePickerComponent,
        TumAetUiMessageComponent,
    ],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ProgrammingExerciseBuildTimeWindowComponent {
    readonly programmingExercise = input.required<ProgrammingExercise>();
    readonly programmingExerciseChange = output<ProgrammingExercise>();
    /**
     * The window as the parent reads it from the exercise. It is a separate input, because the metadata synchronization replaces the build config on the same
     * exercise object, which the exercise input does not signal, so the pickers would keep showing the old dates.
     */
    readonly buildTimeWindow = input<BuildTimeWindow | undefined>();
    /** The problem with the window that is derived from the exercise dates, undefined when the window is fine. */
    readonly error = input<BuildTimeWindowError | undefined>();

    protected readonly errorTranslationKeys = BUILD_TIME_WINDOW_ERROR_TRANSLATION_KEYS;

    private readonly shownWindow = computed(() => normalizeBuildTimeWindow(this.buildTimeWindow()));
    protected readonly start = linkedSignal(() => this.shownWindow()?.start);
    protected readonly end = linkedSignal(() => this.shownWindow()?.end);

    /** Sums up the window in the header of the fold, which would otherwise hide it. Without a window there is nothing to say. */
    protected readonly summaryKey = computed(() => {
        const [start, end] = [this.start(), this.end()];
        if (!start && !end) {
            return undefined;
        }
        return `artemisApp.programmingExercise.buildTimeWindow.summary.${start && end ? 'range' : start ? 'from' : 'until'}`;
    });

    private readonly opened = signal(false);

    /**
     * Whether the fields are shown. Most exercises build every push, so they stay closed until the instructor asks for a window. They are open for an existing window
     * and for a problem with it, and they stay open while the dates are edited, so that clearing the last date to replace it does not close them.
     */
    protected readonly isOpen = computed(() => this.opened() || this.shownWindow() !== undefined || this.error() !== undefined);

    /** The pickers keep their last valid value while the typed text is not a date yet, so that text is tracked separately. */
    readonly isStartTextValid = signal(true);
    readonly isEndTextValid = signal(true);

    /** Whether both pickers hold a date or nothing, as opposed to text that is not a date yet. */
    readonly isInputValid = computed(() => this.isStartTextValid() && this.isEndTextValid());

    protected open(): void {
        this.opened.set(true);
    }

    /** Removes the window, so that every push is built again, and closes the fields. */
    protected remove(): void {
        this.writeWindow(undefined, undefined);
        this.isStartTextValid.set(true);
        this.isEndTextValid.set(true);
        this.opened.set(false);
    }

    protected onStartChange(start: dayjs.Dayjs | undefined): void {
        this.writeWindow(start, this.currentWindow()?.end);
    }

    protected onEndChange(end: dayjs.Dayjs | undefined): void {
        this.writeWindow(this.currentWindow()?.start, end);
    }

    /**
     * The window as it is stored on the exercise right now. The other bound is read from there and not from the pickers, because the exercise can be replaced
     * under us by the metadata synchronization with another editor, and writing back the stale value of the picker would undo their change.
     */
    private currentWindow() {
        return normalizeBuildTimeWindow(this.programmingExercise().buildConfig?.advancedSettings?.buildTimeWindow);
    }

    /** Stores the window on the build config. With both bounds empty the settings are removed, which means that there is no window. */
    private writeWindow(start: dayjs.Dayjs | undefined, end: dayjs.Dayjs | undefined): void {
        const buildConfig = this.programmingExercise().buildConfig;
        if (!buildConfig) {
            return;
        }
        this.start.set(start);
        this.end.set(end);
        buildConfig.advancedSettings = start || end ? { buildTimeWindow: { start, end } } : undefined;
        this.programmingExerciseChange.emit(this.programmingExercise());
    }
}
