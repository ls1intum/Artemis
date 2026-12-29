import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { FormSectionNavigationComponent } from 'app/shared-ui/form/form-section-navigation/form-section-navigation.component';
import { FormSectionStatus } from 'app/shared-ui/form/form-section/form-section-status';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

@Component({
    template: `
        <div class="form-page">
            <jhi-form-section-navigation [sections]="sections()" />
            <div class="page-scroll-layout__content">
                @for (section of sections(); track section.title) {
                    <h3 [id]="section.title" tabindex="-1"></h3>
                }
            </div>
        </div>
    `,
    imports: [FormSectionNavigationComponent],
})
class HostComponent {
    readonly sections = signal<FormSectionStatus[]>([
        { title: 'a', valid: true },
        { title: 'b', valid: false },
        { title: 'c', valid: true, empty: true },
        { title: 'd', valid: true },
    ]);
}

/** Every section is 400px high; the scroll area shows 600px and starts 100px below the top of the window, so it scrolls by up to 1000px. */
const SECTION_HEIGHT = 400;
const VISIBLE_HEIGHT = 600;
const CONTENT_TOP = 100;

describe('FormSectionNavigationComponent', () => {
    let fixture: ComponentFixture<HostComponent>;
    let content: HTMLElement;
    /** Tells the component that the browser changed the size of something it watches. */
    let resize: () => void;
    let observed: Element[];

    beforeEach(async () => {
        TestBed.configureTestingModule({ imports: [HostComponent], providers: [{ provide: TranslateService, useClass: MockTranslateService }] });
        // jsdom has no "scrollend", so it would be treated like a browser that does not report the end of scrolling.
        vi.stubGlobal('onscrollend', null);
        observed = [];
        vi.stubGlobal(
            'ResizeObserver',
            class {
                constructor(callback: () => void) {
                    resize = callback;
                }
                observe = (element: Element) => observed.push(element);
                disconnect = () => (observed = []);
            },
        );
        vi.spyOn(Element.prototype, 'getBoundingClientRect').mockImplementation(function (this: Element) {
            const page = this.parentElement?.closest('.page-scroll-layout__content');
            return { top: page ? CONTENT_TOP + Array.from(page.children).indexOf(this) * SECTION_HEIGHT - page.scrollTop : CONTENT_TOP } as DOMRect;
        });
        fixture = TestBed.createComponent(HostComponent);
        fixture.detectChanges();
        content = fixture.nativeElement.querySelector('.page-scroll-layout__content');
        content.scrollTo = vi.fn();
        Object.defineProperty(content, 'clientHeight', { value: VISIBLE_HEIGHT });
        Object.defineProperty(content, 'scrollHeight', { configurable: true, get: () => content.children.length * SECTION_HEIGHT });
        await fixture.whenStable();
    });

    afterEach(() => {
        vi.restoreAllMocks();
        vi.unstubAllGlobals();
    });

    const queryAll = (testId: string): HTMLElement[] => {
        fixture.detectChanges();
        return Array.from(fixture.nativeElement.querySelectorAll(`[data-testid="${testId}"]`));
    };
    const bar = (): HTMLElement => fixture.nativeElement.querySelector('.form-section-list');
    /** How much of the line below each section is filled, as the stylesheet calculates it. */
    const filled = () => {
        const position = Number(queryAll('form-section-link')[0].closest('ul')!.style.getPropertyValue('--position'));
        return queryAll('form-section-link').map((link) => Math.min(Math.max(position - Number(link.closest('li')!.style.getPropertyValue('--index')), 0), 1));
    };
    const current = () => queryAll('form-section-link').flatMap((link, index) => (link.getAttribute('aria-current') === 'true' ? [index] : []));
    const scrollContentTo = (top: number) => {
        content.scrollTop = top;
        content.dispatchEvent(new Event('scroll'));
    };
    const scrollContentToEnd = () => scrollContentTo(content.scrollHeight - VISIBLE_HEIGHT);

    it('says which sections need attention', () => {
        const links = queryAll('form-section-link');
        expect(links[0].textContent).toContain('artemisApp.exercise.form.navigation.complete');
        expect(links[1].textContent).toContain('artemisApp.exercise.form.navigation.needsAttention');
        expect(links[2].textContent).toContain('artemisApp.exercise.form.navigation.empty');
    });

    it('shows a sign for complete and invalid sections only', () => {
        expect(queryAll('form-section-link').map((link) => link.querySelectorAll('.form-section-link-status fa-icon').length)).toEqual([1, 1, 0, 1]);
    });

    it('highlights the section that is being read', () => {
        expect(current()).toEqual([0]);
        scrollContentTo(SECTION_HEIGHT);
        expect(current()).toEqual([1]);
        scrollContentToEnd();
        expect(current()).toEqual([3]);
    });

    it('highlights the first section of a page that is too short to scroll', () => {
        Object.defineProperty(content, 'scrollHeight', { value: VISIBLE_HEIGHT });
        content.dispatchEvent(new Event('scroll'));
        expect(current()).toEqual([0]);
        expect(filled()).toEqual([0, 0, 0, 0]);
    });

    it('fills the line of a section in step with the scroll position', () => {
        expect(filled()).toEqual([0, 0, 0, 0]);
        scrollContentTo(SECTION_HEIGHT / 4);
        expect(filled()).toEqual([0.25, 0, 0, 0]);
        scrollContentTo(SECTION_HEIGHT);
        expect(filled()).toEqual([1, 0, 0, 0]);
        // Near the end the lines fill faster, because the last sections cannot reach the top.
        scrollContentTo(SECTION_HEIGHT * 1.5);
        expect(filled()).toEqual([1, expect.closeTo(0.6), 0, 0]);
        scrollContentToEnd();
        expect(filled()).toEqual([1, 1, 1, 1]);
    });

    it('fills the line again when the height of a section changes', () => {
        scrollContentTo(SECTION_HEIGHT / 2);
        expect(filled()[0]).toBe(0.5);
        expect(observed).toEqual(expect.arrayContaining([bar(), content, document.getElementById('a')]));
        vi.mocked(Element.prototype.getBoundingClientRect).mockImplementation(function (this: Element) {
            return { top: this.id ? CONTENT_TOP + Array.from(content.children).indexOf(this) * 800 - content.scrollTop : CONTENT_TOP } as DOMRect;
        });
        Object.defineProperty(content, 'scrollHeight', { value: 3200 });
        resize();
        expect(filled()[0]).toBe(0.25);
    });

    it('shows the icons only, with the titles as tooltips, while the titles do not fit', () => {
        const tooltips = () => fixture.debugElement.queryAll(By.directive(TumAetUiTooltipDirective)).map((element) => element.injector.get(TumAetUiTooltipDirective).content());
        const width = vi.spyOn(bar(), 'scrollWidth', 'get').mockReturnValue(500);
        vi.spyOn(bar(), 'clientWidth', 'get').mockReturnValue(400);
        resize();
        fixture.detectChanges();
        expect(bar().classList).toContain('icons-only');
        expect(tooltips()).toEqual(['a', 'b', 'c', 'd']);
        // The title stays in the page as the name of the button.
        expect(queryAll('form-section-link')[1].textContent).toContain('b');
        width.mockReturnValue(400);
        resize();
        fixture.detectChanges();
        expect(bar().classList).not.toContain('icons-only');
        expect(tooltips()).toEqual([undefined, undefined, undefined, undefined]);
    });

    it('scrolls to a clicked section and moves the focus there', () => {
        queryAll('form-section-link')[1].click();
        expect(content.scrollTo).toHaveBeenCalledExactlyOnceWith({ top: SECTION_HEIGHT, behavior: 'smooth' });
        expect(document.activeElement?.id).toBe('b');
    });

    it('keeps a clicked section highlighted while the page scrolls to its end', () => {
        queryAll('form-section-link')[2].click();
        scrollContentToEnd(); // dispatches "scroll" with atEnd geometry
        expect(queryAll('form-section-link')[2].getAttribute('aria-current')).toBe('true');
        content.dispatchEvent(new Event('scrollend'));
        content.dispatchEvent(new Event('wheel', { bubbles: true }));
        scrollContentToEnd();
        expect(queryAll('form-section-link')[3].getAttribute('aria-current')).toBe('true');
    });

    it('ignores input until the page has finished scrolling to the clicked section', () => {
        queryAll('form-section-link')[2].click();
        scrollContentTo(100);
        content.dispatchEvent(new Event('wheel', { bubbles: true }));
        scrollContentToEnd();
        expect(current()).toEqual([2]);
    });

    it('follows the page again when the clicked section was already in place', () => {
        scrollContentToEnd();
        content.dispatchEvent(new Event('scrollend'));
        queryAll('form-section-link')[2].click();
        expect(current()).toEqual([2]);
        // No "scroll" and no "scrollend", because the page cannot scroll further.
        content.dispatchEvent(new Event('wheel', { bubbles: true }));
        scrollContentTo(0);
        expect(current()).toEqual([0]);
    });

    it.each(['pointerdown', 'keydown'])('keeps the clicked section highlighted while it is edited after a %s', (input) => {
        queryAll('form-section-link')[2].click();
        scrollContentToEnd();
        content.dispatchEvent(new Event('scrollend'));
        content.dispatchEvent(new Event(input, { bubbles: true }));
        fixture.componentInstance.sections.update((sections) => sections.map(({ title, valid }) => ({ title, valid: title === 'c' ? !valid : valid })));
        expect(current()).toEqual([2]);
        expect(queryAll('form-section-link')[2].textContent).toContain('artemisApp.exercise.form.navigation.needsAttention');
        scrollContentToEnd();
        expect(current()).toEqual([3]);
    });

    it('leaves the clicked section when something outside of the form scrolls the page, such as the footer', () => {
        queryAll('form-section-link')[0].click();
        document.body.dispatchEvent(new Event('pointerdown', { bubbles: true }));
        scrollContentToEnd();
        expect(current()).toEqual([3]);
    });

    it('follows sections that appear and disappear', () => {
        scrollContentTo(SECTION_HEIGHT);
        fixture.componentInstance.sections.update((sections) => sections.filter((section) => section.title !== 'b'));
        fixture.detectChanges();
        expect(current()).toEqual([1]);
        expect(queryAll('form-section-link')[0].textContent).toContain('a');
    });

    it('leaves a clicked section that disappears', () => {
        queryAll('form-section-link')[3].click();
        fixture.componentInstance.sections.update((sections) => sections.slice(0, 3));
        fixture.detectChanges();
        expect(current()).toEqual([0]);
    });

    it('stops listening when it is destroyed', () => {
        const removed = [content, document].map((target) => vi.spyOn(target, 'removeEventListener'));
        fixture.destroy();
        const types = removed.map((spy) => spy.mock.calls.map(([type]) => type as string));
        expect(types[0].sort()).toEqual(['scroll', 'scrollend']);
        expect(types[1]).toEqual(expect.arrayContaining(['keydown', 'pointerdown', 'touchmove', 'wheel']));
        expect(observed).toEqual([]);
    });
});
