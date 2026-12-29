// Package config reads the environment used by the standalone buildagent
// profile. Property names are Spring's uppercase, underscore-separated form.
package config

import (
	"crypto/rand"
	"fmt"
	"net"
	"net/url"
	"os"
	"path/filepath"
	"regexp"
	"runtime"
	"strconv"
	"strings"
	"time"
)

type Config struct {
	Name, DisplayName, Member, Revision string
	Port, Slots, FailureLimit           int
	PauseGrace, Timeout                 time.Duration
	LogLines, LogChars, FeedbackChars   int
	Redis                               Redis
	Git                                 Git
	Docker                              Docker
}

type Redis struct {
	Address, Username, Password string
	Database                    int
	TLS                         bool
}

type Git struct {
	URL                                                 *url.URL
	CheckoutPath, Username, Password                    string
	Timeout                                             time.Duration
	SSH                                                 bool
	KeyDirectory, CloneURLTemplate, HostKeyVerification string
}

type Docker struct {
	Defaults                          Limits
	URI, Prefix, Architecture         string
	AllowedNetworks                   []string
	AllowEscalation                   bool
	MaxCPU, MaxMemory, MaxSwap        int
	StorageLimit                      string
	Proxy                             []string
	PullTimeout, StallTimeout         time.Duration
	Probe                             bool
	ProbeImage, DefaultNetwork        string
	ProbeTargets                      []string
	ContainerExpiry, ContainerCleanup time.Duration
	ImageCleanup                      bool
	ImageExpiry, DiskCheck            time.Duration
	DiskThreshold                     int
	CleanupSchedule                   string
}

const (
	ciPrefix             = "ARTEMIS_CONTINUOUSINTEGRATION_"
	versionControlPrefix = "ARTEMIS_VERSIONCONTROL_"
	redisPrefix          = "SPRING_DATA_REDIS_"
)

var (
	shortNamePattern       = regexp.MustCompile("^[a-z0-9-]+$")
	containerPrefixPattern = regexp.MustCompile("^[A-Za-z0-9][A-Za-z0-9_.-]*$")
	sizePattern            = regexp.MustCompile("(?i)^([0-9]{1,12})([kmg]?)b?$")
)

func Read(revision string) (Config, error) {
	// A mounted profile or Spring configuration override can contain
	// resource limits. Refuse it instead of silently running without them.
	for _, directory := range []string{".", "config", "config/*"} {
		for _, extension := range []string{"yml", "yaml", "properties"} {
			files, _ := filepath.Glob(filepath.Join(directory, "application*."+extension))
			if len(files) > 0 {
				return Config{}, fmt.Errorf("unsupported Spring configuration %s, use environment variables", files[0])
			}
		}
	}
	environment := map[string]string{}
	for _, entry := range os.Environ() {
		key, value, _ := strings.Cut(entry, "=")
		environment[key] = value
	}
	return fromEnv(environment, revision)
}

func fromEnv(environment map[string]string, revision string) (Config, error) {
	// Shared with Java. Git itself checks out the remote HEAD and the
	// result always reports the branch supplied by the job.
	used := map[string]bool{versionControlPrefix + "DEFAULTBRANCH": true}
	config, err := parse(func(key string) (string, bool) {
		used[key] = true
		value, ok := environment[key]
		return value, ok
	}, revision)
	if err != nil {
		return config, err
	}
	for key, value := range environment {
		if key == "SPRING_APPLICATION_JSON" || strings.HasPrefix(key, "SPRING_CONFIG_") {
			return Config{}, fmt.Errorf("unsupported Spring configuration source %s", key)
		}
		// Spring also reads names with dots, dashes or another case, and an
		// underscore for each dash. Ignoring one could drop a restriction.
		name := strings.NewReplacer(".", "_", "-", "_").Replace(strings.ToUpper(key))
		name = strings.NewReplacer("CONTINUOUS_INTEGRATION", "CONTINUOUSINTEGRATION", "VERSION_CONTROL", "VERSIONCONTROL").Replace(name)
		if name != key && (strings.HasPrefix(name, ciPrefix) || strings.HasPrefix(name, versionControlPrefix) || strings.HasPrefix(name, redisPrefix)) {
			return Config{}, fmt.Errorf("unsupported spelling of agent setting %s, names start with %s, %s or %s", key, ciPrefix, versionControlPrefix, redisPrefix)
		}
		if strings.HasPrefix(key, ciPrefix) || strings.HasPrefix(key, versionControlPrefix) || strings.HasPrefix(key, redisPrefix) {
			if !used[key] {
				return Config{}, fmt.Errorf("unsupported agent setting %s", key)
			}
			if strings.Contains(value, "${") {
				return Config{}, fmt.Errorf("unresolved placeholder in %s", key)
			}
		}
	}
	return config, nil
}

