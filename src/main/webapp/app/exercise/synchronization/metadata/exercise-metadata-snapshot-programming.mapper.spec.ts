import dayjs from 'dayjs/esm';
import { describe, expect, it } from 'vitest';

import { toAuxiliaryRepositories, toBuildConfig } from 'app/exercise/synchronization/metadata/exercise-metadata-snapshot-programming.mapper';
import { AuxiliaryRepositorySnapshot } from 'app/openapi/model/auxiliary-repository-snapshot';
import { ProgrammingExerciseBuildConfigSnapshot } from 'app/openapi/model/programming-exercise-build-config-snapshot';
import { OnlineIdeExperienceLevel } from 'app/programming/shared/entities/programming-exercise-build.config';

/** The server always sends these fields, also when a stored version does not have them. */
const alwaysSent = { checkoutSolutionRepository: false, timeoutSeconds: 0, allowBranching: false };

describe('ExerciseMetadataSnapshotProgrammingMapper', () => {
    it('returns undefined when auxiliary repositories snapshot is missing', () => {
        expect(toAuxiliaryRepositories(undefined)).toBeUndefined();
    });

    it('maps auxiliary repositories', () => {
        const snapshot: AuxiliaryRepositorySnapshot[] = [
            { id: 7, name: 'repo-a', checkoutDirectory: 'dir-a', description: 'desc-a', repositoryUri: 'git@server:repo-a.git' },
            { id: 8, name: 'repo-b', checkoutDirectory: 'dir-b', description: 'desc-b', repositoryUri: 'git@server:repo-b.git' },
        ];

        const mapped = toAuxiliaryRepositories(snapshot);

        expect(mapped).toHaveLength(2);
        expect(mapped?.[0].id).toBe(7);
        expect(mapped?.[0].name).toBe('repo-a');
        expect(mapped?.[0].checkoutDirectory).toBe('dir-a');
        expect(mapped?.[0].description).toBe('desc-a');
        expect(mapped?.[0].repositoryUri).toBe('git@server:repo-a.git');
        expect(mapped?.[1].id).toBe(8);
        expect(mapped?.[1].name).toBe('repo-b');
        expect(mapped?.[1].checkoutDirectory).toBe('dir-b');
        expect(mapped?.[1].description).toBe('desc-b');
        expect(mapped?.[1].repositoryUri).toBe('git@server:repo-b.git');
    });

    it('maps an empty auxiliary repositories list to an empty result', () => {
        const mapped = toAuxiliaryRepositories([]);

        expect(mapped).toEqual([]);
    });

    it('returns undefined when build config snapshot is missing', () => {
        expect(toBuildConfig(undefined)).toBeUndefined();
    });

    it('maps build configuration snapshot with defaults', () => {
        const snapshot: ProgrammingExerciseBuildConfigSnapshot = {
            sequentialTestRuns: true,
            buildPlanConfiguration: 'Maven',
            buildScript: 'gradle test',
            checkoutSolutionRepository: true,
            testCheckoutPath: 'tests',
            assignmentCheckoutPath: 'assignment',
            solutionCheckoutPath: 'solution',
            timeoutSeconds: 120,
            dockerFlags: '--platform linux/amd64',
            theiaImage: 'theia:latest',
            onlineIdeExperienceLevel: 'EXPERT',
            allowBranching: true,
        };

        const config = toBuildConfig(snapshot);

        expect(config?.sequentialTestRuns).toBe(true);
        expect(config?.buildPlanConfiguration).toBe('Maven');
        expect(config?.buildScript).toBe('gradle test');
        expect(config?.checkoutSolutionRepository).toBe(true);
        expect(config?.testCheckoutPath).toBe('tests');
        expect(config?.assignmentCheckoutPath).toBe('assignment');
        expect(config?.solutionCheckoutPath).toBe('solution');
        expect(config?.timeoutSeconds).toBe(120);
        expect(config?.dockerFlags).toBe('--platform linux/amd64');
        expect(config?.theiaImage).toBe('theia:latest');
        expect(config?.onlineIdeExperienceLevel).toBe(OnlineIdeExperienceLevel.EXPERT);
        expect(config?.allowBranching).toBe(true);
        expect(config?.branchRegex).toBe('.*');
    });

    it('maps build configuration branch regex when provided', () => {
        const snapshot: ProgrammingExerciseBuildConfigSnapshot = {
            branchRegex: 'feature/.*',
            checkoutSolutionRepository: false,
            timeoutSeconds: 0,
            allowBranching: false,
        };

        const config = toBuildConfig(snapshot);

        expect(config?.branchRegex).toBe('feature/.*');
        expect(config?.checkoutSolutionRepository).toBe(false);
        expect(config?.allowBranching).toBe(false);
    });

    it('uses the default for an omitted branch regex', () => {
        expect(toBuildConfig(alwaysSent)?.branchRegex).toBe('.*');
    });

    it('maps the build time window of the advanced settings to dayjs objects', () => {
        const snapshot: ProgrammingExerciseBuildConfigSnapshot = {
            ...alwaysSent,
            advancedSettings: { buildTimeWindow: { start: '2026-10-01T10:00:00Z', end: '2026-10-01T12:00:00Z' } },
        };

        const window = toBuildConfig(snapshot)?.advancedSettings?.buildTimeWindow;

        expect(dayjs.isDayjs(window?.start)).toBe(true);
        expect(window?.start?.isSame(dayjs('2026-10-01T10:00:00Z'))).toBe(true);
        expect(window?.end?.isSame(dayjs('2026-10-01T12:00:00Z'))).toBe(true);
    });

    it('maps a build time window with only one bound', () => {
        const window = toBuildConfig({ ...alwaysSent, advancedSettings: { buildTimeWindow: { end: '2026-10-01T12:00:00Z' } } })?.advancedSettings?.buildTimeWindow;

        expect(window?.start).toBeUndefined();
        expect(window?.end?.isSame(dayjs('2026-10-01T12:00:00Z'))).toBe(true);
    });

    it('maps missing or empty advanced settings to no settings', () => {
        expect(toBuildConfig(alwaysSent)?.advancedSettings).toBeUndefined();
        expect(toBuildConfig({ ...alwaysSent, advancedSettings: {} })?.advancedSettings).toBeUndefined();
        expect(toBuildConfig({ ...alwaysSent, advancedSettings: { buildTimeWindow: {} } })?.advancedSettings).toBeUndefined();
    });
});
