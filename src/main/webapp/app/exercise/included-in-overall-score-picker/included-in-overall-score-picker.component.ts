import { Component, computed, inject, input, output } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiSelectButtonComponent } from '@tumaet/ui-angular/select-button';
import { IncludedInOverallScore } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { getCurrentLocaleSignal } from 'app/foundation/util/global.utils';

@Component({
    selector: 'jhi-included-in-overall-score-picker',
    templateUrl: './included-in-overall-score-picker.component.html',
    imports: [FormsModule, TumAetUiSelectButtonComponent, ArtemisTranslatePipe],
})
export class IncludedInOverallScorePickerComponent {
    private readonly translateService = inject(TranslateService);
    private readonly currentLocale = getCurrentLocaleSignal(this.translateService);

    readonly includedInOverallScore = input<IncludedInOverallScore>();
    readonly includedInOverallScoreChange = output<IncludedInOverallScore>();
    // Option to disallow the NOT_INCLUDED option (used for exam exercises)
    readonly allowNotIncluded = input<boolean>(false);

    protected readonly options = computed(() => {
        this.currentLocale();
        const options = [this.option(IncludedInOverallScore.INCLUDED_COMPLETELY, 'included'), this.option(IncludedInOverallScore.INCLUDED_AS_BONUS, 'bonus')];
        if (this.allowNotIncluded()) {
            options.push(this.option(IncludedInOverallScore.NOT_INCLUDED, 'optional'));
        }
        return options;
    });

    protected onChoose(value: unknown) {
        this.includedInOverallScoreChange.emit(value as IncludedInOverallScore);
    }

    private option(value: IncludedInOverallScore, key: string) {
        return { value, label: this.translateService.instant('artemisApp.exercise.scoreOption.' + key) as string };
    }
}
