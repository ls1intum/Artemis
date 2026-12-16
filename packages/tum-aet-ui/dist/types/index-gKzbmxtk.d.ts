import * as i0 from "@angular/core";
/** Configuration of a single chart axis. */
interface TumAetUiChartAxisConfig {
  /** Axis title rendered next to the ticks. */
  label?: string;
  min?: number;
  max?: number;
  /** Formats tick labels; receives the category label (category axis) or the numeric tick value (value axis). */
  tickFormatter?: (value: number | string) => string;
  /** Hides the axis entirely (ticks, title and grid). Defaults to true. */
  display?: boolean;
}
/**
 * One series of a chart. For a single-series bar chart, `colors` assigns a distinct color per
 * category; for grouped or stacked bars, `color` colors the whole series.
 *
 * Colors may be plain CSS colors or `var(--token)` references — unlike a canvas renderer, SVG
 * consumes custom properties directly, so no resolution step is needed and theme switches apply
 * without re-rendering.
 */
interface TumAetUiChartSeries {
  label?: string;
  data: readonly (number | undefined)[];
  color?: string;
  colors?: readonly string[];
  /** Arbitrary per-datum metadata, index-aligned with `data`, surfaced in tooltips and select events. */
  meta?: readonly unknown[];
  /**
   * Marks the series as a decorative marker such as an average line. It is drawn dashed and is
   * left out of the legend, the tooltip and select events.
   */
  referenceLine?: boolean;
}
/** A single hovered or clicked datum, passed to tooltip and data-label formatters. */
interface TumAetUiChartDatumContext {
  seriesIndex: number;
  index: number;
  label: string;
  seriesLabel?: string;
  value: number;
  meta?: unknown;
}
interface TumAetUiChartTooltipConfig {
  title?: (items: TumAetUiChartDatumContext[]) => string;
  label?: (item: TumAetUiChartDatumContext) => string | string[];
  /** Extra lines appended below the per-series lines, e.g. a shared note about the hovered category. */
  afterBody?: (items: TumAetUiChartDatumContext[]) => string | string[];
}
type TumAetUiChartLegendPosition = 'top' | 'right' | 'bottom' | 'left';
type TumAetUiChartLegendConfig = boolean | {
  position?: TumAetUiChartLegendPosition;
};
interface TumAetUiBarChartConfig {
  /** Renders horizontal bars: categories run down the y axis, values along the x axis. */
  horizontal?: boolean;
  /** Stacks series on top of each other instead of grouping them side by side. */
  stacked?: boolean;
  /** Treats the value axis as a percentage: ticks get a '%' suffix and the axis is capped at 100. */
  percentScale?: boolean;
  /** Caps a bar's cross-axis thickness in px, for slim summary bars that should not fill the container. */
  maxBarThickness?: number;
  xAxis?: TumAetUiChartAxisConfig;
  yAxis?: TumAetUiChartAxisConfig;
  /** Defaults to hidden. */
  legend?: TumAetUiChartLegendConfig;
  /** `false` disables tooltips; omitting it renders the default `label: value` tooltip. */
  tooltip?: false | TumAetUiChartTooltipConfig;
  /** Persistent labels drawn at the end of each bar. */
  dataLabels?: {
    formatter: (value: number, context: TumAetUiChartDatumContext) => string;
  };
}
interface TumAetUiChartSelectEvent {
  seriesIndex: number;
  index: number;
  label?: string;
  seriesLabel?: string;
  value?: number;
  meta?: unknown;
}
interface TumAetUiLineChartConfig {
  xAxis?: TumAetUiChartAxisConfig;
  yAxis?: TumAetUiChartAxisConfig;
  /** Defaults to hidden. */
  legend?: TumAetUiChartLegendConfig;
  /** `false` disables tooltips; omitting it renders the default `series: value` tooltip. */
  tooltip?: false | TumAetUiChartTooltipConfig;
  /** Monotone cubic interpolation instead of straight segments; never overshoots a data point. */
  monotone?: boolean;
  /** Draws straight across missing values instead of leaving a gap in the line. */
  spanGaps?: boolean;
  /** Draws a marker at every data point. Defaults to true. */
  points?: boolean;
}
interface TumAetUiDoughnutChartConfig {
  /** Width of the ring as a fraction of the radius. Defaults to 0.25; pass 1 for a full pie. */
  arcWidth?: number;
  /** Inset around the arc in px. Defaults to 20. */
  padding?: number;
  /** Defaults to hidden. */
  legend?: TumAetUiChartLegendConfig;
  tooltip?: false | TumAetUiChartTooltipConfig;
}
/** The drawing area inside the axis margins. All series coordinates are relative to its origin. */
interface ChartPlot {
  width: number;
  height: number;
  left: number;
  top: number;
}
interface ChartTick {
  key: string;
  text: string;
  x: number;
  y: number;
  anchor: string;
  /** Rotation in degrees around (x, y); 0 for upright labels. */
  rotate: number;
}
interface ChartGridLine {
  key: string;
  x1: number;
  y1: number;
  x2: number;
  y2: number;
}
interface ChartAxisTitle {
  text: string;
  x: number;
  y: number;
  rotate: number;
}
interface ChartLegendItem {
  key: string;
  label: string;
  color: string;
  /** The reader has switched this entry off, so its series or slice is left out of the chart. */
  hidden?: boolean;
}
interface TumAetUiChartDataTableRow {
  label: string;
  values: {
    seriesLabel?: string;
    value?: number;
  }[];
}
interface BarView {
  key: string;
  x: number;
  y: number;
  width: number;
  height: number;
  color: string;
  context: TumAetUiChartDatumContext;
  dataLabel?: {
    x: number;
    y: number;
    anchor: string;
    text: string;
  };
}
declare class TumAetUiBarChartComponent {
  private readonly hostElement;
  /**
   * The plot is measured on the SVG itself rather than on the host, because a legend is a sibling
   * flex item: measuring the host would size the plot as if the legend's band were still free and
   * paint the axis labels underneath it.
   */
  private readonly canvas;
  readonly labels: import("@angular/core").InputSignal<readonly string[]>;
  readonly series: import("@angular/core").InputSignal<readonly TumAetUiChartSeries[]>;
  readonly config: import("@angular/core").InputSignal<TumAetUiBarChartConfig>;
  readonly ariaLabel: import("@angular/core").InputSignal<string | undefined>;
  /** Names the chart from a visible heading instead of a literal label. */
  readonly ariaLabelledBy: import("@angular/core").InputSignal<string | undefined>;
  /** Marks bars as clickable, which shows a pointer cursor. `dataSelect` is emitted regardless. */
  readonly interactive: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  readonly dataSelect: import("@angular/core").OutputEmitterRef<TumAetUiChartSelectEvent>;
  /** Names an interactive datum for assistive technology; see {@link datumAccessibleName}. */
  protected accessibleName(context: TumAetUiChartDatumContext): string;
  private readonly size;
  protected readonly hovered: import("@angular/core").WritableSignal<{
    index: number;
    seriesIndex: number;
    x: number;
    y: number;
    hostWidth: number;
    hostHeight: number;
  } | undefined>;
  /** Series the reader switched off in the legend, by index. */
  private readonly visibility;
  private readonly hiddenSeries;
  protected readonly onLegendToggle: (key: string) => void;
  /** The series actually drawn, paired with their original index so meta and colors stay aligned. */
  private readonly visibleSeries;
  private readonly horizontal;
  private readonly stacked;
  /** The axis carrying the numeric values: x for horizontal bars, y otherwise. */
  private readonly valueAxis;
  private readonly categoryAxis;
  /**
   * Whole numbers on the value axis mean the axis must not step in fractions: a "number of
   * submissions" axis running 0–3 would otherwise be labelled 0, 1, 1, 2, 2, 3 once the caller's
   * integer formatter collapsed the half steps.
   */
  private readonly minTickStep;
  private readonly valueDomain;
  private readonly valueTickLabels;
  private readonly frame;
  protected readonly plot: import("@angular/core").Signal<ChartPlot>;
  /** Unique per instance, so charts sharing a page do not share a clip path. */
  protected readonly clipId: string;
  private readonly valueScale;
  private readonly categoryScale;
  protected readonly bars: import("@angular/core").Signal<BarView[]>;
  protected readonly gridLines: import("@angular/core").Signal<ChartGridLine[]>;
  protected readonly ticks: import("@angular/core").Signal<ChartTick[]>;
  protected readonly axisTitles: import("@angular/core").Signal<ChartAxisTitle[]>;
  protected readonly legendPosition: import("@angular/core").Signal<TumAetUiChartLegendPosition | undefined>;
  protected readonly legendItems: import("@angular/core").Signal<ChartLegendItem[]>;
  protected readonly tooltip: import("@angular/core").Signal<{
    x: number;
    y: number;
    below: boolean;
    title: string;
    lines: string[];
  } | undefined>;
  protected readonly accessibleRows: import("@angular/core").Signal<TumAetUiChartDataTableRow[]>;
  protected onBarEnter(bar: BarView, event: MouseEvent): void;
  protected onBarLeave(): void;
  protected onBarSelect(bar: BarView): void;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiBarChartComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiBarChartComponent, "tumaet-ui-bar-chart", never, {
    "labels": {
      "alias": "labels";
      "required": true;
      "isSignal": true;
    };
    "series": {
      "alias": "series";
      "required": true;
      "isSignal": true;
    };
    "config": {
      "alias": "config";
      "required": false;
      "isSignal": true;
    };
    "ariaLabel": {
      "alias": "ariaLabel";
      "required": false;
      "isSignal": true;
    };
    "ariaLabelledBy": {
      "alias": "ariaLabelledBy";
      "required": false;
      "isSignal": true;
    };
    "interactive": {
      "alias": "interactive";
      "required": false;
      "isSignal": true;
    };
  }, {
    "dataSelect": "dataSelect";
  }, never, never, true, never>;
}
interface SliceView {
  key: string;
  path: string;
  color: string;
  context: TumAetUiChartDatumContext;
}
/**
 * A doughnut chart rendered as inline SVG, drawn from the first series. An `arcWidth` of 1 fills the
 * ring completely and produces a pie chart.
 */
