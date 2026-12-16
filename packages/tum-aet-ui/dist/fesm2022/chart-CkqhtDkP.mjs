import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, DestroyRef, Directive, ElementRef, afterNextRender, booleanAttribute, computed, inject, input, output, signal, viewChild } from "@angular/core";
var TumAetUiChartClipPathComponent = class TumAetUiChartClipPathComponent {
	clipId = input.required(...ngDevMode ? [{ debugName: "clipId" }] : /* istanbul ignore next */ []);
	plot = input.required(...ngDevMode ? [{ debugName: "plot" }] : /* istanbul ignore next */ []);
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiChartClipPathComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.1.0",
		version: "22.3.2",
		type: TumAetUiChartClipPathComponent,
		isStandalone: true,
		selector: "defs[tumAetUiChartClipPath]",
		inputs: {
			clipId: {
				classPropertyName: "clipId",
				publicName: "clipId",
				isSignal: true,
				isRequired: true,
				transformFunction: null
			},
			plot: {
				classPropertyName: "plot",
				publicName: "plot",
				isSignal: true,
				isRequired: true,
				transformFunction: null
			}
		},
		ngImport: i0,
		template: `
        <svg:clipPath [attr.id]="clipId()">
            <svg:rect [attr.width]="plot().width" [attr.height]="plot().height" />
        </svg:clipPath>
    `,
		isInline: true,
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiChartClipPathComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "defs[tumAetUiChartClipPath]",
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: `
        <svg:clipPath [attr.id]="clipId()">
            <svg:rect [attr.width]="plot().width" [attr.height]="plot().height" />
        </svg:clipPath>
    `
		}]
	}],
	propDecorators: {
		clipId: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "clipId",
				required: true
			}]
		}],
		plot: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "plot",
				required: true
			}]
		}]
	}
});
var TumAetUiChartCanvasDirective = class TumAetUiChartCanvasDirective {
	ariaLabel = input(...ngDevMode ? [void 0, { debugName: "ariaLabel" }] : /* istanbul ignore next */ []);
	ariaLabelledBy = input(...ngDevMode ? [void 0, { debugName: "ariaLabelledBy" }] : /* istanbul ignore next */ []);
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiChartCanvasDirective,
		deps: [],
		target: i0.ɵɵFactoryTarget.Directive
	});
	static ɵdir = i0.ɵɵngDeclareDirective({
		minVersion: "17.1.0",
		version: "22.3.2",
		type: TumAetUiChartCanvasDirective,
		isStandalone: true,
		selector: "svg[tumAetUiChartCanvas]",
		inputs: {
			ariaLabel: {
				classPropertyName: "ariaLabel",
				publicName: "ariaLabel",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			ariaLabelledBy: {
				classPropertyName: "ariaLabelledBy",
				publicName: "ariaLabelledBy",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		host: {
			attributes: { "role": "img" },
			properties: {
				"attr.aria-label": "ariaLabel()",
				"attr.aria-labelledby": "ariaLabelledBy()",
				"attr.aria-hidden": "ariaLabel() || ariaLabelledBy() ? undefined : true"
			},
			classAttribute: "tumaet-ui-chart-canvas"
		},
		ngImport: i0
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiChartCanvasDirective,
	decorators: [{
		type: Directive,
		args: [{
			selector: "svg[tumAetUiChartCanvas]",
			host: {
				class: "tumaet-ui-chart-canvas",
				role: "img",
				"[attr.aria-label]": "ariaLabel()",
				"[attr.aria-labelledby]": "ariaLabelledBy()",
				"[attr.aria-hidden]": "ariaLabel() || ariaLabelledBy() ? undefined : true"
			}
		}]
	}],
	propDecorators: {
		ariaLabel: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "ariaLabel",
				required: false
			}]
		}],
		ariaLabelledBy: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "ariaLabelledBy",
				required: false
			}]
		}]
	}
});
function observeChartSize(canvas) {
	const destroyRef = inject(DestroyRef);
	const size = signal({
		width: 0,
		height: 0
	}, ...ngDevMode ? [{ debugName: "size" }] : /* istanbul ignore next */ []);
	let observer;
	afterNextRender(() => {
		const element = canvas().nativeElement;
		const rect = element.getBoundingClientRect();
		size.set({
			width: rect.width,
			height: rect.height
		});
		if (typeof ResizeObserver === "undefined") return;
		observer = new ResizeObserver((entries) => {
			const box = entries[0]?.contentRect;
			if (box) size.set({
				width: box.width,
				height: box.height
			});
		});
		observer.observe(element);
	});
	destroyRef.onDestroy(() => observer?.disconnect());
	return size.asReadonly();
}
function createChartVisibility() {
	const hidden = signal(/* @__PURE__ */ new Set(), ...ngDevMode ? [{ debugName: "hidden" }] : /* istanbul ignore next */ []);
	return {
		hidden: hidden.asReadonly(),
		toggle(key) {
			hidden.update((current) => {
				const next = new Set(current);
				if (!next.delete(key)) next.add(key);
				return next;
			});
		}
	};
}
function visibleChartSeries(series, hidden) {
	return computed(() => series().map((entry, index) => ({
		entry,
		index
	})).filter(({ index }) => !hidden().has(`${index}`)));
}
function chartDataRows(labels, series) {
	return labels.map((label, index) => ({
		label,
		values: series.map((entry) => ({
			seriesLabel: entry.label,
			value: entry.data[index]
		}))
	}));
}
function bandScale(count, size, padding = .25) {
	const step = size / Math.max(count, 1);
	const bandwidth = Math.max(step * (1 - padding), 0);
	const offset = (step - bandwidth) / 2;
	const position = (index) => index * step + offset;
	return {
		position,
		bandwidth,
		center: (index) => position(index) + bandwidth / 2
	};
}
const E10 = Math.sqrt(50);
const E5 = Math.sqrt(10);
const E2 = Math.sqrt(2);
function tickStep(start, stop, count, minStep = 0) {
	const rough = Math.abs(stop - start) / Math.max(count, 1);
	if (!Number.isFinite(rough) || rough === 0) return Math.max(1, minStep);
	const power = Math.pow(10, Math.floor(Math.log10(rough)));
	const error = rough / power;
	let step = power;
	if (error >= E10) step = power * 10;
	else if (error >= E5) step = power * 5;
	else if (error >= E2) step = power * 2;
	return minStep > 0 ? Math.max(minStep, Math.ceil(step / minStep) * minStep) : step;
}
function roundToStep(value, step) {
	const decimals = Math.max(0, -Math.floor(Math.log10(step)) + 1);
	return Number(value.toFixed(Math.min(decimals, 20)));
}
function niceDomain(min, max, count = 5, minStep = 0) {
	if (!Number.isFinite(min) || !Number.isFinite(max)) return [0, 1];
	if (min === max) return min === 0 ? [0, 1] : [Math.min(0, min), Math.max(0, max)];
	const step = tickStep(min, max, count, minStep);
	return [roundToStep(Math.floor(min / step) * step, step), roundToStep(Math.ceil(max / step) * step, step)];
}
function linearScale(domain, range) {
	const [d0, d1] = domain;
	const [r0, r1] = range;
	const span = d1 - d0;
	const scale = ((value) => span === 0 ? r0 : r0 + (value - d0) / span * (r1 - r0));
	scale.domain = domain;
	scale.ticks = (count = 5, minStep = 0) => {
		if (span === 0) return Number.isFinite(d0) ? [d0] : [];
		const step = tickStep(d0, d1, count, minStep);
		const first = Math.ceil(d0 / step);
		const last = Math.floor(d1 / step);
		if (!Number.isFinite(first) || !Number.isFinite(last)) return [];
		const result = [];
		for (let i = first; i <= last; i++) result.push(roundToStep(i * step, step));
		return result;
	};
	return scale;
}
function approximateTextWidth(text, fontSize) {
	return text.length * fontSize * .58;
}
function allIntegers(values) {
	return values.every((value) => value === void 0 || Number.isInteger(value));
}
function finiteValues(values) {
	return values.filter((value) => typeof value === "number" && Number.isFinite(value));
}
const CATEGORY_PADDING = .25;
const MAX_CATEGORY_AXIS_SHARE = .33;
const ROTATED_LABEL_PROJECTION = .72;
function titleAllowance(title) {
	return title ? 18 : 0;
}
function cartesianFrame(input) {
	const valueAxisVisible = input.valueAxis?.display ?? true;
	const categoryAxisVisible = input.categoryAxis?.display ?? true;
	const valueTickWidth = valueAxisVisible ? Math.max(...input.valueTicks.map((tick) => approximateTextWidth(tick.text, 11)), 0) : 0;
	const format = input.categoryAxis?.tickFormatter;
	const categoryLabelWidth = categoryAxisVisible ? Math.max(...input.labels.map((label) => approximateTextWidth(format ? format(label) : label, 11)), 0) : 0;
	const endPadding = input.valueEndPadding ?? 0;
	let margin;
	let rotateCategoryLabels = false;
	let rotatedHeight = 0;
	if (input.horizontal) {
		const categoryAllowance = Math.min(categoryLabelWidth, input.size.width * MAX_CATEGORY_AXIS_SHARE);
		margin = {
			top: 8,
			right: 8 + endPadding,
			bottom: (valueAxisVisible ? 17 : 0) + titleAllowance(input.xAxisTitle),
			left: categoryAllowance + 6 + titleAllowance(input.yAxisTitle)
		};
	} else {
		const available = Math.max(input.size.width - valueTickWidth - 6 - 8, 1);
		const required = input.labels.reduce((sum, label) => sum + approximateTextWidth(format ? format(label) : label, 11) + 8, 0);
		rotateCategoryLabels = categoryAxisVisible && required > available;
		rotatedHeight = Math.min(categoryLabelWidth * ROTATED_LABEL_PROJECTION, Math.max(input.size.height * MAX_CATEGORY_AXIS_SHARE, 0));
		const categoryBandHeight = categoryAxisVisible ? (rotateCategoryLabels ? rotatedHeight : 11) + 6 : 0;
		margin = {
			top: 8 + endPadding,
			right: 8,
			bottom: categoryBandHeight + titleAllowance(input.xAxisTitle),
			left: Math.max(valueTickWidth + 6, rotateCategoryLabels ? rotatedHeight * .7 : 0) + titleAllowance(input.yAxisTitle)
		};
	}
	const plotWidth = Math.max(input.size.width - margin.left - margin.right, 0);
	return {
		margin,
		plot: {
			width: Math.max(input.size.width - margin.left - margin.right, 0),
			height: Math.max(input.size.height - margin.top - margin.bottom, 0),
			left: margin.left,
			top: margin.top
		},
		rotateCategoryLabels,
		categoryLabelBudget: input.horizontal ? Math.max(margin.left - 6 - titleAllowance(input.yAxisTitle), 0) : rotateCategoryLabels ? Math.max(rotatedHeight / ROTATED_LABEL_PROJECTION, 0) : Math.max(plotWidth / Math.max(input.labels.length, 1) - 6, 0)
	};
}
function truncateToWidth(text, budget) {
	if (!Number.isFinite(budget) || approximateTextWidth(text, 11) <= budget) return text;
	const perCharacter = approximateTextWidth("n", 11);
	const fits = Math.max(Math.floor(budget / perCharacter) - 1, 1);
	return `${text.slice(0, fits)}…`;
}
function valueTickViews(plot, scale, ticks, horizontal) {
	return ticks.map((tick) => horizontal ? {
		key: `v${tick.value}`,
		text: tick.text,
		x: scale(tick.value),
		y: plot.height + 6 + 8.8,
		anchor: "middle",
		rotate: 0
	} : {
		key: `v${tick.value}`,
		text: tick.text,
		x: -6,
		y: scale(tick.value) + 11 * .35,
		anchor: "end",
		rotate: 0
	});
}
function categoryTickViews(plot, categories, labels, horizontal, rotate, formatter, labelBudget = Number.POSITIVE_INFINITY) {
	const skip = categoryTickSkip(plot, labels, horizontal, rotate, formatter);
	return labels.flatMap((label, index) => {
		if (index % skip !== 0) return [];
		const center = categories.center(index);
		const text = truncateToWidth(formatter ? formatter(label) : label, labelBudget);
		if (horizontal) return [{
			key: `c${index}`,
			text,
			x: -6,
			y: center + 11 * .35,
			anchor: "end",
			rotate: 0
		}];
		return [{
			key: `c${index}`,
			text,
			x: center,
			y: plot.height + 6 + (rotate ? 4.4 : 8.8),
			anchor: rotate ? "end" : "middle",
			rotate: rotate ? -45 : 0
		}];
	});
}
function categoryTickSkip(plot, labels, horizontal, rotate, formatter) {
	const available = horizontal ? plot.height : plot.width;
	if (!labels.length || available <= 0) return 1;
	const perLabel = horizontal ? 15 : Math.max(...labels.map((label) => approximateTextWidth(formatter ? formatter(label) : label, 11)), 1) + 8;
	const required = labels.length * (rotate ? perLabel / 3 : perLabel);
	return Math.max(Math.ceil(required / available), 1);
}
function gridLineViews(plot, scale, ticks, horizontal) {
	return ticks.map((tick) => {
		const at = scale(tick.value);
		return horizontal ? {
			key: `g${tick.value}`,
			x1: at,
			y1: 0,
			x2: at,
			y2: plot.height
		} : {
			key: `g${tick.value}`,
			x1: 0,
			y1: at,
			x2: plot.width,
			y2: at
		};
	});
}
function axisTitleViews(plot, margin, xTitle, yTitle) {
	return [xTitle ? {
		text: xTitle,
		x: plot.width / 2,
		y: plot.height + margin.bottom - 2,
		rotate: 0
	} : void 0, yTitle ? {
		text: yTitle,
		x: -(margin.left - 12),
		y: plot.height / 2,
		rotate: -90
	} : void 0].filter((title) => title !== void 0);
}
function seriesLegendItems(series, hidden, referenceLines = "include") {
	return series.flatMap((entry, index) => entry.label && (referenceLines === "include" || !entry.referenceLine) ? [{
		key: `${index}`,
		label: entry.label,
		color: entry.color ?? "var(--tumaet-ui-primary-color)",
		hidden: hidden.has(`${index}`)
	}] : []);
}
function legendPositionOf(legend) {
	if (!legend) return;
	return typeof legend === "object" ? legend.position ?? "right" : "right";
}
const ASSUMED_TOOLTIP_HALF_WIDTH = 110;
const TOOLTIP_CLEARANCE = 90;
function placeTooltip(hovered) {
	const min = Math.min(118, hovered.hostWidth / 2);
	const max = Math.max(hovered.hostWidth - ASSUMED_TOOLTIP_HALF_WIDTH - 8, min);
	return {
		x: Math.min(Math.max(hovered.x, min), max),
		y: hovered.y,
		below: hovered.y < TOOLTIP_CLEARANCE
	};
}
function datumAccessibleName(context, multiSeries) {
	return `${multiSeries && context.seriesLabel ? `${context.seriesLabel}, ` : ""}${context.label}: ${context.value}`;
}
var TumAetUiChartAxesComponent = class TumAetUiChartAxesComponent {
	gridLines = input([], ...ngDevMode ? [{ debugName: "gridLines" }] : /* istanbul ignore next */ []);
	ticks = input([], ...ngDevMode ? [{ debugName: "ticks" }] : /* istanbul ignore next */ []);
	titles = input([], ...ngDevMode ? [{ debugName: "titles" }] : /* istanbul ignore next */ []);
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiChartAxesComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiChartAxesComponent,
		isStandalone: true,
		selector: "g[tumAetUiChartAxes]",
		inputs: {
			gridLines: {
				classPropertyName: "gridLines",
				publicName: "gridLines",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			ticks: {
				classPropertyName: "ticks",
				publicName: "ticks",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			titles: {
				classPropertyName: "titles",
				publicName: "titles",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		ngImport: i0,
		template: `
        @for (gridLine of gridLines(); track gridLine.key) {
            <svg:line class="tumaet-ui-chart-grid" [attr.x1]="gridLine.x1" [attr.y1]="gridLine.y1" [attr.x2]="gridLine.x2" [attr.y2]="gridLine.y2" />
        }
        @for (tick of ticks(); track tick.key) {
            <svg:text
                class="tumaet-ui-chart-tick"
                [attr.x]="tick.x"
                [attr.y]="tick.y"
                [attr.text-anchor]="tick.anchor"
                [attr.transform]="tick.rotate ? 'rotate(' + tick.rotate + ' ' + tick.x + ' ' + tick.y + ')' : undefined"
            >
                {{ tick.text }}
            </svg:text>
        }
        @for (title of titles(); track $index) {
            <svg:text
                class="tumaet-ui-chart-axis-title"
                [attr.x]="title.x"
                [attr.y]="title.y"
                text-anchor="middle"
                [attr.transform]="title.rotate ? 'rotate(' + title.rotate + ' ' + title.x + ' ' + title.y + ')' : undefined"
            >
                {{ title.text }}
            </svg:text>
        }
    `,
		isInline: true,
		styles: ["@layer tumaet-ui{.tumaet-ui-chart-grid{stroke:var(--tumaet-ui-border-color);stroke-width:1;shape-rendering:crispedges}.tumaet-ui-chart-tick{fill:var(--tumaet-ui-muted-color);font-size:var(--tumaet-ui-font-size-xs);font-family:inherit}.tumaet-ui-chart-axis-title{fill:var(--tumaet-ui-text-color);font-size:var(--tumaet-ui-font-size-sm);font-family:inherit}}\n"],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiChartAxesComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "g[tumAetUiChartAxes]",
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: `
        @for (gridLine of gridLines(); track gridLine.key) {
            <svg:line class="tumaet-ui-chart-grid" [attr.x1]="gridLine.x1" [attr.y1]="gridLine.y1" [attr.x2]="gridLine.x2" [attr.y2]="gridLine.y2" />
        }
        @for (tick of ticks(); track tick.key) {
            <svg:text
                class="tumaet-ui-chart-tick"
                [attr.x]="tick.x"
                [attr.y]="tick.y"
                [attr.text-anchor]="tick.anchor"
                [attr.transform]="tick.rotate ? 'rotate(' + tick.rotate + ' ' + tick.x + ' ' + tick.y + ')' : undefined"
            >
                {{ tick.text }}
            </svg:text>
        }
        @for (title of titles(); track $index) {
            <svg:text
                class="tumaet-ui-chart-axis-title"
                [attr.x]="title.x"
                [attr.y]="title.y"
                text-anchor="middle"
                [attr.transform]="title.rotate ? 'rotate(' + title.rotate + ' ' + title.x + ' ' + title.y + ')' : undefined"
            >
                {{ title.text }}
            </svg:text>
        }
    `,
			styles: ["@layer tumaet-ui{.tumaet-ui-chart-grid{stroke:var(--tumaet-ui-border-color);stroke-width:1;shape-rendering:crispedges}.tumaet-ui-chart-tick{fill:var(--tumaet-ui-muted-color);font-size:var(--tumaet-ui-font-size-xs);font-family:inherit}.tumaet-ui-chart-axis-title{fill:var(--tumaet-ui-text-color);font-size:var(--tumaet-ui-font-size-sm);font-family:inherit}}\n"]
		}]
	}],
	propDecorators: {
		gridLines: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "gridLines",
				required: false
			}]
		}],
		ticks: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "ticks",
				required: false
			}]
		}],
		titles: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "titles",
				required: false
			}]
		}]
	}
});
var TumAetUiChartLegendComponent = class TumAetUiChartLegendComponent {
	items = input([], ...ngDevMode ? [{ debugName: "items" }] : /* istanbul ignore next */ []);
	position = input("right", ...ngDevMode ? [{ debugName: "position" }] : /* istanbul ignore next */ []);
	toggleEntry = output();
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiChartLegendComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiChartLegendComponent,
		isStandalone: true,
		selector: "tumaet-ui-chart-legend",
		inputs: {
			items: {
				classPropertyName: "items",
				publicName: "items",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			position: {
				classPropertyName: "position",
				publicName: "position",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		outputs: { toggleEntry: "toggleEntry" },
		host: {
			properties: { "attr.data-position": "position()" },
			classAttribute: "tumaet-ui-chart-legend"
		},
		ngImport: i0,
		template: `
        <ul class="tumaet-ui-chart-legend-list">
            @for (item of items(); track item.key) {
                <li>
                    <button type="button" class="tumaet-ui-chart-legend-item" [attr.aria-pressed]="!item.hidden" (click)="toggleEntry.emit(item.key)">
                        <span class="tumaet-ui-chart-legend-swatch" [style.background]="item.color"></span>
                        <span>{{ item.label }}</span>
                    </button>
                </li>
            }
        </ul>
    `,
		isInline: true,
		styles: ["@layer tumaet-ui{:host{display:block;align-self:center;font-size:var(--tumaet-ui-font-size-xs);color:var(--tumaet-ui-text-color)}.tumaet-ui-chart-legend-list{display:flex;flex-direction:column;gap:calc(var(--tumaet-ui-spacing) * 1);margin:0;padding:0;list-style:none}:host([data-position=\"top\"]) .tumaet-ui-chart-legend-list,:host([data-position=\"bottom\"]) .tumaet-ui-chart-legend-list{flex-direction:row;flex-wrap:wrap;justify-content:center}.tumaet-ui-chart-legend-item{display:flex;align-items:center;gap:calc(var(--tumaet-ui-spacing) * 1);white-space:nowrap;min-height:24px;padding:0 calc(var(--tumaet-ui-spacing) * 1);border:0;background:none;color:inherit;font:inherit;cursor:pointer}.tumaet-ui-chart-legend-item[aria-pressed=false]{opacity:.45;text-decoration:line-through}.tumaet-ui-chart-legend-swatch{width:10px;height:10px;border-radius:var(--tumaet-ui-radius-sm);flex:none}}\n"],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiChartLegendComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-chart-legend",
			changeDetection: ChangeDetectionStrategy.OnPush,
			host: {
				class: "tumaet-ui-chart-legend",
				"[attr.data-position]": "position()"
			},
			template: `
        <ul class="tumaet-ui-chart-legend-list">
            @for (item of items(); track item.key) {
                <li>
                    <button type="button" class="tumaet-ui-chart-legend-item" [attr.aria-pressed]="!item.hidden" (click)="toggleEntry.emit(item.key)">
                        <span class="tumaet-ui-chart-legend-swatch" [style.background]="item.color"></span>
                        <span>{{ item.label }}</span>
                    </button>
                </li>
            }
        </ul>
    `,
			styles: ["@layer tumaet-ui{:host{display:block;align-self:center;font-size:var(--tumaet-ui-font-size-xs);color:var(--tumaet-ui-text-color)}.tumaet-ui-chart-legend-list{display:flex;flex-direction:column;gap:calc(var(--tumaet-ui-spacing) * 1);margin:0;padding:0;list-style:none}:host([data-position=\"top\"]) .tumaet-ui-chart-legend-list,:host([data-position=\"bottom\"]) .tumaet-ui-chart-legend-list{flex-direction:row;flex-wrap:wrap;justify-content:center}.tumaet-ui-chart-legend-item{display:flex;align-items:center;gap:calc(var(--tumaet-ui-spacing) * 1);white-space:nowrap;min-height:24px;padding:0 calc(var(--tumaet-ui-spacing) * 1);border:0;background:none;color:inherit;font:inherit;cursor:pointer}.tumaet-ui-chart-legend-item[aria-pressed=false]{opacity:.45;text-decoration:line-through}.tumaet-ui-chart-legend-swatch{width:10px;height:10px;border-radius:var(--tumaet-ui-radius-sm);flex:none}}\n"]
		}]
	}],
	propDecorators: {
		items: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "items",
				required: false
			}]
		}],
		position: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "position",
				required: false
			}]
		}],
		toggleEntry: [{
			type: i0.Output,
			args: ["toggleEntry"]
		}]
	}
});
var TumAetUiChartTooltipComponent = class TumAetUiChartTooltipComponent {
	title = input(...ngDevMode ? [void 0, { debugName: "title" }] : /* istanbul ignore next */ []);
	lines = input([], ...ngDevMode ? [{ debugName: "lines" }] : /* istanbul ignore next */ []);
	x = input(0, ...ngDevMode ? [{ debugName: "x" }] : /* istanbul ignore next */ []);
	y = input(0, ...ngDevMode ? [{ debugName: "y" }] : /* istanbul ignore next */ []);
	below = input(false, ...ngDevMode ? [{ debugName: "below" }] : /* istanbul ignore next */ []);
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiChartTooltipComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiChartTooltipComponent,
		isStandalone: true,
		selector: "tumaet-ui-chart-tooltip",
		inputs: {
			title: {
				classPropertyName: "title",
				publicName: "title",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			lines: {
				classPropertyName: "lines",
				publicName: "lines",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			x: {
				classPropertyName: "x",
				publicName: "x",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			y: {
				classPropertyName: "y",
				publicName: "y",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			below: {
				classPropertyName: "below",
				publicName: "below",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		host: {
			attributes: { "role": "tooltip" },
			properties: {
				"style.left.px": "x()",
				"style.top.px": "y()",
				"attr.data-below": "below()"
			},
			classAttribute: "tumaet-ui-chart-tooltip tumaet:rounded-md tumaet:border tumaet:border-border tumaet:bg-overlay-background tumaet:px-2 tumaet:py-1.5 tumaet:text-text tumaet:shadow-lg"
		},
		ngImport: i0,
		template: `
        @if (title()) {
            <div class="tumaet-ui-chart-tooltip-title">{{ title() }}</div>
        }
        @for (line of lines(); track $index) {
            <div>{{ line }}</div>
        }
    `,
		isInline: true,
		styles: ["@layer tumaet-ui{:host{display:block;position:absolute;z-index:1;transform:translate(-50%,calc(-100% - 12px));max-width:22rem;font-size:var(--tumaet-ui-font-size-xs);pointer-events:none}:host([data-below=\"true\"]){transform:translate(-50%,12px)}.tumaet-ui-chart-tooltip-title{font-weight:600}}\n"],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiChartTooltipComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-chart-tooltip",
			changeDetection: ChangeDetectionStrategy.OnPush,
			host: {
				class: "tumaet-ui-chart-tooltip tumaet:rounded-md tumaet:border tumaet:border-border tumaet:bg-overlay-background tumaet:px-2 tumaet:py-1.5 tumaet:text-text tumaet:shadow-lg",
				role: "tooltip",
				"[style.left.px]": "x()",
				"[style.top.px]": "y()",
				"[attr.data-below]": "below()"
			},
			template: `
        @if (title()) {
            <div class="tumaet-ui-chart-tooltip-title">{{ title() }}</div>
        }
        @for (line of lines(); track $index) {
            <div>{{ line }}</div>
        }
    `,
			styles: ["@layer tumaet-ui{:host{display:block;position:absolute;z-index:1;transform:translate(-50%,calc(-100% - 12px));max-width:22rem;font-size:var(--tumaet-ui-font-size-xs);pointer-events:none}:host([data-below=\"true\"]){transform:translate(-50%,12px)}.tumaet-ui-chart-tooltip-title{font-weight:600}}\n"]
		}]
	}],
	propDecorators: {
		title: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "title",
				required: false
			}]
		}],
		lines: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "lines",
				required: false
			}]
		}],
		x: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "x",
				required: false
			}]
		}],
		y: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "y",
				required: false
			}]
		}],
		below: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "below",
				required: false
			}]
		}]
	}
});
var TumAetUiChartDataTableComponent = class TumAetUiChartDataTableComponent {
	caption = input(...ngDevMode ? [void 0, { debugName: "caption" }] : /* istanbul ignore next */ []);
	rows = input([], ...ngDevMode ? [{ debugName: "rows" }] : /* istanbul ignore next */ []);
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiChartDataTableComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiChartDataTableComponent,
		isStandalone: true,
		selector: "tumaet-ui-chart-data-table",
		inputs: {
			caption: {
				classPropertyName: "caption",
				publicName: "caption",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			rows: {
				classPropertyName: "rows",
				publicName: "rows",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		host: { classAttribute: "tumaet-ui-chart-data-table" },
		ngImport: i0,
		template: `
        <table>
            <caption>
                {{
                    caption()
                }}
            </caption>
            <tbody>
                @for (row of rows(); track $index) {
                    <tr>
                        <th scope="row">{{ row.label }}</th>
                        @for (cell of row.values; track $index) {
                            <td>{{ cell.seriesLabel ? cell.seriesLabel + ': ' : '' }}{{ cell.value }}</td>
                        }
                    </tr>
                }
            </tbody>
        </table>
    `,
		isInline: true,
		styles: ["@layer tumaet-ui{:host{position:absolute;width:1px;height:1px;margin:-1px;padding:0;overflow:hidden;clip-path:inset(50%);white-space:nowrap;border:0;-webkit-user-select:none;user-select:none}}\n"],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiChartDataTableComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-chart-data-table",
			changeDetection: ChangeDetectionStrategy.OnPush,
			host: { class: "tumaet-ui-chart-data-table" },
			template: `
        <table>
            <caption>
                {{
                    caption()
                }}
            </caption>
            <tbody>
                @for (row of rows(); track $index) {
                    <tr>
                        <th scope="row">{{ row.label }}</th>
                        @for (cell of row.values; track $index) {
                            <td>{{ cell.seriesLabel ? cell.seriesLabel + ': ' : '' }}{{ cell.value }}</td>
                        }
                    </tr>
                }
            </tbody>
        </table>
    `,
			styles: ["@layer tumaet-ui{:host{position:absolute;width:1px;height:1px;margin:-1px;padding:0;overflow:hidden;clip-path:inset(50%);white-space:nowrap;border:0;-webkit-user-select:none;user-select:none}}\n"]
		}]
	}],
	propDecorators: {
		caption: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "caption",
				required: false
			}]
		}],
		rows: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "rows",
				required: false
			}]
		}]
	}
});
const SERIES_GROUP_PADDING = .08;
function finiteOr0(value) {
	return typeof value === "number" && Number.isFinite(value) ? value : 0;
}
let nextBarChartId = 0;
var TumAetUiBarChartComponent = class TumAetUiBarChartComponent {
	hostElement = inject(ElementRef);
	canvas = viewChild.required("canvas", ...ngDevMode ? [{ debugName: "canvas" }] : /* istanbul ignore next */ []);
	labels = input.required(...ngDevMode ? [{ debugName: "labels" }] : /* istanbul ignore next */ []);
	series = input.required(...ngDevMode ? [{ debugName: "series" }] : /* istanbul ignore next */ []);
	config = input({}, ...ngDevMode ? [{ debugName: "config" }] : /* istanbul ignore next */ []);
	ariaLabel = input(...ngDevMode ? [void 0, { debugName: "ariaLabel" }] : /* istanbul ignore next */ []);
	ariaLabelledBy = input(...ngDevMode ? [void 0, { debugName: "ariaLabelledBy" }] : /* istanbul ignore next */ []);
	interactive = input(false, {
		...ngDevMode ? { debugName: "interactive" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	dataSelect = output();
	accessibleName(context) {
		return datumAccessibleName(context, this.series().length > 1);
	}
	size = observeChartSize(this.canvas);
	hovered = signal(void 0, ...ngDevMode ? [{ debugName: "hovered" }] : /* istanbul ignore next */ []);
	visibility = createChartVisibility();
	hiddenSeries = this.visibility.hidden;
	onLegendToggle = this.visibility.toggle;
	visibleSeries = visibleChartSeries(this.series, this.hiddenSeries);
	horizontal = computed(() => this.config().horizontal ?? false, ...ngDevMode ? [{ debugName: "horizontal" }] : /* istanbul ignore next */ []);
	stacked = computed(() => this.config().stacked ?? false, ...ngDevMode ? [{ debugName: "stacked" }] : /* istanbul ignore next */ []);
	valueAxis = computed(() => this.horizontal() ? this.config().xAxis : this.config().yAxis, ...ngDevMode ? [{ debugName: "valueAxis" }] : /* istanbul ignore next */ []);
	categoryAxis = computed(() => this.horizontal() ? this.config().yAxis : this.config().xAxis, ...ngDevMode ? [{ debugName: "categoryAxis" }] : /* istanbul ignore next */ []);
	minTickStep = computed(() => allIntegers(this.visibleSeries().flatMap(({ entry }) => [...entry.data])) ? 1 : 0, ...ngDevMode ? [{ debugName: "minTickStep" }] : /* istanbul ignore next */ []);
	valueDomain = computed(() => {
		const axis = this.valueAxis();
		const percent = this.config().percentScale ?? false;
		const visible = this.visibleSeries().map(({ entry }) => entry);
		const totals = this.stacked() ? this.labels().flatMap((_, index) => [visible.reduce((sum, entry) => sum + Math.max(finiteOr0(entry.data[index]), 0), 0), visible.reduce((sum, entry) => sum + Math.min(finiteOr0(entry.data[index]), 0), 0)]) : finiteValues(visible.flatMap((entry) => [...entry.data]));
		const dataMax = totals.length ? Math.max(...totals) : 0;
		const dataMin = totals.length ? Math.min(...totals) : 0;
		const [niceMin, niceMax] = niceDomain(Math.min(0, dataMin), dataMax, 5, this.minTickStep());
		return [axis?.min ?? niceMin, axis?.max ?? (percent ? 100 : niceMax)];
	}, ...ngDevMode ? [{ debugName: "valueDomain" }] : /* istanbul ignore next */ []);
	valueTickLabels = computed(() => {
		if ((this.valueAxis()?.display ?? true) === false) return [];
		const [min, max] = this.valueDomain();
		const percent = this.config().percentScale ?? false;
		const format = this.valueAxis()?.tickFormatter ?? (percent ? (value) => `${value}%` : void 0);
		return linearScale([min, max], [0, 1]).ticks(5, this.minTickStep()).map((value) => ({
			value,
			text: format ? format(value) : `${value}`
		}));
	}, ...ngDevMode ? [{ debugName: "valueTickLabels" }] : /* istanbul ignore next */ []);
	frame = computed(() => cartesianFrame({
		size: this.size(),
		labels: this.categoryAxis()?.display ?? true ? this.labels() : [],
		valueTicks: this.valueTickLabels(),
		horizontal: this.horizontal(),
		valueAxis: this.valueAxis(),
		categoryAxis: this.categoryAxis(),
		xAxisTitle: this.config().xAxis?.label,
		yAxisTitle: this.config().yAxis?.label,
		valueEndPadding: this.config().dataLabels ? 15 : 0
	}), ...ngDevMode ? [{ debugName: "frame" }] : /* istanbul ignore next */ []);
	plot = computed(() => this.frame().plot, ...ngDevMode ? [{ debugName: "plot" }] : /* istanbul ignore next */ []);
	clipId = `tumaet-ui-bar-chart-clip-${nextBarChartId++}`;
	valueScale = computed(() => {
		const plot = this.plot();
		const [min, max] = this.valueDomain();
		return this.horizontal() ? linearScale([min, max], [0, plot.width]) : linearScale([min, max], [plot.height, 0]);
	}, ...ngDevMode ? [{ debugName: "valueScale" }] : /* istanbul ignore next */ []);
	categoryScale = computed(() => {
		const plot = this.plot();
		return bandScale(this.labels().length, this.horizontal() ? plot.height : plot.width, CATEGORY_PADDING);
	}, ...ngDevMode ? [{ debugName: "categoryScale" }] : /* istanbul ignore next */ []);
	bars = computed(() => {
		const plot = this.plot();
		if (plot.width <= 0 || plot.height <= 0) return [];
		const horizontal = this.horizontal();
		const stacked = this.stacked();
		const labels = this.labels();
		const series = this.visibleSeries();
		const [min, max] = this.valueDomain();
		const categories = this.categoryScale();
		const valueScale = this.valueScale();
		const groupScale = !stacked && series.length > 1 ? bandScale(series.length, categories.bandwidth, SERIES_GROUP_PADDING) : void 0;
		const maxThickness = this.config().maxBarThickness ?? Number.POSITIVE_INFINITY;
		const thickness = Math.min(groupScale ? groupScale.bandwidth : categories.bandwidth, maxThickness);
		const dataLabels = this.config().dataLabels;
		const positiveOffsets = labels.map(() => 0);
		const negativeOffsets = labels.map(() => 0);
		const bars = [];
		series.forEach(({ entry, index: seriesIndex }, drawIndex) => {
			labels.forEach((label, index) => {
				const raw = entry.data[index];
				if (raw === void 0 || raw === null || !Number.isFinite(raw)) return;
				const bandStart = categories.position(index);
				const groupOffset = groupScale ? groupScale.position(drawIndex) : 0;
				const centering = (groupScale ? groupScale.bandwidth : categories.bandwidth) - thickness;
				const crossStart = bandStart + groupOffset + centering / 2;
				const offsets = raw < 0 ? negativeOffsets : positiveOffsets;
				const start = stacked ? offsets[index] : Math.min(Math.max(0, min), max);
				const end = stacked ? offsets[index] + raw : raw;
				if (stacked) offsets[index] = end;
				const from = valueScale(start);
				const to = valueScale(end);
				const context = {
					seriesIndex,
					index,
					label,
					seriesLabel: entry.label,
					value: raw,
					meta: entry.meta?.[index]
				};
				const color = entry.colors?.[index % entry.colors.length] ?? entry.color ?? "var(--tumaet-ui-primary-color)";
				const bar = horizontal ? {
					key: `${seriesIndex}-${index}`,
					x: Math.min(from, to),
					y: crossStart,
					width: Math.abs(to - from),
					height: thickness,
					color,
					context
				} : {
					key: `${seriesIndex}-${index}`,
					x: crossStart,
					y: Math.min(from, to),
					width: thickness,
					height: Math.abs(to - from),
					color,
					context
				};
				if (dataLabels) {
					const text = dataLabels.formatter(raw, context);
					bar.dataLabel = horizontal ? {
						x: bar.x + bar.width + 4,
						y: bar.y + bar.height / 2,
						anchor: "start",
						text
					} : {
						x: bar.x + bar.width / 2,
						y: bar.y - 4,
						anchor: "middle",
						text
					};
				}
				bars.push(bar);
			});
		});
		return bars;
	}, ...ngDevMode ? [{ debugName: "bars" }] : /* istanbul ignore next */ []);
	gridLines = computed(() => this.valueAxis()?.display ?? true ? gridLineViews(this.plot(), this.valueScale(), this.valueTickLabels(), this.horizontal()) : [], ...ngDevMode ? [{ debugName: "gridLines" }] : /* istanbul ignore next */ []);
	ticks = computed(() => {
		const plot = this.plot();
		const horizontal = this.horizontal();
		const value = this.valueAxis()?.display ?? true ? valueTickViews(plot, this.valueScale(), this.valueTickLabels(), horizontal) : [];
		const category = this.categoryAxis()?.display ?? true ? categoryTickViews(plot, this.categoryScale(), this.labels(), horizontal, this.frame().rotateCategoryLabels, this.categoryAxis()?.tickFormatter, this.frame().categoryLabelBudget) : [];
		return [...value, ...category];
	}, ...ngDevMode ? [{ debugName: "ticks" }] : /* istanbul ignore next */ []);
	axisTitles = computed(() => axisTitleViews(this.plot(), this.frame().margin, this.config().xAxis?.label, this.config().yAxis?.label), ...ngDevMode ? [{ debugName: "axisTitles" }] : /* istanbul ignore next */ []);
	legendPosition = computed(() => legendPositionOf(this.config().legend), ...ngDevMode ? [{ debugName: "legendPosition" }] : /* istanbul ignore next */ []);
	legendItems = computed(() => seriesLegendItems(this.series(), this.hiddenSeries()), ...ngDevMode ? [{ debugName: "legendItems" }] : /* istanbul ignore next */ []);
	tooltip = computed(() => {
		const hovered = this.hovered();
		const config = this.config().tooltip;
		if (!hovered || config === false) return;
		const bar = this.bars().find((candidate) => candidate.context.index === hovered.index && candidate.context.seriesIndex === hovered.seriesIndex);
		if (!bar) return;
		const context = bar.context;
		const title = config?.title ? config.title([context]) : context.label;
		const raw = config?.label ? config.label(context) : `${context.seriesLabel ? `${context.seriesLabel}: ` : ""}${context.value}`;
		const after = config?.afterBody?.([context]);
		return {
			title,
			lines: [...Array.isArray(raw) ? raw : [raw], ...after ? Array.isArray(after) ? after : [after] : []].filter((line) => line !== ""),
			...placeTooltip(hovered)
		};
	}, ...ngDevMode ? [{ debugName: "tooltip" }] : /* istanbul ignore next */ []);
	accessibleRows = computed(() => chartDataRows(this.labels(), this.series()), ...ngDevMode ? [{ debugName: "accessibleRows" }] : /* istanbul ignore next */ []);
	onBarEnter(bar, event) {
		const host = this.hostElement.nativeElement.getBoundingClientRect();
		this.hovered.set({
			index: bar.context.index,
			seriesIndex: bar.context.seriesIndex,
			x: event.clientX - host.left,
			y: event.clientY - host.top,
			hostWidth: host.width,
			hostHeight: host.height
		});
	}
	onBarLeave() {
		this.hovered.set(void 0);
	}
	onBarSelect(bar) {
		const { seriesIndex, index, label, seriesLabel, value, meta } = bar.context;
		this.dataSelect.emit({
			seriesIndex,
			index,
			label,
			seriesLabel,
			value,
			meta
		});
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiBarChartComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiBarChartComponent,
		isStandalone: true,
		selector: "tumaet-ui-bar-chart",
		inputs: {
			labels: {
				classPropertyName: "labels",
				publicName: "labels",
				isSignal: true,
				isRequired: true,
				transformFunction: null
			},
			series: {
				classPropertyName: "series",
				publicName: "series",
				isSignal: true,
				isRequired: true,
				transformFunction: null
			},
			config: {
				classPropertyName: "config",
				publicName: "config",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			ariaLabel: {
				classPropertyName: "ariaLabel",
				publicName: "ariaLabel",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			ariaLabelledBy: {
				classPropertyName: "ariaLabelledBy",
				publicName: "ariaLabelledBy",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			interactive: {
				classPropertyName: "interactive",
				publicName: "interactive",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		outputs: { dataSelect: "dataSelect" },
		host: { classAttribute: "tumaet-ui-bar-chart" },
		viewQueries: [{
			propertyName: "canvas",
			first: true,
			predicate: ["canvas"],
			descendants: true,
			isSignal: true
		}],
		ngImport: i0,
		template: "<div class=\"tumaet-ui-chart-layout\" [attr.data-legend]=\"legendPosition() ?? 'none'\">\n    <svg #canvas tumAetUiChartCanvas [ariaLabel]=\"ariaLabel()\" [ariaLabelledBy]=\"ariaLabelledBy()\">\n        <svg:defs tumAetUiChartClipPath [clipId]=\"clipId\" [plot]=\"plot()\" />\n        <g [attr.transform]=\"'translate(' + plot().left + ' ' + plot().top + ')'\">\n            <svg:g tumAetUiChartAxes [gridLines]=\"gridLines()\" [ticks]=\"ticks()\" [titles]=\"axisTitles()\" />\n\n            <!-- A value beyond the configured axis limits is clipped to the plot rather than drawn over the\n                 heading above it. The data labels stay outside this group so they remain readable. -->\n            <g [attr.clip-path]=\"'url(#' + clipId + ')'\">\n                @for (bar of bars(); track bar.key) {\n                    <rect\n                        class=\"tumaet-ui-bar-chart-bar\"\n                        [class.tumaet-ui-bar-chart-bar-interactive]=\"interactive()\"\n                        [attr.x]=\"bar.x\"\n                        [attr.y]=\"bar.y\"\n                        [attr.width]=\"bar.width\"\n                        [attr.height]=\"bar.height\"\n                        [attr.fill]=\"bar.color\"\n                        [attr.role]=\"interactive() ? 'button' : undefined\"\n                        [attr.tabindex]=\"interactive() ? 0 : undefined\"\n                        [attr.aria-label]=\"interactive() ? accessibleName(bar.context) : undefined\"\n                        (mouseenter)=\"onBarEnter(bar, $event)\"\n                        (mousemove)=\"onBarEnter(bar, $event)\"\n                        (mouseleave)=\"onBarLeave()\"\n                        (click)=\"onBarSelect(bar)\"\n                        (keydown.enter)=\"onBarSelect(bar)\"\n                        (keydown.space)=\"onBarSelect(bar); $event.preventDefault()\"\n                    />\n                }\n            </g>\n\n            @for (bar of bars(); track bar.key) {\n                @if (bar.dataLabel; as dataLabel) {\n                    <text class=\"tumaet-ui-bar-chart-data-label\" [attr.x]=\"dataLabel.x\" [attr.y]=\"dataLabel.y\" [attr.text-anchor]=\"dataLabel.anchor\">\n                        {{ dataLabel.text }}\n                    </text>\n                }\n            }\n        </g>\n    </svg>\n\n    @if (legendPosition() && legendItems().length) {\n        <tumaet-ui-chart-legend [items]=\"legendItems()\" [position]=\"legendPosition()!\" (toggleEntry)=\"onLegendToggle($event)\" />\n    }\n</div>\n\n@if (tooltip(); as tooltipView) {\n    <tumaet-ui-chart-tooltip [title]=\"tooltipView.title\" [lines]=\"tooltipView.lines\" [x]=\"tooltipView.x\" [y]=\"tooltipView.y\" [below]=\"tooltipView.below\" />\n}\n\n<tumaet-ui-chart-data-table [caption]=\"ariaLabel()\" [rows]=\"accessibleRows()\" />\n",
		styles: ["@layer tumaet-ui{:host{display:block;position:relative;width:100%;height:100%}.tumaet-ui-chart-layout{display:flex;width:100%;height:100%;gap:calc(var(--tumaet-ui-spacing) * 2)}.tumaet-ui-chart-layout[data-legend=right]{flex-direction:row}.tumaet-ui-chart-layout[data-legend=left]{flex-direction:row-reverse}.tumaet-ui-chart-layout[data-legend=bottom],.tumaet-ui-chart-layout[data-legend=none]{flex-direction:column}.tumaet-ui-chart-layout[data-legend=top]{flex-direction:column-reverse}.tumaet-ui-chart-canvas{flex:1 1 auto;min-width:0;min-height:0;overflow:visible}}\n", "@layer tumaet-ui{.tumaet-ui-bar-chart-bar-interactive{cursor:pointer}.tumaet-ui-bar-chart-bar:hover{filter:brightness(1.08)}.tumaet-ui-bar-chart-data-label{fill:var(--tumaet-ui-text-color);font-size:var(--tumaet-ui-font-size-xs);font-family:inherit}}\n"],
		dependencies: [
			{
				kind: "component",
				type: TumAetUiChartClipPathComponent,
				selector: "defs[tumAetUiChartClipPath]",
				inputs: ["clipId", "plot"]
			},
			{
				kind: "directive",
				type: TumAetUiChartCanvasDirective,
				selector: "svg[tumAetUiChartCanvas]",
				inputs: ["ariaLabel", "ariaLabelledBy"]
			},
			{
				kind: "component",
				type: TumAetUiChartAxesComponent,
				selector: "g[tumAetUiChartAxes]",
				inputs: [
					"gridLines",
					"ticks",
					"titles"
				]
			},
			{
				kind: "component",
				type: TumAetUiChartLegendComponent,
				selector: "tumaet-ui-chart-legend",
				inputs: ["items", "position"],
				outputs: ["toggleEntry"]
			},
			{
				kind: "component",
				type: TumAetUiChartTooltipComponent,
				selector: "tumaet-ui-chart-tooltip",
				inputs: [
					"title",
					"lines",
					"x",
					"y",
					"below"
				]
			},
			{
				kind: "component",
				type: TumAetUiChartDataTableComponent,
				selector: "tumaet-ui-chart-data-table",
				inputs: ["caption", "rows"]
			}
		],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiBarChartComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-bar-chart",
			imports: [
				TumAetUiChartClipPathComponent,
				TumAetUiChartCanvasDirective,
				TumAetUiChartAxesComponent,
				TumAetUiChartLegendComponent,
				TumAetUiChartTooltipComponent,
				TumAetUiChartDataTableComponent
			],
			changeDetection: ChangeDetectionStrategy.OnPush,
			host: { class: "tumaet-ui-bar-chart" },
			template: "<div class=\"tumaet-ui-chart-layout\" [attr.data-legend]=\"legendPosition() ?? 'none'\">\n    <svg #canvas tumAetUiChartCanvas [ariaLabel]=\"ariaLabel()\" [ariaLabelledBy]=\"ariaLabelledBy()\">\n        <svg:defs tumAetUiChartClipPath [clipId]=\"clipId\" [plot]=\"plot()\" />\n        <g [attr.transform]=\"'translate(' + plot().left + ' ' + plot().top + ')'\">\n            <svg:g tumAetUiChartAxes [gridLines]=\"gridLines()\" [ticks]=\"ticks()\" [titles]=\"axisTitles()\" />\n\n            <!-- A value beyond the configured axis limits is clipped to the plot rather than drawn over the\n                 heading above it. The data labels stay outside this group so they remain readable. -->\n            <g [attr.clip-path]=\"'url(#' + clipId + ')'\">\n                @for (bar of bars(); track bar.key) {\n                    <rect\n                        class=\"tumaet-ui-bar-chart-bar\"\n                        [class.tumaet-ui-bar-chart-bar-interactive]=\"interactive()\"\n                        [attr.x]=\"bar.x\"\n                        [attr.y]=\"bar.y\"\n                        [attr.width]=\"bar.width\"\n                        [attr.height]=\"bar.height\"\n                        [attr.fill]=\"bar.color\"\n                        [attr.role]=\"interactive() ? 'button' : undefined\"\n                        [attr.tabindex]=\"interactive() ? 0 : undefined\"\n                        [attr.aria-label]=\"interactive() ? accessibleName(bar.context) : undefined\"\n                        (mouseenter)=\"onBarEnter(bar, $event)\"\n                        (mousemove)=\"onBarEnter(bar, $event)\"\n                        (mouseleave)=\"onBarLeave()\"\n                        (click)=\"onBarSelect(bar)\"\n                        (keydown.enter)=\"onBarSelect(bar)\"\n                        (keydown.space)=\"onBarSelect(bar); $event.preventDefault()\"\n                    />\n                }\n            </g>\n\n            @for (bar of bars(); track bar.key) {\n                @if (bar.dataLabel; as dataLabel) {\n                    <text class=\"tumaet-ui-bar-chart-data-label\" [attr.x]=\"dataLabel.x\" [attr.y]=\"dataLabel.y\" [attr.text-anchor]=\"dataLabel.anchor\">\n                        {{ dataLabel.text }}\n                    </text>\n                }\n            }\n        </g>\n    </svg>\n\n    @if (legendPosition() && legendItems().length) {\n        <tumaet-ui-chart-legend [items]=\"legendItems()\" [position]=\"legendPosition()!\" (toggleEntry)=\"onLegendToggle($event)\" />\n    }\n</div>\n\n@if (tooltip(); as tooltipView) {\n    <tumaet-ui-chart-tooltip [title]=\"tooltipView.title\" [lines]=\"tooltipView.lines\" [x]=\"tooltipView.x\" [y]=\"tooltipView.y\" [below]=\"tooltipView.below\" />\n}\n\n<tumaet-ui-chart-data-table [caption]=\"ariaLabel()\" [rows]=\"accessibleRows()\" />\n",
			styles: ["@layer tumaet-ui{:host{display:block;position:relative;width:100%;height:100%}.tumaet-ui-chart-layout{display:flex;width:100%;height:100%;gap:calc(var(--tumaet-ui-spacing) * 2)}.tumaet-ui-chart-layout[data-legend=right]{flex-direction:row}.tumaet-ui-chart-layout[data-legend=left]{flex-direction:row-reverse}.tumaet-ui-chart-layout[data-legend=bottom],.tumaet-ui-chart-layout[data-legend=none]{flex-direction:column}.tumaet-ui-chart-layout[data-legend=top]{flex-direction:column-reverse}.tumaet-ui-chart-canvas{flex:1 1 auto;min-width:0;min-height:0;overflow:visible}}\n", "@layer tumaet-ui{.tumaet-ui-bar-chart-bar-interactive{cursor:pointer}.tumaet-ui-bar-chart-bar:hover{filter:brightness(1.08)}.tumaet-ui-bar-chart-data-label{fill:var(--tumaet-ui-text-color);font-size:var(--tumaet-ui-font-size-xs);font-family:inherit}}\n"]
		}]
	}],
	propDecorators: {
		canvas: [{
			type: i0.ViewChild,
			args: ["canvas", { isSignal: true }]
		}],
		labels: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "labels",
				required: true
			}]
		}],
		series: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "series",
				required: true
			}]
		}],
		config: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "config",
				required: false
			}]
		}],
		ariaLabel: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "ariaLabel",
				required: false
			}]
		}],
		ariaLabelledBy: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "ariaLabelledBy",
				required: false
			}]
		}],
		interactive: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "interactive",
				required: false
			}]
		}],
		dataSelect: [{
			type: i0.Output,
			args: ["dataSelect"]
		}]
	}
});
const TAU = Math.PI * 2;
const FULL_CIRCLE_EPSILON = 1e-6;
function pointOnCircle(centerX, centerY, radius, angle) {
	return [centerX + radius * Math.sin(angle), centerY - radius * Math.cos(angle)];
}
function arcPath(centerX, centerY, innerRadius, outerRadius, startAngle, endAngle) {
	const sweep = endAngle - startAngle;
	if (sweep <= 0) return "";
	if (sweep >= TAU - FULL_CIRCLE_EPSILON) {
		const half = startAngle + Math.PI;
		return arcPath(centerX, centerY, innerRadius, outerRadius, startAngle, half) + arcPath(centerX, centerY, innerRadius, outerRadius, half, startAngle + TAU);
	}
	const largeArc = sweep > Math.PI ? 1 : 0;
	const [outerStartX, outerStartY] = pointOnCircle(centerX, centerY, outerRadius, startAngle);
	const [outerEndX, outerEndY] = pointOnCircle(centerX, centerY, outerRadius, endAngle);
	if (innerRadius <= 0) return `M${centerX},${centerY}L${outerStartX},${outerStartY}A${outerRadius},${outerRadius} 0 ${largeArc} 1 ${outerEndX},${outerEndY}Z`;
	const [innerEndX, innerEndY] = pointOnCircle(centerX, centerY, innerRadius, endAngle);
	const [innerStartX, innerStartY] = pointOnCircle(centerX, centerY, innerRadius, startAngle);
	return `M${outerStartX},${outerStartY}A${outerRadius},${outerRadius} 0 ${largeArc} 1 ${outerEndX},${outerEndY}L${innerEndX},${innerEndY}A${innerRadius},${innerRadius} 0 ${largeArc} 0 ${innerStartX},${innerStartY}Z`;
}
function sliceAngles(values) {
	const contribution = (value) => Number.isFinite(value) ? Math.max(value, 0) : 0;
	const total = values.reduce((sum, value) => sum + contribution(value), 0);
	if (total <= 0) return values.map(() => ({
		startAngle: 0,
		endAngle: 0
	}));
	let angle = 0;
	return values.map((value) => {
		const startAngle = angle;
		angle += contribution(value) / total * TAU;
		return {
			startAngle,
			endAngle: angle
		};
	});
}
const DEFAULT_ARC_WIDTH = .25;
const DEFAULT_PADDING = 20;
var TumAetUiDoughnutChartComponent = class TumAetUiDoughnutChartComponent {
	hostElement = inject(ElementRef);
	canvas = viewChild.required("canvas", ...ngDevMode ? [{ debugName: "canvas" }] : /* istanbul ignore next */ []);
	labels = input.required(...ngDevMode ? [{ debugName: "labels" }] : /* istanbul ignore next */ []);
	series = input.required(...ngDevMode ? [{ debugName: "series" }] : /* istanbul ignore next */ []);
	config = input({}, ...ngDevMode ? [{ debugName: "config" }] : /* istanbul ignore next */ []);
	ariaLabel = input(...ngDevMode ? [void 0, { debugName: "ariaLabel" }] : /* istanbul ignore next */ []);
	ariaLabelledBy = input(...ngDevMode ? [void 0, { debugName: "ariaLabelledBy" }] : /* istanbul ignore next */ []);
	interactive = input(false, {
		...ngDevMode ? { debugName: "interactive" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	dataSelect = output();
	size = observeChartSize(this.canvas);
	hovered = signal(void 0, ...ngDevMode ? [{ debugName: "hovered" }] : /* istanbul ignore next */ []);
	visibility = createChartVisibility();
	hiddenSlices = this.visibility.hidden;
	onLegendToggle = this.visibility.toggle;
	primarySeries = computed(() => this.series()[0], ...ngDevMode ? [{ debugName: "primarySeries" }] : /* istanbul ignore next */ []);
	slices = computed(() => {
		const { width, height } = this.size();
		const series = this.primarySeries();
		if (!series || width <= 0 || height <= 0) return [];
		const padding = this.config().padding ?? DEFAULT_PADDING;
		const outerRadius = Math.max(Math.min(width, height) / 2 - padding, 0);
		const arcWidth = this.config().arcWidth ?? DEFAULT_ARC_WIDTH;
		const innerRadius = outerRadius * (1 - Math.min(Math.max(arcWidth, 0), 1));
		const centerX = width / 2;
		const centerY = height / 2;
		const values = series.data.map((value, index) => this.hiddenSlices().has(`${index}`) ? 0 : value ?? 0);
		return sliceAngles(values).map((slice, index) => ({
			key: `${index}`,
			path: arcPath(centerX, centerY, innerRadius, outerRadius, slice.startAngle, slice.endAngle),
			color: series.colors?.[index % series.colors.length] ?? series.color ?? "var(--tumaet-ui-primary-color)",
			context: {
				seriesIndex: 0,
				index,
				label: this.labels()[index] ?? "",
				seriesLabel: series.label,
				value: values[index],
				meta: series.meta?.[index]
			}
		}));
	}, ...ngDevMode ? [{ debugName: "slices" }] : /* istanbul ignore next */ []);
	legendPosition = computed(() => legendPositionOf(this.config().legend), ...ngDevMode ? [{ debugName: "legendPosition" }] : /* istanbul ignore next */ []);
	legendItems = computed(() => this.slices().map((slice) => ({
		key: slice.key,
		label: slice.context.label,
		color: slice.color,
		hidden: this.hiddenSlices().has(slice.key)
	})), ...ngDevMode ? [{ debugName: "legendItems" }] : /* istanbul ignore next */ []);
	tooltip = computed(() => {
		const hovered = this.hovered();
		const config = this.config().tooltip;
		if (!hovered || config === false) return;
		const slice = this.slices()[hovered.index];
		if (!slice) return;
		const context = slice.context;
		const title = config?.title ? config.title([context]) : context.label;
		const raw = config?.label ? config.label(context) : `${context.value}`;
		const after = config?.afterBody?.([context]);
		return {
			title,
			lines: [...Array.isArray(raw) ? raw : [raw], ...after ? Array.isArray(after) ? after : [after] : []].filter((line) => line !== ""),
			...placeTooltip(hovered)
		};
	}, ...ngDevMode ? [{ debugName: "tooltip" }] : /* istanbul ignore next */ []);
	accessibleRows = computed(() => this.labels().map((label, index) => ({
		label,
		values: [{
			seriesLabel: this.primarySeries()?.label,
			value: this.primarySeries()?.data[index]
		}]
	})), ...ngDevMode ? [{ debugName: "accessibleRows" }] : /* istanbul ignore next */ []);
	onSliceEnter(slice, event) {
		const host = this.hostElement.nativeElement.getBoundingClientRect();
		this.hovered.set({
			index: slice.context.index,
			x: event.clientX - host.left,
			y: event.clientY - host.top,
			hostWidth: host.width,
			hostHeight: host.height
		});
	}
	onSliceLeave() {
		this.hovered.set(void 0);
	}
	onSliceSelect(slice) {
		const { seriesIndex, index, label, seriesLabel, value, meta } = slice.context;
		this.dataSelect.emit({
			seriesIndex,
			index,
			label,
			seriesLabel,
			value,
			meta
		});
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiDoughnutChartComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiDoughnutChartComponent,
		isStandalone: true,
		selector: "tumaet-ui-doughnut-chart",
		inputs: {
			labels: {
				classPropertyName: "labels",
				publicName: "labels",
				isSignal: true,
				isRequired: true,
				transformFunction: null
			},
			series: {
				classPropertyName: "series",
				publicName: "series",
				isSignal: true,
				isRequired: true,
				transformFunction: null
			},
			config: {
				classPropertyName: "config",
				publicName: "config",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			ariaLabel: {
				classPropertyName: "ariaLabel",
				publicName: "ariaLabel",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			ariaLabelledBy: {
				classPropertyName: "ariaLabelledBy",
				publicName: "ariaLabelledBy",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			interactive: {
				classPropertyName: "interactive",
				publicName: "interactive",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		outputs: { dataSelect: "dataSelect" },
		host: { classAttribute: "tumaet-ui-doughnut-chart" },
		viewQueries: [{
			propertyName: "canvas",
			first: true,
			predicate: ["canvas"],
			descendants: true,
			isSignal: true
		}],
		ngImport: i0,
		template: "<div class=\"tumaet-ui-chart-layout\" [attr.data-legend]=\"legendPosition() ?? 'none'\">\n    <svg #canvas tumAetUiChartCanvas [ariaLabel]=\"ariaLabel()\" [ariaLabelledBy]=\"ariaLabelledBy()\">\n        @for (slice of slices(); track slice.key) {\n            <path\n                class=\"tumaet-ui-doughnut-chart-slice\"\n                [class.tumaet-ui-doughnut-chart-slice-interactive]=\"interactive()\"\n                [attr.d]=\"slice.path\"\n                [attr.fill]=\"slice.color\"\n                (mouseenter)=\"onSliceEnter(slice, $event)\"\n                (mousemove)=\"onSliceEnter(slice, $event)\"\n                (mouseleave)=\"onSliceLeave()\"\n                (click)=\"onSliceSelect(slice)\"\n            />\n        }\n    </svg>\n\n    @if (legendPosition() && legendItems().length) {\n        <tumaet-ui-chart-legend [items]=\"legendItems()\" [position]=\"legendPosition()!\" (toggleEntry)=\"onLegendToggle($event)\" />\n    }\n</div>\n\n@if (tooltip(); as tooltipView) {\n    <tumaet-ui-chart-tooltip [title]=\"tooltipView.title\" [lines]=\"tooltipView.lines\" [x]=\"tooltipView.x\" [y]=\"tooltipView.y\" [below]=\"tooltipView.below\" />\n}\n\n<tumaet-ui-chart-data-table [caption]=\"ariaLabel()\" [rows]=\"accessibleRows()\" />\n",
		styles: ["@layer tumaet-ui{:host{display:block;position:relative;width:100%;height:100%}.tumaet-ui-chart-layout{display:flex;width:100%;height:100%;gap:calc(var(--tumaet-ui-spacing) * 2)}.tumaet-ui-chart-layout[data-legend=right]{flex-direction:row}.tumaet-ui-chart-layout[data-legend=left]{flex-direction:row-reverse}.tumaet-ui-chart-layout[data-legend=bottom],.tumaet-ui-chart-layout[data-legend=none]{flex-direction:column}.tumaet-ui-chart-layout[data-legend=top]{flex-direction:column-reverse}.tumaet-ui-chart-canvas{flex:1 1 auto;min-width:0;min-height:0;overflow:visible}}\n", "@layer tumaet-ui{.tumaet-ui-doughnut-chart-slice-interactive{cursor:pointer}.tumaet-ui-doughnut-chart-slice:hover{filter:brightness(1.08)}}\n"],
		dependencies: [
			{
				kind: "directive",
				type: TumAetUiChartCanvasDirective,
				selector: "svg[tumAetUiChartCanvas]",
				inputs: ["ariaLabel", "ariaLabelledBy"]
			},
			{
				kind: "component",
				type: TumAetUiChartLegendComponent,
				selector: "tumaet-ui-chart-legend",
				inputs: ["items", "position"],
				outputs: ["toggleEntry"]
			},
			{
				kind: "component",
				type: TumAetUiChartTooltipComponent,
				selector: "tumaet-ui-chart-tooltip",
				inputs: [
					"title",
					"lines",
					"x",
					"y",
					"below"
				]
			},
			{
				kind: "component",
				type: TumAetUiChartDataTableComponent,
				selector: "tumaet-ui-chart-data-table",
				inputs: ["caption", "rows"]
			}
		],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiDoughnutChartComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-doughnut-chart",
			imports: [
				TumAetUiChartCanvasDirective,
				TumAetUiChartLegendComponent,
				TumAetUiChartTooltipComponent,
				TumAetUiChartDataTableComponent
			],
			changeDetection: ChangeDetectionStrategy.OnPush,
			host: { class: "tumaet-ui-doughnut-chart" },
			template: "<div class=\"tumaet-ui-chart-layout\" [attr.data-legend]=\"legendPosition() ?? 'none'\">\n    <svg #canvas tumAetUiChartCanvas [ariaLabel]=\"ariaLabel()\" [ariaLabelledBy]=\"ariaLabelledBy()\">\n        @for (slice of slices(); track slice.key) {\n            <path\n                class=\"tumaet-ui-doughnut-chart-slice\"\n                [class.tumaet-ui-doughnut-chart-slice-interactive]=\"interactive()\"\n                [attr.d]=\"slice.path\"\n                [attr.fill]=\"slice.color\"\n                (mouseenter)=\"onSliceEnter(slice, $event)\"\n                (mousemove)=\"onSliceEnter(slice, $event)\"\n                (mouseleave)=\"onSliceLeave()\"\n                (click)=\"onSliceSelect(slice)\"\n            />\n        }\n    </svg>\n\n    @if (legendPosition() && legendItems().length) {\n        <tumaet-ui-chart-legend [items]=\"legendItems()\" [position]=\"legendPosition()!\" (toggleEntry)=\"onLegendToggle($event)\" />\n    }\n</div>\n\n@if (tooltip(); as tooltipView) {\n    <tumaet-ui-chart-tooltip [title]=\"tooltipView.title\" [lines]=\"tooltipView.lines\" [x]=\"tooltipView.x\" [y]=\"tooltipView.y\" [below]=\"tooltipView.below\" />\n}\n\n<tumaet-ui-chart-data-table [caption]=\"ariaLabel()\" [rows]=\"accessibleRows()\" />\n",
			styles: ["@layer tumaet-ui{:host{display:block;position:relative;width:100%;height:100%}.tumaet-ui-chart-layout{display:flex;width:100%;height:100%;gap:calc(var(--tumaet-ui-spacing) * 2)}.tumaet-ui-chart-layout[data-legend=right]{flex-direction:row}.tumaet-ui-chart-layout[data-legend=left]{flex-direction:row-reverse}.tumaet-ui-chart-layout[data-legend=bottom],.tumaet-ui-chart-layout[data-legend=none]{flex-direction:column}.tumaet-ui-chart-layout[data-legend=top]{flex-direction:column-reverse}.tumaet-ui-chart-canvas{flex:1 1 auto;min-width:0;min-height:0;overflow:visible}}\n", "@layer tumaet-ui{.tumaet-ui-doughnut-chart-slice-interactive{cursor:pointer}.tumaet-ui-doughnut-chart-slice:hover{filter:brightness(1.08)}}\n"]
		}]
	}],
	propDecorators: {
		canvas: [{
			type: i0.ViewChild,
			args: ["canvas", { isSignal: true }]
		}],
		labels: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "labels",
				required: true
			}]
		}],
		series: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "series",
				required: true
			}]
		}],
		config: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "config",
				required: false
			}]
		}],
		ariaLabel: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "ariaLabel",
				required: false
			}]
		}],
		ariaLabelledBy: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "ariaLabelledBy",
				required: false
			}]
		}],
		interactive: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "interactive",
				required: false
			}]
		}],
		dataSelect: [{
			type: i0.Output,
			args: ["dataSelect"]
		}]
	}
});
function moveAndLine(points) {
	return points.map((point, index) => `${index === 0 ? "M" : "L"}${point.x},${point.y}`).join("");
}
function tangent(previous, point, next) {
	const leftRun = point.x - previous.x;
	const rightRun = next.x - point.x;
	const leftSlope = (point.y - previous.y) / (leftRun || 1);
	const rightSlope = (next.y - point.y) / (rightRun || 1);
	if (leftSlope * rightSlope <= 0) return 0;
	return 1 / ((2 * rightRun + leftRun) / (3 * (leftRun + rightRun)) / leftSlope + (rightRun + 2 * leftRun) / (3 * (leftRun + rightRun)) / rightSlope);
}
function monotoneCubicPath(points) {
	if (points.length < 3) return moveAndLine(points);
	const tangents = points.map((point, index) => {
		if (index === 0) return (points[1].y - point.y) / (points[1].x - point.x || 1);
		if (index === points.length - 1) return (point.y - points[index - 1].y) / (point.x - points[index - 1].x || 1);
		return tangent(points[index - 1], point, points[index + 1]);
	});
	let path = `M${points[0].x},${points[0].y}`;
	for (let i = 0; i < points.length - 1; i++) {
		const from = points[i];
		const to = points[i + 1];
		const third = (to.x - from.x) / 3;
		path += `C${from.x + third},${from.y + tangents[i] * third},${to.x - third},${to.y - tangents[i + 1] * third},${to.x},${to.y}`;
	}
	return path;
}
function linearPath(points) {
	return moveAndLine(points);
}
function segmentsOf(points, spanGaps) {
	const defined = points.filter((point) => point !== void 0);
	if (spanGaps) return defined.length ? [defined] : [];
	const segments = [];
	let current = [];
	for (const point of points) if (point) current.push(point);
	else if (current.length) {
		segments.push(current);
		current = [];
	}
	if (current.length) segments.push(current);
	return segments;
}
const POINT_RADIUS = 3;
const SELECT_RADIUS = 40;
const LINE_CATEGORY_PADDING = 0;
let nextLineChartId = 0;
var TumAetUiLineChartComponent = class TumAetUiLineChartComponent {
	hostElement = inject(ElementRef);
	canvas = viewChild.required("canvas", ...ngDevMode ? [{ debugName: "canvas" }] : /* istanbul ignore next */ []);
	labels = input.required(...ngDevMode ? [{ debugName: "labels" }] : /* istanbul ignore next */ []);
	series = input.required(...ngDevMode ? [{ debugName: "series" }] : /* istanbul ignore next */ []);
	config = input({}, ...ngDevMode ? [{ debugName: "config" }] : /* istanbul ignore next */ []);
	ariaLabel = input(...ngDevMode ? [void 0, { debugName: "ariaLabel" }] : /* istanbul ignore next */ []);
	ariaLabelledBy = input(...ngDevMode ? [void 0, { debugName: "ariaLabelledBy" }] : /* istanbul ignore next */ []);
	interactive = input(false, {
		...ngDevMode ? { debugName: "interactive" } : /* istanbul ignore next */ {},
		transform: booleanAttribute
	});
	dataSelect = output();
	pointRadius = POINT_RADIUS;
	accessibleName(context) {
		return datumAccessibleName(context, this.series().length > 1);
	}
	size = observeChartSize(this.canvas);
	hovered = signal(void 0, ...ngDevMode ? [{ debugName: "hovered" }] : /* istanbul ignore next */ []);
	visibility = createChartVisibility();
	hiddenSeries = this.visibility.hidden;
	onLegendToggle = this.visibility.toggle;
	visibleSeries = visibleChartSeries(this.series, this.hiddenSeries);
	minTickStep = computed(() => allIntegers(this.visibleSeries().flatMap(({ entry }) => [...entry.data])) ? 1 : 0, ...ngDevMode ? [{ debugName: "minTickStep" }] : /* istanbul ignore next */ []);
	valueDomain = computed(() => {
		const axis = this.config().yAxis;
		const values = finiteValues(this.visibleSeries().flatMap(({ entry }) => [...entry.data]));
		const dataMax = values.length ? Math.max(...values) : 0;
		const [niceMin, niceMax] = niceDomain(values.length ? Math.min(...values) : 0, dataMax, 5, this.minTickStep());
		return [axis?.min ?? niceMin, axis?.max ?? niceMax];
	}, ...ngDevMode ? [{ debugName: "valueDomain" }] : /* istanbul ignore next */ []);
	valueTickLabels = computed(() => {
		if ((this.config().yAxis?.display ?? true) === false) return [];
		const [min, max] = this.valueDomain();
		const format = this.config().yAxis?.tickFormatter;
		return linearScale([min, max], [0, 1]).ticks(5, this.minTickStep()).map((value) => ({
			value,
			text: format ? format(value) : `${value}`
		}));
	}, ...ngDevMode ? [{ debugName: "valueTickLabels" }] : /* istanbul ignore next */ []);
	frame = computed(() => cartesianFrame({
		size: this.size(),
		labels: this.config().xAxis?.display ?? true ? this.labels() : [],
		valueTicks: this.valueTickLabels(),
		horizontal: false,
		valueAxis: this.config().yAxis,
		categoryAxis: this.config().xAxis,
		xAxisTitle: this.config().xAxis?.label,
		yAxisTitle: this.config().yAxis?.label
	}), ...ngDevMode ? [{ debugName: "frame" }] : /* istanbul ignore next */ []);
	plot = computed(() => this.frame().plot, ...ngDevMode ? [{ debugName: "plot" }] : /* istanbul ignore next */ []);
	clipId = `tumaet-ui-line-chart-clip-${nextLineChartId++}`;
	valueScale = computed(() => {
		const [min, max] = this.valueDomain();
		return linearScale([min, max], [this.plot().height, 0]);
	}, ...ngDevMode ? [{ debugName: "valueScale" }] : /* istanbul ignore next */ []);
	categoryScale = computed(() => bandScale(this.labels().length, this.plot().width, LINE_CATEGORY_PADDING), ...ngDevMode ? [{ debugName: "categoryScale" }] : /* istanbul ignore next */ []);
	lines = computed(() => {
		const plot = this.plot();
		if (plot.width <= 0 || plot.height <= 0) return [];
		const categories = this.categoryScale();
		const valueScale = this.valueScale();
		const monotone = this.config().monotone ?? false;
		const spanGaps = this.config().spanGaps ?? false;
		const showPoints = this.config().points ?? true;
		return this.visibleSeries().map(({ entry, index: seriesIndex }) => {
			const positioned = this.labels().map((_, index) => {
				const value = entry.data[index];
				if (value === void 0 || value === null || !Number.isFinite(value)) return;
				return {
					x: categories.center(index),
					y: valueScale(value)
				};
			});
			const build = monotone ? monotoneCubicPath : linearPath;
			const paths = segmentsOf(positioned, spanGaps).map(build);
			const color = entry.color ?? "var(--tumaet-ui-primary-color)";
			return {
				key: `${seriesIndex}`,
				paths,
				color,
				dashed: entry.referenceLine ?? false,
				points: showPoints && !entry.referenceLine ? positioned.flatMap((point, index) => point ? [{
					key: `${seriesIndex}-${index}`,
					x: point.x,
					y: point.y,
					context: {
						seriesIndex,
						index,
						label: this.labels()[index],
						seriesLabel: entry.label,
						value: entry.data[index],
						meta: entry.meta?.[index]
					}
				}] : []) : []
			};
		});
	}, ...ngDevMode ? [{ debugName: "lines" }] : /* istanbul ignore next */ []);
	gridLines = computed(() => this.config().yAxis?.display ?? true ? gridLineViews(this.plot(), this.valueScale(), this.valueTickLabels(), false) : [], ...ngDevMode ? [{ debugName: "gridLines" }] : /* istanbul ignore next */ []);
	ticks = computed(() => {
		const plot = this.plot();
		const value = this.config().yAxis?.display ?? true ? valueTickViews(plot, this.valueScale(), this.valueTickLabels(), false) : [];
		const category = this.config().xAxis?.display ?? true ? categoryTickViews(plot, this.categoryScale(), this.labels(), false, this.frame().rotateCategoryLabels, this.config().xAxis?.tickFormatter, this.frame().categoryLabelBudget) : [];
		return [...value, ...category];
	}, ...ngDevMode ? [{ debugName: "ticks" }] : /* istanbul ignore next */ []);
	axisTitles = computed(() => axisTitleViews(this.plot(), this.frame().margin, this.config().xAxis?.label, this.config().yAxis?.label), ...ngDevMode ? [{ debugName: "axisTitles" }] : /* istanbul ignore next */ []);
	legendPosition = computed(() => legendPositionOf(this.config().legend), ...ngDevMode ? [{ debugName: "legendPosition" }] : /* istanbul ignore next */ []);
	legendItems = computed(() => seriesLegendItems(this.series(), this.hiddenSeries(), "exclude"), ...ngDevMode ? [{ debugName: "legendItems" }] : /* istanbul ignore next */ []);
	guideX = computed(() => {
		const hovered = this.hovered();
		return hovered === void 0 ? void 0 : this.categoryScale().center(hovered.index);
	}, ...ngDevMode ? [{ debugName: "guideX" }] : /* istanbul ignore next */ []);
	tooltip = computed(() => {
		const hovered = this.hovered();
		const config = this.config().tooltip;
		if (!hovered || config === false) return;
		const contexts = [];
		this.visibleSeries().forEach(({ entry, index: seriesIndex }) => {
			const value = entry.data[hovered.index];
			if (entry.referenceLine || value === void 0 || value === null || !Number.isFinite(value)) return;
			contexts.push({
				seriesIndex,
				index: hovered.index,
				label: this.labels()[hovered.index],
				seriesLabel: entry.label,
				value,
				meta: entry.meta?.[hovered.index]
			});
		});
		if (!contexts.length) return;
		const title = config?.title ? config.title(contexts) : this.labels()[hovered.index];
		const lines = contexts.flatMap((context) => {
			const raw = config?.label ? config.label(context) : `${context.seriesLabel ? `${context.seriesLabel}: ` : ""}${context.value}`;
			return Array.isArray(raw) ? raw : [raw];
		});
		const after = config?.afterBody?.(contexts);
		return {
			title,
			lines: [...lines, ...after ? Array.isArray(after) ? after : [after] : []].filter((line) => line !== ""),
			...placeTooltip(hovered)
		};
	}, ...ngDevMode ? [{ debugName: "tooltip" }] : /* istanbul ignore next */ []);
	accessibleRows = computed(() => chartDataRows(this.labels(), this.series()), ...ngDevMode ? [{ debugName: "accessibleRows" }] : /* istanbul ignore next */ []);
	onPlotMove(event) {
		const labels = this.labels();
		if (!labels.length) return;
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
		this.hovered.set({
			index: nearest,
			x: event.clientX - host.left,
			y: event.clientY - host.top,
			hostWidth: host.width,
			hostHeight: host.height
		});
	}
	onPlotLeave() {
		this.hovered.set(void 0);
	}
	onPointSelect(context) {
		const { seriesIndex, index, label, seriesLabel, value, meta } = context;
		this.dataSelect.emit({
			seriesIndex,
			index,
			label,
			seriesLabel,
			value,
			meta
		});
	}
	onPlotClick(event) {
		if (!this.hovered()) return;
		const canvas = this.canvas().nativeElement.getBoundingClientRect();
		const plot = this.plot();
		const clickX = event.clientX - canvas.left - plot.left;
		const clickY = event.clientY - canvas.top - plot.top;
		let nearest;
		let shortest = Number.POSITIVE_INFINITY;
		for (const line of this.lines()) for (const point of line.points) {
			const distance = Math.hypot(point.x - clickX, point.y - clickY);
			if (distance < shortest) {
				shortest = distance;
				nearest = point.context;
			}
		}
		if (!nearest || shortest > SELECT_RADIUS) return;
		const { seriesIndex, index, label, seriesLabel, value, meta } = nearest;
		this.dataSelect.emit({
			seriesIndex,
			index,
			label,
			seriesLabel,
			value,
			meta
		});
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiLineChartComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiLineChartComponent,
		isStandalone: true,
		selector: "tumaet-ui-line-chart",
		inputs: {
			labels: {
				classPropertyName: "labels",
				publicName: "labels",
				isSignal: true,
				isRequired: true,
				transformFunction: null
			},
			series: {
				classPropertyName: "series",
				publicName: "series",
				isSignal: true,
				isRequired: true,
				transformFunction: null
			},
			config: {
				classPropertyName: "config",
				publicName: "config",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			ariaLabel: {
				classPropertyName: "ariaLabel",
				publicName: "ariaLabel",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			ariaLabelledBy: {
				classPropertyName: "ariaLabelledBy",
				publicName: "ariaLabelledBy",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			interactive: {
				classPropertyName: "interactive",
				publicName: "interactive",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		outputs: { dataSelect: "dataSelect" },
		host: { classAttribute: "tumaet-ui-line-chart" },
		viewQueries: [{
			propertyName: "canvas",
			first: true,
			predicate: ["canvas"],
			descendants: true,
			isSignal: true
		}],
		ngImport: i0,
		template: "<div class=\"tumaet-ui-chart-layout\" [attr.data-legend]=\"legendPosition() ?? 'none'\">\n    <svg #canvas tumAetUiChartCanvas [ariaLabel]=\"ariaLabel()\" [ariaLabelledBy]=\"ariaLabelledBy()\">\n        <svg:defs tumAetUiChartClipPath [clipId]=\"clipId\" [plot]=\"plot()\" />\n        <g [attr.transform]=\"'translate(' + plot().left + ' ' + plot().top + ')'\">\n            <svg:g tumAetUiChartAxes [gridLines]=\"gridLines()\" [ticks]=\"ticks()\" [titles]=\"axisTitles()\" />\n\n            @if (guideX(); as x) {\n                <line class=\"tumaet-ui-line-chart-guide\" [attr.x1]=\"x\" [attr.y1]=\"0\" [attr.x2]=\"x\" [attr.y2]=\"plot().height\" />\n            }\n\n            <!-- A point outside the configured axis limits is clipped to the plot rather than drawn past the\n                 container. The hit area below stays unclipped so hovering still works at the edges. -->\n            <g [attr.clip-path]=\"'url(#' + clipId + ')'\">\n                @for (line of lines(); track line.key) {\n                    @for (path of line.paths; track $index) {\n                        <path class=\"tumaet-ui-line-chart-line\" [class.tumaet-ui-line-chart-line-dashed]=\"line.dashed\" [attr.d]=\"path\" [attr.stroke]=\"line.color\" fill=\"none\" />\n                    }\n                }\n\n                @for (line of lines(); track line.key) {\n                    @for (point of line.points; track point.key) {\n                        <circle\n                            class=\"tumaet-ui-line-chart-point\"\n                            [class.tumaet-ui-line-chart-point-interactive]=\"interactive()\"\n                            [attr.cx]=\"point.x\"\n                            [attr.cy]=\"point.y\"\n                            [attr.r]=\"pointRadius\"\n                            [attr.fill]=\"line.color\"\n                            [attr.role]=\"interactive() ? 'button' : undefined\"\n                            [attr.tabindex]=\"interactive() ? 0 : undefined\"\n                            [attr.aria-label]=\"interactive() ? accessibleName(point.context) : undefined\"\n                            (keydown.enter)=\"onPointSelect(point.context)\"\n                            (keydown.space)=\"onPointSelect(point.context); $event.preventDefault()\"\n                        />\n                    }\n                }\n            </g>\n\n            <!--\n              Sits above the series so that hovering anywhere in the plot reports the nearest\n              category, and clicking selects the nearest point rather than only the marker itself.\n            -->\n            <rect\n                class=\"tumaet-ui-line-chart-hit-area\"\n                [class.tumaet-ui-line-chart-hit-area-interactive]=\"interactive()\"\n                [attr.width]=\"plot().width\"\n                [attr.height]=\"plot().height\"\n                (mousemove)=\"onPlotMove($event)\"\n                (mouseleave)=\"onPlotLeave()\"\n                (click)=\"onPlotClick($event)\"\n            />\n        </g>\n    </svg>\n\n    @if (legendPosition() && legendItems().length) {\n        <tumaet-ui-chart-legend [items]=\"legendItems()\" [position]=\"legendPosition()!\" (toggleEntry)=\"onLegendToggle($event)\" />\n    }\n</div>\n\n@if (tooltip(); as tooltipView) {\n    <tumaet-ui-chart-tooltip [title]=\"tooltipView.title\" [lines]=\"tooltipView.lines\" [x]=\"tooltipView.x\" [y]=\"tooltipView.y\" [below]=\"tooltipView.below\" />\n}\n\n<tumaet-ui-chart-data-table [caption]=\"ariaLabel()\" [rows]=\"accessibleRows()\" />\n",
		styles: ["@layer tumaet-ui{:host{display:block;position:relative;width:100%;height:100%}.tumaet-ui-chart-layout{display:flex;width:100%;height:100%;gap:calc(var(--tumaet-ui-spacing) * 2)}.tumaet-ui-chart-layout[data-legend=right]{flex-direction:row}.tumaet-ui-chart-layout[data-legend=left]{flex-direction:row-reverse}.tumaet-ui-chart-layout[data-legend=bottom],.tumaet-ui-chart-layout[data-legend=none]{flex-direction:column}.tumaet-ui-chart-layout[data-legend=top]{flex-direction:column-reverse}.tumaet-ui-chart-canvas{flex:1 1 auto;min-width:0;min-height:0;overflow:visible}}\n", "@layer tumaet-ui{.tumaet-ui-line-chart-line{stroke-width:2;fill:none}.tumaet-ui-line-chart-line-dashed{stroke-dasharray:5 5;stroke-width:1.5}.tumaet-ui-line-chart-point{pointer-events:none}.tumaet-ui-line-chart-point-interactive{pointer-events:all;cursor:pointer}.tumaet-ui-line-chart-guide{stroke:var(--tumaet-ui-border-color);stroke-width:1}.tumaet-ui-line-chart-hit-area{fill:transparent}.tumaet-ui-line-chart-hit-area-interactive{cursor:pointer}}\n"],
		dependencies: [
			{
				kind: "component",
				type: TumAetUiChartClipPathComponent,
				selector: "defs[tumAetUiChartClipPath]",
				inputs: ["clipId", "plot"]
			},
			{
				kind: "directive",
				type: TumAetUiChartCanvasDirective,
				selector: "svg[tumAetUiChartCanvas]",
				inputs: ["ariaLabel", "ariaLabelledBy"]
			},
			{
				kind: "component",
				type: TumAetUiChartAxesComponent,
				selector: "g[tumAetUiChartAxes]",
				inputs: [
					"gridLines",
					"ticks",
					"titles"
				]
			},
			{
				kind: "component",
				type: TumAetUiChartLegendComponent,
				selector: "tumaet-ui-chart-legend",
				inputs: ["items", "position"],
				outputs: ["toggleEntry"]
			},
			{
				kind: "component",
				type: TumAetUiChartTooltipComponent,
				selector: "tumaet-ui-chart-tooltip",
				inputs: [
					"title",
					"lines",
					"x",
					"y",
					"below"
				]
			},
			{
				kind: "component",
				type: TumAetUiChartDataTableComponent,
				selector: "tumaet-ui-chart-data-table",
				inputs: ["caption", "rows"]
			}
		],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiLineChartComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-line-chart",
			imports: [
				TumAetUiChartClipPathComponent,
				TumAetUiChartCanvasDirective,
				TumAetUiChartAxesComponent,
				TumAetUiChartLegendComponent,
				TumAetUiChartTooltipComponent,
				TumAetUiChartDataTableComponent
			],
			changeDetection: ChangeDetectionStrategy.OnPush,
			host: { class: "tumaet-ui-line-chart" },
			template: "<div class=\"tumaet-ui-chart-layout\" [attr.data-legend]=\"legendPosition() ?? 'none'\">\n    <svg #canvas tumAetUiChartCanvas [ariaLabel]=\"ariaLabel()\" [ariaLabelledBy]=\"ariaLabelledBy()\">\n        <svg:defs tumAetUiChartClipPath [clipId]=\"clipId\" [plot]=\"plot()\" />\n        <g [attr.transform]=\"'translate(' + plot().left + ' ' + plot().top + ')'\">\n            <svg:g tumAetUiChartAxes [gridLines]=\"gridLines()\" [ticks]=\"ticks()\" [titles]=\"axisTitles()\" />\n\n            @if (guideX(); as x) {\n                <line class=\"tumaet-ui-line-chart-guide\" [attr.x1]=\"x\" [attr.y1]=\"0\" [attr.x2]=\"x\" [attr.y2]=\"plot().height\" />\n            }\n\n            <!-- A point outside the configured axis limits is clipped to the plot rather than drawn past the\n                 container. The hit area below stays unclipped so hovering still works at the edges. -->\n            <g [attr.clip-path]=\"'url(#' + clipId + ')'\">\n                @for (line of lines(); track line.key) {\n                    @for (path of line.paths; track $index) {\n                        <path class=\"tumaet-ui-line-chart-line\" [class.tumaet-ui-line-chart-line-dashed]=\"line.dashed\" [attr.d]=\"path\" [attr.stroke]=\"line.color\" fill=\"none\" />\n                    }\n                }\n\n                @for (line of lines(); track line.key) {\n                    @for (point of line.points; track point.key) {\n                        <circle\n                            class=\"tumaet-ui-line-chart-point\"\n                            [class.tumaet-ui-line-chart-point-interactive]=\"interactive()\"\n                            [attr.cx]=\"point.x\"\n                            [attr.cy]=\"point.y\"\n                            [attr.r]=\"pointRadius\"\n                            [attr.fill]=\"line.color\"\n                            [attr.role]=\"interactive() ? 'button' : undefined\"\n                            [attr.tabindex]=\"interactive() ? 0 : undefined\"\n                            [attr.aria-label]=\"interactive() ? accessibleName(point.context) : undefined\"\n                            (keydown.enter)=\"onPointSelect(point.context)\"\n                            (keydown.space)=\"onPointSelect(point.context); $event.preventDefault()\"\n                        />\n                    }\n                }\n            </g>\n\n            <!--\n              Sits above the series so that hovering anywhere in the plot reports the nearest\n              category, and clicking selects the nearest point rather than only the marker itself.\n            -->\n            <rect\n                class=\"tumaet-ui-line-chart-hit-area\"\n                [class.tumaet-ui-line-chart-hit-area-interactive]=\"interactive()\"\n                [attr.width]=\"plot().width\"\n                [attr.height]=\"plot().height\"\n                (mousemove)=\"onPlotMove($event)\"\n                (mouseleave)=\"onPlotLeave()\"\n                (click)=\"onPlotClick($event)\"\n            />\n        </g>\n    </svg>\n\n    @if (legendPosition() && legendItems().length) {\n        <tumaet-ui-chart-legend [items]=\"legendItems()\" [position]=\"legendPosition()!\" (toggleEntry)=\"onLegendToggle($event)\" />\n    }\n</div>\n\n@if (tooltip(); as tooltipView) {\n    <tumaet-ui-chart-tooltip [title]=\"tooltipView.title\" [lines]=\"tooltipView.lines\" [x]=\"tooltipView.x\" [y]=\"tooltipView.y\" [below]=\"tooltipView.below\" />\n}\n\n<tumaet-ui-chart-data-table [caption]=\"ariaLabel()\" [rows]=\"accessibleRows()\" />\n",
			styles: ["@layer tumaet-ui{:host{display:block;position:relative;width:100%;height:100%}.tumaet-ui-chart-layout{display:flex;width:100%;height:100%;gap:calc(var(--tumaet-ui-spacing) * 2)}.tumaet-ui-chart-layout[data-legend=right]{flex-direction:row}.tumaet-ui-chart-layout[data-legend=left]{flex-direction:row-reverse}.tumaet-ui-chart-layout[data-legend=bottom],.tumaet-ui-chart-layout[data-legend=none]{flex-direction:column}.tumaet-ui-chart-layout[data-legend=top]{flex-direction:column-reverse}.tumaet-ui-chart-canvas{flex:1 1 auto;min-width:0;min-height:0;overflow:visible}}\n", "@layer tumaet-ui{.tumaet-ui-line-chart-line{stroke-width:2;fill:none}.tumaet-ui-line-chart-line-dashed{stroke-dasharray:5 5;stroke-width:1.5}.tumaet-ui-line-chart-point{pointer-events:none}.tumaet-ui-line-chart-point-interactive{pointer-events:all;cursor:pointer}.tumaet-ui-line-chart-guide{stroke:var(--tumaet-ui-border-color);stroke-width:1}.tumaet-ui-line-chart-hit-area{fill:transparent}.tumaet-ui-line-chart-hit-area-interactive{cursor:pointer}}\n"]
		}]
	}],
	propDecorators: {
		canvas: [{
			type: i0.ViewChild,
			args: ["canvas", { isSignal: true }]
		}],
		labels: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "labels",
				required: true
			}]
		}],
		series: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "series",
				required: true
			}]
		}],
		config: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "config",
				required: false
			}]
		}],
		ariaLabel: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "ariaLabel",
				required: false
			}]
		}],
		ariaLabelledBy: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "ariaLabelledBy",
				required: false
			}]
		}],
		interactive: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "interactive",
				required: false
			}]
		}],
		dataSelect: [{
			type: i0.Output,
			args: ["dataSelect"]
		}]
	}
});
export { TumAetUiDoughnutChartComponent as n, TumAetUiBarChartComponent as r, TumAetUiLineChartComponent as t };

//# sourceMappingURL=chart-CkqhtDkP.mjs.map