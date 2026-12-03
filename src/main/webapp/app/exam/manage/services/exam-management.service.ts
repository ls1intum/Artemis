import { ExamConductionCounts } from 'app/exam/shared/entities/exam-conduction-counts.model';
import { Service, inject } from '@angular/core';
import { ExamUserDTO } from 'app/exam/shared/entities/exam-user-dto.model';
import { ExamUserAttendanceCheckDTO } from 'app/exam/shared/entities/exam-users-attendance-check-dto.model';
import { ExamUsersNotFoundDTO } from 'app/exam/shared/entities/exam-users-not-found-dto.model';
import { filter, map, tap } from 'rxjs/operators';
import { HttpClient, HttpResponse } from '@angular/common/http';
import { Observable } from 'rxjs';
import dayjs from 'dayjs/esm';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { createRequestOption } from 'app/foundation/util/request.util';
import { StudentExam } from 'app/exam/shared/entities/student-exam.model';
import { ExerciseGroup } from 'app/exam/shared/entities/exercise-group.model';
import { ExamScoreDTO } from 'app/exam/manage/exam-scores/exam-score-dtos.model';
import { ExamInformationDTO } from 'app/exam/shared/entities/exam-information.model';
import { ExamChecklist } from 'app/exam/shared/entities/exam-checklist.model';
import { StatsForDashboard } from 'app/assessment/shared/assessment-dashboard/stats-for-dashboard.model';
import { Submission, reconnectSubmissions } from 'app/exercise/shared/entities/submission/submission.model';
import { AccountService } from 'app/core/auth/account.service';
import { convertDateFromServer } from 'app/foundation/util/date.utils';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ExamWideAnnouncementEvent } from 'app/exam/overview/services/exam-participation-live-events.service';
import { EntityTitleService, EntityType } from 'app/core/navbar/entity-title.service';
import { ExamDeletionSummaryDTO } from 'app/exam/shared/entities/exam-deletion-summary.model';
import { EntitySummaryCategory } from 'app/shared-ui/delete-dialog/delete-dialog.model';
import { buildExamDeletionSummary } from 'app/exam/manage/services/exam-deletion-summary.util';
import { ExamUpdateDTO, toExamUpdateDTO } from 'app/exam/manage/services/exam-update-dto.model';
import { ExportExamUserDTO } from 'app/exam/manage/students/export-users/students-export.model';
import { ExamExerciseStartPreparationStatus } from 'app/exam/manage/services/exam-exercise-start-preparation-status.model';
import { ExamStudentDTO } from 'app/exam/manage/students/exam-student-dto.model';
import { PageableResult, toPageableResult } from 'app/foundation/pagination/pageable-table';
import { ExamStudentSearch } from 'app/exam/manage/students/exam-student-dto.model';
import { UserForRegistration, UserSearchResult } from 'app/shared-ui/user-registration-modal/user-for-registration.model';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { ExamImportResultDTO, ExerciseGroupImportResultDTO } from 'app/exam/shared/entities/exam-import-result.model';
import { ExamImportProgress } from 'app/exam/shared/entities/exam-import-progress.model';
import { CreateTestRunDTO } from 'app/exam/manage/test-runs/create-test-run-dto.model';
import { StudentExamDTO } from 'app/exam/shared/entities/student-exam-dto.model';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { QuizQuestionWithSolution } from 'app/openapi/model/quiz-question-with-solution';
import { QuizQuestion } from 'app/quiz/shared/entities/quiz-question.model';
import { toQuizQuestion } from 'app/quiz/shared/util/generated-quiz-question.util';

type EntityResponseType = HttpResponse<Exam>;
type EntityArrayResponseType = HttpResponse<Exam[]>;

/** An exercise reference used to open a test exam solution on demand. */
export interface TestExamSolutionExercise {
    id: number;
    title?: string;
    type: ExerciseType;
}

/** The exercise variants available in a test exam solution group. */
export interface TestExamSolutionGroup {
    id: number;
    title?: string;
    exercises: TestExamSolutionExercise[];
}

@Service()
export class ExamManagementService {
    private http = inject(HttpClient);
    private accountService = inject(AccountService);
    private entityTitleService = inject(EntityTitleService);
    private websocketService = inject(WebsocketService);

    public resourceUrl = 'api/exam/courses';
    public adminResourceUrl = 'api/exam/admin/courses';

