# Website

This website is built using [Docusaurus](https://docusaurus.io/), a modern static website generator.

## Installation

```bash
npm install --global corepack   # one-time: Node.js 25+ no longer bundles Corepack
corepack enable          # one-time: activate the pnpm version pinned in package.json
pnpm install
```

The trailer videos are stored in [Git LFS](https://git-lfs.com/). Without it, your checkout contains small text files instead
of the videos, and the pages show a player that does not play anything. Install it once and download the videos:

```bash
brew install git-lfs     # or: apt install git-lfs
git lfs install
git lfs pull
```

## Local Development

```bash
pnpm start
```

This command starts a local development server and opens up a browser window. Most changes are reflected live without having to restart the server.

## Build

```bash
pnpm run build
```

This command generates the Docusaurus site in the `build` directory.

To test the build locally, you can run:

```bash
pnpm run serve
```

To build, serve and test the deployed site from the repository root, run:

```bash
pnpm install --frozen-lockfile
pnpm --dir documentation install --frozen-lockfile
pnpm run docs:build
pnpm run docs:serve
```

`pnpm run docs:test` builds the site and checks the links and redirects to the TUM AET UI component
reference, which is published from the repository of the kit.

## Deployment

We are using GitHub pages to host the website.

The develop-branch deployment is defined in [ci.yml](../.github/workflows/ci.yml).
[deploy-documentation.yml](../.github/workflows/deploy-documentation.yml) provides the manual
redeploy path; both use [ci-docs.yml](../.github/workflows/ci-docs.yml) to build the same artifact.
