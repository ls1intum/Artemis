import { describe, expect, it } from 'vitest';
import { programmingExerciseBuildDownloadsWarning } from './programming-exercise-build-downloads-warning.util';

describe('programmingExerciseBuildDownloadsWarning', () => {
    it('does not warn without a recorded download', () => {
        expect(programmingExerciseBuildDownloadsWarning(undefined)).toBeUndefined();
    });

    it('names what was downloaded and gives a remedy for every kind', () => {
        const warning = programmingExerciseBuildDownloadsWarning({
            dockerImage: 'ls1tum/artemis-maven-template:java25-3',
            megabytes: 178,
            kinds: ['GRADLE_DISTRIBUTION', 'GRADLE_DEPENDENCY'],
            details: 'Gradle 9.8.1; de.tum.cit.ase:ares:2.2.2 (+27)',
        });

        expect(warning?.messageKey).toBe('artemisApp.programmingExercise.status.buildDownloads');
        expect(warning?.messageParams).toEqual({ details: 'Gradle 9.8.1; de.tum.cit.ase:ares:2.2.2 (+27)', dockerImage: 'ls1tum/artemis-maven-template:java25-3' });
        expect(warning?.remedyKeys).toEqual([
            'artemisApp.programmingExercise.status.buildDownloadsRemedy.GRADLE_DISTRIBUTION',
            'artemisApp.programmingExercise.status.buildDownloadsRemedy.GRADLE_DEPENDENCY',
        ]);
    });

    it.each([undefined, []])('gives the general advice when the download was not classified (%s)', (kinds) => {
        const warning = programmingExerciseBuildDownloadsWarning({ dockerImage: 'image', megabytes: 40, kinds, details: '40 MB' });

        expect(warning?.remedyKeys).toEqual(['artemisApp.programmingExercise.status.buildDownloadsRemedy.UNKNOWN']);
    });

    it('escapes what the build container reported, because the translation directive renders HTML', () => {
        const warning = programmingExerciseBuildDownloadsWarning({ dockerImage: 'image<b>', megabytes: 40, details: '<a href="https://example.org">x</a> & "y"' });

        expect(warning?.messageParams).toEqual({ details: '&lt;a href=&quot;https://example.org&quot;&gt;x&lt;/a&gt; &amp; &quot;y&quot;', dockerImage: 'image&lt;b&gt;' });
    });
});
