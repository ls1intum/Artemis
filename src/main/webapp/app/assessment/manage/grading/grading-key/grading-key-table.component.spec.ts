import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { GradingKeyTableComponent } from 'app/assessment/manage/grading/grading-key/grading-key-table.component';
import { ActivatedRoute, Params } from '@angular/router';
import { MockDirective, MockPipe, MockProvider } from 'ng-mocks';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { of } from 'rxjs';
import { GradingService } from 'app/assessment/manage/grading/grading-service';
import { BonusApi } from 'app/openapi/api/bonus-api';
import { ScoresStorageService } from 'app/course/manage/course-scores/scores-storage.service';
import { GradeType } from 'app/assessment/shared/entities/grading-scale.model';
import { GradeStep, GradeStepsDTO } from 'app/assessment/shared/entities/grade-step.model';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { GradeStepBoundsPipe } from 'app/foundation/pipes/grade-step-bounds.pipe';
import { SafeHtmlPipe } from 'app/foundation/pipes/safe-html.pipe';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { MockComponent } from 'ng-mocks';
import type { BonusResponse } from 'app/openapi/model/bonus-response';
import { CourseScores } from 'app/course/manage/course-scores/course-scores';

describe('GradingKeyTableComponent', () => {
    let fixture: ComponentFixture<GradingKeyTableComponent>;
    let component: GradingKeyTableComponent;
    let gradingService: GradingService;
    let bonusApi: BonusApi;
    let scoresStorageService: ScoresStorageService;

    const courseId = 123;
    const examId = 456;
    const studentGrade = '2.0';

    const gradeStep1: GradeStep = {
        gradeName: 'Fail',
        lowerBoundPercentage: 0,
        upperBoundPercentage: 50,
        lowerBoundInclusive: true,
        upperBoundInclusive: false,
        isPassingGrade: false,
    };
    const gradeStep2: GradeStep = {
        gradeName: 'Pass',
        lowerBoundPercentage: 50,
        upperBoundPercentage: 100,
        lowerBoundInclusive: true,
        upperBoundInclusive: true,
        isPassingGrade: true,
    };

    const gradeStepsDTO: GradeStepsDTO = {
        title: 'Test Exam',
        gradeType: GradeType.GRADE,
        gradeSteps: [gradeStep1, gradeStep2],
        maxPoints: 100,
        plagiarismGrade: '5.0',
        noParticipationGrade: '5.0',
    };

    describe('with exam context', () => {
        const route = {
            snapshot: {
                params: {} as Params,
                queryParams: { grade: studentGrade } as Params,
                data: {},
            },
            parent: {
                snapshot: { params: {} },
                parent: {
                    snapshot: {
                        params: { courseId, examId } as Params,
                    },
                },
            },
        } as ActivatedRoute;

        beforeEach(() => {
            return TestBed.configureTestingModule({
                imports: [GradingKeyTableComponent],
                providers: [
                    { provide: ActivatedRoute, useValue: route },
                    { provide: TranslateService, useClass: MockTranslateService },
                    MockProvider(GradingService),
                    MockProvider(BonusApi),
                    MockProvider(ScoresStorageService),
                ],
            })
                .overrideComponent(GradingKeyTableComponent, {
                    remove: {
                        imports: [TranslateDirective, ArtemisTranslatePipe, GradeStepBoundsPipe, SafeHtmlPipe, HelpIconComponent],
                    },
                    add: {
                        imports: [
                            MockDirective(TranslateDirective),
                            MockPipe(ArtemisTranslatePipe),
                            MockPipe(GradeStepBoundsPipe),
                            MockPipe(SafeHtmlPipe),
                            MockComponent(HelpIconComponent),
                        ],
                    },
                })
                .compileComponents()
                .then(() => {
                    gradingService = TestBed.inject(GradingService);
                    bonusApi = TestBed.inject(BonusApi);
                    scoresStorageService = TestBed.inject(ScoresStorageService);

                    vi.spyOn(gradingService, 'findGradeSteps').mockReturnValue(of(gradeStepsDTO));
                    vi.spyOn(gradingService, 'sortGradeSteps').mockImplementation((steps) => [...steps].sort((a, b) => a.lowerBoundPercentage - b.lowerBoundPercentage));
                    vi.spyOn(gradingService, 'setGradePoints').mockImplementation((steps, maxPoints) => {
                        steps.forEach((step) => {
                            step.lowerBoundPoints = (maxPoints * step.lowerBoundPercentage) / 100;
                            step.upperBoundPoints = (maxPoints * step.upperBoundPercentage) / 100;
                        });
                    });
                    vi.spyOn(gradingService, 'hasPointsSet').mockReturnValue(false);

                    fixture = TestBed.createComponent(GradingKeyTableComponent);
                    component = fixture.componentInstance;
                });
        });

        afterEach(() => {
            vi.restoreAllMocks();
        });

        it('should initialize with exam context', () => {
            fixture.detectChanges();

            expect(component).toBeTruthy();
            expect(component.courseId).toBe(courseId);
            expect(component.examId).toBe(examId);
            expect(component.isExam()).toBe(true);
        });

        it('should pass explicit management purpose to grading service', () => {
            fixture.componentRef.setInput('purpose', 'management');
            fixture.detectChanges();
            expect(gradingService.findGradeSteps).toHaveBeenCalledWith(courseId, examId, 'management');
        });

        it('should load grade steps from service', () => {
            fixture.detectChanges();

            expect(gradingService.findGradeSteps).toHaveBeenCalledWith(courseId, examId, 'student');
            expect(component.title()).toBe('Test Exam');
            expect(component.gradeSteps()).toHaveLength(2);
            expect(component.isBonus()).toBe(false);
            expect(component.plagiarismGrade()).toBe('5.0');
            expect(component.noParticipationGrade()).toBe('5.0');
        });

        it('should set grade points for exam', () => {
            fixture.detectChanges();

            expect(gradingService.setGradePoints).toHaveBeenCalledWith(expect.any(Array), 100);
        });

        it('should set studentGradeOrBonusPointsOrGradeBonus from query params', () => {
            fixture.detectChanges();

            expect(component.studentGradeOrBonusPointsOrGradeBonus()).toBe(studentGrade);
        });

        it('should expose GradeEditMode enum', () => {
            expect(component.GradeEditMode).toBeDefined();
        });

        it('should expose faChevronLeft icon', () => {
            expect(component.faChevronLeft).toBeDefined();
        });
    });

    describe('with course context', () => {
        const route = {
            snapshot: {
                params: {} as Params,
                queryParams: {} as Params,
                data: {},
            },
            parent: {
                snapshot: {
                    params: { courseId } as Params,
                },
            },
        } as ActivatedRoute;

        beforeEach(() => {
            return TestBed.configureTestingModule({
                imports: [GradingKeyTableComponent],
                providers: [
                    { provide: ActivatedRoute, useValue: route },
                    { provide: TranslateService, useClass: MockTranslateService },
                    MockProvider(GradingService),
                    MockProvider(BonusApi),
                    MockProvider(ScoresStorageService),
                ],
            })
                .overrideComponent(GradingKeyTableComponent, {
                    remove: {
                        imports: [TranslateDirective, ArtemisTranslatePipe, GradeStepBoundsPipe, SafeHtmlPipe, HelpIconComponent],
                    },
                    add: {
                        imports: [
                            MockDirective(TranslateDirective),
                            MockPipe(ArtemisTranslatePipe),
                            MockPipe(GradeStepBoundsPipe),
                            MockPipe(SafeHtmlPipe),
                            MockComponent(HelpIconComponent),
                        ],
                    },
                })
                .compileComponents()
                .then(() => {
                    gradingService = TestBed.inject(GradingService);
                    scoresStorageService = TestBed.inject(ScoresStorageService);

                    vi.spyOn(gradingService, 'findGradeSteps').mockReturnValue(of(gradeStepsDTO));
                    vi.spyOn(gradingService, 'sortGradeSteps').mockImplementation((steps) => [...steps].sort((a, b) => a.lowerBoundPercentage - b.lowerBoundPercentage));
                    vi.spyOn(gradingService, 'setGradePoints').mockImplementation(() => {});
                    vi.spyOn(gradingService, 'hasPointsSet').mockReturnValue(false);
                    vi.spyOn(scoresStorageService, 'getStoredTotalScores').mockReturnValue(
                        new CourseScores(80, 30, 0, { absoluteScore: 16, absoluteScoreTotal: 16, relativeScore: 20, currentRelativeScore: 53.3, presentationScore: 0 }),
                    );

                    fixture = TestBed.createComponent(GradingKeyTableComponent);
                    component = fixture.componentInstance;
                });
        });

        afterEach(() => {
            vi.restoreAllMocks();
        });

        it('should initialize with course context', () => {
            fixture.detectChanges();

            expect(component).toBeTruthy();
            expect(component.courseId).toBe(courseId);
            expect(component.examId).toBeUndefined();
            expect(component.isExam()).toBe(false);
        });

        it.each([
            { gradeType: GradeType.GRADE, points: 80 },
            { gradeType: GradeType.BONUS, points: 30 },
        ])('uses the same point total for the $gradeType intervals as for the course percentage', ({ gradeType, points }) => {
            vi.mocked(gradingService.findGradeSteps).mockReturnValue(of({ ...gradeStepsDTO, gradeType }));
            fixture.detectChanges();

            expect(scoresStorageService.getStoredTotalScores).toHaveBeenCalledWith(courseId);
            expect(gradingService.setGradePoints).toHaveBeenCalledWith(expect.any(Array), points);
        });
    });

    describe('with forBonus context', () => {
        const route = {
            snapshot: {
                params: {} as Params,
                queryParams: {} as Params,
                data: { forBonus: true },
            },
            parent: {
                snapshot: { params: {} },
                parent: {
                    snapshot: {
                        params: { courseId, examId } as Params,
                    },
                },
            },
        } as unknown as ActivatedRoute;

        const bonusResponse: BonusResponse = {
            id: 1,
            bonusStrategy: 'GRADES_CONTINUOUS',
            weight: 1,
            sourceGradingScale: {
                id: 1,
                gradeType: 'BONUS',
                gradeSteps: [
                    { gradeName: '1', lowerBoundPercentage: 0, lowerBoundInclusive: true, upperBoundPercentage: 50, upperBoundInclusive: false, isPassingGrade: false },
                    { gradeName: '2', lowerBoundPercentage: 50, lowerBoundInclusive: true, upperBoundPercentage: 100, upperBoundInclusive: true, isPassingGrade: true },
                ],
                plagiarismGrade: '0',
                noParticipationGrade: '0',
                exam: { title: 'Source Exam', examMaxPoints: 50 },
            },
        };

        beforeEach(() => {
            return TestBed.configureTestingModule({
                imports: [GradingKeyTableComponent],
                providers: [
                    { provide: ActivatedRoute, useValue: route },
                    { provide: TranslateService, useClass: MockTranslateService },
                    MockProvider(GradingService),
                    MockProvider(BonusApi),
                    MockProvider(ScoresStorageService),
                ],
            })
                .overrideComponent(GradingKeyTableComponent, {
                    remove: {
                        imports: [TranslateDirective, ArtemisTranslatePipe, GradeStepBoundsPipe, SafeHtmlPipe, HelpIconComponent],
                    },
                    add: {
                        imports: [
                            MockDirective(TranslateDirective),
                            MockPipe(ArtemisTranslatePipe),
                            MockPipe(GradeStepBoundsPipe),
                            MockPipe(SafeHtmlPipe),
                            MockComponent(HelpIconComponent),
                        ],
                    },
                })
                .compileComponents()
                .then(() => {
                    gradingService = TestBed.inject(GradingService);
                    bonusApi = TestBed.inject(BonusApi);

                    vi.spyOn(bonusApi, 'getBonusForExam').mockReturnValue(of(bonusResponse));
                    vi.spyOn(gradingService, 'getGradingScaleTitle').mockReturnValue('Source Exam');
                    vi.spyOn(gradingService, 'getGradingScaleMaxPoints').mockReturnValue(50);
                    vi.spyOn(gradingService, 'sortGradeSteps').mockImplementation((steps) => [...steps].sort((a, b) => a.lowerBoundPercentage - b.lowerBoundPercentage));
                    vi.spyOn(gradingService, 'setGradePoints').mockImplementation(() => {});
                    vi.spyOn(gradingService, 'hasPointsSet').mockReturnValue(false);

                    fixture = TestBed.createComponent(GradingKeyTableComponent);
                    component = fixture.componentInstance;
                });
        });

        afterEach(() => {
            vi.restoreAllMocks();
        });

        it('should load grade steps from bonus service when forBonus is true', () => {
            fixture.detectChanges();

            expect(bonusApi.getBonusForExam).toHaveBeenCalledWith(courseId, examId, true);
            expect(component.forBonus()).toBe(true);
            expect(component.isBonus()).toBe(true);
        });
    });

    describe('with undefined gradeSteps', () => {
        const route = {
            snapshot: {
                params: {} as Params,
                queryParams: {} as Params,
                data: {},
            },
            parent: {
                snapshot: { params: {} },
                parent: {
                    snapshot: {
                        params: { courseId, examId } as Params,
                    },
                },
            },
        } as ActivatedRoute;

        beforeEach(() => {
            return TestBed.configureTestingModule({
                imports: [GradingKeyTableComponent],
                providers: [
                    { provide: ActivatedRoute, useValue: route },
                    { provide: TranslateService, useClass: MockTranslateService },
                    MockProvider(GradingService),
                    MockProvider(BonusApi),
                    MockProvider(ScoresStorageService),
                ],
            })
                .overrideComponent(GradingKeyTableComponent, {
                    remove: {
                        imports: [TranslateDirective, ArtemisTranslatePipe, GradeStepBoundsPipe, SafeHtmlPipe, HelpIconComponent],
                    },
                    add: {
                        imports: [
                            MockDirective(TranslateDirective),
                            MockPipe(ArtemisTranslatePipe),
                            MockPipe(GradeStepBoundsPipe),
                            MockPipe(SafeHtmlPipe),
                            MockComponent(HelpIconComponent),
                        ],
                    },
                })
                .compileComponents()
                .then(() => {
                    gradingService = TestBed.inject(GradingService);

                    vi.spyOn(gradingService, 'findGradeSteps').mockReturnValue(of(undefined));
                    vi.spyOn(gradingService, 'hasPointsSet').mockReturnValue(false);

                    fixture = TestBed.createComponent(GradingKeyTableComponent);
                    component = fixture.componentInstance;
                });
        });

        afterEach(() => {
            vi.restoreAllMocks();
        });

        it('should handle undefined grade steps gracefully', () => {
            fixture.detectChanges();

            expect(component.gradeSteps()).toHaveLength(0);
            expect(component.title()).toBeUndefined();
        });
    });
});