func parse(lookup func(string) (string, bool), revision string) (Config, error) {
	var invalid error
	text := func(name, fallback string) string {
		if value, ok := lookup(name); ok {
			return value
		}
		return fallback
	}
	number := func(key string, fallback, minimum int) int {
		value, ok := lookup(key)
		if !ok {
			return fallback
		}
		parsed, err := strconv.ParseInt(value, 10, 32)
		if err != nil || parsed < int64(minimum) {
			invalid = fmt.Errorf("invalid %s", key)
			return fallback
		}
		return int(parsed)
	}
	flag := func(key string, fallback bool) bool {
		value, ok := lookup(key)
		if !ok {
			return fallback
		}
		parsed, err := strconv.ParseBool(value)
		if err != nil {
			invalid = fmt.Errorf("invalid %s", key)
		}
		return parsed
	}
	list := func(key string) []string {
		var values []string
		value, ok := lookup(key)
		for i := 0; ; i++ {
			part, found := lookup(fmt.Sprintf("%s_%d", key, i))
			if !found {
				break
			}
			if ok || strings.TrimSpace(part) == "" {
				invalid = fmt.Errorf("invalid indexed %s", key)
				break
			}
			values = append(values, strings.TrimSpace(part))
		}
		if ok {
			for _, entry := range strings.Split(value, ",") {
				if entry = strings.TrimSpace(entry); entry != "" {
					values = append(values, entry)
				}
			}
			if len(values) == 0 {
				invalid = fmt.Errorf("empty %s", key)
			}
		}
		return values
	}
	seconds := func(key string, fallback int) time.Duration {
		return time.Duration(number(key, fallback, 1)) * time.Second
	}
	minutes := func(key string, fallback int) time.Duration {
		return time.Duration(number(key, fallback, 1)) * time.Minute
	}

	if !strings.EqualFold(text("ARTEMIS_DISTRIBUTEDDATA_PROVIDER", "Redis"), "Redis") || text(redisPrefix+"CLUSTER_NODES", "") != "" || text(redisPrefix+"SENTINEL_MASTER", "") != "" || text(redisPrefix+"SENTINEL_NODES", "") != "" || text(redisPrefix+"URL", "") != "" {
		return Config{}, fmt.Errorf("use a standalone Redis or Valkey endpoint via SPRING_DATA_REDIS_HOST and PORT")
	}
	if !strings.EqualFold(text(ciPrefix+"BUILDRUNNER", "docker"), "docker") {
		return Config{}, fmt.Errorf("this agent supports the Docker build runner only")
	}
	name := text(ciPrefix+"BUILDAGENT_SHORTNAME", "artemis-build-agent-1")
	displayName := text(ciPrefix+"BUILDAGENT_DISPLAYNAME", "Artemis Build Agent 1")
	if strings.TrimSpace(displayName) == "" {
		displayName = name
	}
	clientName := text(redisPrefix+"CLIENTNAME", "artemis-"+name)
	if !shortNamePattern.MatchString(name) || !strings.HasPrefix(strings.ToLower(clientName), "artemis") || strings.ContainsAny(clientName, " \r\n\t") {
		return Config{}, fmt.Errorf("invalid build agent short name or Redis client name")
	}
	var uuid [16]byte
	rand.Read(uuid[:])
	uuid[6] = uuid[6]&0x0f | 0x40
	uuid[8] = uuid[8]&0x3f | 0x80
	member := fmt.Sprintf("%s-%x-%x-%x-%x-%x", clientName, uuid[:4], uuid[4:6], uuid[6:8], uuid[8:10], uuid[10:])
	slots := max(1, (runtime.GOMAXPROCS(0)-2)/2)
	concurrentBuilds := number(ciPrefix+"CONCURRENTBUILDSIZE", 1, 1)
	if flag(ciPrefix+"SPECIFYCONCURRENTBUILDS", false) {
		slots = concurrentBuilds
	}
	if !flag(ciPrefix+"ASYNCHRONOUS", true) {
		slots = 1
	}
	origin, err := url.Parse(text(versionControlPrefix+"URL", "http://localhost:8000"))
	if err != nil || origin.Hostname() == "" || origin.User != nil || origin.RawQuery != "" || origin.Fragment != "" || (origin.Scheme != "https" && origin.Scheme != "http") {
		return Config{}, fmt.Errorf("invalid LocalVC URL")
	}
	config := Config{
		Name: name, DisplayName: displayName, Revision: revision, Member: member, Slots: slots,
		Port:         number("SERVER_PORT", 8080, 0),
		PauseGrace:   time.Duration(number(ciPrefix+"PAUSEGRACEPERIODSECONDS", 60, 0)) * time.Second,
		FailureLimit: number(ciPrefix+"PAUSEAFTERCONSECUTIVEFAILEDJOBS", 100, 1),
		Timeout:      seconds(ciPrefix+"BUILDTIMEOUTSECONDS_MAX", 240),
		LogLines:     min(100000, number(ciPrefix+"BUILDLOGS_MAXLINESPERJOB", 10000, 1)), LogChars: number(ciPrefix+"BUILDLOGS_MAXCHARSPERLINE", 1024, 1),
		FeedbackChars: number("ARTEMIS_FEEDBACK_MAXFEEDBACKLENGTH", 20000, 1),
		Redis: Redis{
			Address:  net.JoinHostPort(text(redisPrefix+"HOST", "localhost"), strconv.Itoa(number(redisPrefix+"PORT", 6379, 1))),
			Username: text(redisPrefix+"USERNAME", ""), Password: text(redisPrefix+"PASSWORD", ""), Database: number(redisPrefix+"DATABASE", 0, 0), TLS: flag(redisPrefix+"SSL_ENABLED", false),
		},
		Git: Git{
			URL: origin, CheckoutPath: text("ARTEMIS_CHECKEDOUTREPOSPATH", "./checked-out-repos"),
			Username: text(versionControlPrefix+"BUILDAGENTGITUSERNAME", ""), Password: text(versionControlPrefix+"BUILDAGENTGITPASSWORD", ""),
			Timeout: seconds(versionControlPrefix+"BUILDAGENTCLONETIMEOUTSECONDS", 60),
			SSH:     flag(versionControlPrefix+"BUILDAGENTUSESSH", false), CloneURLTemplate: text(versionControlPrefix+"SSHTEMPLATECLONEURL", ""), KeyDirectory: text(versionControlPrefix+"SSHPRIVATEKEYFOLDERPATH", ""),
			HostKeyVerification: text(versionControlPrefix+"SSHHOSTKEYVERIFICATION", "if-available"),
		},
		Docker: Docker{
			URI:    text(ciPrefix+"DOCKERCONNECTIONURI", "unix:///var/run/docker.sock"),
			Prefix: text(ciPrefix+"BUILDCONTAINERPREFIX", "local-ci-"), Architecture: text(ciPrefix+"IMAGEARCHITECTURE", "amd64"),
			AllowedNetworks: list(ciPrefix + "CONTAINERFLAGSLIMIT_ALLOWEDCUSTOMNETWORKS"),
			AllowEscalation: flag(ciPrefix+"ALLOWPRIVILEGEESCALATION", true),
			MaxCPU:          number(ciPrefix+"CONTAINERFLAGSLIMIT_MAXCPUCOUNT", 4, 0),
			MaxMemory:       number(ciPrefix+"CONTAINERFLAGSLIMIT_MAXMEMORY", 8096, 0),
			MaxSwap:         number(ciPrefix+"CONTAINERFLAGSLIMIT_MAXMEMORYSWAP", 8096, 0),
			PullTimeout:     seconds(ciPrefix+"IMAGEPULLTIMEOUTSECONDS", 300), StallTimeout: seconds(ciPrefix+"IMAGEPULLSTALLTIMEOUTSECONDS", 60),
			Probe: flag(ciPrefix+"NETWORKISOLATIONCHECK_ENABLED", true), ProbeImage: text(ciPrefix+"NETWORKISOLATIONCHECK_IMAGE", "busybox:1.37.0"),
			ProbeTargets: list(ciPrefix + "NETWORKISOLATIONCHECK_TARGETS"), DefaultNetwork: text(ciPrefix+"CONTAINERDEFAULTS_NETWORK", ""),
			ContainerExpiry: minutes(ciPrefix+"CONTAINERCLEANUP_EXPIRYMINUTES", 5), ContainerCleanup: minutes(ciPrefix+"CONTAINERCLEANUP_CLEANUPSCHEDULEMINUTES", 60),
			ImageCleanup:    flag(ciPrefix+"IMAGECLEANUP_ENABLED", false),
			ImageExpiry:     time.Duration(number(ciPrefix+"IMAGECLEANUP_EXPIRYDAYS", 2, 1)) * 24 * time.Hour,
			DiskCheck:       minutes(ciPrefix+"IMAGECLEANUP_DISKSPACECHECKINTERVALMINUTES", 60),
			DiskThreshold:   number(ciPrefix+"IMAGECLEANUP_DISKSPACETHRESHOLDMB", 2000, 0),
			CleanupSchedule: text(ciPrefix+"IMAGECLEANUP_CLEANUPSCHEDULETIME", "0 0 3 * * *"),
		},
	}
	if !containerPrefixPattern.MatchString(config.Docker.Prefix) {
		return Config{}, fmt.Errorf("invalid container prefix")
	}
	if config.Git.SSH && (config.Git.KeyDirectory == "" || config.Git.CloneURLTemplate == "" || (config.Git.HostKeyVerification != "if-available" && config.Git.HostKeyVerification != "required")) {
		return Config{}, fmt.Errorf("SSH needs a key directory, clone URL template and valid host key verification mode")
	}
	useProxy := flag(ciPrefix+"PROXIES_USESYSTEMPROXY", false)
	for _, variable := range []string{"HTTP_PROXY", "HTTPS_PROXY", "NO_PROXY"} {
		value := text(ciPrefix+"PROXIES_DEFAULT_"+strings.ReplaceAll(variable, "_", ""), "")
		if useProxy {
			config.Docker.Proxy = append(config.Docker.Proxy, variable+"="+value)
		}
	}
	config.Docker.Defaults, err = dockerLimits(lookup)
	if err != nil {
		return Config{}, err
	}
	if storageLimit := strings.TrimSpace(text(ciPrefix+"CONTAINERSTORAGELIMIT", "")); storageLimit != "" {
		byteCount, err := parseSize(storageLimit)
		if err != nil {
			return Config{}, fmt.Errorf("invalid container storage limit: %w", err)
		}
		config.Docker.StorageLimit = strconv.FormatInt(byteCount, 10)
	}
	return config, invalid
}

