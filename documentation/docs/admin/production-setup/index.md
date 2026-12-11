---
id: index
title: Production Setup
sidebar_label: Production Setup
last_reviewed: 2026-11-30
---

For a local evaluation, follow [Try Artemis](/about/try). For a first production installation, start with the
[university example in the Artemis Ansible Collection](https://github.com/ls1intum/artemis-ansible-collection/tree/bd35f3743c76716d83fb94578251ff78dc386c68/examples/university).
It shows the required inventory settings for a core server and a separate worker for student builds. The example pins
the deployment versions and describes the TLS ingress and secrets the university supplies.

Before opening a course, complete the [hardening checklist](/admin/production-setup/hardening-checklist) and rehearse
recovering a graded exercise from backup. You can enable [extension services](/admin/extensions-setup) later.

We recommend using the [Artemis Ansible Collection](https://github.com/ls1intum/artemis-ansible-collection) for
setting up Artemis in production. The collection provides a set of Ansible roles that automate the setup of Artemis,
including the required external system with sane configuration defaults.

[Deploy the diagram renderer](/admin/production-setup/diagram-renderer) for exercise diagrams and Hyperion problem-statement validation.

## Upgrade core and build agents

Use the same release or CI commit for every node. Dedicated core nodes run
`Artemis-core.war`. Standalone LocalCI agents run `Artemis-buildagent.war`.
Installations that combine both profiles in one JVM use the universal `Artemis.war`.
Before an upgrade or rollback, suspend new submissions and drain queued builds,
running builds and pending results. Drain AI generation and pending deliveries
on installations with generation workers. Take deployment and database backups
appropriate to the release's migrations. If the Redis data schema changes, back up the store and
stop all Artemis processes before starting the new release, as described in the
[distributed-data upgrade procedure](/admin/production-setup/distributed-data#prepare-an-upgrade).

In the **Deploy Artemis with Ansible** workflow, enter the CI branch and exact commit SHA,
or enter a numeric release tag. For a rollback to a universal release, enter that tag and
select **Use the universal WAR of the specified rollback release**. The workflow resolves
the inventory group for the selected environment. For a CI commit that predates role WARs,
it verifies the universal artifact from the same run and selects its exact versioned filename.
Before stopping a service, the deployment playbook checks every host's role and verifies the selected WARs.

To deploy directly, use a checkout of [artemis-ansible](https://github.com/ls1intum/artemis-ansible)
that includes the role WAR playbook. Install its dependencies and select the inventory cluster
and version-update playbook for the target environment. The following command deploys a release to staging1.

```bash
wrapper="$PWD/playbooks/role-wars"
update="$PWD/playbooks/artemis-staging1/nodes-version-update.yml"
args=(-e "@$wrapper/role-wars.yml" -e artemis_cluster=artemis_staging1 -e "artemis_update_playbook=$update")
ansible-playbook "$wrapper/deploy-role-wars.yml" "${args[@]}" -e "artemis_release=$RELEASE"
```

For CI, extract the `Artemis-role-wars` artifact from one run into its own directory and
replace the last argument with `-e "artemis_war_directory=$WAR_DIRECTORY"`, using an absolute path.
Add `--tags preflight` to check the inputs on the controller without running the deployment.
The collection installs the selected executable at its existing systemd path, saves
the previous WAR with the `.old` suffix, and waits for node 1 before restarting other nodes.
For a universal rollback, append `-e artemis_universal_rollback=true` to the release command.
If that release predates `SHA256SUMS`, the playbook requires GitHub's SHA-256 digest for its
`Artemis.war` release asset. Dedicated releases and local CI artifacts require a checksum manifest.
For an older universal release that also lacks a GitHub digest, supply an independently
verified backup as `Artemis.war` alongside its trusted `SHA256SUMS`. Use
`artemis_war_directory` and `artemis_universal_rollback=true` for the local deployment.

After core reports healthy, verify the build agent appears in administration. Submit a
programming exercise and check its logs, feedback and result. For a pool with AI Workers,
verify a recent heartbeat, a free `hyperion-generation` slot and a completed generation
before reopening admission. See [AI Worker operations](/admin/aiworker).

## Compose test servers

The test-server Compose files use the core image for HTTP and Git. LocalCI stacks run
`artemis-app-buildagent` with its own workspace and generated SSH key. Only the agent
mounts the grading Docker socket. The core nodes and agent connect to the same Valkey
service. Set its password through `REDIS_PASSWORD`. Set `NGINX_PUBLIC_HOSTNAME` to the test server's public DNS name so
agent SSH clones go through nginx inside the application network. The collection provisions a worker-only environment file with the runner limits, proxy, image cleanup and Git settings.
Each LocalCI core reads its own Spring profiles with the worker profiles removed. The test-server workflow refreshes these files
before switching images. To prepare them manually after changing the common or per-node environment, run the following command
on the test host. Set `ARTEMIS_NODE_1_ENV_FILE` and `ARTEMIS_NODE_2_ENV_FILE` if their paths differ from
`node1.env` and `node2.env` alongside the common file.

```bash
deployment/docker/prepare-test-server-agent.sh "$ARTEMIS_ENV_FILE"
```

An explicitly supplied `ARTEMIS_BUILDAGENT_ENV_FILE` selects a separately maintained runner configuration. The agent starts with
a 512 MiB maximum heap and one concurrent build. On multi-node hosts, measure peak memory
for both core nodes, the agent and a representative build container before increasing concurrency.
In a two-core arm64 smoke run with 1 GiB core heaps and one C build slot, Docker reported
1.80 and 1.60 GiB for the core nodes and 491 MiB for the agent just after grading a submission.
These figures exclude the database, broker, Valkey, nginx and the build container. On arm64 hosts,
set `ARTEMIS_CONTINUOUSINTEGRATION_IMAGEARCHITECTURE=arm64` in the runner configuration.

Keep the deployed Compose revision, its environment files and the immutable image tag for
rollback. The Ansible-installed test-server helper checks out a branch's tip. When rolling back
through Helios across the role split, select a branch whose tip has the previous topology.
For an exact-checkout rollback on the host, start in the previous checkout, set `COMPOSE_PROJECT_NAME` to the existing project
name, `COMPOSE_FILE` to the previous topology (including any overlays in deployment order), and use the saved environment with its
previous `ARTEMIS_DOCKER_TAG`. Pull the required images before replacing containers:

```bash
export COMPOSE_PROJECT_NAME COMPOSE_FILE
stack=(docker compose --env-file .env --env-file "$SAVED_DOCKER_ENV")
"${stack[@]}" config --quiet
"${stack[@]}" pull
"${stack[@]}" up -d --no-build --remove-orphans
"${stack[@]}" exec nginx nginx -s reload
```

For a rollback across the role split, the previous Compose revision selects the universal
image and restores the combined profiles. Use the same database and application data
volumes, and follow the database restore procedure if the older release requires it.
