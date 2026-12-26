#!/usr/bin/env bash
# Project the allowlisted settings from the Ansible-rendered core env file into
# a worker-only Compose env file. Do not source or log the input or its values.
set -Eeuo pipefail
source_file=${1:?Usage: prepare-test-server-agent.sh /path/to/artemis.env}
# Read the literal profile list without sourcing the rest of the environment.
active_profiles() {
    awk '
        /^[[:space:]]*SPRING_PROFILES_ACTIVE[[:space:]]*[:=]/ {
            sub(/^[^:=]*[:=][[:space:]]*/, "")
            sub(/[[:space:]]+#.*/, "")
            gsub(/["\047[:space:]]/, "")
            print
        }
    ' "$@"
}
if [[ "${2:-}" == --detect-topology ]]; then
    # The external role renders this setting in the common env file for Jenkins,
    # LocalCI and other core-only installations. Do not print any setting values.
    topology=$(active_profiles "$source_file" | awk '
        /(^|,)(localci|buildagent)(,|$)/ { print "localci"; next }
        /(^|,)core(,|$)/ { print "core"; next }
        { print "unknown" }
    ')
    case "$topology" in
        localci) ;;
        core) echo core; exit 0 ;;
        *) echo "Missing or ambiguous Spring profiles in the rendered test-server configuration" >&2; exit 1 ;;
    esac
fi
umask 077
# Both the store and the JPlag worker read this separate credential. Keep it across restarts and never copy the core's password.
jplag_file="$source_file.jplag.env"
if [[ ! -s "$jplag_file" ]]; then
    temporary=$(mktemp "$jplag_file.XXXXXXXX")
    trap 'rm -f -- "$temporary"' EXIT
    password=$(openssl rand -hex 32)
    printf 'JPLAG_REDIS_PASSWORD=%s\n' "$password" > "$temporary"
    mv -f -- "$temporary" "$jplag_file"
    unset password
fi

target="$source_file.runner.env"
temporary=$(mktemp "$target.XXXXXXXX")
trap 'rm -f -- "$temporary"' EXIT
awk '
    /^[A-Z][A-Z0-9_]*[[:space:]]*[:=]/ {
        key=$0
        sub(/[[:space:]]*[:=].*$/, "", key)
        if (key ~ /^ARTEMIS_CONTINUOUSINTEGRATION_(ALLOWPRIVILEGEESCALATION|CONTAINERSTORAGELIMIT|SPECIFYCONCURRENTBUILDS|CONCURRENTBUILDSIZE|BUILDTIMEOUTSECONDS_MAX|IMAGEARCHITECTURE|PROXIES_(USESYSTEMPROXY|DEFAULT_(HTTPPROXY|HTTPSPROXY|NOPROXY))|IMAGECLEANUP_(ENABLED|EXPIRYDAYS|CLEANUPSCHEDULETIME)|CONTAINERCLEANUP_(EXPIRYMINUTES|CLEANUPSCHEDULEMINUTES)|CONTAINERFLAGSLIMIT_(MAXCPUCOUNT|MAXMEMORY|MAXMEMORYSWAP|ALLOWEDCUSTOMNETWORKS))$/ ||
            key ~ /^ARTEMIS_VERSIONCONTROL_(BUILDAGENTUSESSH|SSHTEMPLATECLONEURL|SSHHOSTKEYVERIFICATION|BUILDAGENTCLONETIMEOUTSECONDS)$/ ||
            key ~ /^ARTEMIS_(GIT_(NAME|EMAIL)|PROGRAMMING_MAVENCENTRALMIRRORURL)$/) print
    }
' "$source_file" > "$temporary"
mv -f -- "$temporary" "$target"
# The installed collection renders the common file and node1.env / node2.env
# into the same directory. Keep each node's optional profiles and their order.
# Compose reads these one-line overrides last, after the original settings.
write_core_profiles() {
    local output=$1 fallback=$2
    shift 2
    temporary=$(mktemp "$output.XXXXXXXX")
    active_profiles "$@" | awk -v fallback="$fallback" '
        END {
            n = split($0, parts, ",")
            for (i = 1; i <= n; i++) {
                if (parts[i] == "" || parts[i] == "buildagent" || parts[i] == "aiworker") continue
                core = core (core ? "," : "") parts[i]
            }
            print "SPRING_PROFILES_ACTIVE=" (core ? core : fallback)
        }
    ' > "$temporary"
    mv -f -- "$temporary" "$output"
}
primary_profiles=prod,core,localvc,localci,scheduling,docker
secondary_profiles=prod,core,localvc,localci,docker
write_core_profiles "$source_file.core.env" "$primary_profiles" "$source_file"
directory=$(dirname -- "$source_file")
primary=${ARTEMIS_NODE_1_ENV_FILE:-$directory/node1.env}
secondary=${ARTEMIS_NODE_2_ENV_FILE:-$directory/node2.env}
if [[ -f "$primary" ]]; then write_core_profiles "$primary.core.env" "$primary_profiles" "$source_file" "$primary"; fi
if [[ -f "$secondary" ]]; then write_core_profiles "$secondary.core.env" "$secondary_profiles" "$source_file" "$secondary"; fi
if [[ "${2:-}" == --detect-topology ]]; then echo localci; fi
