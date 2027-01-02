import { HttpContext } from '@angular/common/http';
import { DestroyRef, Injectable, Injector, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, NavigationStart, Router } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { LtiService } from 'app/foundation/service/lti.service';
import { LecturePlaybackApi } from 'app/openapi/api/lecture-playback-api';
import { LecturePlayback } from 'app/openapi/model/lecture-playback';
import { Lecture } from 'app/lecture/shared/entities/lecture.model';
import { LectureUnit, LectureUnitType } from 'app/lecture/shared/entities/lecture-unit/lectureUnit.model';
import { ExerciseUnit } from 'app/lecture/shared/entities/lecture-unit/exerciseUnit.model';
import { AttachmentVideoUnit } from 'app/lecture/shared/entities/lecture-unit/attachmentVideoUnit.model';
import { isPdfAttachment } from 'app/lecture/overview/course-lectures/attachment-pdf.util';
import { LectureExerciseSessionService } from './lecture-exercise-session.service';
import { WatchHistory } from './watch-history';

type Entry = {
    unit: LectureUnit;
    id: number;
    title?: string;
    exerciseId?: number;
    history?: WatchHistory;
    nextReleaseDate?: string;
};

type Destination = { lectureId: number; unitId: number; exerciseId?: number; home?: { courseId: number; exerciseId?: number } };

/** Provided by the course shell. Only a deliberate start in a regular lecture creates a session. */
@Injectable()
export class LecturePlaybackService {
    private readonly injector = inject(Injector);
    private readonly api = inject(LecturePlaybackApi);
    private readonly exerciseSession = inject(LectureExerciseSessionService);
    private readonly router = inject(Router);
    readonly viaLti = toSignal(inject(LtiService).isShownViaLti$);
    private readonly destroyRef = inject(DestroyRef);

    private leaveCheck?: () => boolean;
    private lecture?: Lecture;
    private generation = 0;
    private ownsFullscreen = false;
    private readonly pending = signal<Destination | undefined>(undefined);
    private timer?: ReturnType<typeof setInterval>;
    private countdownGeneration = 0;
    private readonly currentId = signal<number | undefined>(undefined);
    private readonly data = signal<LecturePlayback | undefined>(undefined);
    readonly entries = signal<Entry[]>([]);
    readonly index = computed(() => this.entries().findIndex((entry) => entry.id === this.currentId()));
    readonly current = computed(() => this.entries()[this.index()]);
    readonly active = computed(() => !!this.current());
    /** Keep the lecture list unmounted while opening a specific unit from Home or another lecture. */
    readonly openingLecture = computed(() => !!this.pending() && !this.current());
    readonly next = computed(() => (this.current() && !this.current()?.nextReleaseDate ? this.entries()[this.index() + 1] : undefined));
    readonly nextLecture = computed(() => (this.current() && !this.next() && !this.current()?.nextReleaseDate ? this.data()?.nextLecture : undefined));
    readonly releaseDate = computed(() => this.current()?.nextReleaseDate ?? this.nextLecture()?.releaseDate);
    readonly slides = signal(false);
    readonly hasSlides = computed(() => {
        const unit = this.current()?.unit as AttachmentVideoUnit | undefined;
        return !!(unit?.videoSource || unit?.youtubeVideoId) && isPdfAttachment(unit.attachment);
    });
    readonly autoplay = signal(true);
    readonly seconds = signal<number | undefined>(undefined);
    readonly finished = signal(false);
    readonly transitioning = signal(false);
    readonly changed = signal(false);
    readonly playOnLoad = signal(false);
    readonly startFromBeginning = signal(false);
    readonly reloadLecture = signal(0);

    constructor() {
        this.router.events.pipe(takeUntilDestroyed()).subscribe((event) => {
            if (event instanceof NavigationStart && this.active()) {
                this.stay();
            }
            if (event instanceof NavigationEnd && (this.lecture || this.pending())) {
                this.checkRoute(event.urlAfterRedirects);
            }
        });
        this.destroyRef.onDestroy(() => {
            this.generation++;
            this.stop();
        });
    }

