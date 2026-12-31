import { OnDestroy, Service, inject } from '@angular/core';
import { AccountService } from 'app/core/auth/account.service';
import { User } from 'app/account/user/user.model';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { Course } from 'app/course/shared/entities/course.model';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { StudentWithTeam, Team, TeamAssignmentPayload } from 'app/exercise/shared/entities/team/team.model';
import { AssessmentQueueTeam, assessmentQueueTeamFromResponse, courseFromTeamExercises, teamFromResponse, toTeamImport, toTeamInput } from 'app/exercise/team/team-api.mapper';
import { downloadFile } from 'app/foundation/util/download.util';
import { TeamApi } from 'app/openapi/api/team-api';
import { TeamImportStrategyType } from 'app/openapi/model/team-import-strategy-type';
import { Observable, Subscription } from 'rxjs';
import { filter, map, share } from 'rxjs/operators';

export type TeamOverviewPurpose = 'student' | 'staff';

const teamAssignmentUpdatesWebsocketTopic = '/user/topic/team-assignments';

export interface ITeamService {
    /**
     * Create a team for a given exercise
     * @param {Exercise} exercise - Exercise to create the team for
     * @param {Team} team - Team to create
     */
    create(exercise: Exercise, team: Team): Observable<Team>;

    /**
     * Update a team
     * @param {Exercise} exercise - Exercise the team belongs to
     * @param {Team} team - Team to update
     */
    update(exercise: Exercise, team: Team): Observable<Team>;

    /**
     * Get a team belonging to a given exercise
     * @param {Exercise} exercise - Exercise to search through
     * @param {number} teamId - Team to search for
     */
    find(exercise: Exercise, teamId: number): Observable<Team>;

    /**
     * Get all teams belonging to a given exercise
     * @param {number} exerciseId - Exercise to search through
     * @param {number} teamOwnerId - Optional team owner id by which to filter exercises
     */
    findAllByExerciseId(exerciseId: number, teamOwnerId?: number): Observable<Team[]>;

    /**
     * Import the teams of an existing source exercise
     * @param {Exercise} exercise - Exercise the teams should be imported into
     * @param {Exercise} sourceExercise - Exercise the teams should be imported from
     * @param {TeamImportStrategyType} importStrategyType - Strategy to use for the import
     */
    importTeamsFromSourceExercise(exercise: Exercise, sourceExercise: Exercise, importStrategyType: TeamImportStrategyType): Observable<Team[]>;

    /**
     * Import the teams of an existing source exercise
     * @param {Exercise} exercise - Exercise the teams should be imported into
     * @param {Team[]} teams - Teams that should be imported into the exercise
     * @param {TeamImportStrategyType} importStrategyType - How the teams should be imported
     */
    importTeams(exercise: Exercise, teams: Team[], importStrategyType: TeamImportStrategyType): Observable<Team[]>;

    /**
     * Finds a course with all its team exercises and participations in which the given team exists
     * @param {Course} course - Course which to find
     * @param {Team} team - Team for which to find exercises and participations (by team short name)
     */
    findCourseWithExercisesAndParticipationsForTeam(course: Course, team: Team, purpose?: TeamOverviewPurpose): Observable<Course>;

    /**
     * Exports given teams into json file
     * @param teams Teams to add to export file
     */
    exportTeams(teams: Team[]): void;
}

@Service()
export class TeamService implements ITeamService, OnDestroy {
    private readonly teamApi = inject(TeamApi);
    private readonly websocketService = inject(WebsocketService);
    private readonly accountService = inject(AccountService);

    // Team Assignment Update Stream
    private teamAssignmentUpdates$?: Observable<TeamAssignmentPayload>;
    private teamAssignmentUpdatesResolver!: () => void; // assigned in teamAssignmentUpdates getter before the websocket callback invokes it
    private authenticationStateSubscriber!: Subscription; // assigned in teamAssignmentUpdates getter before the auth-state callback unsubscribes it
    private websocketStatusSubscription?: Subscription;

    ngOnDestroy(): void {
        this.websocketStatusSubscription?.unsubscribe();
    }

    /**
     * Create a team for a given exercise
     * @param {Exercise} exercise - Exercise to create the team for
     * @param {Team} team - Team to create
     */
    create(exercise: Exercise, team: Team): Observable<Team> {
        return this.teamApi.createTeam(exercise.id!, toTeamInput(team)).pipe(map(teamFromResponse));
    }

    /**
     * Update a team
     * @param {Exercise} exercise - Exercise the team belongs to
     * @param {Team} team - Team to update
     */
    update(exercise: Exercise, team: Team): Observable<Team> {
        return this.teamApi.updateTeam(exercise.id!, team.id!, toTeamInput(team)).pipe(map(teamFromResponse));
    }

    /**
     * Get a team belonging to a given exercise
     * @param {Exercise} exercise - Exercise to search through
     * @param {number} teamId - Team to search for
     */
    find(exercise: Exercise, teamId: number): Observable<Team> {
        return this.teamApi.getTeam(exercise.id!, teamId).pipe(map(teamFromResponse));
    }

    /**
     * Get all teams belonging to a given exercise
     * @param {number} exerciseId - Exercise to search through
     * @param {number} teamOwnerId - Optional team owner id by which to filter exercises
     */
    findAllByExerciseId(exerciseId: number, teamOwnerId?: number): Observable<Team[]> {
        return this.teamApi.getTeamsForExercise(exerciseId, teamOwnerId || undefined).pipe(map((teams) => teams.map(teamFromResponse)));
    }

