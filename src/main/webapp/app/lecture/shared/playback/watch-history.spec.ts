import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it, vi } from 'vitest';
import { Subject, of, throwError } from 'rxjs';
import { LecturePlaybackApi } from 'app/openapi/api/lecture-playback-api';
import { LectureUnitProgress } from 'app/openapi/model/lecture-unit-progress';
import { PlaybackSample, WatchHistory } from './watch-history';

describe('WatchHistory', () => {
    const saved: LectureUnitProgress = { version: 3, duration: 100, position: 14, watchedSeconds: 10, updatedAt: '2026-01-01T10:00:00Z' };

    function setup(initial?: LectureUnitProgress) {
        const save = vi.fn<LecturePlaybackApi['saveLectureUnitProgress']>().mockReturnValue(of(saved));
        const clear = vi.fn().mockReturnValue(of(undefined));
        const getLecturePlayback = vi.fn().mockReturnValue(of({ units: [{ unitId: 17, mediaRevision: 'revision' }] }));
        const history = new WatchHistory(
            { saveLectureUnitProgress: save, clearLectureUnitProgress: clear, getLecturePlayback } as unknown as LecturePlaybackApi,
            42,
            17,
            'revision',
            initial,
        );
        const sample = (state: PlaybackSample['state'], position: number, ms: number, duration = 100) => history.sample({ state, position, duration, rate: 1 }, ms);
        return { history, sample, save, clear, getLecturePlayback };
    }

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
        const { sample, save, history, getLecturePlayback } = setup(saved);
        save.mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 409 })));
        sample('play', 14, 0);
        sample('pause', 18, 4000);
        await vi.waitFor(() => expect(getLecturePlayback).toHaveBeenCalledOnce());
        expect(history.resumeAt()).toBeUndefined();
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
        expect(save.mock.calls[1][2]).toEqual({ mediaRevision: 'revision', position: 54, duration: 100, version: 0, ranges: [{ start: 36, end: 54 }] });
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
