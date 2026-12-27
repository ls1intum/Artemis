import { describe, expect, it } from 'vitest';
import { Course } from 'app/course/shared/entities/course.model';
import { ExerciseGroup } from 'app/exam/shared/entities/exercise-group.model';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { PACKAGE_NAME_PATTERN_FOR_JAVA_KOTLIN } from 'app/foundation/constants/input.constants';
import { ProgrammingExercise, ProgrammingLanguage, ProjectType } from 'app/programming/shared/entities/programming-exercise.model';
import { deriveDefaultPackageName as deriveWithPrefix } from 'app/programming/manage/update/programming-exercise-update.helper';

const deriveDefaultPackageName = (programmingExercise: ProgrammingExercise) => deriveWithPrefix(programmingExercise, 'de.tum.cit.aet');

function exercise(language: ProgrammingLanguage, shortName: string, title = 'Bubble Sort', courseShortName = 'ITP2026'): ProgrammingExercise {
    const course = new Course();
    course.shortName = courseShortName;
    const programmingExercise = new ProgrammingExercise(course, undefined);
    programmingExercise.programmingLanguage = language;
    programmingExercise.projectType = ProjectType.PLAIN_GRADLE;
    programmingExercise.shortName = shortName;
    programmingExercise.title = title;
    return programmingExercise;
}

describe('deriveDefaultPackageName', () => {
    it('should combine the course and exercise short names for Java', () => {
        expect(deriveDefaultPackageName(exercise(ProgrammingLanguage.JAVA, 'BubbleSort'))).toBe('de.tum.cit.aet.itp2026.bubblesort');
    });

    it('should start with the prefix that the server configures', () => {
        const programmingExercise = exercise(ProgrammingLanguage.JAVA, 'BubbleSort');
        expect(deriveWithPrefix(programmingExercise, 'edu.example')).toBe('edu.example.itp2026.bubblesort');
        expect(deriveWithPrefix(programmingExercise, '')).toBe('itp2026.bubblesort');
        expect(deriveWithPrefix(programmingExercise, undefined)).toBe('itp2026.bubblesort');
    });

    it('should combine the course and exercise short names for Kotlin', () => {
        expect(deriveDefaultPackageName(exercise(ProgrammingLanguage.KOTLIN, 'sorting'))).toBe('de.tum.cit.aet.itp2026.sorting');
    });

    it('should take the course of an exam exercise from its exam', () => {
        const course = new Course();
        course.shortName = 'eist';
        const exam = new Exam();
        exam.course = course;
        const group = new ExerciseGroup();
        group.exam = exam;
        const programmingExercise = new ProgrammingExercise(undefined, group);
        programmingExercise.programmingLanguage = ProgrammingLanguage.JAVA;
        programmingExercise.shortName = 'exam1';
        expect(deriveDefaultPackageName(programmingExercise)).toBe('de.tum.cit.aet.eist.exam1');
    });

    it('should fall back to the title when a short name is a Java keyword', () => {
        expect(deriveDefaultPackageName(exercise(ProgrammingLanguage.JAVA, 'for', 'For Loops'))).toBe('de.tum.cit.aet.forloops');
    });

    it('should suffix Kotlin keywords that Java allows, so the Kotlin templates compile', () => {
        expect(deriveDefaultPackageName(exercise(ProgrammingLanguage.KOTLIN, 'When', 'When', 'itp'))).toBe('de.tum.cit.aet.itp.whenexercise');
        expect(deriveDefaultPackageName(exercise(ProgrammingLanguage.KOTLIN, 'sorting', 'Sorting', 'fun'))).toBe('de.tum.cit.aet.funexercise.sorting');
        // The short name is a Java keyword, so the title-based fallback is used and needs the suffix too
        expect(deriveDefaultPackageName(exercise(ProgrammingLanguage.KOTLIN, 'for', 'When'))).toBe('de.tum.cit.aet.whenexercise');
    });

    it('should keep Kotlin keywords in Java package names', () => {
        expect(deriveDefaultPackageName(exercise(ProgrammingLanguage.JAVA, 'when', 'When', 'itp'))).toBe('de.tum.cit.aet.itp.when');
    });

    it('should derive a name in the rules of other languages', () => {
        expect(deriveDefaultPackageName(exercise(ProgrammingLanguage.SWIFT, 'sorting'))).toBe('BubbleSort');
        expect(deriveDefaultPackageName(exercise(ProgrammingLanguage.GO, 'sorting'))).toBe('bubblesort');
    });

    it('should not derive a name before the short name exists', () => {
        expect(deriveDefaultPackageName(exercise(ProgrammingLanguage.JAVA, ''))).toBeUndefined();
    });

    it('should never derive a name that the package rule rejects', () => {
        const derived = deriveDefaultPackageName(exercise(ProgrammingLanguage.JAVA, 'java'));
        expect(derived).toBeDefined();
        expect(new RegExp(PACKAGE_NAME_PATTERN_FOR_JAVA_KOTLIN).test(derived!)).toBe(true);
    });
});
