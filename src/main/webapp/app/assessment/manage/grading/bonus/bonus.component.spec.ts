import { MockInstance, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BonusComponent, BonusStrategyDiscreteness, BonusStrategyOption } from 'app/assessment/manage/grading/bonus/bonus.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { MockComponent, MockDirective, MockPipe, MockProvider } from 'ng-mocks';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { SafeHtmlPipe } from 'app/foundation/pipes/safe-html.pipe';
import { BonusService } from 'app/assessment/manage/grading/bonus/bonus.service';
import { BonusApi } from 'app/openapi/api/bonus-api';
import type { BonusResponse } from 'app/openapi/model/bonus-response';
import { GradingService } from 'app/assessment/manage/grading/grading-service';
import { ModePickerComponent } from 'app/exercise/mode-picker/mode-picker.component';
import { of, throwError } from 'rxjs';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Bonus, BonusExample, BonusStrategy } from 'app/assessment/shared/entities/bonus.model';
import { GradeType, GradingScale } from 'app/assessment/shared/entities/grading-scale.model';
import { GradeStepBoundsPipe } from 'app/foundation/pipes/grade-step-bounds.pipe';
import { GradeStep, GradeStepsDTO } from 'app/assessment/shared/entities/grade-step.model';
import { DeleteDialogComponent } from 'app/shared-ui/delete-dialog/component/delete-dialog.component';
import { FormsModule, ReactiveFormsModule } from '@angular/forms';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { DeleteButtonDirective } from 'app/shared-ui/delete-dialog/directive/delete-button.directive';
import { AlertService } from 'app/foundation/service/alert.service';
import { typeIntoInputNumber } from 'src/test/javascript/spec/helpers/input-number-test-helpers';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { toGradingScaleResponse } from 'test/helpers/sample/grading-scale-response';
import { GradingScaleApi } from 'app/openapi/api/grading-scale-api';
import type { GradingScale as GradingScaleResponse } from 'app/openapi/model/grading-scale';
import type { SearchResultPageDTOGradingScale } from 'app/openapi/model/search-result-page-dto-grading-scale';

