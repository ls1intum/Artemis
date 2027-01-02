import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it, vi } from 'vitest';
import { Subject, of, throwError } from 'rxjs';
import { LecturePlaybackApi } from 'app/openapi/api/lecture-playback-api';
import { LectureUnitProgress } from 'app/openapi/model/lecture-unit-progress';
import { PlaybackSample, WatchHistory, watchedPercentage } from './watch-history';

describe('WatchHistory', () => {
    it('keeps the estimate stable across small changes in stream duration without rounding up to completion', () => {
        expect(watchedPercentage(30, 59.999998)).toBe(50);
        expect(watchedPercentage(30, 60.066666)).toBe(50);
        expect(watchedPercentage(60, 60.066666)).toBe(99);
        expect(watchedPercentage(60, 60)).toBe(100);
        expect(watchedPercentage()).toBe(0);
    });

    const saved: LectureUnitProgress = { version: 3, duration: 100, position: 14, watchedSeconds: 10, updatedAt: '2026-01-01T10:00:00Z' };

    function setup(initial?: LectureUnitProgress) {
        const save = vi.fn<LecturePlaybackApi['saveLectureUnitProgress']>().mockReturnValue(of(saved));
        const clear = vi.fn().mockReturnValue(of(undefined));
        const getLecturePlayback = vi.fn().mockReturnValue(of({ units: [{ unitId: 17, mediaRevision: 'revision' }] }));
        const changed = vi.fn();
        const history = new WatchHistory(
            { saveLectureUnitProgress: save, clearLectureUnitProgress: clear, getLecturePlayback } as unknown as LecturePlaybackApi,
            42,
            17,
            'revision',
            initial,
            changed,
        );
        const sample = (state: PlaybackSample['state'], position: number, ms: number, duration = 100) => history.sample({ state, position, duration, rate: 1 }, ms);
        return { history, sample, save, clear, getLecturePlayback, changed };
    }

    it('publishes the last fraction when pausing during a periodic save inside a five percent band', async () => {
        const { save, sample, changed, history } = setup({ ...saved, duration: 1000 });
        const response = new Subject<LectureUnitProgress>();
        const updated = { ...saved, duration: 1000, version: 4, position: 34, watchedSeconds: 30 };
        save.mockReturnValueOnce(response).mockReturnValueOnce(of(updated));
        sample('play', 14, 0, 1000);
        sample('time', 34, 20000, 1000);
        expect(save.mock.calls[0][2].finalCheckpoint).toBe(false);
        sample('pause', 34, 20001, 1000);
        response.next(updated);
        await vi.waitFor(() => expect(changed).toHaveBeenCalledExactlyOnceWith(false));
        expect(save.mock.calls[1][2]).toMatchObject({ finalCheckpoint: true, version: 4, ranges: [], position: 34 });
        history.flush();
        expect(save).toHaveBeenCalledTimes(2);
    });

    it('publishes deferred credit if the last half second adds no new section', async () => {
        const { save, sample, changed } = setup({ ...saved, duration: 1000 });
        const updated = { ...saved, duration: 1000, version: 4, position: 34, watchedSeconds: 30 };
        save.mockReturnValue(of(updated));
        sample('play', 14, 0, 1000);
        sample('time', 34, 20000, 1000);
        sample('pause', 34.5, 20500, 1000);
        await vi.waitFor(() => expect(changed).toHaveBeenCalledExactlyOnceWith(false));
        expect(save).toHaveBeenCalledTimes(2);
        expect(save.mock.calls[1][2].finalCheckpoint).toBe(true);
    });

    it('updates a linked view on full coverage and clearing but not on a seek', async () => {
        const { save, sample, history, changed } = setup(saved);
        sample('seek', 99, 0);
        history.flush();
        await vi.waitFor(() => expect(save).toHaveBeenCalledOnce());
        expect(save.mock.calls[0][2].finalCheckpoint).toBe(false);
        expect(changed).not.toHaveBeenCalled();
        save.mockReturnValueOnce(of({ ...saved, position: 100, watchedSeconds: 100 }));
        sample('play', 10, 1000);
        sample('end', 100, 91000);
        await vi.waitFor(() => expect(changed).toHaveBeenCalledExactlyOnceWith(true));
        await history.clear();
        expect(changed).toHaveBeenLastCalledWith(false);
    });

    it('sends only played ranges, splitting seeks and collapsing consecutive samples', () => {
        const { save, sample } = setup(saved);
        sample('play', 14, 0);
        sample('time', 15, 1000);
        sample('time', 16, 2000);
        sample('seek', 50, 2010);
        sample('time', 50, 2020);
        sample('time', 52, 4020);
        sample('time', 94, 4120);
        sample('pause', 95, 5120);
        expect(save).toHaveBeenCalledExactlyOnceWith(
            42,
            17,
            {
                mediaRevision: 'revision',
                duration: 100,
                finalCheckpoint: true,
                position: 95,
                version: 3,
                ranges: [
                    { start: 14, end: 16 },
                    { start: 50, end: 52 },
                    { start: 94, end: 95 },
                ],
            },
            expect.anything(),
        );
    });

    it('checkpoints changed data after 20 seconds and serializes the final save with the new version', async () => {
        const { sample, save, history } = setup();
        const response = new Subject<LectureUnitProgress>();
        save.mockReturnValueOnce(response);
        sample('play', 0, 0);
        sample('time', 19, 19000);
        expect(save).not.toHaveBeenCalled();
        sample('time', 20, 20000);
        expect(history.resumeAt()).toBe(20);
        sample('pause', 21, 21000);
        expect(save).toHaveBeenCalledOnce();
        response.next(saved);
        await vi.waitFor(() => expect(save).toHaveBeenCalledTimes(2));
        expect(save.mock.calls[1][2]).toMatchObject({ position: 21, version: 3, ranges: [{ start: 20, end: 21 }] });
        history.flush();
        expect(save).toHaveBeenCalledTimes(2);
    });

    it('saves the final watched interval when navigating away during a checkpoint without a pause event', async () => {
        const { sample, save, history } = setup();
        const response = new Subject<LectureUnitProgress>();
        save.mockReturnValueOnce(response);
        sample('play', 0, 0);
        sample('time', 20, 20000);
        sample('time', 22, 22000);
        history.flush();
        history.flush();
        expect(save).toHaveBeenCalledOnce();

        response.next(saved);
        await vi.waitFor(() => expect(save).toHaveBeenCalledTimes(2));
        expect(save.mock.calls[1][2]).toMatchObject({ position: 22, version: 3, ranges: [{ start: 20, end: 22 }] });
    });

    it('remembers a paused seek without crediting the jump', () => {
        const { sample, save, history } = setup(saved);
        sample('play', 14, 0);
        sample('time', 18, 4000);
        sample('seek', 70, 4010);
        sample('pause', 70, 4020);
        expect(save.mock.calls[0][2]).toMatchObject({ position: 70, ranges: [{ start: 14, end: 18 }] });
        expect(history.resumeAt()).toBe(70);
    });

    it('saves a seek made while paused on exit, without a watched interval', () => {
        const { sample, save, history } = setup(saved);
        sample('seek', 69, 0);
        history.flush();
        expect(save.mock.calls[0][2]).toMatchObject({ position: 69, ranges: [] });
    });

    it('drops invalidated intervals and uses fresh playback after another browser clears history', async () => {
        const { sample, save, history, getLecturePlayback, changed } = setup(saved);
        save.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 409 })));
        sample('play', 14, 0);
        sample('pause', 18, 4000);
        await vi.waitFor(() => expect(getLecturePlayback).toHaveBeenCalledOnce());
        expect(history.resumeAt()).toBeUndefined();
        expect(changed).toHaveBeenCalledExactlyOnceWith(false);
        sample('play', 32, 5000);
        sample('pause', 34, 7000);
        expect(save.mock.calls[1][2]).toMatchObject({ position: 34, version: 0, ranges: [{ start: 32, end: 34 }] });
    });

    it('saves only fresh playback when the history read after a clear fails', async () => {
        const { sample, save, history, getLecturePlayback } = setup(saved);
        save.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 409 })));
        getLecturePlayback.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 0 })));
        sample('play', 14, 0);
        sample('time', 34, 20000);
        await vi.waitFor(() => expect(getLecturePlayback).toHaveBeenCalledOnce());
        expect(history.failed()).toBe(true);
        expect(history.resumeAt()).toBeUndefined();

        sample('time', 36, 22000);
        sample('time', 54, 40000);
        expect(save).toHaveBeenCalledTimes(2);
        expect(save.mock.calls[1][2]).toEqual({ mediaRevision: 'revision', finalCheckpoint: false, position: 54, duration: 100, version: 0, ranges: [{ start: 36, end: 54 }] });
        await vi.waitFor(() => expect(history.failed()).toBe(false));
    });

    it('stops collecting playback for a recording confirmed to have been replaced', async () => {
        const { sample, save, history, getLecturePlayback } = setup(saved);
        save.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 409 })));
        getLecturePlayback.mockReturnValueOnce(of({ units: [{ unitId: 17, mediaRevision: 'replacement', progress: saved }] }));
        sample('play', 14, 0);
        sample('pause', 18, 4000);
        await vi.waitFor(() => expect(getLecturePlayback).toHaveBeenCalledOnce());
        sample('play', 32, 5000);
        sample('pause', 34, 7000);
        expect(save).toHaveBeenCalledOnce();
        expect(history.resumeAt()).toBeUndefined();
    });

    it('joins continuous intervals split by a failed checkpoint while playback continues', async () => {
        const { sample, save, history } = setup();
        const response = new Subject<LectureUnitProgress>();
        save.mockReturnValueOnce(response);
        sample('play', 0, 0);
        sample('time', 20, 20000);
        sample('time', 21, 21000);
        response.error(new Error('offline'));
        await vi.waitFor(() => expect(history.failed()).toBe(true));
        sample('pause', 22, 22000);
        expect(save.mock.calls[1][2].ranges).toEqual([{ start: 0, end: 22 }]);
    });

    it('keeps unsent intervals beyond the request limit and sends them in order after recovery', async () => {
        const { sample, save, history } = setup();
        const response = new Subject<LectureUnitProgress>();
        save.mockReturnValueOnce(response);
        sample('play', 0, 0, 6000);
        sample('time', 20, 20000, 6000);
        for (let i = 1; i <= 257; i++) {
            const start = 20 * i + 1;
            sample('seek', start, i * 10000 + 20000, 6000);
            sample('play', start, i * 10000 + 20000, 6000);
            sample('time', start + 9, i * 10000 + 29000, 6000);
        }
        response.error(new Error('offline'));
        await vi.waitFor(() => expect(history.failed()).toBe(true));
        history.flush();
        await vi.waitFor(() => expect(save).toHaveBeenCalledTimes(3));
        const first = save.mock.calls[1][2];
        const last = save.mock.calls[2][2];
        expect(first.ranges).toHaveLength(256);
        expect(first.ranges[0]).toEqual({ start: 0, end: 20 });
        expect(first.ranges.at(-1)).toEqual({ start: 5101, end: 5110 });
        expect(last).toMatchObject({
            position: 5150,
            version: 3,
            finalCheckpoint: true,
            ranges: [
                { start: 5121, end: 5130 },
                { start: 5141, end: 5150 },
            ],
        });
    });

    it('does not count a direct seek to the end or an unbounded stream as finished', () => {
        const { sample, save } = setup();
        sample('play', 0, 0);
        sample('seek', 100, 1);
        expect(sample('end', 100, 2)).toBe(false);
        sample('play', 0, 200, Infinity);
        expect(sample('end', 50, 50200, Infinity)).toBe(false);
        expect(save).not.toHaveBeenCalled();
    });

    it('accepts a real end only once, including a native pause just before ended', () => {
        const { sample } = setup();
        sample('play', 95, 0);
        sample('pause', 100, 5000);
        expect(sample('end', 100, 5001)).toBe(true);
        expect(sample('end', 100, 5002)).toBe(false);
    });

    it('accepts a remote resume position or deletion unless there is unsaved playback', () => {
        const { sample, history } = setup();
        history.refresh(saved);
        expect(history.resumeAt()).toBe(14);
        history.refresh(undefined);
        expect(history.resumeAt()).toBeUndefined();
        sample('play', 0, 0);
        sample('time', 3, 3000);
        history.refresh(saved);
        expect(history.resumeAt()).toBe(3);
    });

    it('preserves unsaved progress after failure and clears only this recording', async () => {
        const { sample, save, clear, history } = setup(saved);
        expect(history.resumeAt()).toBe(14);
        save.mockReturnValueOnce(throwError(() => new Error('offline')));
        sample('play', 14, 0);
        sample('pause', 18, 4000);
        await vi.waitFor(() => expect(history.failed()).toBe(true));
        expect(history.resumeAt()).toBe(18);
        await history.clear();
        history.flush();
        expect(clear).toHaveBeenCalledExactlyOnceWith(42, 17, 'revision');
        expect(history.resumeAt()).toBeUndefined();
        expect(history.failed()).toBe(false);
        expect(save).toHaveBeenCalledOnce();
    });
});
