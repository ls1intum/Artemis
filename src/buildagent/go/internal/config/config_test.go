package config

import (
	"strings"
	"testing"
	"time"
)

func readTest(env map[string]string) (Config, error) {
	return parse(func(k string) (string, bool) { v, ok := env[k]; return v, ok }, "abcdef1")
}

func TestProfileDefaults(t *testing.T) {
	c, err := readTest(nil)
	if err != nil {
		t.Fatal(err)
	}
	if c.Port != 8080 || c.Slots < 1 || c.Timeout != 4*time.Minute || c.PauseGrace != time.Minute || c.LogChars != 1024 || c.FeedbackChars != 20000 || c.LogLines != 10000 || !c.Docker.Probe || c.Docker.MaxMemory != 8096 || c.Docker.ImageCleanup || c.Git.SSH {
		t.Fatal("unexpected buildagent profile defaults")
	}
}

func TestDeploymentEnvironment(t *testing.T) {
	env := map[string]string{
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
	a, err := readTest(env)
	if err != nil {
		t.Fatal(err)
	}
	b, err := readTest(env)
	if err != nil {
		t.Fatal(err)
	}
	if a.Name != "agent-2" || a.DisplayName != a.Name || a.Member == b.Member || !strings.HasPrefix(a.Member, "artemis-lab-") || a.Slots != 3 || a.Docker.StorageLimit != "2147483648" || a.Docker.AllowEscalation || a.Docker.AllowedNetworks[1] != "builds" || a.Redis.Address != "valkey:6379" || !a.Redis.TLS {
		t.Fatal("invalid environment mapping")
	}
}

func TestRejectInvalidConfig(t *testing.T) {
	for k, v := range map[string]string{
		ci + "BUILDAGENT_SHORTNAME": "Bad/name", ci + "BUILDRUNNER": "kubernetes", ci + "CONTAINERSTORAGELIMIT": "-2g", ci + "CONTAINERFLAGSLIMIT_ALLOWEDCUSTOMNETWORKS": " , ",
		ci + "IMAGEPULLSTALLTIMEOUTSECONDS": "0", ci + "ALLOWPRIVILEGEESCALATION": "maybe", vc + "URL": "file:///tmp", vc + "BUILDAGENTUSESSH": "true",
		redis + "CLIENTNAME": "other", redis + "CLUSTER_NODES": "nodes", redis + "SENTINEL_MASTER": "master",
	} {
		if _, err := readTest(map[string]string{k: v}); err == nil {
			t.Errorf("%s accepted", k)
		}
	}
}

func TestIndexedSettings(t *testing.T) {
	env := map[string]string{
		ci + "CONTAINERFLAGSLIMIT_ALLOWEDCUSTOMNETWORKS_0": "none",
		ci + "CONTAINERFLAGSLIMIT_ALLOWEDCUSTOMNETWORKS_1": "lab",
		ci + "NETWORKISOLATIONCHECK_TARGETS_0":             "db:5432",
		ci + "BUILD_DEFAULTDOCKERFLAGS_0_FLAG":             "--cpus", ci + "BUILD_DEFAULTDOCKERFLAGS_0_VALUE": "1",
		ci + "BUILD_DEFAULTDOCKERFLAGS_1_FLAG": "--memory", ci + "BUILD_DEFAULTDOCKERFLAGS_1_VALUE": "512m",
		ci + "BUILD_DEFAULTDOCKERFLAGS_2_FLAG": "--memory-swap", ci + "BUILD_DEFAULTDOCKERFLAGS_2_VALUE": "1g",
		ci + "BUILD_DEFAULTDOCKERFLAGS_3_FLAG": "--pids-limit", ci + "BUILD_DEFAULTDOCKERFLAGS_3_VALUE": "50",
	}
	c, err := fromEnv(env, "test")
	if err != nil {
		t.Fatal(err)
	}
	if c.Docker.Defaults != (Limits{CPUs: 1, Memory: 512 << 20, Swap: 1 << 30, Pids: 50}) || len(c.Docker.AllowedNetworks) != 2 || c.Docker.AllowedNetworks[1] != "lab" || c.Docker.ProbeTargets[0] != "db:5432" {
		t.Fatal("indexed Docker configuration ignored")
	}
	for k, v := range map[string]string{
		ci + "CONTAINERFLAGSLIMIT_ALLOWEDCUSTOMNETWORKS_1":          "builds",
		ci + "BUILD_DEFAULTDOCKERFLAGS_0_FLAG":                      "--unknown",
		ci + "BUILD_DEFAULTDOCKERFLAGS":                             "--cpus 1",
		"SPRING_APPLICATION_JSON":                                   "{}",
		"SPRING_CONFIG_LOCATION":                                    "/etc/config",
		redis + "HOST":                                              "${HOST}",
		redis + "SENTINEL_NODES_0":                                  "some-node",
		"ARTEMIS_CONTINUOUS_INTEGRATION_ALLOW_PRIVILEGE_ESCALATION": "false",
		"artemis.continuous-integration.allow-privilege-escalation": "false",
	} {
		if _, err := fromEnv(map[string]string{k: v}, "test"); err == nil {
			t.Errorf("%s would silently be ignored", k)
		}
	}
}