    /** Loads the exercise references for a test exam whose tutor solution sharing is enabled. */
    getTestExamSolutionGroups(courseId: number, examId: number): Observable<TestExamSolutionGroup[]> {
        return this.http.get<TestExamSolutionGroup[]>(`${this.resourceUrl}/${courseId}/exams/${examId}/solutions`);
    }

    /** Loads and hydrates the selected quiz's questions and correct answers for the solutions view. */
    getTestExamQuizSolutions(courseId: number, examId: number, exerciseId: number): Observable<QuizQuestion[]> {
        return this.http
            .get<QuizQuestionWithSolution[]>(`${this.resourceUrl}/${courseId}/exams/${examId}/solutions/quiz-exercises/${exerciseId}`)
            .pipe(map((questions) => questions.map(toQuizQuestion)));
    }

    /**
     * Create an exam on the server using a POST request.
     * @param courseId The course id.
     * @param exam The exam to create.
     */
    create(courseId: number, exam: Exam): Observable<EntityResponseType> {
        const dto = toExamUpdateDTO(exam);
        return this.http
            .post<Exam>(`${this.resourceUrl}/${courseId}/exams`, dto, { observe: 'response' })
            .pipe(map((res: EntityResponseType) => this.processExamResponseFromServer(res)));
    }

    /**
     * Update an exam on the server using a PUT request.
     * @param courseId The course id.
     * @param exam The exam to update.
     */
    update(courseId: number, exam: Exam): Observable<EntityResponseType> {
        const dto = toExamUpdateDTO(exam);
        return this.http
            .put<Exam>(`${this.resourceUrl}/${courseId}/exams`, dto, { observe: 'response' })
            .pipe(map((res: EntityResponseType) => this.processExamResponseFromServer(res)));
    }

    /**
     * Update the working time of an exam on the server using a PATCH request.
     * @param courseId The course id.
     * @param examId The exam id.
     * @param workingTimeChange The amount of time in seconds by which the working time should be increased or decreased. It can be positive or negative, but must not be 0.
     */
    updateWorkingTime(courseId: number, examId: number, workingTimeChange: number): Observable<EntityResponseType> {
        return this.http
            .patch(`${this.resourceUrl}/${courseId}/exams/${examId}/working-time`, workingTimeChange, { observe: 'response' })
            .pipe(map((res: EntityResponseType) => this.processExamResponseFromServer(res)));
    }

    getAnnouncements(courseId: number, examId: number): Observable<ExamWideAnnouncementEvent[]> {
        return this.http.get<ExamWideAnnouncementEvent[]>(`${this.resourceUrl}/${courseId}/exams/${examId}/announcements`).pipe(
            map((events) => {
                for (const event of events) {
                    event.createdDate = convertDateFromServer(event.createdDate)!;
                }
                return events;
            }),
        );
    }

    createAnnouncement(courseId: number, examId: number, content: string): Observable<ExamWideAnnouncementEvent> {
        return this.http.post<ExamWideAnnouncementEvent>(`${this.resourceUrl}/${courseId}/exams/${examId}/announcements`, content, { observe: 'response' }).pipe(
            map((res: HttpResponse<ExamWideAnnouncementEvent>) => {
                const event = res.body!;
                event.createdDate = convertDateFromServer(event.createdDate)!;
                return event;
            }),
        );
    }

    /**
     * Imports an exam together with its exercises on the server using a POST request.
     * <p>
     * The returned response carries the full {@link ExamImportResultDTO}: the created exam plus the titles of any
     * exercises that were skipped or only incompletely imported. The import progress dialog renders these (and the live
     * websocket progress for the given {@code importId}) instead of a transient toast.
     *
     * @param courseId the course id into which the exam should be imported
     * @param exam the exam with exercises to import
     * @param importId a client-generated id correlating this import with its websocket progress channel
     */
    import(courseId: number, exam: Exam, importId: string): Observable<HttpResponse<ExamImportResultDTO>> {
        const dto = ExamManagementService.convertExamToImportDTO(exam, courseId);
        return this.http.post<ExamImportResultDTO>(`${this.resourceUrl}/${courseId}/exam-import`, dto, { params: { importId }, observe: 'response' }).pipe(
            // Apply the same post-processing the (non-DTO) endpoints do for a returned exam: convert server dates, set course
            // access rights and prime the title cache for the imported exam.
            tap((res) => {
                if (res.body?.exam) {
                    this.convertExamFromServerAndSendTitles(res.body.exam);
                }
            }),
        );
    }

