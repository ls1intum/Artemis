#!/bin/sh
# A worker that never answers within the deadline. Replace the shell so the worker owns the entire process.
exec sleep 30
