import { HttpContext, HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { LecturePlaybackApi } from 'app/openapi/api/lecture-playback-api';
import { LecturePlaybackRange } from 'app/openapi/model/lecture-playback-range';
import { LectureUnitProgress } from 'app/openapi/model/lecture-unit-progress';

export type PlaybackSample = {
    state: 'play' | 'time' | 'seek' | 'pause' | 'end';
    position: number;
    duration: number;
    rate: number;
};

const CHECKPOINT_MS = 20_000;
const MAX_RANGES = 256;

/** Stream duration can drift by a fraction of a second. Only full coverage should ever display 100%. */
export function watchedPercentage(watchedSeconds = 0, duration = 0): number {
    if (!duration) {
        return 0;
    }
    return watchedSeconds >= duration ? 100 : Math.min(99, Math.round((100 * watchedSeconds) / duration));
}

/** One recording, one student. Never count the gap between a seek and the preceding frame as watched. */
export class WatchHistory {
    readonly progress = signal<LectureUnitProgress | undefined>(undefined);
    readonly failed = signal(false);
    readonly clearing = signal(false);
    private previous?: { position: number; time: number };
    private pending: LecturePlaybackRange[] = [];
    private cursor?: { position: number; duration: number };
    private writing?: Promise<void>;
    private flushQueued?: boolean;
    private pendingCredit = false;
    private saving?: { position: number; duration: number };
    private lastCheckpoint = 0;
    private played = false;
    private invalidated = false;

    constructor(
        private readonly api: LecturePlaybackApi,
        private readonly lectureId: number,
        private readonly unitId: number,
        readonly mediaRevision: string,
        initial?: LectureUnitProgress,
        private readonly onCoverageChange?: (complete: boolean) => void,
    ) {
        this.progress.set(initial);
    }

    /** Accept newer history (including deletion on another device) only when no local checkpoint is pending. */
    refresh(progress?: LectureUnitProgress): void {
        if (!this.writing && !this.cursor && !this.clearing()) {
            this.progress.set(progress);
            this.pendingCredit = false;
            this.invalidated = false;
            this.failed.set(false);
        }
    }

    /** The cursor may move backwards on replay. A finished recording starts again at the beginning. */
    resumeAt(): number | undefined {
        const value = this.cursor ?? this.saving ?? this.progress();
        return value?.position && value.duration && value.position < value.duration - 1 ? value.position : undefined;
    }

    /** Returns true only for the end of a finite recording that actually played. */
    sample(event: PlaybackSample, time = performance.now()): boolean {
        const { position, duration, state } = event;
        if (!Number.isFinite(duration) || duration <= 0 || duration > 86400 || !Number.isFinite(position) || position < 0 || position > duration + 1) {
            this.previous = undefined;
            return false;
        }
        if (state === 'seek') {
            if (position < duration && !this.invalidated) {
                this.cursor = { position, duration };
            }
            this.previous = undefined;
            this.played = false;
            return false;
        }
        if (state === 'play') {
            this.lastCheckpoint = time;
        } else {
            this.recordSample(event, time);
        }
        const stopped = state === 'pause' || state === 'end';
        this.previous = stopped ? undefined : { position, time };
        if (stopped || time - this.lastCheckpoint >= CHECKPOINT_MS) {
            this.lastCheckpoint = time;
            this.flush(stopped);
        }
        const ended = state === 'end' && this.played && position >= duration - 1;
        if (state === 'end') {
            this.played = false;
        }
        return ended;
    }

    private recordSample({ position, duration, rate }: PlaybackSample, time: number): void {
        if (!this.previous || position === this.previous.position) {
            return;
        }
        // YouTube does not report every seek. Reject jumps faster than the actual playback speed.
        const delta = position - this.previous.position;
        this.played = delta > 0 && delta <= ((time - this.previous.time) / 1000) * rate + 0.5;
        if (this.played && !this.invalidated) {
            this.recordInterval(this.previous.position, position, duration);
        }
    }

    private recordInterval(start: number, position: number, duration: number): void {
        const end = Math.min(position, duration);
        const last = this.pending.at(-1);
        if (last?.end === start) {
            last.end = end;
        } else if (start < end) {
            this.pending.push({ start, end });
        }
        this.cursor = { position: end, duration };
    }

    /** Serialize saves so each checkpoint carries the server version returned for the preceding one. */
    flush(final = true): void {
        if (this.clearing()) {
            return;
        }
        // Navigating away can destroy the player without a pause event.
        if (this.writing) {
            this.flushQueued = this.flushQueued || final;
            return;
        }
        const previous = this.progress();
        // A pause can follow a periodic save before the player emits another time sample.
        const cursor = this.cursor ?? (final && this.pendingCredit ? previous : undefined);
        if (!cursor) {
            return;
        }
        // The limit applies to one request. Keep the tail until the server returns the version for the next batch.
        const ranges = this.pending.splice(0, MAX_RANGES);
        this.cursor = this.pending.length ? cursor : undefined;
        if (this.pending.length) {
            this.flushQueued = final;
        }
        this.saving = cursor;
        this.failed.set(false);
        this.writing = firstValueFrom(
            this.api.saveLectureUnitProgress(
                this.lectureId,
                this.unitId,
                {
                    position: cursor.position,
                    duration: cursor.duration,
                    ranges,
                    mediaRevision: this.mediaRevision,
                    version: previous?.version ?? 0,
                    finalCheckpoint: final && (ranges.length > 0 || this.pendingCredit),
                },
                { context: new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true) },
            ),
        )
            .then((result) => {
                this.progress.set(result);
                this.failed.set(false);
                this.updateCredit(previous, result, final);
            })
            .catch(async (error: unknown) => {
                this.failed.set(true);
                if (error instanceof HttpErrorResponse && error.status === 409) {
                    await this.reloadAfterConflict();
                    return;
                }
                // Restore continuous playback as one range even if new samples arrived during the request.
                const last = ranges.at(-1);
                const first = this.pending[0];
                if (first && last?.end === first.start) {
                    first.start = last.start;
                    ranges.pop();
                }
                this.pending = ranges.concat(this.pending);
                this.cursor ??= cursor;
            })
            .finally(() => {
                this.writing = undefined;
                this.saving = undefined;
                const queued = this.flushQueued;
                this.flushQueued = undefined;
                if (queued !== undefined && !this.failed()) {
                    this.flush(queued);
                }
            });
    }

    private updateCredit(previous: LectureUnitProgress | undefined, saved: LectureUnitProgress, final: boolean): void {
        const before = previous ? previous.watchedSeconds / previous.duration : 0;
        const now = saved.watchedSeconds / saved.duration;
        this.pendingCredit ||= before !== now;
        if (this.pendingCredit && (final || !before || Math.floor(20 * before) !== Math.floor(20 * now))) {
            this.pendingCredit = false;
            this.onCoverageChange?.(now >= 1);
        }
    }

    /** A clear in another tab or a different recording invalidates the cursor and all pending intervals. */
    private async reloadAfterConflict(): Promise<void> {
        this.reset();
        this.invalidated = true;
        const context = new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true);
        const data = await firstValueFrom(this.api.getLecturePlayback(this.lectureId, { context })).catch(() => undefined);
        const unit = data?.units.find((item) => item.unitId === this.unitId);
        // Only a confirmed source change blocks new samples. If the read failed, the server still
        // checks the recording revision and protects newer positions on the next fresh checkpoint.
        this.previous = undefined;
        this.invalidated = !!data && unit?.mediaRevision !== this.mediaRevision;
        if (data) {
            const progress = unit?.progress;
            this.onCoverageChange?.(!!progress && progress.watchedSeconds === progress.duration);
        }
        if (unit?.mediaRevision === this.mediaRevision) {
            this.progress.set(unit.progress);
            this.failed.set(false);
        }
    }

    private reset(): void {
        this.previous = undefined;
        this.played = false;
        this.pending = [];
        this.pendingCredit = false;
        this.cursor = undefined;
        this.saving = undefined;
        this.progress.set(undefined);
    }

    async clear(): Promise<void> {
        if (this.clearing()) {
            return;
        }
        this.clearing.set(true);
        try {
            await this.writing;
            await firstValueFrom(this.api.clearLectureUnitProgress(this.lectureId, this.unitId, this.mediaRevision));
            this.reset();
            this.onCoverageChange?.(false);
            this.invalidated = false;
            this.failed.set(false);
        } catch {
            this.failed.set(true);
        } finally {
            this.clearing.set(false);
        }
    }
}
