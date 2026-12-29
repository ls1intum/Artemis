package config

import (
	"strings"
	"testing"
	"time"
)

// readTest parses the given settings like an environment, but it does not refuse
// unknown names.
func readTest(environment map[string]string) (Config, error) {
	return parse(func(key string) (string, bool) { value, ok := environment[key]; return value, ok }, "abcdef1")
}

// With only the required setting the agent behaves like the Java profile.
func TestProfileDefaults(t *testing.T) {
	config, err := readTest(map[string]string{versionControlPrefix + "URL": "https://core"})
	if err != nil {
		t.Fatal(err)
	}
	if config.Port != 8080 || config.Slots < 1 || config.Timeout != 4*time.Minute || config.PauseGrace != time.Minute || config.LogChars != 1024 || config.FeedbackChars != 20000 || config.LogLines != 10000 || !config.Docker.Probe || config.Docker.MaxMemory != 8096 || config.Docker.ImageCleanup || config.Git.SSH {
		t.Fatal("unexpected buildagent profile defaults")
	}
}

// A forgotten address must stop an agent that clones over HTTP. With SSH the clones go to the
// address of another setting, so the agent still starts with the default.
func TestLocalVCAddressIsRequiredForHTTP(t *testing.T) {
	name := versionControlPrefix + "URL"
	for _, environment := range []map[string]string{nil, {name: ""}, {versionControlPrefix + "BUILDAGENTUSESSH": "false"}} {
		if _, err := readTest(environment); err == nil || !strings.Contains(err.Error(), "ARTEMIS_VERSIONCONTROL_URL is missing") {
			t.Errorf("%v: got %v", environment, err)
		}
	}
	config, err := readTest(map[string]string{versionControlPrefix + "BUILDAGENTUSESSH": "true", versionControlPrefix + "SSHTEMPLATECLONEURL": "ssh://git@core:7921/", versionControlPrefix + "SSHPRIVATEKEYFOLDERPATH": "/keys"})
	if err != nil || config.Git.URL.String() != "http://localhost:8000" || !config.Git.SSH {
		t.Fatalf("SSH without the address: %v, %v", config.Git, err)
	}
}

// The settings of a usual deployment. Two starts with the same settings must not
// share a client name.
func TestDeploymentEnvironment(t *testing.T) {
	environment := map[string]string{
		"ARTEMIS_VERSIONCONTROL_URL":                                              "https://core",
		"ARTEMIS_CONTINUOUSINTEGRATION_BUILDAGENT_SHORTNAME":                      "agent-2",
		"ARTEMIS_CONTINUOUSINTEGRATION_BUILDAGENT_DISPLAYNAME":                    "",
		"ARTEMIS_CONTINUOUSINTEGRATION_SPECIFYCONCURRENTBUILDS":                   "true",
		"ARTEMIS_CONTINUOUSINTEGRATION_CONCURRENTBUILDSIZE":                       "3",
		"ARTEMIS_CONTINUOUSINTEGRATION_CONTAINERSTORAGELIMIT":                     "2GB",
		"ARTEMIS_CONTINUOUSINTEGRATION_CONTAINERFLAGSLIMIT_ALLOWEDCUSTOMNETWORKS": "none, builds",
		"ARTEMIS_CONTINUOUSINTEGRATION_ALLOWPRIVILEGEESCALATION":                  "false",
		"SPRING_DATA_REDIS_CLIENTNAME":                                            "artemis-lab",
		"SPRING_DATA_REDIS_HOST":                                                  "valkey",
		"SPRING_DATA_REDIS_SSL_ENABLED":                                           "true",
	}
	first, err := readTest(environment)
	if err != nil {
		t.Fatal(err)
	}
	second, err := readTest(environment)
	if err != nil {
		t.Fatal(err)
	}
	if first.Name != "agent-2" || first.DisplayName != first.Name || first.Member == second.Member || !strings.HasPrefix(first.Member, "artemis-lab-") || first.Slots != 3 || first.Docker.StorageLimit != "2147483648" || first.Docker.AllowEscalation || first.Docker.AllowedNetworks[1] != "builds" || first.Redis.Address != "valkey:6379" || !first.Redis.TLS {
		t.Fatal("invalid environment mapping")
	}
}

