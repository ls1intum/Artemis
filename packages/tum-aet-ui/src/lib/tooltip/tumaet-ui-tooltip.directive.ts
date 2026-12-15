import { ComponentRef, Directive, ElementRef, OnDestroy, TemplateRef, booleanAttribute, computed, effect, inject, input, numberAttribute } from '@angular/core';
import { ComponentPortal } from '@angular/cdk/portal';
import { FlexibleConnectedPositionStrategy, OverlayRef } from '@angular/cdk/overlay';
import { Subscription, fromEvent } from 'rxjs';
import { TumAetUiOverlayPlacement, TumAetUiOverlayService } from '../overlay/tumaet-ui-overlay.service';
import { TumAetUiTooltipContentComponent } from './tumaet-ui-tooltip-content.component';
import { setInputs } from '../internal/set-inputs';

let nextTooltipId = 0;

type InputModality = 'keyboard' | 'pointer';

/**
 * The last kind of input per document, the heuristic browsers use for `:focus-visible` (which jsdom does not evaluate).
 * Focus moved by code, such as a popover handing focus back to its trigger on close, follows it: after a click it is
 * pointer focus, after Tab or Escape keyboard focus.
 */
const lastModality = new WeakMap<Document, InputModality>();

function trackInputModality(document: Document): void {
    if (lastModality.has(document)) {
        return;
    }
    lastModality.set(document, 'keyboard');
    document.addEventListener(
        'keydown',
        (event) => {
            // Modifier shortcuts do not move focus, so they do not make it keyboard focus.
            if (!event.metaKey && !event.ctrlKey && !event.altKey) {
                lastModality.set(document, 'keyboard');
            }
        },
        true,
    );
    const onPointer = () => lastModality.set(document, 'pointer');
    document.addEventListener('pointerdown', onPointer, true);
    document.addEventListener('mousedown', onPointer, true);
}

/**
 * How close the arrow may get to a corner of the bubble. The arrow is 8px square and rotated, so it needs about six
 * pixels of clearance, and the bubble's own rounding needs a little more.
 */
const ARROW_EDGE_INSET_PX = 12;

/**
 * Short hint for the element it sits on, shown on hover and on keyboard focus and associated with the host through
 * `aria-describedby`. Focus from a click does not show it; Escape, a click anywhere and leaving the window hide it.
 *
 * Clicks pass through the bubble to whatever it covers, so its content cannot be interactive. Use `tumaet-ui-popover`
 * for content with links or controls.
 */
@Directive({
    selector: '[tumAetUiTooltip]',
    host: {
        '(mouseenter)': 'onHoverStart()',
        '(mouseleave)': 'onHoverEnd()',
        '(mousedown)': 'onPointerDown()',
        '(focusin)': 'onFocusStart()',
        '(focusout)': 'onFocusEnd()',
        '(keydown.escape)': 'hideNow()',
    },
})
export class TumAetUiTooltipDirective implements OnDestroy {
    private readonly overlayService = inject(TumAetUiOverlayService);
    private readonly elementRef = inject<ElementRef<HTMLElement>>(ElementRef);

    /**
     * A plain hint, several items to render as a bulleted list, or an `ng-template` for formatted content. Empty text, an
     * empty list or `undefined` shows no tooltip, so a binding can turn it off.
     */
    readonly content = input.required<string | readonly string[] | TemplateRef<unknown> | undefined>({ alias: 'tumAetUiTooltip' });
    /** Preferred side of the host. Without room there, the bubble moves to the opposite side, or stays and is pushed into view when neither side has room. */
    readonly placement = input<TumAetUiOverlayPlacement>('top', { alias: 'tumAetUiTooltipPlacement' });
    /**
     * Whether the tooltip adds itself to the host's `aria-describedby` while open. Turn this off on a host that is
     * already described by permanent markup carrying the same text, so the description is not announced twice.
     */
    readonly describesHost = input(true, { alias: 'tumAetUiTooltipDescribesHost', transform: booleanAttribute });
    readonly showDelayMs = input(150, { transform: numberAttribute });
    /** How long the tooltip stays after the pointer or focus has left the host. A pointer that reaches the bubble in time keeps it open. */
    readonly hideDelayMs = input(100, { transform: numberAttribute });

