import { TumAetUiRadioButtonComponent } from '@tumaet/ui-angular/radio-button';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { Component, OnDestroy, OnInit, ViewEncapsulation, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { TumAetUiDialogConfig, TumAetUiDialogRef } from '@tumaet/ui-angular/dialog';
import { AlertService } from 'app/foundation/service/alert.service';
import { HttpErrorResponse } from '@angular/common/http';
import { Subject } from 'rxjs';
import { TeamService } from 'app/exercise/team/team.service';
import { Team } from 'app/exercise/shared/entities/team/team.model';
import { TeamImportStrategyType as ImportStrategy } from 'app/openapi/model/team-import-strategy-type';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ActionType } from 'app/shared-ui/delete-dialog/delete-dialog.model';
import { flatMap } from 'lodash-es';
import { User } from 'app/account/user/user.model';
import { faBan } from '@fortawesome/free-solid-svg-icons/faBan';
import { faCircleNotch } from '@fortawesome/free-solid-svg-icons/faCircleNotch';
import { faSpinner } from '@fortawesome/free-solid-svg-icons/faSpinner';
import { faUpload } from '@fortawesome/free-solid-svg-icons/faUpload';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { TeamsImportFromFileFormComponent } from './teams-import-from-file-form.component';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TeamExerciseSearchComponent } from '../team-exercise-search/team-exercise-search.component';
import { TeamStudentsListComponent } from '../team-participate/team-students-list.component';
import { DeleteButtonDirective } from 'app/shared-ui/delete-dialog/directive/delete-button.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

@Component({
    selector: 'jhi-teams-import-dialog',
    templateUrl: './teams-import-dialog.component.html',
    styleUrls: ['./teams-import-dialog.component.css'],
    encapsulation: ViewEncapsulation.None,
    imports: [
        TumAetUiRadioButtonComponent,
        TumAetUiButtonDirective,
        FormsModule,
        TranslateDirective,
        TeamsImportFromFileFormComponent,
        HelpIconComponent,
        FaIconComponent,
        TeamExerciseSearchComponent,
        TeamStudentsListComponent,
        DeleteButtonDirective,
        ArtemisTranslatePipe,
    ],
})
export class TeamsImportDialogComponent implements OnInit, OnDestroy {
    private teamService = inject(TeamService);
    private readonly dialogRef = inject<TumAetUiDialogRef<Team[], TeamsImportDialogComponent>>(TumAetUiDialogRef);
    private readonly dialogConfig = inject<TumAetUiDialogConfig<{ exercise: Exercise; teams: Team[] }>>(TumAetUiDialogConfig);
    private alertService = inject(AlertService);

    readonly ImportStrategy = ImportStrategy;
    readonly ActionType = ActionType;

    // Inputs come from TumAetUiDialogConfig.data. Initialize at field declaration to
    // avoid ExpressionChangedAfterItHasBeenCheckedError in zoneless dev mode.
    readonly exercise = signal<Exercise>(this.dialogConfig.data!.exercise);
    readonly teams = signal<Team[]>(this.dialogConfig.data!.teams); // existing teams already in exercise

    // The fields below are read across large parts of the template (directly or through getters) and are
    // mutated from async callbacks (the `loadSourceTeams` / `importTeams` HTTP subscribes, the import-error
    // handlers) as well as child output events. They are signals so the template renders under zoneless CD.
    readonly sourceExercise = signal<Exercise | undefined>(undefined);

    readonly searchingExercises = signal(false);
    readonly searchingExercisesFailed = signal(false);
    readonly searchingExercisesNoResultsForQuery = signal<string | undefined>(undefined);

    readonly sourceTeams = signal<Team[] | undefined>(undefined);
    readonly loadingSourceTeams = signal(false);
    readonly loadingSourceTeamsFailed = signal(false);

    readonly importStrategy = signal<ImportStrategy | undefined>(undefined);
    readonly defaultImportStrategy: ImportStrategy = ImportStrategy.CreateOnly;

    readonly isImporting = signal(false);
    readonly showImportFromExercise = signal(true);

    // computed properties
    readonly teamShortNamesAlreadyExistingInExercise = signal<string[]>([]);
    readonly sourceTeamsFreeOfConflicts = signal<Team[]>([]);

    readonly conflictingRegistrationNumbersSet = signal<Set<string>>(new Set<string>());

    readonly conflictingLoginsSet = signal<Set<string>>(new Set<string>());

