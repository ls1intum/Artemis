import * as i0 from "@angular/core";
import { ElementRef, Service, inject } from "@angular/core";
import { Overlay } from "@angular/cdk/overlay";
import { Directionality } from "@angular/cdk/bidi";
const OFFSET = 8;
const VIEWPORT_MARGIN = OFFSET;
const VERTICAL_POSITIONS = {
	top: [{
		originX: "center",
		originY: "top",
		overlayX: "center",
		overlayY: "bottom",
		offsetY: -8
	}, {
		originX: "center",
		originY: "bottom",
		overlayX: "center",
		overlayY: "top",
		offsetY: OFFSET
	}],
	bottom: [{
		originX: "center",
		originY: "bottom",
		overlayX: "center",
		overlayY: "top",
		offsetY: OFFSET
	}, {
		originX: "center",
		originY: "top",
		overlayX: "center",
		overlayY: "bottom",
		offsetY: -8
	}]
};
var TumAetUiOverlayService = class TumAetUiOverlayService {
	overlay = inject(Overlay);
	directionality = inject(Directionality);
	positionStrategy(origin, placement, alignment = "center") {
		const positions = placement === "top" || placement === "bottom" ? VERTICAL_POSITIONS[placement].map((position) => ({
			...position,
			originX: alignment,
			overlayX: alignment
		})) : this.horizontalPositions(placement);
		return this.overlay.position().flexibleConnectedTo(origin).withPositions(positions).withFlexibleDimensions(false).withPush(true).withViewportMargin(VIEWPORT_MARGIN);
	}
	placementFromPosition(pos) {
		if (pos.overlayY === "center") {
			const leftEdge = this.directionality.value === "rtl" ? "start" : "end";
			return pos.overlayX === leftEdge ? "left" : "right";
		}
		return pos.overlayY === "bottom" ? "top" : "bottom";
	}
	createConnectedOverlay(origin, placement, options = {}) {
		const originElement = origin instanceof ElementRef ? origin.nativeElement : origin;
		const originSize = () => ({
			width: options.matchOriginWidth ? originElement.getBoundingClientRect().width : void 0,
			minWidth: options.minWidthFromOrigin ? Math.max(originElement.getBoundingClientRect().width, options.minWidth ?? 0) : void 0
		});
		const overlayRef = this.overlay.create({
			panelClass: "tumaet-ui-overlay",
			positionStrategy: this.positionStrategy(origin, placement, options.alignment),
			scrollStrategy: this.overlay.scrollStrategies.reposition(),
			hasBackdrop: options.hasBackdrop ?? false,
			backdropClass: "cdk-overlay-transparent-backdrop",
			direction: this.directionality,
			...originSize(),
			maxWidth: options.minWidthFromOrigin ? `calc(100vw - 16px)` : void 0
		});
		if ((options.matchOriginWidth || options.minWidthFromOrigin) && typeof ResizeObserver !== "undefined") {
			const resizeObserver = new ResizeObserver(() => overlayRef.updateSize(originSize()));
			const disconnect = () => resizeObserver.disconnect();
			overlayRef.attachments().subscribe(() => {
				overlayRef.updateSize(originSize());
				resizeObserver.observe(originElement);
			});
			overlayRef.detachments().subscribe({
				next: disconnect,
				complete: disconnect
			});
		}
		return overlayRef;
	}
	horizontalPositions(placement) {
		const leftEdge = this.directionality.value === "rtl" ? "end" : "start";
		const rightEdge = this.directionality.value === "rtl" ? "start" : "end";
		const left = {
			originX: leftEdge,
			originY: "center",
			overlayX: rightEdge,
			overlayY: "center",
			offsetX: -8
		};
		const right = {
			originX: rightEdge,
			originY: "center",
			overlayX: leftEdge,
			overlayY: "center",
			offsetX: OFFSET
		};
		return placement === "left" ? [left, right] : [right, left];
	}
	static ɵfac = i0.ɵɵngDeclareFactory({
		minVersion: "12.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiOverlayService,
		deps: [],
		target: i0.ɵɵFactoryTarget.Service
	});
	static ɵprov = i0.ɵɵngDeclareService({
		minVersion: "22.0.0",
		version: "22.3.2",
		ngImport: i0,
		type: TumAetUiOverlayService
	});
};
i0.ɵɵngDeclareClassMetadata({
	minVersion: "12.0.0",
	version: "22.3.2",
	ngImport: i0,
	type: TumAetUiOverlayService,
	decorators: [{ type: Service }]
});
export { TumAetUiOverlayService as t };

//# sourceMappingURL=tumaet-ui-overlay.service-Ip0kpAGg.mjs.map