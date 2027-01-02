// Package config reads the environment used by the standalone buildagent
// profile. Property names are Spring's uppercase, underscore-separated form.
package config

import (
	"crypto/rand"
	_ "crypto/sha256" // Docker image digests
	"fmt"
	"log/slog"
	"net"
	"net/url"
	"os"
	"path/filepath"
	"regexp"
	"runtime"
	"strconv"
	"strings"
	"time"

	"github.com/distribution/reference"
)

// Config holds all settings of the agent. The README describes the settings that an
// operator usually needs, and the function parse shows the names of all of them.
type Config struct {
	Name        string // the unique short name
	DisplayName string
	Member      string // the Redis client name, which is unique for every start of the agent
	Revision    string // the Git commit of the agent
	Port        int    // of the health endpoint
	Slots       int    // how many builds run at the same time
	// FailureLimit is the number of failures in a row after which the agent pauses itself.
	FailureLimit  int
	PauseGrace    time.Duration // how long running builds may continue after a pause
	Timeout       time.Duration // the longest time for a build, whatever its exercise allows
	LogLines      int           // the most log lines of a job
	LogChars      int           // the most characters of a log line
	FeedbackChars int           // the most characters of a test message
	Redis         Redis
	Git           Git
	Docker        Docker
}

// Redis tells how to connect to the data store of the core.
type Redis struct {
	Address            string // host and port
	Username, Password string
	Database           int
	TLS                bool
}

// Git tells how to clone from LocalVC.
type Git struct {
	URL                *url.URL
	CheckoutPath       string // the directory for the checkouts of running jobs
	Username, Password string // only used for a job without a clone token
	// Timeout is the longest time without any progress of a clone. It also limits the
	// scan of the SSH host keys.
	Timeout             time.Duration
	SSH                 bool
	KeyDirectory        string // where the generated SSH key is stored
	CloneURLTemplate    string // the SSH address of LocalVC without the path of a repository
	HostKeyVerification string // "if-available" or "required"
}

// Docker holds the settings of the build containers, the network check and the
// cleanup.
type Docker struct {
	PrewarmSize     int           // single-use Gradle containers, zero disables the pool
	PrewarmImages   []string      // exact tags or digests approved by the operator
	Defaults        Limits        // for jobs that do not set their own limits
	URI             string        // the address of the Docker daemon
	Prefix          string        // the start of the name of every build container
	Architecture    string        // of the images, for example amd64
	AllowedNetworks []string      // empty for no check, but see sharedNetwork in the package runner
	AllowEscalation bool          // false sets no-new-privileges
	MaxCPU          int           // the number of CPUs, 0 means no maximum
	MaxMemory       int           // in MB, 0 means no maximum
	MaxSwap         int           // memory and swap together in MB, 0 means no maximum
	StorageLimit    string        // in bytes, or empty for no limit
	Proxy           []string      // entries of the form NAME=value for the build containers
	PullTimeout     time.Duration // the longest time to pull an image
	StallTimeout    time.Duration // the longest time without any progress of a pull
	Probe           bool          // check that the build networks cannot reach protected services
	ProbeImage      string
	DefaultNetwork  string   // only for the test containers, the core has already applied it to the jobs
	ProbeTargets    []string // protected services as host:port, in addition to Redis
	// ContainerExpiry is the age from which a container without a job is removed.
	// ContainerCleanup is the time between two checks.
	ContainerExpiry, ContainerCleanup time.Duration
	ImageCleanup                      bool
	ImageExpiry                       time.Duration // since the last use of an image
	DiskCheck                         time.Duration // the time between two checks of the free disk space
	DiskThreshold                     int           // images are removed if less space is free, in MB
	CleanupSchedule                   string        // a cron expression with seconds
	GradleCache                       bool          // prepare the Gradle state of an exercise while the agent is idle
	GradleCacheBytes                  int64
	GradleCacheExpiry                 time.Duration
}

// The prefixes of the settings that belong to the agent. fromEnv refuses a setting
// with one of these prefixes that the agent does not know.
const (
	ciPrefix             = "ARTEMIS_CONTINUOUSINTEGRATION_"
	versionControlPrefix = "ARTEMIS_VERSIONCONTROL_"
	redisPrefix          = "SPRING_DATA_REDIS_"
)

// The allowed names and sizes. MustCompile stops the program at the start if a
// pattern is wrong, so its result needs no check.
var (
	shortNamePattern       = regexp.MustCompile("^[a-z0-9-]+$")
	containerPrefixPattern = regexp.MustCompile("^[A-Za-z0-9][A-Za-z0-9_.-]*$")
	sizePattern            = regexp.MustCompile("(?i)^([0-9]{1,12})([kmg]?)b?$")
)

// Read reads the settings from the environment of the process. It returns an error for a
// wrong value and for a setting that the agent would otherwise silently ignore.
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

