import { vi } from 'vitest';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { MarkdownDirective } from 'app/foundation/directives/markdown.directive';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { CompetencyCardComponent } from 'app/atlas/overview/competency-card/competency-card.component';
import { Competency, CompetencyProgress, CompetencyStatus } from 'app/atlas/shared/entities/competency.model';
import { MockComponent, MockDirective, MockPipe } from 'ng-mocks';
import dayjs from 'dayjs/esm';
import { By } from '@angular/platform-browser';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { CompetencyRingsComponent } from 'app/atlas/shared/competency-rings/competency-rings.component';
import { ArtemisTimeAgoPipe } from 'app/foundation/pipes/artemis-time-ago.pipe';
import { TranslateDirective } from 'app/foundation/language/translate.directive';

describe('CompetencyCardComponent', () => {
    let competencyCardComponentFixture: ComponentFixture<CompetencyCardComponent>;
    let competencyCardComponent: CompetencyCardComponent;
    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [
                FaIconComponent,
                CompetencyCardComponent,
                MockPipe(ArtemisTranslatePipe),
                MockDirective(MarkdownDirective),
                MockComponent(CompetencyRingsComponent),
                MockPipe(ArtemisTimeAgoPipe),
                MockDirective(TranslateDirective),
            ],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        })
            .overrideComponent(CompetencyCardComponent, {
                remove: { imports: [ArtemisTranslatePipe, MarkdownDirective, CompetencyRingsComponent, ArtemisTimeAgoPipe, TranslateDirective] },
                add: {
                    imports: [
                        MockPipe(ArtemisTranslatePipe),
                        MockDirective(MarkdownDirective),
                        MockComponent(CompetencyRingsComponent),
                        MockPipe(ArtemisTimeAgoPipe),
                        MockDirective(TranslateDirective),
                    ],
                },
            })
            .compileComponents()
            .then(() => {
                competencyCardComponentFixture = TestBed.createComponent(CompetencyCardComponent);
                competencyCardComponent = competencyCardComponentFixture.componentInstance;
            });
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should calculate correct progress, confidence and mastery', () => {
        const competency = {
            id: 1,
            masteryThreshold: 80,
            userProgress: [
                {
                    progress: 45,
                    confidence: 1.1,
                } as CompetencyProgress,
            ],
        } as Competency;
        competencyCardComponentFixture.componentRef.setInput('competency', competency);

        competencyCardComponentFixture.detectChanges();

        expect(competencyCardComponent.progress).toBe(45);
        expect(competencyCardComponent.mastery).toBe(Math.round(45 * 1.1));
        expect(competencyCardComponent.isMastered).toBeFalsy();
    });

    it('should display competency as mastered', () => {
        const competency = {
            id: 1,
            masteryThreshold: 40,
            userProgress: [
                {
                    progress: 100,
                    confidence: 60,
                } as CompetencyProgress,
            ],
        } as Competency;
        competencyCardComponentFixture.componentRef.setInput('competency', competency);

        competencyCardComponentFixture.detectChanges();

        expect(competencyCardComponent.progress).toBe(100);
        expect(competencyCardComponent.mastery).toBe(100);
        expect(competencyCardComponent.isMastered).toBeTruthy();
    });

    it('should derive the status from the progress and mastery', () => {
        competencyCardComponentFixture.componentRef.setInput('competency', { id: 1 } as Competency);
        expect(competencyCardComponent.status).toBe(CompetencyStatus.NOT_STARTED);

        competencyCardComponentFixture.componentRef.setInput('competency', { id: 1, userProgress: [{ progress: 30, confidence: 1 }] } as Competency);
        expect(competencyCardComponent.status).toBe(CompetencyStatus.IN_PROGRESS);

        competencyCardComponentFixture.componentRef.setInput('competency', { id: 1, userProgress: [{ progress: 100, confidence: 1 }] } as Competency);
        expect(competencyCardComponent.status).toBe(CompetencyStatus.MASTERED);

        // Mastered as soon as the mastery reaches the competency's threshold
        competencyCardComponentFixture.componentRef.setInput('competency', { id: 1, masteryThreshold: 80, userProgress: [{ progress: 85, confidence: 1 }] } as Competency);
        expect(competencyCardComponent.status).toBe(CompetencyStatus.MASTERED);

        // Like the server, the unrounded mastery decides: 79.6 is shown as 80 % but is not mastered yet
        competencyCardComponentFixture.componentRef.setInput('competency', { id: 1, masteryThreshold: 80, userProgress: [{ progress: 79.6, confidence: 1 }] } as Competency);
        expect(competencyCardComponent.mastery).toBe(80);
        expect(competencyCardComponent.status).toBe(CompetencyStatus.IN_PROGRESS);
    });

    it('should link competencies and prerequisites to their detail page', () => {
        competencyCardComponentFixture.componentRef.setInput('competency', { id: 1 } as Competency);
        expect(competencyCardComponent.isLinked).toBe(false);

        competencyCardComponentFixture.componentRef.setInput('courseId', 2);
        expect(competencyCardComponent.isLinked).toBe(true);

        competencyCardComponentFixture.componentRef.setInput('isPrerequisite', true);
        expect(competencyCardComponent.isLinked).toBe(true);
    });

    it('should display optional badge for optional competency', () => {
        const competency = {
            id: 1,
            optional: true,
        } as Competency;
        competencyCardComponentFixture.componentRef.setInput('competency', competency);

        competencyCardComponentFixture.detectChanges();

        const badge = competencyCardComponentFixture.debugElement.query(By.css('#optional-badge'));
        expect(badge).not.toBeNull();
    });

    it('should not display optional badge for non-optional competency', () => {
        const competency = {
            id: 1,
            optional: false,
        } as Competency;
        competencyCardComponentFixture.componentRef.setInput('competency', competency);

        competencyCardComponentFixture.detectChanges();

        const badge = competencyCardComponentFixture.debugElement.query(By.css('#optional-badge'));
        expect(badge).toBeNull();
    });

    it('should detect if due date is passed', () => {
        const competencyFuture = { softDueDate: dayjs().add(1, 'days') } as Competency;
        competencyCardComponentFixture.componentRef.setInput('competency', competencyFuture);
        competencyCardComponentFixture.detectChanges();
        expect(competencyCardComponent.softDueDatePassed).toBeFalsy();

        const competencyPast = { softDueDate: dayjs().subtract(1, 'days') } as Competency;
        competencyCardComponentFixture.componentRef.setInput('competency', competencyPast);
        competencyCardComponentFixture.detectChanges();
        expect(competencyCardComponent.softDueDatePassed).toBeTruthy();
    });

    it.each([
        { competency: { softDueDate: dayjs().add(1, 'days') } as Competency, expectedBadge: 'success' },
        { competency: { softDueDate: dayjs().subtract(1, 'days') } as Competency, expectedBadge: 'danger' },
    ])('should resolve the date badge severity to $expectedBadge', ({ competency, expectedBadge }) => {
        competencyCardComponentFixture.componentRef.setInput('competency', competency);
        competencyCardComponentFixture.detectChanges();
        const badge = competencyCardComponentFixture.debugElement.query(By.css('#date-badge')).componentInstance as TumAetUiTagComponent;
        expect(badge.severity()).toBe(expectedBadge);
    });
});
