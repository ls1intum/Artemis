import { describe, expect, it } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { signal } from '@angular/core';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { of } from 'rxjs';

import { StudentPresentationAssessment } from 'app/openapi/model/student-presentation-assessment';
import { CoursePresentationDetailsComponent } from 'app/presentation/overview/course-presentation-details.component';
import { StudentPresentationsStore } from 'app/presentation/overview/student-presentations.store';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

describe('CoursePresentationDetailsComponent', () => {
    const presentations: StudentPresentationAssessment[] = [
        { instanceId: 3, passed: true, presentationAssessment: { id: 1, title: 'Requirements Pitch', gradingMethod: 'PASS_FAIL' } },
        { instanceId: 4, presentationAssessment: { id: 2, title: 'Final Pitch', gradingMethod: 'SCORE', maxPoints: 100 } },
    ];

    function createComponent(instanceId: string) {
        TestBed.configureTestingModule({
            imports: [CoursePresentationDetailsComponent],
            providers: [
                { provide: StudentPresentationsStore, useValue: { presentations: signal(presentations) } },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ActivatedRoute, useValue: { paramMap: of(convertToParamMap({ instanceId })) } },
            ],
        });
        const fixture = TestBed.createComponent(CoursePresentationDetailsComponent);
        fixture.detectChanges();
        return fixture;
    }

    it('should show the selected presentation with its result', () => {
        const fixture = createComponent('3');

        expect(fixture.nativeElement.querySelector('[data-testid="student-presentation-details"]').textContent).toContain('Requirements Pitch');
        expect(fixture.nativeElement.querySelector('[data-testid="student-presentation-result"]').textContent).toContain('artemisApp.presentationAssessment.result.passed');
    });

    it('should ask for a selection when the presentation does not belong to the student', () => {
        const fixture = createComponent('99');

        expect(fixture.nativeElement.querySelector('[data-testid="student-presentation-details"]')).toBeNull();
        expect(fixture.nativeElement.querySelector('[data-testid="student-presentation-not-found"]')).not.toBeNull();
    });
});
