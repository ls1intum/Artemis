import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Component, DebugElement, NO_ERRORS_SCHEMA, TemplateRef, input } from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { By } from '@angular/platform-browser';
import { TeamService } from 'app/exercise/team/team.service';
import { FilterProp, TeamsComponent } from 'app/exercise/team/teams/teams.component';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { HttpResponse, provideHttpClient } from '@angular/common/http';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ActivatedRoute, Router, RouterLink, convertToParamMap, provideRouter } from '@angular/router';
import { Subject, of } from 'rxjs';
import { MockTeamService, mockTeams } from 'test/helpers/mocks/service/mock-team.service';
import { MockExerciseService } from 'test/helpers/mocks/service/mock-exercise.service';
import { ParticipationService } from 'app/exercise/participation/participation.service';
import { MockParticipationService } from 'test/helpers/mocks/service/mock-participation.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { TranslateService } from '@ngx-translate/core';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { Team } from 'app/exercise/shared/entities/team/team.model';
import { User } from 'app/account/user/user.model';

/**
 * The component under test uses signal-based state (`teams`, `exercise`, `isLoading`, ...).
 * The mocked services emit synchronously and we assert against signal values directly.
 * We replace the standalone imports of `TeamsComponent` with a minimal set so the test
 * doesn't pull in real child components (which would otherwise require `TumAetUiDialogService`,
 * `localStorage`, etc.).
 */
describe('TeamsComponent', () => {
    let comp: TeamsComponent;
    let fixture: ComponentFixture<TeamsComponent>;
    let debugElement: DebugElement;

    const route = {
        params: of({ exerciseId: 1 }),
        snapshot: { queryParamMap: convertToParamMap({}) },
    } as any as ActivatedRoute;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            providers: [
                { provide: ActivatedRoute, useValue: route },
                { provide: ParticipationService, useClass: MockParticipationService },
                { provide: ExerciseService, useClass: MockExerciseService },
                { provide: TeamService, useClass: MockTeamService },
                { provide: AccountService, useClass: MockAccountService },
                { provide: Router, useClass: MockRouter },
                { provide: TranslateService, useClass: MockTranslateService },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        })
            .overrideComponent(TeamsComponent, {
                set: {
                    imports: [ArtemisTranslatePipe],
                    schemas: [NO_ERRORS_SCHEMA],
                },
            })
            .compileComponents();

        fixture = TestBed.createComponent(TeamsComponent);
        comp = fixture.componentInstance;
        debugElement = fixture.debugElement;
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('Teams are loaded correctly', async () => {
        fixture.detectChanges();
        await fixture.whenStable();

        // Make sure that all 3 teams were received for exercise
        expect(comp.teams()).toHaveLength(mockTeams.length);

        // Check that jhi-table-view host element is rendered (via NO_ERRORS_SCHEMA)
        const datatable = debugElement.query(By.css('jhi-table-view'));
        expect(datatable).not.toBeNull();
    });

    it('offers to create a team only once the exercise is loaded', async () => {
        const exerciseResponse = new Subject<HttpResponse<Exercise>>();
        vi.spyOn(TestBed.inject(ExerciseService), 'findForStaff').mockReturnValue(exerciseResponse);
        fixture.detectChanges();
        await fixture.whenStable();
        expect(debugElement.query(By.css('jhi-team-update-button'))).toBeNull();

        exerciseResponse.next(new HttpResponse({ body: { id: 1, title: 'Team exercise' } as Exercise }));
        fixture.detectChanges();
        expect(debugElement.query(By.css('jhi-team-update-button'))).not.toBeNull();
    });

    it('should include the owner (tutor) name and login in the searchable fields', () => {
        expect(comp.tableOptions.globalFilterFields).toEqual(expect.arrayContaining(['owner.name', 'owner.login']));
    });

    it('should track the filtered team count reported by the table for the header', () => {
        expect(comp.filteredTeamsSize()).toBeUndefined();
        comp.onFilteredTeamsSizeChange(2);
        expect(comp.filteredTeamsSize()).toBe(2);
    });
    it('uses the owner ID for the first request when the URL selects own teams', async () => {
        vi.spyOn(route.snapshot.queryParamMap, 'get').mockReturnValue(FilterProp.OWN);
        const load = vi.spyOn(TestBed.inject(TeamService), 'findAllByExerciseId');
        fixture.detectChanges();
        await fixture.whenStable();
        expect(load.mock.calls).toEqual([[1, 99]]);
    });

    it('requests the signed-in tutors own teams and updates the URL filter', async () => {
        fixture.detectChanges();
        await fixture.whenStable();
        const service = TestBed.inject(TeamService);
        const load = vi.spyOn(service, 'findAllByExerciseId');
        const navigate = vi.spyOn(TestBed.inject(Router), 'navigate');
        comp.updateTeamFilter(FilterProp.OWN);
        expect(load).toHaveBeenCalledWith(1, 99);
        expect(navigate).toHaveBeenCalledWith([], { relativeTo: route, queryParams: { filter: FilterProp.OWN }, queryParamsHandling: 'merge', replaceUrl: true });
        expect(comp.isLoading()).toBe(false);
    });

    it.each([
        ['a tutor', { isAtLeastTutor: true, isAtLeastInstructor: false }, true],
        ['an instructor, who can assess every team', { isAtLeastTutor: true, isAtLeastInstructor: true }, false],
        ['a user below the tutor role', { isAtLeastTutor: false, isAtLeastInstructor: false }, false],
    ])('shows the assessment hint for %s: %s', (_role, rights, expectedVisible) => {
        fixture.detectChanges();
        comp.exercise.set({ id: 1, ...rights } as any);
        fixture.detectChanges();
        expect(debugElement.query(By.css('[data-testid="team-assessment-hint"]')) !== null).toBe(expectedVisible);
    });

    it('inserts, replaces and removes changed teams without duplicating rows', () => {
        comp.teams.set([{ id: 1, name: 'First' }]);
        comp.onTeamUpdate({ id: 2, name: 'New' });
        comp.onTeamUpdate({ id: 1, name: 'Renamed' });
        expect(comp.teams()).toEqual([
            { id: 1, name: 'Renamed' },
            { id: 2, name: 'New' },
        ]);
        comp.onTeamDelete({ id: 2 });
        expect(comp.teams()).toEqual([{ id: 1, name: 'Renamed' }]);
        comp.onTeamsImport([{ id: 3, name: 'Imported' }]);
        expect(comp.teams()).toEqual([{ id: 3, name: 'Imported' }]);
    });
});