declare class TumAetUiDoughnutChartComponent {
  private readonly hostElement;
  private readonly canvas;
  readonly labels: import("@angular/core").InputSignal<readonly string[]>;
  readonly series: import("@angular/core").InputSignal<readonly TumAetUiChartSeries[]>;
  readonly config: import("@angular/core").InputSignal<TumAetUiDoughnutChartConfig>;
  readonly ariaLabel: import("@angular/core").InputSignal<string | undefined>;
  /** Names the chart from a visible heading instead of a literal label. */
  readonly ariaLabelledBy: import("@angular/core").InputSignal<string | undefined>;
  /** Marks slices as clickable, which shows a pointer cursor. `dataSelect` is emitted regardless. */
  readonly interactive: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  readonly dataSelect: import("@angular/core").OutputEmitterRef<TumAetUiChartSelectEvent>;
  private readonly size;
  protected readonly hovered: import("@angular/core").WritableSignal<{
    index: number;
    x: number;
    y: number;
    hostWidth: number;
    hostHeight: number;
  } | undefined>;
  /** Slices the reader switched off in the legend, by index. */
  private readonly visibility;
  private readonly hiddenSlices;
  protected readonly onLegendToggle: (key: string) => void;
  private readonly primarySeries;
  protected readonly slices: import("@angular/core").Signal<SliceView[]>;
  protected readonly legendPosition: import("@angular/core").Signal<TumAetUiChartLegendPosition | undefined>;
  /** A doughnut's legend names the slices rather than the series, so it follows the categories. */
  protected readonly legendItems: import("@angular/core").Signal<ChartLegendItem[]>;
  protected readonly tooltip: import("@angular/core").Signal<{
    x: number;
    y: number;
    below: boolean;
    title: string;
    lines: string[];
  } | undefined>;
  protected readonly accessibleRows: import("@angular/core").Signal<{
    label: string;
    values: {
      seriesLabel: string | undefined;
      value: number | undefined;
    }[];
  }[]>;
  protected onSliceEnter(slice: SliceView, event: MouseEvent): void;
  protected onSliceLeave(): void;
  protected onSliceSelect(slice: SliceView): void;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiDoughnutChartComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiDoughnutChartComponent, "tumaet-ui-doughnut-chart", never, {
    "labels": {
      "alias": "labels";
      "required": true;
      "isSignal": true;
    };
    "series": {
      "alias": "series";
      "required": true;
      "isSignal": true;
    };
    "config": {
      "alias": "config";
      "required": false;
      "isSignal": true;
    };
    "ariaLabel": {
      "alias": "ariaLabel";
      "required": false;
      "isSignal": true;
    };
    "ariaLabelledBy": {
      "alias": "ariaLabelledBy";
      "required": false;
      "isSignal": true;
    };
    "interactive": {
      "alias": "interactive";
      "required": false;
      "isSignal": true;
    };
  }, {
    "dataSelect": "dataSelect";
  }, never, never, true, never>;
}
interface LineView {
  key: string;
  paths: string[];
  color: string;
  dashed: boolean;
  points: {
    key: string;
    x: number;
    y: number;
    context: TumAetUiChartDatumContext;
  }[];
}
/**
 * A line chart rendered as inline SVG, with one line per series.
 *
 * Hovering reports every series at the hovered category at once, which is what makes several lines
 * comparable at a glance; a series marked as a reference line is drawn dashed and stays out of the
 * legend, the tooltip and select events.
 */