    readonly studentsAppearInMultipleTeams = signal(false);

    private dialogErrorSource = new Subject<string>();
    dialogError$ = this.dialogErrorSource.asObservable();

    // Icons
    faBan = faBan;
    faSpinner = faSpinner;
    faCircleNotch = faCircleNotch;
    faUpload = faUpload;

    /**
     * Life cycle hook to indicate component creation is done
     */
    ngOnInit() {
        this.computePotentialConflictsBasedOnExistingTeams();
        // The dialog data holds only the teams that the page shows ("Own teams" hides the others), but an import affects all teams of the exercise.
        this.teamService.findAllByExerciseId(this.exercise().id!).subscribe((teams) => {
            this.teams.set(teams);
            this.computePotentialConflictsBasedOnExistingTeams();
            if (this.sourceTeams()) {
                this.computeSourceTeamsFreeOfConflicts();
            }
        });
    }

    /**
     * Life cycle hook to indicate component destruction is done
     */
    ngOnDestroy(): void {
        this.dialogErrorSource.unsubscribe();
    }

    /**
     * Load teams from source exercise
     * @param {Exercise} sourceExercise - Source exercise to load teams from
     */
    loadSourceTeams(sourceExercise: Exercise) {
        this.sourceTeams.set(undefined);
        this.loadingSourceTeams.set(true);
        this.loadingSourceTeamsFailed.set(false);
        this.teamService.findAllByExerciseId(sourceExercise.id!).subscribe({
            next: (teams) => {
                this.sourceTeams.set(teams);
                this.computeSourceTeamsFreeOfConflicts();
                this.loadingSourceTeams.set(false);
            },
            error: () => {
                this.loadingSourceTeams.set(false);
                this.loadingSourceTeamsFailed.set(true);
            },
        });
    }

    /**
     * Method is called when the user has selected an exercise using the autocomplete select field
     *
     * The import strategy is reset and the source teams are loaded for the selected exercise
     *
     * @param exercise Exercise that was selected as a source exercise
     */
    onSelectSourceExercise(exercise: Exercise) {
        this.sourceExercise.set(exercise);
        this.initImportStrategy();
        this.loadSourceTeams(exercise);
    }

    /**
     * If the exercise has no teams yet, the user doesn't have to choose an import strategy
     * since there is no need for conflict handling decisions when no teams exist yet.
     */
    initImportStrategy() {
        this.importStrategy.set(this.teams().length === 0 ? this.defaultImportStrategy : undefined);
    }

    /**
     * Computes lists of potential conflict sources:
     * 1. The existing team short names of team already in this exercise
     * 2. The logins of students who already belong to teams of this exercise
     * 3. Registration numbers of students who already belong to teams of this exercise
     */
    computePotentialConflictsBasedOnExistingTeams() {
        this.teamShortNamesAlreadyExistingInExercise.set(this.teams().map((team) => team.shortName!));
        const studentLoginsAlreadyExistingInExercise = flatMap(this.teams(), (team) => team.students!.map((student) => student.login!));
        const studentRegistrationNumbersAlreadyExistingInExercise = flatMap(this.teams(), (team) => team.students!.map((student) => student.visibleRegistrationNumber || ''));
        this.conflictingRegistrationNumbersSet.set(this.addArrayToSet(this.conflictingRegistrationNumbersSet(), studentRegistrationNumbersAlreadyExistingInExercise));
        this.conflictingLoginsSet.set(this.addArrayToSet(this.conflictingLoginsSet(), studentLoginsAlreadyExistingInExercise));
    }

    /**
     * Computes a list of all source teams that are conflict-free (i.e. could be imported without any problems)
     */
    computeSourceTeamsFreeOfConflicts() {
        this.sourceTeamsFreeOfConflicts.set(this.sourceTeams()!.filter((team: Team) => this.isSourceTeamFreeOfAnyConflicts(team)));
    }

