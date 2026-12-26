/**
 * Vitest tests for FileUploadSubmissionComponent.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, Params, provideRouter } from '@angular/router';
import { BehaviorSubject, Subject, of, throwError } from 'rxjs';
import { HttpErrorResponse } from '@angular/common/http';
import { provideTranslateService } from '@ngx-translate/core';
import { MockComponent, MockDirective, MockPipe } from 'ng-mocks';
import dayjs from 'dayjs/esm';

import 'app/foundation/util/array.extension';

import { FileUploadSubmissionComponent } from './file-upload-submission.component';
import { FileUploadSubmissionService } from '../file-upload-submission.service';
import { FileUploadExercise } from 'app/fileupload/shared/entities/file-upload-exercise.model';
import { FileUploadParticipation, FileUploadSubmission } from 'app/fileupload/shared/entities/file-upload-submission.model';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { ParticipationType } from 'app/exercise/shared/entities/participation/participation.model';
import { ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { Feedback, FeedbackType } from 'app/assessment/shared/entities/feedback.model';
import { GradingInstruction } from 'app/exercise/structured-grading-criterion/grading-instruction.model';
import { Course } from 'app/course/shared/entities/course.model';
import { ExerciseGroup } from 'app/exam/shared/entities/exercise-group.model';
import { User } from 'app/account/user/user.model';

import { AccountService } from 'app/core/auth/account.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { ParticipationWebsocketService } from 'app/course/shared/services/participation-websocket.service';
import { FileService } from 'app/foundation/service/file.service';
import { MAX_SUBMISSION_FILE_SIZE } from 'app/foundation/constants/input.constants';

import { ResizeableContainerComponent } from 'app/shared-ui/resizeable-container/resizeable-container.component';
import { UnifiedFeedbackComponent } from 'app/shared/components/unified-feedback/unified-feedback.component';
import { RatingComponent } from 'app/exercise/rating/rating.component';
import { ButtonComponent } from 'app/shared-ui/components/buttons/button/button.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ArtemisTimeAgoPipe } from 'app/foundation/pipes/artemis-time-ago.pipe';

describe('FileUploadSubmissionComponent', () => {
    let component: FileUploadSubmissionComponent;
    let fixture: ComponentFixture<FileUploadSubmissionComponent>;
    let fileUploadSubmissionService: FileUploadSubmissionService;
    let alertService: AlertService;
    let participationWebsocketService: ParticipationWebsocketService;
    let fileService: FileService;
    let accountService: AccountService;

    let routeParams$: BehaviorSubject<Params>;
    let latestResult$: BehaviorSubject<Result | undefined>;

    const createCourse = (id = 123): Course => {
        const course = new Course();
        course.id = id;
        return course;
    };

    const createExercise = (overrides?: Partial<FileUploadExercise>): FileUploadExercise => {
        const exercise = new FileUploadExercise(createCourse(), undefined);
        exercise.id = 456;
        exercise.title = 'Test Exercise';
        exercise.filePattern = 'pdf,png';
        if (overrides) {
            Object.assign(exercise, overrides);
        }
        return exercise;
    };

    const createParticipation = (exercise?: FileUploadExercise): StudentParticipation => {
        const participation = new StudentParticipation();
        participation.id = 111;
        participation.exercise = exercise ?? createExercise();
        participation.initializationDate = dayjs().subtract(1, 'hour');
        return participation;
    };

    const createSubmission = (exercise?: FileUploadExercise): FileUploadSubmission => {
        const submission = new FileUploadSubmission();
        submission.id = 789;
        submission.submitted = false;
        submission.filePath = undefined;
        submission.participation = createParticipation(exercise);
        return submission;
    };

    const createSubmittedSubmission = (exercise?: FileUploadExercise): FileUploadSubmission => {
        const submission = createSubmission(exercise);
        submission.submitted = true;
        submission.filePath = '/api/files/submissions/test.pdf';
        return submission;
    };

    /**
     * Helper to get the StudentParticipation from a test submission.
     * In tests, we always create submissions with StudentParticipation via createParticipation.
     */
    const getParticipation = (submission: FileUploadSubmission): StudentParticipation => {
        return submission.participation as StudentParticipation;
    };

    const createResult = (submission?: FileUploadSubmission): Result => {
        const result = new Result();
        result.id = 999;
        result.completionDate = dayjs();
        result.score = 80;
        result.feedbacks = [];
        return result;
    };

    const createFile = (name: string, type: string, size = 1000): File => {
        const file = new File(['test content'], name, { type });
        Object.defineProperty(file, 'size', { value: size, writable: false });
        return file;
    };

    beforeEach(async () => {
        routeParams$ = new BehaviorSubject<Params>({ participationId: 111 });
        latestResult$ = new BehaviorSubject<Result | undefined>(undefined);

        await TestBed.configureTestingModule({
            imports: [FileUploadSubmissionComponent],
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                provideRouter([]),
                {
                    provide: ActivatedRoute,
                    useValue: {
                        params: routeParams$.asObservable(),
                    },
                },
                {
                    provide: AccountService,
                    useValue: {
                        isOwnerOfParticipation: vi.fn().mockReturnValue(true),
                        setAccessRightsForExerciseAndReferencedCourse: vi.fn(),
                    },
                },
                {
                    provide: ParticipationWebsocketService,
                    useValue: {
                        addParticipation: vi.fn(),
                        subscribeForLatestResultOfParticipation: vi.fn(() => latestResult$),
                    },
                },
                {
                    provide: FileService,
                    useValue: {
                        downloadFile: vi.fn(),
                    },
                },
                provideTranslateService(),
            ],
        })
            .overrideComponent(FileUploadSubmissionComponent, {
                remove: {
                    imports: [
                        ResizeableContainerComponent,
                        UnifiedFeedbackComponent,
                        RatingComponent,
                        ButtonComponent,
                        ArtemisTranslatePipe,
                        ArtemisTimeAgoPipe,
                        MarkdownDirective,
                    ],
                },
                add: {
                    imports: [
                        MockComponent(ResizeableContainerComponent),
                        MockComponent(UnifiedFeedbackComponent),
                        MockComponent(RatingComponent),
                        MockComponent(ButtonComponent),
                        MockPipe(ArtemisTranslatePipe),
                        MockPipe(ArtemisTimeAgoPipe),
                        MockDirective(MarkdownDirective),
                    ],
                },
            })
            .compileComponents();

        fixture = TestBed.createComponent(FileUploadSubmissionComponent);
        component = fixture.componentInstance;

        fileUploadSubmissionService = TestBed.inject(FileUploadSubmissionService);
        alertService = TestBed.inject(AlertService);
        participationWebsocketService = TestBed.inject(ParticipationWebsocketService);
        fileService = TestBed.inject(FileService);
        accountService = TestBed.inject(AccountService);
    });

    afterEach(() => {
        vi.clearAllMocks();
        if (fixture) {
            fixture.destroy();
        }
    });

    describe('initialization with route params', () => {
        it('should load submission from participation ID in route', async () => {
            const exercise = createExercise();
            const submission = createSubmission(exercise);
            vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(submission));

            fixture.detectChanges();
            await fixture.whenStable();

            expect(fileUploadSubmissionService.getDataForFileUploadEditor).toHaveBeenCalledWith(111, 'owner');
            expect(component.submission()).toEqual(submission);
        });

        it('should set exercise from loaded submission', async () => {
            const exercise = createExercise();
            const submission = createSubmission(exercise);
            vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(submission));

            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.fileUploadExercise()).toEqual(exercise);
        });

        it('should set participation from loaded submission', async () => {
            const exercise = createExercise();
            const submission = createSubmission(exercise);
            vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(submission));

            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.participation()).toEqual(submission.participation);
        });

        it.each([
            [true, true],
            [false, false],
        ])('should use explicit DTO ownership %s', async (isOwner, expected) => {
            const exercise = createExercise();
            const submission = createSubmission(exercise);
            submission.participation = Object.assign(new FileUploadParticipation(), submission.participation, { isOwner });
            vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(submission));

            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.isOwnerOfParticipation()).toBe(expected);
            expect(accountService.isOwnerOfParticipation).not.toHaveBeenCalled();
        });

        it('should fall back to legacy participation ownership', async () => {
            const exercise = createExercise();
            const submission = createSubmission(exercise);
            const participation = getParticipation(submission);
            participation.student = { login: 'student3' } as User;
            vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(submission));

            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.isOwnerOfParticipation()).toBe(true);
            expect(accountService.isOwnerOfParticipation).toHaveBeenCalledWith(participation);
        });

        it('should default to non-owner without explicit or legacy ownership data', async () => {
            const exercise = createExercise();
            const submission = createSubmission(exercise);
            submission.participation = Object.assign(new FileUploadParticipation(), submission.participation);
            vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(submission));

            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.isOwnerOfParticipation()).toBe(false);
            expect(accountService.isOwnerOfParticipation).not.toHaveBeenCalled();
        });

        it('should use the completed assessment result supplied by the selected editor DTO', async () => {
            const exercise = createExercise();
            const submission = createSubmittedSubmission(exercise);
            const initialResult = createResult(submission);
            submission.results = [initialResult];
            submission.participation = Object.assign(new FileUploadParticipation(), submission.participation, { isOwner: true });
            vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(submission));

            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.result()).toBe(initialResult);
            expect(component.submissionFile()).toBeUndefined();
        });

        it('should frame a submission assessed without any feedback as assessed', async () => {
            const exercise = createExercise();
            const submission = createSubmittedSubmission(exercise);
            const result = createResult(submission);
            result.score = 0;
            submission.results = [result];
            vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(submission));

            fixture.detectChanges();
            await fixture.whenStable();
            fixture.detectChanges();

            expect(component.showsAssessedSubmission()).toBe(true);
            expect(fixture.nativeElement.querySelector('[data-testid="file-upload-assessed-submission"]')).not.toBeNull();
        });

        it('should ignore a submission without participation', async () => {
            const submission = createSubmission();
            submission.participation = undefined;
            vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(submission));

            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.submission()).toBeUndefined();
            expect(component.participation()).toBeUndefined();
        });

        it('should ignore a non-student participation', async () => {
            const submission = createSubmission();
            getParticipation(submission).type = ParticipationType.PROGRAMMING;
            vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(submission));

            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.submission()).toBeUndefined();
            expect(component.participation()).toBeUndefined();
        });

        it('should ignore a participation without an exercise', async () => {
            const submission = createSubmission();
            getParticipation(submission).exercise = undefined;
            vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(submission));

            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.submission()).toBeUndefined();
            expect(component.fileUploadExercise()).toBeUndefined();
        });

        it('should ignore a participation with a non-file-upload exercise', async () => {
            const exercise = createExercise();
            exercise.type = ExerciseType.TEXT;
            const submission = createSubmission(exercise);
            vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(submission));

            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.submission()).toBeUndefined();
            expect(component.fileUploadExercise()).toBeUndefined();
        });

        it('should handle error when loading submission fails', async () => {
            vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 404 })));
            const alertSpy = vi.spyOn(alertService, 'error');

            fixture.detectChanges();
            await fixture.whenStable();

            expect(alertSpy).toHaveBeenCalled();
        });
    });

    describe('results arriving while the page is open', () => {
        const createAssessedSubmission = (title: string, credits: number): FileUploadSubmission => {
            const submission = createSubmittedSubmission();
            const result = createResult(submission);
            result.feedbacks = [{ id: 1, type: FeedbackType.MANUAL_UNREFERENCED, text: title, detailText: 'Details', credits } as Feedback];
            submission.results = [result];
            return submission;
        };

        const shownFeedback = () => component.unreferencedFeedback()?.map((feedback) => [feedback.text, feedback.credits]);

        it('should show the feedback of a newly published and of an overridden assessment', async () => {
            const load = vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(createSubmittedSubmission()));
            fixture.detectChanges();
            await fixture.whenStable();
            expect(participationWebsocketService.subscribeForLatestResultOfParticipation).toHaveBeenCalledWith(111, true);
            expect(load).toHaveBeenCalledOnce();
            expect(component.showsAssessedSubmission()).toBe(false);

            load.mockReturnValue(of(createAssessedSubmission('Missing axis labels', -5)));
            latestResult$.next({ id: 999 } as Result);
            expect(component.showsAssessedSubmission()).toBe(true);
            expect(shownFeedback()).toEqual([['Missing axis labels', -5]]);

            // An override keeps the id of the result
            load.mockReturnValue(of(createAssessedSubmission('Missing axis units', -3)));
            latestResult$.next({ id: 999 } as Result);
            expect(shownFeedback()).toEqual([['Missing axis units', -3]]);
            expect(load).toHaveBeenCalledTimes(3);
        });

        it('should load once when a result is already known', async () => {
            latestResult$.next({ id: 999 } as Result);
            const load = vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(createSubmittedSubmission()));

            fixture.detectChanges();
            await fixture.whenStable();

            expect(load).toHaveBeenCalledOnce();
        });

        it('should keep the shown feedback when a reload fails and follow the next result', async () => {
            vi.spyOn(alertService, 'error');
            const load = vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(createAssessedSubmission('First', -5)));
            fixture.detectChanges();
            await fixture.whenStable();

            load.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
            latestResult$.next({ id: 999 } as Result);
            expect(shownFeedback()).toEqual([['First', -5]]);
            // The exercise details offer the rating for the assessment still on screen, not for the one that arrived
            expect(component.displayedResult()?.feedbacks?.[0].text).toBe('First');

            load.mockReturnValue(of(createAssessedSubmission('Second', -3)));
            latestResult$.next({ id: 999 } as Result);
            expect(shownFeedback()).toEqual([['Second', -3]]);
        });

        let uploadResponse: Subject<FileUploadSubmission>;

        /** Answers the first request after the effect that sent it, as the server does: an immediate answer would make the effect depend on the loaded data. */
        const openPageWithUpload = async () => {
            const firstResponse = new Subject<FileUploadSubmission>();
            const load = vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(firstResponse);
            uploadResponse = new Subject<FileUploadSubmission>();
            vi.spyOn(fileUploadSubmissionService, 'update').mockReturnValue(uploadResponse);
            fixture.detectChanges();
            await fixture.whenStable();
            firstResponse.next(createSubmittedSubmission());
            firstResponse.complete();
            return load;
        };

        it.each(['before', 'during'])('should keep a replacement uploaded while a result that arrived %s the upload is loaded', async (arrival) => {
            const load = await openPageWithUpload();

            const staleResponse = new Subject<FileUploadSubmission>();
            load.mockReturnValue(staleResponse);
            if (arrival === 'before') {
                latestResult$.next({ id: 999 } as Result);
                expect(load).toHaveBeenCalledTimes(2);
            }
            component.submissionFile.set(createFile('replacement.pdf', 'application/pdf'));
            // No change detection from here on: the old response may arrive before the next one
            const upload = component.submitExercise();
            expect(component.isSaving()).toBe(true);
            if (arrival === 'during') {
                latestResult$.next({ id: 999 } as Result);
                expect(load).toHaveBeenCalledOnce();
            }

            const replacement = createSubmittedSubmission();
            replacement.filePath = '/api/files/submissions/replacement.pdf';
            const assessedReplacement = createAssessedSubmission('New file', -3);
            assessedReplacement.filePath = replacement.filePath;
            const repeatedResponse = new Subject<FileUploadSubmission>();
            load.mockReturnValue(repeatedResponse);
            uploadResponse.next(replacement);
            uploadResponse.complete();
            await upload;
            staleResponse.next(createAssessedSubmission('Old file', -5));
            expect(component.submittedFileName()).toBe('replacement.pdf');

            repeatedResponse.next(assessedReplacement);
            expect(component.submittedFileName()).toBe('replacement.pdf');
            expect(shownFeedback()).toEqual([['New file', -3]]);
        });

        it('should not load again after an upload without a new result', async () => {
            const load = await openPageWithUpload();

            component.submissionFile.set(createFile('replacement.pdf', 'application/pdf'));
            const upload = component.submitExercise();
            fixture.detectChanges();
            uploadResponse.next(createSubmittedSubmission());
            uploadResponse.complete();
            await upload;
            fixture.detectChanges();
            await fixture.whenStable();

            expect(load).toHaveBeenCalledOnce();
        });

        it('should not follow the results of a submission viewed by staff', async () => {
            const load = vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(createSubmittedSubmission()));
            fixture.componentRef.setInput('viewingPurpose', 'staff-preview');
            fixture.detectChanges();
            await fixture.whenStable();

            expect(load).toHaveBeenCalledOnce();
            expect(participationWebsocketService.subscribeForLatestResultOfParticipation).not.toHaveBeenCalled();
        });

        it('should stop following results once destroyed', async () => {
            vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(createSubmittedSubmission()));
            fixture.detectChanges();
            await fixture.whenStable();
            expect(latestResult$.observed).toBe(true);

            fixture.destroy();
            expect(latestResult$.observed).toBe(false);
        });
    });

    describe('initialization with input values', () => {
        it('should use input values instead of loading from server', async () => {
            const exercise = createExercise();
            const submission = createSubmission(exercise);
            const participation = getParticipation(submission);
            const getSpy = vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor');

            fixture.componentRef.setInput('inputExercise', exercise);
            fixture.componentRef.setInput('inputSubmission', submission);
            fixture.componentRef.setInput('inputParticipation', participation);
            fixture.detectChanges();
            await fixture.whenStable();

            expect(getSpy).not.toHaveBeenCalled();
            expect(component.fileUploadExercise()).toEqual(exercise);
            expect(component.submission()).toEqual(submission);
            expect(component.participation()).toEqual(participation);
        });

        it('should render the rating of an exam summary without an alert box', async () => {
            const exercise = createExercise();
            const submission = createSubmission(exercise);
            fixture.componentRef.setInput('inputExercise', exercise);
            fixture.componentRef.setInput('inputSubmission', submission);
            fixture.componentRef.setInput('inputParticipation', getParticipation(submission));
            fixture.componentRef.setInput('displayedInExamSummary', true);
            fixture.detectChanges();
            await fixture.whenStable();

            component.result.set({ id: 1, feedbacks: [{ id: 1, text: 'Good' }] });
            component.isOwnerOfParticipation.set(true);
            fixture.detectChanges();

            const rating: HTMLElement = fixture.nativeElement.querySelector('jhi-rating');
            expect(rating).toBeTruthy();
            expect(rating.classList).not.toContain('alert');
            expect(rating.classList).not.toContain('alert-info');
        });

        it('should set up component with submitted file when submission is submitted', async () => {
            const exercise = createExercise();
            const submission = createSubmittedSubmission(exercise);

            fixture.componentRef.setInput('inputExercise', exercise);
            fixture.componentRef.setInput('inputSubmission', submission);
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.submittedFileName()).toBe('test.pdf');
        });
    });

    describe('computed signals', () => {
        beforeEach(async () => {
            const exercise = createExercise();
            const submission = createSubmission(exercise);
            vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(submission));
            fixture.detectChanges();
            await fixture.whenStable();
        });

        it('should compute course from exercise', () => {
            expect(component.course()).toBeDefined();
            expect(component.course()?.id).toBe(123);
        });

        it('should compute examMode as false for course exercise', () => {
            expect(component.examMode()).toBe(false);
        });

        it('should compute accepted file extensions from pattern', () => {
            expect(component.acceptedFileExtensions()).toContain('.pdf');
            expect(component.acceptedFileExtensions()).toContain('.png');
        });

        it('should compute isLate when initialization is after due date', async () => {
            const exercise = createExercise({ dueDate: dayjs().subtract(2, 'days') });
            const submission = createSubmission(exercise);
            getParticipation(submission).initializationDate = dayjs().subtract(1, 'day');
            vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(submission));

            fixture = TestBed.createComponent(FileUploadSubmissionComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.isLate()).toBe(true);
        });
    });

    describe('file selection', () => {
        beforeEach(async () => {
            const exercise = createExercise({ filePattern: 'pdf,png' });
            const submission = createSubmission(exercise);
            vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(submission));
            fixture.detectChanges();
            await fixture.whenStable();
        });

        it('should accept valid file type', () => {
            const file = createFile('document.pdf', 'application/pdf');
            const event = { target: { files: [file] } } as unknown as Event;

            component.setFileSubmissionForExercise(event);

            expect(component.submissionFile()).toBe(file);
        });

        it('should reject invalid file type', () => {
            const file = createFile('document.docx', 'application/vnd.openxmlformats-officedocument.wordprocessingml.document');
            const event = { target: { files: [file] } } as unknown as Event;
            const alertSpy = vi.spyOn(alertService, 'error');

            component.setFileSubmissionForExercise(event);

            expect(alertSpy).toHaveBeenCalledWith('artemisApp.fileUploadSubmission.fileExtensionError');
            expect(component.submissionFile()).toBeUndefined();
        });

        it('should reject file too large', () => {
            const file = createFile('document.pdf', 'application/pdf', MAX_SUBMISSION_FILE_SIZE + 1);
            const event = { target: { files: [file] } } as unknown as Event;
            const alertSpy = vi.spyOn(alertService, 'error');

            component.setFileSubmissionForExercise(event);

            expect(alertSpy).toHaveBeenCalledWith('artemisApp.fileUploadSubmission.fileTooBigError', { fileName: 'document.pdf' });
            expect(component.submissionFile()).toBeUndefined();
        });

        it('should handle empty file list', () => {
            const event = { target: { files: [] } } as unknown as Event;

            component.setFileSubmissionForExercise(event);

            expect(component.submissionFile()).toBeUndefined();
        });
    });

    describe('submitExercise', () => {
        beforeEach(async () => {
            const exercise = createExercise({ dueDate: dayjs().add(1, 'day') });
            const submission = createSubmission(exercise);
            vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(submission));
            fixture.detectChanges();
            await fixture.whenStable();
        });

        it('should submit file when valid', async () => {
            const file = createFile('document.pdf', 'application/pdf');
            component.submissionFile.set(file);
            const newSubmission = createSubmittedSubmission();
            newSubmission.participation = component.participation();
            vi.spyOn(fileUploadSubmissionService, 'update').mockReturnValue(of(newSubmission));
            const alertSpy = vi.spyOn(alertService, 'success');

            await component.submitExercise();

            expect(fileUploadSubmissionService.update).toHaveBeenCalled();
            expect(alertSpy).toHaveBeenCalledWith('artemisApp.fileUploadExercise.submitSuccessful');
        });

        it('should show warning when submitting after due date', async () => {
            const exercise = createExercise({ dueDate: dayjs().subtract(1, 'day') });
            exercise.studentParticipations = [];
            const submission = createSubmission(exercise);
            getParticipation(submission).initializationDate = dayjs().subtract(2, 'days');
            vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(submission));

            fixture = TestBed.createComponent(FileUploadSubmissionComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            const file = createFile('document.pdf', 'application/pdf');
            component.submissionFile.set(file);
            const newSubmission = createSubmittedSubmission();
            newSubmission.participation = component.participation();
            vi.spyOn(fileUploadSubmissionService, 'update').mockReturnValue(of(newSubmission));
            const alertSpy = vi.spyOn(alertService, 'warning');

            await component.submitExercise();

            expect(alertSpy).toHaveBeenCalledWith('artemisApp.fileUploadExercise.submitDueDateMissed');
        });

        it('should not submit if no file selected', async () => {
            const updateSpy = vi.spyOn(fileUploadSubmissionService, 'update');

            await component.submitExercise();

            expect(updateSpy).not.toHaveBeenCalled();
        });

        it('should not submit if already saving', async () => {
            component.isSaving.set(true);
            component.submissionFile.set(createFile('test.pdf', 'application/pdf'));
            const updateSpy = vi.spyOn(fileUploadSubmissionService, 'update');

            await component.submitExercise();

            expect(updateSpy).not.toHaveBeenCalled();
        });

        it('should handle submission error', async () => {
            const file = createFile('document.pdf', 'application/pdf');
            component.submissionFile.set(file);
            vi.spyOn(fileUploadSubmissionService, 'update').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
            const alertSpy = vi.spyOn(alertService, 'error');

            await component.submitExercise();

            expect(alertSpy).toHaveBeenCalledWith('artemisApp.fileUploadSubmission.fileUploadError', { fileName: file.name });
            expect(component.isSaving()).toBe(false);
        });

        it('should add participation to websocket service after successful submit', async () => {
            const file = createFile('document.pdf', 'application/pdf');
            component.submissionFile.set(file);
            const newSubmission = createSubmittedSubmission();
            newSubmission.participation = component.participation();
            vi.spyOn(fileUploadSubmissionService, 'update').mockReturnValue(of(newSubmission));

            await component.submitExercise();

            expect(participationWebsocketService.addParticipation).toHaveBeenCalled();
        });
    });

    describe('canDeactivate', () => {
        beforeEach(async () => {
            const submission = createSubmission();
            vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(submission));
            fixture.detectChanges();
            await fixture.whenStable();
        });

        it('should return true when no file selected', () => {
            expect(component.canDeactivate()).toBe(true);
        });

        it('should return true when submission is already submitted', () => {
            component.submission()!.submitted = true;
            component.submissionFile.set(createFile('test.pdf', 'application/pdf'));

            expect(component.canDeactivate()).toBe(true);
        });

        it('should return false when file selected but not submitted', () => {
            component.submissionFile.set(createFile('test.pdf', 'application/pdf'));

            expect(component.canDeactivate()).toBe(false);
        });
    });

    describe('downloadFile', () => {
        beforeEach(async () => {
            const submission = createSubmission();
            vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(submission));
            fixture.detectChanges();
            await fixture.whenStable();
        });

        it('should call file service to download', () => {
            component.downloadFile('/path/to/file.pdf');

            expect(fileService.downloadFile).toHaveBeenCalledWith('/path/to/file.pdf');
        });
    });

    describe('unreferencedFeedback', () => {
        it('should compute unreferenced feedback from result', async () => {
            const exercise = createExercise();
            const submission = createSubmittedSubmission(exercise);
            const result = createResult(submission);
            const feedback1: Feedback = {
                id: 1,
                credits: 5,
                detailText: 'Feedback 1',
                type: FeedbackType.MANUAL_UNREFERENCED,
            };
            const feedback2: Feedback = {
                id: 2,
                credits: 3,
                detailText: 'Feedback 2',
                type: FeedbackType.MANUAL_UNREFERENCED,
            };
            result.feedbacks = [feedback1, feedback2];

            vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(submission));

            fixture.componentRef.setInput('inputExercise', exercise);
            fixture.componentRef.setInput('inputSubmission', submission);
            fixture.detectChanges();
            await fixture.whenStable();

            component.result.set(result);
            fixture.detectChanges();

            expect(component.unreferencedFeedback()).toHaveLength(2);
        });

        it('should mark subsequent feedback when using same grading instruction', async () => {
            const exercise = createExercise();
            const submission = createSubmittedSubmission(exercise);
            const result = createResult(submission);
            const gradingInstruction: GradingInstruction = {
                id: 1,
                credits: 5,
                gradingScale: 'scale',
                instructionDescription: 'desc',
                feedback: 'feedback',
                usageCount: 1,
            };
            const feedback1: Feedback = {
                id: 1,
                credits: 5,
                detailText: 'Feedback 1',
                type: FeedbackType.MANUAL_UNREFERENCED,
                gradingInstruction,
            };
            const feedback2: Feedback = {
                id: 2,
                credits: 5,
                detailText: 'Feedback 2',
                type: FeedbackType.MANUAL_UNREFERENCED,
                gradingInstruction,
            };
            result.feedbacks = [feedback1, feedback2];

            fixture.componentRef.setInput('inputExercise', exercise);
            fixture.componentRef.setInput('inputSubmission', submission);
            vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(submission));
            fixture.detectChanges();
            await fixture.whenStable();

            component.result.set(result);
            fixture.detectChanges();

            const feedback = component.unreferencedFeedback();
            expect(feedback).toBeDefined();
        });
    });

    describe('submittedFileName and extension', () => {
        it('should extract file name from path', async () => {
            const submission = createSubmittedSubmission();
            submission.filePath = '/api/files/submissions/document.pdf';

            fixture.componentRef.setInput('inputSubmission', submission);
            fixture.componentRef.setInput('inputExercise', createExercise());
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.submittedFileName()).toBe('document.pdf');
        });

        it('should extract file extension from name', async () => {
            const submission = createSubmittedSubmission();
            submission.filePath = '/api/files/submissions/document.pdf';

            fixture.componentRef.setInput('inputSubmission', submission);
            fixture.componentRef.setInput('inputExercise', createExercise());
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.submittedFileExtension()).toBe('pdf');
        });

        it('should return empty string when no file path', async () => {
            const submission = createSubmission();
            submission.filePath = undefined;

            fixture.componentRef.setInput('inputSubmission', submission);
            fixture.componentRef.setInput('inputExercise', createExercise());
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.submittedFileName()).toBe('');
            expect(component.submittedFileExtension()).toBe('');
        });
    });

    describe('isActive', () => {
        it('should be active when before due date in course mode', async () => {
            const exercise = createExercise({ dueDate: dayjs().add(1, 'day') });
            const submission = createSubmission(exercise);
            vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(submission));
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.isActive()).toBe(true);
        });

        it('should not be active when after due date', async () => {
            const exercise = createExercise({ dueDate: dayjs().subtract(1, 'day') });
            const submission = createSubmission(exercise);
            getParticipation(submission).initializationDate = dayjs().subtract(2, 'days');
            vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(submission));
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.isActive()).toBe(false);
        });

        it('should not be active in exam mode', async () => {
            const exercise = createExercise({ dueDate: dayjs().add(1, 'day') });
            exercise.exerciseGroup = new ExerciseGroup();
            exercise.exerciseGroup.id = 1;
            const submission = createSubmission(exercise);
            vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(submission));
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.isActive()).toBe(false);
        });
    });

    describe('filePathUrl population from input submission', () => {
        it('should populate filePathUrl when inputSubmission has filePath but no filePathUrl', async () => {
            const exercise = createExercise();
            const submission = createSubmittedSubmission(exercise);
            submission.filePath = 'file-upload-exercises/123/submissions/456/test.pdf';
            submission.filePathUrl = undefined;

            fixture.componentRef.setInput('inputExercise', exercise);
            fixture.componentRef.setInput('inputSubmission', submission);
            fixture.componentRef.setInput('inputParticipation', getParticipation(submission));
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.submission()?.filePathUrl).toBe('api/core/files/file-upload-exercises/123/submissions/456/test.pdf');
        });

        it('should not overwrite filePathUrl when it is already set', async () => {
            const exercise = createExercise();
            const submission = createSubmittedSubmission(exercise);
            submission.filePath = 'file-upload-exercises/123/submissions/456/test.pdf';
            submission.filePathUrl = '/already/set/url.pdf';

            fixture.componentRef.setInput('inputExercise', exercise);
            fixture.componentRef.setInput('inputSubmission', submission);
            fixture.componentRef.setInput('inputParticipation', getParticipation(submission));
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.submission()?.filePathUrl).toBe('/already/set/url.pdf');
        });

        it('should not set filePathUrl when filePath is undefined', async () => {
            const exercise = createExercise();
            const submission = createSubmission(exercise);
            submission.filePath = undefined;
            submission.filePathUrl = undefined;

            fixture.componentRef.setInput('inputExercise', exercise);
            fixture.componentRef.setInput('inputSubmission', submission);
            fixture.componentRef.setInput('inputParticipation', getParticipation(submission));
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.submission()?.filePathUrl).toBeUndefined();
        });

        it('should render the download button when filePathUrl is populated from filePath', async () => {
            const exercise = createExercise();
            const submission = createSubmittedSubmission(exercise);
            submission.filePath = 'file-upload-exercises/123/submissions/456/test.pdf';
            submission.filePathUrl = undefined;

            fixture.componentRef.setInput('inputExercise', exercise);
            fixture.componentRef.setInput('inputSubmission', submission);
            fixture.componentRef.setInput('inputParticipation', getParticipation(submission));
            fixture.detectChanges();
            await fixture.whenStable();

            const downloadSection = fixture.nativeElement.querySelector('[data-testid="submitted-file"]');
            expect(downloadSection).toBeTruthy();
        });
    });

    it.each(['owner', 'staff-preview'] as const)('dispatches the explicit %s file editor purpose', async (purpose) => {
        fixture.componentRef.setInput('viewingPurpose', purpose);
        const load = vi.spyOn(fileUploadSubmissionService, 'getDataForFileUploadEditor').mockReturnValue(of(createSubmission(createExercise())));
        fixture.detectChanges();
        await fixture.whenStable();
        expect(load).toHaveBeenCalledWith(111, purpose);
    });
    it.each(['owner', 'staff-preview'] as const)('retains the completed %s projection through asynchronous loading and rendering', async (purpose) => {
        const http = TestBed.inject(HttpTestingController);
        const assessor = { id: 22, login: 'assessor' };
        const feedback = { id: 81, credits: 3, detailText: 'Explain the solution', type: FeedbackType.MANUAL_UNREFERENCED };
        const wireResult = { id: 999, completionDate: '2026-10-25T12:00:00Z', rated: true, score: 80, hasComplaint: true, feedbacks: [feedback] };
        fixture.componentRef.setInput('viewingPurpose', purpose);
        fixture.detectChanges();
        const editor = http.expectOne(`/api/fileupload/participations/111/file-upload-editor${purpose === 'staff-preview' ? '/for-staff' : ''}`);
        editor.flush({
            id: 789,
            submitted: true,
            submissionDate: '2026-10-25T10:00:00Z',
            filePath: 'file-upload-exercises/456/submissions/789/test.pdf',
            participation: {
                id: 111,
                type: ParticipationType.STUDENT,
                isOwner: purpose === 'owner',
                exercise: {
                    id: 456,
                    type: ExerciseType.FILE_UPLOAD,
                    assessmentDueDate: '2026-10-25T12:00:00Z',
                    isAtLeastInstructor: true,
                    course: { id: 123, accuracyOfScores: 2, maxComplaints: 3, complaintsEnabled: true },
                },
            },
            results: [{ ...wireResult, assessor: purpose === 'staff-preview' ? assessor : undefined }],
        });
        const legacyRequests = http.match('/api/fileupload/file-upload-submissions/789/result');
        for (const request of legacyRequests) {
            request.flush({ ...wireResult, assessor, submission: { id: 789, submissionDate: '2026-10-25T10:00:00Z' } });
        }
        await fixture.whenStable();
        fixture.detectChanges();
        const result = component.result()!;
        expect(result.assessor).toEqual(purpose === 'owner' ? undefined : assessor);
        expect(legacyRequests).toHaveLength(0);
        expect(result.id).toBe(999);
        expect(dayjs.isDayjs(result.completionDate)).toBe(true);
        expect(result.completionDate?.toISOString()).toBe('2026-10-25T12:00:00.000Z');
        expect(result.submission).toBe(component.submission());
        expect(dayjs.isDayjs(result.submission?.submissionDate)).toBe(true);
        expect(result.feedbacks?.[0]).toBeInstanceOf(Feedback);
        expect(component.unreferencedFeedback()?.[0]?.detailText).toBe('Explain the solution');
        expect(result.rated).toBe(true);
        expect(result.score).toBe(80);
        expect(result.hasComplaint).toBe(true);
        const renderedFeedback = fixture.debugElement.query(By.directive(UnifiedFeedbackComponent));
        expect(renderedFeedback.componentInstance.feedback().id).toBe(81);
        // On the course page the exercise details ask for the rating and offer the complaint, for the result this page displays
        expect(component.displayedResult()).toBe(result);
        expect(component.isOwnerOfParticipation()).toBe(purpose === 'owner');
        expect(fixture.debugElement.query(By.directive(RatingComponent))).toBeNull();

        fixture.componentRef.setInput('displayedInExamSummary', true);
        fixture.detectChanges();
        const rating = fixture.debugElement.query(By.directive(RatingComponent));
        expect(!!rating).toBe(purpose === 'owner');
        if (rating) {
            expect(rating.componentInstance.result()).toBe(result);
            expect(rating.componentInstance.participation().id).toBe(111);
        }
        http.verify();
    });
});