    /**
     * Imports exercise groups into an existing exam on the server using a POST request.
     * <p>
     * The response carries the full {@link ExerciseGroupImportResultDTO} (the exam's exercise groups plus the skipped /
     * incomplete exercise titles) so the import progress dialog can show the outcome.
     *
     * @param courseId the course id into which the exercise groups should be imported
     * @param examId the exam id to which the exercise groups should be added
     * @param exerciseGroups the exercise groups to be added to the exam
     * @param importId a client-generated id correlating this import with its websocket progress channel
     */
    importExerciseGroup(courseId: number, examId: number, exerciseGroups: ExerciseGroup[], importId: string): Observable<HttpResponse<ExerciseGroupImportResultDTO>> {
        const dtos = ExamManagementService.convertExerciseGroupsToImportDTOs(exerciseGroups);
        return this.http.post<ExerciseGroupImportResultDTO>(`${this.resourceUrl}/${courseId}/exams/${examId}/import-exercise-group`, dtos, {
            params: { importId },
            observe: 'response',
        });
    }

    /**
     * Generates a unique id for an import operation. The same id is sent to the server (so it emits progress on a matching
     * channel) and used to subscribe to that channel via {@link subscribeToImportProgress}.
     */
    generateImportId(): string {
        return `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 10)}`;
    }

    /**
     * Subscribes to the live progress of the import identified by {@code importId}. The server sends one
     * {@link ExamImportProgress} message per exercise transition and a terminal message when the import finishes.
     *
     * @param importId the id returned by {@link generateImportId} and passed to the import request
     */
    subscribeToImportProgress(importId: string): Observable<ExamImportProgress> {
        return this.websocketService.subscribe<ExamImportProgress>(`/user/topic/exam-import/${importId}`);
    }

    /**
     * Find an exam on the server using a GET request.
     * @param courseId The course id.
     * @param examId The id of the exam to get.
     * @param withExerciseGroups Boolean flag whether to fetch all exercise groups of the exam
     */
    find(courseId: number, examId: number, withExerciseGroups = false): Observable<EntityResponseType> {
        const options = createRequestOption({ withExerciseGroups });
        return this.http
            .get<Exam>(`${this.resourceUrl}/${courseId}/exams/${examId}`, { params: options, observe: 'response' })
            .pipe(map((res: EntityResponseType) => this.processExamResponseFromServer(res)));
    }

    /**
     * Find an exam on the server using a GET request with exercises for the exam import
     * @param examId The id of the exam to get.
     */
    findWithExercisesAndWithoutCourseId(examId: number): Observable<EntityResponseType> {
        return this.http.get<Exam>(`api/exam/exams/${examId}`, { observe: 'response' }).pipe(map((res: EntityResponseType) => this.processExamResponseFromServer(res)));
    }

    /**
     * Find all scores of an exam.
     * @param courseId The id of the course.
     * @param examId The id of the exam.
     */
    getExamScores(courseId: number, examId: number): Observable<HttpResponse<ExamScoreDTO>> {
        return this.http.get<ExamScoreDTO>(`${this.resourceUrl}/${courseId}/exams/${examId}/scores`, { observe: 'response' });
    }

    /**
     * Get the exam statistics used within the instructor exam checklist
     * @param courseId The id of the course.
     * @param examId The id of the exam.
     */
    getExamStatistics(courseId: number, examId: number, audience: 'tutor' | 'instructor' = 'tutor'): Observable<HttpResponse<ExamChecklist>> {
        const suffix = audience === 'instructor' ? '/for-instructor' : '';
        return this.http.get<ExamChecklist>(`${this.resourceUrl}/${courseId}/exams/${examId}/statistics${suffix}`, { observe: 'response' });
    }

    getExamConductionCounts(courseId: number, examId: number): Observable<ExamConductionCounts> {
        return this.http.get<ExamConductionCounts>(`${this.resourceUrl}/${courseId}/exams/${examId}/statistics/conduction`);
    }

