import { Locator, Page, expect, test } from '@playwright/test';
import { expectHeight, expectNoHorizontalOverflow, expectNoHorizontalScrollAround, expectNoOverlap, measure } from './layout';
import { ExerciseFormPage } from './pageobjects/exercises/ExerciseFormPage';

/** A laptop, where the section navigation is a panel beside the form, and a tablet and a phone, where it is a button above it. */
const FORM_WIDTHS = [1440, 820, 390];

/**
 * Checks what the forms of all exercise types have in common: the title and the mode switch share one line, nothing scrolls sideways,
 * the navigation leads to a section, and the controls are compact.
 * @param page the page with the open form
 * @param title the title of the form in the title bar
 */
export async function expectExerciseFormLayout(page: Page, title: Locator): Promise<void> {
    const form = new ExerciseFormPage(page);
    for (const width of FORM_WIDTHS) {
        await test.step(`Exercise form at ${width}px`, async () => {
            await page.setViewportSize({ width, height: 900 });
            await expect
                .poll(
                    async () => {
                        const modeSwitch = await measure(form.modeSwitch, { name: 'mode switch' });
                        const heading = await measure(title, { name: 'title of the form' });
                        return Math.abs(modeSwitch.top + modeSwitch.height / 2 - (heading.top + heading.height / 2));
                    },
                    { message: `the title and the mode switch are on one line at ${width}px` },
                )
                .toBeLessThan(4);
            // On a phone the fields are higher, because their font is larger.
            if (width === 1440) {
                await expectHeight(page.locator('#field_title'), 34, { name: 'title field', tolerance: 1 });
                await expectHeight(form.segmentedControl, 30, { name: 'segmented control', tolerance: 1 });
            }
            await expectNoOverlap([title, form.modeSwitch], { name: 'the title and the mode switch' });

            await form.openSection('Grading');
            await form.expectSectionInView('Grading');
            // The form scrolls in a container of its own, so a form that is too wide does not widen the document.
            await expectNoHorizontalOverflow(page, [], { name: 'exercise form' });
            await expectNoHorizontalScrollAround(form.getSectionHeading('Grading'), { name: 'the sections of the form' });

            // Back to the start, so that the next width has to scroll again.
            await form.openSection('General');
            await form.expectSectionInView('General');
        });
    }
}
