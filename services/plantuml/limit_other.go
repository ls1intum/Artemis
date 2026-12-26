//go:build !linux

package main

// The production image runs on Linux. Local builds retain the worker deadline,
// Go heap target, raster dimensions and request/output limits.
func limitWorkerMemory() error { return nil }
