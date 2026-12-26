import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { faArrowDown } from '@fortawesome/free-solid-svg-icons/faArrowDown';
import { faArrowUp } from '@fortawesome/free-solid-svg-icons/faArrowUp';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';

import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

import { percentChange } from '../feature-usage.util';

/**
 * How a number moved against the previous period: an arrow and the size of the move, coloured by whether it is good news.
 *
 * Used for the percent change of a feature's use and for the absolute change of the headline counts. Nothing is drawn as a
 * change when there is none to speak of: a feature that was not used before is "new" rather than "+infinity %", and one
 * that stays at zero shows a dash.
 */
@Component({
    selector: 'jhi-feature-usage-change',
    templateUrl: './feature-usage-change.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [FaIconComponent, TranslateDirective, ArtemisTranslatePipe, TumAetUiTooltipDirective],
})
export class FeatureUsageChangeComponent {
    readonly current = input.required<number>();
    readonly previous = input.required<number>();
    /** Percent suits a feature's use, whose size varies widely; the absolute count suits a headline of a few dozen features. */
    readonly mode = input<'percent' | 'absolute'>('percent');
    /** Whether a decrease is the good direction, as for the number of unused features. */
    readonly lowerIsBetter = input<boolean>(false);

    protected readonly faArrowUp = faArrowUp;
    protected readonly faArrowDown = faArrowDown;

    protected readonly difference = computed(() => this.current() - this.previous());

    /** The size of the move, or undefined when it is not a number worth showing. */
    protected readonly magnitude = computed<number | undefined>(() => {
        if (this.difference() === 0) {
            return undefined;
        }
        if (this.mode() === 'absolute') {
            return Math.abs(this.difference());
        }
        const percent = percentChange(this.current(), this.previous());
        // a move that rounds to nothing is no move: an arrow and a colour for 0% would claim a direction
        return percent === undefined || percent === 0 ? undefined : Math.abs(percent);
    });

    /** A feature that went from no use to some has nothing to compare against. */
    protected readonly isNew = computed(() => this.mode() === 'percent' && this.previous() === 0 && this.current() > 0);

    protected readonly isGood = computed(() => this.difference() > 0 !== this.lowerIsBetter());
}
