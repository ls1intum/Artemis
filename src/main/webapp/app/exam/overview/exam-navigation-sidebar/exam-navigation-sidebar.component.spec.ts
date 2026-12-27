import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ExamSession } from 'app/exam/shared/entities/exam-session.model';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { BehaviorSubject, of } from 'rxjs';
import { ExamNavigationSidebarComponent } from 'app/exam/overview/exam-navigation-sidebar/exam-navigation-sidebar.component';
import { CodeEditorRepositoryService } from 'app/programming/shared/code-editor/services/code-editor-repository.service';
import { Submission } from 'app/exercise/shared/entities/submission/submission.model';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { ExamExerciseUpdateService } from 'app/exam/manage/services/exam-exercise-update.service';
import { ExamParticipationService } from 'app/exam/overview/services/exam-participation.service';
import { CommitState } from 'app/programming/shared/code-editor/model/code-editor.model';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { facSaveSuccess, facSaveWarning } from 'app/foundation/icons/icons';
import { computed } from '@angular/core';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

describe('ExamNavigationSidebarComponent', () => {
    let fixture: ComponentFixture<ExamNavigationSidebarComponent>;
    let comp: ExamNavigationSidebarComponent;
    let repositoryService: CodeEditorRepositoryService;

    const examExerciseIdForNavigationSourceMock = new BehaviorSubject<number>(-1);
    const mockExamExerciseUpdateService = {
        currentExerciseIdForNavigation: examExerciseIdForNavigationSourceMock.asObservable(),
    };

    let exercises: Exercise[];

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            providers: [
                { provide: ExamExerciseUpdateService, useValue: mockExamExerciseUpdateService },
                SessionStorageService,
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ProfileService, useClass: MockProfileService },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(ExamNavigationSidebarComponent);
        comp = fixture.componentInstance;
        repositoryService = TestBed.inject(CodeEditorRepositoryService);
        TestBed.inject(ExamParticipationService);

        exercises = [
            {
                id: 0,
                type: ExerciseType.PROGRAMMING,
                studentParticipations: [
                    {
                        submissions: [{ id: 3, isSynced: true } as Submission],
                    } as StudentParticipation,
                ],
            } as Exercise,
            { id: 1, type: ExerciseType.TEXT } as Exercise,
            { id: 2, type: ExerciseType.MODELING } as Exercise,
        ];
        fixture.componentRef.setInput('exercises', exercises);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    beforeEach(async () => {
        fixture.detectChanges();
        await Promise.resolve();
    });

    it('should update the submissions onInit if their CommitState is UNCOMMITTED_CHANGES to isSynced false, if not in initial session', () => {
        // Given
        // Create an exam session, which is not an initial session.
        fixture.componentRef.setInput('examSessions', [{ initialSession: false } as ExamSession]);
        const exerciseToBeSynced = exercises[0];
        vi.spyOn(repositoryService, 'getStatus').mockReturnValue(of({ repositoryStatus: CommitState.UNCOMMITTED_CHANGES }));

        // When
        expect(ExamParticipationService.getSubmissionForExercise(exerciseToBeSynced)!.isSynced).toBe(true);
        comp.ngOnInit();

        // Then
        expect(ExamParticipationService.getSubmissionForExercise(exerciseToBeSynced)!.isSynced).toBe(false);
    });

    it('should change the exercise', () => {
        vi.spyOn(comp.onPageChanged, 'emit');

        expect(comp.exerciseIndex()).toBe(0);

        const exerciseIndex = 1;
        const force = false;

        comp.changePage(false, exerciseIndex, force);

        expect(comp.onPageChanged.emit).toHaveBeenCalledOnce();
    });

    it('should not change the exercise with invalid index', () => {
        vi.spyOn(comp.onPageChanged, 'emit');

        expect(comp.exerciseIndex()).toBe(0);

        const exerciseIndex = 5;
        const force = false;

        comp.changePage(false, exerciseIndex, force);

        expect(comp.exerciseIndex()).toBe(0);
        expect(comp.onPageChanged.emit).not.toHaveBeenCalled();
    });

    it('should set the exercise button status for undefined submission', () => {
        const result = comp.getExerciseButtonStatus(1);

        expect(result).toBe('synced');
    });

    it('should set the exercise button status for submitted and synced submission active', () => {
        exercises[0].studentParticipations![0].submissions![0] = { submitted: true, isSynced: true };

        const result = comp.getExerciseButtonStatus(0);

        expect(result).toBe('synced saved');
    });

    it('should set the exercise button status for submitted submission', () => {
        exercises[0].studentParticipations![0].submissions![0] = { submitted: true };

        const result = comp.getExerciseButtonStatus(0);

        expect(comp.getExerciseIcon(0)).toEqual(facSaveWarning);
        expect(result).toBe('notSynced');
    });

    it('should set the exercise button status for submitted and synced submission saved', () => {
        exercises[0].studentParticipations![0].submissions![0] = { submitted: true, isSynced: true };

        const result = comp.getExerciseButtonStatus(0);
        expect(comp.getExerciseIcon(0)).toEqual(facSaveSuccess);
        expect(result).toBe('synced saved');
    });

    it('should set the exercise button status for submitted and synced submission not active', () => {
        exercises[0].studentParticipations![0].submissions![0] = { submitted: true, isSynced: true };

        const result = comp.getExerciseButtonStatus(1);

        expect(result).toBe('synced');
    });

    it('should get the exercise button tooltip without submission', () => {
        const result = comp.getExerciseButtonTooltip(exercises[1]);

        expect(result).toBe('synced');
    });

    it('should get the exercise button tooltip with submitted and synced submission', () => {
        exercises[0].studentParticipations![0].submissions![0] = { submitted: true, isSynced: true };

        const result = comp.getExerciseButtonTooltip(exercises[0]);

        expect(result).toBe('submitted');
    });

    it('should get the exercise button tooltip with submitted submission', () => {
        exercises[0].studentParticipations![0].submissions![0] = { submitted: true };

        const result = comp.getExerciseButtonTooltip(exercises[0]);

        expect(result).toBe('notSavedOrSubmitted');
    });

    it('should get the exercise button tooltip with submission', () => {
        exercises[0].studentParticipations![0].submissions![0] = {};

        const result = comp.getExerciseButtonTooltip(exercises[0]);

        expect(result).toBe('notSavedOrSubmitted');
    });

    it('should get the exercise button tooltip with synced submission', () => {
        exercises[0].studentParticipations![0].submissions![0] = { isSynced: true };

        const result = comp.getExerciseButtonTooltip(exercises[0]);

        expect(result).toBe('notSubmitted');
    });

    it('should navigate to other Exercise', () => {
        const updatedExerciseId = 2;
        vi.spyOn(comp, 'changeExerciseById');
        examExerciseIdForNavigationSourceMock.next(updatedExerciseId);
        expect(comp.changeExerciseById).toHaveBeenCalledOnce();
    });

    it('should set exercise button status to synced active if it is the active exercise in the exam timeline view', () => {
        fixture.componentRef.setInput('examTimeLineView', true);
        fixture.componentRef.setInput('exerciseIndex', 0);
        expect(comp.getExerciseButtonStatus(0)).toBe('synced saved');
        expect(comp.getExerciseIcon(0)).toEqual(facSaveSuccess);
    });

    it('should set exercise button status to synced if it is not the active exercise in the exam timeline view', () => {
        fixture.componentRef.setInput('examTimeLineView', true);
        fixture.componentRef.setInput('exerciseIndex', 0);
        expect(comp.getExerciseButtonStatus(1)).toBe('synced');
        expect(comp.getExerciseIcon(1)).toEqual(facSaveSuccess);
    });

    it('should mark the card of the sidebar and its foot for the layout contract', () => {
        const sidebar: HTMLElement = fixture.nativeElement.querySelector('[data-testid="exam-sidebar"]');
        expect(sidebar).not.toBeNull();
        expect(sidebar.classList).toContain('sidebar');
        expect(sidebar.querySelector('[data-testid="exam-sidebar-footer"]')!.classList).toContain('sidebar-footer');
    });

    it('should toggle sidebar based on isCollapsed', () => {
        comp.isCollapsed.set(true);
        fixture.changeDetectorRef.detectChanges();
        expect(fixture.nativeElement.querySelector('.collapsed')).not.toBeNull();

        comp.isCollapsed.set(false);
        fixture.changeDetectorRef.detectChanges();
        expect(fixture.nativeElement.querySelector('.collapsed')).toBeNull();
    });

    it('should call toggleCollapseState when clicking on collapse', () => {
        comp.isCollapsed.set(false);
        const toggleCollapseStateStub = vi.spyOn(comp, 'toggleCollapseState');
        fixture.changeDetectorRef.detectChanges();
        const actionItem = fixture.nativeElement.querySelector('#test-collapse');
        actionItem.click();
        expect(toggleCollapseStateStub).toHaveBeenCalled();
        expect(comp.isCollapsed()).toBe(true);
    });

    it('should toggle collapse state on Control+M keydown event', () => {
        const event = new KeyboardEvent('keydown', {
            key: 'm',
            ctrlKey: true,
        });
        const toggleCollapseStateSpy = vi.spyOn(comp, 'toggleCollapseState');
        fixture.changeDetectorRef.detectChanges();
        window.dispatchEvent(event);
        expect(toggleCollapseStateSpy).toHaveBeenCalled();
    });

    it('should prevent default action on Control+M keydown event', () => {
        const event = new KeyboardEvent('keydown', {
            key: 'm',
            ctrlKey: true,
        });
        const preventDefaultSpy = vi.spyOn(event, 'preventDefault');
        fixture.changeDetectorRef.detectChanges();
        window.dispatchEvent(event);
        expect(preventDefaultSpy).toHaveBeenCalled();
    });

    it('should re-evaluate the save-state icon when a submission editor reports an isSynced change', () => {
        // Regression guard: `isSynced` is mutated in place on a plain submission object, so under
        // zoneless change detection only a signal read makes these bindings re-evaluate. The sidebar used
        // to read just its own syncStateVersion, which is bumped exclusively by the programming-repository
        // watcher, so editing a text exercise left the icon stale and the "Exercise not saved" indicator
        // never appeared. A cached `computed` reproduces a template binding: it only recomputes if
        // getExerciseIcon actually tracked the service-wide signal the editors bump.
        const examParticipationService = TestBed.inject(ExamParticipationService);
        const exercise = {
            id: 3,
            type: ExerciseType.TEXT,
            studentParticipations: [{ submissions: [{ id: 7, submitted: true, isSynced: true } as Submission] } as StudentParticipation],
        } as Exercise;
        fixture.componentRef.setInput('exercises', [exercise]);

        const icon = TestBed.runInInjectionContext(() => computed(() => comp.getExerciseIcon(0)));
        expect(icon()).toEqual(facSaveSuccess);

        // Exactly what the text/quiz/modeling editors do when the student edits their answer.
        ExamParticipationService.getSubmissionForExercise(exercise)!.isSynced = false;
        examParticipationService.notifySubmissionSyncStateChanged();

        expect(icon()).toEqual(facSaveWarning);
    });
});
