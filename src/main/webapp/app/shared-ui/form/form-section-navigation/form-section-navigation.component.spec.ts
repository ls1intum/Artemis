import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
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

/** Every section is 400px high; the scroll area shows 600px and starts 100px below the top of the window. */
const SECTION_HEIGHT = 400;
const VISIBLE_HEIGHT = 600;
const CONTENT_TOP = 100;

describe('FormSectionNavigationComponent', () => {
    let fixture: ComponentFixture<HostComponent>;
    let content: HTMLElement;

    beforeEach(async () => {
        TestBed.configureTestingModule({ imports: [HostComponent], providers: [{ provide: TranslateService, useClass: MockTranslateService }] });
        fixture = TestBed.createComponent(HostComponent);
        // jsdom has no "scrollend", so it would be treated like a browser that does not report the end of scrolling.
        vi.stubGlobal('onscrollend', null);
        vi.spyOn(Element.prototype, 'getBoundingClientRect').mockImplementation(function (this: Element) {
            const page = this.parentElement?.closest('.page-scroll-layout__content');
            return { top: page ? CONTENT_TOP + Array.from(page.children).indexOf(this) * SECTION_HEIGHT - page.scrollTop : CONTENT_TOP } as DOMRect;
        });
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
    const query = (testId: string) => queryAll(testId)[0];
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
        expect(queryAll('form-section-link').map((link) => link.querySelectorAll('fa-icon').length)).toEqual([1, 1, 0, 1]);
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
        content.dispatchEvent(new Event('wheel'));
        scrollContentToEnd();
        expect(queryAll('form-section-link')[3].getAttribute('aria-current')).toBe('true');
    });

    it('ignores input until the page has finished scrolling to the clicked section', () => {
        queryAll('form-section-link')[2].click();
        scrollContentTo(100);
        content.dispatchEvent(new Event('wheel'));
        scrollContentToEnd();
        expect(current()).toEqual([2]);
    });

    it('follows the page again when the clicked section was already in place', () => {
        scrollContentToEnd();
        content.dispatchEvent(new Event('scrollend'));
        queryAll('form-section-link')[2].click();
        expect(current()).toEqual([2]);
        // No "scroll" and no "scrollend", because the page cannot scroll further.
        content.dispatchEvent(new Event('wheel'));
        scrollContentTo(0);
        expect(current()).toEqual([0]);
    });

    it.each(['pointerdown', 'keydown'])('keeps the clicked section highlighted while it is edited after a %s', (input) => {
        queryAll('form-section-link')[2].click();
        scrollContentToEnd();
        content.dispatchEvent(new Event('scrollend'));
        content.dispatchEvent(new Event(input));
        fixture.componentInstance.sections.update((sections) => sections.map(({ title, valid }) => ({ title, valid: title === 'c' ? !valid : valid })));
        expect(current()).toEqual([2]);
        expect(queryAll('form-section-link')[2].textContent).toContain('artemisApp.exercise.form.navigation.needsAttention');
        scrollContentToEnd();
        expect(current()).toEqual([3]);
    });

    it('follows sections that appear and disappear', () => {
        scrollContentTo(SECTION_HEIGHT);
        fixture.componentInstance.sections.update((sections) => sections.filter((section) => section.title !== 'b'));
        fixture.detectChanges();
        expect(current()).toEqual([1]);
        expect(query('form-section-link').textContent).toContain('a');
    });

    it('leaves a clicked section that disappears', () => {
        queryAll('form-section-link')[3].click();
        fixture.componentInstance.sections.update((sections) => sections.slice(0, 3));
        fixture.detectChanges();
        expect(current()).toEqual([0]);
    });

    it('shows the current section and the number of sections to fix on the button', async () => {
        expect(query('form-section-menu').textContent).toContain('a');
        expect(query('form-section-menu').textContent).toContain('artemisApp.exercise.form.navigation.position');
        expect(query('form-section-menu').textContent).toContain('artemisApp.exercise.form.navigation.toFix');
        fixture.componentInstance.sections.set([{ title: 'a', valid: true }]);
        await fixture.whenStable();
        expect(query('form-section-menu').textContent).not.toContain('artemisApp.exercise.form.navigation.toFix');
    });

    it('opens the list from the button and closes it after a choice', () => {
        query('form-section-menu').click();
        expect(query('form-section-menu').getAttribute('aria-expanded')).toBe('true');
        queryAll('form-section-link')[1].click();
        expect(query('form-section-menu').getAttribute('aria-expanded')).toBe('false');
    });

    it('closes the list with Escape and with a click beside it', () => {
        query('form-section-menu').click();
        queryAll('form-section-link')[1].dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
        expect(query('form-section-menu').getAttribute('aria-expanded')).toBe('false');
        expect(document.activeElement).toBe(query('form-section-menu'));
        query('form-section-menu').click();
        expect(query('form-section-menu').getAttribute('aria-expanded')).toBe('true');
        content.click();
        expect(query('form-section-menu').getAttribute('aria-expanded')).toBe('false');
    });

    it('stops listening when it is destroyed', () => {
        const added = vi.spyOn(content, 'addEventListener');
        const removed = vi.spyOn(content, 'removeEventListener');
        fixture.destroy();
        expect(added).not.toHaveBeenCalled();
        expect(removed.mock.calls.map(([type]) => type).sort()).toEqual(['keydown', 'pointerdown', 'scroll', 'scrollend', 'touchmove', 'wheel']);
    });
});
