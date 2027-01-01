import { Service, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { map } from 'rxjs/operators';
import { PageableResult, ParticipationSearch, toPageableResult } from 'app/foundation/pagination/pageable-table';
import { ParticipationManagementDTO, participationRowFromResponse } from 'app/exercise/participation/participation-management-dto.model';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { ProgrammingExerciseStudentParticipation } from 'app/exercise/shared/entities/participation/programming-exercise-student-participation.model';
import { Participation, ParticipationType } from 'app/exercise/shared/entities/participation/participation.model';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { convertDateFromServer } from 'app/foundation/util/date.utils';
import dayjs from 'dayjs/esm';
import { fromStudentParticipationDTO } from 'app/exercise/shared/entities/participation/student-participation.dto';
import { ParticipationRetrievalApi } from 'app/openapi/api/participation-retrieval-api';

@Service()
export class ParticipationService {
    private readonly participationRetrievalApi = inject(ParticipationRetrievalApi);

    find(participationId: number): Observable<StudentParticipation> {
        return this.participationRetrievalApi.getParticipationForCurrentUser(participationId).pipe(map(fromStudentParticipationDTO));
    }

    searchParticipations(exerciseId: number, search: ParticipationSearch, kind: 'course' | 'exam' = 'course'): Observable<PageableResult<ParticipationManagementDTO>> {
        const { page, pageSize, sortingOrder, sortedColumn, searchTerm, scoreRangeLower, scoreRangeUpper } = search;
        const filterProp = search.filterProp || undefined;
        const response =
            kind === 'exam'
                ? this.participationRetrievalApi.getExamParticipationsPage(
                      exerciseId,
                      page,
                      pageSize,
                      sortingOrder,
                      sortedColumn,
                      searchTerm,
                      filterProp,
                      scoreRangeLower,
                      scoreRangeUpper,
                  )
                : this.participationRetrievalApi.getParticipationsPage(
                      exerciseId,
                      page,
                      pageSize,
                      sortingOrder,
                      sortedColumn,
                      searchTerm,
                      filterProp,
                      scoreRangeLower,
                      scoreRangeUpper,
                  );
        return response.pipe(
            map(toPageableResult),
            map(({ content, totalElements }) => ({ content: content.map(participationRowFromResponse), totalElements })),
        );
    }

    shouldPreferPractice(exercise?: Exercise): boolean {
        return !!exercise?.dueDate && dayjs().isAfter(exercise.dueDate);
    }

    /**
     * Converts the dates that are part of the participation into a usable format.
     *
     * Does not convert dates in dependant attributes (e.g. results, submissions)!
     * @param participation for which the dates should be converted into the dayjs format.
     */
    public static convertParticipationDatesFromServer(participation?: Participation) {
        if (participation) {
            participation.initializationDate = convertDateFromServer(participation.initializationDate);
            participation.individualDueDate = convertDateFromServer(participation.individualDueDate);
            if (participation.exercise) {
                participation.exercise = ExerciseService.convertExerciseDatesFromServer(participation.exercise);
            }
        }
        return participation;
    }

    public static convertParticipationArrayDatesFromServer(participations?: StudentParticipation[]) {
        const convertedParticipations: StudentParticipation[] = [];
        if (participations?.length) {
            participations.forEach((participation: StudentParticipation) => {
                convertedParticipations.push(ParticipationService.convertParticipationDatesFromServer(participation)!);
            });
        }
        return convertedParticipations;
    }

    public mergeStudentParticipations(participations: StudentParticipation[]): StudentParticipation[] {
        const mergedParticipations: StudentParticipation[] = [];

        if (participations?.length) {
            const nonTestRunParticipations = participations.filter((participation: StudentParticipation) => !participation.testRun);
            const testRunParticipations = participations.filter((participation: StudentParticipation) => participation.testRun);

            if (participations[0].type === ParticipationType.STUDENT) {
                if (nonTestRunParticipations.length) {
                    const combinedParticipation = new StudentParticipation();
                    this.mergeResultsAndSubmissions(combinedParticipation, nonTestRunParticipations);
                    mergedParticipations.push(combinedParticipation);
                }
                if (testRunParticipations.length) {
                    const combinedParticipationTestRun = new StudentParticipation();
                    this.mergeResultsAndSubmissions(combinedParticipationTestRun, testRunParticipations);
                    mergedParticipations.push(combinedParticipationTestRun);
                }
            } else if (participations[0].type === ParticipationType.PROGRAMMING) {
                if (nonTestRunParticipations.length) {
                    const combinedParticipation = this.mergeProgrammingParticipations(nonTestRunParticipations);
                    mergedParticipations.push(combinedParticipation);
                }
                if (testRunParticipations.length) {
                    const combinedParticipationTestRun = this.mergeProgrammingParticipations(testRunParticipations);
                    mergedParticipations.push(combinedParticipationTestRun);
                }
            }
        }
        return mergedParticipations;
    }

    private mergeProgrammingParticipations(participations: ProgrammingExerciseStudentParticipation[]): ProgrammingExerciseStudentParticipation {
        const combinedParticipation = new ProgrammingExerciseStudentParticipation();
        if (participations?.length) {
            combinedParticipation.repositoryUri = participations[0].repositoryUri;
            combinedParticipation.buildPlanId = participations[0].buildPlanId;
            combinedParticipation.buildPlanUrl = participations[0].buildPlanUrl;
            this.mergeResultsAndSubmissions(combinedParticipation, participations);
        }
        return combinedParticipation;
    }

    private mergeResultsAndSubmissions(combinedParticipation: StudentParticipation, participations: StudentParticipation[]) {
        combinedParticipation.id = participations[0].id;
        combinedParticipation.initializationState = participations[0].initializationState;
        combinedParticipation.initializationDate = participations[0].initializationDate;
        combinedParticipation.individualDueDate = participations[0].individualDueDate;
        combinedParticipation.presentationScore = participations[0].presentationScore;
        combinedParticipation.exercise = participations[0].exercise;
        combinedParticipation.type = participations[0].type;
        combinedParticipation.testRun = participations[0].testRun;

        if (participations[0].student) {
            combinedParticipation.student = participations[0].student;
        }
        if (participations[0].team) {
            combinedParticipation.team = participations[0].team;
        }
        if (participations[0].participantIdentifier) {
            combinedParticipation.participantIdentifier = participations[0].participantIdentifier;
        }
        if (participations[0].participantName) {
            combinedParticipation.participantName = participations[0].participantName;
        }

        participations.forEach((participation) => {
            if (participation.submissions) {
                combinedParticipation.submissions = combinedParticipation.submissions
                    ? combinedParticipation.submissions.concat(participation.submissions)
                    : participation.submissions;
            }
        });

        // make sure that results and submissions are connected with the participation because some components need this
        if (combinedParticipation.submissions?.length) {
            combinedParticipation.submissions.forEach((submission) => {
                submission.participation = combinedParticipation;
            });
        }
    }

    public getSpecificStudentParticipation(studentParticipations: StudentParticipation[], testRun: boolean): StudentParticipation | undefined {
        return studentParticipations.filter((participation) => !!participation.testRun === testRun).first();
    }
}