    /**
     * returns the stats of the exam with the provided unique identifiers for the assessment dashboard
     * @param courseId - the id of the course
     * @param examId   - the id of the exam
     */
    getStatsForExamAssessmentDashboard(courseId: number, examId: number): Observable<HttpResponse<StatsForDashboard>> {
        return this.http.get<StatsForDashboard>(`${this.resourceUrl}/${courseId}/exams/${examId}/stats-for-exam-assessment-dashboard`, { observe: 'response' });
    }

    /**
     * Find all exams for the given course.
     * @param courseId The course id.
     */
    findAllExamsForCourse(courseId: number): Observable<EntityArrayResponseType> {
        return this.http
            .get<Exam[]>(`${this.resourceUrl}/${courseId}/exams`, { observe: 'response' })
            .pipe(map((res: EntityArrayResponseType) => this.processExamArrayResponseFromServer(res)));
    }

    /**
     * Find all exams where the in the course they are conducted the user has instructor rights
     * @param courseId The course id where the quiz should be created
     */
    findAllExamsAccessibleToUser(courseId: number): Observable<EntityArrayResponseType> {
        return this.http
            .get<Exam[]>(`${this.resourceUrl}/${courseId}/exams-for-user`, { observe: 'response' })
            .pipe(map((res: EntityArrayResponseType) => this.processExamArrayResponseFromServer(res)));
    }

    /**
     * Find all exams that are held today and in the future.
     */
    findAllCurrentAndUpcomingExams(): Observable<EntityArrayResponseType> {
        return this.http
            .get<Exam[]>(`${this.adminResourceUrl}/upcoming-exams`, { observe: 'response' })
            .pipe(map((res: EntityArrayResponseType) => this.processExamArrayResponseFromServer(res)));
    }

    /**
     * Returns the exam with the provided unique identifier for the assessment dashboard
     * @param courseId - the id of the course
     * @param examId - the id of the exam
     * @param isTestRun - boolean to determine whether it is a test run
     */
    getExamWithInterestingExercisesForAssessmentDashboard(courseId: number, examId: number, isTestRun: boolean): Observable<EntityResponseType> {
        let url: string;
        if (isTestRun) {
            url = `${this.resourceUrl}/${courseId}/exams/${examId}/exam-for-test-run-assessment-dashboard`;
        } else {
            url = `${this.resourceUrl}/${courseId}/exams/${examId}/exam-for-assessment-dashboard`;
        }
        return this.http.get<Exam>(url, { observe: 'response' }).pipe(map((res: EntityResponseType) => this.processExamResponseFromServer(res)));
    }

    getLatestIndividualEndDateOfExam(courseId: number, examId: number): Observable<HttpResponse<ExamInformationDTO>> {
        const url = `${this.resourceUrl}/${courseId}/exams/${examId}/latest-end-date`;
        return this.http.get<ExamInformationDTO>(url, { observe: 'response' }).pipe(
            map((res: HttpResponse<ExamInformationDTO>) => {
                res.body!.latestIndividualEndDate = dayjs(res.body!.latestIndividualEndDate);
                return res;
            }),
        );
    }

    /**
     * Returns what is deleted together with the exam, grouped into categories for the delete dialog.
     * @param courseId The course id.
     * @param examId The exam id.
     */
    getDeletionSummary(courseId: number, examId: number): Observable<EntitySummaryCategory[]> {
        return this.http
            .get<ExamDeletionSummaryDTO>(`${this.resourceUrl}/${courseId}/exams/${examId}/deletion-summary`, { observe: 'response' })
            .pipe(map((response) => (response.body ? buildExamDeletionSummary(response.body) : [])));
    }

    /**
     * Delete an exam on the server using a DELETE request.
     * @param courseId The course id.
     * @param examId The id of the exam to delete.
     */
    delete(courseId: number, examId: number): Observable<HttpResponse<void>> {
        return this.http.delete<void>(`${this.resourceUrl}/${courseId}/exams/${examId}`, { observe: 'response' });
    }

    /**
     * Add students to the registered users for an exam
     * @param courseId The course id.
     * @param examId The id of the exam to which to add the student
     * @param studentDtos Student DTOs of student to add to the exam
     * @return studentDtos of students that were not found in the system
     */
    addStudentsToExam(courseId: number, examId: number, studentDtos: ExamUserDTO[]): Observable<HttpResponse<ExamRegistrationResultDTO>> {
        return this.http.post<ExamRegistrationResultDTO>(`${this.resourceUrl}/${courseId}/exams/${examId}/students`, studentDtos, { observe: 'response' });
    }

