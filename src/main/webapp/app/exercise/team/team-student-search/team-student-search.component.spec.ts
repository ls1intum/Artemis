import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { User } from 'app/account/user/user.model';
import { TeamSearchUser } from 'app/openapi/model/team-search-user';
import { TeamStudentSearchComponent } from 'app/exercise/team/team-student-search/team-student-search.component';
import { TeamApi } from 'app/openapi/api/team-api';
import { MockProvider } from 'ng-mocks';
import { firstValueFrom, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { mockExercise, mockNonTeamStudents, mockSourceExercise, mockTeam, mockTeamSearchUsers, mockTeamStudents } from 'test/helpers/mocks/service/mock-team.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

describe('TeamStudentSearchComponent', () => {
    let component: TeamStudentSearchComponent;
    let fixture: ComponentFixture<TeamStudentSearchComponent>;
    let teamApi: TeamApi;

    beforeEach(async () => {
        vi.useFakeTimers();

        await TestBed.configureTestingModule({
            imports: [TeamStudentSearchComponent],
            providers: [MockProvider(TeamApi), { provide: TranslateService, useClass: MockTranslateService }],
        }).compileComponents();

        fixture = TestBed.createComponent(TeamStudentSearchComponent);
        component = fixture.componentInstance;
        teamApi = TestBed.inject(TeamApi);

        fixture.componentRef.setInput('course', mockExercise.course);
        fixture.componentRef.setInput('exercise', mockExercise);
        fixture.componentRef.setInput('team', mockTeam);
        fixture.detectChanges();
    });

    afterEach(() => {
        vi.restoreAllMocks();
        vi.clearAllTimers();
        vi.useRealTimers();
    });

    async function runSearch(query: string) {
        const resultPromise = firstValueFrom(component.onSearch(of(query)));
        await vi.advanceTimersByTimeAsync(200);
        const users = await resultPromise;
        await vi.advanceTimersByTimeAsync(0);
        return users;
    }

    it('should clear the input display value and emit the selected student', () => {
        const selectedStudent = { id: 42, login: 'ga42xyz', name: 'Ada Lovelace' } as User;
        const selectStudentSpy = vi.spyOn(component.selectStudent, 'emit');
        component.inputDisplayValue = 'Ada Lovelace (ga42xyz)';

        component.onAutocompleteSelect(selectedStudent);

        expect(component.inputDisplayValue).toBe('');
        expect(selectStudentSpy).toHaveBeenCalledOnce();
        expect(selectStudentSpy).toHaveBeenCalledWith(selectedStudent);
    });

    it('should use the current input display value as the search input formatter result', () => {
        component.inputDisplayValue = 'Grace Hopper (ga11abc)';

        expect(component.searchInputFormatter()).toBe('Grace Hopper (ga11abc)');
    });

    it('should format search results as name and login', () => {
        const student = { login: 'ga11abc', name: 'Grace Hopper' } as User;

        expect(component.searchResultFormatter(student)).toBe('Grace Hopper (ga11abc)');
    });

    it('should emit query-too-short and return an empty result for short queries', async () => {
        const searchQueryTooShortSpy = vi.spyOn(component.searchQueryTooShort, 'emit');
        const searchFailedSpy = vi.spyOn(component.searchFailed, 'emit');
        const searchNoResultsSpy = vi.spyOn(component.searchNoResults, 'emit');
        const searchingSpy = vi.spyOn(component.searching, 'emit');
        const searchSpy = vi.spyOn(teamApi, 'searchTeamInExercise');

        const result = await runSearch('ab');

        expect(result).toEqual([]);
        expect(searchSpy).not.toHaveBeenCalled();
        expect(searchQueryTooShortSpy).toHaveBeenNthCalledWith(1, false);
        expect(searchQueryTooShortSpy).toHaveBeenNthCalledWith(2, true);
        expect(searchFailedSpy).toHaveBeenCalledOnce();
        expect(searchFailedSpy).toHaveBeenCalledWith(false);
        expect(searchNoResultsSpy).toHaveBeenCalledOnce();
        expect(searchNoResultsSpy).toHaveBeenCalledWith(undefined);
        expect(searchingSpy).toHaveBeenNthCalledWith(1, true);
        expect(searchingSpy).toHaveBeenNthCalledWith(2, false);
    });

    it('should search in the course for matching exercise team students and return them', async () => {
        const users = mockTeamSearchUsers.slice(0, 2);
        const searchSpy = vi.spyOn(teamApi, 'searchTeamInExercise').mockReturnValue(of(users));
        const searchQueryTooShortSpy = vi.spyOn(component.searchQueryTooShort, 'emit');
        const searchFailedSpy = vi.spyOn(component.searchFailed, 'emit');
        const searchNoResultsSpy = vi.spyOn(component.searchNoResults, 'emit');
        const searchingSpy = vi.spyOn(component.searching, 'emit');

        fixture.componentRef.setInput('exercise', mockSourceExercise);

        const result = await runSearch('ga12abc');

        expect(searchSpy).toHaveBeenCalledOnce();
        expect(searchSpy).toHaveBeenCalledWith(mockExercise.course!.id, mockSourceExercise.id, 'ga12abc');
        expect(result).toEqual(users);
        expect(searchQueryTooShortSpy).toHaveBeenCalledOnce();
        expect(searchQueryTooShortSpy).toHaveBeenCalledWith(false);
        expect(searchFailedSpy).toHaveBeenCalledOnce();
        expect(searchFailedSpy).toHaveBeenCalledWith(false);
        expect(searchNoResultsSpy).toHaveBeenCalledOnce();
        expect(searchNoResultsSpy).toHaveBeenCalledWith(undefined);
        expect(searchingSpy).toHaveBeenNthCalledWith(1, true);
        expect(searchingSpy).toHaveBeenNthCalledWith(2, false);
    });

    it('should emit search-no-results when the search succeeds without matches', async () => {
        vi.spyOn(teamApi, 'searchTeamInExercise').mockReturnValue(of([]));
        const searchNoResultsSpy = vi.spyOn(component.searchNoResults, 'emit');

        const result = await runSearch('nomatch');

        expect(result).toEqual([]);
        expect(searchNoResultsSpy).toHaveBeenNthCalledWith(1, undefined);
        expect(searchNoResultsSpy).toHaveBeenNthCalledWith(2, 'nomatch');
    });

    it('should emit search-failed and return an empty result when the service errors', async () => {
        vi.spyOn(teamApi, 'searchTeamInExercise').mockReturnValue(throwError(() => new Error('search failed')));
        const searchFailedSpy = vi.spyOn(component.searchFailed, 'emit');
        const searchNoResultsSpy = vi.spyOn(component.searchNoResults, 'emit');

        const result = await runSearch('error-case');

        expect(result).toEqual([]);
        expect(searchFailedSpy).toHaveBeenNthCalledWith(1, false);
        expect(searchFailedSpy).toHaveBeenNthCalledWith(2, true);
        expect(searchNoResultsSpy).toHaveBeenCalledOnce();
        expect(searchNoResultsSpy).toHaveBeenCalledWith(undefined);
    });

    it('should disable suggestions for students already pending or assigned to another team', async () => {
        const pendingStudent = {
            id: mockTeamStudents[0].id,
            login: mockTeamStudents[0].login,
            name: mockTeamStudents[0].name,
            assignedTeamId: mockTeam.id,
        } as TeamSearchUser;
        const assignedToOtherTeamStudent = {
            id: mockNonTeamStudents[0].id,
            login: mockNonTeamStudents[0].login,
            name: mockNonTeamStudents[0].name,
            assignedTeamId: 999,
        } as TeamSearchUser;
        const sameTeamStudent = {
            id: mockTeamStudents[1].id,
            login: mockTeamStudents[1].login,
            name: mockTeamStudents[1].name,
            assignedTeamId: mockTeam.id,
        } as TeamSearchUser;
        const users = [pendingStudent, assignedToOtherTeamStudent, sameTeamStudent];
        vi.spyOn(teamApi, 'searchTeamInExercise').mockReturnValue(of(users));
        fixture.componentRef.setInput('studentsFromPendingTeam', [pendingStudent as User]);

        component.requestSearch('ga12abc');
        await vi.advanceTimersByTimeAsync(200);
        fixture.detectChanges();

        expect(component.suggestions().map((option) => option.disabled)).toEqual([true, true, false]);
        const selectSpy = vi.spyOn(component.selectStudent, 'emit');
        component.selectOption({ value: component.suggestions()[0] });
        expect(selectSpy).not.toHaveBeenCalled();
        component.selectOption({ value: component.suggestions()[2] });
        expect(selectSpy).toHaveBeenCalledWith(sameTeamStudent);
    });
});
