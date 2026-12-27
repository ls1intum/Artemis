import { expect, test } from '@playwright/test';

const reference = 'https://ls1intum.github.io/tum-aet-ui-angular/';

// The component reference is published from the repository of the kit. These tests check the links and redirects of this site, not the
// reference itself, so a stand-in answers for the external host.
test.beforeEach(async ({ context }) => {
    await context.route(`${reference}**`, (route) => route.fulfill({ contentType: 'text/html', body: '<!DOCTYPE html><title>TUM AET UI</title>' }));
});

test('connects the development guide with the component reference of the kit', async ({ page }) => {
    await page.goto('./developer/intro');
    await page.getByRole('main').getByRole('link', { name: 'Coding and Design Guidelines' }).click();
    await expect(page.getByRole('heading', { level: 1, name: 'Coding and Design Guidelines' })).toBeVisible();

    await page.getByRole('main').getByRole('link', { name: 'TUM AET UI component reference', exact: true }).click();
    await expect(page.getByRole('heading', { level: 1, name: 'TUM AET UI component reference' })).toBeVisible();
    await expect(page.getByRole('main').getByRole('link', { name: 'TUM AET UI package guideline' })).toHaveAttribute('href', '/developer/guidelines/tum-aet-ui-kit');

    // Docusaurus opens an external link in a new tab.
    const referenceTab = page.waitForEvent('popup');
    await page.getByRole('main').getByRole('link', { name: 'Open the TUM AET UI component reference' }).click();
    await expect(await referenceTab).toHaveURL(reference);
});

test('redirects published URLs', async ({ page }) => {
    await page.goto('./developer/guidelines/tum-ui-kit/#theme-contract');
    await expect(page).toHaveURL(/\/developer\/guidelines\/tum-aet-ui-kit#theme-contract$/);

    await page.goto('./developer/tum-ui-reference/');
    await expect(page).toHaveURL(/\/developer\/tum-aet-ui-reference$/);

    // Links into the Storybook that this site used to include keep the story they open.
    for (const path of ['tum-aet-ui', 'tum-ui']) {
        await page.goto(`./developer/${path}/?path=/docs/forms-radio-button--docs&globals=theme:dark`);
        await expect(page).toHaveURL(`${reference}?path=/docs/forms-radio-button--docs&globals=theme:dark`);
    }
});
