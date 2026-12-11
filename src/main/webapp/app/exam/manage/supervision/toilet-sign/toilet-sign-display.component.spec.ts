import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { RouterLink } from '@angular/router';
import type { IconDefinition } from '@fortawesome/fontawesome-svg-core';
import { faCircleMinus } from '@fortawesome/free-solid-svg-icons/faCircleMinus';
import { faCheck } from '@fortawesome/free-solid-svg-icons/faCheck';
import { faXmark } from '@fortawesome/free-solid-svg-icons/faXmark';
import { MockDirective, MockPipe } from 'ng-mocks';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ToiletSignDisplayComponent, type ToiletSignDisplayError } from 'app/exam/manage/supervision/toilet-sign/toilet-sign-display.component';
import type { ToiletSignActionError } from 'app/exam/manage/supervision/toilet-sign/toilet-sign-board';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import type { ExamSupervisionRoom } from 'app/openapi/model/exam-supervision-room';
import type { ExamToiletSignGroup, ExamToiletSignGroupStatusEnum } from 'app/openapi/model/exam-toilet-sign-group';

/**
 * The strings the spec asserts on.
 *
 * The template renders through the translate pipe, so the spec replaces it with this small deterministic map
 * instead of relying on the real translation files. A key without an entry is returned unchanged, which keeps the
 * structural assertions independent of the copy.
 */
const TRANSLATIONS: Record<string, string> = {
    'artemisApp.examSupervision.toiletSign.heading': 'Toilet',
    'artemisApp.examSupervision.toiletSign.syncedRooms': 'Synced rooms',
    'artemisApp.examSupervision.toiletSign.controls': 'Toilet sign controls',
    'artemisApp.examSupervision.toiletSign.occupancy': 'Toilet occupation',
    'artemisApp.examSupervision.toiletSign.statusFree': 'Free',
    'artemisApp.examSupervision.toiletSign.statusOccupied': 'Occupied',
    'artemisApp.examSupervision.toiletSign.statusClosed': 'Closed',
    'artemisApp.examSupervision.toiletSign.instructionFree': 'Raise your hand and wait for a supervisor',
    'artemisApp.examSupervision.toiletSign.instructionOccupied': 'Please wait until the sign shows FREE.',
    'artemisApp.examSupervision.toiletSign.instructionClosed': 'Toilet visits are no longer possible',
    'artemisApp.examSupervision.toiletSign.close': 'Close toilets',
    'artemisApp.examSupervision.toiletSign.reopen': 'Reopen toilets',
    'artemisApp.examSupervision.toiletSign.lockedByOther': '{{ room }} holds the lock',
    'artemisApp.examSupervision.toiletSign.loadError': 'The toilet sign could not be loaded.',
    'artemisApp.examSupervision.toiletSign.forbidden': 'You no longer have access. Ask an instructor.',
    'artemisApp.examSupervision.toiletSign.roomNotFound': 'This room is not part of the exam.',
    'artemisApp.examSupervision.toiletSign.offline': 'Connection lost. The sign stays as it is and will reload when the connection returns.',
    'artemisApp.examSupervision.toiletSign.error.lockedByOtherRoom': 'Another room holds the lock of the toilets. The sign was reloaded.',
    'artemisApp.examSupervision.toiletSign.error.toiletsClosed': 'The toilets are closed. The sign was reloaded.',
    'artemisApp.examSupervision.toiletSign.error.groupNotFree': 'Rooms can only change their group while their toilets are free.',
    'artemisApp.examSupervision.toiletSign.error.toiletSignsBusy': 'The toilet signs are being changed right now. Please try again.',
    'artemisApp.examSupervision.toiletSign.error.roomNotInExam': 'A synced room does not belong to this exam.',
    'artemisApp.examSupervision.toiletSign.error.generic': 'The change could not be saved. Please try again.',
    'artemisApp.examSupervision.projector.back': 'Back to projector views',
};

/** Interpolates the fixture strings the way ngx-translate does, so the room sentence can be asserted as text. */
function translate(key: string, args?: object): string {
    const template = TRANSLATIONS[key];
    if (template === undefined) {
        return key;
    }
    const values = args as Record<string, unknown> | undefined;
    return template.replace(/{{ (\w+) }}/g, (match, name: string) => {
        const value = values?.[name];
        return value === undefined ? match : String(value);
    });
}

/** The rooms of the supervision context; 99 is deliberately absent so the numeric fallback can be asserted. */
const ROOMS: ExamSupervisionRoom[] = [
    { id: 7, roomNumber: '5602.EG.001', name: 'Friedrich L. Bauer Hörsaal', building: '5602' },
    { id: 9, roomNumber: '5602.EG.002', name: 'Hans Fischer Hörsaal', building: '5602' },
    { id: 11, roomNumber: '0101.02.179', name: 'Wilhelm-Nusselt-Hörsaal', building: '0101' },
];

/** Builds a group of the given status, typed as the generated model. */
function groupOf(status: ExamToiletSignGroupStatusEnum, roomIds: number[] = [7, 9], lockHolderRoomId?: number): ExamToiletSignGroup {
    return { roomIds, status, lockHolderRoomId };
}

