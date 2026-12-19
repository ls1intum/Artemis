import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it } from 'vitest';
import { ProjectorFrameComponent } from 'app/exam/manage/supervision/projector-frame/projector-frame.component';

/** Hosts the frame with projected content, so the transclusion can be asserted on the rendered DOM. */
@Component({
    imports: [ProjectorFrameComponent],
    template: `<jhi-projector-frame><p data-testid="host-projected">Seating plan</p></jhi-projector-frame>`,
})
class ProjectorFrameHostComponent {}

describe('ProjectorFrameComponent', () => {
    let fixture: ComponentFixture<ProjectorFrameHostComponent>;

    beforeEach(() => {
        TestBed.configureTestingModule({ imports: [ProjectorFrameHostComponent] });
        fixture = TestBed.createComponent(ProjectorFrameHostComponent);
        fixture.detectChanges();
    });

    it('should wrap the content in the full-window viewport and stage', () => {
        const viewport = fixture.debugElement.query(By.css('[data-testid="projector-viewport"]'));
        const stage = fixture.debugElement.query(By.css('[data-testid="projector-stage"]'));

        expect(viewport).toBeTruthy();
        expect(stage).toBeTruthy();
    });

    it('should render the projected content inside the stage', () => {
        const stage = fixture.debugElement.query(By.css('[data-testid="projector-stage"]'));
        const projected = stage.query(By.css('[data-testid="host-projected"]'));

        expect(projected.nativeElement.textContent.trim()).toBe('Seating plan');
    });
});
