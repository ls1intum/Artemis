import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AccountService } from 'app/core/auth/account.service';
import { FileUploadExercise } from 'app/fileupload/shared/entities/file-upload-exercise.model';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { CourseExerciseEditor } from './course-exercise-editor';

describe('Course exercise editor preference', () => {
    const user = signal({ login: 'teacher' });
    const textExercise = signal(new TextExercise(undefined, undefined));
    const fileUploadExercise = signal(new FileUploadExercise(undefined, undefined));
    const exam = signal(false);
    const editorFor = (exercise: typeof textExercise | typeof fileUploadExercise) =>
        TestBed.runInInjectionContext(
            () => new CourseExerciseEditor(exercise, exam, signal(undefined), signal({ valid: true, empty: false, invalidItems: [] }), signal([]), signal(undefined)),
        );

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [{ provide: AccountService, useValue: { userIdentity: user } }] });
        user.set({ login: 'teacher' });
        exam.set(false);
    });

    afterEach(() => localStorage.clear());

    it('shares the saved mode between Text and File Upload, scoped to the signed-in user', () => {
        localStorage.setItem('isSimpleMode', 'false'); // The programming exercise preference is independent.
        const textEditor = editorFor(textExercise);
        expect(textEditor.simple()).toBe(true);
        textEditor.select(false);
        TestBed.inject(LocalStorageService).clear(); // Logout clears session data.
        const fileEditor = editorFor(fileUploadExercise);
        expect(fileEditor.simple()).toBe(false);
        user.set({ login: 'second-teacher' });
        expect(fileEditor.simple()).toBe(true);
        user.set({ login: 'teacher' });
        expect(fileEditor.simple()).toBe(false);
    });

    it('continues switching modes for the open editor when browser storage rejects preference writes', () => {
        vi.spyOn(TestBed.inject(LocalStorageService), 'store').mockImplementation(() => {
            throw new DOMException('Storage is full', 'QuotaExceededError');
        });
        const editor = editorFor(textExercise);
        expect(editor.simple()).toBe(true);
        editor.select(false);
        expect(editor.simple()).toBe(false);
        editor.select(true);
        expect(editor.simple()).toBe(true);
    });

    it('always shows the full exam form and leaves the course preference intact', () => {
        const editor = editorFor(textExercise);
        expect(editor.simple()).toBe(true);
        exam.set(true);
        expect(editor.simple()).toBe(false);
        exam.set(false);
        expect(editor.simple()).toBe(true);
    });

    it('lists the sections in the order of the page and leaves out the hidden ones', () => {
        const editor = editorFor(textExercise);
        const names = (own: Parameters<typeof editor.getFormSections>[0]) => editor.getFormSections(own).map((section) => section.title.split('.').pop());

        expect(names({})).toEqual(['general', 'problem', 'schedule', 'grading']);
        expect(names({ isSolutionShown: true })).toEqual(['general', 'problem', 'solution', 'schedule', 'grading']);
        editor.select(false);
        expect(names({})).toEqual(['general', 'problem', 'participation', 'solution', 'schedule', 'grading']);
        exam.set(true);
        expect(names({})).toEqual(['general', 'problem', 'solution', 'grading']);
    });

    it('takes over what only the form knows, and ignores plagiarism settings in exams', () => {
        const editor = editorFor(textExercise);
        const section = (name: string, own: Parameters<typeof editor.getFormSections>[0]) => editor.getFormSections(own).find(({ title }) => title.endsWith(`.${name}`));

        expect(section('problem', { isProblemValid: false })?.valid).toBe(false);
        expect(section('solution', { isSolutionShown: true, isSolutionEmpty: false })?.empty).toBe(false);
        const gradingIsValid = section('grading', {})?.valid;
        exam.set(true);
        expect(section('grading', { isPlagiarismValid: false })?.valid).toBe(gradingIsValid);
        exam.set(false);
        expect(section('grading', { isPlagiarismValid: false })?.valid).toBe(false);
    });
});
