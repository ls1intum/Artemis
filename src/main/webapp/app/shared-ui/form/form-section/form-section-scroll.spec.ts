import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { FormFoldComponent } from 'app/shared-ui/form/form-section/form-fold.component';
import { getReadingPosition, scrollToFormField, scrollToFormSection } from 'app/shared-ui/form/form-section/form-section-scroll';

@Component({
    template: `<div class="page-scroll-layout__content">
        <jhi-form-fold titleKey="some.fold"><input id="field_x" /></jhi-form-fold>
    </div>`,
    imports: [FormFoldComponent],
})
class ClosedFoldComponent {}

describe('getReadingPosition', () => {
    // Sections of 300, 700, 200, 300 and 500px, of which 800px are visible, so the page scrolls by up to 1200px.
    const tops = [0, 300, 1000, 1200, 1500];
    const page = { clientHeight: 800, scrollHeight: 2000 };
    const positionAt = (scrollTop: number, sectionTops = tops) => getReadingPosition(sectionTops, { ...page, scrollTop });

    it('counts the sections that passed the top and the part of the current one', () => {
        expect(positionAt(0)).toBe(0);
        expect(positionAt(150)).toBe(0.5);
        expect(positionAt(300)).toBe(1);
    });

    it('reads faster near the end, where the last sections cannot reach the top', () => {
        // The third section starts at 1000px, but 1000px are left to read then with 200px to scroll, so it is read from 867px.
        expect(positionAt(860)).toBeLessThan(2);
        expect(positionAt(867)).toBeCloseTo(2, 1);
    });

    it('is through with all sections at the end of the page', () => expect(positionAt(1200)).toBe(5));

    it('starts a section although the browser stops a fraction of a pixel before it', () => expect(positionAt(299.5)).toBe(1));

    it('assigns what is above the first section to it', () => expect(positionAt(150, [100, 300])).toBe(0.5));

    it('reads the sections one after another without a jump, also those that cannot reach the top', () => {
        const positions = Array.from({ length: 1201 }, (_, scrollTop) => positionAt(scrollTop));
        const steps = positions.slice(1).map((position, index) => position - positions[index]);
        expect(Math.min(...steps)).toBeGreaterThanOrEqual(0);
        // The shortest section has 200px and is read three times as fast at most. One pixel is the tolerance at its start.
        expect(Math.max(...steps)).toBeLessThan((3 / 200) * 2.1);
    });

    it('spreads the sections evenly over a page that scrolls only a little', () => {
        expect(getReadingPosition([0, 500], { clientHeight: 900, scrollHeight: 1000, scrollTop: 50 })).toBe(1);
    });

    it('is at the start of a page that is too short to scroll or has no sections', () => {
        expect(getReadingPosition([0, 200], { clientHeight: 800, scrollHeight: 800, scrollTop: 0 })).toBe(0);
        expect(positionAt(100, [])).toBe(0);
        // Here the tolerance of one pixel is as long as the whole way to scroll.
        expect(getReadingPosition([0, 300], { clientHeight: 999, scrollHeight: 1000, scrollTop: 0 })).toBe(0);
    });
});

describe('scrollToFormSection', () => {
    afterEach(() => {
        document.body.replaceChildren();
        vi.restoreAllMocks();
    });

    function renderSection(parent: Element) {
        const section = document.createElement('section');
        const heading = document.createElement('h3');
        heading.id = 'some.section';
        heading.tabIndex = -1;
        section.append(heading);
        parent.append(section);
        vi.spyOn(section, 'getBoundingClientRect').mockReturnValue({ top: 500 } as DOMRect);
        vi.spyOn(heading, 'getBoundingClientRect').mockReturnValue({ top: 520 } as DOMRect);
        return { section, heading, focus: vi.spyOn(heading, 'focus') };
    }

    it('aligns the panel of the section with the top of the scroll area and focuses its heading', () => {
        // The navigation bar lies above the scroll area, so its height must not move the section down.
        const navbar = document.createElement('jhi-navbar');
        vi.spyOn(navbar, 'getBoundingClientRect').mockReturnValue({ height: 68 } as DOMRect);
        const content = document.createElement('div');
        content.className = 'page-scroll-layout__content';
        content.scrollTop = 40;
        content.scrollTo = vi.fn();
        vi.spyOn(content, 'getBoundingClientRect').mockReturnValue({ top: 100 } as DOMRect);
        document.body.append(navbar, content);
        const { heading, focus } = renderSection(content);

        scrollToFormSection('some.section');

        expect(content.scrollTo).toHaveBeenCalledExactlyOnceWith({ top: 440, behavior: 'smooth' });
        expect(focus).toHaveBeenCalledExactlyOnceWith({ preventScroll: true });
        expect(document.activeElement).toBe(heading);
    });

    it('jumps instead of scrolling smoothly for users who prefer less motion', () => {
        vi.stubGlobal('matchMedia', (query: string) => ({ matches: query === '(prefers-reduced-motion: reduce)' }));
        const { section } = renderSection(document.body);
        section.scrollIntoView = vi.fn();
        scrollToFormSection('some.section');
        expect(section.scrollIntoView).toHaveBeenCalledExactlyOnceWith({ behavior: 'instant', block: 'start', inline: 'nearest' });
        vi.unstubAllGlobals();
    });

    it('scrolls the section into view when the page has no scroll area', () => {
        const { section, heading } = renderSection(document.body);
        section.scrollIntoView = vi.fn();
        scrollToFormSection('some.section');
        expect(section.scrollIntoView).toHaveBeenCalledOnce();
        expect(document.activeElement).toBe(heading);
    });

    it('ignores a section that is not in the page', () => expect(() => scrollToFormSection('missing')).not.toThrow());
});