    /** Join by authorized id. The details endpoint can include staff-only previews, which are never in the sequence. */
    async load(lecture: Lecture, courseId: number): Promise<void> {
        const generation = ++this.generation;
        if (lecture.id !== this.lecture?.id) {
            this.current()?.history?.flush();
            this.stay();
            this.currentId.set(undefined);
            this.entries.set([]);
        }
        this.lecture = lecture;
        if (!lecture.id || lecture.isTutorialLecture || this.viaLti() || !lecture.lectureUnits?.length) {
            this.stop();
            return;
        }
        const data = await this.fetch(lecture.id);
        if (generation !== this.generation) {
            return;
        }
        if (data?.courseId !== courseId) {
            this.stop();
            this.entries.set([]);
            return;
        }
        this.update(data);
        const pending = this.pending();
        if (pending?.lectureId === lecture.id && !pending.exerciseId) {
            const { unitId: id, home } = pending;
            this.pending.set(undefined);
            const target = this.entry(id);
            // The Home snapshot may be stale. Only reopen the same exercise or an unfinished recording.
            const saved = target?.history?.progress();
            const resumable = target?.exerciseId || (saved && saved.watchedSeconds < saved.duration && target?.history?.resumeAt());
            if (target && (!home || (home.courseId === courseId && home.exerciseId === target.exerciseId && !target.unit.completed && resumable))) {
                this.currentId.set(undefined);
                await this.open(target);
            } else {
                this.stop();
            }
        } else if (this.currentId() && !this.current()) {
            this.stop();
        }
    }

    private fetch(lectureId: number) {
        return firstValueFrom(this.api.getLecturePlayback(lectureId, { context: new HttpContext().set(SKIP_HTTP_ERROR_ALERT, true) })).catch(() => undefined);
    }

    private update(data: LecturePlayback): void {
        const lecture = this.lecture!;
        const units = new Map(lecture.lectureUnits?.map((unit) => [unit.id, unit]));
        const entries: Entry[] = [];
        const histories = new Map(this.entries().map((entry) => [entry.id, entry.history]));
        for (const item of data.units ?? []) {
            const unit = units.get(item.unitId);
            if (!unit?.id) {
                continue;
            }
            const exercise = (unit as ExerciseUnit).exercise;
            if (unit.type === LectureUnitType.EXERCISE && !exercise?.id) {
                continue;
            }
            let history = item.mediaRevision ? histories.get(unit.id) : undefined;
            if (item.mediaRevision && item.mediaRevision !== history?.mediaRevision) {
                history = new WatchHistory(this.api, lecture.id!, unit.id, item.mediaRevision, item.progress);
            } else if (unit.id !== this.currentId()) {
                history?.refresh(item.progress);
            }
            entries.push({ id: unit.id, title: exercise?.title ?? unit.name, unit, exerciseId: exercise?.id, history, nextReleaseDate: item.nextReleaseDate });
        }
        this.entries.set(entries);
        this.data.set(data);
    }

    entry(id?: number): Entry | undefined {
        return this.entries().find((entry) => entry.id === id);
    }

    start(id: number, fromBeginning = false, autoPlayVideo = true): void {
        const entry = this.entry(id);
        if (!entry || this.transitioning()) {
            return;
        }
        this.requestFullscreen();
        void this.open(entry, fromBeginning, autoPlayVideo);
    }

    /** Request fullscreen during the click. Lecture details then load and recheck the selected unit before opening it. */
    resumeFromHome(courseId: number, target: { lectureId: number; unitId: number; exerciseId?: number }): void {
        if (this.pending() || this.viaLti()) {
            return;
        }
        this.requestFullscreen();
        void this.navigate({ lectureId: target.lectureId, unitId: target.unitId, home: { courseId, exerciseId: target.exerciseId } });
    }

    lectureLoadFailed(lectureId: number): void {
        if (this.pending()?.lectureId === lectureId) {
            this.stop();
        }
    }

    private requestFullscreen(): void {
        // Keep overlays, the router outlet and the actual editor inside the same fullscreen element.
        if (document.fullscreenEnabled && !document.fullscreenElement) {
            this.ownsFullscreen = true;
            void document.documentElement.requestFullscreen().catch(() => {
                this.ownsFullscreen = false;
                // User activation is not available on all media events. The full-window shell is already active.
            });
        }
    }

    private async open(entry: Entry, fromBeginning = false, autoPlayVideo = true): Promise<void> {
        this.stay();
        this.changed.set(false);
        this.finished.set(false);
        this.slides.set(false);
        this.playOnLoad.set(autoPlayVideo);
        this.startFromBeginning.set(fromBeginning);
        const previous = this.current();
        previous?.history?.flush();
        if (entry.exerciseId || previous?.exerciseId) {
            const target = { lectureId: this.lecture!.id!, unitId: entry.id, exerciseId: entry.exerciseId };
            await this.navigate(target);
        } else {
            this.exerciseSession.select(this.data()!.courseId);
            this.currentId.set(entry.id);
        }
    }

