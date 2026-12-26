import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { GradeEditMode, GradingComponent, GradingViewMode } from 'app/assessment/manage/grading/grading.component';
import { ActivatedRoute, Params, Router } from '@angular/router';
import { MockComponent, MockDirective, MockPipe, MockProvider } from 'ng-mocks';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { of } from 'rxjs';
import { GradeType, GradingScale } from 'app/assessment/shared/entities/grading-scale.model';
import { DocumentationButtonComponent } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';
import { GradingInfoModalComponent } from 'app/assessment/manage/grading/grading-info-modal/grading-info-modal.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { GradingPresentationsComponent, PresentationType } from 'app/assessment/manage/grading/grading-presentations/grading-presentations.component';
import { ModePickerComponent } from 'app/exercise/mode-picker/mode-picker.component';
import { GradeStepBoundsPipe } from 'app/foundation/pipes/grade-step-bounds.pipe';
import { SafeHtmlPipe } from 'app/foundation/pipes/safe-html.pipe';
import { DeleteButtonDirective } from 'app/shared-ui/delete-dialog/directive/delete-button.directive';
import { HttpTestingController } from '@angular/common/http/testing';
import { GradingScaleApi } from 'app/openapi/api/grading-scale-api';
import { GradingService } from 'app/assessment/manage/grading/grading-service';
import type { GradingScale as GradingScaleResponse } from 'app/openapi/model/grading-scale';
import { toGradingScaleResponse } from 'test/helpers/sample/grading-scale-response';
import { toGradingScaleUpdate } from 'app/assessment/shared/util/grading-scale-response.util';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { ExamManagementService } from 'app/exam/manage/services/exam-management.service';
import { HttpResponse, provideHttpClient } from '@angular/common/http';
import { Course } from 'app/course/shared/entities/course.model';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { GradeStep } from 'app/assessment/shared/entities/grade-step.model';
import { MockCourseManagementService } from 'test/helpers/mocks/service/mock-course-management.service';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { downloadCsv } from 'app/foundation/util/csv-download.util';
import { TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { deepClone } from 'app/foundation/util/deep-clone.util';
import { typeIntoInputNumber } from 'src/test/javascript/spec/helpers/input-number-test-helpers';

vi.mock('app/foundation/util/csv-download.util', () => {
    return {
        downloadCsv: vi.fn(),
    };
});

describe('GradingComponent', () => {
    let fixture: ComponentFixture<GradingComponent>;
    let comp: GradingComponent;
    let gradingService: GradingService;
    let gradingScaleApi: GradingScaleApi;
    let examService: ExamManagementService;

    const mockGradingScale = new GradingScale();
    mockGradingScale.gradeSteps = [];
    mockGradingScale.gradeType = GradeType.GRADE;

    const gradeStep1: GradeStep = {
        id: 1,
        gradeName: 'Fail',
        lowerBoundPercentage: 0,
        upperBoundPercentage: 40,
        lowerBoundInclusive: true,
        upperBoundInclusive: false,
        isPassingGrade: false,
    };
    const gradeStep2: GradeStep = {
        id: 2,
        gradeName: 'Pass',
        lowerBoundPercentage: 40,
        upperBoundPercentage: 80,
        lowerBoundInclusive: true,
        upperBoundInclusive: false,
        isPassingGrade: true,
    };
    const gradeStep3: GradeStep = {
        id: 3,
        gradeName: 'Excellent',
        lowerBoundPercentage: 80,
        upperBoundPercentage: 100,
        lowerBoundInclusive: true,
        upperBoundInclusive: true,
        isPassingGrade: true,
    };
    const gradeSteps = [gradeStep1, gradeStep2, gradeStep3];

    const gradeStep4: GradeStep = {
        gradeName: 'Sticky',
        lowerBoundPercentage: 100,
        upperBoundPercentage: 200,
        lowerBoundInclusive: false,
        upperBoundInclusive: true,
        isPassingGrade: true,
    };
    const intervalGradeSteps = [gradeStep1, { ...gradeStep2, upperBoundPercentage: 65 }, { ...gradeStep3, lowerBoundPercentage: 65 }, gradeStep4];

    const exam = new Exam();
    exam.examMaxPoints = 100;
    const course = new Course();
    course.maxPoints = 100;

    const courseId = 123;
    const examId = 456;

    /**
     * Patches a single grade step in the signal-form model and commits the change. Grade steps are no longer mutated
     * in place on `comp.gradingScale` (that getter rebuilds a fresh object each read), so tests go through the model.
     */
    function patchStep(index: number, patch: Partial<GradeStep>) {
        comp.gradeStepsModel.update((model) => {
            const gradeSteps = model.gradeSteps.map((gradeStep) => ({ ...gradeStep }));
            Object.assign(gradeSteps[index], patch);
            return { ...model, gradeSteps };
        });
    }

    function setupComponent(isExam = true, gradingScaleBody: GradingScale | null = null) {
        const route = {
            params: of(isExam ? { courseId, examId } : ({ courseId } as Params)),
        } as ActivatedRoute;

        const gradingScaleToUse = gradingScaleBody ?? new GradingScale();
        gradingScaleToUse.gradeSteps = deepClone(gradeSteps);

        return TestBed.configureTestingModule({
            providers: [
                { provide: ActivatedRoute, useValue: route },
                MockProvider(ExamManagementService),
                MockProvider(TumAetUiDialogService),
                { provide: CourseManagementService, useClass: MockCourseManagementService },
                { provide: TranslateService, useClass: MockTranslateService },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        })
            .compileComponents()
            .then(() => {
                gradingService = TestBed.inject(GradingService);
                gradingScaleApi = TestBed.inject(GradingScaleApi);
                examService = TestBed.inject(ExamManagementService);

                vi.spyOn(examService, 'find').mockReturnValue(of(exam));

                if (isExam) {
                    vi.spyOn(gradingScaleApi, 'getGradingScaleForExam').mockReturnValue(of(toGradingScaleResponse(gradingScaleToUse)));
                } else {
                    vi.spyOn(gradingScaleApi, 'getGradingScaleForCourse').mockReturnValue(of(toGradingScaleResponse(gradingScaleToUse)));
                }

                fixture = TestBed.createComponent(GradingComponent);
                comp = fixture.componentInstance;

                comp.gradingScale = new GradingScale();
                comp.gradeStepsModel.update((model) => ({ ...model, gradeSteps: deepClone(gradeSteps) }));
                comp.courseId = courseId;
                comp.examId = examId;
                comp.firstPassingGrade.set('Pass');
            });
    }

    describe('with course context', () => {
        const route = {
            params: of({ courseId } as Params),
        } as ActivatedRoute;

        beforeEach(() => {
            return TestBed.configureTestingModule({
                imports: [GradingComponent],
                providers: [
                    { provide: ActivatedRoute, useValue: route },
                    { provide: TranslateService, useClass: MockTranslateService },
                    {
                        provide: GradingService,
                        useValue: {
                            sortGradeSteps: vi.fn().mockReturnValue([]),
                        },
                    },
                    { provide: GradingScaleApi, useValue: { getGradingScaleForCourse: vi.fn().mockReturnValue(of(toGradingScaleResponse(mockGradingScale))) } },
                    {
                        provide: CourseManagementService,
                        useValue: {
                            findForInstructor: vi.fn().mockReturnValue(of(new HttpResponse({ body: { id: courseId } as Course }))),
                        },
                    },
                    {
                        provide: ExamManagementService,
                        useValue: {
                            find: vi.fn(),
                        },
                    },
                ],
            })
                .overrideComponent(GradingComponent, {
                    remove: {
                        imports: [
                            DocumentationButtonComponent,
                            GradingInfoModalComponent,
                            FaIconComponent,
                            TranslateDirective,
                            ArtemisTranslatePipe,
                            HelpIconComponent,
                            GradingPresentationsComponent,
                            ModePickerComponent,
                            GradeStepBoundsPipe,
                            SafeHtmlPipe,
                            DeleteButtonDirective,
                        ],
                    },
                    add: {
                        imports: [
                            MockComponent(DocumentationButtonComponent),
                            MockComponent(GradingInfoModalComponent),
                            MockComponent(FaIconComponent),
                            MockDirective(TranslateDirective),
                            MockPipe(ArtemisTranslatePipe, (key: string) => key),
                            MockComponent(HelpIconComponent),
                            MockComponent(GradingPresentationsComponent),
                            MockComponent(ModePickerComponent),
                            MockPipe(GradeStepBoundsPipe),
                            MockPipe(SafeHtmlPipe),
                            MockDirective(DeleteButtonDirective),
                        ],
                    },
                })
                .compileComponents()
                .then(() => {
                    fixture = TestBed.createComponent(GradingComponent);
                    comp = fixture.componentInstance;
                });
        });

        it('should initialize with course context', () => {
            fixture.detectChanges();

            expect(comp).toBeTruthy();
            expect(comp.courseId).toBe(courseId);
            expect(comp.examId).toBeUndefined();
            expect(comp.isExam()).toBe(false);
        });

        it('should expose GradeType enum', () => {
            expect(comp.GradeType).toBe(GradeType);
        });

        it('should expose GradeEditMode enum', () => {
            expect(comp.GradeEditMode).toBe(GradeEditMode);
        });

        it('should expose documentation type', () => {
            expect(comp.documentationType).toBe('Grading');
        });

        it('should expose faExclamationTriangle icon', () => {
            expect(comp.faExclamationTriangle).toBeDefined();
        });

        it('should have default view mode as interval', () => {
            expect(comp.viewMode()).toBe(GradingViewMode.INTERVAL);
        });

        it.each([
            [GradingViewMode.INTERVAL, 5],
            [GradingViewMode.DETAILED, 6],
        ] as const)('preserves special grades and the add action in the %s view', async (mode, cells) => {
            fixture.detectChanges();
            comp.gradeStepsModel.update((model) => ({ ...model, plagiarismGrade: 'P', noParticipationGrade: 'N' }));
            comp.setViewMode(mode);
            fixture.detectChanges();
            await fixture.whenStable();

            const rows = Array.from(fixture.nativeElement.querySelectorAll('tbody tr')) as HTMLTableRowElement[];
            const inputs = rows.slice(0, 2).map((row) => row.querySelector('input')!);
            expect(rows[0].cells).toHaveLength(cells);
            expect(rows[1].cells).toHaveLength(cells);
            expect(inputs.map((input) => input.value)).toEqual(['P', 'N']);
            inputs[0].value = 'Plagiarism';
            inputs[1].value = 'Absent';
            inputs.forEach((input) => input.dispatchEvent(new Event('input')));
            fixture.detectChanges();
            await fixture.whenStable();

            comp.setViewMode(mode === GradingViewMode.INTERVAL ? GradingViewMode.DETAILED : GradingViewMode.INTERVAL);
            fixture.detectChanges();
            await fixture.whenStable();
            const values = Array.from(fixture.nativeElement.querySelectorAll('tbody tr input[type="text"]') as NodeListOf<HTMLInputElement>).map((input) => input.value);
            expect(values.slice(0, 2)).toEqual(['Plagiarism', 'Absent']);
            expect(comp.gradingScale.plagiarismGrade).toBe('Plagiarism');
            expect(comp.gradingScale.noParticipationGrade).toBe('Absent');

            const addLabels = fixture.nativeElement.querySelectorAll('[jhiTranslate="artemisApp.gradingSystem.add"]') as NodeListOf<HTMLElement>;
            expect(addLabels).toHaveLength(1);
            const before = comp.gradeStepsModel().gradeSteps.length;
            const rowsBefore = fixture.nativeElement.querySelectorAll('tbody tr').length;
            addLabels[0].closest('button')!.click();
            fixture.detectChanges();
            await fixture.whenStable();

            // After switching to an empty interval view, Add also creates its final sticky step.
            const addedRows = mode === GradingViewMode.DETAILED ? 2 : 1;
            expect(comp.gradeStepsModel().gradeSteps).toHaveLength(before + addedRows);
            expect(fixture.nativeElement.querySelectorAll('tbody tr')).toHaveLength(rowsBefore + addedRows);
        });

        describe('points inputs', () => {
            /** Renders the three grade steps with max points 100, so that the points of the steps are 0-40, 40-80 and 80-100. */
            async function renderWithMaxPoints(mode: GradingViewMode, editMode = GradeEditMode.PERCENTAGE) {
                fixture.detectChanges();
                comp.gradeStepsModel.update((model) => ({ ...model, gradeSteps: deepClone(gradeSteps) }));
                comp.gradeEditMode = editMode;
                comp.setViewMode(mode);
                comp.maxPoints.set(100);
                comp.onChangeMaxPoints(100);
                await settle();
            }

            /** The outer ngModel and the inner input of each points input write a model value one microtask late. */
            async function settle() {
                for (let round = 0; round < 3; round++) {
                    fixture.detectChanges();
                    await fixture.whenStable();
                }
            }

            /** The points inputs of the grade step rows, which come after the two rows of the special grades. */
            const stepRowPointsInputs = () =>
                (Array.from(fixture.nativeElement.querySelectorAll('tbody tr')) as HTMLTableRowElement[])
                    .slice(2)
                    .map((row) => Array.from(row.querySelectorAll<HTMLInputElement>('jhi-points-input input')));

            /** Types the text, which the field applies when it is left, and leaves the field. */
            async function typeAndLeave(input: HTMLInputElement, text: string) {
                typeIntoInputNumber(input, text);
                input.dispatchEvent(new Event('focusout', { bubbles: true }));
                await settle();
            }

            it('recomputes the points of all grade steps when the typed max points change', async () => {
                await renderWithMaxPoints(GradingViewMode.DETAILED);
                const maxPointsInput = fixture.nativeElement.querySelector(
                    'jhi-points-input input[aria-label="artemisApp.gradingSystem.info.maxPoints.title"]',
                ) as HTMLInputElement;
                expect(maxPointsInput.value).toBe('100');
                expect(stepRowPointsInputs()[1].map((input) => input.value)).toEqual(['40', '80']);

                typeIntoInputNumber(maxPointsInput, '50');
                await settle();

                expect(comp.maxPoints()).toBe(50);
                expect(comp.gradeStepsModel().gradeSteps.map((gradeStep) => [gradeStep.lowerBoundPoints, gradeStep.upperBoundPoints])).toEqual([
                    [0, 20],
                    [20, 40],
                    [40, 50],
                ]);
                expect(stepRowPointsInputs()[1].map((input) => input.value)).toEqual(['20', '40']);
            });

            it('takes a typed fractional lower and upper points bound and derives the percentage', async () => {
                await renderWithMaxPoints(GradingViewMode.DETAILED);
                const [lowerInput, upperInput] = stepRowPointsInputs()[1];

                await typeAndLeave(lowerInput, '12,5');
                await typeAndLeave(upperInput, '37.25');

                const gradeStep = comp.gradeStepsModel().gradeSteps[1];
                expect(gradeStep.lowerBoundPoints).toBe(12.5);
                expect(gradeStep.lowerBoundPercentage).toBe(12.5);
                expect(gradeStep.upperBoundPoints).toBe(37.25);
                expect(gradeStep.upperBoundPercentage).toBe(37.25);
            });

            it('treats an emptied points bound as missing', async () => {
                await renderWithMaxPoints(GradingViewMode.DETAILED);

                await typeAndLeave(stepRowPointsInputs()[1][0], '');

                expect(comp.gradeStepsModel().gradeSteps[1].lowerBoundPoints).toBeUndefined();
            });

            it('disables the points bounds while no max points are set', async () => {
                fixture.detectChanges();
                comp.gradeStepsModel.update((model) => ({ ...model, gradeSteps: deepClone(gradeSteps) }));
                comp.setViewMode(GradingViewMode.DETAILED);
                await settle();

                expect(stepRowPointsInputs().flat().length).toBe(6);
                expect(
                    stepRowPointsInputs()
                        .flat()
                        .every((input) => input.disabled),
                ).toBe(true);
            });

            it('takes a typed points interval and moves the upper bound', async () => {
                await renderWithMaxPoints(GradingViewMode.INTERVAL, GradeEditMode.POINTS);
                const intervalInput = stepRowPointsInputs()[0][0];
                expect(intervalInput.value).toBe('40');

                await typeAndLeave(intervalInput, '30.5');

                expect(comp.gradeStepsModel().gradeSteps[0].upperBoundPoints).toBe(30.5);
                expect(intervalInput.value).toBe('30.5');
            });

            it('keeps the points interval when it is left unchanged', async () => {
                await renderWithMaxPoints(GradingViewMode.INTERVAL, GradeEditMode.POINTS);
                const modelBefore = comp.gradeStepsModel();
                const intervalInput = stepRowPointsInputs()[0][0];

                intervalInput.focus();
                intervalInput.dispatchEvent(new Event('focusout', { bubbles: true }));
                await settle();

                expect(comp.gradeStepsModel()).toBe(modelBefore);
            });
        });

        it('announces the selected grading view through native buttons', async () => {
            fixture.detectChanges();
            await fixture.whenStable();
            fixture.detectChanges();
            const [interval, detailed] = fixture.nativeElement.querySelectorAll('[data-testid="grading-view-mode"] button') as NodeListOf<HTMLButtonElement>;
            expect(interval.type).toBe('button');
            expect(detailed.type).toBe('button');
            expect(interval.getAttribute('aria-pressed')).toBe('true');
            expect(detailed.getAttribute('aria-pressed')).toBe('false');
            detailed.click();
            fixture.detectChanges();
            await fixture.whenStable();
            expect(comp.viewMode()).toBe(GradingViewMode.DETAILED);
            expect(interval.getAttribute('aria-pressed')).toBe('false');
            expect(detailed.getAttribute('aria-pressed')).toBe('true');
            interval.click();
            fixture.detectChanges();
            await fixture.whenStable();
            expect(comp.viewMode()).toBe(GradingViewMode.INTERVAL);
            expect(interval.getAttribute('aria-pressed')).toBe('true');
            expect(detailed.getAttribute('aria-pressed')).toBe('false');
        });

        it('should switch view mode', () => {
            expect(comp.viewMode()).toBe(GradingViewMode.INTERVAL);
            comp.setViewMode(GradingViewMode.DETAILED);
            expect(comp.viewMode()).toBe(GradingViewMode.DETAILED);
            comp.setViewMode(GradingViewMode.INTERVAL);
            expect(comp.viewMode()).toBe(GradingViewMode.INTERVAL);
        });

        it('should have interval mode picker options', () => {
            expect(comp.intervalModePickerOptions).toHaveLength(2);
            expect(comp.intervalModePickerOptions[0].value).toBe(GradeEditMode.PERCENTAGE);
            expect(comp.intervalModePickerOptions[1].value).toBe(GradeEditMode.POINTS);
        });
    });

    describe('with exam context', () => {
        const route = {
            params: of({ courseId: 456, examId: 789 } as Params),
        } as ActivatedRoute;

        beforeEach(() => {
            return TestBed.configureTestingModule({
                imports: [GradingComponent],
                providers: [
                    { provide: ActivatedRoute, useValue: route },
                    { provide: TranslateService, useClass: MockTranslateService },
                    {
                        provide: GradingService,
                        useValue: {
                            sortGradeSteps: vi.fn().mockReturnValue([]),
                        },
                    },
                    { provide: GradingScaleApi, useValue: { getGradingScaleForExam: vi.fn().mockReturnValue(of(toGradingScaleResponse(mockGradingScale))) } },
                    {
                        provide: CourseManagementService,
                        useValue: {
                            findForInstructor: vi.fn(),
                        },
                    },
                    {
                        provide: ExamManagementService,
                        useValue: {
                            find: vi.fn().mockReturnValue(of({ id: 789 } as Exam)),
                        },
                    },
                ],
            })
                .overrideComponent(GradingComponent, {
                    remove: {
                        imports: [
                            DocumentationButtonComponent,
                            GradingInfoModalComponent,
                            FaIconComponent,
                            TranslateDirective,
                            ArtemisTranslatePipe,
                            HelpIconComponent,
                            GradingPresentationsComponent,
                            ModePickerComponent,
                            GradeStepBoundsPipe,
                            SafeHtmlPipe,
                            DeleteButtonDirective,
                        ],
                    },
                    add: {
                        imports: [
                            MockComponent(DocumentationButtonComponent),
                            MockComponent(GradingInfoModalComponent),
                            MockComponent(FaIconComponent),
                            MockDirective(TranslateDirective),
                            MockPipe(ArtemisTranslatePipe, (key: string) => key),
                            MockComponent(HelpIconComponent),
                            MockComponent(GradingPresentationsComponent),
                            MockComponent(ModePickerComponent),
                            MockPipe(GradeStepBoundsPipe),
                            MockPipe(SafeHtmlPipe),
                            MockDirective(DeleteButtonDirective),
                        ],
                    },
                })
                .compileComponents()
                .then(() => {
                    fixture = TestBed.createComponent(GradingComponent);
                    comp = fixture.componentInstance;
                });
        });

        it('should initialize with exam context', () => {
            fixture.detectChanges();

            expect(comp).toBeTruthy();
            expect(comp.courseId).toBe(456);
            expect(comp.examId).toBe(789);
            expect(comp.isExam()).toBe(true);
        });
    });

    describe('detailed view mode functionality', () => {
        beforeEach(() => setupComponent(true));

        afterEach(() => {
            vi.restoreAllMocks();
        });

        it('should handle find response for exam', () => {
            const findGradingScaleForExamStub = vi.spyOn(gradingScaleApi, 'getGradingScaleForExam').mockReturnValue(of(toGradingScaleResponse(comp.gradingScale)));
            const findExamStub = vi.spyOn(examService, 'find').mockReturnValue(of(exam));

            fixture.changeDetectorRef.detectChanges();

            expect(comp.isExam()).toBe(true);
            expect(findGradingScaleForExamStub).toHaveBeenNthCalledWith(1, courseId, examId);
            expect(findGradingScaleForExamStub).toHaveBeenCalledTimes(1);
            expect(findExamStub).toHaveBeenCalledTimes(1);
            expect(comp.exam()).toStrictEqual(exam);
            expect(comp.maxPoints()).toBe(exam.examMaxPoints);
        });

        it('should handle find response for exam and not find a grading scale', () => {
            const findGradingScaleForExamAndReturnNotFoundStub = vi.spyOn(gradingScaleApi, 'getGradingScaleForExam').mockReturnValue(of(null as unknown as GradingScaleResponse));

            fixture.changeDetectorRef.detectChanges();

            expect(findGradingScaleForExamAndReturnNotFoundStub).toHaveBeenNthCalledWith(1, courseId, examId);
            expect(findGradingScaleForExamAndReturnNotFoundStub).toHaveBeenCalledTimes(1);
        });

        it('should generate default grading scale', () => {
            comp.generateDefaultGradingScale();

            expect(comp.gradingScale.gradeType).toStrictEqual(GradeType.GRADE);
            expect(comp.firstPassingGrade()).toBe('4.0');
            expect(comp.lowerBoundInclusivity).toBe(true);
            expect(comp.gradingScale.gradeSteps).toHaveLength(13);
            comp.gradingScale.gradeSteps.forEach((gradeStep) => {
                expect(gradeStep.id).toBeUndefined();
                expect(gradeStep.gradeName).toBeDefined();
                expect(gradeStep.lowerBoundInclusive).toBe(true);
                expect(gradeStep.lowerBoundPercentage).toBeGreaterThanOrEqual(0);
                expect(gradeStep.lowerBoundPercentage).toBeLessThan(101);
                expect(gradeStep.upperBoundPercentage).toBeGreaterThanOrEqual(0);
                expect(gradeStep.upperBoundPercentage).toBeLessThan(101);
                expect(gradeStep.lowerBoundPercentage).toBeLessThanOrEqual(gradeStep.upperBoundPercentage);
                if (gradeStep.upperBoundPercentage === 100) {
                    expect(gradeStep.upperBoundInclusive).toBe(true);
                } else {
                    expect(gradeStep.upperBoundInclusive).toBe(false);
                }
                if (gradeStep.lowerBoundPercentage >= 50) {
                    expect(gradeStep.isPassingGrade).toBe(true);
                }
            });
        });

        it('should delete grade step in detailed mode', () => {
            comp.setViewMode(GradingViewMode.DETAILED);
            comp.deleteGradeStep(1);

            expect(comp.gradingScale.gradeSteps).toHaveLength(2);
            expect(comp.gradingScale.gradeSteps).not.toContainEqual(expect.objectContaining({ gradeName: 'Pass' }));
        });

        it('should create grade step in detailed mode', () => {
            comp.setViewMode(GradingViewMode.DETAILED);
            comp.lowerBoundInclusivity = true;

            comp.createGradeStep();

            expect(comp.gradingScale.gradeSteps).toHaveLength(4);
            expect(comp.gradingScale.gradeSteps[3].id).toBeUndefined();
            expect(comp.gradingScale.gradeSteps[3].gradeName).toBe('');
            expect(comp.gradingScale.gradeSteps[3].lowerBoundPercentage).toBe(100);
            expect(comp.gradingScale.gradeSteps[3].upperBoundPercentage).toBe(100);
            expect(comp.gradingScale.gradeSteps[3].isPassingGrade).toBe(true);
            expect(comp.gradingScale.gradeSteps[3].lowerBoundInclusive).toBe(true);
            expect(comp.gradingScale.gradeSteps[3].upperBoundInclusive).toBe(false);
        });

        it('should delete grade names correctly', () => {
            comp.deleteGradeNames();

            comp.gradingScale.gradeSteps.forEach((gradeStep) => {
                expect(gradeStep.gradeName).toBe('');
            });
        });

        it('should filter grade steps with empty names correctly', () => {
            patchStep(0, { gradeName: '' });
            patchStep(2, { gradeName: '' });

            const filteredGradeSteps = comp.gradeStepsWithNonemptyNames();

            expect(filteredGradeSteps).toHaveLength(1);
            expect(filteredGradeSteps[0].gradeName).toBe('Pass');
        });

        it('should set passing Grades correctly', () => {
            comp.firstPassingGrade.set('Fail');

            comp.setPassingGrades(comp.gradingScale.gradeSteps);

            comp.gradingScale.gradeSteps.forEach((gradeStep) => {
                expect(gradeStep.isPassingGrade).toBe(true);
            });

            comp.firstPassingGrade.set('');

            comp.setPassingGrades(comp.gradingScale.gradeSteps);

            comp.gradingScale.gradeSteps.forEach((gradeStep) => {
                expect(gradeStep.isPassingGrade).toBe(false);
            });
        });

        it('should determine first passing grade correctly', () => {
            comp.determineFirstPassingGrade();

            expect(comp.firstPassingGrade()).toBe('Pass');
        });

        it('should set inclusivity correctly in detailed mode', () => {
            comp.setViewMode(GradingViewMode.DETAILED);
            comp.lowerBoundInclusivity = false;

            comp.setInclusivity();

            comp.gradingScale.gradeSteps.forEach((gradeStep) => {
                expect(gradeStep.upperBoundInclusive).toBe(true);
                if (gradeStep.lowerBoundPercentage === 0) {
                    expect(gradeStep.lowerBoundInclusive).toBe(true);
                } else {
                    expect(gradeStep.lowerBoundInclusive).toBe(false);
                }
            });
        });

        it('preserves the upper-inclusive boundary when saving a two-step scale again', () => {
            comp.gradeStepsModel.update((model) => ({
                ...model,
                gradeSteps: [
                    { ...gradeStep1, id: 1, lowerBoundPercentage: 0, upperBoundPercentage: 50, lowerBoundInclusive: true, upperBoundInclusive: true },
                    { ...gradeStep2, id: 2, lowerBoundPercentage: 50, lowerBoundInclusive: false, upperBoundInclusive: true },
                ],
            }));
            comp.setBoundInclusivity();
            expect(comp.lowerBoundInclusivity).toBe(false);
            comp.setInclusivity();
            expect(comp.gradingScale.gradeSteps[0].upperBoundInclusive).toBe(true);
            expect(comp.gradingScale.gradeSteps[1].lowerBoundInclusive).toBe(false);
        });

        it.each([GradingViewMode.INTERVAL, GradingViewMode.DETAILED])('keeps 50 in Pass and 100 out of overflow on save in mode %s', (mode) => {
            comp.viewMode.set(mode);
            comp.isExam.set(true);
            comp.exam.set(exam);
            const scale = comp.gradingScale;
            scale.gradeSteps = [
                { ...gradeStep1, upperBoundPercentage: 50 },
                { ...gradeStep2, lowerBoundPercentage: 50, upperBoundPercentage: 100, upperBoundInclusive: true },
                { ...gradeStep4, id: 3 },
            ];
            const response = toGradingScaleResponse(scale);
            comp.handleFindResponse(response);
            const update = vi.spyOn(gradingScaleApi, 'updateGradingScaleForExam').mockReturnValue(of(response));

            expect(comp.lowerBoundInclusivity).toBe(true);
            comp.save();
            const [fail, pass, overflow] = update.mock.calls[0][2].gradeSteps!;
            expect(fail.upperBoundInclusive).toBe(false);
            expect(pass.lowerBoundInclusive).toBe(true);
            expect(pass.upperBoundInclusive).toBe(true);
            expect(overflow.lowerBoundInclusive).toBe(false);
        });

        it.each([GradingViewMode.INTERVAL, GradingViewMode.DETAILED])('preserves mixed bonus boundaries until the instructor changes the mode in %s', (mode) => {
            comp.viewMode.set(mode);
            comp.isExam.set(false);
            comp.course.set(course);
            const scale = comp.gradingScale;
            scale.gradeType = GradeType.BONUS;
            scale.gradeSteps = [
                { ...gradeStep1, gradeName: '0', upperBoundPercentage: 30 },
                { ...gradeStep2, gradeName: '10', lowerBoundPercentage: 30, upperBoundPercentage: 70, upperBoundInclusive: true },
                { ...gradeStep4, gradeName: '20', lowerBoundPercentage: 70, upperBoundPercentage: 140 },
            ];
            const response = toGradingScaleResponse(scale);
            comp.handleFindResponse(response);
            const update = vi.spyOn(gradingScaleApi, 'updateGradingScaleForCourse').mockReturnValue(of(response));
            comp.save();
            const bounds = (call: number) => update.mock.calls[call][1].gradeSteps!.map((step) => [step.lowerBoundInclusive, step.upperBoundInclusive]);
            expect(bounds(0)).toEqual([
                [true, false],
                [true, true],
                [false, true],
            ]);

            comp.lowerBoundInclusivity = false;
            comp.setInclusivity();
            comp.save();
            expect(bounds(1)).toEqual([
                [true, true],
                [false, true],
                [false, true],
            ]);
        });

        it('should determine lower bound inclusivity correctly', () => {
            comp.setBoundInclusivity();

            expect(comp.lowerBoundInclusivity).toBe(true);
        });

        it('should not delete non-existing grading scale', () => {
            comp.existingGradingScale.set(false);
            const gradingSystemDeleteForCourseSpy = vi.spyOn(TestBed.inject(GradingScaleApi), 'deleteGradingScaleForCourse');
            const gradingSystemDeleteForExamSpy = vi.spyOn(TestBed.inject(GradingScaleApi), 'deleteGradingScaleForExam');

            comp.delete();

            expect(gradingSystemDeleteForCourseSpy).not.toHaveBeenCalled();
            expect(gradingSystemDeleteForExamSpy).not.toHaveBeenCalled();
        });

        it.each([
            ['course', false, `/api/assessment/courses/${courseId}/grading-scale`],
            ['exam', true, `/api/assessment/courses/${courseId}/exams/2/grading-scale`],
        ])('should delete the grading scale of the %s', (_scope, isExam, url) => {
            comp.existingGradingScale.set(true);
            comp.isExam.set(isExam);
            comp.courseId = courseId;
            comp.examId = 2;

            comp.delete();

            const request = TestBed.inject(HttpTestingController).expectOne({ method: 'DELETE', url });
            expect(comp.existingGradingScale()).toBe(true);
            request.flush(null);
            expect(comp.existingGradingScale()).toBe(false);
        });

        it('should create grading scale correctly for course', () => {
            comp.existingGradingScale.set(false);
            comp.isExam.set(false);
            comp.course.set(course);
            comp.gradeStepsModel.update((model) => ({ ...model, gradeType: GradeType.BONUS }));
            const gradingSystemCreateForCourseMock = vi.spyOn(gradingScaleApi, 'createGradingScaleForCourse').mockReturnValue(of(toGradingScaleResponse(comp.gradingScale)));

            comp.save();

            expect(gradingSystemCreateForCourseMock).toHaveBeenNthCalledWith(1, comp.courseId, toGradingScaleUpdate(comp.gradingScale));
            expect(gradingSystemCreateForCourseMock).toHaveBeenCalledTimes(1);
            expect(comp.existingGradingScale()).toBe(true);
        });

        it('should not save when the max points exceed the limit', () => {
            comp.existingGradingScale.set(false);
            comp.isExam.set(false);
            comp.course.set(course);
            comp.maxPoints.set(10000);
            const createSpy = vi.spyOn(gradingScaleApi, 'createGradingScaleForCourse');

            comp.save();

            expect(comp.maxPointsReason()).toBeDefined();
            expect(createSpy).not.toHaveBeenCalled();
        });

        it('should allow saving when the max points are exactly at the limit', () => {
            comp.existingGradingScale.set(false);
            comp.isExam.set(false);
            comp.course.set(course);
            comp.maxPoints.set(9999);
            comp.gradeStepsModel.update((model) => ({ ...model, gradeType: GradeType.BONUS }));
            const createSpy = vi.spyOn(gradingScaleApi, 'createGradingScaleForCourse').mockReturnValue(of(toGradingScaleResponse(comp.gradingScale)));

            comp.save();

            expect(comp.maxPointsReason()).toBeUndefined();
            expect(createSpy).toHaveBeenCalledTimes(1);
        });

        it('should reject presentation values above the limit and accept the boundary', () => {
            comp.course.set(course);
            comp.presentationsConfig.set({ presentationType: PresentationType.GRADED, presentationsNumber: 101, presentationsWeight: 50 });
            expect(comp.presentationsReason()).toBeDefined();

            comp.presentationsConfig.set({ presentationType: PresentationType.GRADED, presentationsNumber: 100, presentationsWeight: 50 });
            expect(comp.presentationsReason()).toBeUndefined();

            const basicCourse = new Course();
            basicCourse.presentationScore = 101;
            comp.course.set(basicCourse);
            comp.presentationsConfig.set({ presentationType: PresentationType.BASIC });
            expect(comp.presentationsReason()).toBeDefined();
        });

        it('should reject a decimal max points value', () => {
            comp.course.set(course);
            comp.maxPoints.set(10.5);
            expect(comp.maxPointsReason()).toBeDefined();
        });

        it('should reject a max points value below 1 with the too-low message', () => {
            comp.course.set(course);
            comp.maxPoints.set(0);
            expect(comp.maxPointsReason()?.translateKey).toBe('artemisApp.gradingSystem.error.maxPointsTooLow');
        });

        it('should reject a decimal basic presentation score', () => {
            const basicCourse = new Course();
            basicCourse.presentationScore = 2.5;
            comp.course.set(basicCourse);
            comp.presentationsConfig.set({ presentationType: PresentationType.BASIC });
            expect(comp.presentationsReason()).toBeDefined();
        });

        it('should create grading scale correctly for exam', () => {
            comp.existingGradingScale.set(false);
            comp.isExam.set(true);
            comp.exam.set(exam);
            comp.gradeStepsModel.update((model) => ({ ...model, gradeType: GradeType.BONUS }));
            const gradingSystemCreateForExamMock = vi.spyOn(gradingScaleApi, 'createGradingScaleForExam').mockReturnValue(of(toGradingScaleResponse(comp.gradingScale)));

            comp.save();

            expect(gradingSystemCreateForExamMock).toHaveBeenNthCalledWith(1, comp.courseId, comp.examId, toGradingScaleUpdate(comp.gradingScale));
            expect(gradingSystemCreateForExamMock).toHaveBeenCalledTimes(1);
            expect(comp.existingGradingScale()).toBe(true);
        });

        it('should update grading scale correctly for course', () => {
            comp.existingGradingScale.set(true);
            comp.isExam.set(false);
            comp.course.set(course);
            comp.gradeStepsModel.update((model) => ({ ...model, gradeType: GradeType.BONUS }));
            const gradingSystemUpdateForCourseMock = vi.spyOn(gradingScaleApi, 'updateGradingScaleForCourse').mockReturnValue(of(toGradingScaleResponse(comp.gradingScale)));

            comp.save();

            expect(gradingSystemUpdateForCourseMock).toHaveBeenNthCalledWith(1, comp.courseId, toGradingScaleUpdate(comp.gradingScale));
            expect(gradingSystemUpdateForCourseMock).toHaveBeenCalledTimes(1);
            expect(comp.existingGradingScale()).toBe(true);
        });

        it('should update grading scale correctly for exam', () => {
            comp.existingGradingScale.set(true);
            comp.isExam.set(true);
            comp.exam.set(exam);
            comp.gradeStepsModel.update((model) => ({ ...model, gradeType: GradeType.BONUS }));
            const gradingSystemUpdateForExamMock = vi.spyOn(gradingScaleApi, 'updateGradingScaleForExam').mockReturnValue(of(toGradingScaleResponse(comp.gradingScale)));

            comp.save();

            expect(gradingSystemUpdateForExamMock).toHaveBeenNthCalledWith(1, comp.courseId, comp.examId, toGradingScaleUpdate(comp.gradingScale));
            expect(gradingSystemUpdateForExamMock).toHaveBeenCalledTimes(1);
            expect(comp.existingGradingScale()).toBe(true);
        });

        it('should not send a course presentation score with the grading scale of an exam', () => {
            comp.existingGradingScale.set(true);
            comp.isExam.set(true);
            comp.exam.set(exam);
            comp.maxPoints.set(100);
            const gradingSystemUpdateForExamMock = vi.spyOn(gradingScaleApi, 'updateGradingScaleForExam').mockReturnValue(of(toGradingScaleResponse(comp.gradingScale)));

            comp.save();

            const update = gradingSystemUpdateForExamMock.mock.calls[0][2];
            expect(update.examMaxPoints).toBe(100);
            expect(update.coursePresentationScore).toBeUndefined();
        });

        it('should handle find response correctly', () => {
            comp.handleFindResponse(toGradingScaleResponse(comp.gradingScale));

            expect(comp.firstPassingGrade()).toBe('Pass');
            expect(comp.lowerBoundInclusivity).toBe(true);
            expect(comp.existingGradingScale()).toBe(true);
        });

        it('should validate valid grading scale correctly', () => {
            expect(comp.gradingForm().valid()).toBe(true);
            expect(comp.presentationsReason()).toBeUndefined();
            expect(comp.gradeStepsReason()).toBeUndefined();
        });

        it('should validate invalid grading scale with empty grade steps correctly', () => {
            comp.gradeStepsModel.update((model) => ({ ...model, gradeSteps: [] }));

            expect(comp.gradingForm().valid()).toBe(false);
            expect(comp.gradeStepsReason()?.translateKey).toBe('artemisApp.gradingSystem.error.empty');
        });

        it('should validate invalid grading scale with negative max points', () => {
            comp.course.set(course);
            comp.maxPoints.set(-10);

            expect(comp.gradingForm().valid()).toBe(false);
            expect(comp.gradeStepsReason()?.translateKey).toBe('artemisApp.gradingSystem.error.negativeMaxPoints');
        });

        it('should validate invalid grading scale with empty grade step fields correctly', () => {
            patchStep(0, { gradeName: '' });

            expect(comp.gradingForm().valid()).toBe(false);
            expect(comp.gradeStepsReason()?.translateKey).toBe('artemisApp.gradingSystem.error.emptyFields');
        });

        it('should validate invalid grading scale with invalid percentages', () => {
            patchStep(1, { upperBoundPercentage: 40 });
            patchStep(2, { lowerBoundPercentage: 40 });

            expect(comp.gradingForm().valid()).toBe(false);
            expect(comp.gradeStepsReason()?.translateKey).toBe('artemisApp.gradingSystem.error.invalidMinMaxPercentages');
        });

        it('should validate invalid grading scale with invalid points', () => {
            comp.maxPoints.set(100);
            patchStep(0, { lowerBoundPoints: 0 });
            patchStep(0, { upperBoundPoints: -120 });
            patchStep(1, { lowerBoundPoints: 40 });
            patchStep(1, { upperBoundPoints: 80 });
            patchStep(2, { lowerBoundPoints: 80 });
            patchStep(2, { upperBoundPoints: 100 });

            expect(comp.gradingForm().valid()).toBe(false);
            expect(comp.gradeStepsReason()?.translateKey).toBe('artemisApp.gradingSystem.error.invalidMinMaxPoints');
        });

        it('should validate invalid grading scale with non-unique grade names', () => {
            comp.gradeStepsModel.update((model) => ({ ...model, gradeType: GradeType.GRADE }));
            patchStep(1, { gradeName: 'Fail' });

            expect(comp.gradingForm().valid()).toBe(false);
            expect(comp.gradeStepsReason()?.translateKey).toBe('artemisApp.gradingSystem.error.nonUniqueGradeNames');
        });

        it('should validate invalid grading scale with unset first passing grade', () => {
            comp.gradeStepsModel.update((model) => ({ ...model, gradeType: GradeType.GRADE }));
            comp.firstPassingGrade.set(undefined);

            expect(comp.gradingForm().valid()).toBe(false);
            expect(comp.gradeStepsReason()?.translateKey).toBe('artemisApp.gradingSystem.error.unsetFirstPassingGrade');
        });

        it('should validate invalid grading scale with invalid bonus points', () => {
            patchStep(0, { gradeName: '-2' });
            comp.gradeStepsModel.update((model) => ({ ...model, gradeType: GradeType.BONUS }));

            expect(comp.gradingForm().valid()).toBe(false);
            expect(comp.gradeStepsReason()?.translateKey).toBe('artemisApp.gradingSystem.error.invalidBonusPoints');
        });

        it('should validate invalid grading scale without strictly ascending bonus points', () => {
            patchStep(0, { gradeName: '0' });
            patchStep(1, { gradeName: '2' });
            patchStep(2, { gradeName: '1' });
            comp.gradeStepsModel.update((model) => ({ ...model, gradeType: GradeType.BONUS }));

            expect(comp.gradingForm().valid()).toBe(false);
            expect(comp.gradeStepsReason()?.translateKey).toBe('artemisApp.gradingSystem.error.nonStrictlyIncreasingBonusPoints');
        });

        it('should validate invalid grading scale with invalid adjacency', () => {
            const invalidGradeStep: GradeStep = {
                gradeName: 'Grade',
                isPassingGrade: false,
                lowerBoundInclusive: true,
                lowerBoundPercentage: 0,
                upperBoundInclusive: false,
                upperBoundPercentage: 30,
            };
            vi.spyOn(gradingService, 'sortGradeSteps').mockReturnValue([invalidGradeStep, gradeStep2, gradeStep3]);

            expect(comp.gradingForm().valid()).toBe(false);
            expect(comp.gradeStepsReason()?.translateKey).toBe('artemisApp.gradingSystem.error.invalidAdjacency');
        });

        it('should validate invalid grading scale with invalid first grade step', () => {
            const invalidFirstGradeStep: GradeStep = {
                gradeName: 'Name',
                isPassingGrade: false,
                lowerBoundInclusive: true,
                lowerBoundPercentage: 20,
                upperBoundInclusive: false,
                upperBoundPercentage: 40,
            };
            vi.spyOn(gradingService, 'sortGradeSteps').mockReturnValue([invalidFirstGradeStep, gradeStep2, gradeStep3]);
            patchStep(0, { lowerBoundPercentage: 10 });

            expect(comp.gradingForm().valid()).toBe(false);
            expect(comp.gradeStepsReason()?.translateKey).toBe('artemisApp.gradingSystem.error.invalidFirstAndLastStep');
        });

        it('should validate grading scale with basic presentations and invalid presentationScore', () => {
            comp.presentationsConfig.set({ presentationType: PresentationType.BASIC });
            comp.course.set({ presentationScore: 0 } as Course);

            expect(comp.presentationsReason()?.translateKey).toBe('artemisApp.gradingSystem.error.invalidPresentationsNumber');
        });

        it('should validate grading scale with graded presentations and invalid presentationsWeight', () => {
            comp.presentationsConfig.set({ presentationType: PresentationType.GRADED, presentationsNumber: 2, presentationsWeight: 128 });

            expect(comp.presentationsReason()?.translateKey).toBe('artemisApp.gradingSystem.error.invalidPresentationsWeight');
        });

        it('should validate grading scale with graded presentations and invalid presentationsNumber', () => {
            comp.presentationsConfig.set({ presentationType: PresentationType.GRADED, presentationsNumber: 0, presentationsWeight: 20 });

            expect(comp.presentationsReason()?.translateKey).toBe('artemisApp.gradingSystem.error.invalidPresentationsNumber');
        });

        it('should name what keeps the grading key from being saved in the order of the page', () => {
            comp.maxPoints.set(10.5);
            comp.presentationsConfig.set({ presentationType: PresentationType.GRADED, presentationsNumber: 2, presentationsWeight: 128 });
            comp.gradeStepsModel.update((model) => ({ ...model, gradeSteps: [] }));

            expect(comp['invalidReasons']().map((reason) => reason.translateKey)).toEqual([
                'artemisApp.gradingSystem.error.maxPointsWholeNumber',
                'artemisApp.gradingSystem.error.invalidPresentationsWeight',
                'artemisApp.gradingSystem.error.empty',
            ]);
            expect(comp['invalidReasons']()[0].field?.elementId).toBe('grading-max-points');
            expect(comp['sections']().map((section) => section.valid)).toEqual([false, false]);
        });

        it('should lead to the first passing grade when it is missing', () => {
            comp.firstPassingGrade.set(undefined);

            expect(comp['invalidReasons']().map((reason) => reason.field?.elementId)).toEqual(['grading-first-passing-grade']);
        });

        it('should go back to the course or the exam on cancel', () => {
            const navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
            comp.isExam.set(false);
            comp['cancel']();
            expect(navigateSpy).toHaveBeenLastCalledWith(['/course-management', comp.courseId]);

            comp.isExam.set(true);
            comp['cancel']();
            expect(navigateSpy).toHaveBeenLastCalledWith(['/course-management', comp.courseId, 'exams', comp.examId]);
        });

        it('should detect that max points are valid', () => {
            comp.maxPoints.set(100);

            expect(comp.maxPointsValid()).toBe(true);
        });

        it('should set points correctly', () => {
            const testGradeStep = deepClone(gradeStep1);
            testGradeStep.lowerBoundPoints = undefined;

            comp.setPoints(testGradeStep, true);

            expect(testGradeStep.lowerBoundPoints).toBeUndefined();

            comp.maxPoints.set(100);

            comp.setPoints(testGradeStep, true);

            expect(testGradeStep.lowerBoundPoints).toBe(0);

            comp.setPoints(testGradeStep, false);

            expect(testGradeStep.upperBoundPoints).toBe(40);
        });

        it('should set percentages correctly', () => {
            comp.maxPoints.set(100);
            const testGradeStep = deepClone(gradeStep2);
            testGradeStep.lowerBoundPoints = 40;
            testGradeStep.upperBoundPoints = 80;

            comp.setPercentage(testGradeStep, true);
            comp.setPercentage(testGradeStep, false);

            expect(testGradeStep.lowerBoundPercentage).toBe(40);
            expect(testGradeStep.upperBoundPercentage).toBe(80);
        });

        it('should set all grade step points correctly', () => {
            comp.maxPoints.set(100);

            comp.onChangeMaxPoints(100);

            expect(comp.gradingScale.gradeSteps[0].lowerBoundPoints).toBe(0);
            expect(comp.gradingScale.gradeSteps[0].upperBoundPoints).toBe(40);
            expect(comp.gradingScale.gradeSteps[1].lowerBoundPoints).toBe(40);
            expect(comp.gradingScale.gradeSteps[1].upperBoundPoints).toBe(80);
            expect(comp.gradingScale.gradeSteps[2].lowerBoundPoints).toBe(80);
            expect(comp.gradingScale.gradeSteps[2].upperBoundPoints).toBe(100);

            comp.onChangeMaxPoints(-10);

            expect(comp.gradingScale.gradeSteps[0].lowerBoundPoints).toBeUndefined();
            expect(comp.gradingScale.gradeSteps[0].upperBoundPoints).toBeUndefined();
            expect(comp.gradingScale.gradeSteps[1].lowerBoundPoints).toBeUndefined();
            expect(comp.gradingScale.gradeSteps[1].upperBoundPoints).toBeUndefined();
            expect(comp.gradingScale.gradeSteps[2].lowerBoundPoints).toBeUndefined();
            expect(comp.gradingScale.gradeSteps[2].upperBoundPoints).toBeUndefined();
        });

        const csvColumnsGrade = 'gradeName,lowerBoundPercentage,upperBoundPercentage,isPassingGrade';

        it('should read no grade steps from csv file without data', async () => {
            const event = { target: { files: [csvColumnsGrade] } } as unknown as Event;
            await comp.onCSVFileSelect(event);

            expect(comp.gradingScale.gradeSteps).toHaveLength(0);
        });

        it('should read grade steps from csv file', async () => {
            const csvData = `gradeName,lowerBoundPercentage,upperBoundPercentage,isPassingGrade\n4.0,0,50,FALSE\n3.0,50,100,TRUE`;
            const blob = new Blob([csvData], { type: 'text/csv' });
            const event = { target: { files: [new File([blob], 'test.csv')] } } as unknown as Event;

            await comp.onCSVFileSelect(event);

            expect(comp.gradingScale.gradeSteps).toHaveLength(2);
            expect(comp.gradingScale.gradeType).toBe(GradeType.GRADE);
        });

        it('should read bonus steps from csv file', async () => {
            const csvData = `bonusPoints,lowerBoundPercentage,upperBoundPercentage\n0,0,50\n1,50,100`;
            const blob = new Blob([csvData], { type: 'text/csv' });
            const event = { target: { files: [new File([blob], 'test.csv')] } } as unknown as Event;

            await comp.onCSVFileSelect(event);

            expect(comp.gradingScale.gradeSteps).toHaveLength(2);
            expect(comp.gradingScale.gradeType).toBe(GradeType.BONUS);
        });

        it('should export grading steps to csv', () => {
            comp.gradeStepsModel.update((model) => ({ ...model, gradeType: GradeType.GRADE }));
            comp.gradeStepsModel.update((model) => ({ ...model, gradeSteps: deepClone(gradeSteps) }));

            comp.exportGradingStepsToCsv();

            expect(downloadCsv).toHaveBeenCalled();
        });

        it('should convert grade step to csv row for GRADE type', () => {
            comp.gradeStepsModel.update((model) => ({ ...model, gradeType: GradeType.GRADE }));
            const row = comp.convertToCsvRow(gradeStep1);

            expect(row.gradeName).toBe('Fail');
            expect(row.lowerBoundPercentage).toBe(0);
            expect(row.upperBoundPercentage).toBe(40);
            expect(row.isPassingGrade).toBe(false);
        });

        it('should convert grade step to csv row for BONUS type', () => {
            comp.gradeStepsModel.update((model) => ({ ...model, gradeType: GradeType.BONUS }));
            const bonusStep = { ...gradeStep1, gradeName: '0' };
            const row = comp.convertToCsvRow(bonusStep);

            expect(row.bonusPoints).toBe('0');
            expect(row.lowerBoundPercentage).toBe(0);
            expect(row.upperBoundPercentage).toBe(40);
            expect(row.isPassingGrade).toBeUndefined();
        });
    });

    describe('interval view mode functionality', () => {
        beforeEach(() => setupComponent(true));

        afterEach(() => {
            vi.restoreAllMocks();
        });

        function validateGradeStepBounds(actualGradeStepRow: GradeStep, percentageLowerBound: number, percentageUpperBound: number, maxPoints: number) {
            expect(actualGradeStepRow.lowerBoundPercentage).toBe(percentageLowerBound);
            expect(actualGradeStepRow.upperBoundPercentage).toBe(percentageUpperBound);

            const multiplier = maxPoints / 100;
            expect(actualGradeStepRow.lowerBoundPoints).toBe(percentageLowerBound * multiplier);
            expect(actualGradeStepRow.upperBoundPoints).toBe(percentageUpperBound * multiplier);
        }

        it('should generate default grading scale with max points set', () => {
            const maxPoints = 200;
            comp.maxPoints.set(maxPoints);
            comp.onChangeMaxPoints(maxPoints);

            comp.generateDefaultGradingScale();

            comp.gradingScale.gradeSteps.forEach((gradeStep) => {
                expect(comp.getPointsInterval(gradeStep)).toBe(gradeStep.upperBoundPoints! - gradeStep.lowerBoundPoints!);
            });
        });

        it('should delete grade step in interval mode', () => {
            comp.setViewMode(GradingViewMode.INTERVAL);
            comp.gradeStepsModel.update((model) => ({ ...model, gradeSteps: deepClone(intervalGradeSteps) }));
            const maxPoints = 200;
            comp.maxPoints.set(maxPoints);
            comp.onChangeMaxPoints(maxPoints);

            comp.deleteGradeStep(1);

            expect(comp.gradingScale.gradeSteps).toHaveLength(3);

            validateGradeStepBounds(comp.gradingScale.gradeSteps[0], 0, 40, maxPoints);
            validateGradeStepBounds(comp.gradingScale.gradeSteps[1], 40, 75, maxPoints);
            validateGradeStepBounds(comp.gradingScale.gradeSteps[2], 75, 175, maxPoints);
        });

        it('should create grade step in interval mode', () => {
            comp.setViewMode(GradingViewMode.INTERVAL);
            comp.gradeStepsModel.update((model) => ({ ...model, gradeSteps: deepClone(intervalGradeSteps) }));
            comp.lowerBoundInclusivity = true;

            comp.createGradeStep();

            expect(comp.gradingScale.gradeSteps).toHaveLength(5);

            const newGradeStep = comp.gradingScale.gradeSteps[3];
            expect(newGradeStep.id).toBeUndefined();
            expect(newGradeStep.gradeName).toBe('');
            expect(newGradeStep.lowerBoundPercentage).toBe(100);
            expect(newGradeStep.upperBoundPercentage).toBe(100);
            expect(newGradeStep.isPassingGrade).toBe(true);
            expect(newGradeStep.lowerBoundInclusive).toBe(true);
            expect(newGradeStep.upperBoundInclusive).toBe(false);

            expect(comp.getPercentageInterval(newGradeStep)).toBe(0);
        });

        it('should set all grade step percentage intervals correctly', () => {
            comp.gradeStepsModel.update((model) => ({ ...model, gradeSteps: deepClone(intervalGradeSteps) }));

            expect(comp.getPercentageInterval(comp.gradingScale.gradeSteps[0])).toBe(40);
            expect(comp.getPercentageInterval(comp.gradingScale.gradeSteps[1])).toBe(25);
            expect(comp.getPercentageInterval(comp.gradingScale.gradeSteps[2])).toBe(35);
            expect(comp.getPercentageInterval(comp.gradingScale.gradeSteps[3])).toBe(100);
        });

        it('should set all grade step point intervals correctly', () => {
            comp.gradeStepsModel.update((model) => ({ ...model, gradeSteps: deepClone(intervalGradeSteps) }));

            expect(comp.getPointsInterval(comp.gradingScale.gradeSteps[0])).toBeUndefined();
            expect(comp.getPointsInterval(comp.gradingScale.gradeSteps[1])).toBeUndefined();
            expect(comp.getPointsInterval(comp.gradingScale.gradeSteps[2])).toBeUndefined();
            expect(comp.getPointsInterval(comp.gradingScale.gradeSteps[3])).toBeUndefined();

            const multiplier = 2;
            const maxPoints = multiplier * 100;
            comp.maxPoints.set(maxPoints);
            comp.onChangeMaxPoints(maxPoints);

            expect(comp.getPointsInterval(comp.gradingScale.gradeSteps[0])).toBe(40 * multiplier);
            expect(comp.getPointsInterval(comp.gradingScale.gradeSteps[1])).toBe(25 * multiplier);
            expect(comp.getPointsInterval(comp.gradingScale.gradeSteps[2])).toBe(35 * multiplier);
            expect(comp.getPointsInterval(comp.gradingScale.gradeSteps[3])).toBe(100 * multiplier);

            const negativeMaxPoints = -10;
            comp.maxPoints.set(negativeMaxPoints);
            comp.onChangeMaxPoints(negativeMaxPoints);

            expect(comp.getPointsInterval(comp.gradingScale.gradeSteps[0])).toBeUndefined();
            expect(comp.getPointsInterval(comp.gradingScale.gradeSteps[1])).toBeUndefined();
            expect(comp.getPointsInterval(comp.gradingScale.gradeSteps[2])).toBeUndefined();
            expect(comp.getPointsInterval(comp.gradingScale.gradeSteps[3])).toBeUndefined();
        });

        it('should cascade percentage interval increase', () => {
            comp.gradeStepsModel.update((model) => ({ ...model, gradeSteps: deepClone(intervalGradeSteps) }));
            const multiplier = 2;
            const maxPoints = multiplier * 100;
            comp.maxPoints.set(maxPoints);
            comp.onChangeMaxPoints(maxPoints);

            comp.setPercentageInterval(1, 50);

            expect(comp.getPercentageInterval(comp.gradingScale.gradeSteps[0])).toBe(40);
            expect(comp.getPercentageInterval(comp.gradingScale.gradeSteps[1])).toBe(50);
            expect(comp.getPercentageInterval(comp.gradingScale.gradeSteps[2])).toBe(35);
            expect(comp.getPercentageInterval(comp.gradingScale.gradeSteps[3])).toBe(100);

            expect(comp.getPointsInterval(comp.gradingScale.gradeSteps[0])).toBe(40 * multiplier);
            expect(comp.getPointsInterval(comp.gradingScale.gradeSteps[1])).toBe(50 * multiplier);
            expect(comp.getPointsInterval(comp.gradingScale.gradeSteps[2])).toBe(35 * multiplier);
            expect(comp.getPointsInterval(comp.gradingScale.gradeSteps[3])).toBe(100 * multiplier);

            validateGradeStepBounds(comp.gradingScale.gradeSteps[0], 0, 40, maxPoints);
            validateGradeStepBounds(comp.gradingScale.gradeSteps[1], 40, 90, maxPoints);
            validateGradeStepBounds(comp.gradingScale.gradeSteps[2], 90, 125, maxPoints);
            validateGradeStepBounds(comp.gradingScale.gradeSteps[3], 125, 225, maxPoints);
        });

        it('should cascade percentage interval decrease', () => {
            comp.gradeStepsModel.update((model) => ({ ...model, gradeSteps: deepClone(intervalGradeSteps) }));
            const multiplier = 2;
            const maxPoints = multiplier * 100;
            comp.maxPoints.set(maxPoints);
            comp.onChangeMaxPoints(maxPoints);

            comp.setPercentageInterval(1, 10);

            expect(comp.getPercentageInterval(comp.gradingScale.gradeSteps[0])).toBe(40);
            expect(comp.getPercentageInterval(comp.gradingScale.gradeSteps[1])).toBe(10);
            expect(comp.getPercentageInterval(comp.gradingScale.gradeSteps[2])).toBe(35);
            expect(comp.getPercentageInterval(comp.gradingScale.gradeSteps[3])).toBe(100);

            validateGradeStepBounds(comp.gradingScale.gradeSteps[0], 0, 40, maxPoints);
            validateGradeStepBounds(comp.gradingScale.gradeSteps[1], 40, 50, maxPoints);
            validateGradeStepBounds(comp.gradingScale.gradeSteps[2], 50, 85, maxPoints);
            validateGradeStepBounds(comp.gradingScale.gradeSteps[3], 85, 185, maxPoints);
        });

        it('should round percentage intervals to one decimal place', () => {
            comp.generateDefaultGradingScale();

            comp.setPercentageInterval(11, 1.34);

            expect(comp.getPercentageInterval(comp.gradingScale.gradeSteps[11])).toBe(1.3);
        });

        it('should expand the sticky grade step to 100 percent when a percentage interval decreases', () => {
            const maxPoints = 120;
            comp.maxPoints.set(maxPoints);
            comp.generateDefaultGradingScale();

            comp.setPercentageInterval(11, 4);

            const stickyGradeStep = comp.gradingScale.gradeSteps.last()!;
            validateGradeStepBounds(stickyGradeStep, 94, 100, maxPoints);
            expect(comp.getPercentageInterval(stickyGradeStep)).toBe(6);
            expect(comp.gradingForm().valid()).toBe(true);
        });

        it('should preserve the sticky grade step interval above 100 percent', () => {
            const maxPoints = 100;
            comp.maxPoints.set(maxPoints);
            comp.generateDefaultGradingScale();

            comp.setPercentageInterval(11, 6);

            const stickyGradeStep = comp.gradingScale.gradeSteps.last()!;
            validateGradeStepBounds(stickyGradeStep, 96, 101, maxPoints);
            expect(comp.getPercentageInterval(stickyGradeStep)).toBe(5);
            expect(comp.gradingForm().valid()).toBe(true);
        });

        it('should cascade points interval increase', () => {
            comp.gradeStepsModel.update((model) => ({ ...model, gradeSteps: deepClone(intervalGradeSteps) }));
            const multiplier = 2;
            const maxPoints = multiplier * 100;
            comp.maxPoints.set(maxPoints);
            comp.onChangeMaxPoints(maxPoints);

            comp.setPointsInterval(1, 50 * multiplier);

            expect(comp.getPercentageInterval(comp.gradingScale.gradeSteps[0])).toBe(40);
            expect(comp.getPercentageInterval(comp.gradingScale.gradeSteps[1])).toBe(50);
            expect(comp.getPercentageInterval(comp.gradingScale.gradeSteps[2])).toBe(35);
            expect(comp.getPercentageInterval(comp.gradingScale.gradeSteps[3])).toBe(100);

            validateGradeStepBounds(comp.gradingScale.gradeSteps[0], 0, 40, maxPoints);
            validateGradeStepBounds(comp.gradingScale.gradeSteps[1], 40, 90, maxPoints);
            validateGradeStepBounds(comp.gradingScale.gradeSteps[2], 90, 125, maxPoints);
            validateGradeStepBounds(comp.gradingScale.gradeSteps[3], 125, 225, maxPoints);
        });

        it('should cascade points interval decrease', () => {
            comp.gradeStepsModel.update((model) => ({ ...model, gradeSteps: deepClone(intervalGradeSteps) }));
            const multiplier = 2;
            const maxPoints = multiplier * 100;
            comp.maxPoints.set(maxPoints);
            comp.onChangeMaxPoints(maxPoints);

            comp.setPointsInterval(1, 10 * multiplier);

            expect(comp.getPercentageInterval(comp.gradingScale.gradeSteps[0])).toBe(40);
            expect(comp.getPercentageInterval(comp.gradingScale.gradeSteps[1])).toBe(10);
            expect(comp.getPercentageInterval(comp.gradingScale.gradeSteps[2])).toBe(35);
            expect(comp.getPercentageInterval(comp.gradingScale.gradeSteps[3])).toBe(100);

            validateGradeStepBounds(comp.gradingScale.gradeSteps[0], 0, 40, maxPoints);
            validateGradeStepBounds(comp.gradingScale.gradeSteps[1], 40, 50, maxPoints);
            validateGradeStepBounds(comp.gradingScale.gradeSteps[2], 50, 85, maxPoints);
            validateGradeStepBounds(comp.gradingScale.gradeSteps[3], 85, 185, maxPoints);
        });

        it('should preserve precise bounds when cascading a points interval', () => {
            const maxPoints = 120;
            comp.maxPoints.set(maxPoints);
            comp.generateDefaultGradingScale();

            comp.setPointsInterval(11, 5);

            const updatedGradeStep = comp.gradingScale.gradeSteps[11];
            expect(comp.getPercentageInterval(updatedGradeStep)).toBe(4.2);
            expect(updatedGradeStep.lowerBoundPercentage).toBe(90);
            expect(updatedGradeStep.upperBoundPercentage).toBeCloseTo((113 / maxPoints) * 100);
            expect(updatedGradeStep.lowerBoundPoints).toBe(108);
            expect(updatedGradeStep.upperBoundPoints).toBeCloseTo(113);

            const stickyGradeStep = comp.gradingScale.gradeSteps.last()!;
            expect(stickyGradeStep.lowerBoundPercentage).toBeCloseTo((113 / maxPoints) * 100);
            expect(stickyGradeStep.upperBoundPercentage).toBe(100);
            expect(stickyGradeStep.lowerBoundPoints).toBeCloseTo(113);
            expect(stickyGradeStep.upperBoundPoints).toBe(120);
            expect(comp.gradingForm().valid()).toBe(true);
        });

        it('should expand the sticky grade step to the maximum points when a points interval decreases', () => {
            const maxPoints = 120;
            comp.maxPoints.set(maxPoints);
            comp.generateDefaultGradingScale();

            comp.setPointsInterval(11, 4.8);

            const stickyGradeStep = comp.gradingScale.gradeSteps.last()!;
            validateGradeStepBounds(stickyGradeStep, 94, 100, maxPoints);
            expect(comp.getPointsInterval(stickyGradeStep)).toBe(7.2);
            expect(comp.gradingForm().valid()).toBe(true);
        });

        it('should throw on points interval change when max points are not defined', () => {
            comp.gradeStepsModel.update((model) => ({ ...model, gradeSteps: deepClone(intervalGradeSteps) }));
            expect(comp.maxPoints()).toBeUndefined();
            expect(() => {
                comp.setPointsInterval(0, 10);
            }).toThrow();
        });

        it('should prevent total percentage is less than 100 when only sticky step remains', () => {
            comp.setViewMode(GradingViewMode.INTERVAL);
            comp.gradeStepsModel.update((model) => ({ ...model, gradeSteps: deepClone(intervalGradeSteps) }));
            comp.deleteGradeStep(0);
            comp.deleteGradeStep(0);
            comp.deleteGradeStep(0);

            expect(comp.getPercentageInterval(comp.gradingScale.gradeSteps[0])).toBe(100);
        });

        it('should create the initial step when grading scale is empty in interval mode', () => {
            comp.setViewMode(GradingViewMode.INTERVAL);
            comp.gradingScale = new GradingScale();
            comp.lowerBoundInclusivity = true;

            comp.createGradeStep();

            expect(comp.gradingScale.gradeSteps[0].lowerBoundInclusive).toBe(true);
            expect(comp.gradingScale.gradeSteps[0].upperBoundInclusive).toBe(false);

            expect(comp.gradingScale.gradeSteps[0].lowerBoundPercentage).toBe(0);
            expect(comp.gradingScale.gradeSteps[0].upperBoundPercentage).toBe(100);

            expect(comp.gradingScale.gradeSteps[1].lowerBoundInclusive).toBe(true);
            expect(comp.gradingScale.gradeSteps[1].upperBoundInclusive).toBe(false);

            expect(comp.gradingScale.gradeSteps[1].lowerBoundPercentage).toBe(100);

            expect(comp.gradingScale.gradeSteps).toHaveLength(2);
        });

        it('should handle inclusivity setting when there are no grade steps', () => {
            comp.setViewMode(GradingViewMode.INTERVAL);
            comp.gradingScale = new GradingScale();

            comp.setInclusivity();

            expect(comp.gradingScale.gradeSteps).toHaveLength(0);
        });

        it('should set inclusivity to lower bound inclusive in interval mode', () => {
            comp.setViewMode(GradingViewMode.INTERVAL);
            comp.gradeStepsModel.update((model) => ({ ...model, gradeSteps: deepClone(intervalGradeSteps) }));
            comp.lowerBoundInclusivity = true;
            comp.setInclusivity();

            expect(comp.gradingScale.gradeSteps[0].lowerBoundInclusive).toBe(true);
            expect(comp.gradingScale.gradeSteps[0].upperBoundInclusive).toBe(false);

            expect(comp.gradingScale.gradeSteps[1].lowerBoundInclusive).toBe(true);
            expect(comp.gradingScale.gradeSteps[1].upperBoundInclusive).toBe(false);

            expect(comp.gradingScale.gradeSteps[2].lowerBoundInclusive).toBe(true);
            expect(comp.gradingScale.gradeSteps[2].upperBoundInclusive).toBe(false);

            expect(comp.gradingScale.gradeSteps[3].lowerBoundInclusive).toBe(true);
            expect(comp.gradingScale.gradeSteps[3].upperBoundInclusive).toBe(true);
        });

        it('should set inclusivity to upper bound inclusive in interval mode', () => {
            comp.setViewMode(GradingViewMode.INTERVAL);
            comp.gradeStepsModel.update((model) => ({ ...model, gradeSteps: deepClone(intervalGradeSteps) }));
            comp.lowerBoundInclusivity = false;
            comp.setInclusivity();

            expect(comp.gradingScale.gradeSteps[0].lowerBoundInclusive).toBe(true);
            expect(comp.gradingScale.gradeSteps[0].upperBoundInclusive).toBe(true);

            expect(comp.gradingScale.gradeSteps[1].lowerBoundInclusive).toBe(false);
            expect(comp.gradingScale.gradeSteps[1].upperBoundInclusive).toBe(true);

            expect(comp.gradingScale.gradeSteps[2].lowerBoundInclusive).toBe(false);
            expect(comp.gradingScale.gradeSteps[2].upperBoundInclusive).toBe(true);

            expect(comp.gradingScale.gradeSteps[3].lowerBoundInclusive).toBe(false);
            expect(comp.gradingScale.gradeSteps[3].upperBoundInclusive).toBe(true);
        });

        it('should not show grading steps above max points warning', () => {
            comp.setViewMode(GradingViewMode.INTERVAL);
            comp.gradeStepsModel.update((model) => ({ ...model, gradeSteps: deepClone(intervalGradeSteps) }));
            const result = comp.shouldShowGradingStepsAboveMaxPointsWarning();
            expect(result).toBe(false);
        });

        it('should show grading steps above max points warning for inclusive bound', () => {
            comp.setViewMode(GradingViewMode.INTERVAL);
            const gradeStep: GradeStep = {
                gradeName: 'Step',
                lowerBoundPercentage: 100,
                upperBoundPercentage: 101,
                lowerBoundInclusive: true,
                upperBoundInclusive: true,
                isPassingGrade: true,
            };
            comp.gradeStepsModel.update((model) => ({ ...model, gradeSteps: [gradeStep1, gradeStep2, gradeStep3, gradeStep, gradeStep4] }));

            const result = comp.shouldShowGradingStepsAboveMaxPointsWarning();
            expect(result).toBe(true);
        });

        it('should show grading steps above max points warning for exclusive bound', () => {
            comp.setViewMode(GradingViewMode.INTERVAL);
            const gradeStep: GradeStep = {
                gradeName: 'Step',
                lowerBoundPercentage: 100,
                upperBoundPercentage: 100,
                lowerBoundInclusive: true,
                upperBoundInclusive: false,
                isPassingGrade: true,
            };
            comp.gradeStepsModel.update((model) => ({ ...model, gradeSteps: [gradeStep1, gradeStep2, gradeStep3, gradeStep, gradeStep4] }));

            const result = comp.shouldShowGradingStepsAboveMaxPointsWarning();
            expect(result).toBe(true);
        });
    });
});
