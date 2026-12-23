#!/usr/bin/env python3
# Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
# SPDX-License-Identifier: Apache-2.0
"""Reads what `am instrument -r` printed and says what happened, test by test.

The plain text of a run shows a dot for a test that skipped itself (an Assume that did not hold),
and the line "OK (32 tests)" counts it as passed. The raw form tells them apart, so this prints how
many tests ran, passed, failed and skipped, names the failed and the skipped ones, and exits with
1 unless every test passed and none skipped.

Usage: read_results.py FILE
"""
import re
import sys

START, OK, ERROR, FAILURE, IGNORED, SKIPPED = 1, 0, -1, -2, -3, -4


def read(path):
    """The tests in the order they finished: (class, name, code, stack). And the final code."""
    tests = []
    block = {}
    last = None
    final = None
    started = 0
    for line in open(path, errors="replace").read().splitlines():
        status = re.match(r"INSTRUMENTATION_STATUS_CODE: (-?\d+)", line)
        if status:
            code = int(status.group(1))
            if code == START:
                started += 1
            else:
                tests.append((block.get("class", "?"), block.get("test", "?"), code,
                              block.get("stack", "")))
            block = {}
            last = None
            continue
        pair = re.match(r"INSTRUMENTATION_STATUS: (\w+)=(.*)", line)
        if pair:
            last = pair.group(1)
            block[last] = pair.group(2)
            continue
        end = re.match(r"INSTRUMENTATION_CODE: (-?\d+)", line)
        if end:
            final = int(end.group(1))
            last = None
            continue
        if line.startswith("INSTRUMENTATION_"):
            last = None
        elif last in ("stack", "stream") and last in block:
            block[last] += "\n" + line
    return tests, started, final


def main(path):
    tests, started, final = read(path)
    count = {code: 0 for code in (OK, ERROR, FAILURE, IGNORED, SKIPPED)}
    for _, _, code, _ in tests:
        count[code] = count.get(code, 0) + 1
    failed = count[ERROR] + count[FAILURE]
    skipped = count[IGNORED] + count[SKIPPED]
    print("phone tests: %d finished, %d passed, %d failed, %d skipped (%d started)"
          % (len(tests), count[OK], failed, skipped, started))
    problems = []
    for name_class, name, code, stack in tests:
        short = name_class.split(".")[-1] + "." + name
        if code in (ERROR, FAILURE):
            first = [line for line in stack.splitlines() if line.strip()][:4]
            print("FAILED  " + short)
            for line in first:
                print("        " + line.strip())
        elif code in (IGNORED, SKIPPED):
            print("SKIPPED " + short)
    if failed:
        problems.append("%d failed" % failed)
    if skipped:
        problems.append("%d skipped (a skipped test proves nothing)" % skipped)
    if not tests:
        problems.append("no test finished")
    if started != len(tests):
        problems.append("%d started but %d finished (the app probably crashed)"
                        % (started, len(tests)))
    if final != -1:
        problems.append("the run did not end normally (code %s)" % final)
    if problems:
        print("NOT OK: " + ", ".join(problems))
        return 1
    print("OK: every test ran and passed")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1]))