    /**
     * Add all students of the course to the exam
     * @param courseId
     * @param examId
     * @return studentDtos of students that were not found in the system
     */
    addAllStudentsOfCourseToExam(courseId: number, examId: number): Observable<HttpResponse<void>> {
        return this.http.post<void>(`${this.resourceUrl}/${courseId}/exams/${examId}/register-course-students`, {}, { observe: 'response' });
    }

    /**
     * Parse pdf file with student images and save them
     * @param courseId
     * @param examId
     * @param formData
     * @return matriculation number of students that were not found in the system
     */
    saveImages(courseId: number, examId: number, formData: FormData): Observable<HttpResponse<ExamUsersNotFoundDTO>> {
        return this.http.post<ExamUsersNotFoundDTO>(`${this.resourceUrl}/${courseId}/exams/${examId}/exam-users-save-images`, formData, { observe: 'response' });
    }

    /**
     * Fetch a paginated, searchable, and sortable page of students registered for the exam.
     * @param courseId The course id.
     * @param examId The exam id.
     * @param params Page index, page size, search term, sort column, and sort direction.
     * @returns A page of {@link ExamStudentDTO} rows with date fields converted to Dayjs instances.
     */
    findExamStudentsPaged(courseId: number, examId: number, search: ExamStudentSearch): Observable<PageableResult<ExamStudentDTO>> {
        const httpParams: Record<string, string | number> = {
            page: search.page,
            pageSize: search.pageSize,
            sortingOrder: search.sortingOrder,
            sortedColumn: search.sortedColumn,
            searchTerm: search.searchTerm,
        };
        if (search.filterProp) {
            httpParams['filterProp'] = search.filterProp;
        }
        return this.http
            .get<ExamStudentDTO[]>(`${this.resourceUrl}/${courseId}/exams/${examId}/exam-students/paged`, {
                params: httpParams,
                observe: 'response',
            })
            .pipe(
                map(toPageableResult),
                tap(({ content }) =>
                    content.forEach((row) => {
                        row.startedDate = convertDateFromServer(row.startedDate);
                        row.submissionDate = convertDateFromServer(row.submissionDate);
                    }),
                ),
            );
    }

    /**
     * Search for Artemis users that can be registered for the exam.
     * Matches the search term anywhere in the login, full name, email or registration number.
     * Each result is flagged with {@code isRegistered} if already registered for the exam.
     * @param courseId The course id.
     * @param examId The exam id.
     * @param searchTerm The text entered by the instructor.
     * @param page Zero-based page index.
     * @param size Number of results per page.
     * @returns A {@link UserSearchResult} with matching users and total count.
     */
    searchUsersForExamRegistration(courseId: number, examId: number, searchTerm: string, page: number, size: number): Observable<UserSearchResult> {
        return this.http
            .get<UserForRegistration[]>(`${this.resourceUrl}/${courseId}/exams/${examId}/students/search`, {
                params: { searchTerm, page, size },
                observe: 'response',
            })
            .pipe(map(toPageableResult));
    }

    /**
     * Verify student's attendance. It will return true if student's attendance was successfully verified. False otherwise
     * @param courseId
     * @param examId
     * @return boolean indicating if the student's attendance was checked
     */
    isAttendanceChecked(courseId: number, examId: number): Observable<HttpResponse<boolean>> {
        return this.http.get<boolean>(`${this.resourceUrl}/${courseId}/exams/${examId}/attendance`, { observe: 'response' });
    }

    /**
     * Returns exam users who started the exam and whose attendance checks are incomplete.
     * @param courseId The course id.
     * @param examId The exam id.
     * @param includeAll Include all registered exam users for attendance correction.
     * @returns Exam users with incomplete attendance check data, or all registered users when requested.
     */
    verifyExamUserAttendance(courseId: number, examId: number, includeAll = false): Observable<HttpResponse<ExamUserAttendanceCheckDTO[]>> {
        return this.http.get<ExamUserAttendanceCheckDTO[]>(`${this.resourceUrl}/${courseId}/exams/${examId}/verify-exam-users`, { observe: 'response', params: { includeAll } });
    }

    updateAttendance(courseId: number, examId: number, examUserId: number, attended: boolean): Observable<void> {
        return this.http.put<void>(`${this.resourceUrl}/${courseId}/exams/${examId}/exam-users/${examUserId}/attendance`, { attended });
    }

