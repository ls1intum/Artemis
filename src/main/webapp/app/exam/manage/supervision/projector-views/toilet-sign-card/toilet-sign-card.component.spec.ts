import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { MockComponent, MockPipe } from 'ng-mocks';
import { type Mock, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ToiletSignCardComponent } from 'app/exam/manage/supervision/projector-views/toilet-sign-card/toilet-sign-card.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ArtemisNavigationUtilService } from 'app/foundation/util/navigation.utils';
import type { ExamSupervisionRoom } from 'app/openapi/model/exam-supervision-room';
import type { ExamToiletSignBoard } from 'app/openapi/model/exam-toilet-sign-board';
import type { ExamToiletSignGroup } from 'app/openapi/model/exam-toilet-sign-group';
import type { ToiletSignStatus } from 'app/openapi/model/toilet-sign-status';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';

/**
 * The strings the spec asserts on.
 *
 * The template renders through the translate pipe, so the spec replaces it with this small deterministic map
 * instead of relying on the real translation files. A key without an entry is returned unchanged, which keeps the
 * structural assertions independent of the copy.
 */
const TRANSLATIONS: Record<string, string> = {
    'artemisApp.examSupervision.toiletSign.title': 'Toilet sign',
    'artemisApp.examSupervision.toiletSign.syncLabel': 'Sync with rooms',
    'artemisApp.examSupervision.toiletSign.syncCount': '{{ synced }} of {{ rooms }} rooms',
    'artemisApp.examSupervision.toiletSign.syncSearchPlaceholder': 'Search rooms',
    'artemisApp.examSupervision.toiletSign.syncNoSelection': 'No rooms selected. This sign works on its own.',
    'artemisApp.examSupervision.toiletSign.syncNoMatches': 'No rooms match "{{ query }}".',
    'artemisApp.examSupervision.toiletSign.syncRemove': 'Remove {{ room }} from the synced rooms',
    'artemisApp.examSupervision.toiletSign.releaseLock': 'Release lock',
    'artemisApp.examSupervision.toiletSign.open': 'Open toilet sign',
    'artemisApp.examSupervision.toiletSign.lockedByOther': '{{ room }} holds the lock',
    'artemisApp.examSupervision.toiletSign.error.groupNotFree': 'Rooms can only change their group while their toilets are free.',
};

/** Interpolates the fixture strings the way ngx-translate does, so the room sentences can be asserted as text. */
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

/** The rooms of the supervision context; the selected room is the first one. */
const ROOMS: ExamSupervisionRoom[] = [
    { id: 7, roomNumber: '5602.EG.001', name: 'Friedrich L. Bauer Hörsaal', building: '5602' },
    { id: 9, roomNumber: '5602.EG.002', name: 'Hans Fischer Hörsaal', building: '5602' },
    { id: 11, roomNumber: '0101.02.179', name: 'Wilhelm-Nusselt-Hörsaal', building: '0101' },
];

/** Builds a group of the given status, typed as the generated model. */
function groupOf(status: ToiletSignStatus, roomIds: number[], lockHolderRoomId?: number): ExamToiletSignGroup {
    return { roomIds, status, lockHolderRoomId };
}

/** Builds a board with a revision, typed as the generated model. */
function boardOf(groups: ExamToiletSignGroup[], revision = 5): ExamToiletSignBoard {
    return { examId: 42, revision, groups };
}

/** The default board: room 7 is synced with room 9, room 11 is free on its own. */
const SYNCED_FREE_BOARD = boardOf([groupOf('FREE', [7, 9]), groupOf('FREE', [11])]);
/** The selected room's group is occupied by another room. */
const OCCUPIED_BY_OTHER_BOARD = boardOf([groupOf('OCCUPIED', [7, 9], 9), groupOf('FREE', [11])]);
/** The selected room's group is occupied by the selected room itself. */
const OCCUPIED_BY_ME_BOARD = boardOf([groupOf('OCCUPIED', [7, 9], 7), groupOf('FREE', [11])]);
/** The selected room's group is closed. */
const CLOSED_BOARD = boardOf([groupOf('CLOSED', [7, 9]), groupOf('FREE', [11])]);

