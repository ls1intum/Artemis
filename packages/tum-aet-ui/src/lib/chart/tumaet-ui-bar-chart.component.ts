import { TumAetUiChartClipPathComponent } from './tumaet-ui-chart-clip-path.component';
import { TumAetUiChartCanvasDirective } from './tumaet-ui-chart-canvas.directive';
import { chartDataRows, createChartVisibility, observeChartSize, visibleChartSeries } from './tumaet-ui-chart-state';
import { ChangeDetectionStrategy, Component, ElementRef, booleanAttribute, computed, inject, input, output, signal, viewChild } from '@angular/core';
import { TumAetUiBarChartConfig, TumAetUiChartAxisConfig, TumAetUiChartDatumContext, TumAetUiChartSelectEvent, TumAetUiChartSeries } from './tumaet-ui-chart.types';
import { allIntegers, bandScale, finiteValues, linearScale, niceDomain } from './tumaet-ui-chart.scales';
import {
    CATEGORY_PADDING,
    ChartGridLine,
    ChartTick,
    DATA_LABEL_GAP,
    TICK_FONT_SIZE,
    ValueTick,
    axisTitleViews,
    cartesianFrame,
    categoryTickViews,
    datumAccessibleName,
    gridLineViews,
    legendPositionOf,
    placeTooltip,
    seriesLegendItems,
    valueTickViews,
} from './tumaet-ui-chart.frame';
import { TumAetUiChartAxesComponent } from './tumaet-ui-chart-axes.component';
import { TumAetUiChartLegendComponent } from './tumaet-ui-chart-legend.component';
import { TumAetUiChartTooltipComponent } from './tumaet-ui-chart-tooltip.component';
import { TumAetUiChartDataTableComponent } from './tumaet-ui-chart-data-table.component';

const SERIES_GROUP_PADDING = 0.08;

/** A stacked total must ignore values the scale cannot place rather than turning the whole stack into NaN. */
function finiteOr0(value: number | undefined): number {
    return typeof value === 'number' && Number.isFinite(value) ? value : 0;
}

interface BarView {
    key: string;
    x: number;
    y: number;
    width: number;
    height: number;
    color: string;
    context: TumAetUiChartDatumContext;
    dataLabel?: { x: number; y: number; anchor: string; text: string };
}

let nextBarChartId = 0;

/**
 * Bar chart rendered as inline SVG, for comparing values across categories. Several series are grouped side by side, or stacked
 * with `config.stacked`; `config.horizontal` lays the bars sideways.
 *
 * The chart fills its parent, so give the parent or the chart a height. Every label is a real `<text>` node that can be selected
 * and copied, colors may be CSS custom properties that follow theme switches without a re-render, and a visually hidden table lists
 * every value for assistive technology.
 */
@Component({
    selector: 'tumaet-ui-bar-chart',
    templateUrl: './tumaet-ui-bar-chart.component.html',
    styleUrls: ['./tumaet-ui-chart.layout.css', './tumaet-ui-bar-chart.component.css'],
    imports: [
        TumAetUiChartClipPathComponent,
        TumAetUiChartCanvasDirective,
        TumAetUiChartAxesComponent,
        TumAetUiChartLegendComponent,
        TumAetUiChartTooltipComponent,
        TumAetUiChartDataTableComponent,
    ],
    changeDetection: ChangeDetectionStrategy.OnPush,
    host: { class: 'tumaet-ui-bar-chart' },
})
export class TumAetUiBarChartComponent {
    private readonly hostElement = inject<ElementRef<HTMLElement>>(ElementRef);
    /**
     * The plot is measured on the SVG itself rather than on the host, because a legend is a sibling
     * flex item: measuring the host would size the plot as if the legend's band were still free and
     * paint the axis labels underneath it.
     */
    private readonly canvas = viewChild.required<ElementRef<SVGSVGElement>>('canvas');