    private readonly text = computed(() => (typeof this.content() === 'string' ? (this.content() as string) : ''));
    private readonly template = computed(() => {
        const content = this.content();
        return content instanceof TemplateRef ? content : undefined;
    });
    private readonly items = computed(() => (Array.isArray(this.content()) ? (this.content() as readonly string[]) : []));
    // An empty array is truthy, so emptiness has to be asked of the normalised forms rather than of the input.
    private readonly isEmpty = computed(() => !this.text() && this.items().length === 0 && !this.template());

    private overlayRef?: OverlayRef;
    private contentRef?: ComponentRef<TumAetUiTooltipContentComponent>;
    private positionSub?: Subscription;
    private showTimer?: ReturnType<typeof setTimeout>;
    private hideTimer?: ReturnType<typeof setTimeout>;
    private readonly tooltipId = `tumaet-ui-tooltip-${nextTooltipId++}`;
    private interactionSub?: Subscription;

    private appliedPlacement: TumAetUiOverlayPlacement = 'top';
    private triggerHovered = false;
    private tooltipHovered = false;
    private focused = false;
    private pointerFocus = false;

    constructor() {
        trackInputModality(this.elementRef.nativeElement.ownerDocument);
        effect(() => {
            // Read content unconditionally so changes remain tracked while the tooltip is hidden.
            const [text, items, template, isEmpty] = [this.text(), this.items(), this.template(), this.isEmpty()];
            if (isEmpty) {
                this.hideNow();
            } else if (this.contentRef) {
                setInputs(this.contentRef, { text, items, template });
            }
        });
    }

    protected onHoverStart(): void {
        this.triggerHovered = true;
        this.scheduleShow();
    }

    protected onHoverEnd(): void {
        this.triggerHovered = false;
        this.pointerFocus = false;
        this.scheduleHideIfInactive();
    }

    /** Clicking a trigger focuses it, and focus outlives the pointer, so that focus must not hold the tooltip open. */
    protected onPointerDown(): void {
        this.pointerFocus = true;
    }

    protected onFocusStart(): void {
        if (this.pointerFocus || lastModality.get(this.elementRef.nativeElement.ownerDocument) === 'pointer') {
            // Pointer-driven focus, including focus handed back by code after a click: hover alone decides visibility,
            // so the tooltip still hides on mouseleave.
            return;
        }
        this.focused = true;
        this.scheduleShow();
    }

    protected onFocusEnd(): void {
        this.focused = false;
        this.pointerFocus = false;
        this.scheduleHideIfInactive();
    }
    private scheduleHideIfInactive(): void {
        if (this.triggerHovered || this.tooltipHovered || this.focused) {
            return;
        }
        this.scheduleHide();
    }

    private scheduleShow(): void {
        clearTimeout(this.hideTimer);
        clearTimeout(this.showTimer);
        if (this.overlayRef?.hasAttached() || this.isEmpty()) {
            return;
        }
        this.showTimer = setTimeout(() => this.show(), this.showDelayMs());
    }

    private scheduleHide(): void {
        clearTimeout(this.showTimer);
        clearTimeout(this.hideTimer);
        this.hideTimer = setTimeout(() => this.hideNow(), this.hideDelayMs());
    }

    protected hideNow(): void {
        clearTimeout(this.showTimer);
        clearTimeout(this.hideTimer);
        this.removeDescribedBy();
        this.positionSub?.unsubscribe();
        this.positionSub = undefined;
        this.interactionSub?.unsubscribe();
        this.interactionSub = undefined;
        this.tooltipHovered = false;
        this.overlayRef?.dispose();
        this.overlayRef = undefined;
        this.contentRef = undefined;
    }

