import { Component, OnDestroy, OnInit, inject, signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { Subscription } from 'rxjs';
import dayjs from 'dayjs/esm';
import { ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { CommitInfo, ProgrammingSubmission } from 'app/programming/shared/entities/programming-submission.model';
import { ProgrammingExerciseParticipationService } from 'app/programming/manage/services/programming-exercise-participation.service';
import { tap } from 'rxjs/operators';
import { ProgrammingExerciseService } from 'app/programming/manage/services/programming-exercise.service';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { SolutionProgrammingExerciseParticipation } from 'app/exercise/shared/entities/participation/solution-programming-exercise-participation.model';
import { TemplateProgrammingExerciseParticipation } from 'app/exercise/shared/entities/participation/template-programming-exercise-participation.model';
import { ProgrammingExerciseStudentParticipation } from 'app/exercise/shared/entities/participation/programming-exercise-student-participation.model';
import { CommitsInfoComponent } from 'app/programming/shared/commits-info/commits-info.component';
import { RepositoryType } from 'app/programming/shared/code-editor/model/code-editor.model';

@Component({
    selector: 'jhi-commit-history',
    templateUrl: './commit-history.component.html',
    imports: [CommitsInfoComponent],
})
export class CommitHistoryComponent implements OnInit, OnDestroy {
    private route = inject(ActivatedRoute);
    private programmingExerciseParticipationService = inject(ProgrammingExerciseParticipationService);
    private programmingExerciseService = inject(ProgrammingExerciseService);

    readonly PROGRAMMING = ExerciseType.PROGRAMMING;
    readonly dayjs = dayjs;

    readonly participation = signal<TemplateProgrammingExerciseParticipation | SolutionProgrammingExerciseParticipation | ProgrammingExerciseStudentParticipation>(undefined!);
    exerciseId!: number; // set in ngOnInit() from route params before any read
    repositoryType!: RepositoryType; // set in ngOnInit() from route params before any read
    repositoryId?: number; // acts as both participationId (USER repositories) and repositoryId (AUXILIARY repositories), undefined for TEMPLATE, SOLUTION and TEST
    paramSub?: Subscription;
    readonly commits = signal<CommitInfo[]>([]);
    commitsInfoSubscription?: Subscription;
    participationSub?: Subscription;

    exercise!: ProgrammingExercise; // set in loadDifferentParticipation() tap before it is read in the same subscription

    isTestRepository = false;

    ngOnDestroy() {
        this.paramSub?.unsubscribe();
        this.commitsInfoSubscription?.unsubscribe();
        this.participationSub?.unsubscribe();
    }

    /**
     * On init, subscribe to the route params to get the participation id and load the participation.
     */
    ngOnInit() {
        this.paramSub = this.route.params.subscribe((params) => {
            this.exerciseId = Number(params['exerciseId']);
            this.repositoryType = params['repositoryType'] ?? RepositoryType.USER;
            this.repositoryId = Number(params['repositoryId']);
            if (this.repositoryId && this.repositoryType === RepositoryType.USER) {
                this.loadStudentParticipation();
            } else {
                this.loadDifferentParticipation();
            }
        });
    }

    private loadDifferentParticipation() {
        this.participationSub = this.programmingExerciseService
            .findWithTemplateAndSolutionParticipation(this.exerciseId, true)
            .pipe(
                tap((exerciseRes) => {
                    this.exercise = exerciseRes.body!;
                    if (this.repositoryType === 'TEMPLATE') {
                        const participation = this.exercise.templateParticipation!;
                        participation.programmingExercise = this.exercise;
                        this.participation.set(participation);
                    } else if (this.repositoryType === 'SOLUTION') {
                        const participation = this.exercise.solutionParticipation!;
                        participation.programmingExercise = this.exercise;
                        this.participation.set(participation);
                    } else if (this.repositoryType === 'TESTS') {
                        this.isTestRepository = true;
                        this.participation.set(this.exercise.templateParticipation!);
                    } else if (this.repositoryType === 'AUXILIARY') {
                        this.participation.set(this.exercise.templateParticipation!);
                    }
                }),
            )
            .subscribe({
                next: () => {
                    this.handleCommits();
                },
            });
    }

    private loadStudentParticipation() {
        this.participationSub = this.programmingExerciseParticipationService.getCommitHistoryWithResults(this.repositoryId!).subscribe(({ participation, commits }) => {
            this.participation.set(participation);
            this.commits.set(this.sortCommitsByTimestampDesc(commits));
            this.setCommitResults();
        });
    }

    private handleCommits() {
        if (this.repositoryType === RepositoryType.AUXILIARY) {
            this.handleAuxiliaryRepositoryCommits();
        } else {
            this.handleTemplateSolutionTestRepositoryCommits();
        }
    }

    /**
     * Retrieves the commit history for an auxiliary repository
     * The last commit is always the template commit and is added to the list of commits.
     * @private
     */
    private handleAuxiliaryRepositoryCommits() {
        this.commitsInfoSubscription = this.programmingExerciseParticipationService
            .retrieveCommitHistoryForAuxiliaryRepository(this.exerciseId, this.repositoryId!)
            .subscribe((commits) => {
                this.commits.set(this.sortCommitsByTimestampDesc(commits));
            });
    }

    /**
     * Retrieves the commit history for template/solution/test repositories.
     * The last commit is always the template commit and is added to the list of commits.
     * @private
     */
    private handleTemplateSolutionTestRepositoryCommits() {
        this.commitsInfoSubscription = this.programmingExerciseParticipationService
            .retrieveCommitHistoryForTemplateSolutionOrTests(this.exerciseId, this.repositoryType)
            .subscribe((commits) => {
                this.commits.set(this.sortCommitsByTimestampDesc(commits));
                if (!this.isTestRepository) {
                    this.setCommitResults();
                }
            });
    }

    /**
     * Sets the result of the commit if it exists.
     * @private
     */
    private setCommitResults() {
        const byHash = new Map<string, NonNullable<CommitInfo['result']>>();
        for (const submission of this.participation().submissions ?? []) {
            const hash = (submission as ProgrammingSubmission).commitHash;
            const result = submission.results?.[0];
            if (hash && result && !byHash.has(hash)) {
                result.submission = submission;
                submission.participation = this.participation();
                byHash.set(hash, result);
            }
        }
        for (const commit of this.commits()) {
            commit.result = commit.hash ? byHash.get(commit.hash) : undefined;
        }
    }

    /**
     * Sorts the commits by timestamp in descending order.
     * @param commitInfos the commits to sort
     * @private
     */
    private sortCommitsByTimestampDesc(commitInfos: CommitInfo[]) {
        return commitInfos.sort((a, b) => (dayjs(b.timestamp).isAfter(dayjs(a.timestamp)) ? 1 : -1));
    }
}
