#!/usr/bin/env bash

# Installs Artemis with the Kubernetes LocalCI build runner on a single-node k3s cluster.
#
# Run this INSIDE an Ubuntu 24.04 machine - a VM, a cloud instance, or bare metal. It installs k3s and Helm if they are
# missing, loads the three Artemis images, and installs the chart in this repository with a single-node profile.
#
# The Docker Desktop script (deployment/kubernetes/run-localci-kubernetes.sh) is a three-node acceptance harness and refuses any other
# cluster. This one targets the opposite case: one machine you own, no Gateway API, no shared storage.
#
# See documentation/docs/admin/production-setup/build-runners.mdx for the walkthrough.

set -Eeuo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
readonly REPO_ROOT
readonly RELEASE_NAME="artemis"
readonly ARTEMIS_NAMESPACE="artemis"
readonly BUILD_NAMESPACE="artemis-builds"
readonly STATE_DIRECTORY="${LOCALCI_UBUNTU_STATE_DIR:-$HOME/.artemis-localci-kubernetes}"
readonly VALUES_FILE="${STATE_DIRECTORY}/values.yaml"
readonly CREDENTIALS_FILE="${STATE_DIRECTORY}/credentials.env"

readonly MINIMUM_CPUS=6
readonly MINIMUM_MEMORY_GIB=12
readonly MINIMUM_DISK_GIB=40

# Update the release, immutable installer commit and checksum together (see Builds and Dependency Management).
readonly K3S_VERSION="v1.37.1+k3s1"
readonly K3S_INSTALLER_URL="https://raw.githubusercontent.com/k3s-io/k3s/356c025475bbefaa09cf0d7e48e8e2adbbde57db/install.sh"
readonly K3S_INSTALLER_SHA256="ed01f89fd977bf20ac1516bbebf8370bf3ddbaa55dac8aba610956a4c78cc00b"
readonly HELM_VERSION="v3.22.1"
readonly HELM_INSTALLER_URL="https://raw.githubusercontent.com/helm/helm/d6c1a0e4027caa6abc7892e7ea9f0cda7447baa3/scripts/get-helm-3"
readonly HELM_INSTALLER_SHA256="e4a604efcff328eef2b2c7e67445d609f333e3875b34420ebf4e5ae379d259bb"