declare class TumAetUiLineChartComponent {
  private readonly hostElement;
  private readonly canvas;
  readonly labels: import("@angular/core").InputSignal<readonly string[]>;
  readonly series: import("@angular/core").InputSignal<readonly TumAetUiChartSeries[]>;
  readonly config: import("@angular/core").InputSignal<TumAetUiLineChartConfig>;
  readonly ariaLabel: import("@angular/core").InputSignal<string | undefined>;
  /** Names the chart from a visible heading instead of a literal label. */
  readonly ariaLabelledBy: import("@angular/core").InputSignal<string | undefined>;
  /** Marks points as clickable, which shows a pointer cursor. `dataSelect` is emitted regardless. */
  readonly interactive: import("@angular/core").InputSignalWithTransform<boolean, unknown>;
  readonly dataSelect: import("@angular/core").OutputEmitterRef<TumAetUiChartSelectEvent>;
  protected readonly pointRadius = 3;
  /** Names an interactive datum for assistive technology; see {@link datumAccessibleName}. */
  protected accessibleName(context: TumAetUiChartDatumContext): string;
  private readonly size;
  protected readonly hovered: import("@angular/core").WritableSignal<{
    index: number;
    x: number;
    y: number;
    hostWidth: number;
    hostHeight: number;
  } | undefined>;
  /** Series the reader switched off in the legend, by index. */
  private readonly visibility;
  private readonly hiddenSeries;
  protected readonly onLegendToggle: (key: string) => void;
  /** The series actually drawn, paired with their original index so meta and colors stay aligned. */
  private readonly visibleSeries;
  /** Keep integer-valued series on whole-number ticks. */
  private readonly minTickStep;
  private readonly valueDomain;
  private readonly valueTickLabels;
  private readonly frame;
  protected readonly plot: import("@angular/core").Signal<ChartPlot>;
  /** Unique per instance, so charts sharing a page do not share a clip path. */
  protected readonly clipId: string;
  private readonly valueScale;
  private readonly categoryScale;
  protected readonly lines: import("@angular/core").Signal<LineView[]>;
  protected readonly gridLines: import("@angular/core").Signal<ChartGridLine[]>;
  protected readonly ticks: import("@angular/core").Signal<ChartTick[]>;
  protected readonly axisTitles: import("@angular/core").Signal<ChartAxisTitle[]>;
  protected readonly legendPosition: import("@angular/core").Signal<TumAetUiChartLegendPosition | undefined>;
  protected readonly legendItems: import("@angular/core").Signal<ChartLegendItem[]>;
  /** The x coordinate of the guide drawn through the hovered category. */
  protected readonly guideX: import("@angular/core").Signal<number | undefined>;
  protected readonly tooltip: import("@angular/core").Signal<{
    x: number;
    y: number;
    below: boolean;
    title: string;
    lines: string[];
  } | undefined>;
  protected readonly accessibleRows: import("@angular/core").Signal<TumAetUiChartDataTableRow[]>;
  /** Resolves a pointer position to the nearest category, so hovering anywhere reports a series. */
  protected onPlotMove(event: MouseEvent): void;
  protected onPlotLeave(): void;
  /** Keyboard activation of a focused point. */
  protected onPointSelect(context: TumAetUiChartDatumContext): void;
  protected onPlotClick(event: MouseEvent): void;
  static ɵfac: i0.ɵɵFactoryDeclaration<TumAetUiLineChartComponent, never>;
  static ɵcmp: i0.ɵɵComponentDeclaration<TumAetUiLineChartComponent, "tumaet-ui-line-chart", never, {
    "labels": {
      "alias": "labels";
      "required": true;
      "isSignal": true;
    };
    "series": {
      "alias": "series";
      "required": true;
      "isSignal": true;
    };
    "config": {
      "alias": "config";
      "required": false;
      "isSignal": true;
    };
    "ariaLabel": {
      "alias": "ariaLabel";
      "required": false;
      "isSignal": true;
    };
    "ariaLabelledBy": {
      "alias": "ariaLabelledBy";
      "required": false;
      "isSignal": true;
    };
    "interactive": {
      "alias": "interactive";
      "required": false;
      "isSignal": true;
    };
  }, {
    "dataSelect": "dataSelect";
  }, never, never, true, never>;
}
export { TumAetUiChartAxisConfig as a, TumAetUiChartLegendPosition as c, TumAetUiChartTooltipConfig as d, TumAetUiDoughnutChartConfig as f, TumAetUiBarChartConfig as i, TumAetUiChartSelectEvent as l, TumAetUiDoughnutChartComponent as n, TumAetUiChartDatumContext as o, TumAetUiLineChartConfig as p, TumAetUiBarChartComponent as r, TumAetUiChartLegendConfig as s, TumAetUiLineChartComponent as t, TumAetUiChartSeries as u };