/** The fixtures of the cases the sign has to render. */
const FREE = groupOf('FREE');
const OCCUPIED_BY_ME = groupOf('OCCUPIED', [7, 9], 7);
const OCCUPIED_BY_OTHER = groupOf('OCCUPIED', [7, 9], 9);
const CLOSED = groupOf('CLOSED');

describe('ToiletSignDisplayComponent', () => {
    let fixture: ComponentFixture<ToiletSignDisplayComponent>;

    const defaults = {
        group: FREE,
        rooms: ROOMS,
        ownRoomId: 7,
        offline: false,
        pending: false,
    };

    /** Creates the display with the defaults overridden by the given signal inputs. */
    const render = (overrides: Record<string, unknown> = {}): ComponentFixture<ToiletSignDisplayComponent> => {
        fixture = TestBed.createComponent(ToiletSignDisplayComponent);
        for (const [name, value] of Object.entries({ ...defaults, ...overrides })) {
            fixture.componentRef.setInput(name, value);
        }
        fixture.detectChanges();
        return fixture;
    };

    const query = (testId: string) => fixture.debugElement.query(By.css(`[data-testid="${testId}"]`));
    const queryAll = (testId: string) => fixture.debugElement.queryAll(By.css(`[data-testid="${testId}"]`));
    const textOf = (testId: string): string => query(testId).nativeElement.textContent.trim();
    const enabled = (testId: string): boolean => !query(testId).nativeElement.disabled;

    beforeEach(() => {
        TestBed.configureTestingModule({ imports: [ToiletSignDisplayComponent] }).overrideComponent(ToiletSignDisplayComponent, {
            remove: { imports: [RouterLink, ArtemisTranslatePipe] },
            add: { imports: [MockDirective(RouterLink), MockPipe(ArtemisTranslatePipe, translate)] },
        });
    });

    it.each<{
        status: ExamToiletSignGroupStatusEnum;
        group: ExamToiletSignGroup;
        word: string;
        instruction: string;
        icon: IconDefinition;
        className: string;
    }>([
        {
            status: 'FREE',
            group: FREE,
            word: 'Free',
            instruction: 'Raise your hand and wait for a supervisor',
            icon: faCheck,
            className: 'status-free',
        },
        {
            status: 'OCCUPIED',
            group: OCCUPIED_BY_ME,
            word: 'Occupied',
            instruction: 'Please wait until the sign shows FREE.',
            icon: faXmark,
            className: 'status-occupied',
        },
        {
            status: 'CLOSED',
            group: CLOSED,
            word: 'Closed',
            instruction: 'Toilet visits are no longer possible',
            icon: faCircleMinus,
            className: 'status-closed',
        },
    ])('should render the $status sign with its word, icon, instruction and badge', ({ status, group, word, instruction, icon, className }) => {
        render({ group });

        expect(textOf('toilet-sign-word')).toBe(word);
        expect(textOf('toilet-sign-word')).not.toBe(status);
        expect(textOf('toilet-sign-instruction')).toBe(instruction);
        expect(query('toilet-sign-icon').componentInstance.icon()).toBe(icon);
        expect(query('toilet-sign-word').nativeElement.classList).toContain(className);
        expect(query('toilet-sign-icon').nativeElement.classList).toContain(className);
        expect(query('toilet-sign-badge').nativeElement.classList).toContain(className);
        expect(textOf('toilet-sign-badge')).toBe('WC');
        expect(query('toilet-sign-header')).toBeTruthy();
    });

    it('should render one chip per group room in board order and mark the lock holder', () => {
        render({ group: OCCUPIED_BY_OTHER });

        const chips = queryAll('toilet-sign-room-chip');
        expect(chips.map((chip) => chip.nativeElement.textContent.trim())).toEqual(['5602.EG.001', '5602.EG.002']);
        expect(chips[0].nativeElement.classList).not.toContain('toilet-sign-room-chip-holder');
        expect(chips[1].nativeElement.classList).toContain('toilet-sign-room-chip-holder');
        expect(chips[1].nativeElement.getAttribute('aria-label')).toBe('5602.EG.002 holds the lock');
    });

    it('should mark the own room when it holds the lock', () => {
        render({ group: OCCUPIED_BY_ME });

        const chips = queryAll('toilet-sign-room-chip');
        expect(chips[0].nativeElement.classList).toContain('toilet-sign-room-chip-holder');
        expect(chips[1].nativeElement.classList).not.toContain('toilet-sign-room-chip-holder');
    });

    it('should render the plain number for a group room the context does not know', () => {
        render({ group: groupOf('FREE', [7, 99]) });

        const labels = queryAll('toilet-sign-room-chip').map((chip) => chip.nativeElement.textContent.trim());
        expect(labels).toEqual(['5602.EG.001', '99']);
    });

    it('should emit OCCUPIED from the free sign and nothing for the already active side', () => {
        render({ group: FREE });
        const emitted = vi.fn();
        fixture.componentInstance.setStatus.subscribe(emitted);

        query('toilet-sign-occupied').nativeElement.click();
        query('toilet-sign-free').nativeElement.click();

        expect(emitted).toHaveBeenCalledTimes(1);
        expect(emitted).toHaveBeenCalledWith('OCCUPIED');
    });

    it('should emit FREE from the occupied sign and nothing for the already active side', () => {
        render({ group: OCCUPIED_BY_ME });
        const emitted = vi.fn();
        fixture.componentInstance.setStatus.subscribe(emitted);

        query('toilet-sign-free').nativeElement.click();
        query('toilet-sign-occupied').nativeElement.click();

        expect(emitted).toHaveBeenCalledTimes(1);
        expect(emitted).toHaveBeenCalledWith('FREE');
    });

    it('should emit CLOSED from the close control while the sign is free or occupied', () => {
        render({ group: FREE });
        const freeEmitted = vi.fn();
        fixture.componentInstance.setStatus.subscribe(freeEmitted);
        query('toilet-sign-close').nativeElement.click();
        expect(freeEmitted).toHaveBeenCalledWith('CLOSED');

        render({ group: OCCUPIED_BY_ME });
        const occupiedEmitted = vi.fn();
        fixture.componentInstance.setStatus.subscribe(occupiedEmitted);
        query('toilet-sign-close').nativeElement.click();
        expect(occupiedEmitted).toHaveBeenCalledWith('CLOSED');
    });

    it('should show exactly the reopen control while closed and emit FREE from it', () => {
        render({ group: CLOSED });
        const emitted = vi.fn();
        fixture.componentInstance.setStatus.subscribe(emitted);

        expect(query('toilet-sign-controls').queryAll(By.css('button'))).toHaveLength(1);
        expect(query('toilet-sign-free')).toBeNull();
        expect(query('toilet-sign-occupied')).toBeNull();
        expect(query('toilet-sign-close')).toBeNull();

        query('toilet-sign-reopen').nativeElement.click();

        expect(emitted).toHaveBeenCalledWith('FREE');
    });

    it('should keep the switch visible but dead while another room holds the lock, naming the holder', () => {
        render({ group: OCCUPIED_BY_OTHER });

        expect(query('toilet-sign-free')).toBeTruthy();
        expect(query('toilet-sign-occupied')).toBeTruthy();
        expect(enabled('toilet-sign-free')).toBe(false);
        expect(enabled('toilet-sign-occupied')).toBe(false);
        expect(enabled('toilet-sign-close')).toBe(true);
        expect(textOf('toilet-sign-lock-note')).toBe('5602.EG.002 holds the lock');
    });

    it('should keep the switch enabled and the lock note absent while the own room holds the lock', () => {
        render({ group: OCCUPIED_BY_ME });

        expect(enabled('toilet-sign-free')).toBe(true);
        expect(enabled('toilet-sign-occupied')).toBe(true);
        expect(query('toilet-sign-lock-note')).toBeNull();
    });

    it('should disable every control and show the banner when offline', () => {
        render({ offline: true });

        expect(textOf('toilet-sign-offline')).toBe('Connection lost. The sign stays as it is and will reload when the connection returns.');
        expect(textOf('toilet-sign-word')).toBe('Free');
        for (const testId of ['toilet-sign-free', 'toilet-sign-occupied', 'toilet-sign-close']) {
            expect(enabled(testId)).toBe(false);
        }
    });

    it('should disable every control while an action is pending', () => {
        render({ pending: true });

        for (const testId of ['toilet-sign-free', 'toilet-sign-occupied', 'toilet-sign-close']) {
            expect(enabled(testId)).toBe(false);
        }
    });

    it.each<[ToiletSignDisplayError, string]>([
        ['loadError', 'The toilet sign could not be loaded.'],
        ['forbidden', 'You no longer have access. Ask an instructor.'],
        ['roomNotFound', 'This room is not part of the exam.'],
    ])('should render the %s state with a back link and no sign', (error, message) => {
        render({ error });

        expect(query('toilet-sign-error').nativeElement.textContent).toContain(message);
        expect(query('toilet-sign-back')).toBeTruthy();
        expect(query('toilet-sign-word')).toBeNull();
        expect(query('toilet-sign-controls')).toBeNull();
    });

    it.each<[ToiletSignActionError, string]>([
        ['lockedByOtherRoom', 'Another room holds the lock of the toilets. The sign was reloaded.'],
        ['toiletsClosed', 'The toilets are closed. The sign was reloaded.'],
        ['groupNotFree', 'Rooms can only change their group while their toilets are free.'],
        ['toiletSignsBusy', 'The toilet signs are being changed right now. Please try again.'],
        ['roomNotInExam', 'A synced room does not belong to this exam.'],
        ['generic', 'The change could not be saved. Please try again.'],
    ])('should render the mapped sentence for an action error %s', (actionError, message) => {
        render({ actionError });

        expect(textOf('toilet-sign-action-error')).toBe(message);
        expect(textOf('toilet-sign-word')).toBe('Free');
    });

    it('should render no action error after a successful action', () => {
        render({ group: FREE });

        expect(query('toilet-sign-action-error')).toBeNull();
    });
});
