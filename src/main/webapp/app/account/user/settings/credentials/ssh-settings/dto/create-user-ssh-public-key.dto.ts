export interface CreateUserSshPublicKeyDTO {
    publicKey: string;
    label?: string;
    expiryDate?: string;
}