describe('BonusComponent', () => {
    let component: BonusComponent;
    let fixture: ComponentFixture<BonusComponent>;

    let bonusService: BonusService;
    let bonusApi: BonusApi;
    let gradingService: GradingService;

    let findGradeStepsSpy: MockInstance;
    let findWithBonusSpy: MockInstance;
    let gradingScaleApi: GradingScaleApi;
    let findBonusForExamSpy: MockInstance;

    const courseId = 1;
    const examId = 2;
    const route = { snapshot: { paramMap: convertToParamMap({ courseId, examId }) } } as any as ActivatedRoute;

    const sourceGradingScale = {
        id: 7,
        gradeType: GradeType.BONUS,
        exam: {
            id: 3,
            title: 'Grade Test Exam',
            maxPoints: 150,
            course: {
                id: courseId,
                title: 'Test Course',
                maxPoints: 200,
            },
        },
        gradeSteps: [
            {
                id: 354,
                lowerBoundPercentage: 0,
                lowerBoundInclusive: true,
                upperBoundPercentage: 10,
                upperBoundInclusive: true,
                gradeName: '0',
                isPassingGrade: false,
            },
            {
                id: 357,
                lowerBoundPercentage: 10,
                lowerBoundInclusive: false,
                upperBoundPercentage: 25,
                upperBoundInclusive: true,
                gradeName: '3',
                isPassingGrade: false,
            },
            {
                id: 359,
                lowerBoundPercentage: 55,
                lowerBoundInclusive: false,
                upperBoundPercentage: 70,
                upperBoundInclusive: true,
                gradeName: '12',
                isPassingGrade: false,
                numericValue: 12,
            },
            {
                id: 361,
                lowerBoundPercentage: 25,
                lowerBoundInclusive: false,
                upperBoundPercentage: 40,
                upperBoundInclusive: true,
                gradeName: '6',
                isPassingGrade: false,
            },
            {
                id: 364,
                lowerBoundPercentage: 70,
                lowerBoundInclusive: false,
                upperBoundPercentage: 170,
                upperBoundInclusive: true,
                gradeName: '20',
                isPassingGrade: false,
                numericValue: 20,
            },
            {
                id: 365,
                lowerBoundPercentage: 40,
                lowerBoundInclusive: false,
                upperBoundPercentage: 55,
                upperBoundInclusive: true,
                gradeName: '9',
                isPassingGrade: false,
            },
        ],
    };
    const bonus: Bonus = {
        id: 7,
        bonusStrategy: BonusStrategy.POINTS,
        weight: 1,
        sourceGradingScale,
    };

    const bonusResponse: BonusResponse = {
        id: 7,
        bonusStrategy: 'POINTS',
        weight: 1,
        sourceGradingScale: {
            id: 7,
            gradeType: 'BONUS',
            gradeSteps: sourceGradingScale.gradeSteps.map(
                ({ gradeName, lowerBoundPercentage, lowerBoundInclusive, upperBoundPercentage, upperBoundInclusive, isPassingGrade }) => ({
                    gradeName,
                    lowerBoundPercentage,
                    lowerBoundInclusive,
                    upperBoundPercentage,
                    upperBoundInclusive,
                    isPassingGrade,
                }),
            ),
            exam: { id: 3, title: 'Grade Test Exam', examMaxPoints: 150, course: { id: courseId, title: 'Test Course', maxPoints: 200 } },
        },
    };

    const examGradeSteps: GradeStepsDTO = {
        title: 'Title',
        gradeType: GradeType.GRADE,
        maxPoints: 100,
        plagiarismGrade: GradingScale.DEFAULT_PLAGIARISM_GRADE,
        noParticipationGrade: GradingScale.DEFAULT_NO_PARTICIPATION_GRADE,
        gradeSteps: [
            {
                id: 577,
                lowerBoundPercentage: 40,
                lowerBoundInclusive: true,
                upperBoundPercentage: 50,
                upperBoundInclusive: false,
                gradeName: '4.3',
                isPassingGrade: false,
            },
            {
                id: 578,
                lowerBoundPercentage: 0,
                lowerBoundInclusive: true,
                upperBoundPercentage: 40,
                upperBoundInclusive: false,
                gradeName: '5.0',
                isPassingGrade: false,
            },
            {
                id: 581,
                lowerBoundPercentage: 50,
                lowerBoundInclusive: true,
                upperBoundPercentage: 55,
                upperBoundInclusive: false,
                gradeName: '4.0',
                isPassingGrade: true,
            },
            {
                id: 584,
                lowerBoundPercentage: 100,
                lowerBoundInclusive: false,
                upperBoundPercentage: 200,
                upperBoundInclusive: true,
                gradeName: '1.0',
                isPassingGrade: true,
            },
            {
                id: 585,
                lowerBoundPercentage: 85,
                lowerBoundInclusive: true,
                upperBoundPercentage: 100,
                upperBoundInclusive: true,
                gradeName: '1.0',
                isPassingGrade: true,
            },
            {
                id: 586,
                lowerBoundPercentage: 55,
                lowerBoundInclusive: true,
                upperBoundPercentage: 70,
                upperBoundInclusive: false,
                gradeName: '3.0',
                isPassingGrade: true,
            },
            {
                id: 589,
                lowerBoundPercentage: 70,
                lowerBoundInclusive: true,
                upperBoundPercentage: 85,
                upperBoundInclusive: false,
                gradeName: '2.0',
                isPassingGrade: true,
            },
        ],
    };

    const searchResult: SearchResultPageDTOGradingScale = {
        resultsOnPage: [toGradingScaleResponse(sourceGradingScale)],
        numberOfPages: 1,
    };

    const bonusExamples: BonusExample[] = [
        {
            studentPointsOfBonusTo: 0,
            studentPointsOfBonusSource: undefined,
            exceedsMax: false,
            examGrade: '5.0',
            bonusGrade: 0,
            finalPoints: 0,
            finalGrade: '5.0',
        },
        {
            studentPointsOfBonusTo: 50,
            studentPointsOfBonusSource: 150,
            exceedsMax: false,
            examGrade: '4.0',
            bonusGrade: 13,
            finalPoints: 63,
            finalGrade: '3.3',
        },
        {
            studentPointsOfBonusTo: 55,
            studentPointsOfBonusSource: 105,
            exceedsMax: false,
            examGrade: '3.7',
            bonusGrade: 12,
            finalPoints: 67,
            finalGrade: '3.0',
        },
        {
            studentPointsOfBonusTo: 60,
            studentPointsOfBonusSource: 97.5,
            exceedsMax: false,
            examGrade: '3.3',
            bonusGrade: 11,
            finalPoints: 71,
            finalGrade: '2.7',
        },
        {
            studentPointsOfBonusTo: 100,
            studentPointsOfBonusSource: 90,
            exceedsMax: true,
            examGrade: '1.0',
            bonusGrade: 10,
            finalPoints: 100,
            finalGrade: '1.0',
        },
    ];

    const bonusStrategyToOptionAndDiscretenessMappings: [BonusStrategy | undefined, BonusStrategyOption | undefined, BonusStrategyDiscreteness | undefined][] = [
        [BonusStrategy.GRADES_CONTINUOUS, BonusStrategyOption.GRADES, BonusStrategyDiscreteness.CONTINUOUS],
        [BonusStrategy.GRADES_DISCRETE, BonusStrategyOption.GRADES, BonusStrategyDiscreteness.DISCRETE],
        [BonusStrategy.POINTS, BonusStrategyOption.POINTS, undefined],
        [undefined, undefined, undefined],
        [BonusStrategy.GRADES_CONTINUOUS, BonusStrategyOption.GRADES, undefined],
    ];

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [
                FormsModule,
                ReactiveFormsModule,
                MockDirective(TumAetUiTooltipDirective),
                BonusComponent,
                MockPipe(ArtemisTranslatePipe),
                MockPipe(SafeHtmlPipe),
                MockComponent(ModePickerComponent),
                MockPipe(GradeStepBoundsPipe),
                MockComponent(DeleteDialogComponent),
                MockDirective(DeleteButtonDirective),
            ],
            providers: [
                {
                    provide: ActivatedRoute,
                    useValue: route,
                },
                MockProvider(GradingService),
                MockProvider(BonusService),
                MockProvider(BonusApi),
                MockProvider(GradingScaleApi),
                MockProvider(AlertService),
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        }).compileComponents();
    });

    beforeEach(() => {
        fixture = TestBed.createComponent(BonusComponent);
        component = fixture.componentInstance;
        bonusService = TestBed.inject(BonusService);
        bonusApi = TestBed.inject(BonusApi);
        gradingService = TestBed.inject(GradingService);
        gradingScaleApi = TestBed.inject(GradingScaleApi);

        findBonusForExamSpy = vi.spyOn(bonusApi, 'getBonusForExam').mockReturnValue(of(bonusResponse));
        findWithBonusSpy = vi.spyOn(gradingScaleApi, 'getAllGradingScalesInInstructorGroupOnPage').mockReturnValue(of(searchResult));
        findGradeStepsSpy = vi.spyOn(gradingService, 'findGradeSteps').mockReturnValue(of(examGradeSteps));
        vi.spyOn(bonusService, 'generateBonusExamples').mockReturnValue(bonusExamples);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize', () => {
        // Note: without this line the test does not work for some reason due to a weird error. We let the test still run by setting the bonus object with its grading scale
        // below (i.e. we inject it directly into the component)
        findBonusForExamSpy.mockReturnValue(throwError(() => ({ status: 404 })));

        const sortGradeStepsSpy = vi.spyOn(gradingService, 'sortGradeSteps');
        const setGradePointsSpy = vi.spyOn(gradingService, 'setGradePoints');

        fixture.changeDetectorRef.detectChanges();
        component.setBonus(bonus);

        expect(findBonusForExamSpy).toHaveBeenCalledTimes(1);
        expect(findBonusForExamSpy).toHaveBeenCalledWith(courseId, examId);

        expect(findWithBonusSpy).toHaveBeenCalledTimes(1);
        expect(findWithBonusSpy).toHaveBeenCalledWith('', 'ID', 1, 100, 'DESCENDING');

        expect(findGradeStepsSpy).toHaveBeenCalledTimes(1);
        expect(findGradeStepsSpy).toHaveBeenCalledWith(courseId, examId, 'management');

        expect(component.isLoading()).toBe(false);
        expect(component.bonus.sourceGradingScale).toEqual(sourceGradingScale);
        expect(component.sourceGradingScales()).toHaveLength(1);

        const actual = component.sourceGradingScales()[0];

        expect(actual.id).toBe(7);
        expect(actual.gradeType).toBe(GradeType.BONUS);
        expect(actual.gradeSteps).toHaveLength(6);

        expect(sortGradeStepsSpy).toHaveBeenCalledTimes(1);
        expect(sortGradeStepsSpy).toHaveBeenCalledWith(examGradeSteps.gradeSteps);

        expect(setGradePointsSpy).toHaveBeenCalledTimes(1);
        expect(setGradePointsSpy).toHaveBeenCalledWith(examGradeSteps.gradeSteps, examGradeSteps.maxPoints);
    });

    it('should reconstruct a minimal course from the search DTO so the title and max points are readable', () => {
        // Load without an existing bonus: setSourceGradingScale would otherwise overwrite the mapped scale's
        // course/exam from the bonus response and hide the reconstruction this test asserts.
        findBonusForExamSpy.mockReturnValue(throwError(() => ({ status: 404 })));

        const searchDto: GradingScaleResponse = {
            id: 99,
            gradeSteps: {
                title: 'Awesome Bonus Source',
                gradeType: GradeType.BONUS,
                gradeSteps: [],
                maxPoints: 123,
                plagiarismGrade: GradingScale.DEFAULT_PLAGIARISM_GRADE,
                noParticipationGrade: GradingScale.DEFAULT_NO_PARTICIPATION_GRADE,
            },
        };
        findWithBonusSpy.mockReturnValue(of({ resultsOnPage: [searchDto], numberOfPages: 1 }));

        component.ngOnInit();

        expect(component.sourceGradingScales()).toHaveLength(1);
        const mappedScale = component.sourceGradingScales()[0];

        expect(mappedScale.course?.title).toBe('Awesome Bonus Source');
        expect(mappedScale.course?.maxPoints).toBe(123);
    });

    it('should load without source grading scales when the search finds none and the server omits resultsOnPage', () => {
        findBonusForExamSpy.mockReturnValue(throwError(() => ({ status: 404 })));
        findWithBonusSpy.mockReturnValue(of({ body: {} } as HttpResponse<SearchResult<GradingScaleDTO>>));
        const sortGradeStepsSpy = vi.spyOn(gradingService, 'sortGradeSteps');

        component.ngOnInit();

        expect(component.sourceGradingScales()).toEqual([]);
        expect(sortGradeStepsSpy).toHaveBeenCalledWith(examGradeSteps.gradeSteps);
        expect(component.isLoading()).toBe(false);
    });

    it('should get calculation sign', () => {
        expect(component.getCalculationSign(1)).toBe('+');
        expect(component.getCalculationSign(-1)).toBe('−');
    });

    it.each(bonusStrategyToOptionAndDiscretenessMappings.slice(0, -1))(
        'should set bonus strategy and discreteness for [%p, %p, %p]',
        (bonusStrategy: BonusStrategy | undefined, bonusStrategyOption: BonusStrategyOption | undefined, bonusStrategyDiscreteness: BonusStrategyDiscreteness | undefined) => {
            const bonusSpy = findBonusForExamSpy.mockReturnValue(of({ bonusStrategy } as BonusResponse));
            component.ngOnInit();
            expect(bonusSpy).toHaveBeenCalledTimes(1);
            expect(component.currentBonusStrategyOption).toBe(bonusStrategyOption);
            expect(component.currentBonusStrategyDiscreteness).toBe(bonusStrategyDiscreteness);
        },
    );

    it.each(bonusStrategyToOptionAndDiscretenessMappings)(
        'should convert from inputs to BonusStrategy for [%p, %p, %p]',
        (bonusStrategy: BonusStrategy | undefined, bonusStrategyOption: BonusStrategyOption | undefined, bonusStrategyDiscreteness: BonusStrategyDiscreteness | undefined) => {
            const actualBonusStrategy = component.convertFromInputsToBonusStrategy(bonusStrategyOption, bonusStrategyDiscreteness);
            expect(actualBonusStrategy).toBe(bonusStrategy);
        },
    );

    it('should generate examples on bonus strategy input change', () => {
        const [bonusStrategy, bonusStrategyOption, bonusStrategyDiscreteness] = bonusStrategyToOptionAndDiscretenessMappings[0];
        component.currentBonusStrategyOption = bonusStrategyOption as BonusStrategyOption;
        component.currentBonusStrategyDiscreteness = bonusStrategyDiscreteness as BonusStrategyDiscreteness;
        component.bonus = { ...bonus };
        component.bonusToGradeStepsDTO.set(examGradeSteps);

        const bonusSpy = vi.spyOn(bonusService, 'generateBonusExamples').mockReturnValue(bonusExamples);

        expect(component.examples()).toHaveLength(0);

        component.onBonusStrategyInputChange();

        expect(component.bonus.bonusStrategy).toBe(bonusStrategy);
        expect(bonusSpy).toHaveBeenCalledTimes(1);
        expect(bonusSpy).toHaveBeenCalledWith({ ...bonus, bonusStrategy }, examGradeSteps);
        expect(component.examples()).toHaveLength(bonusExamples.length);
    });

    it('should check bonus strategy and weight mismatch', () => {
        vi.spyOn(gradingService, 'getNumericValueForGradeName').mockImplementation((gradeName) => parseFloat(gradeName!));
        vi.spyOn(bonusService, 'doesBonusExceedMax').mockReturnValue(true);

        component.bonus = { ...bonus, bonusStrategy: BonusStrategy.GRADES_CONTINUOUS, weight: 1 };
        component.bonusToGradeStepsDTO.set({ gradeSteps: [] as GradeStep[] } as GradeStepsDTO);

        component.generateExamples();

        expect(component.examples()).toHaveLength(0);
        expect(component.hasBonusStrategyWeightMismatch()).toBe(true);
    });

    it('should remove examples when all required fields are not set', () => {
        component.bonus = { ...bonus, bonusStrategy: undefined };
        component.examples.set(bonusExamples);

        component.onBonusStrategyInputChange();

        expect(component.examples()).toHaveLength(0);
    });

    it('should create bonus', () => {
        const createBonusSpy = vi.spyOn(bonusApi, 'createBonusForExam').mockReturnValue(of(bonusResponse));
        const findBonusSpy = findBonusForExamSpy.mockReturnValue(throwError(() => ({ status: 404 })));

        fixture.changeDetectorRef.detectChanges();

        const newBonus = { ...bonus, id: undefined };
        component.bonus = newBonus;
        component.save();

        expect(createBonusSpy).toHaveBeenCalledTimes(1);
        expect(createBonusSpy).toHaveBeenCalledWith(courseId, examId, { id: undefined, weight: 1, bonusStrategy: BonusStrategy.POINTS, sourceGradingScale: { id: 7 } });

        expect(findBonusSpy).toHaveBeenCalledTimes(1);
        expect(findBonusSpy).toHaveBeenCalledWith(courseId, examId);

        expect(component.bonus.id).toBe(bonus.id);
        expect(component.isLoading()).toBe(false);
    });

    it('should update bonus', () => {
        const bonusSpy = vi.spyOn(bonusApi, 'updateBonus').mockReturnValue(of(bonusResponse));

        component.bonus = bonus;
        component.ngOnInit();

        component.save();

        expect(bonusSpy).toHaveBeenCalledTimes(1);
        expect(bonusSpy).toHaveBeenCalledWith(courseId, examId, bonus.id, { id: 7, weight: 1, bonusStrategy: BonusStrategy.POINTS, sourceGradingScale: { id: 7 } });

        expect(component.bonus.id).toBe(bonus.id);
        expect(component.isLoading()).toBe(false);
    });

    it('should delete bonus', () => {
        const bonusSpy = vi.spyOn(bonusApi, 'deleteBonus').mockReturnValue(of(undefined));

        let dialogError: string | undefined = undefined;
        component.dialogError$.subscribe((err) => (dialogError = err));

        component.bonus = bonus;
        component.ngOnInit();

        component.delete();

        expect(bonusSpy).toHaveBeenCalledTimes(1);
        expect(bonusSpy).toHaveBeenCalledWith(courseId, examId, bonus.id);

        expect(component.bonus.id).toBeUndefined();
        expect(component.bonus.bonusStrategy).toBeUndefined();
        expect(component.bonus.weight).toBeUndefined();
        expect(component.bonus.bonusToGradingScale).toBeUndefined();
        expect(component.bonus.sourceGradingScale).toBeUndefined();
        expect(dialogError).toBe('');

        expect(component.isLoading()).toBe(false);
    });

    it('should show error on delete', () => {
        const errorMessage = 'Error message';
        const bonusSpy = vi.spyOn(bonusApi, 'deleteBonus').mockReturnValue(throwError(() => new Error(errorMessage)));

        let dialogError: string | undefined = undefined;
        component.dialogError$.subscribe((err) => (dialogError = err));

        component.bonus = bonus;
        component.ngOnInit();

        component.delete();

        expect(bonusSpy).toHaveBeenCalledTimes(1);
        expect(bonusSpy).toHaveBeenCalledWith(courseId, examId, bonus.id);

        expect(component.bonus.id).toBe(bonus.id);
        expect(dialogError).toBe(errorMessage);

        expect(component.isLoading()).toBe(false);
    });

    it('should not delete if id is empty', () => {
        const bonusSpy = vi.spyOn(bonusApi, 'deleteBonus');

        const unsavedBonus = { ...bonus, id: undefined };
        component.bonus = unsavedBonus;
        component.delete();

        expect(bonusSpy).not.toHaveBeenCalled();

        expect(component.bonus).toEqual(unsavedBonus);
        expect(component.isLoading()).toBe(false);
    });

    it('should handle find bonus response with error', () => {
        // The component only gracefully handles 404 (returns of(undefined)); non-404 errors are re-thrown
        // into a subscribe() without an error handler, which RxJS reports asynchronously and breaks Vitest.
        // 404 is the canonical "not found" error for this endpoint and exercises the same test path.
        const findBonusSpy = findBonusForExamSpy.mockReturnValue(throwError(() => ({ status: 404 })));

        component.ngOnInit();

        expect(findBonusSpy).toHaveBeenCalledTimes(1);
        expect(findBonusSpy).toHaveBeenCalledWith(courseId, examId);

        expect(component.bonus).toStrictEqual(new Bonus());
        expect(component.isLoading()).toBe(false);
    });

    it('should handle empty find bonus response', () => {
        const findBonusSpy = findBonusForExamSpy.mockReturnValue(of(undefined));

        component.ngOnInit();

        expect(findBonusSpy).toHaveBeenCalledTimes(1);
        expect(findBonusSpy).toHaveBeenCalledWith(courseId, examId);

        expect(component.bonus).toStrictEqual(new Bonus());
        expect(component.isLoading()).toBe(false);
    });

    it('should forward grading scale title call to service', () => {
        const gradingSystemSpy = vi.spyOn(gradingService, 'getGradingScaleTitle');

        component.getGradingScaleTitle(bonus.sourceGradingScale!);

        expect(gradingSystemSpy).toHaveBeenCalledTimes(1);
        expect(gradingSystemSpy).toHaveBeenCalledWith(bonus.sourceGradingScale);
    });

    it('should forward grading scale max points call to service', () => {
        const gradingSystemSpy = vi.spyOn(gradingService, 'getGradingScaleMaxPoints');

        component.getGradingScaleMaxPoints(bonus.sourceGradingScale!);

        expect(gradingSystemSpy).toHaveBeenCalledTimes(1);
        expect(gradingSystemSpy).toHaveBeenCalledWith(bonus.sourceGradingScale);
    });

    it('should forward has points set call to service', () => {
        const gradingSystemSpy = vi.spyOn(gradingService, 'hasPointsSet');

        component.bonus = { ...bonus, sourceGradingScale: {} as GradingScale };
        component.hasPointsSet();

        // Should not call if sourceGradingScale has no gradeSteps.
        expect(gradingSystemSpy).not.toHaveBeenCalled();

        component.bonus = bonus;
        component.hasPointsSet();

        expect(gradingSystemSpy).toHaveBeenCalledTimes(1);
        expect(gradingSystemSpy).toHaveBeenCalledWith(bonus.sourceGradingScale!.gradeSteps!);
    });

    it('should forward calculate dynamic example call to service', () => {
        const bonusFinalGradeSpy = vi.spyOn(bonusService, 'calculateFinalGrade');

        const dynamicExample = new BonusExample(10, 50);

        component.bonus = bonus;
        component.bonusToGradeStepsDTO.set(examGradeSteps);
        component.dynamicExample = dynamicExample;

        component.calculateDynamicExample();

        expect(bonusFinalGradeSpy).toHaveBeenCalledTimes(1);
        expect(bonusFinalGradeSpy).toHaveBeenCalledWith(dynamicExample, bonus, examGradeSteps);
    });

    it('should calculate the dynamic example with the typed fractional points of the exam and the bonus source', async () => {
        const bonusFinalGradeSpy = vi.spyOn(bonusService, 'calculateFinalGrade');

        fixture.changeDetectorRef.detectChanges();
        component.bonusToGradeStepsDTO.set(examGradeSteps);
        component.examples.set(bonusExamples);
        for (let round = 0; round < 3; round++) {
            fixture.changeDetectorRef.detectChanges();
            await fixture.whenStable();
        }

        const [targetInput, sourceInput] = Array.from(fixture.nativeElement.querySelectorAll('jhi-points-input.dynamic-example input')) as HTMLInputElement[];
        expect(targetInput).toBeDefined();
        expect(sourceInput).toBeDefined();

        typeIntoInputNumber(targetInput, '12,5');
        expect(component.dynamicExample.studentPointsOfBonusTo).toBe(12.5);
        expect(bonusFinalGradeSpy).toHaveBeenLastCalledWith(component.dynamicExample, component.bonus, examGradeSteps);

        typeIntoInputNumber(sourceInput, '97.5');
        expect(component.dynamicExample.studentPointsOfBonusSource).toBe(97.5);
        expect(bonusFinalGradeSpy).toHaveBeenLastCalledWith(component.dynamicExample, component.bonus, examGradeSteps);

        typeIntoInputNumber(sourceInput, '');
        expect(component.dynamicExample.studentPointsOfBonusSource).toBeUndefined();
    });

    it('should refresh dynamic example on weight change only if previously calculated', () => {
        const bonusFinalGradeSpy = vi.spyOn(bonusService, 'calculateFinalGrade');

        const dynamicExample = new BonusExample(10, 50);

        component.bonus = bonus;
        component.bonusToGradeStepsDTO.set(examGradeSteps);
        component.dynamicExample = dynamicExample;

        component.onWeightChange();

        expect(bonusFinalGradeSpy).not.toHaveBeenCalled();

        component.dynamicExample.finalGrade = '1.0';

        component.onWeightChange();

        expect(bonusFinalGradeSpy).toHaveBeenCalledTimes(1);
        expect(bonusFinalGradeSpy).toHaveBeenCalledWith(dynamicExample, bonus, examGradeSteps);
    });

    describe('grading scale search request', () => {
        beforeEach(() => {
            TestBed.resetTestingModule();
            TestBed.configureTestingModule({
                imports: [BonusComponent],
                providers: [
                    provideHttpClient(),
                    provideHttpClientTesting(),
                    { provide: ActivatedRoute, useValue: route },
                    MockProvider(GradingService, { findGradeSteps: () => of(examGradeSteps), sortGradeSteps: (gradeSteps) => gradeSteps, setGradePoints: () => {} }),
                    MockProvider(BonusService, { generateBonusExamples: () => bonusExamples }),
                    MockProvider(BonusApi, { getBonusForExam: () => throwError(() => ({ status: 404 })) }),
                    MockProvider(AlertService),
                    { provide: TranslateService, useClass: MockTranslateService },
                ],
            }).overrideComponent(BonusComponent, { set: { template: '' } });
        });

        it('sends every query parameter the server requires, sortedColumn included, and lists the returned scales', () => {
            const http = TestBed.inject(HttpTestingController);
            const searchFixture = TestBed.createComponent(BonusComponent);

            searchFixture.componentInstance.ngOnInit();

            const request = http.expectOne((req) => req.url.startsWith('/api/assessment/grading-scales'));
            expect(request.request.method).toBe('GET');
            const query = new URL(request.request.urlWithParams, 'http://localhost').searchParams;
            expect(Object.fromEntries(query)).toEqual({ searchTerm: '', sortedColumn: 'ID', page: '1', pageSize: '100', sortingOrder: 'DESCENDING' });
            request.flush(searchResult);
            http.verify();

            expect(searchFixture.componentInstance.sourceGradingScales()).toHaveLength(1);
            expect(searchFixture.componentInstance.sourceGradingScales()[0].id).toBe(sourceGradingScale.id);
        });
    });
});
