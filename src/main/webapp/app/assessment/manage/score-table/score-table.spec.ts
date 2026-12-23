import { ElementRef, signal } from '@angular/core';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { Subject, of, throwError } from 'rxjs';
import { ScorePage, ScoreTable } from './score-table';

describe('ScoreTable', () => {
    afterEach(() => {
        vi.useRealTimers();
    });

    it('cancels the previous page immediately and waits 500 ms after the last text or score filter change', () => {
        vi.useFakeTimers();
        const scrollBody = document.createElement('div');
        const rows = scrollBody.appendChild(document.createElement('table'));
        const table = new ScoreTable(signal(new ElementRef(rows)));
        const page = { page: 0, total: 130, snapshot: 'first', rows: [1] };
        const old = new Subject<ScorePage<number, never>>();
        const fetch = vi
            .fn()
            .mockReturnValueOnce(of(page))
            .mockReturnValueOnce(old)
            .mockReturnValue(of({ ...page, total: 1, rows: [130] }));
        const display = vi.fn();
        const subscription = table.pages('name', fetch, () => of(undefined)).subscribe(display);
        scrollBody.scrollTop = 300;
        scrollBody.scrollLeft = 100;
        table.changePage(2);
        table.search.set('Mor');
        table.filter();
        vi.advanceTimersByTime(499);
        table.search.set('  Morgan ');
        table.filter();
        vi.advanceTimersByTime(200);
        table.minScore.set(0);
        table.maxScore.set(105);
        table.filter();
        old.next({ ...page, page: 2, rows: [101] });
        vi.advanceTimersByTime(499);
        expect(fetch).toHaveBeenCalledTimes(2);
        expect(display).toHaveBeenCalledExactlyOnceWith(page);
        expect(table.loading()).toBe(true);
        vi.advanceTimersByTime(1);
        expect(fetch).toHaveBeenCalledTimes(3);
        expect(fetch).toHaveBeenLastCalledWith(expect.objectContaining({ page: 0, search: 'Morgan', minScore: 0, maxScore: 105, snapshot: 'first' }));
        expect(table.total()).toBe(1);
        expect(scrollBody.scrollTop).toBe(0);
        expect(scrollBody.scrollLeft).toBe(100);
        expect(table.loading()).toBe(false);
        expect(table.filtered()).toBe(true);
        subscription.unsubscribe();
    });

    it('retries a replacement snapshot when refreshing its settings fails', () => {
        const table = new ScoreTable(signal(undefined));
        const first = { page: 0, total: 130, snapshot: 'first', rows: [1], summary: {} };
        const next = { ...first, snapshot: 'next', total: 50, rows: [2] };
        const fetch = vi.fn().mockReturnValueOnce(of(first)).mockReturnValue(of(next));
        const refresh = vi
            .fn()
            .mockReturnValueOnce(of(undefined))
            .mockReturnValueOnce(throwError(() => new Error('Offline')))
            .mockReturnValue(of(undefined));
        const display = vi.fn();
        const subscription = table.pages('name', fetch, refresh).subscribe(display);

        table.changePage(1);
        expect(table.failed()).toBe(true);
        expect(display.mock.calls).toEqual([[first], [undefined]]);
        expect(table.total()).toBe(130);
        table.changePage(1);
        expect(fetch).toHaveBeenLastCalledWith(expect.objectContaining({ snapshot: 'first' }));
        expect(display).toHaveBeenLastCalledWith(next);
        expect(table.failed()).toBe(false);
        expect(table.total()).toBe(50);
        subscription.unsubscribe();
    });

    it('recovers after a failed page and clears filters without losing the selected sort and page size', () => {
        const table = new ScoreTable(signal(undefined));
        const fetch = vi
            .fn()
            .mockReturnValueOnce(throwError(() => new Error('Offline')))
            .mockReturnValue(of({ page: 0, total: 5, snapshot: 'new' }));
        const subscription = table.pages('name', fetch, () => of(undefined)).subscribe();
        expect(table.failed()).toBe(true);
        expect(table.loading()).toBe(false);
        table.changePage(0, 25);
        expect(table.failed()).toBe(false);
        table.submitted.set(false);
        expect(table.filtered()).toBe(true);
        table.changeSort({ field: 'login', order: -1 });
        expect(fetch).toHaveBeenLastCalledWith(expect.objectContaining({ submitted: false, ascending: false, sort: 'login' }));
        table.clearFilters();
        expect(fetch).toHaveBeenLastCalledWith(expect.objectContaining({ page: 0, size: 25, submitted: undefined, ascending: false, sort: 'login', snapshot: 'new' }));
        expect(table.filtered()).toBe(false);
        subscription.unsubscribe();
    });
});