    /**
     * Predicate that returns true iff the given source team is conflict-free
     *
     * This is the case if the following conditions are fulfilled:
     * 1. No team short name unique constraint violation
     * 2. No student is in the team that is already assigned to a team of the exercise
     * 3. No student in the team is also in another team
     *
     * @param sourceTeam Team which is checked for conflicts
     */
    isSourceTeamFreeOfAnyConflicts(sourceTeam: Team): boolean {
        // Short name of source team already exists among teams of destination exercise
        if (this.teamShortNamesAlreadyExistingInExercise().includes(sourceTeam.shortName!)) {
            return false;
        }
        // One of the students of the source team is already part of a team in the destination exercise
        if (sourceTeam.students!.some((student) => student.login && this.conflictingLoginsSet().has(student.login))) {
            return false;
        }

        // One of the students of the source team is already part of a team in the destination exercise or of another imported team
        if (!this.showImportFromExercise()) {
            if (sourceTeam.students!.some((student) => student.visibleRegistrationNumber && this.conflictingRegistrationNumbersSet().has(student.visibleRegistrationNumber))) {
                return false;
            }
        }

        // This source team can be imported without any issues
        return true;
    }

    get numberOfConflictFreeSourceTeams(): number {
        return this.sourceTeamsFreeOfConflicts().length;
    }

    get numberOfTeamsToBeDeleted() {
        switch (this.importStrategy()) {
            case ImportStrategy.PurgeExisting:
                return this.teams().length;
            case ImportStrategy.CreateOnly:
                return 0;
            default:
                return 0;
        }
    }

    get numberOfTeamsToBeImported() {
        switch (this.importStrategy()) {
            case ImportStrategy.PurgeExisting:
                return this.sourceTeams()!.length;
            case ImportStrategy.CreateOnly:
                return this.numberOfConflictFreeSourceTeams;
            default:
                return 0;
        }
    }

    get numberOfTeamsAfterImport() {
        switch (this.importStrategy()) {
            case ImportStrategy.PurgeExisting:
                return this.sourceTeams()!.length;
            case ImportStrategy.CreateOnly:
                return this.teams().length + this.numberOfConflictFreeSourceTeams;
            default:
                return 0;
        }
    }

    /**
     * Computed flag whether to prompt the user to pick an import strategy.
     *
     * Conditions that need to be fulfilled in order for the strategy choices to show:
     * 1. A source exercise has been selected
     * 2. The source exercise has teams that could be imported
     * 3. The current exercise already has existing teams in it
     */
    get showImportStrategyChoices(): boolean {
        const sourceTeams = this.sourceTeams();
        if (this.showImportFromExercise()) {
            return this.sourceExercise() !== undefined && sourceTeams !== undefined && sourceTeams.length > 0 && this.teams().length > 0;
        }
        return sourceTeams !== undefined && sourceTeams.length > 0 && this.teams().length > 0;
    }

    /**
     * Update the strategy to use for importing
     * @param {ImportStrategy} importStrategy - Strategy to use
     */
    updateImportStrategy(importStrategy: ImportStrategy) {
        this.importStrategy.set(importStrategy);
    }

    /**
     * Computed flag whether to show the import preview numbers in the footer of the modal
     */
    get showImportPreviewNumbers(): boolean {
        const sourceTeams = this.sourceTeams();
        if (this.showImportFromExercise()) {
            return this.sourceExercise() !== undefined && sourceTeams !== undefined && sourceTeams.length > 0 && Boolean(this.importStrategy());
        }
        return this.studentsAppearInMultipleTeams() || (sourceTeams !== undefined && sourceTeams.length > 0 && Boolean(this.importStrategy()));
    }

    /**
     * The import button is disabled if one of the following conditions apply:
     *
     * 1. Import is already in progress
     * 2. No source exercise has been selected yet
     * 3. Source teams have not been loaded yet
     * 4. No import strategy has been chosen yet
     * 5. There are no (conflict-free depending on strategy) source teams to be imported
     * 6. Student's registration number appears more than once
     * 7. Student's login appears more than once
     */
    get isSubmitDisabled(): boolean {
        const sourceTeams = this.sourceTeams();
        if (this.showImportFromExercise()) {
            return this.isImporting() || !this.sourceExercise() || !sourceTeams || !this.importStrategy() || !this.numberOfTeamsToBeImported;
        }
        return !sourceTeams || sourceTeams.length === 0 || !this.importStrategy() || !this.numberOfTeamsToBeImported || this.studentsAppearInMultipleTeams();
    }

    /**
     * Cancel the import dialog
     */
    clear() {
        this.dialogRef.close(undefined);
    }

    /**
     * Method is called if the strategy "Purge existing" has been chosen and the user has confirmed the delete action
     */
    purgeAndImportTeams() {
        this.dialogErrorSource.next('');
        this.importTeams();
    }