    /**
     * Remove a student from the registered users for an exam
     * @param courseId The course id
     * @param examId The id of the exam from which to remove the student
     * @param studentLogin Login of the student
     * @param withParticipationsAndSubmission
     */
    removeStudentFromExam(courseId: number, examId: number, studentLogin: string, withParticipationsAndSubmission = false): Observable<HttpResponse<void>> {
        const options = createRequestOption({ withParticipationsAndSubmission });
        return this.http.delete<void>(`${this.resourceUrl}/${courseId}/exams/${examId}/students/${studentLogin}`, {
            params: options,
            observe: 'response',
        });
    }

    /**
     * Remove all students from an exam
     * @param courseId The course id
     * @param examId The id of the exam from which to remove the student
     * @param withParticipationsAndSubmission if participations and Submissions should also be removed
     */
    removeAllStudentsFromExam(courseId: number, examId: number, withParticipationsAndSubmission = false) {
        const options = createRequestOption({ withParticipationsAndSubmission });
        return this.http.delete<void>(`${this.resourceUrl}/${courseId}/exams/${examId}/students`, {
            params: options,
            observe: 'response',
        });
    }

    /**
     * Generate student exams for all registered students of the exam.
     * @param courseId The course id.
     * @param examId The exam id.
     * @returns The list of generated student exams.
     */
    generateStudentExams(courseId: number, examId: number): Observable<HttpResponse<StudentExam[]>> {
        return this.http.post<StudentExam[]>(`${this.resourceUrl}/${courseId}/exams/${examId}/generate-student-exams`, {}, { observe: 'response' });
    }

    /**
     * Generate a test run student exam based on the testRunConfiguration.
     * @param courseId the id of the course
     * @param examId the id of the exam
     * @param testRunConfiguration the desired exam id, exercise ids (in persistence order) and working time
     * @returns the created test run. The response body no longer includes `exercises`; it includes the nested `user`.
     */
    createTestRun(courseId: number, examId: number, testRunConfiguration: CreateTestRunDTO): Observable<HttpResponse<StudentExamDTO>> {
        return this.http.post<StudentExamDTO>(`${this.resourceUrl}/${courseId}/exams/${examId}/test-runs`, testRunConfiguration, { observe: 'response' });
    }

    /**
     * Delete a test run
     * @param courseId the id of the course
     * @param examId the id of the exam
     * @param testRunId the id of the test run
     */
    deleteTestRun(courseId: number, examId: number, testRunId: number): Observable<HttpResponse<void>> {
        return this.http.delete<void>(`${this.resourceUrl}/${courseId}/exams/${examId}/test-runs/${testRunId}`, { observe: 'response' });
    }

    /**
     * Find all the test runs for the exam
     * @param courseId the id of the course
     * @param examId the id of the exam
     * @returns the test runs, each including the nested `user` (no `exercises`, no `exam`)
     */
    findAllTestRunsForExam(courseId: number, examId: number): Observable<HttpResponse<StudentExamDTO[]>> {
        return this.http.get<StudentExamDTO[]>(`${this.resourceUrl}/${courseId}/exams/${examId}/test-runs`, { observe: 'response' });
    }

    /**
     * Generate student exams for students registered after the initial generation.
     * @param courseId The course id.
     * @param examId The exam id.
     * @returns The list of newly generated student exams.
     */
    generateMissingStudentExams(courseId: number, examId: number): Observable<HttpResponse<StudentExam[]>> {
        return this.http.post<StudentExam[]>(`${this.resourceUrl}/${courseId}/exams/${examId}/generate-missing-student-exams`, {}, { observe: 'response' });
    }

    /**
     * Start all the exercises for all the student exams belonging to the exam
     * @param courseId course to which the exam belongs
     * @param examId exam to which the student exams belong
     */
    startExercises(courseId: number, examId: number): Observable<HttpResponse<void>> {
        return this.http.post<void>(`${this.resourceUrl}/${courseId}/exams/${examId}/student-exams/start-exercises`, {}, { observe: 'response' });
    }

