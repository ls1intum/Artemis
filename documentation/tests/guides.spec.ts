import { expect, test } from '@playwright/test';
import { readFileSync, readdirSync } from 'node:fs';
import { resolve } from 'node:path';

test('article links resolve on direct visits, including raw HTML links and fragments', async ({ page }) => {
    const build = resolve(__dirname, '../build');
    const files = new Set(readdirSync(build, { recursive: true, encoding: 'utf8' }));
    const ids = new Map<string, Set<string>>();
    const links: { from: string; href: string }[] = [];

    // Parse the built HTML without loading scripts, images or external pages. Include every destination
    // before resolving links, since a page may refer to a section in a later file.
    for (const file of files) {
        if (!file.endsWith('index.html')) {
            continue;
        }
        const from = '/' + file.slice(0, -'index.html'.length);
        const article = await page.evaluate((html) => {
            const doc = new DOMParser().parseFromString(html, 'text/html');
            return {
                ids: Array.from(doc.querySelectorAll('[id]'), (element) => element.id),
                hrefs: Array.from(doc.querySelectorAll('article a[href]'), (element) => element.getAttribute('href')!),
            };
        }, readFileSync(resolve(build, file), 'utf8'));
        ids.set(from, new Set(article.ids));
        for (const href of article.hrefs) {
            links.push({ from, href });
        }
    }

    const site = 'https://docs.artemis.tum.de';
    const broken: string[] = [];
    for (const { from, href } of links) {
        const url = new URL(href, site + from);
        if (url.origin !== site) {
            continue;
        }
        const path = decodeURIComponent(url.pathname);
        const target = ids.get(path.endsWith('/') ? path : path + '/');
        const missingPage = !target && !files.has(path.slice(1));
        const missingSection = target && url.hash && !target.has(decodeURIComponent(url.hash.slice(1)));
        if (missingPage || missingSection) {
            broken.push(from + ' → ' + href);
        }
    }
    expect(links.length).toBeGreaterThan(0);
    expect(broken).toEqual([]);
});

test('opening an instructor task after a direct visit reaches the guide', async ({ page }) => {
    // A relative URL can look correct in static HTML but resolve below /intro/ after hydration.
    await page.goto('./instructor/intro/');
    await expect(page.locator('html')).toHaveAttribute('data-has-hydrated', 'true');
    await page.getByRole('article').getByRole('link', { name: 'Follow a worked example' }).click();
    await expect(page.getByRole('heading', { level: 1, name: 'Your First Exam' })).toBeVisible();
    await page.getByRole('article').getByRole('link', { name: 'Create a test run' }).click();
    await expect(page).toHaveURL(/\/instructor\/exams\/prepare-and-test\/?#conduct-a-test-run$/);
});

test('student links work from article and category URLs with or without a trailing slash', async ({ page }) => {
    for (const suffix of ['', '/']) {
        await page.goto('./student/getting-started' + suffix);
        await expect(page.locator('html')).toHaveAttribute('data-has-hydrated', 'true');
        await page.getByRole('article').getByRole('link', { name: 'Join your course', exact: true }).click();
        await expect(page).toHaveURL(/\/student\/getting-started\/courses\/?#enrollment$/);

        await page.goto('./student/exercises/intro' + suffix);
        await expect(page.locator('html')).toHaveAttribute('data-has-hydrated', 'true');
        await page.getByRole('article').getByRole('link', { name: 'Quiz', exact: true }).click();
        await expect(page.getByRole('heading', { level: 1, name: 'Quiz Exercise', exact: true })).toBeVisible();
    }
});

test('screenshots, paired figures and videos fit the article on a phone', async ({ page, baseURL }) => {
    await page.route('**/*', (route) => route.request().url().startsWith(baseURL!) ? route.continue() : route.abort());
    await page.setViewportSize({ width: 390, height: 844 });
    for (const path of ['student/exercises/quiz-training', 'student/progress-analytics/calendar', 'instructor/assessment-grading/plagiarism-check']) {
        await page.goto('./' + path + '/');
        await expect(page.getByRole('article')).toBeVisible();
        await page.evaluate(() => document.fonts.ready);
        expect(await page.evaluate(() => document.documentElement.scrollWidth), path).toBeLessThanOrEqual(390);
    }
});