describe('ToiletSignCardComponent', () => {
    let fixture: ComponentFixture<ToiletSignCardComponent> | undefined;
    let navigationUtil: { routeInWindow: Mock };
    let httpTesting: HttpTestingController;

    const component = () => fixture!.componentInstance;

    const defaults = {
        courseId: 3,
        examId: 42,
        room: ROOMS[0],
        rooms: ROOMS,
        board: SYNCED_FREE_BOARD,
        offline: false,
        pending: false,
    };

    /** Creates the card with the defaults overridden by the given signal inputs. */
    const render = (overrides: Record<string, unknown> = {}): ComponentFixture<ToiletSignCardComponent> => {
        fixture = TestBed.createComponent(ToiletSignCardComponent);
        for (const [name, value] of Object.entries({ ...defaults, ...overrides })) {
            fixture.componentRef.setInput(name, value);
        }
        fixture.detectChanges();
        return fixture;
    };

    const query = (testId: string) => fixture!.debugElement.query(By.css(`[data-testid="${testId}"]`));
    const queryAll = (testId: string) => fixture!.debugElement.queryAll(By.css(`[data-testid="${testId}"]`));
    const textOf = (testId: string): string => query(testId).nativeElement.textContent.trim();
    const optionRows = () => queryAll('toilet-sign-sync-option');
    const optionLabels = (): string[] => optionRows().map((row) => row.query(By.css('.toilet-sign-card-option-name')).nativeElement.textContent.trim());
    const optionRow = (roomId: number) => optionRows().find((row) => row.query(By.css(`input#toiletSignSyncRoom-${roomId}`)) !== null)!;
    const checkboxInput = (roomId: number): HTMLInputElement => optionRow(roomId).query(By.css('input')).nativeElement;
    const chipLabels = (): string[] => queryAll('toilet-sign-sync-chip').map((chip) => chip.nativeElement.textContent.trim());
    const removeButtons = () => queryAll('toilet-sign-sync-remove').map((chip) => chip.query(By.css('button')));

    beforeEach(() => {
        navigationUtil = { routeInWindow: vi.fn() };

        TestBed.configureTestingModule({
            imports: [ToiletSignCardComponent],
            providers: [{ provide: ArtemisNavigationUtilService, useValue: navigationUtil }, provideHttpClient(), provideHttpClientTesting()],
        }).overrideComponent(ToiletSignCardComponent, {
            remove: { imports: [ArtemisTranslatePipe, HelpIconComponent] },
            add: { imports: [MockPipe(ArtemisTranslatePipe, translate), MockComponent(HelpIconComponent)] },
        });

        httpTesting = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        fixture?.destroy();
        fixture = undefined;
        httpTesting.verify();
        vi.restoreAllMocks();
    });

    it('should not show a status word of its own in the card header', () => {
        render({ board: OCCUPIED_BY_OTHER_BOARD });
        expect(query('toilet-sign-status')).toBeNull();
    });

    it('should name the lock holder with the release control while the group is occupied and show neither otherwise', () => {
        render({ board: OCCUPIED_BY_OTHER_BOARD });
        expect(textOf('toilet-sign-lock-note')).toBe('5602.EG.002 holds the lock');
        expect(query('toilet-sign-release-lock')).not.toBeNull();

        render({ board: OCCUPIED_BY_ME_BOARD });
        expect(query('toilet-sign-lock-note')).not.toBeNull();
        expect(query('toilet-sign-release-lock')).not.toBeNull();

        render({ board: SYNCED_FREE_BOARD });
        expect(query('toilet-sign-lock-note')).toBeNull();
        expect(query('toilet-sign-release-lock')).toBeNull();
    });

    it('should list the other rooms of the exam in server order and leave the own room out', () => {
        render();

        expect(optionLabels()).toEqual(['5602.EG.002 · Hans Fischer Hörsaal', '0101.02.179 · Wilhelm-Nusselt-Hörsaal']);
        expect(optionLabels().some((label) => label.includes('5602.EG.001'))).toBe(false);
    });

    it('should show the rooms synced with the own room as chips in board order', () => {
        render();

        expect(chipLabels()).toEqual(['5602.EG.002']);
        expect(query('toilet-sign-sync-no-selection')).toBeNull();
    });

    it('should count the synced rooms of the offered rooms beside the sync label', () => {
        render();
        expect(textOf('toilet-sign-sync-count')).toBe('1 of 2 rooms');

        render({ board: boardOf([groupOf('FREE', [7, 9, 11])]) });
        expect(textOf('toilet-sign-sync-count')).toBe('2 of 2 rooms');

        render({ board: boardOf([groupOf('FREE', [7]), groupOf('FREE', [9, 11])]) });
        expect(textOf('toilet-sign-sync-count')).toBe('0 of 2 rooms');
    });

    it('should explain that nothing is synced when the own group only contains the own room', () => {
        render({ board: boardOf([groupOf('FREE', [7]), groupOf('FREE', [9, 11])]) });

        expect(chipLabels()).toEqual([]);
        expect(textOf('toilet-sign-sync-no-selection')).toBe('No rooms selected. This sign works on its own.');
    });

    it.each([
        ['number', 'EG.002', ['5602.EG.002 · Hans Fischer Hörsaal']],
        ['name', 'nusselt', ['0101.02.179 · Wilhelm-Nusselt-Hörsaal']],
        ['building', '0101', ['0101.02.179 · Wilhelm-Nusselt-Hörsaal']],
        ['name case-insensitively', 'FISCHER', ['5602.EG.002 · Hans Fischer Hörsaal']],
    ])('should filter the picker locally by %s without a request', (_field, term, expected) => {
        render();
        const search = fixture!.debugElement.query(By.css('[data-testid="toilet-sign-sync-search"]'));

        search.triggerEventHandler('valueChange', term as string);
        fixture!.detectChanges();

        expect(optionLabels()).toEqual(expected);
        expect(httpTesting.match(() => true)).toHaveLength(0);
    });

    it('should explain an empty search result with the query', () => {
        render();
        const search = fixture!.debugElement.query(By.css('[data-testid="toilet-sign-sync-search"]'));

        search.triggerEventHandler('valueChange', 'xyz');
        fixture!.detectChanges();

        expect(textOf('toilet-sign-sync-no-matches')).toBe('No rooms match "xyz".');
        expect(optionRows()).toHaveLength(0);
    });

    it('should pass the search placeholder as a translation key to the search field', () => {
        render();
        const search = fixture!.debugElement.query(By.css('[data-testid="toilet-sign-sync-search"]'));

        expect(search.componentInstance.placeholder()).toBe('artemisApp.examSupervision.toiletSign.syncSearchPlaceholder');
    });

    it('should emit the full new list without the own room id when a room is checked', () => {
        render();
        const emitted = vi.fn();
        component().syncRooms.subscribe(emitted);

        checkboxInput(11).click();
        fixture!.detectChanges();

        expect(emitted).toHaveBeenCalledExactlyOnceWith({ roomIds: [9, 11], generation: 0, revision: 5 });
        expect(emitted.mock.calls[0][0].roomIds).not.toContain(7);
        expect(emitted.mock.calls[0][0].roomIds).not.toBe(SYNCED_FREE_BOARD.groups[0].roomIds);
        expect(SYNCED_FREE_BOARD.groups[0].roomIds).toEqual([7, 9]);
    });

    it('should emit the version of the board the synced rooms were read from', () => {
        render({ board: { ...boardOf([groupOf('FREE', [7, 9]), groupOf('FREE', [11])], 8), generation: 2 } });
        const emitted = vi.fn();
        component().syncRooms.subscribe(emitted);

        checkboxInput(11).click();
        fixture!.detectChanges();

        expect(emitted).toHaveBeenCalledExactlyOnceWith({ roomIds: [9, 11], generation: 2, revision: 8 });
    });

    it('should emit an empty list when the last synced room is unchecked', () => {
        render();
        const emitted = vi.fn();
        component().syncRooms.subscribe(emitted);

        expect(checkboxInput(9).checked).toBe(true);
        checkboxInput(9).click();
        fixture!.detectChanges();

        expect(emitted).toHaveBeenCalledExactlyOnceWith({ roomIds: [], generation: 0, revision: 5 });
    });

    it('should emit the list without the room whose chip was removed', () => {
        render({ board: boardOf([groupOf('FREE', [7, 9, 11])]) });
        const emitted = vi.fn();
        component().syncRooms.subscribe(emitted);

        expect(chipLabels()).toEqual(['5602.EG.002', '0101.02.179']);
        expect(removeButtons()[0].nativeElement.getAttribute('aria-label')).toBe('Remove 5602.EG.002 from the synced rooms');
        expect(removeButtons()[1].nativeElement.getAttribute('aria-label')).toBe('Remove 0101.02.179 from the synced rooms');
        removeButtons()[0].nativeElement.click();
        fixture!.detectChanges();

        expect(emitted).toHaveBeenCalledExactlyOnceWith({ roomIds: [11], generation: 0, revision: 5 });
    });

    it('should keep the checked state on the board and only flip it when the board changes', () => {
        render();
        fixture!.componentInstance.syncRooms.subscribe(vi.fn());

        expect(checkboxInput(9).checked).toBe(true);
        checkboxInput(9).click();
        fixture!.detectChanges();
        // The click emitted an intention, but the board still says the room is synced.
        expect(checkboxInput(9).checked).toBe(true);

        // A new board that still syncs room 9 keeps the box checked.
        fixture!.componentRef.setInput('board', boardOf([groupOf('FREE', [7, 9]), groupOf('FREE', [11])], 6));
        fixture!.detectChanges();
        expect(checkboxInput(9).checked).toBe(true);

        // Only a board that unsyncs room 9 flips the box.
        fixture!.componentRef.setInput('board', boardOf([groupOf('FREE', [7]), groupOf('FREE', [9]), groupOf('FREE', [11])], 7));
        fixture!.detectChanges();
        expect(checkboxInput(9).checked).toBe(false);
    });

    it('should keep the picker dead and explain why while the group is occupied or closed', () => {
        render({ board: OCCUPIED_BY_OTHER_BOARD });
        expect(query('toilet-sign-sync-search').componentInstance.disabled()).toBe(true);
        expect(checkboxInput(9).disabled).toBe(true);
        expect(textOf('toilet-sign-sync-hint')).toBe('Rooms can only change their group while their toilets are free.');
        expect(query('toilet-sign-release-lock').nativeElement.disabled).toBe(false);

        render({ board: CLOSED_BOARD });
        expect(query('toilet-sign-sync-search').componentInstance.disabled()).toBe(true);
        expect(checkboxInput(9).disabled).toBe(true);
        expect(textOf('toilet-sign-sync-hint')).toBe('Rooms can only change their group while their toilets are free.');
        expect(query('toilet-sign-release-lock')).toBeNull();
    });

    it('should only offer the release control while the group is occupied', () => {
        render();
        expect(query('toilet-sign-release-lock')).toBeNull();

        render({ board: OCCUPIED_BY_ME_BOARD });
        expect(query('toilet-sign-release-lock').nativeElement.disabled).toBe(false);
        const emitted = vi.fn();
        component().releaseLock.subscribe(emitted);
        query('toilet-sign-release-lock').nativeElement.click();
        expect(emitted).toHaveBeenCalledOnce();
    });

    it.each([
        ['offline', { offline: true }],
        ['pending', { pending: true }],
        ['without a board', { board: undefined }],
    ])('should disable every control while %s', (_state, overrides) => {
        render(overrides);

        expect(query('toilet-sign-sync-search').componentInstance.disabled()).toBe(true);
        expect(checkboxInput(9).disabled).toBe(true);
        // the release control only exists while the group is occupied; where it exists, it is disabled
        expect(query('toilet-sign-release-lock')?.nativeElement.disabled ?? true).toBe(true);
        expect(query('toilet-sign-open').nativeElement.disabled).toBe(true);
        expect(fixture!.debugElement.queryAll(By.css('[data-testid="toilet-sign-sync-remove"] button'))).toHaveLength(0);
    });

    it('should open the sign window with the selected room and no other query parameter', () => {
        render();

        query('toilet-sign-open').nativeElement.click();

        expect(navigationUtil.routeInWindow).toHaveBeenCalledWith(
            ['/course-management', 3, 'exams', 42, 'supervision', 'toilet-sign'],
            { name: 'artemis-toilet-sign-42', features: 'popup=yes,width=1600,height=900' },
            { queryParams: { roomId: 7 } },
        );
    });

    it('should issue no request while searching, filtering, releasing or opening', () => {
        render({ board: OCCUPIED_BY_ME_BOARD });
        const search = fixture!.debugElement.query(By.css('[data-testid="toilet-sign-sync-search"]'));

        search.triggerEventHandler('valueChange', 'fischer');
        fixture!.detectChanges();
        search.triggerEventHandler('valueChange', '');
        fixture!.detectChanges();
        query('toilet-sign-release-lock').nativeElement.click();
        query('toilet-sign-open').nativeElement.click();

        httpTesting.verify();
    });
});
