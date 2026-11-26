/** Converts a scope name to the corresponding translation key. */
export function getScopeLabelKey(scope: string): string {
    return `artemisApp.userSettings.agentAccess.scopes.${scope.replace(':', '_')}`;
}