    /** Normal exercise details only. Start, join, practice and submit remain explicit Artemis actions. */
    private async navigate(target: Destination): Promise<void> {
        this.pending.set(target);
        const path = target.exerciseId ? ['exercises', target.exerciseId] : ['lectures', target.lectureId];
        // A refresh or Back loses the in-memory session. Keep the explicit quiz-entry gate on that history entry.
        const commands = ['/courses', target.home?.courseId ?? this.data()!.courseId, ...path];
        const navigated = target.exerciseId ? await this.router.navigate(commands, { queryParams: { lecturePlayback: true } }) : await this.router.navigate(commands);
        if (!navigated && this.pending() === target) {
            if (target.home) {
                this.stop();
            } else {
                this.pending.set(undefined);
            }
        }
    }

    private checkRoute(url: string): void {
        const path = url.split(/[?#]/)[0].split('/');
        const pending = this.pending();
        const courseId = pending?.home?.courseId ?? this.data()?.courseId;
        if (!courseId) {
            return;
        }
        const exercise = pending?.exerciseId ?? this.current()?.exerciseId;
        const lectureId = pending?.lectureId ?? this.lecture?.id;
        const lectureMatch = path[3] === 'lectures' && Number(path[4]) === lectureId && path.length === 5;
        const exerciseMatch =
            exercise && path[3] === 'exercises' && (path.length === 5 ? Number(path[4]) === exercise : path[4]?.endsWith('-exercises') && Number(path[5]) === exercise);
        if (path[1] !== 'courses' || Number(path[2]) !== courseId || !(lectureMatch || exerciseMatch)) {
            this.generation++;
            this.stop();
            this.lecture = undefined;
            this.entries.set([]);
        } else if (exerciseMatch && pending?.exerciseId) {
            this.exerciseSession.select(courseId, pending.unitId);
            this.currentId.set(pending.unitId);
            this.pending.set(undefined);
        } else if (lectureMatch && !pending && this.current()?.exerciseId) {
            this.stop();
        }
    }

    /** Protect explicit navigation from the lecture bar as well as countdown expiry. */
    guardExercise(destroyRef: DestroyRef, safe: () => boolean): void {
        this.leaveCheck = safe;
        destroyRef.onDestroy(() => {
            if (this.leaveCheck === safe) {
                this.leaveCheck = undefined;
            }
        });
    }

    private mayLeaveExercise(): boolean {
        return !this.current()?.exerciseId || !this.leaveCheck || this.leaveCheck() || window.confirm(this.injector.get(TranslateService).instant('pendingChanges'));
    }

    followCitation(id: number, page?: number): void {
        if (!this.active()) {
            return;
        }
        const target = this.entry(id);
        if (!target || target.exerciseId) {
            this.stop();
            return;
        }
        if (this.currentId() !== id) {
            void this.open(target, false, false);
        }
        if (page !== undefined) {
            this.slides.set(true);
        }
    }

    private interrupted(): boolean {
        return document.hidden || !!document.activeElement?.closest('input:not([type="checkbox"]), textarea, [contenteditable="true"], [aria-modal="true"]');
    }

    /** A fresh end event is required. Never infer completion from an old checkmark or the initial result. */
    finish(id: number, safeToLeave: () => boolean = () => true): void {
        if (id !== this.current()?.id || this.finished() || !safeToLeave()) {
            return;
        }
        if (this.current()?.exerciseId) {
            this.exerciseSession.select(this.data()!.courseId);
        }
        this.finished.set(true);
        if (!this.destination(1) || !this.autoplay() || this.interrupted()) {
            return;
        }
        this.changed.set(false);
        this.seconds.set(8);
        this.timer = setInterval(() => {
            if (this.interrupted() || !safeToLeave()) {
                this.stay();
            } else if (this.seconds() === 1) {
                void this.advance(1, safeToLeave);
            } else {
                this.seconds.update((seconds) => seconds! - 1);
            }
        }, 1000);
    }

    stay(): void {
        clearInterval(this.timer);
        this.seconds.set(undefined);
        this.countdownGeneration++;
    }

    replaying(): void {
        this.stay();
        this.finished.set(false);
    }

    private destination(direction: -1 | 1): Destination | undefined {
        const unit = direction === -1 ? this.entries()[this.index() - 1] : this.next();
        if (unit) {
            return { lectureId: this.lecture!.id!, unitId: unit.id, exerciseId: unit.exerciseId };
        }
        const lecture = this.nextLecture();
        if (direction === 1 && lecture?.lectureId && lecture.unitId && !lecture.releaseDate) {
            return { lectureId: lecture.lectureId, unitId: lecture.unitId };
        }
        return undefined;
    }

    private matches(expected: Destination | undefined, target: Destination): boolean {
        return expected?.lectureId === target.lectureId && expected.unitId === target.unitId && expected.exerciseId === target.exerciseId;
    }

    /** Re-check visibility and order immediately before leaving a unit, including during countdown expiry. */
    async advance(direction: -1 | 1 = 1, safeToLeave?: () => boolean): Promise<void> {
        const before = this.current();
        if (!before || this.transitioning()) {
            return;
        }
        this.stay();
        const generation = this.countdownGeneration;
        const expected = this.destination(direction);
        this.transitioning.set(true);
        try {
            const data = await this.fetch(this.lecture!.id!);
            if (generation !== this.countdownGeneration || (safeToLeave && (this.interrupted() || !safeToLeave()))) {
                return;
            }
            if (!data || data.courseId !== this.data()?.courseId) {
                this.changed.set(true);
                return;
            }
            if (!this.refreshSequence(data, before)) {
                if (before.exerciseId && this.active()) {
                    await this.refreshWhileEditing(data, generation);
                }
                return;
            }
            const target = this.destination(direction);
            // Refreshing a release date must never send a student to a newly visible destination.
            if (!target || !this.matches(expected, target)) {
                this.changed.set(!!expected);
                return;
            }
            if (!safeToLeave && !this.mayLeaveExercise()) {
                return;
            }
            await this.goTo(target);
        } finally {
            this.transitioning.set(false);
        }
    }

    private async goTo(target: Destination): Promise<void> {
        if (target.lectureId === this.lecture?.id) {
            await this.open(this.entry(target.unitId)!);
        } else {
            await this.navigate(target);
        }
    }

    private refreshSequence(data: LecturePlayback, before: Entry): boolean {
        const revisions = new Map(data.units.map(({ unitId, mediaRevision }) => [unitId, mediaRevision ?? undefined]));
        if (!revisions.has(before.id)) {
            this.stop();
            this.reloadLecture.update((value) => value + 1);
            return false;
        }
        // Keep mounted players on their original history until the recording details refresh.
        const mediaChanged = this.entries().some(({ id, history }) => revisions.has(id) && revisions.get(id) !== history?.mediaRevision);
        if (!mediaChanged) {
            this.update(data);
        }
        if (!mediaChanged && this.entries().length === data.units.length) {
            return true;
        }
        if (!before.exerciseId) {
            this.reloadLecture.update((value) => value + 1);
        }
        this.changed.set(true);
        return false;
    }

    /** Lecture details are not mounted while an exercise is open. Refresh without leaving the editor. */
    private async refreshWhileEditing(data: LecturePlayback, generation: number): Promise<void> {
        const { LectureService } = await import('app/lecture/manage/services/lecture.service');
        if (generation !== this.countdownGeneration) {
            return;
        }
        const refreshed = await firstValueFrom(this.injector.get(LectureService).findWithDetails(this.lecture!.id!)).catch(() => undefined);
        if (generation === this.countdownGeneration && refreshed && refreshed.id === this.lecture?.id) {
            this.lecture = refreshed;
            this.update(data);
        }
    }

    async exit(): Promise<void> {
        const current = this.current();
        this.stay();
        if (!this.mayLeaveExercise()) {
            return;
        }
        if (current?.exerciseId && !(await this.router.navigate(['/courses', this.data()!.courseId, 'lectures', this.lecture!.id], { queryParams: { unit: current.id } }))) {
            return;
        }
        this.stop();
    }

    private stop(): void {
        this.stay();
        this.pending.set(undefined);
        this.current()?.history?.flush();
        if (this.ownsFullscreen && document.fullscreenElement === document.documentElement) {
            void document.exitFullscreen().catch(() => undefined);
        }
        this.ownsFullscreen = false;
        this.currentId.set(undefined);
    }
}
