import { TestBed } from '@angular/core/testing';
import { vi } from 'vitest';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { ArtemisIntelligenceService } from 'app/hyperion/editor/artemis-intelligence/artemis-intelligence.service';
import { of, throwError } from 'rxjs';
import RewritingVariant from 'app/hyperion/editor/artemis-intelligence/rewriting-variant';
import { AlertService } from 'app/foundation/service/alert.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { HyperionProblemStatementApi } from 'app/openapi/api/hyperion-problem-statement-api';
import { ProblemStatementRewriteResponse } from 'app/openapi/model/problem-statement-rewrite-response';
import { ConsistencyCheckResponse } from 'app/openapi/model/consistency-check-response';
import { RewriteFaqResponse } from 'app/openapi/model/rewrite-faq-response';
import { HyperionFaqApi } from 'app/openapi/api/hyperion-faq-api';

describe('ArtemisIntelligenceService', () => {
    let httpMock: HttpTestingController;
    let service: ArtemisIntelligenceService;
    let alertService: AlertService;

    const mockAlertService = {
        success: vi.fn(),
    };

    const mockHyperionFaqApiService = {
        rewriteFaq: vi.fn(),
    };

    const mockHyperionProblemStatementApiService = {
        rewriteProblemStatement: vi.fn(),
        checkExerciseConsistency: vi.fn(),
    };

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AlertService, useValue: mockAlertService },
                { provide: HyperionFaqApi, useValue: mockHyperionFaqApiService },
                { provide: HyperionProblemStatementApi, useValue: mockHyperionProblemStatementApiService },
            ],
        });

        httpMock = TestBed.inject(HttpTestingController);
        service = TestBed.inject(ArtemisIntelligenceService);
        alertService = TestBed.inject(AlertService);
    });

    afterEach(() => {
        httpMock.verify();
        vi.clearAllMocks();
    });

    describe('rewrite', () => {
        it('should trigger rewriting pipeline for FAQ variant via Hyperion and return rewritten text', () => {
            const toBeRewritten = 'OriginalText';
            const rewritingVariant = RewritingVariant.FAQ;
            const courseId = 1;

            const mockResponse: RewriteFaqResponse = {
                rewrittenText: 'Rewritten Text',
                inconsistencies: ['Some inconsistency'],
                suggestions: ['Suggestion 1'],
                improvement: 'Improved text',
            };

            mockHyperionFaqApiService.rewriteFaq.mockReturnValue(of(mockResponse));

            service.rewrite(toBeRewritten, rewritingVariant, courseId).subscribe((result) => {
                expect(result.result).toBe('Rewritten Text');
                expect(result.inconsistencies).toEqual(['Some inconsistency']);
                expect(result.suggestions).toEqual(['Suggestion 1']);
                expect(result.improvement).toBe('Improved text');

                expect(alertService.success).toHaveBeenCalledWith('artemisApp.markdownEditor.artemisIntelligence.alerts.rewrite.success');
                expect(mockHyperionFaqApiService.rewriteFaq).toHaveBeenCalledWith(courseId, {
                    faqText: toBeRewritten,
                });
            });
        });

        it('should trigger rewriting pipeline for PROBLEM_STATEMENT variant via Hyperion and return rewritten text', () => {
            const toBeRewritten = 'Original problem statement';
            const rewritingVariant = RewritingVariant.PROBLEM_STATEMENT;
            const courseId = 42;

            const mockResponse: ProblemStatementRewriteResponse = {
                rewrittenText: 'Improved problem statement',
                improved: true,
            };

            mockHyperionProblemStatementApiService.rewriteProblemStatement.mockReturnValue(of(mockResponse));

            service.rewrite(toBeRewritten, rewritingVariant, courseId).subscribe((result) => {
                expect(result.result).toBe('Improved problem statement');
                expect(result.improvement).toBe('Text was improved');
                expect(result.inconsistencies).toBeUndefined();
                expect(result.suggestions).toBeUndefined();

                expect(alertService.success).toHaveBeenCalledWith('artemisApp.markdownEditor.artemisIntelligence.alerts.rewrite.success');
                expect(mockHyperionProblemStatementApiService.rewriteProblemStatement).toHaveBeenCalledWith(courseId, {
                    problemStatementText: toBeRewritten,
                });
            });
        });
    });

    describe('consistencyCheck', () => {
        it('should trigger consistency check using Hyperion API and return result', () => {
            const exerciseId = 42;
            const mockResponse: ConsistencyCheckResponse = { timestamp: new Date().toISOString(), issues: [] };

            mockHyperionProblemStatementApiService.checkExerciseConsistency.mockReturnValue(of(mockResponse));

            service.consistencyCheck(exerciseId).subscribe((result) => {
                expect(result.issues).toEqual([]);
                expect(mockHyperionProblemStatementApiService.checkExerciseConsistency).toHaveBeenCalledWith(exerciseId);
            });
        });

        it('should handle errors during consistency check', () => {
            const exerciseId = 42;
            const error = new Error('API Error');

            mockHyperionProblemStatementApiService.checkExerciseConsistency.mockReturnValue(throwError(() => error));

            service.consistencyCheck(exerciseId).subscribe({
                next: () => {
                    throw new Error('Should not reach this point');
                },
                error: (err) => expect(err).toBe(error),
            });
        });

        it('should reset loading state after consistency check completes', () => {
            const exerciseId = 42;
            const mockIssue = {
                severity: 'HIGH',
                category: 'METHOD_PARAMETER_MISMATCH',
                description: 'Test issue',
                suggestedFix: 'Fix this',
                relatedLocations: [],
            } as const;
            // Cast to any because openapi types are structural; keeping literals preserves intent while avoiding enum import complexity in spec.
            const mockResponse: ConsistencyCheckResponse = { timestamp: new Date().toISOString(), issues: [mockIssue as any] };

            mockHyperionProblemStatementApiService.checkExerciseConsistency.mockReturnValue(of(mockResponse));

            // The synchronous observable resets the loading flag in finalize() after the value is delivered, so the
            // state is asserted once the (synchronous) subscription has completed rather than inside the next handler.
            service.consistencyCheck(exerciseId).subscribe();
            expect(service.isLoading()).toBeFalsy();
        });
    });

    describe('isLoading', () => {
        it('should reflect loading state correctly for FAQ rewrite', () => {
            const mockResponse: RewriteFaqResponse = {
                rewrittenText: 'Rewritten Text',
                inconsistencies: [],
                suggestions: [],
                improvement: '',
            };
            mockHyperionFaqApiService.rewriteFaq.mockReturnValue(of(mockResponse));

            expect(service.isLoading()).toBeFalsy();
            service.rewrite('test', RewritingVariant.FAQ, 1).subscribe((res) => expect(res.result).toBe('Rewritten Text'));
            expect(service.isLoading()).toBeFalsy();
        });

        it('should reflect loading state correctly for Hyperion consistency check', () => {
            const mockResponse: ConsistencyCheckResponse = { timestamp: new Date().toISOString(), issues: [] };
            mockHyperionProblemStatementApiService.checkExerciseConsistency.mockReturnValue(of(mockResponse));

            expect(service.isLoading()).toBeFalsy();
            service.consistencyCheck(42).subscribe((res) => expect(res.issues).toEqual([]));
            expect(service.isLoading()).toBeFalsy(); // Should be false after synchronous completion
        });
    });
});
