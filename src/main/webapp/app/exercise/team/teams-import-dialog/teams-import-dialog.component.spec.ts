import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { TumAetUiDialogConfig, TumAetUiDialogRef } from '@tumaet/ui-angular/dialog';
import { User } from 'app/account/user/user.model';
import { AlertService } from 'app/foundation/service/alert.service';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { Team } from 'app/exercise/shared/entities/team/team.model';
import { TeamImportStrategyType } from 'app/openapi/model/team-import-strategy-type';
import { TeamService } from 'app/exercise/team/team.service';
import { TeamsImportDialogComponent } from 'app/exercise/team/teams-import-dialog/teams-import-dialog.component';
import { TeamsImportFromFileFormComponent } from 'app/exercise/team/teams-import-dialog/teams-import-from-file-form.component';
import { flatMap } from 'lodash-es';
import { MockProvider } from 'ng-mocks';
import { EMPTY, Subject, of, throwError } from 'rxjs';
import { mockExercise, mockSourceExercise, mockSourceTeamStudents, mockSourceTeams, mockTeam, mockTeamStudents, mockTeams } from 'test/helpers/mocks/service/mock-team.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';

describe('TeamsImportDialogComponent', () => {
    let comp: TeamsImportDialogComponent;
    let fixture: ComponentFixture<TeamsImportDialogComponent>;
    let dialogRefCloseSpy: ReturnType<typeof vi.fn>;
    let alertService: AlertService;
    let teamService: TeamService;

    const teams: Team[] = mockTeams;
    const logins = flatMap(mockTeams, (team) => team.students?.map((student) => student.login));
    const registrationNumbers = flatMap(mockTeams, (team) => team.students?.map((student) => student.visibleRegistrationNumber));
    const exercise: Exercise = mockExercise;

    /**
     * Reset the component to a clean baseline between tests. We can re-set the signal
     * inputs (`exercise`, `teams`) directly because they're plain signals initialized
     * from dialog data — not @Input bindings.
     */
    function resetComponent() {
        comp.teams.set(teams);
        comp.exercise.set(exercise);
        comp.searchingExercises.set(false);
        comp.searchingExercisesFailed.set(false);
        comp.searchingExercisesNoResultsForQuery.set(undefined);
        comp.loadingSourceTeams.set(false);
        comp.loadingSourceTeamsFailed.set(false);
        comp.importStrategy.set(undefined);
        comp.isImporting.set(false);
        comp.showImportFromExercise.set(true);
        comp.teamShortNamesAlreadyExistingInExercise.set([]);
        comp.sourceTeamsFreeOfConflicts.set([]);
        comp.sourceTeams.set(undefined);
        comp.sourceExercise.set(undefined);
        comp.studentsAppearInMultipleTeams.set(false);
        comp.conflictingLoginsSet.set(new Set());
        comp.conflictingRegistrationNumbersSet.set(new Set());
    }

    beforeEach(async () => {
        dialogRefCloseSpy = vi.fn();
        const dialogConfig = { data: { exercise, teams } };

        await TestBed.configureTestingModule({
            providers: [
                MockProvider(TeamService, { findAllByExerciseId: () => EMPTY }),
                MockProvider(AlertService),
                { provide: TumAetUiDialogRef, useValue: { close: dialogRefCloseSpy } },
                { provide: TumAetUiDialogConfig, useValue: dialogConfig },
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(TeamsImportDialogComponent);
        comp = fixture.componentInstance;
        alertService = TestBed.inject(AlertService);
        teamService = TestBed.inject(TeamService);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('associates source exercise and file labels with their inputs', () => {
        fixture.detectChanges();
        const root = fixture.nativeElement as HTMLElement;
        const exerciseLabel = root.querySelector('label[for="exercise-search-input"]') as HTMLLabelElement;
        const exerciseInput = root.querySelector('input#exercise-search-input');
        expect(exerciseInput).not.toBeNull();
        expect(exerciseLabel.control).toBe(exerciseInput);

        comp.showImportFromExercise.set(false);
        fixture.detectChanges();
        const fileLabel = root.querySelector('label[for="importFileInput"]') as HTMLLabelElement;
        const fileInput = root.querySelector('input#importFileInput');
        expect(fileInput).not.toBeNull();
        expect(fileLabel.control).toBe(fileInput);
    });

    it('discards the teams of the previous file when the next file is refused', async () => {
        vi.spyOn(window, 'alert').mockImplementation(() => {});
        comp.setShowImportFromExercise(false);
        fixture.detectChanges();
        const fileForm: TeamsImportFromFileFormComponent = fixture.debugElement.query(By.directive(TeamsImportFromFileFormComponent)).componentInstance;
        const loadFile = async (students: object[]) => {
            fileForm.importFile = new File([''], 'teams.json', { type: 'application/json' });
            await fileForm.onFileLoadImport({ result: JSON.stringify(students) } as FileReader);
            fixture.detectChanges();
        };
        const root = fixture.nativeElement as HTMLElement;

        await loadFile([{ teamName: 'Red Team', username: 'student1' }]);
        expect(root.querySelector('.team-list--teams')!.textContent).toContain('redteam');
        comp.updateImportStrategy(TeamImportStrategyType.PurgeExisting);
        expect(comp.isSubmitDisabled).toBe(false);

        await loadFile([
            { teamName: 'Red Team', username: 'student1' },
            { teamName: 'Red-Team', username: 'student2' },
        ]);
        expect(root.querySelector('.team-list--teams')).toBeNull();
        expect(comp.isSubmitDisabled).toBe(true);
    });

    it('names the import strategy radio group with its visible caption', () => {
        comp.showImportFromExercise.set(false);
        comp.sourceTeams.set(mockSourceTeams);
        fixture.detectChanges();

        const root = fixture.nativeElement as HTMLElement;
        const group = root.querySelector('[role="group"]') as HTMLElement;
        const caption = root.querySelector('#import-strategy-label') as HTMLElement;
        expect(group.getAttribute('aria-labelledby')).toBe(caption.id);
        expect(caption.textContent?.trim()).toBeTruthy();
        expect(group.querySelectorAll('input[type="radio"]')).toHaveLength(2);
    });

    it('announces that purging deletes all teams of the exercise, not only the teams the page shows', () => {
        const teamOfOtherTutor = { id: 4, name: 'Team 7', shortName: 'team7', students: [], owner: { id: 2 } } as unknown as Team;
        vi.spyOn(teamService, 'findAllByExerciseId').mockReturnValue(of([...teams, teamOfOtherTutor]));
        fixture.detectChanges();

        const root = fixture.nativeElement as HTMLElement;
        comp.setShowImportFromExercise(false);
        comp.onTeamsChanged(mockSourceTeams);
        fixture.detectChanges();
        root.querySelector<HTMLInputElement>('input#import-strategy-purge-existing')!.click();
        fixture.detectChanges();

        const teamsToBeDeleted = root.querySelector('[jhiTranslate="artemisApp.team.importPreview.teamsToBeDeleted"]')!.parentElement!;
        expect(teamsToBeDeleted.lastChild!.textContent!.trim()).toBe('4');
    });

    it('leaves out conflicting teams from the import when the teams of the exercise arrive after the source teams', () => {
        const teamsOfExercise = new Subject<Team[]>();
        vi.spyOn(teamService, 'findAllByExerciseId').mockReturnValue(teamsOfExercise);
        fixture.detectChanges();

        const root = fixture.nativeElement as HTMLElement;
        comp.setShowImportFromExercise(false);
        comp.onTeamsChanged(mockSourceTeams);
        fixture.detectChanges();
        root.querySelector<HTMLInputElement>('input#import-strategy-create-only')!.click();
        fixture.detectChanges();
        const teamsToBeImported = () => root.querySelector('[jhiTranslate="artemisApp.team.importPreview.teamsToBeImported"]')!.nextSibling!.textContent!.trim();
        expect(teamsToBeImported()).toBe(String(mockSourceTeams.length));

        teamsOfExercise.next([...teams, { ...mockSourceTeams[0], students: [] }]);
        fixture.detectChanges();

        expect(teamsToBeImported()).toBe(String(mockSourceTeams.length - 1));
    });

    describe('onInit', () => {
        beforeEach(() => {
            resetComponent();
        });

        it('should compute potential conflicts based on existing teams', () => {
            const potentialConflictSpy = vi.spyOn(comp, 'computePotentialConflictsBasedOnExistingTeams');
            comp.ngOnInit();
            expect(potentialConflictSpy).toHaveBeenCalledOnce();
        });
    });

    describe('loadSourceTeams', () => {
        let teamServiceStub: ReturnType<typeof vi.spyOn>;
        let computeSourceSpy: ReturnType<typeof vi.spyOn>;

        beforeEach(() => {
            resetComponent();
            teamServiceStub = vi.spyOn(teamService, 'findAllByExerciseId').mockReturnValue(of(mockSourceTeams));
            computeSourceSpy = vi.spyOn(comp, 'computeSourceTeamsFreeOfConflicts');
        });

        it('should load teams of given exercise if find was successful', () => {
            const sourceExercise = mockSourceExercise;
            comp.sourceTeams.set([]);
            comp.loadSourceTeams(sourceExercise);
            expect(comp.loadingSourceTeams()).toBe(false);
            expect(comp.loadingSourceTeamsFailed()).toBe(false);
            expect(teamServiceStub).toHaveBeenCalledWith(sourceExercise.id);
            expect(comp.sourceTeams()).toBe(mockSourceTeams);
            expect(computeSourceSpy).toHaveBeenCalledOnce();
        });

        it('should not load teams of given exercise if find failed', () => {
            teamServiceStub.mockReturnValue(throwError(() => ({ status: 404 })));
            const sourceExercise = mockSourceExercise;
            comp.sourceTeams.set([]);
            comp.loadSourceTeams(sourceExercise);
            expect(comp.sourceTeams()).toBeUndefined();
            expect(comp.loadingSourceTeams()).toBe(false);
            expect(comp.loadingSourceTeamsFailed()).toBe(true);
            expect(teamServiceStub).toHaveBeenCalledWith(sourceExercise.id);
            expect(computeSourceSpy).not.toHaveBeenCalled();
        });
    });

    describe('loadSourceStub and initImportStrategy', () => {
        let loadSourceStub: ReturnType<typeof vi.spyOn>;
        let initImportStrategyStub: ReturnType<typeof vi.spyOn>;

        beforeEach(() => {
            resetComponent();
            loadSourceStub = vi.spyOn(comp, 'loadSourceTeams').mockImplementation(() => {});
            initImportStrategyStub = vi.spyOn(comp, 'initImportStrategy').mockImplementation(() => {});
        });

        it('should load selected exercise', () => {
            const sourceExercise = mockSourceExercise;
            comp.onSelectSourceExercise(sourceExercise);
            expect(comp.sourceExercise()).toBe(sourceExercise);
            expect(initImportStrategyStub).toHaveBeenCalledOnce();
            expect(loadSourceStub).toHaveBeenCalledWith(sourceExercise);
        });
    });

    describe('initImportStrategy', () => {
        beforeEach(() => {
            resetComponent();
        });

        it('should set import strategy to default if there no teams', () => {
            comp.teams.set([]);
            comp.initImportStrategy();
            expect(comp.importStrategy()).toEqual(comp.defaultImportStrategy);
        });

        it('should set import strategy to undefined if there are teams', () => {
            comp.initImportStrategy();
            expect(comp.importStrategy()).toBeUndefined();
        });
    });

    describe('computePotentialConflictsBasedOnExistingTeams', () => {
        beforeEach(() => {
            resetComponent();
        });

        it('should fill existing arrays current team values', () => {
            comp.computePotentialConflictsBasedOnExistingTeams();
            const shortNames = teams.map((team) => team.shortName);
            expect(comp.teamShortNamesAlreadyExistingInExercise()).toEqual(shortNames);
            expect(comp.conflictingLoginsSet()).toEqual(new Set(logins));
            expect(comp.conflictingRegistrationNumbersSet()).toEqual(new Set(registrationNumbers));
        });
    });

    describe('computeSourceTeamsFreeOfConflicts', () => {
        let sourceFreeStub: ReturnType<typeof vi.spyOn>;
        beforeEach(() => {
            resetComponent();
            sourceFreeStub = vi.spyOn(comp, 'isSourceTeamFreeOfAnyConflicts').mockImplementation((arg) => {
                return arg !== mockSourceTeams[1];
            });
        });

        it('should filter source teams according to conflict', () => {
            comp.sourceTeams.set(mockSourceTeams);
            comp.computeSourceTeamsFreeOfConflicts();
            expect(comp.sourceTeamsFreeOfConflicts()).toEqual([mockSourceTeams[0], mockSourceTeams[2]]);
            expect(sourceFreeStub).toHaveBeenCalledTimes(mockSourceTeams.length);
        });
    });

    describe('isSourceTeamFreeOfAnyConflicts', () => {
        beforeEach(() => {
            resetComponent();
        });

        it('returns false if short name is in already existing short names', () => {
            comp.teamShortNamesAlreadyExistingInExercise.set([mockTeam.shortName!]);
            expect(comp.isSourceTeamFreeOfAnyConflicts(mockTeam)).toBe(false);
        });

        it('returns true if short name is not in already existing short names', () => {
            comp.teamShortNamesAlreadyExistingInExercise.set([]);
            expect(comp.isSourceTeamFreeOfAnyConflicts(mockTeam)).toBe(true);
        });

        it('Import from exercise: returns false if one of the students login is in already existing students', () => {
            comp.conflictingLoginsSet.set(new Set([mockTeamStudents[0].login!]));
            expect(comp.isSourceTeamFreeOfAnyConflicts(mockTeam)).toBe(false);
        });

        it('Import from exercise: returns true if none of the students login is in already existing students', () => {
            expect(comp.isSourceTeamFreeOfAnyConflicts(mockTeam)).toBe(true);
        });

        it('Import from file: returns false if one of the students login is in already existing students', () => {
            comp.conflictingLoginsSet.set(new Set([mockTeamStudents[0].login!]));
            comp.showImportFromExercise.set(false);
            expect(comp.isSourceTeamFreeOfAnyConflicts(mockTeam)).toBe(false);
        });

        it('Import from exercise: returns true if one of the students registration number is in already existing students', () => {
            comp.conflictingRegistrationNumbersSet.set(new Set([mockTeamStudents[0].visibleRegistrationNumber!]));
            expect(comp.isSourceTeamFreeOfAnyConflicts(mockTeam)).toBe(true);
        });

        it('Import from file: returns false if one of the students registration number is in already existing students', () => {
            comp.conflictingRegistrationNumbersSet.set(new Set([mockTeamStudents[0].visibleRegistrationNumber!]));
            comp.showImportFromExercise.set(false);
            expect(comp.isSourceTeamFreeOfAnyConflicts(mockTeam)).toBe(false);
        });

        it('Import from exercise: returns true if one of the students registration number is in already other source teams', () => {
            comp.conflictingRegistrationNumbersSet.set(new Set([mockTeamStudents[0].visibleRegistrationNumber!]));
            comp.studentsAppearInMultipleTeams.set(true);
            expect(comp.isSourceTeamFreeOfAnyConflicts(mockTeam)).toBe(true);
        });

        it('Import from file: returns false if one of the students registration number is in already other source teams', () => {
            comp.conflictingRegistrationNumbersSet.set(new Set([mockTeamStudents[0].visibleRegistrationNumber!]));
            comp.studentsAppearInMultipleTeams.set(true);
            comp.showImportFromExercise.set(false);
            expect(comp.isSourceTeamFreeOfAnyConflicts(mockTeam)).toBe(false);
        });

        it('Import from file: returns false if one of the students login is in already other source teams', () => {
            comp.conflictingLoginsSet.set(new Set([mockTeamStudents[0].login!]));
            comp.studentsAppearInMultipleTeams.set(true);
            comp.showImportFromExercise.set(false);
            expect(comp.isSourceTeamFreeOfAnyConflicts(mockTeam)).toBe(false);
        });

        it('Import from file: returns true if no student is in multiple teams', () => {
            comp.showImportFromExercise.set(false);
            expect(comp.isSourceTeamFreeOfAnyConflicts(mockTeam)).toBe(true);
        });
    });

    describe('numberOfConflictFreeSourceTeams', () => {
        beforeEach(() => {
            resetComponent();
        });
        it('should return length of source teams free of conflict', () => {
            expect(comp.numberOfConflictFreeSourceTeams).toBe(0);
            comp.sourceTeamsFreeOfConflicts.set(mockTeams);
            expect(comp.numberOfConflictFreeSourceTeams).toBe(mockTeams.length);
        });
    });

    describe('numberOfTeamsToBeDeleted', () => {
        beforeEach(() => {
            resetComponent();
        });
        it('should return 0 if import strategy is CREATE_ONLY', () => {
            comp.importStrategy.set(TeamImportStrategyType.CreateOnly);
            expect(comp.numberOfTeamsToBeDeleted).toBe(0);
        });
        it('should return length of teams if import strategy is PURGE_EXISTING', () => {
            comp.importStrategy.set(TeamImportStrategyType.PurgeExisting);
            expect(comp.numberOfTeamsToBeDeleted).toBe(mockTeams.length);
        });
    });

    describe('numberOfTeamsToBeImported', () => {
        beforeEach(() => {
            resetComponent();
        });
        it('should return conflict free teams number if import strategy is CREATE_ONLY', () => {
            comp.importStrategy.set(TeamImportStrategyType.CreateOnly);
            comp.sourceTeamsFreeOfConflicts.set(mockSourceTeams);
            expect(comp.numberOfTeamsToBeImported).toBe(mockSourceTeams.length);
        });
        it('should return length of source teams if import strategy is PURGE_EXISTING', () => {
            comp.sourceTeams.set(mockSourceTeams);
            comp.importStrategy.set(TeamImportStrategyType.PurgeExisting);
            expect(comp.numberOfTeamsToBeImported).toBe(mockSourceTeams.length);
        });
    });

    describe('numberOfTeamsAfterImport', () => {
        beforeEach(() => {
            resetComponent();
        });
        it('should return current teams + conflict free teams number if import strategy is CREATE_ONLY', () => {
            comp.importStrategy.set(TeamImportStrategyType.CreateOnly);
            comp.sourceTeamsFreeOfConflicts.set(mockSourceTeams);
            expect(comp.numberOfTeamsAfterImport).toBe(mockSourceTeams.length + mockTeams.length);
        });
        it('should return length of source teams if import strategy is PURGE_EXISTING', () => {
            comp.sourceTeams.set(mockSourceTeams);
            comp.importStrategy.set(TeamImportStrategyType.PurgeExisting);
            expect(comp.numberOfTeamsAfterImport).toBe(mockSourceTeams.length);
        });
    });

    describe('showImportStrategyChoices', () => {
        beforeEach(() => {
            resetComponent();
            comp.sourceExercise.set(mockSourceExercise);
            comp.sourceTeams.set(mockSourceTeams);
        });

        it('Import from exercise: should return false if there is no sourceExercise', () => {
            comp.sourceExercise.set(undefined);
            expect(comp.showImportStrategyChoices).toBe(false);
        });

        it('Import from exercise: should return true if there is a sourceExercise and source team', () => {
            expect(comp.showImportStrategyChoices).toBe(true);
        });

        it('should return false if there is no source team', () => {
            comp.sourceTeams.set([]);
            expect(comp.showImportStrategyChoices).toBe(false);
        });

        it('should return false if there is no existing team', () => {
            comp.teams.set([]);
            expect(comp.showImportStrategyChoices).toBe(false);
        });

        it('Import from file: should return false if source teams undefined', () => {
            comp.sourceTeams.set(undefined);
            comp.showImportFromExercise.set(false);
            expect(comp.showImportStrategyChoices).toBe(false);
        });

        it('Import from file: should return true if source exercise undefined', () => {
            comp.sourceExercise.set(undefined);
            comp.showImportFromExercise.set(false);
            expect(comp.showImportStrategyChoices).toBe(true);
        });
    });

    describe('updateImportStrategy', () => {
        beforeEach(() => {
            resetComponent();
        });

        it('should set import strategy to given import strategy', () => {
            expect(comp.importStrategy()).toBeUndefined();
            comp.updateImportStrategy(TeamImportStrategyType.CreateOnly);
            expect(comp.importStrategy()).toBe(TeamImportStrategyType.CreateOnly);
            comp.updateImportStrategy(TeamImportStrategyType.PurgeExisting);
            expect(comp.importStrategy()).toBe(TeamImportStrategyType.PurgeExisting);
        });
    });

    describe('showImportPreviewNumbers', () => {
        describe('import from exercise', () => {
            beforeEach(() => {
                resetComponent();
                comp.sourceExercise.set(undefined);
                comp.importStrategy.set(TeamImportStrategyType.CreateOnly);
            });

            it('Import from exercise: should return false if there is no sourceExercise', () => {
                expect(comp.showImportPreviewNumbers).toBe(false);
            });

            it('Import from exercise: should return true if there is a sourceExercise and source team', () => {
                comp.sourceExercise.set(mockSourceExercise);
                comp.sourceTeams.set(mockSourceTeams);
                expect(comp.showImportPreviewNumbers).toBe(true);
            });

            it('should return false if there is no source team', () => {
                expect(comp.showImportPreviewNumbers).toBe(false);
            });

            it('Import from exercise: should return false if there is no import strategy', () => {
                expect(comp.showImportPreviewNumbers).toBe(false);
            });
        });

        describe('import from exercise without showing', () => {
            beforeEach(() => {
                resetComponent();
                comp.sourceExercise.set(undefined);
                comp.importStrategy.set(TeamImportStrategyType.CreateOnly);
                comp.showImportFromExercise.set(false);
            });

            it('Import from file: should return false if there is no import strategy', () => {
                expect(comp.showImportPreviewNumbers).toBe(false);
            });

            it('Import from file: should return false if no students in multiple teams and no import strategy', () => {
                comp.importStrategy.set(undefined);
                expect(comp.showImportPreviewNumbers).toBe(false);
            });

            it('Import from file: should return true if there are students appear in multiple teams and conflicting registration numbers', () => {
                comp.conflictingRegistrationNumbersSet.set(new Set(['1', '2']));
                comp.studentsAppearInMultipleTeams.set(true);
                comp.importStrategy.set(undefined);
                expect(comp.showImportPreviewNumbers).toBe(true);
            });

            it('Import from file: should return true if there are students appear in multiple teams and conflicting logins', () => {
                comp.conflictingLoginsSet.set(new Set(['l1', 'l2']));
                comp.studentsAppearInMultipleTeams.set(true);
                comp.importStrategy.set(undefined);
                expect(comp.showImportPreviewNumbers).toBe(true);
            });
        });
    });

    describe('isSubmitDisabled', () => {
        beforeEach(() => {
            resetComponent();
            comp.sourceExercise.set(mockSourceExercise);
            comp.sourceTeams.set(mockSourceTeams);
            comp.importStrategy.set(TeamImportStrategyType.PurgeExisting);
        });

        it('should return false', () => {
            expect(comp.isSubmitDisabled).toBe(false);
        });

        it('Import from exercise: should return true if importing', () => {
            comp.isImporting.set(true);
            expect(comp.isSubmitDisabled).toBe(true);
        });

        it('Import from exercise: should return true if it has source exercise', () => {
            comp.sourceExercise.set(undefined);
            expect(comp.isSubmitDisabled).toBe(true);
        });

        it('Import from exercise: should return true if it has source teams', () => {
            comp.sourceTeams.set(undefined);
            expect(comp.isSubmitDisabled).toBe(true);
        });

        it('Import from exercise: should return true if it has import strategy', () => {
            comp.importStrategy.set(undefined);
            expect(comp.isSubmitDisabled).toBe(true);
        });

        it('Import from file: should return false if importing', () => {
            comp.isImporting.set(true);
            comp.showImportFromExercise.set(false);
            expect(comp.isSubmitDisabled).toBe(false);
        });

        it('Import from file: should return false if it has no source exercise', () => {
            comp.sourceExercise.set(undefined);
            comp.showImportFromExercise.set(false);
            expect(comp.isSubmitDisabled).toBe(false);
        });

        it('Import from file: should return true if it has source teams', () => {
            comp.sourceTeams.set(undefined);
            comp.showImportFromExercise.set(false);
            expect(comp.isSubmitDisabled).toBe(true);
        });

        it('Import from file: should return true if it has import strategy', () => {
            comp.importStrategy.set(undefined);
            comp.showImportFromExercise.set(false);
            expect(comp.isSubmitDisabled).toBe(true);
        });

        it('Import from file: should return true if there same registration number is in two teams', () => {
            comp.conflictingRegistrationNumbersSet.set(new Set(['1', '2']));
            comp.studentsAppearInMultipleTeams.set(true);
            comp.showImportFromExercise.set(false);
            expect(comp.isSubmitDisabled).toBe(true);
        });
    });

    describe('clear', () => {
        beforeEach(() => {
            resetComponent();
        });

        it('should close the dialog without a result', () => {
            comp.clear();
            expect(dialogRefCloseSpy).toHaveBeenCalledExactlyOnceWith(undefined);
        });
    });

    describe('purgeAndImportTeams', () => {
        beforeEach(() => {
            resetComponent();
        });

        it('should return false', () => {
            const importTeamsStub = vi.spyOn(comp, 'importTeams');
            comp.purgeAndImportTeams();
            expect(importTeamsStub).toHaveBeenCalledOnce();
        });
    });

    describe('importTeams', () => {
        let importFromSourceExerciseStub: ReturnType<typeof vi.spyOn>;
        let importTeamsStub: ReturnType<typeof vi.spyOn>;
        let onSuccessStub: ReturnType<typeof vi.spyOn>;
        let onErrorStub: ReturnType<typeof vi.spyOn>;
        let fromExerciseResponse: Team[];
        let fromFileResponse: Team[];

        beforeEach(() => {
            resetComponent();
            fromExerciseResponse = mockSourceTeams;
            importFromSourceExerciseStub = vi.spyOn(teamService, 'importTeamsFromSourceExercise').mockReturnValue(of(fromExerciseResponse));
            fromFileResponse = [...mockSourceTeams, mockTeam];
            importTeamsStub = vi.spyOn(teamService, 'importTeams').mockReturnValue(of(fromFileResponse));
            onSuccessStub = vi.spyOn(comp, 'onSaveSuccess').mockImplementation(() => {});
            onErrorStub = vi.spyOn(comp, 'onSaveError').mockImplementation(() => {});
            comp.sourceExercise.set(mockSourceExercise);
            comp.sourceTeams.set(mockSourceTeams);
            comp.importStrategy.set(TeamImportStrategyType.PurgeExisting);
        });

        it('should not call team service if submit disabled', () => {
            comp.importStrategy.set(undefined);
            comp.importTeams();
            expect(importFromSourceExerciseStub).not.toHaveBeenCalled();
            expect(importTeamsStub).not.toHaveBeenCalled();
            expect(onSuccessStub).not.toHaveBeenCalled();
            expect(onErrorStub).not.toHaveBeenCalled();
            expect(comp.isImporting()).toBe(false);
        });

        it('should call importTeamsFromSourceExercise if show import from exercise and call save success', () => {
            comp.importTeams();
            expect(importFromSourceExerciseStub).toHaveBeenCalledWith(comp.exercise(), comp.sourceExercise(), comp.importStrategy());
            expect(importTeamsStub).not.toHaveBeenCalled();
            expect(onSuccessStub).toHaveBeenCalledWith(fromExerciseResponse);
            expect(onErrorStub).not.toHaveBeenCalled();
            expect(comp.isImporting()).toBe(true);
        });

        it('should call importTeamsFromSourceExercise if show import from exercise and call save error on Error', () => {
            const error = { status: 404 };
            importFromSourceExerciseStub.mockReturnValue(throwError(() => error));
            comp.importTeams();
            expect(importFromSourceExerciseStub).toHaveBeenCalledWith(comp.exercise(), comp.sourceExercise(), comp.importStrategy());
            expect(importTeamsStub).not.toHaveBeenCalled();
            expect(onSuccessStub).not.toHaveBeenCalled();
            expect(onErrorStub).toHaveBeenCalledWith(error);
            expect(comp.isImporting()).toBe(true);
        });

        it('should call importTeamsFromFile if not show import from exercise and call save success', () => {
            comp.showImportFromExercise.set(false);
            comp.importTeams();
            expect(importFromSourceExerciseStub).not.toHaveBeenCalled();
            expect(importTeamsStub).toHaveBeenCalledWith(comp.exercise(), comp.sourceTeams(), comp.importStrategy());
            expect(onSuccessStub).toHaveBeenCalledWith(fromFileResponse);
            expect(onErrorStub).not.toHaveBeenCalled();
            expect(comp.isImporting()).toBe(false);
        });

        it('should call importTeamsFromFile if not show import from exercise and call save error on Error', () => {
            const error = { status: 404 };
            comp.showImportFromExercise.set(false);
            importTeamsStub.mockReturnValue(throwError(() => error));
            comp.importTeams();
            expect(importFromSourceExerciseStub).not.toHaveBeenCalled();
            expect(importTeamsStub).toHaveBeenCalledWith(comp.exercise(), comp.sourceTeams(), comp.importStrategy());
            expect(onSuccessStub).not.toHaveBeenCalled();
            expect(onErrorStub).toHaveBeenCalledWith(error);
            expect(comp.isImporting()).toBe(false);
        });
    });

    describe('onTeamsChanged', () => {
        let initImportStub: ReturnType<typeof vi.spyOn>;
        let computeSourceFreeOfConflictsStub: ReturnType<typeof vi.spyOn>;

        beforeEach(() => {
            resetComponent();
            initImportStub = vi.spyOn(comp, 'initImportStrategy');
            computeSourceFreeOfConflictsStub = vi.spyOn(comp, 'computeSourceTeamsFreeOfConflicts');
        });

        it('change component files and convert file teams to normal teams', () => {
            comp.onTeamsChanged(mockSourceTeams);
            expect(initImportStub).toHaveBeenCalledOnce();
            expect(comp.sourceTeams()).toEqual(mockSourceTeams);
            expect(comp.conflictingRegistrationNumbersSet()).toEqual(new Set(registrationNumbers));
            expect(comp.conflictingLoginsSet()).toEqual(new Set(logins));
            expect(computeSourceFreeOfConflictsStub).toHaveBeenCalledOnce();
        });

        it('adds registration number if a student is in two or more teams', () => {
            comp.onTeamsChanged([...mockSourceTeams, ...mockSourceTeams]);
            expect(comp.problematicRegistrationNumbers).toEqual([...mockSourceTeamStudents.map((student) => student.visibleRegistrationNumber), ...registrationNumbers]);
        });

        it('adds login if a student is in two or more teams', () => {
            comp.onTeamsChanged([...mockSourceTeams, ...mockSourceTeams]);
            expect(comp.problematicLogins).toEqual([...mockSourceTeamStudents.map((student) => student.login), ...logins]);
        });
    });

    describe('onSaveSuccess', () => {
        let alertServiceStub: ReturnType<typeof vi.spyOn>;
        let response: Team[];

        beforeEach(() => {
            resetComponent();
            response = mockSourceTeams;
            alertServiceStub = vi.spyOn(alertService, 'success');
        });

        it('change component files and convert file teams to normal teams', async () => {
            vi.useFakeTimers();
            try {
                comp.isImporting.set(true);
                comp.onSaveSuccess(response);
                expect(dialogRefCloseSpy).toHaveBeenCalledWith(mockSourceTeams);
                expect(comp.isImporting()).toBe(false);
                await vi.advanceTimersByTimeAsync(500);
                expect(alertServiceStub).toHaveBeenCalledWith('artemisApp.team.importSuccess', { numberOfImportedTeams: comp.numberOfTeamsToBeImported });
            } finally {
                vi.useRealTimers();
            }
        });
    });

    describe('onSaveError', () => {
        let alertServiceStub: ReturnType<typeof vi.spyOn>;
        let response: HttpErrorResponse;

        beforeEach(() => {
            resetComponent();
            alertServiceStub = vi.spyOn(alertService, 'error');
        });

        it('call alert service', () => {
            response = new HttpErrorResponse({ error: {} });
            comp.isImporting.set(true);
            comp.onSaveError(response);
            expect(comp.isImporting()).toBe(false);
            expect(alertServiceStub).toHaveBeenCalledWith('artemisApp.team.importError');
        });

        it('call alert service if students not found', () => {
            const notFoundRegistrationNumbers = ['1', '2', '3'];
            const notFoundLogins = ['l1', 'l2', 'l3'];
            response = new HttpErrorResponse({ error: { errorKey: 'studentsNotFound', params: { registrationNumbers: notFoundRegistrationNumbers, logins: notFoundLogins } } });
            comp.isImporting.set(true);
            comp.onSaveError(response);
            expect(comp.isImporting()).toBe(false);
            expect(alertServiceStub).toHaveBeenCalledWith('artemisApp.team.errors.registrationNumbersNotFound', { registrationNumbers: notFoundRegistrationNumbers });
            expect(alertServiceStub).toHaveBeenCalledWith('artemisApp.team.errors.loginsNotFound', { logins: notFoundLogins });
        });

        it('call alert service if students appear multiple times', () => {
            const students = [
                { first: 'l1', second: '1' },
                { first: 'l2', second: '2' },
                { first: 'l3', second: '3' },
            ];
            const message = 'l1:1,l2:2,l3:3';
            response = new HttpErrorResponse({ error: { errorKey: 'studentsAppearMultipleTimes', params: { students } } });
            comp.isImporting.set(true);
            comp.onSaveError(response);
            expect(comp.isImporting()).toBe(false);
            expect(alertServiceStub).toHaveBeenCalledWith('artemisApp.team.errors.studentsAppearMultipleTimes', { students: message });
        });
    });

    describe('setShowImportFromExercise', () => {
        let initImportStrategyStub: ReturnType<typeof vi.spyOn>;
        const expectValuesToBeReset = () => {
            expect(comp.sourceTeams()).toBeUndefined();
            expect(comp.sourceExercise()).toBeUndefined();
            expect(comp.isImporting()).toBe(false);
            expect(comp.conflictingLoginsSet()).toEqual(new Set(logins));
            expect(comp.conflictingRegistrationNumbersSet()).toEqual(new Set(registrationNumbers));
            expect(initImportStrategyStub).toHaveBeenCalledOnce();
        };

        beforeEach(() => {
            resetComponent();
            initImportStrategyStub = vi.spyOn(comp, 'initImportStrategy');
            comp.sourceTeams.set(mockSourceTeams);
            comp.sourceExercise.set(mockSourceExercise);
            comp.isImporting.set(true);
            comp.studentsAppearInMultipleTeams.set(true);
            comp.conflictingRegistrationNumbersSet.set(new Set(['1']));
            comp.conflictingLoginsSet.set(new Set(['l1']));
        });

        it('should set show import from exercise to true', () => {
            comp.showImportFromExercise.set(false);
            comp.setShowImportFromExercise(true);
            expect(comp.showImportFromExercise()).toBe(true);
            expectValuesToBeReset();
        });

        it('should set show import from exercise to false', () => {
            comp.setShowImportFromExercise(false);
            expect(comp.showImportFromExercise()).toBe(false);
            expectValuesToBeReset();
        });
    });

    describe('sampleTeamForLegend', () => {
        beforeEach(() => {
            resetComponent();
        });

        it('should return a sample team', () => {
            const team = new Team();
            team.students = [{ ...new User(1, 'ga12abc', 'John', 'Doe', 'john.doe@tum.de'), name: 'John Doe' }];
            expect(comp.sampleTeamForLegend).toEqual(team);
        });
    });

    describe('sampleErrorStudentLoginsForLegend', () => {
        beforeEach(() => {
            resetComponent();
        });

        it('should return a logins of sample team', () => {
            expect(comp.sampleErrorStudentLoginsForLegend).toEqual(['ga12abc']);
        });
    });

    describe('showLegend', () => {
        beforeEach(() => {
            resetComponent();
            comp.sourceTeams.set(mockSourceTeams);
        });

        it('should return false no source teams', () => {
            comp.sourceTeams.set(undefined);
            expect(comp.showLegend).toBe(false);
        });

        it('should return false source teams length is equal to conflict free teams length', () => {
            comp.sourceTeamsFreeOfConflicts.set(mockSourceTeams);
            expect(comp.showLegend).toBe(false);
        });

        it('should return true source teams length not equal to conflict free teams length', () => {
            comp.sourceTeamsFreeOfConflicts.set([]);
            expect(comp.showLegend).toBe(true);
        });
    });

    describe('problematicRegistrationNumbers', () => {
        beforeEach(() => {
            resetComponent();
        });

        it('should return union of registration number arrays', () => {
            const conflictingRegistrationNumbers = ['1', '2', '3'];
            comp.conflictingRegistrationNumbersSet.set(new Set(conflictingRegistrationNumbers));
            expect(comp.problematicRegistrationNumbers).toEqual(conflictingRegistrationNumbers);
        });
    });

    describe('problematicLogins', () => {
        beforeEach(() => {
            resetComponent();
        });

        it('should return array of conflicting logins set', () => {
            const conflictingLogins = ['l1', 'l2', 'l3'];
            comp.conflictingLoginsSet.set(new Set(conflictingLogins));
            expect(comp.problematicLogins).toEqual(conflictingLogins);
        });
    });
});
