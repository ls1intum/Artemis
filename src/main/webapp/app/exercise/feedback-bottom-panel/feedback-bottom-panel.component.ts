import { ChangeDetectionStrategy, Component, ElementRef, Injector, afterNextRender, effect, inject, input, output } from '@angular/core';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faChevronDown } from '@fortawesome/free-solid-svg-icons/faChevronDown';
import { faCommentDots } from '@fortawesome/free-solid-svg-icons/faCommentDots';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { CollapsedPanelRailComponent, CollapsedPanelRailItem } from 'app/shared-ui/components/collapsed-panel-rail/collapsed-panel-rail.component';
import { IconProp } from '@fortawesome/fontawesome-svg-core';

/**
 * The panel at the bottom of an exercise page that holds the general feedback of an assessment, shared by the programming,
 * text and modeling pages so it looks and behaves alike on all of them.
 *
 * The header names the panel and shows a collapse button; collapsed, the panel is only an icon that opens it again; a page that needs more than a title puts its own content there
 * through `[panelHeader]` (the programming page shows tabs next to the build output). The content is always rendered and only
 * hidden while the panel is collapsed, so what a page keeps in it (e.g. the build output) stays alive.
 *
 * The page owns the collapsed state: it listens to `(toggled)` and passes `[expanded]` back, which lets the programming page tie
 * it to its resizable grid.
 *
 * Theming: a host maps the panel onto its own palette with `--feedback-panel-header-background`,
 * `--feedback-panel-header-border` and `--feedback-panel-header-padding-block`.
 */
@Component({
    selector: 'jhi-feedback-bottom-panel',
    templateUrl: './feedback-bottom-panel.component.html',
    styleUrls: ['./feedback-bottom-panel.component.css'],
    changeDetection: ChangeDetectionStrategy.OnPush,
    host: { '[class.fill]': 'fill()' },
    imports: [FaIconComponent, ArtemisTranslatePipe, CollapsedPanelRailComponent],
})
export class FeedbackBottomPanelComponent {
    private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
    private readonly injector = inject(Injector);

    /** Whether the content is shown; the header always is. */
    readonly expanded = input(true);
    /** The title shown when the page puts no header of its own into `[panelHeader]`. */
    readonly titleKey = input('artemisApp.assessment.generalFeedback');
    /** The number shown next to the default title; left out when not set. */
    readonly count = input<number>();
    /** The accessible name of the collapse button. */
    readonly toggleLabelKey = input('artemisApp.assessment.toggleGeneralFeedback');
    /** The icon that stands for the panel once it is collapsed. */
    readonly collapsedIcon = input<IconProp>(faCommentDots);
    /** One icon for each part of a panel that holds several (the build output and the general feedback); replaces `[collapsedIcon]`. */
    readonly collapsedItems = input<CollapsedPanelRailItem[]>();
    /** Whether the panel fills the height it is given (the programming grid sizes its bottom area) instead of fitting its content. */
    readonly fill = input(false);
    /** Identifies the panel in tests. */
    readonly testId = input('feedback-bottom-panel');

    /** The user clicked the collapse button. */
    readonly toggled = output<MouseEvent>();
    /** The id of the part whose icon opened the collapsed panel, sent before `toggled`. */
    readonly collapsedItemSelected = output<string>();

    protected readonly faChevronDown = faChevronDown;
    protected readonly faCommentDots = faCommentDots;

    constructor() {
        // The header's collapse button and the collapsed rail are different buttons, so a focused one hands the focus to the other
        let wasExpanded: boolean | undefined;
        effect(() => {
            const expanded = this.expanded();
            if (wasExpanded !== undefined && wasExpanded !== expanded && this.host.nativeElement.contains(document.activeElement)) {
                afterNextRender(() => this.focusToggle(), { injector: this.injector });
            }
            wasExpanded = expanded;
        });
    }

    private focusToggle(): void {
        const selector = this.expanded() ? '.feedback-bottom-panel__collapse' : '.collapsed-panel-rail__button';
        this.host.nativeElement.querySelector<HTMLElement>(selector)?.focus();
    }
}
