import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { readThemeTokens } from 'test/helpers/theme-tokens';

/**
 * Contrast guard for the highlight that a hovered message gets. The highlight is read from the stylesheets of the messages and the
 * colours from the theme stylesheets, so a change to either is what these assertions see. That the texts can be read on the message
 * background itself is checked for all pages in config/eslint/rules/central-colors.spec.mjs.
 */
/** WCAG 2.x AA contrast for normal-sized text. */
const AA_TEXT = 4.5;

/** Largest contrast ratio between the highlight and the message background: it is a hint on one surface, not a second surface. */
const MAX_HIGHLIGHT_STEP = 1.1;

/** Smallest contrast ratio at which the highlight can still be told apart from the message background. */
const MIN_HIGHLIGHT_STEP = 1.05;

/** Smallest contrast ratio of a link on the highlight. The light primary colour is just above AA on white, so it cannot reach AA on any highlight. */
const MIN_LINK_CONTRAST = { light: 4.2, dark: AA_TEXT };

const MESSAGE_STYLESHEETS = ['src/main/webapp/app/communication/post/post.component.css', 'src/main/webapp/app/communication/answer-post/answer-post.component.css'];

type Rgba = [number, number, number, number];

function parseColor(value: string): Rgba {
    const hex = /^#([0-9a-f]{3}|[0-9a-f]{6})$/i.exec(value);
    if (!hex) {
        throw new Error(`Unsupported colour "${value}": the central colours are written as hex values.`);
    }
    const digits = hex[1].length === 3 ? [...hex[1]].map((digit) => digit + digit) : (hex[1].match(/../g) ?? []);
    const [red, green, blue] = digits.map((digit) => parseInt(digit, 16));
    return [red, green, blue, 1];
}

function tokenColor(tokens: Map<string, string>, name: string): Rgba {
    const value = tokens.get(name);
    if (value === undefined) {
        throw new Error(`The theme does not define --${name}`);
    }
    return parseColor(value);
}

/** Paints `foreground` (which may be translucent) over the opaque `background`. */
function over(foreground: Rgba, background: Rgba): Rgba {
    const alpha = foreground[3];
    return [0, 1, 2].map((channel) => foreground[channel] * alpha + background[channel] * (1 - alpha)).concat(1) as Rgba;
}

function relativeLuminance([red, green, blue]: Rgba): number {
    const linear = (channel: number) => {
        const unit = channel / 255;
        return unit <= 0.04045 ? unit / 12.92 : ((unit + 0.055) / 1.055) ** 2.4;
    };
    return 0.2126 * linear(red) + 0.7152 * linear(green) + 0.0722 * linear(blue);
}

function contrastRatio(first: Rgba, second: Rgba): number {
    const [lighter, darker] = [relativeLuminance(first), relativeLuminance(second)].sort((a, b) => b - a);
    return (lighter + 0.05) / (darker + 0.05);
}

/** The share of `--body-bg` in the highlight of a hovered message. */
function highlightShare(stylesheet: string): number {
    const rule = /\.hover-container:hover\s*\{[^}]*background:\s*color-mix\(in srgb, var\(--body-bg\) (\d+)%, transparent\)/.exec(readFileSync(stylesheet, 'utf8'));
    if (!rule) {
        throw new Error(`${stylesheet} does not mix the highlight from --body-bg`);
    }
    return parseInt(rule[1], 10) / 100;
}

describe.each(['light', 'dark'] as const)('Communication message highlight in the %s theme', (theme) => {
    const tokens = readThemeTokens(theme);
    const messageBackground = tokenColor(tokens, 'module-bg');

    it.each(MESSAGE_STYLESHEETS)('should be a subtle step on which the texts stay readable in %s', (stylesheet) => {
        const [red, green, blue] = tokenColor(tokens, 'body-bg');
        const highlight = over([red, green, blue, highlightShare(stylesheet)], messageBackground);
        const step = contrastRatio(highlight, messageBackground);

        expect(step).toBeGreaterThanOrEqual(MIN_HIGHLIGHT_STEP);
        expect(step).toBeLessThanOrEqual(MAX_HIGHLIGHT_STEP);
        for (const name of ['body-color', 'text-body-secondary']) {
            expect(contrastRatio(tokenColor(tokens, name), highlight), `--${name} on the highlight`).toBeGreaterThanOrEqual(AA_TEXT);
        }
        expect(contrastRatio(tokenColor(tokens, 'primary'), highlight), '--primary (links) on the highlight').toBeGreaterThanOrEqual(MIN_LINK_CONTRAST[theme]);
    });
});
