import { Service } from '@angular/core';
import { BaseApiHttpService } from 'app/foundation/service/base-api-http.service';
import { AgentTokenDTO, CreateAgentTokenDTO, CreatedAgentTokenDTO } from 'app/account/user/settings/credentials/agent-access-settings/dto/agent-token.dto';

@Service()
export class AgentTokenApiService extends BaseApiHttpService {
    private readonly basePath = 'account';

    async getTokens(): Promise<AgentTokenDTO[]> {
        return await this.get<AgentTokenDTO[]>(`${this.basePath}/agent-tokens`);
    }

    async getScopes(): Promise<string[]> {
        return await this.get<string[]>(`${this.basePath}/agent-token-scopes`);
    }

    async createToken(request: CreateAgentTokenDTO): Promise<CreatedAgentTokenDTO> {
        return await this.post<CreatedAgentTokenDTO>(`${this.basePath}/agent-tokens`, request);
    }

    async revokeToken(tokenId: number): Promise<void> {
        return await this.delete(`${this.basePath}/agent-tokens/${tokenId}`);
    }
}