// fromEnv parses the settings and then refuses the names that parse did not ask for.
// An operator could believe that such a setting works.
func fromEnv(environment map[string]string, revision string) (Config, error) {
	// The default branch is a setting of the Java agent that this agent accepts but
	// does not need. Git itself checks out the remote HEAD and the result always
	// reports the branch supplied by the job.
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

// parse converts the settings and fills in the defaults of the Java agent. The
// function lookup returns the value of a setting and whether it is set.
//
// The first part defines a helper for each kind of value. A helper records a wrong
// value in invalid instead of returning an error. This keeps the long list of
// settings below readable, and parse returns the error at its end.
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
	// list reads either one value with commas or one variable per entry, which ends
	// with _0, _1 and so on. Both together are an error.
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

	// Refuse a setup that this agent does not support.
	if !strings.EqualFold(text("ARTEMIS_DISTRIBUTEDDATA_PROVIDER", "Redis"), "Redis") || text(redisPrefix+"CLUSTER_NODES", "") != "" || text(redisPrefix+"SENTINEL_MASTER", "") != "" || text(redisPrefix+"SENTINEL_NODES", "") != "" || text(redisPrefix+"URL", "") != "" {
		return Config{}, fmt.Errorf("use a standalone Redis or Valkey endpoint via SPRING_DATA_REDIS_HOST and PORT")
	}
	if !strings.EqualFold(text(ciPrefix+"BUILDRUNNER", "docker"), "docker") {
		return Config{}, fmt.Errorf("this agent supports the Docker build runner only")
	}
	// The core recognizes the processes of Artemis by the start of the client name.
	name := text(ciPrefix+"BUILDAGENT_SHORTNAME", "artemis-build-agent-1")
	displayName := text(ciPrefix+"BUILDAGENT_DISPLAYNAME", "Artemis Build Agent 1")
	if strings.TrimSpace(displayName) == "" {
		displayName = name
	}
	clientName := text(redisPrefix+"CLIENTNAME", "artemis-"+name)
	if !shortNamePattern.MatchString(name) || !strings.HasPrefix(strings.ToLower(clientName), "artemis") || strings.ContainsAny(clientName, " \r\n\t") {
		return Config{}, fmt.Errorf("invalid build agent short name or Redis client name")
	}
	// Append a random UUID to the client name. The masks set the bits that mark a
	// UUID of version 4, as java.util.UUID.randomUUID does.
	var uuid [16]byte
	rand.Read(uuid[:])
	uuid[6] = uuid[6]&0x0f | 0x40
	uuid[8] = uuid[8]&0x3f | 0x80
	member := fmt.Sprintf("%s-%x-%x-%x-%x-%x", clientName, uuid[:4], uuid[4:6], uuid[6:8], uuid[8:10], uuid[10:])
	// By default use half of the processors after leaving two of them for other work.
	slots := max(1, (runtime.GOMAXPROCS(0)-2)/2)
	concurrentBuilds := number(ciPrefix+"CONCURRENTBUILDSIZE", 1, 1)
	if flag(ciPrefix+"SPECIFYCONCURRENTBUILDS", false) {
		slots = concurrentBuilds
	}
	if !flag(ciPrefix+"ASYNCHRONOUS", true) {
		slots = 1
	}
	ssh := flag(versionControlPrefix+"BUILDAGENTUSESSH", false)
	if text(versionControlPrefix+"URL", "") == "" && !ssh {
		// The agent would start and then fail every build, because it clones from here.
		return Config{}, fmt.Errorf("%sURL is missing, it is required to clone over HTTP", versionControlPrefix)
	}
	origin, err := url.Parse(text(versionControlPrefix+"URL", "http://localhost:8000"))
	if err != nil || origin.Hostname() == "" || origin.User != nil || origin.RawQuery != "" || origin.Fragment != "" || (origin.Scheme != "https" && origin.Scheme != "http") {
		return Config{}, fmt.Errorf("invalid LocalVC URL")
	}
	expiryMinutes := time.Duration(number(ciPrefix+"GRADLECACHE_EXPIRYMINUTES", 60, 1))
	config := Config{
		Name: name, DisplayName: displayName, Revision: revision, Member: member, Slots: slots,
		Port:         number("SERVER_PORT", 8080, 0),
		PauseGrace:   time.Duration(number(ciPrefix+"PAUSEGRACEPERIODSECONDS", 60, 0)) * time.Second,
		FailureLimit: number(ciPrefix+"PAUSEAFTERCONSECUTIVEFAILEDJOBS", 10, 1),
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
			SSH:     ssh, CloneURLTemplate: text(versionControlPrefix+"SSHTEMPLATECLONEURL", ""), KeyDirectory: text(versionControlPrefix+"SSHPRIVATEKEYFOLDERPATH", ""),
			HostKeyVerification: text(versionControlPrefix+"SSHHOSTKEYVERIFICATION", "if-available"),
		},
		Docker: Docker{
			PrewarmSize: min(slots, number(ciPrefix+"GRADLEPREWARM_POOLSIZE", 0, 0)),
			URI:         text(ciPrefix+"DOCKERCONNECTIONURI", "unix:///var/run/docker.sock"),
			Prefix:      text(ciPrefix+"BUILDCONTAINERPREFIX", "local-ci-"), Architecture: text(ciPrefix+"IMAGEARCHITECTURE", "amd64"),
			AllowedNetworks: list(ciPrefix + "CONTAINERFLAGSLIMIT_ALLOWEDCUSTOMNETWORKS"),
			AllowEscalation: flag(ciPrefix+"ALLOWPRIVILEGEESCALATION", true),
			MaxCPU:          number(ciPrefix+"CONTAINERFLAGSLIMIT_MAXCPUCOUNT", 4, 0),
			MaxMemory:       number(ciPrefix+"CONTAINERFLAGSLIMIT_MAXMEMORY", 8096, 0),
			MaxSwap:         number(ciPrefix+"CONTAINERFLAGSLIMIT_MAXMEMORYSWAP", 8096, 0),
			PullTimeout:     seconds(ciPrefix+"IMAGEPULLTIMEOUTSECONDS", 300), StallTimeout: seconds(ciPrefix+"IMAGEPULLSTALLTIMEOUTSECONDS", 60),
			Probe: flag(ciPrefix+"NETWORKISOLATIONCHECK_ENABLED", true), ProbeImage: text(ciPrefix+"NETWORKISOLATIONCHECK_IMAGE", "busybox:1.37.0"),
			ProbeTargets: list(ciPrefix + "NETWORKISOLATIONCHECK_TARGETS"), DefaultNetwork: text(ciPrefix+"CONTAINERDEFAULTS_NETWORK", ""),
			ContainerExpiry: minutes(ciPrefix+"CONTAINERCLEANUP_EXPIRYMINUTES", 5), ContainerCleanup: minutes(ciPrefix+"CONTAINERCLEANUP_CLEANUPSCHEDULEMINUTES", 60),
			ImageCleanup:      flag(ciPrefix+"IMAGECLEANUP_ENABLED", false),
			ImageExpiry:       time.Duration(number(ciPrefix+"IMAGECLEANUP_EXPIRYDAYS", 2, 1)) * 24 * time.Hour,
			DiskCheck:         minutes(ciPrefix+"IMAGECLEANUP_DISKSPACECHECKINTERVALMINUTES", 60),
			DiskThreshold:     number(ciPrefix+"IMAGECLEANUP_DISKSPACETHRESHOLDMB", 2000, 0),
			CleanupSchedule:   text(ciPrefix+"IMAGECLEANUP_CLEANUPSCHEDULETIME", "0 0 3 * * *"),
			GradleCache:       flag(ciPrefix+"GRADLECACHE_ENABLED", false),
			GradleCacheBytes:  int64(number(ciPrefix+"GRADLECACHE_MAXSIZEMB", 512, 1)) << 20,
			GradleCacheExpiry: expiryMinutes * time.Minute,
		},
	}
	if config.Docker.GradleCacheExpiry/time.Minute != expiryMinutes {
		return Config{}, fmt.Errorf("invalid Gradle cache expiry")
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
	prewarmImages := text(ciPrefix+"GRADLEPREWARM_IMAGE", "")
	if config.Docker.PrewarmSize > 0 {
		for entry := range strings.SplitSeq(prewarmImages, ",") {
			entry = strings.TrimSpace(entry)
			image, parseErr := reference.ParseNormalizedNamed(entry)
			if parseErr != nil || reference.IsNameOnly(image) || useProxy {
				slog.Warn("Gradle prewarming requires tagged or digest-pinned images and no container proxy")
				config.Docker.PrewarmSize = 0
				config.Docker.PrewarmImages = nil
				break
			}
			config.Docker.PrewarmImages = append(config.Docker.PrewarmImages, entry)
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

// Limits are the resources that a build container gets by default.
type Limits struct {
	CPUs   int64
	Memory int64 // in bytes
	Swap   int64 // memory and swap together, in bytes
	Pids   int64 // the most processes and threads
}

// DefaultLimits returns the limits of the Java profile. 2 << 30 bytes are 2 GB.
func DefaultLimits() Limits {
	return Limits{CPUs: 2, Memory: 2 << 30, Swap: 2 << 30, Pids: 1000}
}

// dockerLimits reads the indexed list of default Docker flags. Every entry consists
// of a FLAG and a VALUE variable, and the first missing index ends the list. A limit
// without an entry keeps its default.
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

// parseSize converts a size such as 512m or 2GB to bytes. The suffixes are powers of
// 1024, so a shift by 10, 20 or 30 bits multiplies the number.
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
