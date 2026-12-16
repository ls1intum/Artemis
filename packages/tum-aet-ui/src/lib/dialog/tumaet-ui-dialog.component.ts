import {
    ChangeDetectionStrategy,
    Component,
    OnDestroy,
    TemplateRef,
    ViewContainerRef,
    booleanAttribute,
    computed,
    contentChild,
    effect,
    inject,
    input,
    model,
    output,
    viewChild,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { Dialog, DialogRef, DialogRole } from '@angular/cdk/dialog';
import { Overlay } from '@angular/cdk/overlay';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faXmark } from '@fortawesome/free-solid-svg-icons';
import { TumAetUiTranslatePipe } from '../i18n/tumaet-ui-translate.pipe';

export type TumAetUiDialogSize = 'small' | 'medium' | 'large' | 'full';

const DIALOG_SIZE_CLASSES: Record<TumAetUiDialogSize, string> = {
    small: 'tumaet:w-[min(32rem,90dvw)]',
    medium: 'tumaet:w-[min(48rem,90dvw)]',
    large: 'tumaet:w-[min(72rem,90dvw)]',
    full: 'tumaet:h-[90dvh] tumaet:w-[90dvw]',
};

let nextDialogId = 0;

// Page scroll lock shared by all dialogs, counted so nested dialogs unlock only once the last one closes.
// CDK's own BlockScrollStrategy is deliberately not used: it pins the root with `position: fixed` and a
// negative `top`, which makes the page behind the mask jump. Overflow plus a scrollbar-width pad holds the
// page exactly where it was.
let openDialogCount = 0;
let previousRootOverflow = '';
let previousRootPaddingRight = '';

function lockPageScroll(): void {
    if (openDialogCount++ > 0) {
        return;
    }
    const root = document.documentElement;
    previousRootOverflow = root.style.overflow;
    previousRootPaddingRight = root.style.paddingRight;
    // Reserve the scrollbar width so the page behind the mask does not reflow.
    const scrollbarWidth = window.innerWidth - root.clientWidth;
    root.style.overflow = 'hidden';
    if (scrollbarWidth > 0) {
        root.style.paddingRight = `${scrollbarWidth}px`;
    }
}

function unlockPageScroll(): void {
    if (openDialogCount === 0 || --openDialogCount > 0) {
        return;
    }
    const root = document.documentElement;
    root.style.overflow = previousRootOverflow;
    root.style.paddingRight = previousRootPaddingRight;
}

/**
 * Modal dialog whose open state is bound to `visible`, for a focused task or decision on top of the page.
 *
 * Project the body as content, and optionally an `<ng-template #header>` that replaces the `header` text and an
 * `<ng-template #footer>` for the actions. The dialog needs an accessible name from `header`, a header template or
 * `ariaLabel`, and throws when it opens without one. While open it traps focus and keeps the page behind it from
 * scrolling; on closing it returns focus to the element that had it. To open a component as a dialog from code, use
 * `TumAetUiDialogService`.
 */
