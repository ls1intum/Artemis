import { TumAetUiChartCanvasDirective } from './tumaet-ui-chart-canvas.directive';
import { createChartVisibility, observeChartSize } from './tumaet-ui-chart-state';
import { ChangeDetectionStrategy, Component, ElementRef, booleanAttribute, computed, inject, input, output, signal, viewChild } from '@angular/core';
import { TumAetUiChartDatumContext, TumAetUiChartSelectEvent, TumAetUiChartSeries, TumAetUiDoughnutChartConfig } from './tumaet-ui-chart.types';
import { arcPath, sliceAngles } from './tumaet-ui-chart.arcs';
import { ChartLegendItem, legendPositionOf, placeTooltip } from './tumaet-ui-chart.frame';
import { TumAetUiChartLegendComponent } from './tumaet-ui-chart-legend.component';
import { TumAetUiChartTooltipComponent } from './tumaet-ui-chart-tooltip.component';
import { TumAetUiChartDataTableComponent } from './tumaet-ui-chart-data-table.component';

const DEFAULT_ARC_WIDTH = 0.25;
const DEFAULT_PADDING = 20;

interface SliceView {
    key: string;
    path: string;
    color: string;
    context: TumAetUiChartDatumContext;
}

/**
 * Doughnut chart rendered as inline SVG, for the shares of a whole. It draws only the first series, one slice per value; a
 * `config.arcWidth` of 1 fills the ring and produces a pie chart.
 *
 * The chart fills its parent, so give the parent or the chart a height; the ring fits the shorter side. Its legend names the
 * slices. Give every value a label: a visually hidden table lists the values for assistive technology, one row per label.
 */
@Component({
    selector: 'tumaet-ui-doughnut-chart',
    templateUrl: './tumaet-ui-doughnut-chart.component.html',
    styleUrls: ['./tumaet-ui-chart.layout.css', './tumaet-ui-doughnut-chart.component.css'],
    imports: [TumAetUiChartCanvasDirective, TumAetUiChartLegendComponent, TumAetUiChartTooltipComponent, TumAetUiChartDataTableComponent],
    changeDetection: ChangeDetectionStrategy.OnPush,
    host: { class: 'tumaet-ui-doughnut-chart' },
})
export class TumAetUiDoughnutChartComponent {
    private readonly hostElement = inject<ElementRef<HTMLElement>>(ElementRef);
    private readonly canvas = viewChild.required<ElementRef<SVGSVGElement>>('canvas');

    /** Slice labels, index-aligned with the `data` of the first series. */
    readonly labels = input.required<readonly string[]>();
    /** Only the first series is drawn: its `data` sizes the slices and its `colors` colors them. Missing and negative values draw no slice. */
    readonly series = input.required<readonly TumAetUiChartSeries[]>();
    /** Ring width, padding, legend and tooltip, all optional. By default the ring is a quarter of the radius wide and the legend is hidden. */
    readonly config = input<TumAetUiDoughnutChartConfig>({});
    /** Accessible name of the chart and caption of its hidden data table. Without it or `ariaLabelledBy`, the SVG is hidden from assistive technology. */
    readonly ariaLabel = input<string>();

    /** Names the chart from a visible heading instead of a literal label. */
    readonly ariaLabelledBy = input<string>();

    /** Marks slices as clickable, which shows a pointer cursor. `dataSelect` is emitted regardless. */
    readonly interactive = input(false, { transform: booleanAttribute });

    /**
     * Emits the clicked slice: `index` points into `labels`, `seriesIndex` is always 0, and the payload adds the labels, the value and
     * the `meta` entry. Slices cannot be focused, so a keyboard cannot select them.
     */
    readonly dataSelect = output<TumAetUiChartSelectEvent>();

    private readonly size = observeChartSize(this.canvas);
    protected readonly hovered = signal<{ index: number; x: number; y: number; hostWidth: number; hostHeight: number } | undefined>(undefined);
    /** Slices the reader switched off in the legend, by index. */
    private readonly visibility = createChartVisibility();
    private readonly hiddenSlices = this.visibility.hidden;
    protected readonly onLegendToggle = this.visibility.toggle;

    private readonly primarySeries = computed<TumAetUiChartSeries | undefined>(() => this.series()[0]);

    protected readonly slices = computed<SliceView[]>(() => {
        const { width, height } = this.size();
        const series = this.primarySeries();
        if (!series || width <= 0 || height <= 0) {
            return [];
        }
        const padding = this.config().padding ?? DEFAULT_PADDING;
        const outerRadius = Math.max(Math.min(width, height) / 2 - padding, 0);
        const arcWidth = this.config().arcWidth ?? DEFAULT_ARC_WIDTH;
        const innerRadius = outerRadius * (1 - Math.min(Math.max(arcWidth, 0), 1));
        const centerX = width / 2;
        const centerY = height / 2;

        // A hidden slice contributes nothing, so the remaining slices grow to fill the ring. A negative
        // value cannot be expressed as a share of a circle either, so it too is drawn as no arc at all;
        // the tooltip and the data table still report what the caller passed rather than hiding it.
        const values = series.data.map((value, index) => (this.hiddenSlices().has(`${index}`) ? 0 : (value ?? 0)));
        return sliceAngles(values).map((slice, index) => ({
            key: `${index}`,
            path: arcPath(centerX, centerY, innerRadius, outerRadius, slice.startAngle, slice.endAngle),
            color: series.colors?.[index % series.colors.length] ?? series.color ?? 'var(--tumaet-ui-primary-color)',
            context: {
                seriesIndex: 0,
                index,
                label: this.labels()[index] ?? '',
                seriesLabel: series.label,
                value: values[index],
                meta: series.meta?.[index],
            },
        }));
    });

    protected readonly legendPosition = computed(() => legendPositionOf(this.config().legend));

    /** A doughnut's legend names the slices rather than the series, so it follows the categories. */
    protected readonly legendItems = computed<ChartLegendItem[]>(() =>
        this.slices().map((slice) => ({ key: slice.key, label: slice.context.label, color: slice.color, hidden: this.hiddenSlices().has(slice.key) })),
    );

    protected readonly tooltip = computed(() => {
        const hovered = this.hovered();
        const config = this.config().tooltip;
        if (!hovered || config === false) {
            return undefined;
        }
        const slice = this.slices()[hovered.index];
        if (!slice) {
            return undefined;
        }
        const context = slice.context;
        const title = config?.title ? config.title([context]) : context.label;
        const raw = config?.label ? config.label(context) : `${context.value}`;
        const after = config?.afterBody?.([context]);
        const lines = [...(Array.isArray(raw) ? raw : [raw]), ...(after ? (Array.isArray(after) ? after : [after]) : [])].filter((line) => line !== '');
        return { title, lines, ...placeTooltip(hovered) };
    });

    protected readonly accessibleRows = computed(() =>
        this.labels().map((label, index) => ({
            label,
            values: [{ seriesLabel: this.primarySeries()?.label, value: this.primarySeries()?.data[index] }],
        })),
    );

    protected onSliceEnter(slice: SliceView, event: MouseEvent): void {
        const host = this.hostElement.nativeElement.getBoundingClientRect();
        this.hovered.set({ index: slice.context.index, x: event.clientX - host.left, y: event.clientY - host.top, hostWidth: host.width, hostHeight: host.height });
    }

    protected onSliceLeave(): void {
        this.hovered.set(undefined);
    }

    protected onSliceSelect(slice: SliceView): void {
        const { seriesIndex, index, label, seriesLabel, value, meta } = slice.context;
        this.dataSelect.emit({ seriesIndex, index, label, seriesLabel, value, meta });
    }
}
