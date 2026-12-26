export interface GetUserSshPublicKeyDTO {
    id: number;
    label: string;
    publicKey: string;
    keyHash: string;
    creationDate: string;
    lastUsedDate?: string;
    expiryDate?: string;
}
