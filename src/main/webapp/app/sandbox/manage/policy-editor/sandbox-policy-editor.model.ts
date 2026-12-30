import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { SandboxCommandPermission } from 'app/openapi/model/sandbox-command-permission';
import { SandboxFilePermission } from 'app/openapi/model/sandbox-file-permission';
import { SandboxNetworkPermission } from 'app/openapi/model/sandbox-network-permission';
import { SandboxPackagePermission } from 'app/openapi/model/sandbox-package-permission';
import { SandboxPolicies } from 'app/openapi/model/sandbox-policies';
import { SandboxPolicy } from 'app/openapi/model/sandbox-policy';
import { SandboxPolicyCommit } from 'app/openapi/model/sandbox-policy-commit';
import { SandboxPolicyDocument } from 'app/openapi/model/sandbox-policy-document';
import { SandboxThreadPermission } from 'app/openapi/model/sandbox-thread-permission';

/**
 * The policies as the editor works with them. The generated models of the server answer leave every field optional; the server always sends the fields of a
 * permission, so the editor reads them once into these types, with the fields of a row required, and sends them back as they are.
 */

export type FilePermission = Required<SandboxFilePermission>;

export type NetworkPermission = Required<SandboxNetworkPermission>;

export interface CommandPermission extends SandboxCommandPermission {
    command: string;
}

export type ThreadPermission = Required<SandboxThreadPermission>;

export type PackagePermission = Required<SandboxPackagePermission>;

/** A policy file as an editable document, see {@link SandboxPolicyDocument}. */
export interface PolicyDocument extends SandboxPolicyDocument {
    policyPath: string;
    files?: FilePermission[];
    network?: NetworkPermission[];
    commands?: CommandPermission[];
    threads?: ThreadPermission[];
    packages?: PackagePermission[];
}

/** A policy file as loaded, see {@link SandboxPolicy}. */
export interface PolicyFile extends SandboxPolicy {
    policyPath: string;
    document?: PolicyDocument;
}

/** The policies of the tests repository with the commit they were read from, see {@link SandboxPolicies}. */
export interface LoadedPolicies extends SandboxPolicies {
    lastCommit?: SandboxPolicyCommit;
    policies?: PolicyFile[];
    newPolicyTemplate?: PolicyDocument;
}

/** @returns the document with every field of its rows set; a field the server left out is empty or false */
export function toPolicyDocument(document: SandboxPolicyDocument): PolicyDocument {
    return cloneWith(document, {
        policyPath: document.policyPath ?? '',
        files: document.files?.map((file) => ({
            path: file.path ?? '',
            read: !!file.read,
            overwrite: !!file.overwrite,
            create: !!file.create,
            execute: !!file.execute,
            delete: !!file.delete,
        })),
        network: document.network?.map((endpoint) => ({
            host: endpoint.host ?? '',
            port: endpoint.port ?? 0,
            open: !!endpoint.open,
            send: !!endpoint.send,
            receive: !!endpoint.receive,
        })),
        commands: document.commands?.map((command) => ({ command: command.command ?? '', arguments: command.arguments ?? [] })),
        threads: document.threads?.map((thread) => ({ threadClass: thread.threadClass ?? '', maxThreads: thread.maxThreads ?? 0 })),
        packages: document.packages?.map((permission) => ({ packageName: permission.packageName ?? '' })),
    });
}

/** @returns the policies as the editor works with them, see {@link toPolicyDocument} */
export function toLoadedPolicies(policies: SandboxPolicies): LoadedPolicies {
    return cloneWith(policies, {
        policies: policies.policies?.map((policy) =>
            cloneWith(policy, { policyPath: policy.policyPath ?? '', document: policy.document ? toPolicyDocument(policy.document) : undefined }),
        ),
        newPolicyTemplate: policies.newPolicyTemplate ? toPolicyDocument(policies.newPolicyTemplate) : undefined,
    });
}
