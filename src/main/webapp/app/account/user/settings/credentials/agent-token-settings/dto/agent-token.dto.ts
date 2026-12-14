/** An agent token as listed in the settings. The secret is never part of it. */
export interface AgentTokenDTO {
    id: number;
    name: string;
    /** The first characters of the secret, to tell tokens apart. */
    tokenPrefix: string;
    scopes: string[];
    createdDate: string;
    expiryDate: string;
    lastUsedDate?: string;
}

export interface CreateAgentTokenDTO {
    name: string;
    scopes: string[];
    expiresInDays?: number;
}

/** The response to creating a token. The secret is available only in this response. */
export interface CreatedAgentTokenDTO {
    token: AgentTokenDTO;
    secret: string;
}