    /** Loads the team assessment queue and converts its dates without claiming submissions. */
    findAssessmentQueueTeams(exerciseId: number, correctionRound = 0): Observable<AssessmentQueueTeam[]> {
        return this.teamApi.getAssessmentQueueTeams(exerciseId, correctionRound).pipe(map((teams) => teams.map(assessmentQueueTeamFromResponse)));
    }

    /**
     * Import the teams of an existing source exercise
     * @param {Exercise} exercise - Exercise the teams should be imported into
     * @param {Team[]} teams - Teams that should be imported into the exercise
     */
    importTeams(exercise: Exercise, teams: Team[], importStrategyType: TeamImportStrategyType): Observable<Team[]> {
        return this.teamApi.importTeamsFromList(exercise.id!, importStrategyType, teams.map(toTeamImport)).pipe(map((importedTeams) => importedTeams.map(teamFromResponse)));
    }

    /**
     * Import the teams of an existing source exercise
     * @param {Exercise} exercise - Exercise the teams should be imported into
     * @param {Exercise} sourceExercise - Exercise the teams should be imported from
     * @param {TeamImportStrategyType} importStrategyType - Strategy to use for the import
     */
    importTeamsFromSourceExercise(exercise: Exercise, sourceExercise: Exercise, importStrategyType: TeamImportStrategyType): Observable<Team[]> {
        return this.teamApi.importTeamsFromSourceExercise(exercise.id!, sourceExercise.id!, importStrategyType).pipe(map((importedTeams) => importedTeams.map(teamFromResponse)));
    }

    /**
     * Finds a course with all its team exercises and participations in which the given team exists
     * @param {Course} course - Course which to find
     * @param {Team} team - Team for which to find exercises and participations (by team short name)
     */
    // TODO: Move this method to the CourseManagementService
    findCourseWithExercisesAndParticipationsForTeam(course: Course, team: Team, purpose: TeamOverviewPurpose = 'student'): Observable<Course> {
        const request =
            purpose === 'staff'
                ? this.teamApi.getCourseWithExercisesAndParticipationsForTeamForStaff(course.id!, team.shortName!)
                : this.teamApi.getCourseWithExercisesAndParticipationsForTeam(course.id!, team.shortName!);
        return request.pipe(
            map((response) => {
                const courseOfTeam = courseFromTeamExercises(response);
                this.accountService.setAccessRightsForCourse(courseOfTeam);
                return courseOfTeam;
            }),
        );
    }

    /**
     * Exports given teams into json file
     * @param teams Teams to add to export file
     */
    exportTeams(teams: Team[]) {
        // Make list of teams which we need to export,
        const exportedTeams: StudentWithTeam[] = [];
        teams.forEach((team) => {
            if (team.students) {
                team.students.forEach((student) => {
                    const exportStudent: StudentWithTeam = {
                        teamName: team.name ?? '',
                        username: student.login ?? '',
                    };
                    if (student.firstName) {
                        exportStudent.firstName = student.firstName;
                    }
                    if (student.lastName) {
                        exportStudent.lastName = student.lastName;
                    }
                    if (student.visibleRegistrationNumber) {
                        exportStudent.registrationNumber = student.visibleRegistrationNumber;
                    }
                    exportedTeams.push(exportStudent);
                });
            }
        });
        // Make blob from the list of teams and download the file,
        const teamJson = JSON.stringify(exportedTeams);
        const blob = new Blob([teamJson], { type: 'application/json' });
        downloadFile(blob, 'teams.json');
    }

    /**
     * Returns a promise of an observable that emits team assignment updates
     *
     * 1. If there is already an update stream, return it
     * 2. If there is no update stream yet, wait for the user to log in and create a new update stream
     */
    get teamAssignmentUpdates(): Promise<Observable<TeamAssignmentPayload>> {
        return new Promise((resolve) => {
            if (this.teamAssignmentUpdates$) {
                return resolve(this.teamAssignmentUpdates$);
            }
            this.authenticationStateSubscriber = this.accountService.getAuthenticationState().subscribe((user: User | undefined) => {
                setTimeout(() => {
                    if (user) {
                        this.teamAssignmentUpdatesResolver = () => resolve(this.newTeamAssignmentUpdates$);
                        this.websocketStatusSubscription = this.websocketService.connectionState
                            .pipe(filter((status) => status.connected))
                            .subscribe(() => this.teamAssignmentUpdatesResolver());
                    } else {
                        this.websocketStatusSubscription?.unsubscribe();
                        this.teamAssignmentUpdates$ = undefined;
                        this.authenticationStateSubscriber.unsubscribe();
                    }
                }, 500);
            });
        });
    }

    /**
     * Subscribes to the team assignment updates websocket topic and stores the stream in teamAssignmentUpdates$.
     * The stream is shared but does not replay earlier updates: every consumer loads its data from the server when it opens, and that data already contains the earlier updates,
     * so replaying them to a later subscriber would overwrite what it just loaded, for example a participation that the student started after being removed from a team.
     */
    private get newTeamAssignmentUpdates$(): Observable<TeamAssignmentPayload> {
        this.teamAssignmentUpdates$ = this.websocketService.subscribe<TeamAssignmentPayload>(teamAssignmentUpdatesWebsocketTopic).pipe(share());
        return this.teamAssignmentUpdates$;
    }
}
