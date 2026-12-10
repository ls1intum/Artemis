import { describe, expect, it } from 'vitest';
import { MAX_STUDENTS_PER_PAGE, SEATING_PLAN_COLUMNS, SEATING_PLAN_ROWS, pageCount, paginate, toColumns } from 'app/exam/manage/supervision/seating-plan/seating-plan-paging';

/** A deterministic list of entries `0 .. total - 1`, so a test can assert order and completeness. */
const entriesOf = (total: number): number[] => Array.from({ length: total }, (_, index) => index);

/** The section sizes of the pages, for the invariant assertions. */
const sizesOf = (pages: readonly unknown[][]): number[] => pages.map((page) => page.length);

describe('MAX_STUDENTS_PER_PAGE', () => {
    it('should be the product of the stage constants', () => {
        expect(MAX_STUDENTS_PER_PAGE).toBe(SEATING_PLAN_COLUMNS * SEATING_PLAN_ROWS);
        expect(MAX_STUDENTS_PER_PAGE).toBe(115);
    });
});

describe('pageCount', () => {
    it('should return no page for an empty plan', () => {
        expect(pageCount(0)).toBe(0);
    });

    it.each([
        [1, 1],
        [1, 114],
        [1, 115],
        [2, 116],
        [2, 230],
        [3, 231],
        [9, 1000],
    ])('should need %i page(s) for %i students', (expected, total) => {
        expect(pageCount(total)).toBe(expected);
    });

    it('should match the ceilings of the paginated plan for every count up to 1000', () => {
        for (let total = 0; total <= 1000; total++) {
            expect(pageCount(total), `pageCount(${total})`).toBe(paginate(entriesOf(total)).length);
        }
    });
});

describe('paginate', () => {
    it('should return no page for an empty plan', () => {
        expect(paginate([])).toEqual([]);
    });

    it.each([
        [1, [1]],
        [114, [114]],
        [115, [115]],
        [116, [58, 58]],
        [230, [115, 115]],
        [231, [77, 77, 77]],
        [1000, [112, 111, 111, 111, 111, 111, 111, 111, 111]],
    ])('should split %i students into the balanced sizes %j', (total, expectedSizes) => {
        expect(sizesOf(paginate(entriesOf(total)))).toEqual(expectedSizes);
    });

    it('should keep every page a contiguous slice in server order', () => {
        const pages = paginate(entriesOf(116));

        expect(pages[0]).toEqual(entriesOf(58));
        expect(pages[1]).toEqual(Array.from({ length: 58 }, (_, index) => index + 58));
    });

    it('should preserve the order for a thousand students', () => {
        const entries = entriesOf(1000);

        expect(paginate(entries).flat()).toEqual(entries);
    });

    it('should balance every count from 1 to 1000 without losing or duplicating an entry', () => {
        for (let total = 1; total <= 1000; total++) {
            const entries = entriesOf(total);
            const pages = paginate(entries);
            const sizes = sizesOf(pages);

            expect(pages.length, `page count for ${total}`).toBe(pageCount(total));
            expect(
                sizes.every((size) => size > 0),
                `empty page for ${total}`,
            ).toBe(true);
            expect(Math.max(...sizes) <= MAX_STUDENTS_PER_PAGE, `page above the maximum for ${total}`).toBe(true);
            expect(Math.max(...sizes) - Math.min(...sizes) <= 1, `unbalanced pages for ${total}`).toBe(true);
            expect(
                sizes.reduce((sum, size) => sum + size, 0),
                `lost entries for ${total}`,
            ).toBe(total);
            expect(pages.flat(), `order changed for ${total}`).toEqual(entries);
        }
    });
});

describe('toColumns', () => {
    it.each([1, 5, 23, 24, 115])('should fill %i entries into five columns of at most 23 rows', (size) => {
        const page = entriesOf(size);
        const columns = toColumns(page);
        const rows = Math.ceil(size / SEATING_PLAN_COLUMNS);
        const filledColumns = columns.filter((column) => column.length > 0);

        expect(columns).toHaveLength(SEATING_PLAN_COLUMNS);
        expect(columns.every((column) => column.length <= SEATING_PLAN_ROWS)).toBe(true);
        expect(columns.flat()).toEqual(page);
        // Column-major: the first columns are filled top to bottom before the next one starts, so they all share
        // the row count and only the last filled column is shorter.
        expect(filledColumns).toHaveLength(Math.ceil(size / rows));
        expect(filledColumns.slice(0, -1).every((column) => column.length === rows)).toBe(true);
    });

    it('should leave the last column short when the rows do not divide evenly', () => {
        expect(sizesOf(toColumns(entriesOf(24)))).toEqual([5, 5, 5, 5, 4]);
    });

    it('should fill the first column before the second one', () => {
        const columns = toColumns(entriesOf(115));

        expect(sizesOf(columns)).toEqual([23, 23, 23, 23, 23]);
        expect(columns[0]).toEqual(entriesOf(23));
        expect(columns[1]).toEqual(Array.from({ length: 23 }, (_, index) => index + 23));
    });

    it('should return five empty columns for an empty page', () => {
        expect(toColumns([])).toEqual([[], [], [], [], []]);
    });
});
