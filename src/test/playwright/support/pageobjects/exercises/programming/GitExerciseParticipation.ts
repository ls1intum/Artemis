import { BrowserContext } from '@playwright/test';
import { GitCloneMethod, ProgrammingExerciseOverviewPage } from './ProgrammingExerciseOverviewPage';
import { UserCredentials } from '../../../users';
import { gitClient, SSH_KEY_NAMES, SSH_KEYS_PATH, SshEncryptionAlgorithm } from './GitClient';
import fs from 'fs/promises';
import path from 'path';
import { BASE_API } from '../../../constants';
import { SimpleGit } from 'simple-git';
import { ProgrammingExerciseSubmission } from './OnlineEditorPage';
import { Fixtures } from '../../../../fixtures/fixtures';
import { createFileWithContent } from '../../../utils';

export class GitExerciseParticipation {
    static async makeSubmission(
        programmingExerciseOverview: ProgrammingExerciseOverviewPage,
        student: UserCredentials,
        submission: any,
        commitMessage: string,
        cloneMethod: GitCloneMethod = GitCloneMethod.https,
        sshAlgorithm: SshEncryptionAlgorithm = SshEncryptionAlgorithm.ed25519,
    ) {
        await programmingExerciseOverview.openCloneMenu(cloneMethod);
        let repoUrl = await programmingExerciseOverview.copyCloneUrl(cloneMethod);
        await programmingExerciseOverview.closeCloneMenu();

        if (cloneMethod === GitCloneMethod.https) {
            // Force username + password into the URL userinfo deterministically. The scraped clone URL may
            // already carry a VCS-access-token userinfo: the code button embeds `login:token@` whenever the
            // "with token" toggle is (or was) active, and under the popover's async re-render the plain-HTTPS
            // URL is occasionally read mid-toggle. A naive `replace(username, username:password)` would then
            // mangle the credential into `login:password:token@`, so the password clone sends a token, which
            // LocalVC rejects as "Invalid password". Overwriting the whole userinfo guarantees password auth.
            const parsedUrl = new URL(repoUrl);
            parsedUrl.username = student.username!;
            parsedUrl.password = student.password!;
            repoUrl = parsedUrl.toString();
        }
        // Mask the embedded credentials when logging the clone URL.
        console.log(`Cloning repository from ${repoUrl.replace(/\/\/[^@/]*@/, '//<credentials>@')}`);
        const urlParts = repoUrl.split('/');
        const repoName = urlParts[urlParts.length - 1];
        let exerciseRepo;
        try {
            if (cloneMethod == GitCloneMethod.ssh) {
                exerciseRepo = await gitClient.cloneRepo(repoUrl, repoName, SSH_KEY_NAMES[sshAlgorithm]);
            } else {
                exerciseRepo = await gitClient.cloneRepo(repoUrl, repoName);
            }
            console.log(`Cloned repository successfully. Pushing files...`);
            await GitExerciseParticipation.pushGitSubmissionFiles(exerciseRepo, repoName, student, submission, commitMessage);
        } finally {
            // Remove the local directory even if cloning or pushing fails at some stage
            await fs.rm(`./test-exercise-repos/${repoName}`, { recursive: true, force: true });
        }
    }

    /**
     * Reads the public key of the test key pair for the given algorithm.
     */
    static async readSshPublicKey(sshAlgorithm: SshEncryptionAlgorithm) {
        return fs.readFile(path.join(SSH_KEYS_PATH, `${SSH_KEY_NAMES[sshAlgorithm]}.pub`), 'utf8');
    }

    static async setupSSHCredentials(context: BrowserContext, sshAlgorithm: SshEncryptionAlgorithm) {
        console.log(`Setting up SSH credentials with key ${SSH_KEY_NAMES[sshAlgorithm]}`);
        const page = await context.newPage();
        const sshKey = await GitExerciseParticipation.readSshPublicKey(sshAlgorithm);
        await page.goto('/user-settings/credentials');
        await page.getByTestId('addNewSshKeyButton').click();
        await page.getByTestId('sshKeyField').fill(sshKey);
        const responsePromise = page.waitForResponse(`${BASE_API}/programming/ssh-settings/public-keys`);
        await page.getByTestId('saveSshKeyButton').click();
        const response = await responsePromise;
        await page.close();
        return response.status();
    }

    /**
     * Helper function to make a submission to a git repository.
     * @param exerciseRepo - The git repository to which the submission should be made.
     * @param exerciseRepoName - The name of the git repository.
     * @param user - The user who is making the submission.
     * @param submission - The programming exercise submission to be made.
     * @param commitMessage - The commit message for the submission.
     * @param deleteFiles - Whether to delete files from the repository directory before making the submission.
     */
    private static async pushGitSubmissionFiles(
        exerciseRepo: SimpleGit,
        exerciseRepoName: string,
        user: UserCredentials,
        submission: ProgrammingExerciseSubmission,
        commitMessage: string,
        deleteFiles: boolean = true,
    ) {
        let sourcePath = '';
        if (submission.packageName) {
            const packagePath = submission.packageName.replace(/\./g, '/');
            sourcePath = `src/${packagePath}/`;
        }

        if (deleteFiles) {
            for (const fileName of submission.deleteFiles) {
                const filePath = `./${sourcePath}${fileName}`;
                await exerciseRepo.rm(filePath);
            }
        }

        for (const file of submission.files) {
            const filePath = `./${sourcePath}${file.name}`;
            const sourceCode = await Fixtures.get(file.path);
            await createFileWithContent(`./test-exercise-repos/${exerciseRepoName}/${filePath}`, sourceCode!);
            await exerciseRepo.add(`./${filePath}`);
        }

        await exerciseRepo.addConfig('user.email', `${user.username}@example.com`);
        await exerciseRepo.addConfig('user.name', user.username);
        await exerciseRepo.commit(commitMessage);
        await exerciseRepo.push();
    }
}
