import { ModelingExercise } from 'app/modeling/shared/entities/modeling-exercise.model';

import { admin, studentOne } from '../../../support/users';
import { test } from '../../../support/fixtures';
import { expect } from '@playwright/test';
import { SEED_COURSES } from '../../../support/seedData';

const course = SEED_COURSES.exerciseParticipation;

test.describe('Modeling Exercise Participation', { tag: '@fast' }, () => {
    let modelingExercise: ModelingExercise;

    test.beforeEach('Create modeling exercise', async ({ login, exerciseAPIRequests }) => {
        await login(admin);
        modelingExercise = await exerciseAPIRequests.createModelingExercise({ course });
    });

    test('Student can start and submit their model', async ({ login, courseOverview, modelingExerciseEditor }) => {
        await login(studentOne, `/courses/${course.id}/exercises/${modelingExercise.id}`);
        await courseOverview.startExercise(modelingExercise.id!);
        await modelingExerciseEditor.addComponentToModel(modelingExercise.id!, 1, 310, 320);
        await modelingExerciseEditor.addComponentToModel(modelingExercise.id!, 2, 730, 500);
        await modelingExerciseEditor.addComponentToModel(modelingExercise.id!, 3, 1000, 100);
        const submission = await courseOverview.submitExercise('api/modeling/exercises/*/modeling-submissions');
        expect(submission.status()).toBe(200);
    });

    // Seed courses are persistent — no cleanup needed
});
