import path from 'path';
import fs from 'fs';

/** JaCoCo identifies a source by package. The tests for the dedicated launchers live in core. */
export function getServerCoverageSource(filePath) {
    const javaRoot = /^src\/(?:main|core|buildagent|aiworker)\/java\//.exec(filePath)?.[0];
    const packageRoot = 'de/tum/cit/aet/artemis/';
    if (!javaRoot || !filePath.startsWith(javaRoot + packageRoot) || !filePath.endsWith('.java')) return null;

    const sourcePath = filePath.slice(javaRoot.length);
    const relativePath = sourcePath.slice(packageRoot.length);
    const separator = relativePath.indexOf('/');
    const moduleName = separator < 0 ? 'core' : relativePath.slice(0, separator);
    return { sourcePath, moduleName, testModule: javaRoot === 'src/main/java/' ? moduleName : 'core' };
}

/**
 * Returns the set of client modules that run on Vitest. The entire Angular client now runs on Vitest
 * (Jest has been removed), so every top-level module directory under src/main/webapp/app is a Vitest
 * module. Enumerating the directories keeps this correct without maintaining an explicit list.
 *
 * @param {string} projectRoot - The root directory of the project
 * @returns {Set<string>} A set of module names that use Vitest
 */
export function getVitestModules(projectRoot) {
    const appDir = path.join(projectRoot, 'src/main/webapp/app');
    if (!fs.existsSync(appDir)) {
        return new Set();
    }
    return new Set(
        fs
            .readdirSync(appDir, { withFileTypes: true })
            .filter((entry) => entry.isDirectory())
            .map((entry) => entry.name),
    );
}
