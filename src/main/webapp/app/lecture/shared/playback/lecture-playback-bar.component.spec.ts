import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { LecturePlaybackBarComponent } from './lecture-playback-bar.component';
import { LecturePlaybackService } from './lecture-playback.service';

describe('LecturePlaybackBarComponent', () => {
    function setup() {
        const history = { failed: signal(false), flush: vi.fn() };
        const playback = {
            current: signal<{ title: string; exerciseId?: number; history?: typeof history }>({ title: 'Objects', history }),
            index: () => 1,
            entries: () => [{}, {}],
            hasSlides: signal(true),
            slides: signal(false),
            autoplay: signal(true),
            transitioning: signal(false),
            changed: signal(false),
            releaseDate: signal<string | undefined>(undefined),
            next: signal<{ title: string } | undefined>(undefined),
            nextLecture: signal<{ title: string } | undefined>({ title: 'Inheritance' }),
            seconds: signal<number | undefined>(8),
            finished: signal(true),
            stay: vi.fn(() => playback.seconds.set(undefined)),
            advance: vi.fn(),
            exit: vi.fn(),
        };
        TestBed.configureTestingModule({
            imports: [LecturePlaybackBarComponent],
            providers: [
                { provide: LecturePlaybackService, useValue: playback },
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        });
        const fixture = TestBed.createComponent(LecturePlaybackBarComponent);
        fixture.detectChanges();
        const find = (id: string) => fixture.nativeElement.querySelector(`[data-testid="playback-${id}"]`) as HTMLButtonElement;
        return { fixture, playback, history, find };
    }

    afterEach(() => {
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    it('lets students cancel the countdown to another lecture and go on manually', () => {
        const { fixture, playback, find } = setup();
        expect(find('next-lecture').title).toBe('Inheritance');
        find('stay').click();
        fixture.detectChanges();
        expect(find('stay')).toBeNull();
        expect(playback.advance).not.toHaveBeenCalled();
        find('next-lecture').click();
        expect(playback.advance).toHaveBeenCalledOnce();
        playback.nextLecture.set(undefined);
        playback.next.set({ title: 'Methods' });
        fixture.detectChanges();
        expect(find('next').title).toBe('Methods');
        find('previous').click();
        expect(playback.advance).toHaveBeenLastCalledWith(-1);
        find('exit').click();
        expect(playback.exit).toHaveBeenCalledOnce();
    });

    it('shows slides only on request and cancels Auto-next when switched off', async () => {
        const { fixture, playback } = setup();
        await fixture.whenStable();
        fixture.nativeElement.querySelector('#playback-slides').click();
        expect(playback.slides()).toBe(true);
        fixture.nativeElement.querySelector('#playback-autoplay').click();
        expect(playback.autoplay()).toBe(false);
        expect(playback.stay).toHaveBeenCalledOnce();
    });

    it('stops countdowns on interaction, leaving fullscreen and switching tabs, and keeps Escape out of the editor', () => {
        const { fixture, playback, history } = setup();
        document.body.dispatchEvent(new Event('pointerdown', { bubbles: true }));
        document.dispatchEvent(new Event('fullscreenchange'));
        vi.spyOn(document, 'hidden', 'get').mockReturnValue(true);
        document.dispatchEvent(new Event('visibilitychange'));
        expect(history.flush).toHaveBeenCalledOnce();
        expect(playback.stay).toHaveBeenCalledTimes(3);
        const escape = () => document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
        escape();
        playback.current.set({ title: 'Quiz', exerciseId: 2 });
        fixture.detectChanges();
        escape();
        expect(playback.exit).toHaveBeenCalledOnce();
    });

    it('checks a past deadline once on a fast client clock and lets the student refresh a still scheduled item', async () => {
        vi.useFakeTimers();
        const { fixture, playback, find } = setup();
        playback.releaseDate.set(new Date(Date.now() - 2000).toISOString());
        fixture.detectChanges();
        await vi.advanceTimersByTimeAsync(1000);
        expect(playback.advance).toHaveBeenCalledOnce();
        expect(find('next-lecture')).toBeNull();
        find('refresh').click();
        expect(playback.advance).toHaveBeenCalledTimes(2);
    });

    it('offers no navigation into a scheduled lecture and checks for its release once', async () => {
        vi.useFakeTimers();
        const { fixture, playback, find } = setup();
        playback.releaseDate.set(new Date(Date.now() + 5000).toISOString());
        fixture.detectChanges();
        expect(find('next-lecture')).toBeNull();
        await vi.advanceTimersByTimeAsync(4999);
        expect(playback.advance).not.toHaveBeenCalled();
        await vi.advanceTimersByTimeAsync(1001);
        expect(playback.advance).toHaveBeenCalledOnce();
    });
});
