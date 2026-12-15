import { ChangeDetectionStrategy, Component, OnDestroy, OnInit, booleanAttribute, computed, inject, input } from '@angular/core';
import { TabContent, TabPanel } from '@angular/aria/tabs';
import { TumAetUiTabsService, tabKey } from './tumaet-ui-tabs.service';

/**
 * Content panel shown when its value matches the containing tabs value.
 *
 * The panel element inside is an Angular Aria tab panel: it owns the `tabpanel` role and `aria-labelledby`. An inactive
 * panel is hidden and inert, and renders no content unless `preserveContent` keeps it.
 */
@Component({
    selector: 'tumaet-ui-tab-panel',
    imports: [TabPanel, TabContent],
    template: `
        <div
            ngTabPanel
            #panel="ngTabPanel"
            class="tumaet-ui-tab-panel-content tumaet:focus-visible:outline tumaet:focus-visible:outline-2 tumaet:focus-visible:outline-focus"
            [value]="key()"
            [preserveContent]="preserveContent()"
            [hidden]="!panel.visible() || !active()"
        >
            <ng-template ngTabContent>
                @if (active() || preserveContent()) {
                    <ng-content />
                }
            </ng-template>
        </div>
    `,
    styleUrl: './tumaet-ui-tab-panel.component.css',
    host: {
        '[class.tumaet-ui-tab-panel-fill]': 'fill()',
        class: 'tumaet-ui-tab-panel tumaet:block',
        '[hidden]': '!active()',
        '[attr.inert]': 'active() ? null : ""',
        '[attr.data-state]': "active() ? 'active' : 'inactive'",
    },
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TumAetUiTabPanelComponent implements OnInit, OnDestroy {
    private readonly tabsService = inject(TumAetUiTabsService);
    private removeFromTabs?: () => void;

    /** Pairs this panel with the `tumaet-ui-tab` of the same value. */
    readonly value = input.required<number | string>();
    /**
     * Keeps the content in the DOM, hidden, after its tab is deselected, so state such as form input survives switching
     * tabs. Content is still rendered only once the panel is first shown.
     */
    readonly preserveContent = input(false, { transform: booleanAttribute });
    /**
     * Stretches the panel to the height of a bounded `tumaet-ui-tab-panels`, for content with its own scroll area, such as
     * an editor or a chat. The panel adds no scrolling of its own.
     */
    readonly fill = input(false, { transform: booleanAttribute });

    protected readonly key = computed(() => tabKey(this.value()));
    // Aria only hides a panel whose tab is unselected, so it would show a panel whose value matches no tab.
    protected readonly active = computed(() => this.tabsService.active() === this.value());

    ngOnInit(): void {
        this.removeFromTabs = this.tabsService.addPanel({ key: this.key });
    }

    ngOnDestroy(): void {
        this.removeFromTabs?.();
    }
}