describe('scrollToFormField', () => {
    afterEach(() => {
        document.body.replaceChildren();
        vi.restoreAllMocks();
    });

    async function renderClosedFold() {
        TestBed.configureTestingModule({ imports: [ClosedFoldComponent], providers: [{ provide: TranslateService, useClass: MockTranslateService }] });
        const fixture = TestBed.createComponent(ClosedFoldComponent);
        await fixture.whenStable();
        const query = <T extends HTMLElement>(selector: string) => fixture.nativeElement.querySelector(selector) as T;
        const content = query('.page-scroll-layout__content');
        content.scrollTo = vi.fn();
        return { content, trigger: query('button'), region: query('.tumaet-ui-accordion-region'), field: query('#field_x') };
    }

    it('opens a closed fold before it focuses the field', async () => {
        const { trigger } = await renderClosedFold();
        expect(trigger.getAttribute('aria-expanded')).toBe('false');

        expect(scrollToFormField('field_x')).toBe(true);
        await vi.waitFor(() => expect(document.activeElement?.id).toBe('field_x'));

        expect(trigger.getAttribute('aria-expanded')).toBe('true');
    });

    it('waits for the fold to finish opening, so that the field is where it stays', async () => {
        const { content, region } = await renderClosedFold();
        let finishOpening = () => {};
        const finished = new Promise<void>((resolve) => (finishOpening = resolve));
        region.getAnimations = vi.fn(() => [{ finished }] as unknown as Animation[]);

        scrollToFormField('field_x');
        await vi.waitFor(() => expect(region.getAnimations).toHaveBeenCalled());
        expect(content.scrollTo).not.toHaveBeenCalled();

        finishOpening();
        await vi.waitFor(() => expect(content.scrollTo).toHaveBeenCalledOnce());
        expect(document.activeElement?.id).toBe('field_x');
    });

    it('also waits for a fold that something else has just opened, and focuses as the caller wants', async () => {
        const { trigger, region } = await renderClosedFold();
        trigger.click();
        await vi.waitFor(() => expect(trigger.getAttribute('aria-expanded')).toBe('true'));
        let finishOpening = () => {};
        const finished = new Promise<void>((resolve) => (finishOpening = resolve));
        region.getAnimations = () => [{ finished }] as unknown as Animation[];
        const focus = vi.fn();

        scrollToFormField('field_x', focus);
        await new Promise((resolve) => requestAnimationFrame(resolve));
        expect(focus).not.toHaveBeenCalled();
        expect(trigger.getAttribute('aria-expanded')).toBe('true');

        finishOpening();
        await vi.waitFor(() => expect(focus).toHaveBeenCalledOnce());
    });

    it('leaves an open fold open', async () => {
        const { trigger } = await renderClosedFold();
        trigger.click();
        await vi.waitFor(() => expect(trigger.getAttribute('aria-expanded')).toBe('true'));

        scrollToFormField('field_x');

        expect(document.activeElement?.id).toBe('field_x');
        expect(trigger.getAttribute('aria-expanded')).toBe('true');
    });

    it.each(['<textarea></textarea>', '<div class="native-edit-context" tabindex="0"></div>'])('focuses the text area of a Markdown editor: %s', (textArea) => {
        document.body.innerHTML = `<div id="field_x"><button></button><div class="monaco-editor">${textArea}</div></div>`;
        const field = document.getElementById('field_x')!;
        field.scrollIntoView = vi.fn();

        expect(scrollToFormField('field_x')).toBe(true);

        expect(document.activeElement).toBe(field.querySelector('.monaco-editor')!.firstElementChild);
        expect(field.scrollIntoView).toHaveBeenCalledOnce();
    });

    it('scrolls the field to the middle of the scroll area', () => {
        const content = document.createElement('div');
        content.className = 'page-scroll-layout__content';
        content.innerHTML = '<input id="field_x" />';
        document.body.append(content);
        const field = content.querySelector('input')!;
        content.scrollTop = 40;
        content.scrollTo = vi.fn();
        vi.spyOn(content, 'getBoundingClientRect').mockReturnValue({ top: 100, height: 600 } as DOMRect);
        vi.spyOn(field, 'getBoundingClientRect').mockReturnValue({ top: 900, height: 40 } as DOMRect);
        const focus = vi.spyOn(field, 'focus');

        expect(scrollToFormField('field_x')).toBe(true);

        // 840px below the start of the content, minus the 280px that are above a field in the middle
        expect(content.scrollTo).toHaveBeenCalledExactlyOnceWith({ top: 560, behavior: 'smooth' });
        expect(focus).toHaveBeenCalledExactlyOnceWith({ preventScroll: true });
    });

    it('scrolls the field into view when the page has no scroll area', () => {
        document.body.innerHTML = '<input id="field_x" />';
        const field = document.getElementById('field_x')!;
        field.scrollIntoView = vi.fn();
        expect(scrollToFormField('field_x')).toBe(true);
        expect(field.scrollIntoView).toHaveBeenCalledExactlyOnceWith({ behavior: 'smooth', block: 'center', inline: 'nearest' });
        expect(document.activeElement).toBe(field);
    });

    it('reports a field that is not in the page', () => expect(scrollToFormField('missing')).toBe(false));
});
