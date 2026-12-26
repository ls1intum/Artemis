import { ChangeDetectorRef, Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { CdkScrollable, ScrollDispatcher } from '@angular/cdk/scrolling';
import { DOCUMENT } from '@angular/common';
import { By } from '@angular/platform-browser';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiTabPanelComponent, TumAetUiTabPanelsComponent } from '@tumaet/ui-angular/tabs';
import { faAlignLeft } from '@fortawesome/free-solid-svg-icons/faAlignLeft';
import { faComment } from '@fortawesome/free-solid-svg-icons/faComment';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { PanelDirective, PanelNotice, ResizablePanelsComponent } from 'app/shared-ui/components/resizable-panels/resizable-panels.component';

class ResizeObserverMock {
    static instances: ResizeObserverMock[] = [];

    constructor(private readonly callback: ResizeObserverCallback) {
        ResizeObserverMock.instances.push(this);
    }

    resize(width: number): void {
        this.callback([{ contentRect: { width } } as ResizeObserverEntry], this as unknown as ResizeObserver);
    }

    observe = vi.fn();
    unobserve = vi.fn();
    disconnect = vi.fn();
}

@Component({
    template: `
        <jhi-resizable-panels
            [useViewportWidthForCollapse]="useViewportWidthForCollapse"
            [storageKey]="storageKey"
            [collapsedStateStorageKey]="collapsedStateStorageKey()"
            [flushLeftPanel]="flushLeftPanel"
            [leftMinSizePercent]="leftMinSizePercent"
            [leftMinWidthPx]="leftMinWidthPx"
            [collapseSnapPercent]="collapseSnapPercent"
        >
            <ng-template jhiPanel [label]="'left'" [icon]="faAlignLeft"><div id="left-marker">Left Content</div></ng-template>
            <ng-template jhiPanel [label]="'communication'">Right Content<input aria-label="Draft" value="Right Content" /></ng-template>
            <ng-template
                jhiPanel
                [label]="'iris'"
                [icon]="faComment"
                [startsCollapsed]="irisStartsCollapsed()"
                [badge]="irisBadge()"
                [notice]="irisNotice()"
                (noticeDismiss)="noticeDismissCount = noticeDismissCount + 1"
                >Iris Content</ng-template
            >
        </jhi-resizable-panels>
    `,
    imports: [ResizablePanelsComponent, PanelDirective],
})
class ResizablePanelsTestComponent {
    protected readonly faAlignLeft = faAlignLeft;
    protected readonly faComment = faComment;
    readonly irisStartsCollapsed = signal(false);
    readonly irisBadge = signal(0);
    readonly irisNotice = signal<PanelNotice | undefined>(undefined);
    noticeDismissCount = 0;
    useViewportWidthForCollapse = false;
    flushLeftPanel = false;
    leftMinSizePercent = 0;
    leftMinWidthPx = 0;
    collapseSnapPercent = 12;
    storageKey: string | undefined = undefined;
    readonly collapsedStateStorageKey = signal<string | undefined>(undefined);
}

