import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute } from '@angular/router';
import { of } from 'rxjs';
import { ProgrammingExerciseModeComponent } from 'app/programming/manage/update/update-components/mode/programming-exercise-mode.component';
import { programmingExerciseCreationConfigMock } from 'test/helpers/mocks/programming-exercise-creation-config-mock';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { provideHttpClient } from '@angular/common/http';

describe('ProgrammingExerciseModeComponent', () => {
    let fixture: ComponentFixture<ProgrammingExerciseModeComponent>;
    let comp: ProgrammingExerciseModeComponent;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                { provide: ActivatedRoute, useValue: { queryParams: of({}) } },
                { provide: ProfileService, useClass: MockProfileService },
                { provide: TranslateService, useClass: MockTranslateService },
                provideHttpClient(),
            ],
        });

        fixture = TestBed.createComponent(ProgrammingExerciseModeComponent);
        comp = fixture.componentInstance;
        fixture.componentRef.setInput('programmingExercise', new ProgrammingExercise(undefined, undefined));
        fixture.componentRef.setInput('programmingExerciseCreationConfig', programmingExerciseCreationConfigMock);
        fixture.componentRef.setInput('isEditFieldDisplayedRecord', {
            difficulty: true,
            participationMode: true,
            allowOfflineIde: true,
            allowOnlineIde: true,
        });
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize', () => {
        fixture.detectChanges();
        expect(comp).not.toBeNull();
    });

    it.each([true, false])('offers the online IDE when available: %s', (available) => {
        fixture.componentRef.setInput('onlineIdeAvailable', available);
        fixture.detectChanges();
        expect(!!fixture.nativeElement.querySelector('#field_allowOnlineIde')).toBe(available);
    });
});