type Limits struct {
	CPUs, Memory, Swap, Pids int64
}

func DefaultLimits() Limits {
	return Limits{CPUs: 2, Memory: 2 << 30, Swap: 2 << 30, Pids: 1000}
}

func dockerLimits(lookup func(string) (string, bool)) (Limits, error) {
	limits := DefaultLimits()
	for i := 0; ; i++ {
		base := fmt.Sprintf("%sBUILD_DEFAULTDOCKERFLAGS_%d_", ciPrefix, i)
		name, hasFlag := lookup(base + "FLAG")
		value, hasValue := lookup(base + "VALUE")
		if !hasFlag && !hasValue {
			return limits, nil
		}
		if !hasFlag || !hasValue {
			return Limits{}, fmt.Errorf("incomplete Docker flag %d", i)
		}
		switch name {
		case "--cpus", "--pids-limit":
			number, err := strconv.ParseInt(value, 10, 32)
			if err != nil || number <= 0 {
				return Limits{}, fmt.Errorf("invalid %s", name)
			}
			if name == "--cpus" {
				limits.CPUs = number
			} else {
				limits.Pids = number
			}
		case "--memory", "--memory-swap":
			number, err := parseSize(value)
			if err != nil {
				return Limits{}, fmt.Errorf("invalid %s: %w", name, err)
			}
			if name == "--memory" {
				limits.Memory = number
			} else {
				limits.Swap = number
			}
		default:
			return Limits{}, fmt.Errorf("unsupported default Docker flag at index %d", i)
		}
	}
}

func parseSize(size string) (int64, error) {
	match := sizePattern.FindStringSubmatch(strings.ToLower(size))
	if match == nil {
		return 0, fmt.Errorf("expected a positive byte count or k, m or g suffix")
	}
	number, _ := strconv.ParseInt(match[1], 10, 64)
	shift := map[string]uint{"k": 10, "m": 20, "g": 30}[match[2]]
	if number <= 0 || number > (1<<63-1)>>shift {
		return 0, fmt.Errorf("size out of range")
	}
	return number << shift, nil
}
