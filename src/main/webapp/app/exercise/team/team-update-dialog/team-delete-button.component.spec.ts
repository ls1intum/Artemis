import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockProvider } from 'ng-mocks';
import { Team } from 'app/exercise/shared/entities/team/team.model';
import { TeamDeleteButtonComponent } from 'app/exercise/team/team-update-dialog/team-delete-button.component';
import { AlertService } from 'app/foundation/service/alert.service';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

describe('TeamDeleteButtonComponent', () => {
    let fixture: ComponentFixture<TeamDeleteButtonComponent>;
    let http: HttpTestingController;
    let deletedTeams: Team[];
    const team: Team = { id: 9, shortName: 'pair' };

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [TeamDeleteButtonComponent],
            providers: [provideHttpClient(), provideHttpClientTesting(), MockProvider(AlertService), { provide: TranslateService, useClass: MockTranslateService }],
        });
        fixture = TestBed.createComponent(TeamDeleteButtonComponent);
        fixture.componentRef.setInput('team', team);
        fixture.componentRef.setInput('exercise', Object.assign(new TextExercise(undefined, undefined), { id: 7 }));
        deletedTeams = [];
        fixture.componentInstance.delete.subscribe((deletedTeam) => deletedTeams.push(deletedTeam));
        http = TestBed.inject(HttpTestingController);
    });

    afterEach(() => http.verify());

    it('reports the team as deleted once the server has deleted it', () => {
        fixture.componentInstance.removeTeam();
        const request = http.expectOne({ method: 'DELETE', url: '/api/exercise/exercises/7/teams/9' });
        expect(deletedTeams).toEqual([]);
        request.flush(null);
        expect(deletedTeams).toEqual([team]);
    });

    it('shows an error and keeps the team when the server refuses', () => {
        const error = vi.spyOn(TestBed.inject(AlertService), 'error');
        fixture.componentInstance.removeTeam();
        http.expectOne({ method: 'DELETE', url: '/api/exercise/exercises/7/teams/9' }).flush(null, { status: 403, statusText: 'Forbidden' });
        expect(error).toHaveBeenCalledExactlyOnceWith('artemisApp.team.removeTeam.error');
        expect(deletedTeams).toEqual([]);
    });
});
