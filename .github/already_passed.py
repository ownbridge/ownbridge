#!/usr/bin/env python3
# Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
# SPDX-License-Identifier: Apache-2.0
"""Says whether the phone tests already passed on exactly this code, before it was merged.

A merge to main usually puts there the very same files that its pull request was tested with, so running
the phone tests again says almost nothing new. When they pass on a pull request, the phone job leaves a small
marker: a build file named after the git tree it tested. A tree's name is a checksum of every file in the
repository, so the same name means the same code.

It only says yes if all of this holds:
  - the commit is a merge of two parents,
  - there is a marker, not expired, for the tree of the commit,
  - the marker was made by a run on the branch that was merged (the second parent),
  - that run was this repository's own build, started by a pull request, and all of it passed.
Anything else is a no, also when GitHub does not answer. Then the tests simply run.

Usage: already_passed.py
It reads GITHUB_REPOSITORY, GITHUB_SHA, GITHUB_API_URL and GH_TOKEN, prints why, and writes passed=yes or
passed=no to the file named in GITHUB_OUTPUT.
"""
import json
import os
import urllib.request

MARKER = "phone-passed-"
WORKFLOW = ".github/workflows/build.yml"


def decide(sha, ask):
    """(yes or no, why). ask gives GitHub's answer for a path under the repository."""
    commit = ask(f"git/commits/{sha}")
    parents = commit["parents"]
    if len(parents) != 2:
        return False, "this commit is not a merge of two parents"
    tree = commit["tree"]["sha"]
    merged = parents[1]["sha"]
    name = MARKER + tree
    for marker in ask(f"actions/artifacts?name={name}&per_page=100")["artifacts"]:
        if marker["name"] != name or marker["expired"] or marker["workflow_run"]["head_sha"] != merged:
            continue
        run = ask(f"actions/runs/{marker['workflow_run']['id']}")
        if (run["head_sha"] == merged and run["path"] == WORKFLOW and run["event"] == "pull_request"
                and run["status"] == "completed" and run["conclusion"] == "success"):
            return True, f"the phone tests passed on exactly this code (tree {tree}) in {run['html_url']}"
    return False, f"no passed run of the pull request was found for exactly this code (tree {tree})"


class NoRedirects(urllib.request.HTTPRedirectHandler):
    """GitHub answers these questions itself. Following it elsewhere would take our token along."""

    def redirect_request(self, *details):
        return None  # Then urllib raises an error, and the answer is a no.


def ask_github(path):
    """GitHub's answer for a path under this repository."""
    url = f"{os.environ['GITHUB_API_URL']}/repos/{os.environ['GITHUB_REPOSITORY']}/{path}"
    request = urllib.request.Request(url, headers={
        "Authorization": f"Bearer {os.environ['GH_TOKEN']}",
        "Accept": "application/vnd.github+json",
        "X-GitHub-Api-Version": "2022-11-28"})
    with urllib.request.build_opener(NoRedirects).open(request, timeout=30) as answer:
        return json.load(answer)


def main():
    try:
        passed, why = decide(os.environ["GITHUB_SHA"], ask_github)
    except Exception as trouble:  # Whatever went wrong, the safe answer is to run the tests.
        passed, why = False, f"GitHub could not be asked ({type(trouble).__name__}: {trouble})"
    print(("The phone tests are skipped: " if passed else "The phone tests run: ") + why)
    with open(os.environ["GITHUB_OUTPUT"], "a") as output:
        output.write("passed=yes\n" if passed else "passed=no\n")


if __name__ == "__main__":
    main()