// A wrong value must stop the agent instead of being replaced by a default.
func TestRejectInvalidConfig(t *testing.T) {
	for key, value := range map[string]string{
		ciPrefix + "BUILDAGENT_SHORTNAME": "Bad/name", ciPrefix + "BUILDRUNNER": "kubernetes", ciPrefix + "CONTAINERSTORAGELIMIT": "-2g", ciPrefix + "CONTAINERFLAGSLIMIT_ALLOWEDCUSTOMNETWORKS": " , ",
		ciPrefix + "IMAGEPULLSTALLTIMEOUTSECONDS": "0", ciPrefix + "ALLOWPRIVILEGEESCALATION": "maybe", versionControlPrefix + "URL": "file:///tmp", versionControlPrefix + "BUILDAGENTUSESSH": "true",
		redisPrefix + "CLIENTNAME": "other", redisPrefix + "CLUSTER_NODES": "nodes", redisPrefix + "SENTINEL_MASTER": "master",
	} {
		environment := map[string]string{versionControlPrefix + "URL": "https://core"}
		environment[key] = value
		if _, err := readTest(environment); err == nil {
			t.Errorf("%s accepted", key)
		}
	}
}

// Lists can be given as numbered variables. The second part checks that a setting
// that the agent would ignore is refused.
func TestIndexedSettings(t *testing.T) {
	environment := map[string]string{
		versionControlPrefix + "URL":                             "https://core",
		ciPrefix + "CONTAINERFLAGSLIMIT_ALLOWEDCUSTOMNETWORKS_0": "none",
		ciPrefix + "CONTAINERFLAGSLIMIT_ALLOWEDCUSTOMNETWORKS_1": "lab",
		ciPrefix + "NETWORKISOLATIONCHECK_TARGETS_0":             "db:5432",
		ciPrefix + "BUILD_DEFAULTDOCKERFLAGS_0_FLAG":             "--cpus", ciPrefix + "BUILD_DEFAULTDOCKERFLAGS_0_VALUE": "1",
		ciPrefix + "BUILD_DEFAULTDOCKERFLAGS_1_FLAG": "--memory", ciPrefix + "BUILD_DEFAULTDOCKERFLAGS_1_VALUE": "512m",
		ciPrefix + "BUILD_DEFAULTDOCKERFLAGS_2_FLAG": "--memory-swap", ciPrefix + "BUILD_DEFAULTDOCKERFLAGS_2_VALUE": "1g",
		ciPrefix + "BUILD_DEFAULTDOCKERFLAGS_3_FLAG": "--pids-limit", ciPrefix + "BUILD_DEFAULTDOCKERFLAGS_3_VALUE": "50",
	}
	config, err := fromEnv(environment, "test")
	if err != nil {
		t.Fatal(err)
	}
	if config.Docker.Defaults != (Limits{CPUs: 1, Memory: 512 << 20, Swap: 1 << 30, Pids: 50}) || len(config.Docker.AllowedNetworks) != 2 || config.Docker.AllowedNetworks[1] != "lab" || config.Docker.ProbeTargets[0] != "db:5432" {
		t.Fatal("indexed Docker configuration ignored")
	}
	for key, value := range map[string]string{
		ciPrefix + "CONTAINERFLAGSLIMIT_ALLOWEDCUSTOMNETWORKS_1":    "builds",
		ciPrefix + "BUILD_DEFAULTDOCKERFLAGS_0_FLAG":                "--unknown",
		ciPrefix + "BUILD_DEFAULTDOCKERFLAGS":                       "--cpus 1",
		"SPRING_APPLICATION_JSON":                                   "{}",
		"SPRING_CONFIG_LOCATION":                                    "/etc/config",
		redisPrefix + "HOST":                                        "${HOST}",
		redisPrefix + "SENTINEL_NODES_0":                            "some-node",
		"ARTEMIS_CONTINUOUS_INTEGRATION_ALLOW_PRIVILEGE_ESCALATION": "false",
		"artemis.continuous-integration.allow-privilege-escalation": "false",
		// The README names these settings of the core.
		"ARTEMIS_CONTINUOUSINTEGRATION_ARTEMISAUTHENTICATIONTOKENVALUE": "synthetic",
		"ARTEMIS_VERSIONCONTROL_LOCALVCSREPOPATH":                       "/repos",
		"ARTEMIS_VERSIONCONTROL_REPOSITORYAUTHENTICATIONMECHANISMS":     "token",
	} {
		if _, err := fromEnv(map[string]string{versionControlPrefix + "URL": "https://core", key: value}, "test"); err == nil {
			t.Errorf("%s would silently be ignored", key)
		}
	}
}