    /**
     * Get the current progress of starting exercises for all students
     * @param courseId course to which the exam belongs
     * @param examId exam to which the student exams belong
     * @returns an object containing the status
     */
    getExerciseStartStatus(courseId: number, examId: number): Observable<HttpResponse<ExamExerciseStartPreparationStatus>> {
        return this.http
            .get<ExamExerciseStartPreparationStatus>(`${this.resourceUrl}/${courseId}/exams/${examId}/student-exams/start-exercises/status`, { observe: 'response' })
            .pipe(
                tap((res: HttpResponse<ExamExerciseStartPreparationStatus>) => {
                    if (res.body) {
                        res.body.startedAt = convertDateFromServer(res.body.startedAt);
                    }
                }),
            );
    }

    /**
     * Evaluate all the quiz exercises belonging to the exam
     * @param courseId id of the course to which the exam belongs
     * @param examId id of the exam for which the quiz exercises should be evaluated
     * @returns number of evaluated exercises
     */
    evaluateQuizExercises(courseId: number, examId: number): Observable<HttpResponse<number>> {
        return this.http.post<number>(`${this.resourceUrl}/${courseId}/exams/${examId}/student-exams/evaluate-quiz-exercises`, {}, { observe: 'response' });
    }

    /**
     * Assess all the modeling and text participations belonging to unsubmitted student exams
     * @param courseId id of the course to which the exam belongs
     * @param examId id of the exam
     * @returns number of evaluated participations
     */
    assessUnsubmittedExamModelingAndTextParticipations(courseId: number, examId: number): Observable<HttpResponse<number>> {
        return this.http.post<number>(`${this.resourceUrl}/${courseId}/exams/${examId}/student-exams/assess-unsubmitted-and-empty-student-exams`, {}, { observe: 'response' });
    }

    /**
     * Save the exercise groups of an exam in the given order.
     * @param courseId The course id.
     * @param examId The exam id.
     * @param exerciseGroups List of exercise groups.
     */
    updateOrder(courseId: number, examId: number, exerciseGroups: ExerciseGroup[]): Observable<HttpResponse<void>> {
        // Only the group ids in the desired order are sent. The server persists the order and returns no body — the
        // caller already holds the fully-detailed groups in exactly this order.
        const orderedGroupIds = exerciseGroups.map((group) => group.id!);
        return this.http.put<void>(`${this.resourceUrl}/${courseId}/exams/${examId}/exercise-groups-order`, orderedGroupIds, { observe: 'response' });
    }

    /**
     * Resets an Exam with examId by deleting all its studentExams and participations and unregistering all its students.
     * @param courseId The course id.
     * @param examId The exam id.
     */
    reset(courseId: number, examId: number): Observable<EntityResponseType> {
        return this.http
            .delete<Exam>(`${this.resourceUrl}/${courseId}/exams/${examId}/reset`, { observe: 'response' })
            .pipe(map((res: EntityResponseType) => this.processExamResponseFromServer(res)));
    }

    /**
     * Converts an Exam to an ExamImportDTO for the server.
     * @param exam The exam to convert
     * @param courseId The target course id
     */
    public static convertExamToImportDTO(exam: Exam, courseId: number): ExamImportDTO {
        const { id, ...editableFields } = toExamUpdateDTO(exam);
        return cloneWith(editableFields, {
            courseId,
            exerciseGroups: exam.exerciseGroups && ExamManagementService.convertExerciseGroupsToImportDTOs(exam.exerciseGroups),
        });
    }

    /**
     * Converts exercise groups (as loaded for the import dialogs) to the import DTO shape the server expects: the group
     * title and mandatory flag plus, per exercise, the source exercise id, type and the overrides the dialog can edit.
     * @param exerciseGroups The exercise groups to convert
     */
    public static convertExerciseGroupsToImportDTOs(exerciseGroups: ExerciseGroup[]): ExerciseGroupImportDTO[] {
        return exerciseGroups.map((group) => ({
            title: group.title,
            isMandatory: group.isMandatory ?? true,
            exercises: group.exercises?.map((exercise) => ({
                id: exercise.id,
                exerciseType: exercise.type,
                title: exercise.title,
                shortName: exercise.shortName,
                maxPoints: exercise.maxPoints,
                bonusPoints: exercise.bonusPoints,
            })),
        }));
    }

    private processExamResponseFromServer(res: EntityResponseType): EntityResponseType {
        if (res.body) {
            this.convertExamFromServerAndSendTitles(res.body);
        }
        return res;
    }