    private show(): void {
        if (this.overlayRef?.hasAttached()) {
            return;
        }
        this.overlayRef = this.overlayService.createConnectedOverlay(this.elementRef, this.placement());
        const strategy = this.overlayRef.getConfig().positionStrategy as FlexibleConnectedPositionStrategy;
        this.appliedPlacement = this.placement();
        // CDK may emit the initial flipped position synchronously during attachment.
        this.positionSub = strategy.positionChanges.subscribe((change) => {
            this.appliedPlacement = this.overlayService.placementFromPosition(change.connectionPair);
            if (this.contentRef) {
                setInputs(this.contentRef, { placement: this.appliedPlacement });
            }
            this.updateArrowOffset();
        });
        this.contentRef = this.overlayRef.attach(new ComponentPortal(TumAetUiTooltipContentComponent));
        setInputs(this.contentRef, { text: this.text(), items: this.items(), template: this.template(), id: this.tooltipId, placement: this.appliedPlacement });
        this.updateArrowOffset();
        const contentElement = this.contentRef.location.nativeElement as HTMLElement;
        // Hints contain no interactive controls. Let clicks reach covered controls even when a wrapped toolbar
        // places the bubble above another button; track geometric hover below to keep the hint hoverable.
        this.overlayRef.overlayElement.style.pointerEvents = 'none';
        contentElement.style.pointerEvents = 'none';
        this.interactionSub = new Subscription();
        this.interactionSub.add(
            fromEvent<PointerEvent>(this.elementRef.nativeElement.ownerDocument, 'pointermove').subscribe((event) => {
                const rect = contentElement.getBoundingClientRect();
                const hovered = event.clientX >= rect.left && event.clientX <= rect.right && event.clientY >= rect.top && event.clientY <= rect.bottom;
                if (hovered === this.tooltipHovered) return;
                this.tooltipHovered = hovered;
                if (hovered) {
                    clearTimeout(this.hideTimer);
                } else {
                    this.scheduleHideIfInactive();
                }
            }),
        );
        this.interactionSub.add(
            fromEvent(this.elementRef.nativeElement.ownerDocument, 'pointerleave').subscribe(() => {
                this.triggerHovered = false;
                this.tooltipHovered = false;
                this.scheduleHideIfInactive();
            }),
        );
        const view = this.elementRef.nativeElement.ownerDocument.defaultView;
        if (view) this.interactionSub.add(fromEvent(view, 'blur').subscribe(() => this.hideNow()));
        this.interactionSub.add(fromEvent(this.elementRef.nativeElement.ownerDocument, 'pointerdown').subscribe(() => this.hideNow()));
        this.interactionSub.add(
            this.overlayRef.keydownEvents().subscribe((event) => {
                if (event.key === 'Escape') {
                    this.hideNow();
                }
            }),
        );
        this.addDescribedBy();
    }

    /**
     * Points the arrow at the host rather than at the middle of the bubble.
     *
     * The overlay is created with `withPush`, so a bubble that would leave the viewport is shoved sideways: an arrow
     * centred on the bubble then points at empty space beside the host. Measure where the host sits along the bubble's
     * edge and report that instead, clamped so the arrow stays clear of the rounded corners.
     */
    private updateArrowOffset(): void {
        const bubble = this.contentRef?.location.nativeElement as HTMLElement | undefined;
        if (!bubble) {
            return;
        }
        const hostRect = this.elementRef.nativeElement.getBoundingClientRect();
        const bubbleRect = bubble.getBoundingClientRect();
        const horizontal = this.appliedPlacement === 'top' || this.appliedPlacement === 'bottom';
        const hostCentre = horizontal ? hostRect.left + hostRect.width / 2 : hostRect.top + hostRect.height / 2;
        const bubbleStart = horizontal ? bubbleRect.left : bubbleRect.top;
        const bubbleLength = horizontal ? bubbleRect.width : bubbleRect.height;
        // A zero-sized bubble means it has not been laid out yet; the next position change will measure it properly.
        if (bubbleLength === 0) {
            return;
        }
        const offset = Math.min(Math.max(hostCentre - bubbleStart, ARROW_EDGE_INSET_PX), bubbleLength - ARROW_EDGE_INSET_PX);
        if (this.contentRef) {
            setInputs(this.contentRef, { arrowOffsetPx: offset });
        }
    }

    private addDescribedBy(): void {
        if (!this.describesHost()) {
            return;
        }
        const host = this.elementRef.nativeElement;
        const tokens = (host.getAttribute('aria-describedby') ?? '').split(' ').filter(Boolean);
        if (!tokens.includes(this.tooltipId)) {
            tokens.push(this.tooltipId);
        }
        host.setAttribute('aria-describedby', tokens.join(' '));
    }
    // Not guarded by describesHost: the filter only ever drops this instance's own id, so removing one that was
    // never added is a no-op, while guarding would strand the id if the input turned off while the tooltip was open.
    private removeDescribedBy(): void {
        const host = this.elementRef.nativeElement;
        const tokens = (host.getAttribute('aria-describedby') ?? '').split(' ').filter((token) => token && token !== this.tooltipId);
        if (tokens.length > 0) {
            host.setAttribute('aria-describedby', tokens.join(' '));
        } else {
            host.removeAttribute('aria-describedby');
        }
    }

    ngOnDestroy(): void {
        this.hideNow();
    }
}
