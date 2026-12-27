import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { QuizTrainingSettingsComponent } from 'app/account/user/settings/exercises/quiz-training-settings/quiz-training-settings.component';
import { IdeSettingsComponent } from 'app/account/user/settings/exercises/ide-preferences/ide-settings.component';
import { ExerciseSettingsComponent } from './exercise-settings.component';

@Component({ selector: 'jhi-quiz-training-settings', template: '' })
class MockQuizTrainingSettingsComponent {}

@Component({ selector: 'jhi-ide-preferences', template: '' })
class MockIdeSettingsComponent {}

describe('ExerciseSettingsComponent', () => {
    let fixture: ComponentFixture<ExerciseSettingsComponent>;

    beforeEach(async () => {
        await TestBed.configureTestingModule({ imports: [ExerciseSettingsComponent] })
            .overrideComponent(ExerciseSettingsComponent, {
                remove: { imports: [QuizTrainingSettingsComponent, IdeSettingsComponent] },
                add: { imports: [MockQuizTrainingSettingsComponent, MockIdeSettingsComponent] },
            })
            .compileComponents();

        fixture = TestBed.createComponent(ExerciseSettingsComponent);
        fixture.detectChanges();
    });

    it('renders Quiz Training then IDE Preferences with the existing section spacing', () => {
        const wrapper = fixture.nativeElement.firstElementChild as HTMLElement;
        const sections = Array.from(wrapper.querySelectorAll('section')).map((section) => section.firstElementChild?.tagName.toLowerCase());

        expect(wrapper.classList.contains('gap-10')).toBe(true);
        expect(sections).toEqual(['jhi-quiz-training-settings', 'jhi-ide-preferences']);
    });
});
