import { t as TUM_AET_UI_TRANSLATOR } from "./tumaet-ui-translations-CLGnB06W.mjs";
import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, DestroyRef, ElementRef, Renderer2, TemplateRef, computed, contentChildren, effect, inject, input, output, signal, untracked } from "@angular/core";
import { DOCUMENT, NgTemplateOutlet } from "@angular/common";
var TumAetUiSplitterComponent = class TumAetUiSplitterComponent {
	element = inject(ElementRef);
	document = inject(DOCUMENT);
	destroyRef = inject(DestroyRef);
	renderer = inject(Renderer2);
	translator = inject(TUM_AET_UI_TRANSLATOR);
	layout = input("horizontal", ...ngDevMode ? [{ debugName: "layout" }] : /* istanbul ignore next */ []);
	panelSizes = input([50, 50], ...ngDevMode ? [{ debugName: "panelSizes" }] : /* istanbul ignore next */ []);
	minSizes = input([10, 10], ...ngDevMode ? [{ debugName: "minSizes" }] : /* istanbul ignore next */ []);
	stateKey = input(...ngDevMode ? [void 0, { debugName: "stateKey" }] : /* istanbul ignore next */ []);
	ariaLabel = input(...ngDevMode ? [void 0, { debugName: "ariaLabel" }] : /* istanbul ignore next */ []);
	gutterSize = input(...ngDevMode ? [void 0, { debugName: "gutterSize" }] : /* istanbul ignore next */ []);
	collapsedSecondSize = input(...ngDevMode ? [void 0, { debugName: "collapsedSecondSize" }] : /* istanbul ignore next */ []);
	sizesChange = output();
	resizeEnd = output();
	panels = contentChildren("panel", {
		...ngDevMode ? { debugName: "panels" } : /* istanbul ignore next */ {},
		read: TemplateRef
	});
	size = signal(50, ...ngDevMode ? [{ debugName: "size" }] : /* istanbul ignore next */ []);
	minimums = computed(() => {
		const first = this.percentage(this.minSizes()[0]);
		const second = this.percentage(this.minSizes()[1]);
		const sum = first + second;
		return sum > 100 ? [first * 100 / sum, second * 100 / sum] : [first, second];
	}, ...ngDevMode ? [{ debugName: "minimums" }] : /* istanbul ignore next */ []);
	minimum = computed(() => this.minimums()[0], ...ngDevMode ? [{ debugName: "minimum" }] : /* istanbul ignore next */ []);
	maximum = computed(() => 100 - this.minimums()[1], ...ngDevMode ? [{ debugName: "maximum" }] : /* istanbul ignore next */ []);
	safeGutterSize = computed(() => {
		const size = this.gutterSize();
		return size !== void 0 && Number.isFinite(size) ? Math.max(0, size) : void 0;
	}, ...ngDevMode ? [{ debugName: "safeGutterSize" }] : /* istanbul ignore next */ []);
	separatorLabel = computed(() => {
		this.translator.translationChanges?.();
		return this.ariaLabel() || this.translator.translate("tumAetUi.splitter.resize");
	}, ...ngDevMode ? [{ debugName: "separatorLabel" }] : /* istanbul ignore next */ []);
	dragCleanup;
	constructor() {
		this.destroyRef.onDestroy(() => this.dragCleanup?.());
		effect(() => {
			const key = this.storageKey();
			const [first, second] = this.panelSizes();
			const sum = first + second;
			let initial = Number.isFinite(sum) && first >= 0 && second >= 0 && sum > 0 ? first * 100 / sum : 50;
			if (key) try {
				const stored = this.document.defaultView?.localStorage.getItem(key);
				if (stored !== void 0 && stored !== null && Number.isFinite(Number(stored))) initial = Number(stored);
			} catch {}
			const next = this.clamp(initial);
			if (Math.abs(next - untracked(this.size)) > 1e-9) this.dragCleanup?.();
			this.size.set(next);
		});
		effect(() => {
			this.minSizes();
			this.layout();
			this.collapsedSecondSize();
			this.gutterSize();
			this.dragCleanup?.();
		});
	}
	resizeWithKeyboard(event) {
		if (this.collapsedSecondSize()) return;
		const decrease = this.layout() === "horizontal" ? "ArrowLeft" : "ArrowUp";
		const increase = this.layout() === "horizontal" ? "ArrowRight" : "ArrowDown";
		let value = this.size();
		if (event.key === decrease) value -= event.shiftKey ? 10 : 2;
		else if (event.key === increase) value += event.shiftKey ? 10 : 2;
		else if (event.key === "Home") value = this.minimum();
		else if (event.key === "End") value = this.maximum();
		else return;
		event.preventDefault();
		this.update(value);
		this.persist();
	}
	startResize(event) {
		if (event.button !== 0 || this.collapsedSecondSize()) return;
		event.preventDefault();
		this.dragCleanup?.();
		const horizontal = this.layout() === "horizontal";
		const bounds = this.element.nativeElement.getBoundingClientRect();
		const separator = event.currentTarget;
		const gutterBounds = separator.getBoundingClientRect();
		const measuredGutter = horizontal ? gutterBounds.width : gutterBounds.height;
		const cssGutter = Number.parseFloat(this.document.defaultView?.getComputedStyle(separator).flexBasis ?? "");
		const fallbackGutter = this.safeGutterSize() ?? (Number.isFinite(cssGutter) && cssGutter >= 0 ? cssGutter : 6);
		const available = (horizontal ? bounds.width : bounds.height) - (measuredGutter > 0 ? measuredGutter : fallbackGutter);
		if (available <= 0) return;
		const start = horizontal ? event.clientX : event.clientY;
		const previous = this.size();
		const pointerId = event.pointerId;
		separator.focus();
		separator.setPointerCapture?.(pointerId);
		const shield = this.document.createElement("div");
		shield.setAttribute("data-tumaet-splitter-shield", "");
		shield.setAttribute("aria-hidden", "true");
		shield.style.cssText = `position:fixed;inset:0;z-index:2147483647;touch-action:none;user-select:none;cursor:${horizontal ? "col-resize" : "row-resize"}`;
		this.document.body.appendChild(shield);
		const listeners = [];
		const cleanup = () => {
			listeners.forEach((remove) => remove());
			shield.remove();
			if (separator.hasPointerCapture?.(pointerId)) separator.releasePointerCapture(pointerId);
			this.dragCleanup = void 0;
		};
		this.dragCleanup = cleanup;
		const cancel = () => {
			cleanup();
			this.update(previous);
		};
		const cancelPointer = (cancelled) => {
			if (cancelled.pointerId === pointerId) cancel();
		};
		listeners.push(this.renderer.listen(this.document, "pointermove", (move) => {
			if (move.pointerId === pointerId) this.update(previous + ((horizontal ? move.clientX : move.clientY) - start) * 100 / available);
		}));
		listeners.push(this.renderer.listen(this.document, "pointerup", (end) => {
			if (end.pointerId === pointerId) {
				cleanup();
				this.persist();
			}
		}));
		listeners.push(this.renderer.listen(this.document, "pointercancel", cancelPointer));
		listeners.push(this.renderer.listen(separator, "lostpointercapture", cancelPointer));
		if (this.document.defaultView) listeners.push(this.renderer.listen(this.document.defaultView, "blur", cancel));
	}
	percentage(value) {
		return Number.isFinite(value) ? Math.max(0, Math.min(100, value)) : 0;
	}
	clamp(value) {
		return Math.max(this.minimum(), Math.min(this.maximum(), Number.isFinite(value) ? value : 50));
	}
	values() {
		return [this.size(), 100 - this.size()];
	}
	update(value) {
		this.size.set(this.clamp(value));
		this.sizesChange.emit(this.values());
	}
	storageKey() {
		const key = this.stateKey();
		return key ? `${key}-${this.layout()}` : void 0;
	}
	persist() {
		const key = this.storageKey();
		if (key) try {
			this.document.defaultView?.localStorage.setItem(key, String(this.size()));
		} catch {}
		this.resizeEnd.emit(this.values());
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiSplitterComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.2.0",
		version: "22.3.2",
		type: TumAetUiSplitterComponent,
		isStandalone: true,
		selector: "tumaet-ui-splitter",
		inputs: {
			layout: {
				classPropertyName: "layout",
				publicName: "layout",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			panelSizes: {
				classPropertyName: "panelSizes",
				publicName: "panelSizes",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			minSizes: {
				classPropertyName: "minSizes",
				publicName: "minSizes",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			stateKey: {
				classPropertyName: "stateKey",
				publicName: "stateKey",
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
			gutterSize: {
				classPropertyName: "gutterSize",
				publicName: "gutterSize",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			collapsedSecondSize: {
				classPropertyName: "collapsedSecondSize",
				publicName: "collapsedSecondSize",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		outputs: {
			sizesChange: "sizesChange",
			resizeEnd: "resizeEnd"
		},
		host: { properties: {
			"attr.data-layout": "layout()",
			"class.vertical": "layout() === \"vertical\""
		} },
		queries: [{
			propertyName: "panels",
			predicate: ["panel"],
			read: TemplateRef,
			isSignal: true
		}],
		ngImport: i0,
		template: "<div class=\"tumaet-ui-splitter-panel\" data-testid=\"splitter-panel\" [style.flex]=\"collapsedSecondSize() ? '1 1 0' : size() + ' 1 0'\">\n    <ng-container [ngTemplateOutlet]=\"panels()[0] ?? null\" />\n</div>\n<div\n    class=\"tumaet-ui-splitter-separator\"\n    role=\"separator\"\n    tabindex=\"0\"\n    data-testid=\"splitter-gutter\"\n    [hidden]=\"!!collapsedSecondSize()\"\n    [attr.aria-label]=\"separatorLabel()\"\n    [attr.aria-orientation]=\"layout() === 'horizontal' ? 'vertical' : 'horizontal'\"\n    [attr.aria-valuenow]=\"size()\"\n    [attr.aria-valuemin]=\"minimum()\"\n    [attr.aria-valuemax]=\"maximum()\"\n    [style.flex-basis.px]=\"safeGutterSize()\"\n    (pointerdown)=\"startResize($event)\"\n    (keydown)=\"resizeWithKeyboard($event)\"\n></div>\n<div class=\"tumaet-ui-splitter-panel\" data-testid=\"splitter-panel\" [style.flex]=\"collapsedSecondSize() ? '0 0 ' + collapsedSecondSize() : 100 - size() + ' 1 0'\">\n    <ng-container [ngTemplateOutlet]=\"panels()[1] ?? null\" />\n</div>\n",
		styles: ["@layer tumaet-ui{:host{display:flex;flex:1;width:100%;height:100%;min-width:0;min-height:0;overflow:hidden}.tumaet-ui-splitter-panel{display:flex;flex-direction:column;flex-basis:0;min-width:0;min-height:0;overflow:hidden}.tumaet-ui-splitter-separator{flex:0 0 var(--tumaet-ui-splitter-divider-size, 6px);display:flex;align-items:center;justify-content:center;cursor:ew-resize;touch-action:none;-webkit-user-select:none;user-select:none}.tumaet-ui-splitter-separator[hidden]{display:none}.tumaet-ui-splitter-separator:after{content:\"\";height:1.5rem;width:.375rem;background:linear-gradient(to right,var(--tumaet-ui-muted-color) 0 1px,transparent 1px 4px,var(--tumaet-ui-muted-color) 4px 5px,transparent 5px)}.tumaet-ui-splitter-separator:focus-visible{outline:2px solid var(--tumaet-ui-primary-color);outline-offset:-2px;border-radius:var(--tumaet-ui-radius-sm)}:host([data-layout=\"vertical\"]){flex-direction:column}:host([data-layout=\"vertical\"]) .tumaet-ui-splitter-separator{cursor:ns-resize}:host([data-layout=\"vertical\"]) .tumaet-ui-splitter-separator:after{width:1.5rem;height:.375rem;background:linear-gradient(to bottom,var(--tumaet-ui-muted-color) 0 1px,transparent 1px 4px,var(--tumaet-ui-muted-color) 4px 5px,transparent 5px)}}\n"],
		dependencies: [{
			kind: "directive",
			type: NgTemplateOutlet,
			selector: "[ngTemplateOutlet]",
			inputs: [
				"ngTemplateOutletContext",
				"ngTemplateOutlet",
				"ngTemplateOutletInjector"
			]
		}],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiSplitterComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-splitter",
			imports: [NgTemplateOutlet],
			host: {
				"[attr.data-layout]": "layout()",
				"[class.vertical]": "layout() === \"vertical\""
			},
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<div class=\"tumaet-ui-splitter-panel\" data-testid=\"splitter-panel\" [style.flex]=\"collapsedSecondSize() ? '1 1 0' : size() + ' 1 0'\">\n    <ng-container [ngTemplateOutlet]=\"panels()[0] ?? null\" />\n</div>\n<div\n    class=\"tumaet-ui-splitter-separator\"\n    role=\"separator\"\n    tabindex=\"0\"\n    data-testid=\"splitter-gutter\"\n    [hidden]=\"!!collapsedSecondSize()\"\n    [attr.aria-label]=\"separatorLabel()\"\n    [attr.aria-orientation]=\"layout() === 'horizontal' ? 'vertical' : 'horizontal'\"\n    [attr.aria-valuenow]=\"size()\"\n    [attr.aria-valuemin]=\"minimum()\"\n    [attr.aria-valuemax]=\"maximum()\"\n    [style.flex-basis.px]=\"safeGutterSize()\"\n    (pointerdown)=\"startResize($event)\"\n    (keydown)=\"resizeWithKeyboard($event)\"\n></div>\n<div class=\"tumaet-ui-splitter-panel\" data-testid=\"splitter-panel\" [style.flex]=\"collapsedSecondSize() ? '0 0 ' + collapsedSecondSize() : 100 - size() + ' 1 0'\">\n    <ng-container [ngTemplateOutlet]=\"panels()[1] ?? null\" />\n</div>\n",
			styles: ["@layer tumaet-ui{:host{display:flex;flex:1;width:100%;height:100%;min-width:0;min-height:0;overflow:hidden}.tumaet-ui-splitter-panel{display:flex;flex-direction:column;flex-basis:0;min-width:0;min-height:0;overflow:hidden}.tumaet-ui-splitter-separator{flex:0 0 var(--tumaet-ui-splitter-divider-size, 6px);display:flex;align-items:center;justify-content:center;cursor:ew-resize;touch-action:none;-webkit-user-select:none;user-select:none}.tumaet-ui-splitter-separator[hidden]{display:none}.tumaet-ui-splitter-separator:after{content:\"\";height:1.5rem;width:.375rem;background:linear-gradient(to right,var(--tumaet-ui-muted-color) 0 1px,transparent 1px 4px,var(--tumaet-ui-muted-color) 4px 5px,transparent 5px)}.tumaet-ui-splitter-separator:focus-visible{outline:2px solid var(--tumaet-ui-primary-color);outline-offset:-2px;border-radius:var(--tumaet-ui-radius-sm)}:host([data-layout=\"vertical\"]){flex-direction:column}:host([data-layout=\"vertical\"]) .tumaet-ui-splitter-separator{cursor:ns-resize}:host([data-layout=\"vertical\"]) .tumaet-ui-splitter-separator:after{width:1.5rem;height:.375rem;background:linear-gradient(to bottom,var(--tumaet-ui-muted-color) 0 1px,transparent 1px 4px,var(--tumaet-ui-muted-color) 4px 5px,transparent 5px)}}\n"]
		}]
	}],
	ctorParameters: () => [],
	propDecorators: {
		layout: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "layout",
				required: false
			}]
		}],
		panelSizes: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "panelSizes",
				required: false
			}]
		}],
		minSizes: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "minSizes",
				required: false
			}]
		}],
		stateKey: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "stateKey",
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
		gutterSize: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "gutterSize",
				required: false
			}]
		}],
		collapsedSecondSize: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "collapsedSecondSize",
				required: false
			}]
		}],
		sizesChange: [{
			type: i0.Output,
			args: ["sizesChange"]
		}],
		resizeEnd: [{
			type: i0.Output,
			args: ["resizeEnd"]
		}],
		panels: [{
			type: i0.ContentChildren,
			args: ["panel", {
				read: TemplateRef,
				isSignal: true
			}]
		}]
	}
});
export { TumAetUiSplitterComponent as t };

//# sourceMappingURL=splitter-D3lklakg.mjs.map