    /** Category labels, one per bar position. The `data` of every series is index-aligned with them. */
    readonly labels = input.required<readonly string[]>();
    /**
     * Series to draw, each with one value per label; `undefined` leaves the position empty. A single series can color each bar with
     * `colors`. Only series with a `label` appear in the legend.
     */
    readonly series = input.required<readonly TumAetUiChartSeries[]>();
    /**
     * Orientation, stacking, axes, legend, tooltip and data labels, all optional. By default the bars are vertical and grouped, the
     * value axis includes zero, the legend is hidden and hovering a bar shows its value.
     */
    readonly config = input<TumAetUiBarChartConfig>({});
    /** Accessible name of the chart and caption of its hidden data table. Without it or `ariaLabelledBy`, the SVG is hidden from assistive technology. */
    readonly ariaLabel = input<string>();

    /** Names the chart from a visible heading instead of a literal label. */
    readonly ariaLabelledBy = input<string>();

    /**
     * Makes every bar a focusable button named by its category and value, which Enter or Space selects, and shows a pointer cursor.
     * Name the chart as well: an unnamed chart hides its bars from assistive technology. Clicks emit `dataSelect` either way.
     */
    readonly interactive = input(false, { transform: booleanAttribute });

    /**
     * Emits the selected bar on click, or on Enter or Space when `interactive` is set. `seriesIndex` and `index` point into `series`
     * and `labels`, also while the legend hides series; the payload adds the labels, the value and the `meta` entry of the bar.
     */
    readonly dataSelect = output<TumAetUiChartSelectEvent>();

    /** Names an interactive datum for assistive technology; see {@link datumAccessibleName}. */
    protected accessibleName(context: TumAetUiChartDatumContext): string {
        return datumAccessibleName(context, this.series().length > 1);
    }

    private readonly size = observeChartSize(this.canvas);
    protected readonly hovered = signal<{ index: number; seriesIndex: number; x: number; y: number; hostWidth: number; hostHeight: number } | undefined>(undefined);
    /** Series the reader switched off in the legend, by index. */
    private readonly visibility = createChartVisibility();
    private readonly hiddenSeries = this.visibility.hidden;
    protected readonly onLegendToggle = this.visibility.toggle;

    /** The series actually drawn, paired with their original index so meta and colors stay aligned. */
    private readonly visibleSeries = visibleChartSeries(this.series, this.hiddenSeries);

    private readonly horizontal = computed(() => this.config().horizontal ?? false);
    private readonly stacked = computed(() => this.config().stacked ?? false);

    /** The axis carrying the numeric values: x for horizontal bars, y otherwise. */
    private readonly valueAxis = computed<TumAetUiChartAxisConfig | undefined>(() => (this.horizontal() ? this.config().xAxis : this.config().yAxis));
    private readonly categoryAxis = computed<TumAetUiChartAxisConfig | undefined>(() => (this.horizontal() ? this.config().yAxis : this.config().xAxis));

    /**
     * Whole numbers on the value axis mean the axis must not step in fractions: a "number of
     * submissions" axis running 0–3 would otherwise be labelled 0, 1, 1, 2, 2, 3 once the caller's
     * integer formatter collapsed the half steps.
     */
    private readonly minTickStep = computed(() => (allIntegers(this.visibleSeries().flatMap(({ entry }) => [...entry.data])) ? 1 : 0));

    private readonly valueDomain = computed<[number, number]>(() => {
        const axis = this.valueAxis();
        const percent = this.config().percentScale ?? false;
        const visible = this.visibleSeries().map(({ entry }) => entry);
        // A stack grows in both directions independently, so the extent is the tallest positive stack
        // and the deepest negative one, not their net total.
        const totals = this.stacked()
            ? this.labels().flatMap((_, index) => [
                  visible.reduce((sum, entry) => sum + Math.max(finiteOr0(entry.data[index]), 0), 0),
                  visible.reduce((sum, entry) => sum + Math.min(finiteOr0(entry.data[index]), 0), 0),
              ])
            : finiteValues(visible.flatMap((entry) => [...entry.data]));
        const dataMax = totals.length ? Math.max(...totals) : 0;
        const dataMin = totals.length ? Math.min(...totals) : 0;
        const [niceMin, niceMax] = niceDomain(Math.min(0, dataMin), dataMax, 5, this.minTickStep());
        return [axis?.min ?? niceMin, axis?.max ?? (percent ? 100 : niceMax)];
    });