    private processExamArrayResponseFromServer(res: EntityArrayResponseType): EntityArrayResponseType {
        if (res.body) {
            res.body.forEach(this.convertExamFromServerAndSendTitles.bind(this));
        }
        return res;
    }

    private convertExamFromServerAndSendTitles(exam: Exam) {
        exam.startDate = convertDateFromServer(exam.startDate);
        exam.endDate = convertDateFromServer(exam.endDate);
        exam.visibleDate = convertDateFromServer(exam.visibleDate);
        exam.publishResultsDate = convertDateFromServer(exam.publishResultsDate);
        exam.examStudentReviewStart = convertDateFromServer(exam.examStudentReviewStart);
        exam.examStudentReviewEnd = convertDateFromServer(exam.examStudentReviewEnd);
        exam.exampleSolutionPublicationDate = convertDateFromServer(exam.exampleSolutionPublicationDate);
        exam.examSummaryPublicationDate = convertDateFromServer(exam.examSummaryPublicationDate);

        if (exam.course) {
            this.accountService.setAccessRightsForCourse(exam.course);
        }

        this.sendTitlesToEntityTitleService(exam);
    }

    /**
     * Returns all submissions for the exam that are currently locked by a tutor for assessment.
     * @param courseId The course id.
     * @param examId The exam id.
     */
    findAllLockedSubmissionsOfExam(courseId: number, examId: number) {
        return this.http.get<Submission[]>(`${this.resourceUrl}/${courseId}/exams/${examId}/locked-submissions`, { observe: 'response' }).pipe(
            filter((res) => !!res.body),
            tap((res) => reconnectSubmissions(res.body!)),
        );
    }

    /**
     * Downloads the exam archive of the specified examId. Returns an error
     * if the archive does not exist.
     * @param courseId
     * @param examId The id of the exam
     */
    downloadExamArchive(courseId: number, examId: number): void {
        const url = `${this.resourceUrl}/${courseId}/exams/${examId}/download-archive`;
        window.open(url, '_blank');
    }

    /**
     * Archives the exam of the specified examId.
     * @param courseId the id of the course of the exam
     * @param examId The id of the exam to archive
     */
    archiveExam(courseId: number, examId: number): Observable<HttpResponse<void>> {
        return this.http.put<void>(`${this.resourceUrl}/${courseId}/exams/${examId}/archive`, {}, { observe: 'response' });
    }

    /**
     * Delete all student submissions and participations for the exam to free up storage.
     * @param courseId The course id.
     * @param examId The exam id.
     */
    cleanupExam(courseId: number, examId: number): Observable<HttpResponse<void>> {
        return this.http.delete<void>(`${this.resourceUrl}/${courseId}/exams/${examId}/cleanup`, { observe: 'response' });
    }

    private sendTitlesToEntityTitleService(exam: Exam | undefined | null) {
        this.entityTitleService.setTitle(EntityType.EXAM, [exam?.id], exam?.title);
    }

    /**
     * Returns exercises in the exam that have submissions eligible for plagiarism detection.
     * @param courseId The course id.
     * @param examId The exam id.
     */
    getExercisesWithPotentialPlagiarismForExam(courseId: number, examId: number): Observable<Exercise[]> {
        return this.http.get<Exercise[]>(`${this.resourceUrl}/${courseId}/exams/${examId}/exercises-with-potential-plagiarism`);
    }

    /**
     * Export the list of registered exam users with their seat and room assignments.
     * @param courseId The course id.
     * @param examId The exam id.
     */
    exportExamUsers(courseId: number, examId: number): Observable<ExportExamUserDTO[]> {
        return this.http.get<ExportExamUserDTO[]>(`${this.resourceUrl}/${courseId}/exams/${examId}/export-students`);
    }
}

interface ExerciseImportDTO {
    id?: number;
    exerciseType?: string;
    title?: string;
    shortName?: string;
    maxPoints?: number;
    bonusPoints?: number;
}

interface ExerciseGroupImportDTO {
    title?: string;
    isMandatory: boolean;
    exercises?: ExerciseImportDTO[];
}

interface ExamImportDTO extends Omit<ExamUpdateDTO, 'id' | 'title'> {
    title?: string;
    courseId: number;
    exerciseGroups?: ExerciseGroupImportDTO[];
}

export interface ExamRegistrationResultDTO {
    notFoundStudents?: ExamUserDTO[];
    rejectedStaffUsers?: ExamUserDTO[];
}
