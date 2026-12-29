import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, provideRouter } from '@angular/router';
import { By } from '@angular/platform-browser';
import { TranslateService } from '@ngx-translate/core';
import { MockComponent } from 'ng-mocks';
import { of } from 'rxjs';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { SandboxConfigurationCardComponent } from 'app/sandbox/manage/sandbox-configuration-card/sandbox-configuration-card.component';
import { SecurityPoliciesPageComponent } from 'app/sandbox/manage/security-policies-page/security-policies-page.component';

describe('SecurityPoliciesPageComponent', () => {
    let fixture: ComponentFixture<SecurityPoliciesPageComponent>;
    let hasUnsavedPolicyChanges: ReturnType<typeof vi.fn>;
    const exercise = new ProgrammingExercise(undefined, undefined);
    exercise.id = 42;
    exercise.title = 'Sorting Algorithms';

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [provideRouter([]), { provide: ActivatedRoute, useValue: { data: of({ exercise }) } }, { provide: TranslateService, useClass: MockTranslateService }],
        }).overrideComponent(SecurityPoliciesPageComponent, {
            remove: { imports: [SandboxConfigurationCardComponent] },
            add: { imports: [MockComponent(SandboxConfigurationCardComponent)] },
        });
        fixture = TestBed.createComponent(SecurityPoliciesPageComponent);
        fixture.detectChanges();
        hasUnsavedPolicyChanges = vi.fn().mockReturnValue(false);
        card().hasUnsavedPolicyChanges = hasUnsavedPolicyChanges;
    });

    const card = () => fixture.debugElement.query(By.directive(MockComponent(SandboxConfigurationCardComponent))).componentInstance;
    const unload = () => {
        const event = new Event('beforeunload', { cancelable: true });
        window.dispatchEvent(event);
        return event.defaultPrevented;
    };

    it('shows the sandbox of the exercise of the route', () => {
        expect(card().programmingExercise()).toBe(exercise);
        expect(fixture.nativeElement.querySelector('[data-testid="security-policies-exercise"]').textContent).toBe('Sorting Algorithms');
    });

    it('asks before it is left, reloaded or closed only while the policies have unsaved changes', () => {
        expect(fixture.componentInstance.canDeactivate()).toBe(true);
        expect(unload()).toBe(false);

        hasUnsavedPolicyChanges.mockReturnValue(true);

        expect(fixture.componentInstance.canDeactivate()).toBe(false);
        expect(fixture.componentInstance.canDeactivateWarning).toBe('artemisApp.sandbox.editor.leaveWarning');
        expect(unload()).toBe(true);
    });
});