    private readonly valueTickLabels = computed<ValueTick[]>(() => {
        if ((this.valueAxis()?.display ?? true) === false) {
            return [];
        }
        const [min, max] = this.valueDomain();
        const percent = this.config().percentScale ?? false;
        const format = this.valueAxis()?.tickFormatter ?? (percent ? (value: number | string) => `${value}%` : undefined);
        return linearScale([min, max], [0, 1])
            .ticks(5, this.minTickStep())
            .map((value) => ({ value, text: format ? format(value) : `${value}` }));
    });

    private readonly frame = computed(() =>
        cartesianFrame({
            size: this.size(),
            labels: (this.categoryAxis()?.display ?? true) ? this.labels() : [],
            valueTicks: this.valueTickLabels(),
            horizontal: this.horizontal(),
            valueAxis: this.valueAxis(),
            categoryAxis: this.categoryAxis(),
            xAxisTitle: this.config().xAxis?.label,
            yAxisTitle: this.config().yAxis?.label,
            valueEndPadding: this.config().dataLabels ? TICK_FONT_SIZE + DATA_LABEL_GAP : 0,
        }),
    );

    protected readonly plot = computed(() => this.frame().plot);
    /** Unique per instance, so charts sharing a page do not share a clip path. */
    protected readonly clipId = `tumaet-ui-bar-chart-clip-${nextBarChartId++}`;

    private readonly valueScale = computed(() => {
        const plot = this.plot();
        const [min, max] = this.valueDomain();
        return this.horizontal() ? linearScale([min, max], [0, plot.width]) : linearScale([min, max], [plot.height, 0]);
    });

    private readonly categoryScale = computed(() => {
        const plot = this.plot();
        return bandScale(this.labels().length, this.horizontal() ? plot.height : plot.width, CATEGORY_PADDING);
    });

    protected readonly bars = computed<BarView[]>(() => {
        const plot = this.plot();
        if (plot.width <= 0 || plot.height <= 0) {
            return [];
        }
        const horizontal = this.horizontal();
        const stacked = this.stacked();
        const labels = this.labels();
        const series = this.visibleSeries();
        const [min, max] = this.valueDomain();
        const categories = this.categoryScale();
        const valueScale = this.valueScale();

        const grouped = !stacked && series.length > 1;
        const groupScale = grouped ? bandScale(series.length, categories.bandwidth, SERIES_GROUP_PADDING) : undefined;
        const maxThickness = this.config().maxBarThickness ?? Number.POSITIVE_INFINITY;
        const thickness = Math.min(groupScale ? groupScale.bandwidth : categories.bandwidth, maxThickness);
        const dataLabels = this.config().dataLabels;

        // Positive and negative segments stack away from the baseline independently.
        const positiveOffsets = labels.map(() => 0);
        const negativeOffsets = labels.map(() => 0);
        const bars: BarView[] = [];

        series.forEach(({ entry, index: seriesIndex }, drawIndex) => {
            labels.forEach((label, index) => {
                const raw = entry.data[index];
                // A value the scale cannot place would be drawn at NaN, which blanks the whole chart.
                if (raw === undefined || raw === null || !Number.isFinite(raw)) {
                    return;
                }
                const bandStart = categories.position(index);
                const groupOffset = groupScale ? groupScale.position(drawIndex) : 0;
                const centering = (groupScale ? groupScale.bandwidth : categories.bandwidth) - thickness;
                const crossStart = bandStart + groupOffset + centering / 2;

                const offsets = raw < 0 ? negativeOffsets : positiveOffsets;
                const start = stacked ? offsets[index] : Math.min(Math.max(0, min), max);
                const end = stacked ? offsets[index] + raw : raw;
                if (stacked) {
                    offsets[index] = end;
                }
                const from = valueScale(start);
                const to = valueScale(end);

                const context: TumAetUiChartDatumContext = {
                    seriesIndex,
                    index,
                    label,
                    seriesLabel: entry.label,
                    value: raw,
                    meta: entry.meta?.[index],
                };
                const color = entry.colors?.[index % entry.colors.length] ?? entry.color ?? 'var(--tumaet-ui-primary-color)';

                const bar: BarView = horizontal
                    ? { key: `${seriesIndex}-${index}`, x: Math.min(from, to), y: crossStart, width: Math.abs(to - from), height: thickness, color, context }
                    : { key: `${seriesIndex}-${index}`, x: crossStart, y: Math.min(from, to), width: thickness, height: Math.abs(to - from), color, context };

                if (dataLabels) {
                    const text = dataLabels.formatter(raw, context);
                    bar.dataLabel = horizontal
                        ? { x: bar.x + bar.width + DATA_LABEL_GAP, y: bar.y + bar.height / 2, anchor: 'start', text }
                        : { x: bar.x + bar.width / 2, y: bar.y - DATA_LABEL_GAP, anchor: 'middle', text };
                }
                bars.push(bar);
            });
        });
        return bars;
    });

