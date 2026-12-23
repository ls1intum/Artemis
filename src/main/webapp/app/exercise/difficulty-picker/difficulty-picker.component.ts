import { Component, computed, inject, input, output } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiSelectButtonComponent } from '@tumaet/ui-angular/select-button';
import { DifficultyLevel, Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { getCurrentLocaleSignal } from 'app/foundation/util/global.utils';

/** The select button needs a value for every option, so "no difficulty" has one that never reaches the exercise. */
const NO_DIFFICULTY = 'NONE';

@Component({
    selector: 'jhi-difficulty-picker',
    templateUrl: './difficulty-picker.component.html',
    imports: [FormsModule, TumAetUiSelectButtonComponent, ArtemisTranslatePipe],
})
export class DifficultyPickerComponent {
    private readonly translateService = inject(TranslateService);
    private readonly currentLocale = getCurrentLocaleSignal(this.translateService);

    protected readonly NO_DIFFICULTY = NO_DIFFICULTY;

    readonly exercise = input<Exercise>(undefined!);
    /** The difficulty of the exercise, passed on its own because it can also be changed elsewhere in the same exercise object. */
    readonly difficulty = input.required<DifficultyLevel | undefined>();
    readonly ngModelChange = output();

    protected readonly options = computed(() => {
        this.currentLocale();
        return [
            { value: NO_DIFFICULTY, labelKey: 'noDifficulty' },
            { value: DifficultyLevel.EASY, labelKey: 'easy' },
            { value: DifficultyLevel.MEDIUM, labelKey: 'medium' },
            { value: DifficultyLevel.HARD, labelKey: 'hard' },
        ].map(({ value, labelKey }) => ({ value, label: this.translateService.instant('artemisApp.exercise.' + labelKey) as string }));
    });

    protected onChoose(value: unknown) {
        this.setDifficulty(value === NO_DIFFICULTY ? undefined : (value as DifficultyLevel));
    }

    /**
     * Sets the difficulty level of an exercise and emits the changes to the parent component to notice changes
     * @param level chosen level of difficulty {DifficultyLevel}
     */
    setDifficulty(level?: DifficultyLevel) {
        this.exercise().difficulty = level;
        this.ngModelChange.emit();
    }
}
