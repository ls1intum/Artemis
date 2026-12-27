/**
 * Pure paging and layout helpers for the projector seating plan.
 *
 * The plan fills the whole projector window, with the mockup's 1920×1080 proportions expressed as viewport
 * shares. It is split into as many pages as needed and every page is filled column by column, so the attendees
 * read down one column before moving to the next. Both functions
 * are pure, so the projector window can slice with them and the display can lay out with them without
 * owning any of the arithmetic.
 */

/** Number of columns of the projector stage. */
export const SEATING_PLAN_COLUMNS = 5;
/** Maximum number of rows of the projector stage. */
export const SEATING_PLAN_ROWS = 23;
/** 5 columns × 23 rows; the stage fits exactly this many rows at 36 px. */
export const MAX_STUDENTS_PER_PAGE = SEATING_PLAN_COLUMNS * SEATING_PLAN_ROWS;

/**
 * Number of pages needed for the given number of students.
 *
 * A plan without students has no page at all: `0` is returned instead of `1`, so the caller can show its empty
 * state rather than a blank first page.
 *
 * @param total The number of students
 * @returns The number of pages, `0` for no students
 */
export function pageCount(total: number): number {
    return total > 0 ? Math.ceil(total / MAX_STUDENTS_PER_PAGE) : 0;
}

/**
 * Splits the entries into balanced pages while preserving their order.
 *
 * Every page is filled up to {@link MAX_STUDENTS_PER_PAGE}, and the page sizes differ by at most one: the
 * remainder of the division is spread over the first pages. No page is empty, and an empty plan yields no page.
 *
 * @param entries The entries in server order
 * @returns The pages, each a contiguous slice of the input
 */
export function paginate<T>(entries: readonly T[]): T[][] {
    const total = entries.length;
    if (total === 0) return [];
    const pages = pageCount(total);
    const base = Math.floor(total / pages);
    const extra = total % pages;
    let offset = 0;
    return Array.from({ length: pages }, (_, index) => {
        const size = base + (index < extra ? 1 : 0);
        const page = entries.slice(offset, offset + size);
        offset += size;
        return page;
    });
}

/**
 * Arranges the entries of one page into the columns of the stage.
 *
 * The first column is filled top to bottom, then the second one, and so on. The rows are shared by all
 * columns, so a page of 115 entries fills all 23 rows of all 5 columns, while a page of 24 entries fills 5
 * rows in the first four columns and 4 rows in the last one.
 *
 * @param page The entries of the current page
 * @returns Always {@link SEATING_PLAN_COLUMNS} columns, in reading order
 */
export function toColumns<T>(page: readonly T[]): T[][] {
    const rows = Math.ceil(page.length / SEATING_PLAN_COLUMNS);
    return Array.from({ length: SEATING_PLAN_COLUMNS }, (_, column) => page.slice(column * rows, (column + 1) * rows));
}
