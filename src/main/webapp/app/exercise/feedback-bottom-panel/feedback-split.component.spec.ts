import { Component, input } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TumAetUiSplitterComponent } from '@tumaet/ui-angular/splitter';
import { FeedbackSplitComponent } from 'app/exercise/feedback-bottom-panel/feedback-split.component';
import { BreakpointObserver } from '@angular/cdk/layout';
import { of } from 'rxjs';

const STORAGE_KEY = 'feedback-split-spec';

@Component({
    imports: [FeedbackSplitComponent],
    template: `
        <ng-template #panel><div data-testid="bottom">Panel</div></ng-template>
        <jhi-feedback-split
            [storageKey]="storageKey"
            [hasBottom]="hasBottom()"
            [bottomTemplate]="panel"
            [expanded]="expanded()"
            (collapseRequested)="collapseRequests = collapseRequests + 1"
            [collapseSnapPercent]="snapPercent()"
            [stackOnNarrowScreens]="stackOnNarrowScreens()"
        >
            <div feedbackSplitTop data-testid="top">Content</div>
        </jhi-feedback-split>
    `,
})
class HostComponent {
    readonly storageKey = STORAGE_KEY;
    readonly hasBottom = input(true);
    readonly expanded = input(true);
    readonly snapPercent = input(15);
    readonly stackOnNarrowScreens = input(true);
    collapseRequests = 0;
}

describe('FeedbackSplitComponent', () => {
    let fixture: ComponentFixture<HostComponent>;

    const create = (inputs: { hasBottom?: boolean; expanded?: boolean; stackOnNarrowScreens?: boolean } = {}) => {
        fixture = TestBed.createComponent(HostComponent);
        Object.entries(inputs).forEach(([name, value]) => fixture.componentRef.setInput(name, value));
        fixture.detectChanges();
    };
    const splitter = () => fixture.debugElement.query(By.directive(TumAetUiSplitterComponent));
    const sizes = () => splitter().componentInstance.panelSizes();
    const dragTo = (dragged: number[]) => {
        splitter().triggerEventHandler('resizeEnd', dragged);
        fixture.detectChanges();
    };
    const split = (): HTMLElement | null => fixture.nativeElement.querySelector('[data-testid="feedback-split"]');
    const top = (): HTMLElement | null => fixture.nativeElement.querySelector('[data-testid="top"]');
    const bottom = (): HTMLElement | null => fixture.nativeElement.querySelector('[data-testid="bottom"]');

    beforeEach(async () => {
        localStorage.removeItem(STORAGE_KEY);
        await TestBed.configureTestingModule({ imports: [HostComponent] }).compileComponents();
    });

    afterEach(() => localStorage.removeItem(STORAGE_KEY));

    it('should divide the content from the panel with a vertical splitter', () => {
        create();

        expect(split()).not.toBeNull();
        expect(splitter().componentInstance.layout()).toBe('vertical');
        expect(top()).not.toBeNull();
        expect(bottom()).not.toBeNull();
        expect(split()!.contains(top())).toBe(true);
        expect(split()!.contains(bottom())).toBe(true);
    });

    it('should show only the content, without a splitter, when there is no panel', () => {
        create({ hasBottom: false });

        expect(split()).toBeNull();
        expect(top()).not.toBeNull();
        expect(bottom()).toBeNull();
    });

    it('should start the content and the panel at the default split', () => {
        create();

        expect(sizes()).toEqual([68, 32]);
        expect(splitter().componentInstance.collapsedSecondSize()).toBeUndefined();
    });

    it('should keep only the header of a collapsed panel, and mark it so the line is hidden', () => {
        create({ expanded: false });

        expect(splitter().componentInstance.collapsedSecondSize()).toBe('auto');
        expect(split()!.classList).toContain('feedback-split--collapsed');
    });

    it('should open a collapsed panel at the height the user had dragged it to', () => {
        create();
        dragTo([55, 45]);

        fixture.componentRef.setInput('expanded', false);
        fixture.detectChanges();
        fixture.componentRef.setInput('expanded', true);
        fixture.detectChanges();

        expect(splitter().componentInstance.collapsedSecondSize()).toBeUndefined();
        expect(sizes()).toEqual([55, 45]);
        expect(JSON.parse(localStorage.getItem(STORAGE_KEY)!)).toEqual([55, 45]);
    });

    it('should ask for the panel to collapse when it is dragged down to its smallest size', () => {
        create();
        dragTo([92, 8]);

        expect(fixture.componentInstance.collapseRequests).toBe(1);
    });

    it('should stack the content above the panel, without a splitter, on a narrow screen', () => {
        TestBed.overrideProvider(BreakpointObserver, { useValue: { observe: () => of({ matches: true, breakpoints: {} }) } });
        create();

        expect(split()).toBeNull();
        expect(top()).not.toBeNull();
        expect(bottom()).not.toBeNull();
        expect(top()!.compareDocumentPosition(bottom()!) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
        expect(fixture.nativeElement.querySelector('jhi-feedback-split').classList).toContain('feedback-split--stacked');
    });

    it('should keep the splitter on a narrow screen when the page gives the split a fixed height there', () => {
        TestBed.overrideProvider(BreakpointObserver, { useValue: { observe: () => of({ matches: true, breakpoints: {} }) } });
        create({ stackOnNarrowScreens: false });

        expect(split()).not.toBeNull();
        expect(fixture.nativeElement.querySelector('jhi-feedback-split').classList).not.toContain('feedback-split--stacked');
    });

    it('should not ask for the panel to collapse while it is dragged to a usable height', () => {
        create();
        dragTo([80, 20]);

        expect(fixture.componentInstance.collapseRequests).toBe(0);
    });

    it('should reopen a panel that was dragged shut at the height it had before the drag, also after a reload', () => {
        create();
        dragTo([55, 45]);
        const beforeSnap = sizes();
        dragTo([92, 8]);

        // A new array, so the splitter leaves the dragged sliver and goes back to the remembered split
        expect(sizes()).toEqual([55, 45]);
        expect(sizes()).not.toBe(beforeSnap);
        expect(JSON.parse(localStorage.getItem(STORAGE_KEY)!)).toEqual([55, 45]);
    });

    it('should use the split saved from an earlier visit', () => {
        localStorage.setItem(STORAGE_KEY, JSON.stringify([40, 60]));
        create();

        expect(sizes()).toEqual([40, 60]);
    });

    it('should ignore a saved split that is not a usable one', () => {
        localStorage.setItem(STORAGE_KEY, 'not json');
        create();
        expect(sizes()).toEqual([68, 32]);

        fixture.destroy();
        localStorage.setItem(STORAGE_KEY, JSON.stringify([50, 0]));
        create();
        expect(sizes()).toEqual([68, 32]);
    });

    it('should only limit the height, and never ask for a collapse, when dragging it shut is off', () => {
        create();
        fixture.componentRef.setInput('snapPercent', 0);
        fixture.detectChanges();
        dragTo([92, 8]);

        expect(fixture.componentInstance.collapseRequests).toBe(0);
        expect(sizes()).toEqual([92, 8]);
    });
});
