import { t as TumAetUiOverlayService } from "./tumaet-ui-overlay.service-Ip0kpAGg.mjs";
import { t as setInputs } from "./set-inputs-Dt6XDlbE.mjs";
import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, Directive, ElementRef, TemplateRef, booleanAttribute, computed, effect, inject, input, numberAttribute } from "@angular/core";
import { NgTemplateOutlet } from "@angular/common";
import { ComponentPortal } from "@angular/cdk/portal";
import { Subscription, fromEvent } from "rxjs";
const ARROW_BASE = "tumaet:absolute tumaet:h-2 tumaet:w-2 tumaet:rotate-45 tumaet:bg-tooltip-background";
const ARROW_SIDE = {
	top: "tumaet:top-full tumaet:-translate-x-1/2 tumaet:-translate-y-1/2",
	bottom: "tumaet:bottom-full tumaet:-translate-x-1/2 tumaet:translate-y-1/2",
	left: "tumaet:left-full tumaet:-translate-y-1/2 tumaet:-translate-x-1/2",
	right: "tumaet:right-full tumaet:-translate-y-1/2 tumaet:translate-x-1/2"
};
const ARROW_CENTRE = {
	top: "tumaet:left-1/2",
	bottom: "tumaet:left-1/2",
	left: "tumaet:top-1/2",
	right: "tumaet:top-1/2"
};
const BUBBLE_BASE = "tumaet-ui-tooltip-bubble tumaet:relative tumaet:inline-block tumaet:rounded-md tumaet:bg-tooltip-background tumaet:px-3 tumaet:py-2 tumaet:text-sm tumaet:text-tooltip tumaet:shadow-md";
const BUBBLE_WIDTH = {
	text: "tumaet:max-w-50",
	list: "tumaet:max-w-100"
};
var TumAetUiTooltipContentComponent = class TumAetUiTooltipContentComponent {
	text = input("", ...ngDevMode ? [{ debugName: "text" }] : /* istanbul ignore next */ []);
	template = input(...ngDevMode ? [void 0, { debugName: "template" }] : /* istanbul ignore next */ []);
	items = input([], ...ngDevMode ? [{ debugName: "items" }] : /* istanbul ignore next */ []);
	id = input("", ...ngDevMode ? [{ debugName: "id" }] : /* istanbul ignore next */ []);
	placement = input("top", ...ngDevMode ? [{ debugName: "placement" }] : /* istanbul ignore next */ []);
	arrowOffsetPx = input(void 0, ...ngDevMode ? [{ debugName: "arrowOffsetPx" }] : /* istanbul ignore next */ []);
	isHorizontal = computed(() => this.placement() === "top" || this.placement() === "bottom", ...ngDevMode ? [{ debugName: "isHorizontal" }] : /* istanbul ignore next */ []);
	arrowClasses = computed(() => {
		const anchor = this.arrowOffsetPx() === void 0 ? ` ${ARROW_CENTRE[this.placement()]}` : "";
		return `${ARROW_BASE} ${ARROW_SIDE[this.placement()]}${anchor}`;
	}, ...ngDevMode ? [{ debugName: "arrowClasses" }] : /* istanbul ignore next */ []);
	arrowStyle = computed(() => {
		const offset = this.arrowOffsetPx();
		if (offset === void 0) return null;
		return { [this.isHorizontal() ? "left" : "top"]: `${offset}px` };
	}, ...ngDevMode ? [{ debugName: "arrowStyle" }] : /* istanbul ignore next */ []);
	hostClasses = computed(() => `${BUBBLE_BASE} ${this.items().length || this.template() ? BUBBLE_WIDTH.list : BUBBLE_WIDTH.text}`, ...ngDevMode ? [{ debugName: "hostClasses" }] : /* istanbul ignore next */ []);
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiTooltipContentComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.0.0",
		version: "22.3.2",
		type: TumAetUiTooltipContentComponent,
		isStandalone: true,
		selector: "tumaet-ui-tooltip-content",
		inputs: {
			text: {
				classPropertyName: "text",
				publicName: "text",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			template: {
				classPropertyName: "template",
				publicName: "template",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			items: {
				classPropertyName: "items",
				publicName: "items",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			id: {
				classPropertyName: "id",
				publicName: "id",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			placement: {
				classPropertyName: "placement",
				publicName: "placement",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			arrowOffsetPx: {
				classPropertyName: "arrowOffsetPx",
				publicName: "arrowOffsetPx",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		host: {
			attributes: { "role": "tooltip" },
			properties: {
				"attr.id": "id()",
				"class": "hostClasses()"
			},
			classAttribute: "tumaet-ui-tooltip-bubble"
		},
		ngImport: i0,
		template: `
        @if (template(); as content) {
            <ng-container [ngTemplateOutlet]="content" />
        } @else if (items().length) {
            <ul class="tumaet:list-disc tumaet:ps-4 tumaet:text-start">
                @for (item of items(); track $index) {
                    <li class="tumaet:mt-1 tumaet:first:mt-0">{{ item }}</li>
                }
            </ul>
        } @else {
            {{ text() }}
        }
        <span aria-hidden="true" [class]="arrowClasses()" [style]="arrowStyle()"></span>
    `,
		isInline: true,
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
	type: TumAetUiTooltipContentComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-tooltip-content",
			template: `
        @if (template(); as content) {
            <ng-container [ngTemplateOutlet]="content" />
        } @else if (items().length) {
            <ul class="tumaet:list-disc tumaet:ps-4 tumaet:text-start">
                @for (item of items(); track $index) {
                    <li class="tumaet:mt-1 tumaet:first:mt-0">{{ item }}</li>
                }
            </ul>
        } @else {
            {{ text() }}
        }
        <span aria-hidden="true" [class]="arrowClasses()" [style]="arrowStyle()"></span>
    `,
			imports: [NgTemplateOutlet],
			host: {
				role: "tooltip",
				"[attr.id]": "id()",
				class: "tumaet-ui-tooltip-bubble",
				"[class]": "hostClasses()"
			},
			changeDetection: ChangeDetectionStrategy.OnPush
		}]
	}],
	propDecorators: {
		text: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "text",
				required: false
			}]
		}],
		template: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "template",
				required: false
			}]
		}],
		items: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "items",
				required: false
			}]
		}],
		id: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "id",
				required: false
			}]
		}],
		placement: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "placement",
				required: false
			}]
		}],
		arrowOffsetPx: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "arrowOffsetPx",
				required: false
			}]
		}]
	}
});
let nextTooltipId = 0;
const lastModality = /* @__PURE__ */ new WeakMap();
function trackInputModality(document) {
	if (lastModality.has(document)) return;
	lastModality.set(document, "keyboard");
	document.addEventListener("keydown", (event) => {
		if (!event.metaKey && !event.ctrlKey && !event.altKey) lastModality.set(document, "keyboard");
	}, true);
	const onPointer = () => lastModality.set(document, "pointer");
	document.addEventListener("pointerdown", onPointer, true);
	document.addEventListener("mousedown", onPointer, true);
}
const ARROW_EDGE_INSET_PX = 12;
var TumAetUiTooltipDirective = class TumAetUiTooltipDirective {
	overlayService = inject(TumAetUiOverlayService);
	elementRef = inject(ElementRef);
	content = input.required({
		...ngDevMode ? { debugName: "content" } : /* istanbul ignore next */ {},
		alias: "tumAetUiTooltip"
	});
	placement = input("top", {
		...ngDevMode ? { debugName: "placement" } : /* istanbul ignore next */ {},
		alias: "tumAetUiTooltipPlacement"
	});
	describesHost = input(true, {
		...ngDevMode ? { debugName: "describesHost" } : /* istanbul ignore next */ {},
		alias: "tumAetUiTooltipDescribesHost",
		transform: booleanAttribute
	});
	showDelayMs = input(150, {
		...ngDevMode ? { debugName: "showDelayMs" } : /* istanbul ignore next */ {},
		transform: numberAttribute
	});
	hideDelayMs = input(100, {
		...ngDevMode ? { debugName: "hideDelayMs" } : /* istanbul ignore next */ {},
		transform: numberAttribute
	});
	text = computed(() => typeof this.content() === "string" ? this.content() : "", ...ngDevMode ? [{ debugName: "text" }] : /* istanbul ignore next */ []);
	template = computed(() => {
		const content = this.content();
		return content instanceof TemplateRef ? content : void 0;
	}, ...ngDevMode ? [{ debugName: "template" }] : /* istanbul ignore next */ []);
	items = computed(() => Array.isArray(this.content()) ? this.content() : [], ...ngDevMode ? [{ debugName: "items" }] : /* istanbul ignore next */ []);
	isEmpty = computed(() => !this.text() && this.items().length === 0 && !this.template(), ...ngDevMode ? [{ debugName: "isEmpty" }] : /* istanbul ignore next */ []);
	overlayRef;
	contentRef;
	positionSub;
	showTimer;
	hideTimer;
	tooltipId = `tumaet-ui-tooltip-${nextTooltipId++}`;
	interactionSub;
	appliedPlacement = "top";
	triggerHovered = false;
	tooltipHovered = false;
	focused = false;
	pointerFocus = false;
	constructor() {
		trackInputModality(this.elementRef.nativeElement.ownerDocument);
		effect(() => {
			const [text, items, template, isEmpty] = [
				this.text(),
				this.items(),
				this.template(),
				this.isEmpty()
			];
			if (isEmpty) this.hideNow();
			else if (this.contentRef) setInputs(this.contentRef, {
				text,
				items,
				template
			});
		});
	}
	onHoverStart() {
		this.triggerHovered = true;
		this.scheduleShow();
	}
	onHoverEnd() {
		this.triggerHovered = false;
		this.pointerFocus = false;
		this.scheduleHideIfInactive();
	}
	onPointerDown() {
		this.pointerFocus = true;
	}
	onFocusStart() {
		if (this.pointerFocus || lastModality.get(this.elementRef.nativeElement.ownerDocument) === "pointer") return;
		this.focused = true;
		this.scheduleShow();
	}
	onFocusEnd() {
		this.focused = false;
		this.pointerFocus = false;
		this.scheduleHideIfInactive();
	}
	scheduleHideIfInactive() {
		if (this.triggerHovered || this.tooltipHovered || this.focused) return;
		this.scheduleHide();
	}
	scheduleShow() {
		clearTimeout(this.hideTimer);
		clearTimeout(this.showTimer);
		if (this.overlayRef?.hasAttached() || this.isEmpty()) return;
		this.showTimer = setTimeout(() => this.show(), this.showDelayMs());
	}
	scheduleHide() {
		clearTimeout(this.showTimer);
		clearTimeout(this.hideTimer);
		this.hideTimer = setTimeout(() => this.hideNow(), this.hideDelayMs());
	}
	hideNow() {
		clearTimeout(this.showTimer);
		clearTimeout(this.hideTimer);
		this.removeDescribedBy();
		this.positionSub?.unsubscribe();
		this.positionSub = void 0;
		this.interactionSub?.unsubscribe();
		this.interactionSub = void 0;
		this.tooltipHovered = false;
		this.overlayRef?.dispose();
		this.overlayRef = void 0;
		this.contentRef = void 0;
	}
	show() {
		if (this.overlayRef?.hasAttached()) return;
		this.overlayRef = this.overlayService.createConnectedOverlay(this.elementRef, this.placement());
		const strategy = this.overlayRef.getConfig().positionStrategy;
		this.appliedPlacement = this.placement();
		this.positionSub = strategy.positionChanges.subscribe((change) => {
			this.appliedPlacement = this.overlayService.placementFromPosition(change.connectionPair);
			if (this.contentRef) setInputs(this.contentRef, { placement: this.appliedPlacement });
			this.updateArrowOffset();
		});
		this.contentRef = this.overlayRef.attach(new ComponentPortal(TumAetUiTooltipContentComponent));
		setInputs(this.contentRef, {
			text: this.text(),
			items: this.items(),
			template: this.template(),
			id: this.tooltipId,
			placement: this.appliedPlacement
		});
		this.updateArrowOffset();
		const contentElement = this.contentRef.location.nativeElement;
		this.overlayRef.overlayElement.style.pointerEvents = "none";
		contentElement.style.pointerEvents = "none";
		this.interactionSub = new Subscription();
		this.interactionSub.add(fromEvent(this.elementRef.nativeElement.ownerDocument, "pointermove").subscribe((event) => {
			const rect = contentElement.getBoundingClientRect();
			const hovered = event.clientX >= rect.left && event.clientX <= rect.right && event.clientY >= rect.top && event.clientY <= rect.bottom;
			if (hovered === this.tooltipHovered) return;
			this.tooltipHovered = hovered;
			if (hovered) clearTimeout(this.hideTimer);
			else this.scheduleHideIfInactive();
		}));
		this.interactionSub.add(fromEvent(this.elementRef.nativeElement.ownerDocument, "pointerleave").subscribe(() => {
			this.triggerHovered = false;
			this.tooltipHovered = false;
			this.scheduleHideIfInactive();
		}));
		const view = this.elementRef.nativeElement.ownerDocument.defaultView;
		if (view) this.interactionSub.add(fromEvent(view, "blur").subscribe(() => this.hideNow()));
		this.interactionSub.add(fromEvent(this.elementRef.nativeElement.ownerDocument, "pointerdown").subscribe(() => this.hideNow()));
		this.interactionSub.add(this.overlayRef.keydownEvents().subscribe((event) => {
			if (event.key === "Escape") this.hideNow();
		}));
		this.addDescribedBy();
	}
	updateArrowOffset() {
		const bubble = this.contentRef?.location.nativeElement;
		if (!bubble) return;
		const hostRect = this.elementRef.nativeElement.getBoundingClientRect();
		const bubbleRect = bubble.getBoundingClientRect();
		const horizontal = this.appliedPlacement === "top" || this.appliedPlacement === "bottom";
		const hostCentre = horizontal ? hostRect.left + hostRect.width / 2 : hostRect.top + hostRect.height / 2;
		const bubbleStart = horizontal ? bubbleRect.left : bubbleRect.top;
		const bubbleLength = horizontal ? bubbleRect.width : bubbleRect.height;
		if (bubbleLength === 0) return;
		const offset = Math.min(Math.max(hostCentre - bubbleStart, ARROW_EDGE_INSET_PX), bubbleLength - ARROW_EDGE_INSET_PX);
		if (this.contentRef) setInputs(this.contentRef, { arrowOffsetPx: offset });
	}
	addDescribedBy() {
		if (!this.describesHost()) return;
		const host = this.elementRef.nativeElement;
		const tokens = (host.getAttribute("aria-describedby") ?? "").split(" ").filter(Boolean);
		if (!tokens.includes(this.tooltipId)) tokens.push(this.tooltipId);
		host.setAttribute("aria-describedby", tokens.join(" "));
	}
	removeDescribedBy() {
		const host = this.elementRef.nativeElement;
		const tokens = (host.getAttribute("aria-describedby") ?? "").split(" ").filter((token) => token && token !== this.tooltipId);
		if (tokens.length > 0) host.setAttribute("aria-describedby", tokens.join(" "));
		else host.removeAttribute("aria-describedby");
	}
	ngOnDestroy() {
		this.hideNow();
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiTooltipDirective,
		deps: [],
		target: i0.ɵɵFactoryTarget.Directive
	});
	static ɵdir = i0.ɵɵngDeclareDirective({
		minVersion: "17.1.0",
		version: "22.3.2",
		type: TumAetUiTooltipDirective,
		isStandalone: true,
		selector: "[tumAetUiTooltip]",
		inputs: {
			content: {
				classPropertyName: "content",
				publicName: "tumAetUiTooltip",
				isSignal: true,
				isRequired: true,
				transformFunction: null
			},
			placement: {
				classPropertyName: "placement",
				publicName: "tumAetUiTooltipPlacement",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			describesHost: {
				classPropertyName: "describesHost",
				publicName: "tumAetUiTooltipDescribesHost",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			showDelayMs: {
				classPropertyName: "showDelayMs",
				publicName: "showDelayMs",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			hideDelayMs: {
				classPropertyName: "hideDelayMs",
				publicName: "hideDelayMs",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			}
		},
		host: { listeners: {
			"mouseenter": "onHoverStart()",
			"mouseleave": "onHoverEnd()",
			"mousedown": "onPointerDown()",
			"focusin": "onFocusStart()",
			"focusout": "onFocusEnd()",
			"keydown.escape": "hideNow()"
		} },
		ngImport: i0
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiTooltipDirective,
	decorators: [{
		type: Directive,
		args: [{
			selector: "[tumAetUiTooltip]",
			host: {
				"(mouseenter)": "onHoverStart()",
				"(mouseleave)": "onHoverEnd()",
				"(mousedown)": "onPointerDown()",
				"(focusin)": "onFocusStart()",
				"(focusout)": "onFocusEnd()",
				"(keydown.escape)": "hideNow()"
			}
		}]
	}],
	ctorParameters: () => [],
	propDecorators: {
		content: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "tumAetUiTooltip",
				required: true
			}]
		}],
		placement: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "tumAetUiTooltipPlacement",
				required: false
			}]
		}],
		describesHost: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "tumAetUiTooltipDescribesHost",
				required: false
			}]
		}],
		showDelayMs: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "showDelayMs",
				required: false
			}]
		}],
		hideDelayMs: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "hideDelayMs",
				required: false
			}]
		}]
	}
});
export { TumAetUiTooltipDirective as t };

//# sourceMappingURL=tumaet-ui-tooltip.directive-Cce5u3JR.mjs.map