    /**
     * Is called when the user clicks on "Import" in the modal and sends the import request to the server
     */
    importTeams() {
        if (this.isSubmitDisabled) {
            return;
        }
        if (this.showImportFromExercise()) {
            this.isImporting.set(true);
            this.teamService.importTeamsFromSourceExercise(this.exercise(), this.sourceExercise()!, this.importStrategy()!).subscribe({
                next: (teams) => this.onSaveSuccess(teams),
                error: (error) => this.onSaveError(error),
            });
        } else if (this.sourceTeams()) {
            this.resetConflictingSets();
            this.teamService.importTeams(this.exercise(), this.sourceTeams()!, this.importStrategy()!).subscribe({
                next: (teams) => this.onSaveSuccess(teams),
                error: (error) => this.onSaveError(error),
            });
        }
    }

    /**
     * Updates source teams to given teams
     * Finds logins and registration numbers which appears multiple times
     * Resets current state of arrays of registration numbers and logins
     * @param {Team[]} fileTeams - Teams which its students only have visible registration number
     */
    onTeamsChanged(fileTeams: Team[]) {
        this.initImportStrategy();
        this.sourceTeams.set(fileTeams);
        this.resetConflictingSets();
        const students: User[] = flatMap(fileTeams, (fileTeam) => fileTeam.students ?? []);
        const studentLoginsAlreadyExistingInOtherTeams = this.findIdentifiersWhichAppearsMultipleTimes(students, 'login');
        const studentRegistrationNumbersAlreadyExistingInOtherTeams = this.findIdentifiersWhichAppearsMultipleTimes(students, 'visibleRegistrationNumber');
        this.studentsAppearInMultipleTeams.set(studentLoginsAlreadyExistingInOtherTeams.length > 0 || studentRegistrationNumbersAlreadyExistingInOtherTeams.length > 0);
        this.conflictingRegistrationNumbersSet.set(this.addArrayToSet(this.conflictingRegistrationNumbersSet(), studentRegistrationNumbersAlreadyExistingInOtherTeams));
        this.conflictingLoginsSet.set(this.addArrayToSet(this.conflictingLoginsSet(), studentLoginsAlreadyExistingInOtherTeams));
        this.computeSourceTeamsFreeOfConflicts();
    }

    /**
     * Calculates which identifier appeared how many times and returns those appear more than once
     * @param users Users array to find identifiers that appear multiple times in
     * @param identifier Which identifier to use when searching for multiple occurrences
     * @returns Identifiers which appeared multiple times in user array
     */
    private findIdentifiersWhichAppearsMultipleTimes(users: User[], identifier: 'login' | 'visibleRegistrationNumber') {
        const occurrenceMap = new Map();
        users.forEach((user) => {
            const identifierValue = user[identifier];
            if (identifierValue) {
                if (occurrenceMap.get(identifierValue)) {
                    occurrenceMap.set(identifierValue, occurrenceMap.get(identifierValue) + 1);
                } else {
                    occurrenceMap.set(identifierValue, 1);
                }
            }
        });
        return [...occurrenceMap.keys()].filter((key) => occurrenceMap.get(key) > 1);
    }

    /**
     * Hook to indicate a success on save
     * @param teams - All teams of the exercise after the import
     */
    onSaveSuccess(teams: Team[]) {
        this.dialogRef.close(teams);
        this.isImporting.set(false);

        setTimeout(() => {
            this.alertService.success('artemisApp.team.importSuccess', { numberOfImportedTeams: this.numberOfTeamsToBeImported });
        }, 500);
    }

    /**
     * Hook to indicate an error on save
     * Handles studentsNotFound and studentsAppearMultipleTimes errors
     * Shows generic import error message if error is not one of the above
     * @param {HttpErrorResponse} httpErrorResponse - The occurred error
     */
    onSaveError(httpErrorResponse: HttpErrorResponse) {
        const { errorKey, params } = httpErrorResponse.error;
        switch (errorKey) {
            case 'studentsNotFound':
                const { registrationNumbers, logins } = params;
                this.onStudentsNotFoundError(registrationNumbers, logins);
                break;
            case 'studentsAppearMultipleTimes':
                const { students } = params;
                this.onStudentsAppearMultipleTimesError(students);
                break;
            default:
                this.alertService.error('artemisApp.team.importError');
                break;
        }
        this.isImporting.set(false);
    }

