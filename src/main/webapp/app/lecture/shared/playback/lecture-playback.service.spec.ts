import { DestroyRef } from '@angular/core';
import { TranslateService } from '@ngx-translate/core';
import { LectureService } from 'app/lecture/manage/services/lecture.service';
import { TestBed } from '@angular/core/testing';
import { NavigationEnd, NavigationStart, Router } from '@angular/router';
import { Subject, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { LecturePlaybackApi } from 'app/openapi/api/lecture-playback-api';
import { LecturePlayback } from 'app/openapi/model/lecture-playback';
import { Lecture } from 'app/lecture/shared/entities/lecture.model';
import { LectureUnitType } from 'app/lecture/shared/entities/lecture-unit/lectureUnit.model';
import { ExerciseUnit } from 'app/lecture/shared/entities/lecture-unit/exerciseUnit.model';
import { LtiService } from 'app/foundation/service/lti.service';
import { LecturePlaybackService } from './lecture-playback.service';
import { AccountService } from 'app/core/auth/account.service';
import { LectureExerciseSessionService } from './lecture-exercise-session.service';

describe('LecturePlaybackService', () => {
    const events = new Subject<NavigationEnd | NavigationStart>();
    const get = vi.fn<LecturePlaybackApi['getLecturePlayback']>();
    const findWithDetails = vi.fn();
    const navigate = vi.fn().mockResolvedValue(true);
    let playback: LecturePlaybackService;
    const exercise: ExerciseUnit = {
        id: 20,
        type: LectureUnitType.EXERCISE,
        exercise: { id: 9, title: 'Search', numberOfAssessmentsOfCorrectionRounds: [], secondCorrectionEnabled: false, studentAssignedTeamIdComputed: false },
    };
    const lecture: Lecture = { id: 6, lectureUnits: [{ id: 30, type: LectureUnitType.TEXT }, exercise, { id: 10, type: LectureUnitType.ATTACHMENT_VIDEO }, { id: 40 }] };
    const data: LecturePlayback = { courseId: 1, units: [{ unitId: 10, mediaRevision: 'a' }, { unitId: 30 }, { unitId: 20 }] };
    function route(url: string) {
        events.next(new NavigationStart(1, url));
        events.next(new NavigationEnd(1, url, url));
    }
    beforeEach(async () => {
        vi.useFakeTimers();
        get.mockReturnValue(of(data));
        TestBed.configureTestingModule({
            providers: [
                LecturePlaybackService,
                { provide: AccountService, useValue: { userIdentity: () => ({ id: 33 }) } },
                { provide: LectureService, useValue: { findWithDetails } },
                { provide: TranslateService, useValue: { instant: () => 'Discard changes?' } },
                { provide: LecturePlaybackApi, useValue: { getLecturePlayback: get } },
                { provide: Router, useValue: { events, navigate } },
            ],
        });
        playback = TestBed.inject(LecturePlaybackService);
        await playback.load(lecture, 1);
    });
    afterEach(() => {
        TestBed.inject(LectureExerciseSessionService).select(1);
        vi.useRealTimers();
        vi.clearAllMocks();
    });

    it('resumes a video from Home only after rechecking the current release and cursor', async () => {
        route('/courses/1/home');
        playback.resumeFromHome(1, { lectureId: 6, unitId: 10 });
        expect(playback.openingLecture()).toBe(true);
        expect(navigate).toHaveBeenCalledWith(['/courses', 1, 'lectures', 6]);
        route('/courses/1/lectures/6');
        get.mockReturnValueOnce(
            of({ courseId: 1, units: [{ unitId: 10, mediaRevision: 'a', progress: { position: 23, duration: 60, watchedSeconds: 20, version: 1, updatedAt: '2027-01-01' } }] }),
        );
        await playback.load(lecture, 1);
        expect(playback.openingLecture()).toBe(false);
        expect(playback.current()?.history?.resumeAt()).toBe(23);
        expect(playback.playOnLoad()).toBe(true);
        route('/courses/1/home');
        playback.resumeFromHome(1, { lectureId: 6, unitId: 10 });
        route('/courses/1/lectures/6');
        await playback.load(lecture, 1);
        expect(playback.openingLecture()).toBe(false);
        expect(playback.active()).toBe(false);
    });

    it('reopens exercise details from Home and clears the bookmark when the exercise ends', async () => {
        const marker = TestBed.inject(LectureExerciseSessionService);
        playback.start(20);
        route('/courses/1/exercises/9');
        route('/courses/1/home');
        expect(marker.current(1)).toBe(20);
        expect(marker.current(2)).toBeUndefined();
        playback.resumeFromHome(1, { lectureId: 6, unitId: 20, exerciseId: 9 });
        route('/courses/1/lectures/6');
        await playback.load(lecture, 1);
        expect(navigate).toHaveBeenLastCalledWith(['/courses', 1, 'exercises', 9], { queryParams: { lecturePlayback: true } });
        expect(playback.openingLecture()).toBe(true);
        route('/courses/1/exercises/9');
        expect(playback.openingLecture()).toBe(false);
        expect(playback.current()?.exerciseId).toBe(9);
        playback.finish(20);
        expect(marker.current(1)).toBeUndefined();
    });

    it('follows authorized order and advances exactly once after eight seconds', async () => {
        playback.start(40);
        expect(playback.active()).toBe(false);
        playback.start(10);
        expect(playback.slides()).toBe(false);
        playback.finish(30);
        expect(playback.seconds()).toBeUndefined();
        playback.finish(10);
        await vi.advanceTimersByTimeAsync(7000);
        expect(playback.seconds()).toBe(1);
        playback.finish(10);
        await vi.advanceTimersByTimeAsync(1000);
        expect(playback.current()?.id).toBe(30);
        expect(playback.seconds()).toBeUndefined();
        expect(navigate).not.toHaveBeenCalled();
    });

    it('distinguishes a focused playback switch from typing in Iris', () => {
        const input = document.createElement('input');
        document.body.append(input);
        try {
            playback.start(10);
            input.focus();
            playback.finish(10);
            expect(playback.seconds()).toBeUndefined();
            playback.replaying();
            input.type = 'checkbox';
            input.focus();
            playback.finish(10);
            expect(playback.seconds()).toBe(8);
        } finally {
            input.remove();
        }
    });

    it('respects cancellation, disabled autoplay, replay and edits', async () => {
        playback.start(10);
        playback.finish(10);
        playback.stay();
        playback.finish(10);
        expect(playback.seconds()).toBeUndefined();
        playback.replaying();
        playback.autoplay.set(false);
        playback.finish(10);
        expect(playback.seconds()).toBeUndefined();
        playback.replaying();
        playback.autoplay.set(true);
        let clean = true;
        playback.finish(10, () => clean);
        clean = false;
        await vi.advanceTimersByTimeAsync(9000);
        expect(playback.current()?.id).toBe(10);
        expect(playback.seconds()).toBeUndefined();
    });

    it('stops at a scheduled unit and waits across lectures with Auto-next off', async () => {
        const scheduled = '2030-01-01T09:00:00Z';
        get.mockReturnValue(
            of({ courseId: 1, units: [{ unitId: 10, nextReleaseDate: scheduled }, { unitId: 30 }], nextLecture: { lectureId: 8, unitId: 15, title: 'Recursion' } }),
        );
        await playback.load(lecture, 1);
        playback.start(10);
        playback.finish(10);
        expect(playback.releaseDate()).toBe(scheduled);
        expect(playback.next()).toBeUndefined();
        expect(playback.nextLecture()).toBeUndefined();
        playback.autoplay.set(false);
        playback.start(30);
        playback.finish(30);
        await vi.advanceTimersByTimeAsync(10000);
        expect(navigate).not.toHaveBeenCalled();
        await playback.advance();
        expect(navigate).toHaveBeenCalledWith(['/courses', 1, 'lectures', 8]);
        route('/courses/1/lectures/8');
        get.mockReturnValue(of({ courseId: 1, units: [{ unitId: 15 }] }));
        await playback.load({ id: 8, lectureUnits: [{ id: 15 }] }, 1);
        expect(playback.current()?.id).toBe(15);
    });

    it('counts down across lectures and enters the first released unit without starting a quiz', async () => {
        get.mockReturnValue(of({ courseId: 1, units: [{ unitId: 30 }], nextLecture: { lectureId: 8, unitId: 20, title: 'Search' } }));
        await playback.load(lecture, 1);
        playback.start(30);
        playback.finish(30);
        await vi.advanceTimersByTimeAsync(7000);
        expect(playback.seconds()).toBe(1);
        expect(navigate).not.toHaveBeenCalled();
        await vi.advanceTimersByTimeAsync(1000);
        expect(navigate).toHaveBeenCalledExactlyOnceWith(['/courses', 1, 'lectures', 8]);
        route('/courses/1/lectures/8');
        get.mockReturnValue(of({ courseId: 1, units: [{ unitId: 20 }] }));
        await playback.load({ id: 8, lectureUnits: [exercise] }, 1);
        expect(navigate).toHaveBeenLastCalledWith(['/courses', 1, 'exercises', 9], { queryParams: { lecturePlayback: true } });
    });

    it('respects Stay here and does not substitute a different next lecture at expiry', async () => {
        const last = { courseId: 1, units: [{ unitId: 30 }] };
        get.mockReturnValue(of({ ...last, nextLecture: { lectureId: 8, unitId: 50 } }));
        await playback.load(lecture, 1);
        playback.start(30);
        playback.finish(30);
        expect(playback.seconds()).toBe(8);
        playback.stay();
        await vi.advanceTimersByTimeAsync(9000);
        expect(navigate).not.toHaveBeenCalled();
        playback.replaying();
        playback.finish(30);
        get.mockReturnValue(of({ ...last, nextLecture: { lectureId: 9, unitId: 51 } }));
        await vi.advanceTimersByTimeAsync(8000);
        expect(navigate).not.toHaveBeenCalled();
        expect(playback.changed()).toBe(true);
        expect(playback.nextLecture()?.lectureId).toBe(9);
    });

    it('shows an announced lecture date and waits for a new action after release', async () => {
        const releaseDate = '2030-01-01T10:00:00Z';
        get.mockReturnValue(of({ courseId: 1, units: [{ unitId: 30 }], nextLecture: { releaseDate } }));
        await playback.load(lecture, 1);
        playback.start(30);
        playback.finish(30);
        expect(playback.seconds()).toBeUndefined();
        expect(playback.releaseDate()).toBe(releaseDate);
        get.mockReturnValue(of({ courseId: 1, units: [{ unitId: 30 }], nextLecture: { lectureId: 8, unitId: 50 } }));
        await playback.advance();
        expect(playback.nextLecture()?.lectureId).toBe(8);
        expect(playback.changed()).toBe(false);
        expect(navigate).not.toHaveBeenCalled();
    });

    it('uses the bare details route, keeps quiz redirects, and restores the previous reading', async () => {
        playback.start(30);
        await playback.advance();
        expect(navigate).toHaveBeenCalledWith(['/courses', 1, 'exercises', 9], { queryParams: { lecturePlayback: true } });
        route('/courses/1/exercises/9');
        route('/courses/1/exercises/quiz-exercises/9/practice');
        expect(playback.current()?.exerciseId).toBe(9);
        await playback.advance(-1);
        expect(navigate).toHaveBeenLastCalledWith(['/courses', 1, 'lectures', 6]);
        route('/courses/1/lectures/6');
        await playback.load(lecture, 1);
        expect(playback.current()?.id).toBe(30);
        expect(navigate).toHaveBeenCalledTimes(2);
    });

    it('stops playback when leaving an exercise for the course exercise list', async () => {
        playback.start(30);
        await playback.advance();
        route('/courses/1/exercises/9');
        expect(playback.current()?.exerciseId).toBe(9);

        route('/courses/1/exercises');
        expect(playback.active()).toBe(false);
        expect(playback.entries()).toEqual([]);
    });

    it('drops the session on unrelated navigation and ignores late completion', async () => {
        playback.start(10);
        playback.finish(10);
        route('/courses/1/exams/1');
        playback.finish(10);
        await vi.advanceTimersByTimeAsync(9000);
        expect(playback.active()).toBe(false);
        expect(navigate).not.toHaveBeenCalled();
    });

    it('does not skip to a different target after order or access changes', async () => {
        playback.start(10);
        playback.finish(10);
        get.mockReturnValueOnce(of({ courseId: 1, units: [{ unitId: 10, mediaRevision: 'a' }, { unitId: 20 }] }));
        await vi.advanceTimersByTimeAsync(8000);
        expect(playback.current()?.id).toBe(10);
        expect(playback.changed()).toBe(true);
        expect(navigate).not.toHaveBeenCalled();
        get.mockReturnValueOnce(throwError(() => new Error('offline')));
        await playback.advance();
        expect(navigate).not.toHaveBeenCalled();
    });

    it.each([
        { current: 30, initial: 'a', replacement: 'b' },
        { current: 10, initial: 'a', replacement: 'b' },
        { current: 10, initial: 'a', replacement: undefined },
        { current: 30, initial: undefined, replacement: 'b' },
    ])('keeps unit $current open until details refresh for revision $initial to $replacement', async ({ current, initial, replacement }) => {
        const sequence = (mediaRevision?: string) => of({ courseId: 1, units: [{ unitId: 30 }, { unitId: 10, mediaRevision }, { unitId: 20 }] });
        get.mockReturnValue(sequence(initial));
        await playback.load(lecture, 1);
        playback.start(current);
        const history = playback.entry(10)?.history;
        get.mockReturnValue(sequence(replacement));
        await playback.advance();
        expect(playback.current()?.id).toBe(current);
        expect(playback.entry(10)?.history).toBe(history);
        expect(playback.entry(10)?.history?.mediaRevision).toBe(initial);
        expect(playback.reloadLecture()).toBe(1);
        expect(playback.changed()).toBe(true);
        expect(navigate).not.toHaveBeenCalled();

        await playback.load(lecture, 1);
        expect(playback.entry(10)?.history?.mediaRevision).toBe(replacement);
    });

    it('refreshes a replaced video without leaving an open exercise', async () => {
        get.mockReturnValue(of({ courseId: 1, units: [{ unitId: 20 }, { unitId: 10, mediaRevision: 'a' }] }));
        await playback.load(lecture, 1);
        playback.start(20);
        route('/courses/1/exercises/9');
        playback.guardExercise(TestBed.inject(DestroyRef), () => false);
        navigate.mockClear();
        const replacement = { id: 10, type: LectureUnitType.ATTACHMENT_VIDEO, videoSource: 'new.mp4' };
        findWithDetails.mockReturnValue(of({ id: 6, lectureUnits: [exercise, replacement] }));
        get.mockReturnValue(of({ courseId: 1, units: [{ unitId: 20 }, { unitId: 10, mediaRevision: 'b' }] }));
        await playback.advance();
        expect(findWithDetails).toHaveBeenCalledWith(6);
        expect(playback.next()?.unit).toBe(replacement);
        expect(playback.next()?.history?.mediaRevision).toBe('b');
        expect(playback.current()?.id).toBe(20);
        expect(navigate).not.toHaveBeenCalled();
    });

    it('cancels a transition if a build starts during the access check', async () => {
        const response = new Subject<LecturePlayback>();
        get.mockReturnValueOnce(response);
        let safe = true;
        playback.start(10);
        playback.finish(10, () => safe);
        await vi.advanceTimersByTimeAsync(8000);
        safe = false;
        response.next(data);
        await vi.advanceTimersByTimeAsync(1);
        expect(playback.current()?.id).toBe(10);
    });

    it('does not start a timer while a student is already typing', () => {
        const input = document.createElement('textarea');
        document.body.append(input);
        try {
            playback.start(10);
            input.focus();
            playback.finish(10);
            expect(playback.seconds()).toBeUndefined();
        } finally {
            input.remove();
        }
    });

    it('confirms discarding exercise changes before manual navigation', async () => {
        playback.start(20);
        route('/courses/1/exercises/9');
        playback.guardExercise(TestBed.inject(DestroyRef), () => false);
        navigate.mockClear();
        const confirm = vi.spyOn(window, 'confirm').mockReturnValue(false);
        try {
            await playback.exit();
            await playback.advance(-1);
            expect(navigate).not.toHaveBeenCalled();
            expect(playback.current()?.exerciseId).toBe(9);
            confirm.mockReturnValue(true);
            await playback.advance(-1);
            expect(navigate).toHaveBeenCalledExactlyOnceWith(['/courses', 1, 'lectures', 6]);
        } finally {
            confirm.mockRestore();
        }
    });

    it('refreshes a newly released reading without unmounting a routed exercise', async () => {
        playback.start(20);
        route('/courses/1/exercises/9');
        get.mockReturnValue(of({ courseId: 1, units: [...data.units, { unitId: 50 }] }));
        findWithDetails.mockReturnValue(of({ id: 6, lectureUnits: [...lecture.lectureUnits!, { id: 50, type: LectureUnitType.TEXT }] }));
        navigate.mockClear();
        await playback.advance();
        expect(findWithDetails).toHaveBeenCalledWith(6);
        expect(playback.next()?.id).toBe(50);
        expect(playback.changed()).toBe(true);
        playback.finish(20);
        expect(playback.changed()).toBe(false);
        expect(playback.current()?.id).toBe(20);
        expect(navigate).not.toHaveBeenCalled();
        await playback.advance();
        expect(navigate).toHaveBeenCalledExactlyOnceWith(['/courses', 1, 'lectures', 6]);
    });

    it('opens cited slides in the right unit and falls back to the list for an exercise', () => {
        playback.start(30);
        playback.followCitation(10, 4);
        expect(playback.current()?.id).toBe(10);
        expect(playback.slides()).toBe(true);
        expect(playback.playOnLoad()).toBe(false);
        playback.followCitation(20);
        expect(playback.active()).toBe(false);
        expect(navigate).not.toHaveBeenCalled();
    });

    it('excludes tutorials and LTI launches', async () => {
        get.mockClear();
        await playback.load({ id: 7, isTutorialLecture: true, lectureUnits: [{ id: 7 }] }, 1);
        TestBed.inject(LtiService).setShownViaLti(true);
        await playback.load(lecture, 1);
        expect(get).not.toHaveBeenCalled();
        expect(playback.entries()).toHaveLength(0);
    });
});
