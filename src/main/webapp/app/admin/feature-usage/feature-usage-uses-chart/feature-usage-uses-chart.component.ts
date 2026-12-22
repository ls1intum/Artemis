import { DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { TranslateService } from '@ngx-translate/core';
import { map } from 'rxjs';

import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

const WIDTH = 600;
const HEIGHT = 160;
const PADDING = 6;
const MILLISECONDS_PER_DAY = 24 * 60 * 60 * 1000;
const X_TICKS = 5;

/** Rounds up to 1, 2 or 5 times a power of ten, so the axis ends on a number a person would have picked. */
function niceMax(value: number): number {
    const magnitude = 10 ** Math.floor(Math.log10(value));
    const fraction = value / magnitude;
    return (fraction <= 1 ? 1 : fraction <= 2 ? 2 : fraction <= 5 ? 5 : 10) * magnitude;
}

/**
 * The use of the whole catalogue over the selected period, and the period before it drawn dashed on the same axis, which is
 * the first thing the page has to say: is Artemis being used more or less than it was.
 *
 * Drawn by hand, because it is two lines on one axis and the kit's chart would bring a legend, tooltips and animation to a
 * picture that needs none. The two series are cut into the same slices by the server, so they line up index for index.
 */
@Component({
    selector: 'jhi-feature-usage-uses-chart',
    templateUrl: './feature-usage-uses-chart.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [DecimalPipe, ArtemisTranslatePipe],
})
export class FeatureUsageUsesChartComponent {
    private readonly translateService = inject(TranslateService);

    /** Actions and views per slice of the period, oldest first. */
    readonly current = input.required<number[]>();
    /** The same for the period before, drawn only when it was recorded in full. */
    readonly previous = input<number[]>([]);
    /** The first day of the period, as `YYYY-MM-DD`, from which the labels of the axis are counted. */
    readonly from = input.required<string>();
    readonly days = input.required<number>();

    protected readonly width = WIDTH;
    protected readonly height = HEIGHT;

    private readonly language = toSignal(this.translateService.onLangChange.pipe(map((event) => event.lang)), { initialValue: this.translateService.getCurrentLang() ?? '' });

    protected readonly axisMax = computed(() => niceMax(Math.max(1, ...this.current(), ...this.previous())));

    /** The gridlines and the numbers beside them: the top of the axis, its middle and zero. */
    protected readonly yTicks = computed(() => [this.axisMax(), this.axisMax() / 2, 0]);

    protected readonly currentPoints = computed(() => this.pointsOf(this.current()));

    protected readonly previousPoints = computed(() => (this.previous().length ? this.pointsOf(this.previous()) : ''));

    /** A few dates under the axis, each the first day of the slice it sits under and placed at that slice's point of the line. */
    protected readonly xLabels = computed(() => {
        this.language();
        const count = this.current().length;
        const sliceDays = Math.ceil(this.days() / count);
        const firstDay = Date.parse(`${this.from()}T00:00:00Z`);
        const format = new Intl.DateTimeFormat(this.translateService.getCurrentLang() || undefined, { month: 'short', day: 'numeric', timeZone: 'UTC' });
        const ticks = Math.min(X_TICKS, count);
        return Array.from({ length: ticks }, (_, tick) => {
            const index = count === 1 ? 0 : Math.round((tick * (count - 1)) / (ticks - 1 || 1));
            const percent = count === 1 ? 50 : (index / (count - 1)) * 100;
            return { text: format.format(new Date(firstDay + index * sliceDays * MILLISECONDS_PER_DAY)), percent };
        });
    });

    /** What the picture says, for those who cannot see it: the total of both periods. */
    protected readonly summary = computed(() => ({
        current: this.current().reduce((total, value) => total + value, 0),
        previous: this.previous().reduce((total, value) => total + value, 0),
    }));

    private pointsOf(values: number[]): string {
        const max = this.axisMax();
        return values
            .map((value, index) => {
                const x = values.length > 1 ? (index * WIDTH) / (values.length - 1) : WIDTH / 2;
                const y = HEIGHT - PADDING - (value / max) * (HEIGHT - 2 * PADDING);
                return `${x.toFixed(1)},${y.toFixed(1)}`;
            })
            .join(' ');
    }
}