/** Renders the row actions of every value, as the real table does, so that the Assess button can be tested. */
@Component({
    selector: 'jhi-table-view',
    template: `
        @for (row of vals(); track row.id) {
            <div class="row"><ng-container [ngTemplateOutlet]="rowActions()" [ngTemplateOutletContext]="{ $implicit: row }" /></div>
        }
    `,
    imports: [NgTemplateOutlet],
})
class TableViewStubComponent {
    vals = input<Team[]>([]);
    rowActions = input<TemplateRef<{ $implicit: Team }> | null>(null);
}

describe('TeamsComponent assess button', () => {
    let comp: TeamsComponent;
    let fixture: ComponentFixture<TeamsComponent>;

    const ownTeam = { id: 11, shortName: 'own', owner: { id: 5 } } as Team;
    const otherTutorsTeam = { id: 12, owner: { id: 6 } } as Team;
    const unownedTeam = { id: 13 } as Team;

    /** The href of the Assess button of every row that shows one, keyed by the team id of the row. */
    const assessLinks = () =>
        Array.from(fixture.nativeElement.querySelectorAll('.row')).map(
            (row) => (row as HTMLElement).querySelector('[data-testid="team-assess-button"]')?.getAttribute('href') ?? null,
        );

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            providers: [
                { provide: ParticipationService, useClass: MockParticipationService },
                { provide: ExerciseService, useClass: MockExerciseService },
                { provide: TeamService, useClass: MockTeamService },
                { provide: AccountService, useClass: MockAccountService },
                { provide: TranslateService, useClass: MockTranslateService },
                provideRouter([]),
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        })
            .overrideComponent(TeamsComponent, {
                set: {
                    imports: [ArtemisTranslatePipe, RouterLink, TableViewStubComponent],
                    schemas: [NO_ERRORS_SCHEMA],
                },
            })
            .compileComponents();

        fixture = TestBed.createComponent(TeamsComponent);
        comp = fixture.componentInstance;
        fixture.detectChanges();
        // the constructor loads the signed-in user asynchronously; wait for it before choosing the user of the test
        await fixture.whenStable();
        comp.currentUser.set(new User(5));
        comp.teams.set([ownTeam, otherTutorsTeam, unownedTeam]);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    const showAs = (exercise: { isAtLeastTutor: boolean; isAtLeastInstructor: boolean }) => {
        comp.exercise.set({ id: 7, course: { id: 3 }, ...exercise } as any);
        fixture.detectChanges();
    };

    it('offers Assess only for the own team of a tutor and links to the page of that team', () => {
        showAs({ isAtLeastTutor: true, isAtLeastInstructor: false });
        expect(assessLinks()).toEqual(['/course-management/3/exercises/7/teams/11', null, null]);
    });

    it('names the team in the accessible label of the Assess button', () => {
        const instant = vi.spyOn(TestBed.inject(TranslateService), 'instant');
        showAs({ isAtLeastTutor: true, isAtLeastInstructor: false });
        const button = fixture.nativeElement.querySelector('[data-testid="team-assess-button"]') as HTMLElement;
        expect(button.getAttribute('aria-label')).toBeTruthy();
        expect(instant).toHaveBeenCalledWith('artemisApp.team.home.assessTeam', { shortName: 'own' });
    });

    it('offers Assess for every team to an instructor and links each row to its own team', () => {
        showAs({ isAtLeastTutor: true, isAtLeastInstructor: true });
        expect(assessLinks()).toEqual(['/course-management/3/exercises/7/teams/11', '/course-management/3/exercises/7/teams/12', '/course-management/3/exercises/7/teams/13']);
    });

    it('offers no Assess button below the tutor role', () => {
        showAs({ isAtLeastTutor: false, isAtLeastInstructor: false });
        expect(assessLinks()).toEqual([null, null, null]);
    });

    it('does not treat a team without an owner as owned by a user that has not loaded yet', () => {
        comp.currentUser.set(undefined);
        showAs({ isAtLeastTutor: true, isAtLeastInstructor: false });
        expect(comp.canAssess(unownedTeam)).toBe(false);
        expect(assessLinks()).toEqual([null, null, null]);
    });
});
