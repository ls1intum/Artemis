/** Converts a scope name to the corresponding translation key. */
export function getAgentTokenScopeLabelKey(scope: string): string {
    return `artemisApp.userSettings.agentTokens.scopes.${scope.replace(':', '_')}`;
}
