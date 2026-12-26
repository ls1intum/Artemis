package main

import "syscall"

// Go's runtime memory limit is soft. On Linux RLIMIT_DATA also bounds
// writable anonymous mappings, including a single oversized raster allocation.
func limitWorkerMemory() error {
	var limit syscall.Rlimit
	if err := syscall.Getrlimit(syscall.RLIMIT_DATA, &limit); err != nil {
		return err
	}
	limit.Cur = min(limit.Cur, 192<<20)
	return syscall.Setrlimit(syscall.RLIMIT_DATA, &limit)
}