    protected readonly gridLines = computed<ChartGridLine[]>(() =>
        (this.valueAxis()?.display ?? true) ? gridLineViews(this.plot(), this.valueScale(), this.valueTickLabels(), this.horizontal()) : [],
    );

    protected readonly ticks = computed<ChartTick[]>(() => {
        const plot = this.plot();
        const horizontal = this.horizontal();
        const value = (this.valueAxis()?.display ?? true) ? valueTickViews(plot, this.valueScale(), this.valueTickLabels(), horizontal) : [];
        const category =
            (this.categoryAxis()?.display ?? true)
                ? categoryTickViews(
                      plot,
                      this.categoryScale(),
                      this.labels(),
                      horizontal,
                      this.frame().rotateCategoryLabels,
                      this.categoryAxis()?.tickFormatter,
                      this.frame().categoryLabelBudget,
                  )
                : [];
        return [...value, ...category];
    });

    protected readonly axisTitles = computed(() => axisTitleViews(this.plot(), this.frame().margin, this.config().xAxis?.label, this.config().yAxis?.label));

    protected readonly legendPosition = computed(() => legendPositionOf(this.config().legend));

    protected readonly legendItems = computed(() => seriesLegendItems(this.series(), this.hiddenSeries()));

    protected readonly tooltip = computed(() => {
        const hovered = this.hovered();
        const config = this.config().tooltip;
        if (!hovered || config === false) {
            return undefined;
        }
        const bar = this.bars().find((candidate) => candidate.context.index === hovered.index && candidate.context.seriesIndex === hovered.seriesIndex);
        if (!bar) {
            return undefined;
        }
        const context = bar.context;
        const title = config?.title ? config.title([context]) : context.label;
        const raw = config?.label ? config.label(context) : `${context.seriesLabel ? `${context.seriesLabel}: ` : ''}${context.value}`;
        const after = config?.afterBody?.([context]);
        const lines = [...(Array.isArray(raw) ? raw : [raw]), ...(after ? (Array.isArray(after) ? after : [after]) : [])].filter((line) => line !== '');
        return { title, lines, ...placeTooltip(hovered) };
    });

    protected readonly accessibleRows = computed(() => chartDataRows(this.labels(), this.series()));

    protected onBarEnter(bar: BarView, event: MouseEvent): void {
        const host = this.hostElement.nativeElement.getBoundingClientRect();
        this.hovered.set({
            index: bar.context.index,
            seriesIndex: bar.context.seriesIndex,
            x: event.clientX - host.left,
            y: event.clientY - host.top,
            hostWidth: host.width,
            hostHeight: host.height,
        });
    }

    protected onBarLeave(): void {
        this.hovered.set(undefined);
    }

    protected onBarSelect(bar: BarView): void {
        const { seriesIndex, index, label, seriesLabel, value, meta } = bar.context;
        this.dataSelect.emit({ seriesIndex, index, label, seriesLabel, value, meta });
    }
}
