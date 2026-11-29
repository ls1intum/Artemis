import { provideHttpClient } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { ArtemisServerDateService } from 'app/foundation/service/server-date.service';
import { repositoryDeadlinePassed } from 'app/programming/shared/utils/repository-deadline';
import dayjs from 'dayjs/esm';
import { afterEach, expect, it, vi } from 'vitest';

afterEach(() => vi.useRealTimers());

it('reschedules an open repository deadline after the server corrects the clock', () => {
    vi.useFakeTimers();
    vi.setSystemTime(new Date('2026-10-01T10:00:00Z'));
    TestBed.configureTestingModule({ providers: [provideHttpClient()] });
    const clock = TestBed.inject(ArtemisServerDateService);
    const deadline = dayjs().add(6, 'minutes');
    const passed = TestBed.runInInjectionContext(() => repositoryDeadlinePassed(() => deadline));
    TestBed.tick();
    expect(passed()).toBe(false);

    clock.setServerDate(dayjs().add(5, 'minutes').toISOString());
    TestBed.tick();
    vi.advanceTimersByTime(60_000);
    expect(passed()).toBe(false);
    vi.advanceTimersByTime(1);
    expect(passed()).toBe(true);
});