    /**
     * Gets not found registration numbers and logins
     * Assigns them to appropriate array on the class
     * Shows user which registration numbers and logins could not be found
     * @param registrationNumbers with which a student could not be found
     * @param logins with which a student could not be found
     */
    private onStudentsNotFoundError(registrationNumbers: string[], logins: string[]) {
        const notFoundRegistrationNumbers = registrationNumbers;
        const notFoundLogins = logins;
        if (notFoundRegistrationNumbers.length > 0) {
            this.alertService.error('artemisApp.team.errors.registrationNumbersNotFound', { registrationNumbers: notFoundRegistrationNumbers });
            this.conflictingRegistrationNumbersSet.set(this.addArrayToSet(this.conflictingRegistrationNumbersSet(), notFoundRegistrationNumbers));
        }
        if (notFoundLogins.length > 0) {
            this.alertService.error('artemisApp.team.errors.loginsNotFound', { logins: notFoundLogins });
            this.conflictingLoginsSet.set(this.addArrayToSet(this.conflictingLoginsSet(), notFoundLogins));
        }
    }

    /**
     * Gets pairs of login-registration number of students which could not be found
     * Assigns them to appropriate array on the class
     * Shows user which students could not be found
     * @param studentsAppearMultipleTimes login-registration number pairs of students which could not be found
     */
    private onStudentsAppearMultipleTimesError(studentsAppearMultipleTimes: { first: string; second: string }[]) {
        if (studentsAppearMultipleTimes.length > 0) {
            this.studentsAppearInMultipleTeams.set(true);
            const studentLoginsAlreadyExistingInOtherTeams = studentsAppearMultipleTimes.map((student) => student.first);
            this.conflictingLoginsSet.set(this.addArrayToSet(this.conflictingLoginsSet(), studentLoginsAlreadyExistingInOtherTeams));
            const studentRegistrationNumbersAlreadyExistingInOtherTeams = studentsAppearMultipleTimes.map((student) => student.second);
            this.conflictingRegistrationNumbersSet.set(this.addArrayToSet(this.conflictingRegistrationNumbersSet(), studentRegistrationNumbersAlreadyExistingInOtherTeams));
            this.alertService.error('artemisApp.team.errors.studentsAppearMultipleTimes', {
                students: studentsAppearMultipleTimes.map((student) => `${student.first}:${student.second}`).join(','),
            });
        }
    }

    /**
     * Update showing whether the source selection or file selection and reset values
     * @param {boolean} showFromExercise - New value to set
     */
    setShowImportFromExercise(showFromExercise: boolean) {
        this.showImportFromExercise.set(showFromExercise);
        this.sourceTeams.set(undefined);
        this.sourceExercise.set(undefined);
        this.initImportStrategy();
        this.isImporting.set(false);
        this.resetConflictingSets();
    }

    /**
     * @returns A sample team that can be used to render the different conflict states in the legend below the source teams
     */
    get sampleTeamForLegend() {
        const team = new Team();
        const student = new User(1, 'ga12abc', 'John', 'Doe', 'john.doe@tum.de');
        student.name = `${student.firstName} ${student.lastName}`;
        team.students = [student];
        return team;
    }

    get sampleErrorStudentLoginsForLegend(): string[] {
        return this.sampleTeamForLegend.students!.map((student) => student.login).filter((login) => login !== undefined);
    }

    get showLegend() {
        const sourceTeams = this.sourceTeams();
        return Boolean(sourceTeams && this.numberOfConflictFreeSourceTeams !== sourceTeams.length);
    }

    get problematicRegistrationNumbers() {
        return [...this.conflictingRegistrationNumbersSet()];
    }

    get problematicLogins() {
        return [...this.conflictingLoginsSet()];
    }

    /**
     * Adds given array to given set and returns a new set
     * @param set to add array to
     * @param array that will be added to set
     * @returns A set that has values of both given set and array
     */
    private addArrayToSet(set: Set<string>, array: string[]) {
        return new Set([...array, ...set.values()]);
    }

    /**
     * Reset conflicting logins and registration numbers set
     * Sets students appear in multiple teams to false
     * Recomputes potential conflicts
     */
    private resetConflictingSets() {
        this.conflictingLoginsSet.set(new Set());
        this.conflictingRegistrationNumbersSet.set(new Set());
        this.studentsAppearInMultipleTeams.set(false);
        this.computePotentialConflictsBasedOnExistingTeams();
    }
}
