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
        const history = new WatchHistory({ saveLectureUnitProgress: save, clearLectureUnitProgress: clear } as unknown as LecturePlaybackApi, 42, 17, 'revision', initial);
        const sample = (state: PlaybackSample['state'], position: number, ms: number, duration = 100) => history.sample({ state, position, duration, rate: 1 }, ms);
        return { history, sample, save, clear };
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
