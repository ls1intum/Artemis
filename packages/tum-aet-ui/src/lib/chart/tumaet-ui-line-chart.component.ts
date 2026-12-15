import { TumAetUiChartClipPathComponent } from './tumaet-ui-chart-clip-path.component';
import { TumAetUiChartCanvasDirective } from './tumaet-ui-chart-canvas.directive';
import { chartDataRows, createChartVisibility, observeChartSize, visibleChartSeries } from './tumaet-ui-chart-state';
import { ChangeDetectionStrategy, Component, ElementRef, booleanAttribute, computed, inject, input, output, signal, viewChild } from '@angular/core';
import { TumAetUiChartDatumContext, TumAetUiChartSelectEvent, TumAetUiChartSeries, TumAetUiLineChartConfig } from './tumaet-ui-chart.types';
import { allIntegers, bandScale, finiteValues, linearScale, niceDomain } from './tumaet-ui-chart.scales';
import { CurvePoint, linearPath, monotoneCubicPath, segmentsOf } from './tumaet-ui-chart.curves';
import {
    ChartGridLine,
    ChartTick,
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

const POINT_RADIUS = 3;
/** Restrict selection to nearby points; hovering still covers the whole plot. */
const SELECT_RADIUS = 40;
/** Lines are drawn at the band centers, so the band needs no gap between neighbours. */
const LINE_CATEGORY_PADDING = 0;

interface LineView {
    key: string;
    paths: string[];
    color: string;
    dashed: boolean;
    points: { key: string; x: number; y: number; context: TumAetUiChartDatumContext }[];
}

let nextLineChartId = 0;

/**
 * Line chart rendered as inline SVG, with one line per series, for trends over ordered categories such as weeks.
 *
 * Hovering anywhere in the plot reports every series at the nearest category at once, which makes several lines comparable at a
 * glance. A series marked as `referenceLine` is drawn dashed and stays out of the legend, the tooltip and select events. The chart
 * fills its parent, so give the parent or the chart a height; a visually hidden table lists every value for assistive technology.
 */
@Component({
    selector: 'tumaet-ui-line-chart',
    templateUrl: './tumaet-ui-line-chart.component.html',
    styleUrls: ['./tumaet-ui-chart.layout.css', './tumaet-ui-line-chart.component.css'],
    imports: [
        TumAetUiChartClipPathComponent,
        TumAetUiChartCanvasDirective,
        TumAetUiChartAxesComponent,
        TumAetUiChartLegendComponent,
        TumAetUiChartTooltipComponent,
        TumAetUiChartDataTableComponent,
    ],
    changeDetection: ChangeDetectionStrategy.OnPush,
    host: { class: 'tumaet-ui-line-chart' },
})
export class TumAetUiLineChartComponent {
    private readonly hostElement = inject<ElementRef<HTMLElement>>(ElementRef);
    private readonly canvas = viewChild.required<ElementRef<SVGSVGElement>>('canvas');

    /** Category labels along the x axis, in order. The `data` of every series is index-aligned with them. */
    readonly labels = input.required<readonly string[]>();
    /**
     * Series to draw, each with one value per label and colored by `color`. An `undefined` value breaks the line unless
     * `config.spanGaps` is set. Only series with a `label` appear in the legend.
     */
    readonly series = input.required<readonly TumAetUiChartSeries[]>();
    /**
     * Axes, legend, tooltip and line style, all optional. By default the y axis fits the data instead of starting at zero (set
     * `yAxis.min` to change that), segments are straight, every point has a marker and the legend is hidden.
     */
    readonly config = input<TumAetUiLineChartConfig>({});
    /** Accessible name of the chart and caption of its hidden data table. Without it or `ariaLabelledBy`, the SVG is hidden from assistive technology. */
    readonly ariaLabel = input<string>();

    /** Names the chart from a visible heading instead of a literal label. */
    readonly ariaLabelledBy = input<string>();

    /**
     * Makes every point a focusable button named by its category and value, which Enter or Space selects, and shows a pointer cursor.
     * Name the chart as well: an unnamed chart hides its points from assistive technology. Clicks emit `dataSelect` either way.
     */
    readonly interactive = input(false, { transform: booleanAttribute });

    /**
     * Emits the selected point: a click selects the nearest point within 40px, and Enter or Space the focused one when `interactive` is
     * set. `seriesIndex` and `index` point into `series` and `labels`; the payload adds the labels, the value and the `meta` entry.
     * Reference lines never emit, and neither does a chart whose `config.points` is false.
     */
    readonly dataSelect = output<TumAetUiChartSelectEvent>();

    protected readonly pointRadius = POINT_RADIUS;

    /** Names an interactive datum for assistive technology; see {@link datumAccessibleName}. */
    protected accessibleName(context: TumAetUiChartDatumContext): string {
        return datumAccessibleName(context, this.series().length > 1);
    }

    private readonly size = observeChartSize(this.canvas);
    protected readonly hovered = signal<{ index: number; x: number; y: number; hostWidth: number; hostHeight: number } | undefined>(undefined);
    /** Series the reader switched off in the legend, by index. */
    private readonly visibility = createChartVisibility();
    private readonly hiddenSeries = this.visibility.hidden;
    protected readonly onLegendToggle = this.visibility.toggle;

    /** The series actually drawn, paired with their original index so meta and colors stay aligned. */
    private readonly visibleSeries = visibleChartSeries(this.series, this.hiddenSeries);

    /** Keep integer-valued series on whole-number ticks. */
    private readonly minTickStep = computed(() => (allIntegers(this.visibleSeries().flatMap(({ entry }) => [...entry.data])) ? 1 : 0));

    private readonly valueDomain = computed<[number, number]>(() => {
        const axis = this.config().yAxis;
        const values = finiteValues(this.visibleSeries().flatMap(({ entry }) => [...entry.data]));
        const dataMax = values.length ? Math.max(...values) : 0;
        const dataMin = values.length ? Math.min(...values) : 0;
        const [niceMin, niceMax] = niceDomain(dataMin, dataMax, 5, this.minTickStep());
        return [axis?.min ?? niceMin, axis?.max ?? niceMax];
    });

    private readonly valueTickLabels = computed<ValueTick[]>(() => {
        if ((this.config().yAxis?.display ?? true) === false) {
            return [];
        }
        const [min, max] = this.valueDomain();
        const format = this.config().yAxis?.tickFormatter;
        return linearScale([min, max], [0, 1])
            .ticks(5, this.minTickStep())
            .map((value) => ({ value, text: format ? format(value) : `${value}` }));
    });

    private readonly frame = computed(() =>
        cartesianFrame({
            size: this.size(),
            labels: (this.config().xAxis?.display ?? true) ? this.labels() : [],
            valueTicks: this.valueTickLabels(),
            horizontal: false,
            valueAxis: this.config().yAxis,
            categoryAxis: this.config().xAxis,
            xAxisTitle: this.config().xAxis?.label,
            yAxisTitle: this.config().yAxis?.label,
        }),
    );

    protected readonly plot = computed(() => this.frame().plot);
    /** Unique per instance, so charts sharing a page do not share a clip path. */
    protected readonly clipId = `tumaet-ui-line-chart-clip-${nextLineChartId++}`;

    private readonly valueScale = computed(() => {
        const [min, max] = this.valueDomain();
        return linearScale([min, max], [this.plot().height, 0]);
    });

    private readonly categoryScale = computed(() => bandScale(this.labels().length, this.plot().width, LINE_CATEGORY_PADDING));

    protected readonly lines = computed<LineView[]>(() => {
        const plot = this.plot();
        if (plot.width <= 0 || plot.height <= 0) {
            return [];
        }
        const categories = this.categoryScale();
        const valueScale = this.valueScale();
        const monotone = this.config().monotone ?? false;
        const spanGaps = this.config().spanGaps ?? false;
        const showPoints = this.config().points ?? true;

        return this.visibleSeries().map(({ entry, index: seriesIndex }) => {
            const positioned = this.labels().map<CurvePoint | undefined>((_, index) => {
                const value = entry.data[index];
                // Treat a value the scale cannot place as a gap rather than drawing the line to NaN.
                if (value === undefined || value === null || !Number.isFinite(value)) {
                    return undefined;
                }
                return { x: categories.center(index), y: valueScale(value) };
            });
            const build = monotone ? monotoneCubicPath : linearPath;
            const paths = segmentsOf(positioned, spanGaps).map(build);
            const color = entry.color ?? 'var(--tumaet-ui-primary-color)';
            return {
                key: `${seriesIndex}`,
                paths,
                color,
                dashed: entry.referenceLine ?? false,
                points:
                    showPoints && !entry.referenceLine
                        ? positioned.flatMap((point, index) =>
                              point
                                  ? [
                                        {
                                            key: `${seriesIndex}-${index}`,
                                            x: point.x,
                                            y: point.y,
                                            context: {
                                                seriesIndex,
                                                index,
                                                label: this.labels()[index],
                                                seriesLabel: entry.label,
                                                value: entry.data[index]!,
                                                meta: entry.meta?.[index],
                                            },
                                        },
                                    ]
                                  : [],
                          )
                        : [],
            };
        });
    });

    /** Points are buttons only on an interactive chart that draws them; without points, or with reference lines alone, the chart stays an image. */
    protected readonly hasPointButtons = computed(() => this.interactive() && this.lines().some((line) => line.points.length > 0));

    protected readonly gridLines = computed<ChartGridLine[]>(() =>
        (this.config().yAxis?.display ?? true) ? gridLineViews(this.plot(), this.valueScale(), this.valueTickLabels(), false) : [],
    );

    protected readonly ticks = computed<ChartTick[]>(() => {
        const plot = this.plot();
        const value = (this.config().yAxis?.display ?? true) ? valueTickViews(plot, this.valueScale(), this.valueTickLabels(), false) : [];
        const category =
            (this.config().xAxis?.display ?? true)
                ? categoryTickViews(
                      plot,
                      this.categoryScale(),
                      this.labels(),
                      false,
                      this.frame().rotateCategoryLabels,
                      this.config().xAxis?.tickFormatter,
                      this.frame().categoryLabelBudget,
                  )
                : [];
        return [...value, ...category];
    });

    protected readonly axisTitles = computed(() => axisTitleViews(this.plot(), this.frame().margin, this.config().xAxis?.label, this.config().yAxis?.label));

    protected readonly legendPosition = computed(() => legendPositionOf(this.config().legend));

    protected readonly legendItems = computed(() => seriesLegendItems(this.series(), this.hiddenSeries(), 'exclude'));

    /** The x coordinate of the guide drawn through the hovered category. */
    protected readonly guideX = computed(() => {
        const hovered = this.hovered();
        return hovered === undefined ? undefined : this.categoryScale().center(hovered.index);
    });

    protected readonly tooltip = computed(() => {
        const hovered = this.hovered();
        const config = this.config().tooltip;
        if (!hovered || config === false) {
            return undefined;
        }
        const contexts: TumAetUiChartDatumContext[] = [];
        this.visibleSeries().forEach(({ entry, index: seriesIndex }) => {
            const value = entry.data[hovered.index];
            // `lines` treats a non-finite value as a gap, so the tooltip must not report one either.
            if (entry.referenceLine || value === undefined || value === null || !Number.isFinite(value)) {
                return;
            }
            contexts.push({
                seriesIndex,
                index: hovered.index,
                label: this.labels()[hovered.index],
                seriesLabel: entry.label,
                value,
                meta: entry.meta?.[hovered.index],
            });
        });
        if (!contexts.length) {
            return undefined;
        }
        const title = config?.title ? config.title(contexts) : this.labels()[hovered.index];
        const lines = contexts.flatMap((context) => {
            const raw = config?.label ? config.label(context) : `${context.seriesLabel ? `${context.seriesLabel}: ` : ''}${context.value}`;
            return Array.isArray(raw) ? raw : [raw];
        });
        const after = config?.afterBody?.(contexts);
        return {
            title,
            lines: [...lines, ...(after ? (Array.isArray(after) ? after : [after]) : [])].filter((line) => line !== ''),
            ...placeTooltip(hovered),
        };
    });

    protected readonly accessibleRows = computed(() => chartDataRows(this.labels(), this.series()));

    /** Resolves a pointer position to the nearest category, so hovering anywhere reports a series. */
    protected onPlotMove(event: MouseEvent): void {
        const labels = this.labels();
        if (!labels.length) {
            return;
        }
        const canvas = this.canvas().nativeElement.getBoundingClientRect();
        const host = this.hostElement.nativeElement.getBoundingClientRect();
        const withinPlot = event.clientX - canvas.left - this.plot().left;
        const categories = this.categoryScale();
        let nearest = 0;
        let shortest = Number.POSITIVE_INFINITY;
        labels.forEach((_, index) => {
            const distance = Math.abs(categories.center(index) - withinPlot);
            if (distance < shortest) {
                shortest = distance;
                nearest = index;
            }
        });
        this.hovered.set({ index: nearest, x: event.clientX - host.left, y: event.clientY - host.top, hostWidth: host.width, hostHeight: host.height });
    }

    protected onPlotLeave(): void {
        this.hovered.set(undefined);
    }

    /** Keyboard activation of a focused point. */
    protected onPointSelect(context: TumAetUiChartDatumContext): void {
        const { seriesIndex, index, label, seriesLabel, value, meta } = context;
        this.dataSelect.emit({ seriesIndex, index, label, seriesLabel, value, meta });
    }

    protected onPlotClick(event: MouseEvent): void {
        const hovered = this.hovered();
        if (!hovered) {
            return;
        }
        const canvas = this.canvas().nativeElement.getBoundingClientRect();
        const plot = this.plot();
        const clickX = event.clientX - canvas.left - plot.left;
        const clickY = event.clientY - canvas.top - plot.top;
        let nearest: TumAetUiChartDatumContext | undefined;
        let shortest = Number.POSITIVE_INFINITY;
        for (const line of this.lines()) {
            for (const point of line.points) {
                const distance = Math.hypot(point.x - clickX, point.y - clickY);
                if (distance < shortest) {
                    shortest = distance;
                    nearest = point.context;
                }
            }
        }
        if (!nearest || shortest > SELECT_RADIUS) {
            return;
        }
        const { seriesIndex, index, label, seriesLabel, value, meta } = nearest;
        this.dataSelect.emit({ seriesIndex, index, label, seriesLabel, value, meta });
    }
}
