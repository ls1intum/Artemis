import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { faSearch } from '@fortawesome/free-solid-svg-icons/faSearch';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiIconFieldComponent } from '@tumaet/ui-angular/icon-field';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ScoreTable } from './score-table';

@Component({
    selector: 'jhi-score-table-filters',
    imports: [FormsModule, TumAetUiButtonDirective, TumAetUiIconFieldComponent, TumAetUiInputDirective, TumAetUiSelectComponent, ArtemisTranslatePipe, TranslateDirective],
    templateUrl: './score-table-filters.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    host: { class: 'flex items-center gap-2' },
})
export class ScoreTableFiltersComponent {
    readonly table = input.required<ScoreTable>();
    readonly exam = input(false);
    protected readonly faSearch = faSearch;
}