COMMAND="${1:-install}"
if [[ $# -gt 0 ]]; then
    shift
fi

APPLICATION_IMAGE="artemis-localci-app:local"
HELPER_IMAGE="artemis-localci-helper:local"
JPLAG_REPOSITORY=""
IMAGE_ARCHIVE_DIRECTORY=""
NODE_PORT="30080"
CONCURRENT_BUILDS="2"
SKIP_PREFLIGHT=false

usage() {
    printf '%s\n' "Usage: ./deployment/kubernetes/install-localci-kubernetes-ubuntu.sh <command> [options]"
    printf '%s\n' ""
    printf '%s\n' "Commands:"
    printf '%s\n' "  install     Install k3s if needed, load the images, and install the chart (default)"
    printf '%s\n' "  status      Show the cluster, the Artemis pods, and the build workloads"
    printf '%s\n' "  logs        Show recent Artemis, build-agent, and build workload logs"
    printf '%s\n' "  uninstall   Remove the release and both namespaces, leaving k3s in place"
    printf '%s\n' ""
    printf '%s\n' "Installation requires INFO_OPERATORNAME, INFO_OPERATORADMINNAME and INFO_UNIVERSITYNAME for the About page."
    printf '%s\n' ""
    printf '%s\n' "Options:"
    printf '%s\n' "  --image-archive-dir <dir>  Directory holding artemis-app.tar, artemis-helper.tar and artemis-jplag.tar,"
    printf '%s\n' "                             produced on a build machine with 'docker save'."
    printf '%s\n' "  --image <ref>              Artemis image reference (default: ${APPLICATION_IMAGE})"
    printf '%s\n' "  --helper-image <ref>       Trusted helper image reference (default: ${HELPER_IMAGE})"
    printf '%s\n' "  --jplag-repository <repo>  JPlag repository without a tag. The worker uses the Artemis image tag."
    printf '%s\n' "  --node-port <port>         Port Artemis is served on (default: ${NODE_PORT})"
    printf '%s\n' "  --concurrent-builds <n>    Builds the single agent runs at once (default: ${CONCURRENT_BUILDS})"
    printf '%s\n' "  --skip-preflight           Install even if the machine is below the recommended size"
}

while [[ $# -gt 0 ]]; do
    case "$1" in
        --image-archive-dir)
            [[ $# -ge 2 ]] || { printf '%s\n' "--image-archive-dir requires a directory" >&2; exit 2; }
            IMAGE_ARCHIVE_DIRECTORY="$2"
            shift
            ;;
        --image)
            [[ $# -ge 2 ]] || { printf '%s\n' "--image requires an image reference" >&2; exit 2; }
            APPLICATION_IMAGE="$2"
            shift
            ;;
        --helper-image)
            [[ $# -ge 2 ]] || { printf '%s\n' "--helper-image requires an image reference" >&2; exit 2; }
            HELPER_IMAGE="$2"
            shift
            ;;
        --jplag-repository)
            [[ $# -ge 2 && -n "$2" && "${2##*/}" != *[:@]* ]] || { printf '%s\n' "--jplag-repository requires a repository without a tag" >&2; exit 2; }
            JPLAG_REPOSITORY="$2"
            shift
            ;;
        --node-port)
            [[ $# -ge 2 ]] || { printf '%s\n' "--node-port requires a port" >&2; exit 2; }
            NODE_PORT="$2"
            shift
            ;;
        --concurrent-builds)
            [[ $# -ge 2 ]] || { printf '%s\n' "--concurrent-builds requires a number" >&2; exit 2; }
            CONCURRENT_BUILDS="$2"
            shift
            ;;
        --skip-preflight)
            SKIP_PREFLIGHT=true
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        *)
            printf 'Unknown option: %s\n' "$1" >&2
            usage >&2
            exit 2
            ;;
    esac
    shift
done

if [[ -z "$JPLAG_REPOSITORY" ]]; then
    if [[ -n "$IMAGE_ARCHIVE_DIRECTORY" ]]; then
        JPLAG_REPOSITORY=artemis-localci-jplag
    else
        JPLAG_REPOSITORY=ghcr.io/ls1intum/artemis-jplag
    fi
fi

log() {
    printf '[artemis-k8s] %s\n' "$*"
}

fail() {
    printf '[artemis-k8s] ERROR: %s\n' "$*" >&2
    exit 1
}

require_command() {
    command -v "$1" >/dev/null 2>&1 || fail "Required command '$1' was not found"
}

# A private temporary directory and a subshell-local trap keep failed downloads and installer failures tidy.
# Verify before executing anything with elevated privileges. Never fetch the expected checksum at install time.
run_verified_installer() (
    local url="$1" expected_sha256="$2" temporary_directory
    shift 2
    require_command curl
    require_command sha256sum
    temporary_directory="$(mktemp -d)" || fail "Cannot create an installer directory"
    trap 'rm -rf "$temporary_directory"' EXIT
    curl --fail --silent --show-error --location --proto '=https' --proto-redir '=https' \
        "$url" --output "$temporary_directory/installer" || fail "Installer download failed: $url"
    printf '%s  %s\n' "$expected_sha256" "$temporary_directory/installer" | sha256sum -c - >/dev/null \
        || fail "Installer checksum mismatch: $url"
    sudo "$@" "$temporary_directory/installer"
)

# k3s writes a root-owned kubeconfig, so every kubectl and helm call goes through sudo with it pointed at that file
# rather than asking the operator to copy it into their home directory first.
kube() {
    sudo env KUBECONFIG=/etc/rancher/k3s/k3s.yaml "$@"
}

check_preflight() {
    local os_id os_version cpus memory_gib disk_gib
    os_id="$(. /etc/os-release && printf '%s' "$ID")"
    os_version="$(. /etc/os-release && printf '%s' "$VERSION_ID")"
    if [[ "$os_id" != "ubuntu" || "$os_version" != "24.04" ]]; then
        log "WARNING: this script is tested on Ubuntu 24.04, found ${os_id} ${os_version}"
    fi

    cpus="$(nproc)"
    memory_gib=$(( $(awk '/MemTotal/ {print $2}' /proc/meminfo) / 1024 / 1024 ))
    disk_gib="$(df -BG --output=avail / | tail -1 | tr -dc '0-9')"

    if [[ "$SKIP_PREFLIGHT" == true ]]; then
        log "Skipping the size check on request (${cpus} CPUs, ${memory_gib} GiB memory, ${disk_gib} GiB free disk)"
        return
    fi
    (( cpus >= MINIMUM_CPUS )) || fail "At least ${MINIMUM_CPUS} CPUs are needed; found ${cpus}. Pass --skip-preflight to install anyway."
    (( memory_gib >= MINIMUM_MEMORY_GIB )) || fail "At least ${MINIMUM_MEMORY_GIB} GiB of memory are needed; found ${memory_gib} GiB. Pass --skip-preflight to install anyway."
    (( disk_gib >= MINIMUM_DISK_GIB )) || fail "At least ${MINIMUM_DISK_GIB} GiB of free disk are needed; found ${disk_gib} GiB. Pass --skip-preflight to install anyway."
    log "Validated the machine: ${cpus} CPUs, ${memory_gib} GiB memory, ${disk_gib} GiB free disk"
}

install_k3s() {
    if command -v k3s >/dev/null 2>&1; then
        log "k3s is already installed"
    else
        # Traefik is disabled because this install is reached through a NodePort, and an unused ingress controller
        # would only take memory away from the builds.
        log "Installing k3s ${K3S_VERSION}"
        run_verified_installer "$K3S_INSTALLER_URL" "$K3S_INSTALLER_SHA256" \
            env "INSTALL_K3S_VERSION=$K3S_VERSION" \
            INSTALL_K3S_EXEC='server --disable=traefik --write-kubeconfig-mode=0600' sh
    fi

    local attempt
    for attempt in $(seq 1 60); do
        if kube kubectl get nodes >/dev/null 2>&1; then
            break
        fi
        if (( attempt == 60 )); then
            fail "k3s did not become reachable; check 'sudo systemctl status k3s'"
        fi
        sleep 2
    done
    kube kubectl wait --for=condition=Ready node --all --timeout=180s >/dev/null
    log "k3s is ready: $(kube kubectl get nodes --no-headers | awk '{print $1, $5}')"
}

install_helm() {
    if command -v helm >/dev/null 2>&1; then
        log "Helm is already installed"
        return
    fi
    log "Installing Helm ${HELM_VERSION}"
    run_verified_installer "$HELM_INSTALLER_URL" "$HELM_INSTALLER_SHA256" \
        env "DESIRED_VERSION=$HELM_VERSION" VERIFY_CHECKSUM=true bash >/dev/null
}

load_images() {
    local jplag_image="${JPLAG_REPOSITORY}:${APPLICATION_IMAGE##*:}"
    if [[ -z "$IMAGE_ARCHIVE_DIRECTORY" ]]; then
        log "No image archive directory given; the cluster will pull ${APPLICATION_IMAGE}, ${HELPER_IMAGE} and ${jplag_image} from their registries"
        return
    fi
    local application_archive="${IMAGE_ARCHIVE_DIRECTORY}/artemis-app.tar"
    local helper_archive="${IMAGE_ARCHIVE_DIRECTORY}/artemis-helper.tar"
    local jplag_archive="${IMAGE_ARCHIVE_DIRECTORY}/artemis-jplag.tar"
    [[ -f "$application_archive" ]] || fail "Missing ${application_archive}. Create it on a build machine with: docker save ${APPLICATION_IMAGE} -o artemis-app.tar"
    [[ -f "$helper_archive" ]] || fail "Missing ${helper_archive}. Create it on a build machine with: docker save ${HELPER_IMAGE} -o artemis-helper.tar"
    [[ -f "$jplag_archive" ]] || fail "Missing ${jplag_archive}. Create it on a build machine with: docker save ${jplag_image} -o artemis-jplag.tar"

    log "Importing the Artemis image into the k3s image store"
    sudo k3s ctr images import "$application_archive" >/dev/null
    log "Importing the trusted helper image into the k3s image store"
    sudo k3s ctr images import "$helper_archive" >/dev/null
    log "Importing the JPlag worker image into the k3s image store"
    sudo k3s ctr images import "$jplag_archive" >/dev/null
}

generate_credentials() {
    mkdir -p "$STATE_DIRECTORY"
    chmod 700 "$STATE_DIRECTORY"
    if [[ -f "$CREDENTIALS_FILE" ]]; then
        if ! grep -q '^REDIS_PASSWORD=' "$CREDENTIALS_FILE"; then
            require_command openssl
            printf 'REDIS_PASSWORD=%s\n' "$(openssl rand -hex 24)" >>"$CREDENTIALS_FILE"
        fi
        if ! grep -q '^JPLAG_REDIS_PASSWORD=' "$CREDENTIALS_FILE"; then
            require_command openssl
            printf 'JPLAG_REDIS_PASSWORD=%s\n' "$(openssl rand -hex 24)" >>"$CREDENTIALS_FILE"
        fi
        log "Reusing the credentials in ${CREDENTIALS_FILE}"
        return
    fi
    require_command openssl
    log "Generating credentials in ${CREDENTIALS_FILE}"
    {
        printf 'ARTEMIS_ADMIN_PASSWORD=%s\n' "$(openssl rand -base64 24 | tr -d '\n/+=' | cut -c1-24)"
        printf 'ARTEMIS_JWT_BASE64_SECRET=%s\n' "$(openssl rand -base64 64 | tr -d '\n')"
        printf 'POSTGRES_PASSWORD=%s\n' "$(openssl rand -base64 24 | tr -d '\n/+=' | cut -c1-24)"
        printf 'REDIS_PASSWORD=%s\n' "$(openssl rand -base64 24 | tr -d '\n/+=' | cut -c1-24)"
        printf 'JPLAG_REDIS_PASSWORD=%s\n' "$(openssl rand -hex 24)"
        printf 'BROKER_PASSWORD=%s\n' "$(openssl rand -base64 24 | tr -d '\n/+=' | cut -c1-24)"
    } >"$CREDENTIALS_FILE"
    chmod 600 "$CREDENTIALS_FILE"
}

write_values_file() {
    local node_address
    node_address="$(kube kubectl get nodes -o jsonpath='{.items[0].status.addresses[?(@.type=="InternalIP")].address}')"
    # shellcheck disable=SC1090
    . "$CREDENTIALS_FILE"

    cat >"$VALUES_FILE" <<EOF
# Generated by install-localci-kubernetes-ubuntu.sh. Edit and re-run 'install' to apply changes.
image:
  repository: ${APPLICATION_IMAGE%:*}
  tag: "${APPLICATION_IMAGE##*:}"
  pullPolicy: IfNotPresent

artemis:
  # One core node. A second one would need ReadWriteMany storage, which a single-node k3s does not provide.
  replicaCount: 1
  service:
    type: NodePort
    nodePort: ${NODE_PORT}
  config:
    # Build agents clone LocalVC repositories through this URL, so it has to be the address of this machine rather
    # than localhost, which inside a build pod would mean the pod itself.
    serverUrl: http://${node_address}:${NODE_PORT}
    operator:
      name: |2-
        ${INFO_OPERATORNAME//$'\n'/$'\n        '}
      adminName: |2-
        ${INFO_OPERATORADMINNAME//$'\n'/$'\n        '}
      universityName: |2-
        ${INFO_UNIVERSITYNAME//$'\n'/$'\n        '}
    admin:
      username: artemis_admin
      password: "${ARTEMIS_ADMIN_PASSWORD}"
    jwtBase64Secret: "${ARTEMIS_JWT_BASE64_SECRET}"
    # Served over plain HTTP, so a Secure cookie would never be sent back by the browser. Put TLS in front of this
    # before exposing it beyond the machine, and set this back to true.
    secureCookies: false

sharedStorage:
  # A single core node owns the volume, so k3s' local-path provisioner is enough.
  accessMode: ReadWriteOnce
  size: 20Gi

postgresql:
  deploy: true
  auth:
    database: Artemis
    username: Artemis
    password: "${POSTGRES_PASSWORD}"
  persistence:
    accessMode: ReadWriteOnce
    size: 10Gi

jplag:
  repository: "${JPLAG_REPOSITORY}"

redis:
  password: "${REDIS_PASSWORD}"
  jplagPassword: "${JPLAG_REDIS_PASSWORD}"

broker:
  deploy: true
  auth:
    username: guest
    password: "${BROKER_PASSWORD}"

gateway:
  # Reached through the NodePort above instead.
  enabled: false
  create: false
  ssh:
    mode: none

buildAgents:
  enabled: true
  replicaCount: 1
  concurrentBuildsPerAgent: ${CONCURRENT_BUILDS}
  namespace: ${BUILD_NAMESPACE}
  createNamespace: true
  # Exercise images install packages as root and network isolation needs NET_ADMIN, neither of which the baseline
  # Pod Security profile allows. Only the build namespace is affected.
  podSecurityLevel: privileged
  helperImage:
    repository: ${HELPER_IMAGE%:*}
    tag: "${HELPER_IMAGE##*:}"
    pullPolicy: IfNotPresent
  defaultResources:
    cpu: "2"
    memory: 2Gi
    ephemeralStorage: 4Gi
EOF
    chmod 600 "$VALUES_FILE"
    log "Wrote ${VALUES_FILE}"
}

install_chart() {
    log "Installing the chart (this pulls PostgreSQL, Valkey, and the broker on a first run)"
    kube helm upgrade --install "$RELEASE_NAME" "${REPO_ROOT}/deployment/helm/artemis" \
        --namespace "$ARTEMIS_NAMESPACE" \
        --create-namespace \
        --values "$VALUES_FILE" \
        --wait \
        --timeout 25m
}

wait_for_agent() {
    local attempt
    for attempt in $(seq 1 120); do
        if kube kubectl -n "$ARTEMIS_NAMESPACE" get pods --selector app.kubernetes.io/component=build-agent \
            -o jsonpath='{.items[*].status.containerStatuses[*].ready}' 2>/dev/null | grep -q true; then
            log "The build agent is ready"
            return
        fi
        sleep 5
    done
    fail "The build agent did not become ready; run './deployment/kubernetes/install-localci-kubernetes-ubuntu.sh logs'"
}

print_summary() {
    local node_address
    node_address="$(kube kubectl get nodes -o jsonpath='{.items[0].status.addresses[?(@.type=="InternalIP")].address}')"
    # shellcheck disable=SC1090
    . "$CREDENTIALS_FILE"
    printf '\n'
    log "Artemis is available at http://${node_address}:${NODE_PORT}"
    log "  administrator: artemis_admin / ${ARTEMIS_ADMIN_PASSWORD}"
    log "  credentials:   ${CREDENTIALS_FILE}"
    log "  values:        ${VALUES_FILE}"
    log "  build Jobs:    sudo k3s kubectl -n ${BUILD_NAMESPACE} get jobs,pods"
    printf '\n'
}

show_status() {
    require_command kubectl || true
    log "Node"
    kube kubectl get nodes -o wide
    log "Artemis workloads"
    kube kubectl -n "$ARTEMIS_NAMESPACE" get pods -o wide
    log "Build workloads"
    kube kubectl -n "$BUILD_NAMESPACE" get jobs,pods -o wide 2>/dev/null || true
}

show_logs() {
    log "Recent Artemis core logs"
    kube kubectl -n "$ARTEMIS_NAMESPACE" logs --selector app.kubernetes.io/component=artemis --all-containers --prefix --tail=150 || true
    log "Recent build-agent logs"
    kube kubectl -n "$ARTEMIS_NAMESPACE" logs --selector app.kubernetes.io/component=build-agent --all-containers --prefix --tail=150 || true
    log "Recent build workload logs"
    kube kubectl -n "$BUILD_NAMESPACE" logs --selector artemis.cit.tum.de/managed=true --all-containers --prefix --tail=100 2>/dev/null || true
    log "Recent warning events"
    kube kubectl get events --all-namespaces --field-selector type=Warning --sort-by=.lastTimestamp | tail -40 || true
}

uninstall() {
    log "Removing the release and both namespaces; k3s itself is left installed"
    kube helm uninstall "$RELEASE_NAME" --namespace "$ARTEMIS_NAMESPACE" --ignore-not-found --wait || true
    kube kubectl delete namespace "$BUILD_NAMESPACE" --ignore-not-found --wait=false || true
    kube kubectl delete namespace "$ARTEMIS_NAMESPACE" --ignore-not-found --wait=false || true
    log "Run 'sudo /usr/local/bin/k3s-uninstall.sh' to remove k3s as well"
}

case "$COMMAND" in
    install)
        for setting in INFO_OPERATORNAME INFO_OPERATORADMINNAME INFO_UNIVERSITYNAME; do
            [[ ${!setting:-} =~ [^[:space:]] ]] || fail "Set $setting to the installation's About page value before running install."
        done
        check_preflight
        install_k3s
        install_helm
        load_images
        generate_credentials
        write_values_file
        install_chart
        wait_for_agent
        print_summary
        ;;
    status)
        show_status
        ;;
    logs)
        show_logs
        ;;
    uninstall)
        uninstall
        ;;
    -h|--help|help)
        usage
        ;;
    *)
        printf 'Unknown command: %s\n' "$COMMAND" >&2
        usage >&2
        exit 2
        ;;
esac
