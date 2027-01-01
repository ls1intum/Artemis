import { onlineIdeExperienceLevelByValue } from 'app/exercise/shared/util/enum-by-value.util';
import { AuxiliaryRepository } from 'app/programming/shared/entities/programming-exercise-auxiliary-repository-model';
import { ProgrammingExerciseBuildConfig } from 'app/programming/shared/entities/programming-exercise-build.config';
import { BuildConfigAdvancedSettings } from 'app/programming/shared/entities/programming-exercise-build-advanced-settings';
import { convertDateStringFromServer } from 'app/foundation/util/date.utils';
import { AuxiliaryRepositorySnapshot } from 'app/openapi/model/auxiliary-repository-snapshot';
import { BuildConfigAdvancedSettings as BuildConfigAdvancedSettingsResponse } from 'app/openapi/model/build-config-advanced-settings';
import { ProgrammingExerciseBuildConfigSnapshot } from 'app/openapi/model/programming-exercise-build-config-snapshot';

export const toAuxiliaryRepositories = (repositories?: AuxiliaryRepositorySnapshot[]): AuxiliaryRepository[] | undefined => {
    if (!repositories) {
        return undefined;
    }
    return repositories.map((repository) => {
        const aux = new AuxiliaryRepository();
        aux.id = repository.id;
        aux.name = repository.name;
        aux.checkoutDirectory = repository.checkoutDirectory;
        aux.description = repository.description;
        aux.repositoryUri = repository.repositoryUri;
        return aux;
    });
};

const toAdvancedSettings = (snapshot?: BuildConfigAdvancedSettingsResponse): BuildConfigAdvancedSettings | undefined => {
    const start = convertDateStringFromServer(snapshot?.buildTimeWindow?.start);
    const end = convertDateStringFromServer(snapshot?.buildTimeWindow?.end);
    return start || end ? { buildTimeWindow: { start, end } } : undefined;
};

// Note: `branch` is intentionally not mapped — it is not an editable field on the
// exercise edit page and has no corresponding property on ProgrammingExerciseBuildConfig.
export const toBuildConfig = (snapshot?: ProgrammingExerciseBuildConfigSnapshot): ProgrammingExerciseBuildConfig | undefined => {
    if (!snapshot) {
        return undefined;
    }
    const buildConfig = new ProgrammingExerciseBuildConfig();
    buildConfig.sequentialTestRuns = snapshot.sequentialTestRuns;
    buildConfig.buildPlanConfiguration = snapshot.buildPlanConfiguration;
    buildConfig.buildScript = snapshot.buildScript;
    buildConfig.checkoutSolutionRepository = snapshot.checkoutSolutionRepository;
    buildConfig.testCheckoutPath = snapshot.testCheckoutPath;
    buildConfig.assignmentCheckoutPath = snapshot.assignmentCheckoutPath;
    buildConfig.solutionCheckoutPath = snapshot.solutionCheckoutPath;
    buildConfig.timeoutSeconds = snapshot.timeoutSeconds;
    buildConfig.dockerFlags = snapshot.dockerFlags;
    buildConfig.theiaImage = snapshot.theiaImage;
    buildConfig.onlineIdeExperienceLevel = snapshot.onlineIdeExperienceLevel && onlineIdeExperienceLevelByValue[snapshot.onlineIdeExperienceLevel];
    buildConfig.allowBranching = snapshot.allowBranching;
    buildConfig.branchRegex = snapshot.branchRegex ?? buildConfig.branchRegex;
    buildConfig.advancedSettings = toAdvancedSettings(snapshot.advancedSettings);
    return buildConfig;
};