describe('ResizablePanelsComponent', () => {
    let fixture: ComponentFixture<ResizablePanelsTestComponent>;

    beforeEach(async () => {
        vi.stubGlobal('ResizeObserver', ResizeObserverMock);
        await TestBed.configureTestingModule({
            imports: [ResizablePanelsTestComponent],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        }).compileComponents();
    });

    afterEach(() => {
        ResizeObserverMock.instances = [];
        vi.restoreAllMocks();
        vi.unstubAllGlobals();
        localStorage.clear();
    });

    const createFixture = (irisStartsCollapsed = false, useViewportWidthForCollapse = false, collapsedStateStorageKey?: string) => {
        fixture = TestBed.createComponent(ResizablePanelsTestComponent);
        fixture.componentInstance.irisStartsCollapsed.set(irisStartsCollapsed);
        fixture.componentInstance.useViewportWidthForCollapse = useViewportWidthForCollapse;
        fixture.componentInstance.collapsedStateStorageKey.set(collapsedStateStorageKey);
        fixture.detectChanges();
        return fixture.debugElement.query(By.directive(ResizablePanelsComponent)).componentInstance as ResizablePanelsComponent;
    };

    it('preserves unsaved right panel content through collapse and expansion', () => {
        const component = createFixture();
        const input = fixture.nativeElement.querySelector('input');
        input.value = 'Unsaved draft';
        component.collapseRightPanel();
        fixture.detectChanges();
        component.expandRightPanel();
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('input')).toBe(input);
        expect(fixture.nativeElement.querySelector('input').value).toBe('Unsaved draft');
    });

    it('reopens with a visible split (slider not jammed to the edge) after a drag-to-collapse', () => {
        const component = createFixture();
        const splitter = fixture.nativeElement.querySelector('tumaet-ui-splitter');

        // Drag-to-collapse: the splitter leaves the panels at the near-zero position they were dragged to.
        component['onResizeEnd']([100, 0]);
        fixture.detectChanges();
        expect(component.isRightPanelCollapsed()).toBe(true);

        // Reopen via the icon rail: the right panel must come back with a usable width, not 0%.
        component.expandRightPanel(0);
        fixture.detectChanges();

        expect(component.isRightPanelCollapsed()).toBe(false);
        expect(splitter.querySelector('[role="separator"]').getAttribute('aria-valuenow')).toBe('65');
        expect(component.savedSizes()).toEqual([65, 35]);
    });

    it('should render the right panel expanded by default', () => {
        const component = createFixture();

        expect(component.isRightPanelCollapsed()).toBe(false);
        expect(fixture.nativeElement.querySelector('.collapsed-right-panel')).toBeNull();
        expect(fixture.nativeElement.textContent).toContain('Right Content');
    });

    it('should render the resizable splitter in wide expanded mode', () => {
        const component = createFixture();

        expect(component.isNarrow()).toBe(false);
        expect(component.isRightPanelCollapsed()).toBe(false);
        expect(fixture.nativeElement.querySelector('tumaet-ui-splitter')).not.toBeNull();
        fixture.debugElement.queryAll(By.directive(TumAetUiTabPanelComponent)).forEach((panel) => {
            expect(panel.componentInstance.fill()).toBe(true);
        });
    });

    it('should remove only the primary panel gutter in full-bleed mode', () => {
        fixture = TestBed.createComponent(ResizablePanelsTestComponent);
        fixture.componentInstance.flushLeftPanel = true;
        fixture.detectChanges();

        const panelBodies = fixture.nativeElement.querySelectorAll('[data-testid="splitter-panel"] .overflow-y-auto');
        expect(panelBodies[0].classList.contains('p-2')).toBe(false);
        expect(panelBodies[1].style.padding).toBe('0.5rem');
    });

    it('removes the kit gutter from the first narrow flush panel and restores it for secondary tabs', async () => {
        fixture = TestBed.createComponent(ResizablePanelsTestComponent);
        fixture.componentInstance.flushLeftPanel = true;
        fixture.detectChanges();
        const host = fixture.debugElement.query(By.directive(ResizablePanelsComponent)).nativeElement;
        const observer = ResizeObserverMock.instances.find((instance) => instance.observe.mock.calls.some(([target]) => target === host))!;
        observer.resize(600);
        fixture.detectChanges();
        let container = fixture.debugElement.query(By.directive(TumAetUiTabPanelsComponent)).nativeElement as HTMLElement;
        expect(container.style.padding).toBe('0px');
        fixture.debugElement.queryAll(By.directive(TumAetUiTabPanelComponent)).forEach((panel) => {
            expect(panel.componentInstance.fill()).toBe(true);
        });

        const tabs = fixture.nativeElement.querySelectorAll('[data-testid="resizable-panel-tab"]') as NodeListOf<HTMLElement>;
        tabs[1].click();
        await fixture.whenStable();
        fixture.detectChanges();
        container = fixture.debugElement.query(By.directive(TumAetUiTabPanelsComponent)).nativeElement;
        expect(container.style.padding).toBe('0.5rem');
        tabs[0].click();
        await fixture.whenStable();
        fixture.detectChanges();
        expect(container.style.padding).toBe('0px');
    });

    it('should keep the splitter mounted but show the icon rail when the right panel is collapsed', () => {
        const component = createFixture(true);

        expect(component.isRightPanelCollapsed()).toBe(true);
        // The splitter stays mounted (so the left panel is preserved) and switches to the icon rail via the class.
        const splitter = fixture.nativeElement.querySelector('tumaet-ui-splitter');
        expect(splitter).not.toBeNull();
        expect(splitter.classList.contains('right-collapsed')).toBe(true);
        expect(fixture.nativeElement.querySelector('.collapsed-right-panel')).not.toBeNull();
    });

    it('preserves the left panel element instance across a collapse/expand toggle (no editor recreation)', () => {
        const component = createFixture();
        const before = fixture.nativeElement.querySelector('#left-marker') as HTMLElement;
        expect(before).not.toBeNull();

        component.collapseRightPanel();
        fixture.detectChanges();
        const whileCollapsed = fixture.nativeElement.querySelector('#left-marker') as HTMLElement;
        // Same DOM node => the left panel (and anything it hosts, e.g. the modeling editor) was not destroyed.
        expect(whileCollapsed).toBe(before);

        component.expandRightPanel(0);
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('#left-marker')).toBe(before);
    });

    it('moves keyboard focus from the collapse button to the rail and back to the reopened tab', async () => {
        createFixture();
        const collapse = fixture.nativeElement.querySelector('.right-panel-collapse-button');
        collapse.focus();
        collapse.click();
        await fixture.whenStable();
        fixture.detectChanges();
        const rail = fixture.nativeElement.querySelector('[data-testid="collapsed-panel-tab"]');
        expect(document.activeElement).toBe(rail);
        rail.click();
        await fixture.whenStable();
        fixture.detectChanges();
        expect(document.activeElement).toBe(fixture.nativeElement.querySelector('[role="tab"][aria-selected="true"]'));
    });

    describe('requested collapsed state', () => {
        const setStartsCollapsed = (value: boolean) => {
            fixture.componentInstance.irisStartsCollapsed.set(value);
            fixture.detectChanges();
        };

        it('opens the right panels again when the request turns from collapsed to not collapsed', () => {
            const component = createFixture(true);
            expect(component.isRightPanelCollapsed()).toBe(true);

            setStartsCollapsed(false);

            expect(component.isRightPanelCollapsed()).toBe(false);
        });

        it('collapses the right panels when the request arrives after the first render', () => {
            const component = createFixture(false);
            expect(component.isRightPanelCollapsed()).toBe(false);

            setStartsCollapsed(true);

            expect(component.isRightPanelCollapsed()).toBe(true);
        });

        it('lets the user open the panels during the request without the request closing them again', () => {
            const component = createFixture(true);

            component.expandRightPanel();
            fixture.detectChanges();
            expect(component.isRightPanelCollapsed()).toBe(false);

            setStartsCollapsed(false);
            setStartsCollapsed(true);
            expect(component.isRightPanelCollapsed()).toBe(false);
        });

        it('stops following the request after the user collapsed the panels by hand', () => {
            const component = createFixture(false);

            component.collapseRightPanel();
            fixture.detectChanges();
            setStartsCollapsed(true);
            setStartsCollapsed(false);

            expect(component.isRightPanelCollapsed()).toBe(true);
        });

        it('stops following the request after a drag that snapped the panels closed', () => {
            const component = createFixture(false);

            component['onResizeEnd']([100, 0]);
            setStartsCollapsed(true);
            setStartsCollapsed(false);

            expect(component.isRightPanelCollapsed()).toBe(true);
        });

        it('moves the keyboard focus from the closing panel to the rail when the request collapses it', async () => {
            createFixture(false);
            fixture.nativeElement.querySelector('input').focus();
            expect(document.activeElement).toBe(fixture.nativeElement.querySelector('input'));

            setStartsCollapsed(true);
            await fixture.whenStable();
            fixture.detectChanges();

            expect(document.activeElement).toBe(fixture.nativeElement.querySelector('[data-testid="collapsed-panel-tab"]'));
        });

        it('leaves the focus alone when the request collapses the panels while it is elsewhere', async () => {
            createFixture(false);
            const outside = document.createElement('button');
            document.body.append(outside);
            outside.focus();

            setStartsCollapsed(true);
            await fixture.whenStable();
            fixture.detectChanges();

            expect(document.activeElement).toBe(outside);
            outside.remove();
        });

        it('moves the keyboard focus from the rail to the reopened tab when the request ends', async () => {
            createFixture(true);
            await fixture.whenStable();
            fixture.detectChanges();
            fixture.nativeElement.querySelector('[data-testid="collapsed-panel-tab"]').focus();

            setStartsCollapsed(false);
            await fixture.whenStable();
            fixture.detectChanges();

            expect(document.activeElement).toBe(fixture.nativeElement.querySelector('[role="tab"][aria-selected="true"]'));
        });
    });

    it('snaps the right panel closed when it is dragged below the collapse threshold', () => {
        const component = createFixture();
        const splitter = fixture.debugElement.query(By.css('tumaet-ui-splitter'));

        // Dragged to a 6% right panel (below the default 12% threshold) => snap closed.
        splitter.componentInstance.resizeEnd.emit([94, 6]);

        expect(component.isRightPanelCollapsed()).toBe(true);
        // The near-zero drag size is not remembered as the split; a sensible default is kept for reopening.
        expect(component.savedSizes()).toEqual([65, 35]);
    });

    it('keeps a usable split (in memory and in storage) when snapping closed after a previous resize', () => {
        fixture = TestBed.createComponent(ResizablePanelsTestComponent);
        fixture.componentInstance.storageKey = 'test-split';
        fixture.detectChanges();
        const component = fixture.debugElement.query(By.directive(ResizablePanelsComponent)).componentInstance as ResizablePanelsComponent;
        const splitter = fixture.debugElement.query(By.css('tumaet-ui-splitter'));

        // A usable resize is remembered as-is.
        splitter.componentInstance.resizeEnd.emit([70, 30]);
        expect(component.savedSizes()).toEqual([70, 30]);

        // Dragging below the threshold snaps shut. The near-zero size must not survive: neither in savedSizes (used
        // when reopening) nor in the splitter's localStorage entry (used when reloading); both keep the usable split.
        splitter.componentInstance.resizeEnd.emit([94, 6]);
        expect(component.isRightPanelCollapsed()).toBe(true);
        expect(component.savedSizes()).toEqual([70, 30]);
        expect(localStorage.getItem('test-split')).toBe(JSON.stringify([70, 30]));
    });

    it('seeds the saved split from localStorage on init so a reload + reopen keeps the persisted split', () => {
        // Simulate a prior session having persisted a custom split under the storage key.
        localStorage.setItem('test-split', JSON.stringify([72, 28]));

        fixture = TestBed.createComponent(ResizablePanelsTestComponent);
        fixture.componentInstance.storageKey = 'test-split';
        fixture.detectChanges();
        const component = fixture.debugElement.query(By.directive(ResizablePanelsComponent)).componentInstance as ResizablePanelsComponent;

        // Seeded from storage on init, not left undefined (which would later fall back to the default split).
        expect(component.savedSizes()).toEqual([72, 28]);

        // A collapse/expand cycle without a drag in between must preserve the persisted split, not reset to the default.
        component.collapseRightPanel();
        fixture.detectChanges();
        component.expandRightPanel(0);
        fixture.detectChanges();

        expect(component.savedSizes()).toEqual([72, 28]);
        const splitter = fixture.nativeElement.querySelector('tumaet-ui-splitter');
        expect(splitter.querySelector('[role="separator"]').getAttribute('aria-valuenow')).toBe('72');
    });

    it('keeps the left panel at its minimum size while dragging', () => {
        fixture = TestBed.createComponent(ResizablePanelsTestComponent);
        fixture.componentInstance.leftMinSizePercent = 36;
        fixture.detectChanges();

        // The splitter refuses a drag that would leave the left panel below the minimum; the right panel stays unbounded.
        expect(fixture.debugElement.query(By.css('tumaet-ui-splitter')).componentInstance.minSizes()).toEqual([36, 0]);
    });

    it('turns a minimum width in px into a share of the split width, following the split as it resizes', () => {
        fixture = TestBed.createComponent(ResizablePanelsTestComponent);
        fixture.componentInstance.leftMinWidthPx = 320;
        fixture.componentInstance.leftMinSizePercent = 30;
        fixture.detectChanges();
        const host = fixture.debugElement.query(By.directive(ResizablePanelsComponent)).nativeElement;
        const widthObserver = ResizeObserverMock.instances.filter((instance) => instance.observe.mock.calls.some(([target]) => target === host)).at(-1)!;
        const minSizes = () => fixture.debugElement.query(By.css('tumaet-ui-splitter')).componentInstance.minSizes();

        // 800px for the panels plus the 6px gutter, which the percentages of the splitter leave out
        widthObserver.resize(806);
        fixture.detectChanges();
        expect(minSizes()).toEqual([40, 0]);

        // A wide split, where 320px is less than the percent minimum, keeps the percent minimum
        widthObserver.resize(1600);
        fixture.detectChanges();
        expect(minSizes()).toEqual([30, 0]);
    });

    it('does not measure the split without a minimum width in px', () => {
        fixture = TestBed.createComponent(ResizablePanelsTestComponent);
        fixture.detectChanges();
        const host = fixture.debugElement.query(By.directive(ResizablePanelsComponent)).nativeElement;

        // Only the observer of the responsive breakpoint watches the host
        expect(ResizeObserverMock.instances.filter((instance) => instance.observe.mock.calls.some(([target]) => target === host))).toHaveLength(1);
    });

    it('caps the left minimum so the right panel can be dragged wider than the collapse threshold', () => {
        fixture = TestBed.createComponent(ResizablePanelsTestComponent);
        fixture.componentInstance.leftMinSizePercent = 90;
        fixture.detectChanges();

        // With the default threshold of 12%, a minimum of 90% would leave every drag at a right panel of 10% or less, which snaps it shut
        expect(fixture.debugElement.query(By.css('tumaet-ui-splitter')).componentInstance.minSizes()).toEqual([76, 0]);
    });

    it('leaves the left minimum uncapped when dragging the right panel narrow does not collapse it', () => {
        fixture = TestBed.createComponent(ResizablePanelsTestComponent);
        fixture.componentInstance.collapseSnapPercent = 0;
        fixture.componentInstance.leftMinSizePercent = 90;
        fixture.detectChanges();

        expect(fixture.debugElement.query(By.css('tumaet-ui-splitter')).componentInstance.minSizes()).toEqual([90, 0]);
    });

    it('widens the current split only once a raised minimum exceeds its left panel', () => {
        const component = createFixture();
        component.onResizeEnd([50, 50]);
        fixture.detectChanges();
        const shownSizes = () => fixture.debugElement.query(By.css('tumaet-ui-splitter')).componentInstance.panelSizes();

        fixture.componentInstance.leftMinSizePercent = 36;
        fixture.componentRef.injector.get(ChangeDetectorRef).markForCheck();
        fixture.detectChanges();
        expect(shownSizes()).toEqual([50, 50]);

        fixture.componentInstance.leftMinSizePercent = 60;
        fixture.componentRef.injector.get(ChangeDetectorRef).markForCheck();
        fixture.detectChanges();
        expect(shownSizes()).toEqual([60, 40]);

        // The split the user chose comes back once the minimum allows it again
        fixture.componentInstance.leftMinSizePercent = 36;
        fixture.componentRef.injector.get(ChangeDetectorRef).markForCheck();
        fixture.detectChanges();
        expect(shownSizes()).toEqual([50, 50]);
    });

    it('widens a remembered split whose left panel is below the minimum, so the slider is not frozen', () => {
        localStorage.setItem('test-split', JSON.stringify([20, 80]));

        fixture = TestBed.createComponent(ResizablePanelsTestComponent);
        fixture.componentInstance.storageKey = 'test-split';
        fixture.componentInstance.leftMinSizePercent = 36;
        fixture.detectChanges();
        fixture.detectChanges();

        expect(fixture.debugElement.query(By.css('tumaet-ui-splitter')).componentInstance.panelSizes()).toEqual([36, 64]);
    });

    it('widens the default split to a minimum above it, on init and when reopening', () => {
        fixture = TestBed.createComponent(ResizablePanelsTestComponent);
        fixture.componentInstance.leftMinSizePercent = 75;
        fixture.detectChanges();
        const component = fixture.debugElement.query(By.directive(ResizablePanelsComponent)).componentInstance as ResizablePanelsComponent;
        const splitter = fixture.debugElement.query(By.css('tumaet-ui-splitter')).componentInstance;

        expect(component.savedSizes()).toBeUndefined();
        expect(splitter.panelSizes()).toEqual([75, 25]);

        component.onResizeEnd([100, 0]);
        fixture.detectChanges();
        component.expandRightPanel(0);
        fixture.detectChanges();

        expect(component.savedSizes()).toEqual([75, 25]);
        expect(splitter.panelSizes()).toEqual([75, 25]);
    });

    it('stores an independent copy of emitted sizes', () => {
        const component = createFixture();
        const splitter = fixture.debugElement.query(By.css('tumaet-ui-splitter'));

        const sizes = [40, 60];
        splitter.componentInstance.resizeEnd.emit(sizes);
        // A consumer retaining the event array cannot mutate the remembered split.
        sizes[0] = 99;
        sizes[1] = 1;

        expect(component.savedSizes()).toEqual([40, 60]);
    });

    it('should not render the splitter in narrow mode', () => {
        const component = createFixture();
        component['_isNarrow'].set(true);
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('tumaet-ui-splitter')).toBeNull();
    });

    it('should default the split sizes and persist them from the splitter resize end event', () => {
        const component = createFixture();

        expect(component.savedSizes()).toBeUndefined();

        const splitter = fixture.debugElement.query(By.css('tumaet-ui-splitter'));
        splitter.componentInstance.resizeEnd.emit([40, 60]);

        expect(component.savedSizes()).toEqual([40, 60]);
    });

    it('persists keyboard resize output under the existing storage key', () => {
        fixture = TestBed.createComponent(ResizablePanelsTestComponent);
        fixture.componentInstance.storageKey = 'keyboard-split';
        fixture.detectChanges();
        const separator = fixture.nativeElement.querySelector('[role="separator"]');
        separator.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true, cancelable: true }));
        fixture.detectChanges();
        expect(localStorage.getItem('keyboard-split')).toBe('[67,33]');
    });

    it('should start collapsed without changing the active right panel', () => {
        const component = createFixture(true);

        expect(component.isRightPanelCollapsed()).toBe(true);
        expect(component.activeRightIndex()).toBe(0);
        expect(fixture.nativeElement.querySelector('.collapsed-right-panel')).not.toBeNull();
        expect(fixture.nativeElement.querySelector('.panel-surface[hidden]').hasAttribute('inert')).toBe(true);
    });

    it('applies a changed panel start state before the user chooses a collapsed state', () => {
        const component = createFixture();

        fixture.componentInstance.irisStartsCollapsed.set(true);
        fixture.detectChanges();
        expect(component.isRightPanelCollapsed()).toBe(true);

        fixture.componentInstance.irisStartsCollapsed.set(false);
        fixture.detectChanges();
        expect(component.isRightPanelCollapsed()).toBe(false);
    });

    it.each([false, true])('preserves the user-selected collapsed state %s when the panel start state changes', (isCollapsed) => {
        const component = createFixture();
        if (isCollapsed) {
            component.collapseRightPanel();
        } else {
            component.expandRightPanel();
        }

        fixture.componentInstance.irisStartsCollapsed.set(true);
        fixture.detectChanges();
        expect(component.isRightPanelCollapsed()).toBe(isCollapsed);

        fixture.componentInstance.irisStartsCollapsed.set(false);
        fixture.detectChanges();
        expect(component.isRightPanelCollapsed()).toBe(isCollapsed);
    });

    it('should expand the selected collapsed right panel on click', () => {
        const component = createFixture(true);
        const collapsedTabs = fixture.nativeElement.querySelectorAll('.collapsed-right-panel-tab') as NodeListOf<HTMLButtonElement>;

        collapsedTabs[1].click();
        fixture.detectChanges();

        expect(component.isRightPanelCollapsed()).toBe(false);
        expect(component.activeRightIndex()).toBe(1);
        expect(fixture.nativeElement.textContent).toContain('Iris Content');
    });

    it('should not collapse again after the user expands the right panel', () => {
        const component = createFixture(true);
        const collapsedTabs = fixture.nativeElement.querySelectorAll('.collapsed-right-panel-tab') as NodeListOf<HTMLButtonElement>;

        collapsedTabs[1].click();
        fixture.detectChanges();
        fixture.detectChanges();

        expect(component.isRightPanelCollapsed()).toBe(false);
        expect(fixture.nativeElement.textContent).toContain('Iris Content');
    });

    describe('remembered collapsed state', () => {
        const courseKey = 'course-side-panel-collapsed-1';

        it('restores a collapsed panel after recreating the page', () => {
            createFixture(false, false, courseKey);
            fixture.nativeElement.querySelector('.right-panel-collapse-button').click();
            fixture.detectChanges();
            expect(localStorage.getItem(courseKey)).toBe('true');

            fixture.destroy();
            const restored = createFixture(false, false, courseKey);
            expect(restored.isRightPanelCollapsed()).toBe(true);
            expect(fixture.nativeElement.querySelector('[data-testid="right-panel-content"]').hidden).toBe(true);
            expect(fixture.nativeElement.querySelectorAll('[data-testid="collapsed-panel-tab"]')).toHaveLength(2);
        });

        it.each([
            { tab: 'Communication', index: 0 },
            { tab: 'Iris', index: 1 },
        ])('remembers the shared panel as expanded after reopening $tab', ({ index }) => {
            localStorage.setItem(courseKey, 'true');
            const component = createFixture(true, false, courseKey);

            fixture.nativeElement.querySelectorAll('[data-testid="collapsed-panel-tab"]')[index].click();
            fixture.detectChanges();
            expect(component.activeRightIndex()).toBe(index);
            expect(component.isRightPanelCollapsed()).toBe(false);
            expect(localStorage.getItem(courseKey)).toBe('false');

            fixture.destroy();
            const restored = createFixture(true, false, courseKey);
            expect(restored.isRightPanelCollapsed()).toBe(false);
            expect(fixture.nativeElement.querySelector('[data-testid="right-panel-content"]').hidden).toBe(false);
            expect(fixture.nativeElement.querySelector('[data-testid="collapsed-panel-tab"]')).toBeNull();
        });

        it('restores each course independently when the course changes in the same component', () => {
            const otherCourseKey = 'course-side-panel-collapsed-2';
            const component = createFixture(false, false, courseKey);
            component.collapseRightPanel();
            fixture.detectChanges();

            fixture.componentInstance.collapsedStateStorageKey.set(otherCourseKey);
            fixture.detectChanges();
            expect(component.isRightPanelCollapsed()).toBe(false);
            expect(localStorage.getItem(otherCourseKey)).toBeNull();
            component.collapseRightPanel();
            component.expandRightPanel();
            fixture.detectChanges();
            expect(localStorage.getItem(otherCourseKey)).toBe('false');

            fixture.componentInstance.collapsedStateStorageKey.set(courseKey);
            fixture.detectChanges();
            expect(component.isRightPanelCollapsed()).toBe(true);
            expect(localStorage.getItem(courseKey)).toBe('true');
        });

        it('remembers drag-to-collapse without overwriting the saved panel width', () => {
            fixture = TestBed.createComponent(ResizablePanelsTestComponent);
            fixture.componentInstance.storageKey = 'test-split';
            fixture.componentInstance.collapsedStateStorageKey.set(courseKey);
            fixture.detectChanges();
            const component = fixture.debugElement.query(By.directive(ResizablePanelsComponent)).componentInstance as ResizablePanelsComponent;
            component.onResizeEnd([70, 30]);
            component.onResizeEnd([95, 5]);
            fixture.detectChanges();

            expect(component.isRightPanelCollapsed()).toBe(true);
            expect(localStorage.getItem(courseKey)).toBe('true');
            expect(localStorage.getItem('test-split')).toBe('[70,30]');

            fixture.destroy();
            expect(createFixture(false, false, courseKey).isRightPanelCollapsed()).toBe(true);
        });

        it.each([false, true])('keeps the saved collapsed state %s when the panel start state changes', (isCollapsed) => {
            localStorage.setItem(courseKey, String(isCollapsed));
            const component = createFixture(!isCollapsed, false, courseKey);
            expect(component.isRightPanelCollapsed()).toBe(isCollapsed);

            fixture.componentInstance.irisStartsCollapsed.set(isCollapsed);
            fixture.detectChanges();
            fixture.componentInstance.irisStartsCollapsed.set(!isCollapsed);
            fixture.detectChanges();
            expect(component.isRightPanelCollapsed()).toBe(isCollapsed);
        });

        it('preserves the desktop preference while using the combined tabs on a narrow screen', () => {
            localStorage.setItem(courseKey, 'true');
            const component = createFixture(false, false, courseKey);
            const host = fixture.debugElement.query(By.directive(ResizablePanelsComponent)).nativeElement;
            const observer = ResizeObserverMock.instances.find((instance) => instance.observe.mock.calls.some(([target]) => target === host))!;
            observer.resize(600);
            fixture.detectChanges();
            fixture.nativeElement.querySelectorAll('[data-testid="resizable-panel-tab"]')[2].click();
            fixture.detectChanges();
            expect(component.activeSingleIndex()).toBe(2);
            expect(localStorage.getItem(courseKey)).toBe('true');

            observer.resize(1200);
            fixture.detectChanges();
            expect(component.isRightPanelCollapsed()).toBe(true);
            expect(fixture.nativeElement.querySelectorAll('[data-testid="collapsed-panel-tab"]')).toHaveLength(2);
        });

        it.each([false, true])('uses the requested start state %s when the stored value is invalid', (startsCollapsed) => {
            localStorage.setItem(courseKey, 'invalid');
            const component = createFixture(startsCollapsed, false, courseKey);

            expect(component.isRightPanelCollapsed()).toBe(startsCollapsed);
            expect(localStorage.getItem(courseKey)).toBe('invalid');
        });

        it('leaves storage untouched until the user chooses a state', () => {
            const setItem = vi.spyOn(Storage.prototype, 'setItem');
            const component = createFixture(false, false, courseKey);

            fixture.componentInstance.irisStartsCollapsed.set(true);
            fixture.detectChanges();
            expect(component.isRightPanelCollapsed()).toBe(true);
            expect(setItem).not.toHaveBeenCalled();
        });

        it('keeps changes in memory without a persistence key', () => {
            const setItem = vi.spyOn(Storage.prototype, 'setItem');
            const component = createFixture();
            component.collapseRightPanel();
            fixture.detectChanges();
            expect(component.isRightPanelCollapsed()).toBe(true);

            component.expandRightPanel();
            fixture.detectChanges();
            expect(component.isRightPanelCollapsed()).toBe(false);
            expect(setItem).not.toHaveBeenCalled();
        });

        it('still allows collapsing and expanding when browser storage is unavailable', () => {
            vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
                throw new DOMException('Storage unavailable', 'SecurityError');
            });
            vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
                throw new DOMException('Storage unavailable', 'SecurityError');
            });

            const component = createFixture(true, false, courseKey);
            expect(component.isRightPanelCollapsed()).toBe(true);
            component.expandRightPanel();
            fixture.detectChanges();
            expect(component.isRightPanelCollapsed()).toBe(false);
            component.collapseRightPanel();
            fixture.detectChanges();
            expect(component.isRightPanelCollapsed()).toBe(true);
        });
    });

    it('should observe the host element for the responsive breakpoint by default', () => {
        createFixture();
        const observedElement = fixture.debugElement.query(By.css('jhi-resizable-panels')).nativeElement;

        expect(ResizeObserverMock.instances.some((instance) => instance.observe.mock.calls.some(([target]) => target === observedElement))).toBe(true);
    });

    it('should observe the viewport for the responsive breakpoint when configured', () => {
        const document = TestBed.inject(DOCUMENT);

        createFixture(false, true);

        expect(ResizeObserverMock.instances.some((instance) => instance.observe.mock.calls.some(([target]) => target === document.documentElement))).toBe(true);
    });

    // Regression coverage for #13187: CDK drag-and-drop only auto-scrolls containers registered with the ScrollDispatcher.
    // The panel content areas scroll inside plain overflow containers, so they must be registered as cdkScrollable.
    describe('drag-and-drop auto-scroll registration', () => {
        it('registers its scrollable panel content areas with the CDK ScrollDispatcher', () => {
            const scrollDispatcher = TestBed.inject(ScrollDispatcher);
            createFixture();

            const renderedScrollables = fixture.debugElement.queryAll(By.directive(CdkScrollable));
            expect(renderedScrollables.length).toBeGreaterThan(0);

            const registered = Array.from(scrollDispatcher.scrollContainers.keys());
            renderedScrollables.forEach((scrollable) => {
                expect(registered).toContain(scrollable.injector.get(CdkScrollable));
            });
        });

        it('wraps the projected panel content in a registered scroll container so a dragged item finds an ancestor to auto-scroll', () => {
            const scrollDispatcher = TestBed.inject(ScrollDispatcher);
            createFixture();

            const projectedContent = fixture.nativeElement.querySelector('#left-marker') as HTMLElement;
            expect(projectedContent).not.toBeNull();

            const registeredContainers = Array.from(scrollDispatcher.scrollContainers.keys()).map((scrollable) => scrollable.getElementRef().nativeElement as HTMLElement);
            const ancestorScrollContainer = registeredContainers.find((element) => element.contains(projectedContent));
            expect(ancestorScrollContainer).toBeTruthy();
        });
    });

    describe('badge, notice and visibility', () => {
        const visibilityOf = (component: ResizablePanelsComponent) => component.panels().map((panel) => panel.visible());
        const overlayNotice = (): HTMLElement | null => document.querySelector('.cdk-overlay-container [data-testid="panel-notice"]');

        it('tells each panel whether its content is shown in every layout', () => {
            const component = createFixture();
            // Split, expanded: the left panel and the active right tab.
            expect(visibilityOf(component)).toEqual([true, true, false]);

            component.setActiveRight(1);
            fixture.detectChanges();
            expect(visibilityOf(component)).toEqual([true, false, true]);

            component.collapseRightPanel();
            fixture.detectChanges();
            expect(visibilityOf(component)).toEqual([true, false, false]);

            component['_isNarrow'].set(true);
            component.setActiveSingle(2);
            fixture.detectChanges();
            expect(visibilityOf(component)).toEqual([false, false, true]);
        });

        it('shows the badge on the rail with the count in the accessible name', () => {
            createFixture(true);
            fixture.componentInstance.irisBadge.set(2);
            fixture.detectChanges();

            const irisRailTab: HTMLElement = fixture.nativeElement.querySelectorAll('[data-testid="collapsed-panel-tab"]')[1];
            expect(irisRailTab.querySelector('[data-testid="panel-badge"]')?.textContent?.trim()).toBe('2');
            expect(irisRailTab.getAttribute('aria-label')).toContain('artemisApp.courseOverview.exerciseDetails.unreadCount');

            fixture.componentInstance.irisBadge.set(0);
            fixture.detectChanges();
            expect(irisRailTab.querySelector('[data-testid="panel-badge"]')).toBeNull();
        });

        it('shows the notice of a hidden panel in a bubble that opens the panel or reports its dismissal', () => {
            const component = createFixture(true);
            fixture.componentInstance.irisNotice.set([{ text: 'Here is a hint:' }, { text: 'Code block', bold: true }]);
            fixture.detectChanges();

            expect(overlayNotice()?.textContent).toContain('Here is a hint');
            expect(overlayNotice()?.querySelector('strong')?.textContent).toBe('Code block');
            expect(fixture.nativeElement.querySelector('[aria-live="polite"]').textContent).toContain('Here is a hint');

            overlayNotice()!.querySelector<HTMLButtonElement>('[data-testid="panel-notice-close"]')!.click();
            expect(fixture.componentInstance.noticeDismissCount).toBe(1);

            overlayNotice()!.querySelector<HTMLButtonElement>('[data-testid="panel-notice-text"]')!.click();
            fixture.detectChanges();
            expect(component.isRightPanelCollapsed()).toBe(false);
            expect(component.activeRightIndex()).toBe(1);
            // The panel is visible now, so its notice no longer shows even though the owner has not cleared it yet.
            expect(overlayNotice()).toBeNull();
        });

        it('opens the bubble below the tab when the right side is expanded on another tab', () => {
            createFixture();
            fixture.componentInstance.irisNotice.set([{ text: 'Here is a hint:' }, { text: 'Code block', bold: true }]);
            fixture.detectChanges();

            expect(overlayNotice()).not.toBeNull();
        });

        it.each([
            ['the rail icon when the bubble there closes', true, () => {}, 1],
            ['the rail icon when the right side collapses under the bubble of a tab', false, (component: ResizablePanelsComponent) => component.collapseRightPanel(), 1],
        ])('gives the focus back to %s while the bubble has it', async (_, startsCollapsed, act, railIndex) => {
            const component = createFixture(startsCollapsed);
            fixture.componentInstance.irisNotice.set([{ text: 'Here is a hint' }]);
            fixture.detectChanges();
            overlayNotice()!.querySelector<HTMLButtonElement>('[data-testid="panel-notice-close"]')!.focus();

            act(component);
            fixture.componentInstance.irisNotice.set(undefined);
            fixture.detectChanges();
            await fixture.whenStable();

            expect(document.activeElement).toBe(fixture.nativeElement.querySelectorAll('[data-testid="collapsed-panel-tab"]')[railIndex]);
        });

        it('leaves the focus alone when it moved out of the bubble before the bubble closed', async () => {
            createFixture(true);
            fixture.componentInstance.irisNotice.set([{ text: 'Here is a hint' }]);
            fixture.detectChanges();
            overlayNotice()!.querySelector<HTMLButtonElement>('[data-testid="panel-notice-close"]')!.focus();
            const outside = document.createElement('button');
            document.body.appendChild(outside);
            outside.focus();

            fixture.componentInstance.irisNotice.set(undefined);
            fixture.detectChanges();
            await fixture.whenStable();

            expect(document.activeElement).toBe(outside);
            outside.remove();
        });

        it('gives the focus to the panel tab of the combined layout when the layout narrows while the bubble has it', async () => {
            createFixture(true);
            fixture.componentInstance.irisNotice.set([{ text: 'Here is a hint' }]);
            fixture.detectChanges();
            overlayNotice()!.querySelector<HTMLButtonElement>('[data-testid="panel-notice-close"]')!.focus();

            const host = fixture.debugElement.query(By.directive(ResizablePanelsComponent)).nativeElement;
            ResizeObserverMock.instances.find((instance) => instance.observe.mock.calls.some(([target]) => target === host))!.resize(600);
            fixture.detectChanges();
            await fixture.whenStable();

            expect(overlayNotice()).toBeNull();
            expect(document.activeElement).toBe(fixture.nativeElement.querySelectorAll('[role="tab"]')[2]);
        });
    });
});