@Component({
    selector: 'tumaet-ui-dialog',
    templateUrl: './tumaet-ui-dialog.component.html',
    imports: [NgTemplateOutlet, FaIconComponent, TumAetUiTranslatePipe],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TumAetUiDialogComponent implements OnDestroy {
    private readonly dialog = inject(Dialog);
    private readonly overlay = inject(Overlay);
    private readonly viewContainerRef = inject(ViewContainerRef);

    /** Controlled open state; dismissal writes `false`. */
    readonly visible = model(false);
    /** Visible title and default accessible name. */
    readonly header = input<string>();
    /** Hides the header; an `ariaLabel` is then required. */
    readonly showHeader = input(true, { transform: booleanAttribute });
    /** Shows the close button, which sits in the header and so needs `showHeader`. It does not affect closing with Escape or the backdrop. */
    readonly closable = input(true, { transform: booleanAttribute });
    /** Allows Escape to close the dialog. */
    readonly closeOnEscape = input(true, { transform: booleanAttribute });
    /** Allows a backdrop click to close the dialog. */
    readonly dismissableMask = input(false, { transform: booleanAttribute });
    /** Responsive dialog dimensions. Omit for content-sized dialogs. */
    readonly size = input<TumAetUiDialogSize>();
    /** Body spacing only; `none` supports edge-to-edge illustrations or media. Header and footer keep their spacing. */
    readonly contentPadding = input<'default' | 'none'>('default');
    /** Accessible name used when no visible header or header template is present. */
    readonly ariaLabel = input<string>();
    /** Accessible name of the close button; defaults to the translated "Close". */
    readonly closeButtonAriaLabel = input<string>();
    /** `alertdialog` for an urgent decision that interrupts the user, such as confirming a destructive action. */
    readonly role = input<DialogRole>('dialog');
    readonly ariaDescribedBy = input<string>();
    /** Initial focus target. Dialog focus keeps long content at its starting scroll position. */
    readonly autoFocus = input<'dialog' | 'first-tabbable'>('first-tabbable');

    readonly shown = output<void>();
    /**
     * Emits once the dialog has closed, however it was closed: the close button, Escape, a backdrop click or `visible` set
     * to `false`. Not emitted when the component is destroyed while the dialog is open.
     */
    readonly hidden = output<void>();

    private readonly panel = viewChild.required('panel', { read: TemplateRef });
    protected readonly headerTemplate = contentChild('header', { read: TemplateRef });
    protected readonly footerTemplate = contentChild('footer', { read: TemplateRef });

    protected readonly titleId = `tumaet-ui-dialog-title-${nextDialogId++}`;
    protected readonly faXmark = faXmark;
    protected readonly labelledBy = computed(() => (this.showHeader() && (this.header()?.trim() || this.headerTemplate()) ? this.titleId : undefined));
    // Only the size varies. The rest of the panel's classes stay a static attribute on the template so the
    // element never renders class-less for a frame: a host that transitions background-color would otherwise
    // animate the panel in from transparent, showing the backdrop through it.
    protected readonly sizeClasses = computed(() => {
        const size = this.size();
        return size ? DIALOG_SIZE_CLASSES[size] : '';
    });

    private dialogRef?: DialogRef;

    private readonly visibilitySync = effect(() => {
        if (this.visible()) {
            this.open();
        } else {
            this.dialogRef?.close();
        }
    });

    close(): void {
        this.visible.set(false);
    }

    private open(): void {
        if (this.dialogRef) {
            return;
        }
        const ariaLabel = this.ariaLabel()?.trim();
        const labelledBy = this.labelledBy();
        if (!ariaLabel && !labelledBy) {
            throw new Error('tumaet-ui-dialog requires a visible header, a header template, or ariaLabel');
        }
        const ref = this.dialog.open(this.panel(), {
            panelClass: 'tumaet-ui-overlay',
            viewContainerRef: this.viewContainerRef,
            // Page scrolling is held by lockPageScroll() instead; see the note on that function.
            scrollStrategy: this.overlay.scrollStrategies.noop(),
            hasBackdrop: true,
            backdropClass: 'cdk-overlay-dark-backdrop',
            disableClose: true,
            ariaModal: true,
            role: this.role(),
            ariaLabel: ariaLabel ?? null,
            ariaLabelledBy: labelledBy ?? null,
            ariaDescribedBy: this.ariaDescribedBy() ?? null,
            restoreFocus: true,
            autoFocus: this.autoFocus(),
        });
        this.dialogRef = ref;
        lockPageScroll();
        ref.backdropClick.subscribe(() => {
            if (this.dismissableMask()) {
                this.close();
            }
        });
        ref.keydownEvents.subscribe((event) => {
            if (event.key === 'Escape' && this.closeOnEscape()) {
                // Mark it as handled, like a native dialog does, so a document-level Escape listener of the page behind
                // (a fullscreen layout, for instance) does not close itself on the same key press.
                event.preventDefault();
                this.close();
            }
        });
        ref.closed.subscribe(() => {
            // Released before the guard below: `closed` fires exactly once per opened dialog, so this covers the
            // destroy-while-open path too, where ngOnDestroy has already cleared `dialogRef`.
            unlockPageScroll();
            if (this.dialogRef !== ref) {
                return;
            }
            this.dialogRef = undefined;
            if (this.visible()) {
                this.visible.set(false);
            }
            this.hidden.emit();
        });
        this.shown.emit();
    }

    ngOnDestroy(): void {
        this.visibilitySync.destroy();
        const ref = this.dialogRef;
        this.dialogRef = undefined;
        ref?.close();
    }
}
