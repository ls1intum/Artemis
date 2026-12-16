import { t as TumAetUiOverlayService } from "./tumaet-ui-overlay.service-Ip0kpAGg.mjs";
import * as i0 from "@angular/core";
import { ChangeDetectionStrategy, Component, Directive, ElementRef, TemplateRef, ViewContainerRef, inject, input, output, signal, viewChild } from "@angular/core";
import { DOCUMENT } from "@angular/common";
import { TemplatePortal } from "@angular/cdk/portal";
import * as i1 from "@angular/cdk/a11y";
import { A11yModule, InteractivityChecker } from "@angular/cdk/a11y";
const TAP_CLICK_WINDOW_MS = 1e3;
var TumAetUiPopoverTriggerDirective = class TumAetUiPopoverTriggerDirective {
	elementRef = inject(ElementRef);
	touchReleasedAt;
	engagedPopover;
	popover = input.required({
		...ngDevMode ? { debugName: "popover" } : /* istanbul ignore next */ {},
		alias: "tumAetUiPopoverTrigger"
	});
	onClick(event) {
		if (!this.opensOnHover()) {
			this.popover().toggle(this.elementRef);
			return;
		}
		const releasedAt = this.touchReleasedAt;
		this.touchReleasedAt = void 0;
		if (releasedAt !== void 0 && event.timeStamp - releasedAt < TAP_CLICK_WINDOW_MS) this.popover().openFromTrigger(this.elementRef, true);
	}
	onPointer(over, event) {
		if (!this.opensOnHover()) return;
		if (event.pointerType === "touch") return;
		this.popover().setPointerOverTrigger(over);
		if (over) this.onEnter();
		else this.onLeave();
	}
	onPointerUp(event) {
		this.touchReleasedAt = this.opensOnHover() && event.pointerType === "touch" ? event.timeStamp : void 0;
	}
	onEnter() {
		if (this.opensOnHover()) this.popover().openFromTrigger(this.elementRef);
	}
	onLeave() {
		if (this.opensOnHover()) this.popover().scheduleHoverClose();
	}
	onTab(event) {
		if (this.opensOnHover() && this.popover().isOpen() && this.popover().focusFirstControl()) event.preventDefault();
	}
	ngOnDestroy() {
		this.engagedPopover?.triggerRemoved();
	}
	opensOnHover() {
		const hover = this.popover().openOn() === "hover";
		if (hover) this.engagedPopover = this.popover();
		return hover;
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiPopoverTriggerDirective,
		deps: [],
		target: i0.ɵɵFactoryTarget.Directive
	});
	static ɵdir = i0.ɵɵngDeclareDirective({
		minVersion: "17.1.0",
		version: "22.3.2",
		type: TumAetUiPopoverTriggerDirective,
		isStandalone: true,
		selector: "[tumAetUiPopoverTrigger]",
		inputs: { popover: {
			classPropertyName: "popover",
			publicName: "tumAetUiPopoverTrigger",
			isSignal: true,
			isRequired: true,
			transformFunction: null
		} },
		host: {
			listeners: {
				"click": "onClick($event)",
				"pointerenter": "onPointer(true, $event)",
				"focus": "onEnter()",
				"pointerleave": "onPointer(false, $event)",
				"pointerup": "onPointerUp($event)",
				"blur": "onLeave()",
				"keydown.tab": "onTab($event)"
			},
			properties: {
				"attr.aria-haspopup": "'dialog'",
				"attr.aria-expanded": "popover().isOpen() ? 'true' : 'false'"
			}
		},
		ngImport: i0
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiPopoverTriggerDirective,
	decorators: [{
		type: Directive,
		args: [{
			selector: "[tumAetUiPopoverTrigger]",
			host: {
				"(click)": "onClick($event)",
				"(pointerenter)": "onPointer(true, $event)",
				"(focus)": "onEnter()",
				"(pointerleave)": "onPointer(false, $event)",
				"(pointerup)": "onPointerUp($event)",
				"(blur)": "onLeave()",
				"(keydown.tab)": "onTab($event)",
				"[attr.aria-haspopup]": "'dialog'",
				"[attr.aria-expanded]": "popover().isOpen() ? 'true' : 'false'"
			}
		}]
	}],
	propDecorators: { popover: [{
		type: i0.Input,
		args: [{
			isSignal: true,
			alias: "tumAetUiPopoverTrigger",
			required: true
		}]
	}] }
});
const CLOSE_DURATION_MS = 100;
const HOVER_CLOSE_DELAY_MS = 200;
var TumAetUiPopoverComponent = class TumAetUiPopoverComponent {
	overlayService = inject(TumAetUiOverlayService);
	viewContainerRef = inject(ViewContainerRef);
	document = inject(DOCUMENT);
	interactivityChecker = inject(InteractivityChecker);
	placement = input("bottom", ...ngDevMode ? [{ debugName: "placement" }] : /* istanbul ignore next */ []);
	alignment = input("center", ...ngDevMode ? [{ debugName: "alignment" }] : /* istanbul ignore next */ []);
	padding = input("default", ...ngDevMode ? [{ debugName: "padding" }] : /* istanbul ignore next */ []);
	openOn = input("click", ...ngDevMode ? [{ debugName: "openOn" }] : /* istanbul ignore next */ []);
	ariaLabel = input.required(...ngDevMode ? [{ debugName: "ariaLabel" }] : /* istanbul ignore next */ []);
	openChange = output();
	closed = output();
	panel = viewChild.required("panel", {
		...ngDevMode ? { debugName: "panel" } : /* istanbul ignore next */ {},
		read: TemplateRef
	});
	overlayRef;
	positionSub;
	openState = signal(false, ...ngDevMode ? [{ debugName: "openState" }] : /* istanbul ignore next */ []);
	destroyed = false;
	originElement;
	hoverCloseTimer;
	pointerOverPanel = false;
	pointerOverTrigger = false;
	keptUntilDismissed = false;
	returningFocus = false;
	isModal = signal(true, ...ngDevMode ? [{ debugName: "isModal" }] : /* istanbul ignore next */ []);
	appliedPlacement = signal("bottom", ...ngDevMode ? [{ debugName: "appliedPlacement" }] : /* istanbul ignore next */ []);
	isOpen = this.openState.asReadonly();
	open(origin) {
		if (this.isOpen()) return;
		const modal = this.openOn() === "click";
		this.isModal.set(modal);
		this.originElement = origin instanceof ElementRef ? origin.nativeElement : origin;
		this.pointerOverPanel = false;
		this.overlayRef = this.overlayService.createConnectedOverlay(origin, this.placement(), {
			hasBackdrop: modal,
			alignment: this.alignment()
		});
		this.appliedPlacement.set(this.placement());
		const strategy = this.overlayRef.getConfig().positionStrategy;
		this.positionSub = strategy.positionChanges.subscribe((change) => this.appliedPlacement.set(this.overlayService.placementFromPosition(change.connectionPair)));
		this.overlayRef.attach(new TemplatePortal(this.panel(), this.viewContainerRef));
		this.overlayRef.backdropClick().subscribe(() => this.close());
		this.overlayRef.keydownEvents().subscribe((event) => {
			if (event.key === "Escape") {
				if (!modal && this.panelElement()?.contains(this.document.activeElement)) this.focusOrigin();
				this.close();
			}
		});
		if (!modal) this.overlayRef.outsidePointerEvents().subscribe((event) => {
			if (event.type === "click" && !(event.target instanceof Node && this.originElement?.contains(event.target))) this.close();
		});
		this.openState.set(true);
		this.openChange.emit(true);
	}
	close() {
		if (!this.isOpen()) return;
		this.cancelHoverClose();
		this.pointerOverTrigger = false;
		this.keptUntilDismissed = false;
		this.positionSub?.unsubscribe();
		this.positionSub = void 0;
		const closing = this.overlayRef;
		this.overlayRef = void 0;
		if (!this.isModal()) closing?.overlayElement?.setAttribute("inert", "");
		this.openState.set(false);
		this.openChange.emit(false);
		this.fadeOutAndDispose(closing);
	}
	fadeOutAndDispose(closing) {
		if (!closing) return;
		const panel = closing.overlayElement?.querySelector(".tumaet-ui-popover-panel");
		const view = this.document.defaultView;
		const reducedMotion = typeof view?.matchMedia === "function" && view.matchMedia("(prefers-reduced-motion: reduce)").matches;
		if (!panel || reducedMotion || typeof panel.animate !== "function") {
			this.disposeAndNotify(closing);
			return;
		}
		panel.animate([{ opacity: 1 }, { opacity: 0 }], {
			duration: CLOSE_DURATION_MS,
			easing: "ease-in",
			fill: "forwards"
		}).finished.then(() => this.disposeAndNotify(closing), () => this.disposeAndNotify(closing));
	}
	disposeAndNotify(closing) {
		closing.dispose();
		if (!this.destroyed) this.closed.emit();
	}
	toggle(origin) {
		if (this.isOpen()) this.close();
		else this.open(origin);
	}
	openFromTrigger(origin, keepUntilDismissed = false) {
		if (this.returningFocus) return;
		this.cancelHoverClose();
		this.keptUntilDismissed ||= keepUntilDismissed;
		this.open(origin);
	}
	setPointerOverTrigger(over) {
		this.pointerOverTrigger = over;
	}
	triggerRemoved() {
		this.pointerOverTrigger = false;
		this.keptUntilDismissed = false;
		this.scheduleHoverClose();
	}
	scheduleHoverClose() {
		this.cancelHoverClose();
		if (this.isOpen() && !this.destroyed && !this.keptUntilDismissed) this.hoverCloseTimer = setTimeout(() => {
			if (!this.pointerOverTrigger && !this.pointerOverPanel && !this.triggerHoldsKeyboardFocus() && !this.panelHoldsFocus()) this.close();
		}, HOVER_CLOSE_DELAY_MS);
	}
	focusFirstControl() {
		const first = this.tabbableElements()[0];
		first?.focus();
		return !!first;
	}
	onPanelPointerEnter() {
		this.pointerOverPanel = true;
		this.cancelHoverClose();
	}
	onPanelPointerLeave() {
		this.pointerOverPanel = false;
		if (!this.isModal()) this.scheduleHoverClose();
	}
	onPanelFocusIn() {
		this.cancelHoverClose();
	}
	onPanelFocusOut() {
		if (!this.isModal()) this.scheduleHoverClose();
	}
	onPanelKeydown(event) {
		if (this.isModal() || event.key !== "Tab" || event.altKey || event.ctrlKey || event.metaKey) return;
		const tabbable = this.tabbableElements();
		const edge = event.shiftKey ? tabbable[0] : tabbable[tabbable.length - 1];
		if (this.document.activeElement === edge) {
			this.focusOrigin();
			if (event.shiftKey) event.preventDefault();
			this.close();
			return;
		}
		const position = tabbable.indexOf(this.document.activeElement);
		if (position >= 0 && tabbable.some((element) => element.tabIndex > 0)) {
			tabbable[position + (event.shiftKey ? -1 : 1)].focus();
			event.preventDefault();
		}
	}
	panelElement() {
		return this.overlayRef?.overlayElement.querySelector(".tumaet-ui-popover-panel") ?? null;
	}
	tabbableElements() {
		return sequentialFocusOrder(Array.from(this.panelElement()?.querySelectorAll("*") ?? []).filter((element) => this.interactivityChecker.isFocusable(element, { ignoreVisibility: true }) && !element.matches(":disabled") && this.interactivityChecker.isTabbable(element) && (typeof element.checkVisibility !== "function" || element.checkVisibility({ visibilityProperty: true }))));
	}
	focusOrigin() {
		this.returningFocus = true;
		this.originElement?.focus();
		this.returningFocus = false;
	}
	triggerHoldsKeyboardFocus() {
		const active = this.document.activeElement;
		if (!active || !this.originElement?.contains(active)) return false;
		try {
			return active.matches(":focus-visible");
		} catch {
			return true;
		}
	}
	panelHoldsFocus() {
		return !!this.panelElement()?.contains(this.document.activeElement);
	}
	cancelHoverClose() {
		clearTimeout(this.hoverCloseTimer);
		this.hoverCloseTimer = void 0;
	}
	ngOnDestroy() {
		this.destroyed = true;
		this.cancelHoverClose();
		this.positionSub?.unsubscribe();
		this.overlayRef?.dispose();
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiPopoverComponent,
		deps: [],
		target: i0.ɵɵFactoryTarget.Component
	});
	static ɵcmp = i0.ɵɵngDeclareComponent({
		minVersion: "17.2.0",
		version: "22.3.2",
		type: TumAetUiPopoverComponent,
		isStandalone: true,
		selector: "tumaet-ui-popover",
		inputs: {
			placement: {
				classPropertyName: "placement",
				publicName: "placement",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			alignment: {
				classPropertyName: "alignment",
				publicName: "alignment",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			padding: {
				classPropertyName: "padding",
				publicName: "padding",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			openOn: {
				classPropertyName: "openOn",
				publicName: "openOn",
				isSignal: true,
				isRequired: false,
				transformFunction: null
			},
			ariaLabel: {
				classPropertyName: "ariaLabel",
				publicName: "ariaLabel",
				isSignal: true,
				isRequired: true,
				transformFunction: null
			}
		},
		outputs: {
			openChange: "openChange",
			closed: "closed"
		},
		viewQueries: [{
			propertyName: "panel",
			first: true,
			predicate: ["panel"],
			descendants: true,
			read: TemplateRef,
			isSignal: true
		}],
		ngImport: i0,
		template: "<ng-template #panel>\n    <div\n        class=\"tumaet-ui-popover-panel tumaet:rounded-md tumaet:border tumaet:border-border tumaet:bg-overlay-background tumaet:text-text tumaet:shadow-lg\"\n        [class.tumaet:p-3]=\"padding() === 'default'\"\n        role=\"dialog\"\n        [attr.aria-modal]=\"isModal() ? 'true' : null\"\n        [attr.aria-label]=\"ariaLabel()\"\n        [attr.data-placement]=\"appliedPlacement()\"\n        [attr.tabindex]=\"isModal() ? 0 : null\"\n        [cdkTrapFocus]=\"isModal()\"\n        [cdkTrapFocusAutoCapture]=\"isModal()\"\n        (pointerenter)=\"onPanelPointerEnter()\"\n        (pointerleave)=\"onPanelPointerLeave()\"\n        (focusin)=\"onPanelFocusIn()\"\n        (focusout)=\"onPanelFocusOut()\"\n        (keydown)=\"onPanelKeydown($event)\"\n    >\n        <ng-content />\n    </div>\n</ng-template>\n",
		styles: ["@layer tumaet-ui{.tumaet-ui-popover-panel{animation:tumaet-ui-popover-in .16s ease-out;transform-origin:top center}.tumaet-ui-popover-panel[data-placement=top]{transform-origin:bottom center}.tumaet-ui-popover-panel[data-placement=left]{transform-origin:center right}.tumaet-ui-popover-panel[data-placement=right]{transform-origin:center left}@keyframes tumaet-ui-popover-in{0%{opacity:0;transform:scale(.92)}to{opacity:1;transform:scale(1)}}@media(prefers-reduced-motion:reduce){.tumaet-ui-popover-panel{animation:none}}}\n"],
		dependencies: [{
			kind: "ngmodule",
			type: A11yModule
		}, {
			kind: "directive",
			type: i1.CdkTrapFocus,
			selector: "[cdkTrapFocus]",
			inputs: ["cdkTrapFocus", "cdkTrapFocusAutoCapture"],
			exportAs: ["cdkTrapFocus"]
		}],
		changeDetection: i0.ChangeDetectionStrategy.OnPush
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiPopoverComponent,
	decorators: [{
		type: Component,
		args: [{
			selector: "tumaet-ui-popover",
			imports: [A11yModule],
			changeDetection: ChangeDetectionStrategy.OnPush,
			template: "<ng-template #panel>\n    <div\n        class=\"tumaet-ui-popover-panel tumaet:rounded-md tumaet:border tumaet:border-border tumaet:bg-overlay-background tumaet:text-text tumaet:shadow-lg\"\n        [class.tumaet:p-3]=\"padding() === 'default'\"\n        role=\"dialog\"\n        [attr.aria-modal]=\"isModal() ? 'true' : null\"\n        [attr.aria-label]=\"ariaLabel()\"\n        [attr.data-placement]=\"appliedPlacement()\"\n        [attr.tabindex]=\"isModal() ? 0 : null\"\n        [cdkTrapFocus]=\"isModal()\"\n        [cdkTrapFocusAutoCapture]=\"isModal()\"\n        (pointerenter)=\"onPanelPointerEnter()\"\n        (pointerleave)=\"onPanelPointerLeave()\"\n        (focusin)=\"onPanelFocusIn()\"\n        (focusout)=\"onPanelFocusOut()\"\n        (keydown)=\"onPanelKeydown($event)\"\n    >\n        <ng-content />\n    </div>\n</ng-template>\n",
			styles: ["@layer tumaet-ui{.tumaet-ui-popover-panel{animation:tumaet-ui-popover-in .16s ease-out;transform-origin:top center}.tumaet-ui-popover-panel[data-placement=top]{transform-origin:bottom center}.tumaet-ui-popover-panel[data-placement=left]{transform-origin:center right}.tumaet-ui-popover-panel[data-placement=right]{transform-origin:center left}@keyframes tumaet-ui-popover-in{0%{opacity:0;transform:scale(.92)}to{opacity:1;transform:scale(1)}}@media(prefers-reduced-motion:reduce){.tumaet-ui-popover-panel{animation:none}}}\n"]
		}]
	}],
	propDecorators: {
		placement: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "placement",
				required: false
			}]
		}],
		alignment: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "alignment",
				required: false
			}]
		}],
		padding: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "padding",
				required: false
			}]
		}],
		openOn: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "openOn",
				required: false
			}]
		}],
		ariaLabel: [{
			type: i0.Input,
			args: [{
				isSignal: true,
				alias: "ariaLabel",
				required: true
			}]
		}],
		openChange: [{
			type: i0.Output,
			args: ["openChange"]
		}],
		closed: [{
			type: i0.Output,
			args: ["closed"]
		}],
		panel: [{
			type: i0.ViewChild,
			args: ["panel", {
				read: TemplateRef,
				isSignal: true
			}]
		}]
	}
});
function sequentialFocusOrder(elements) {
	return [...elements.filter((element) => element.tabIndex > 0).sort((a, b) => a.tabIndex - b.tabIndex), ...elements.filter((element) => element.tabIndex <= 0)];
}
export { TumAetUiPopoverTriggerDirective as n, TumAetUiPopoverComponent as t };

//# sourceMappingURL=popover-D5o6mZ4Y.mjs.map