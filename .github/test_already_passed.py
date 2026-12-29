# Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
# SPDX-License-Identifier: Apache-2.0
"""Tests of already_passed.py: one yes, and every way it must say no. Run: python3 -m unittest test_already_passed"""
import os
import tempfile
import unittest
from unittest import mock

import already_passed

MERGE, MAIN, BRANCH, TREE = "m" * 40, "a" * 40, "b" * 40, "t" * 40
NAME = already_passed.MARKER + TREE


class AlreadyPassedTest(unittest.TestCase):
    def setUp(self):
        self.commit = {"tree": {"sha": TREE}, "parents": [{"sha": MAIN}, {"sha": BRANCH}]}
        self.marker = {"name": NAME, "expired": False, "workflow_run": {"id": 7, "head_sha": BRANCH}}
        self.run_ = {"head_sha": BRANCH, "path": already_passed.WORKFLOW, "event": "pull_request",
                     "status": "completed", "conclusion": "success", "html_url": "https://example.test/7"}
        self.markers = [self.marker]

    def ask(self, path):
        return {f"git/commits/{MERGE}": self.commit,
                f"actions/artifacts?name={NAME}&per_page=100": {"artifacts": self.markers},
                "actions/runs/7": self.run_}[path]

    def passed(self):
        return already_passed.decide(MERGE, self.ask)[0]

    def test_the_same_code_that_passed_is_a_yes(self):
        self.assertTrue(self.passed())

    def test_a_right_marker_behind_a_wrong_one_is_found(self):
        self.markers = [dict(self.marker, expired=True), self.marker]
        self.assertTrue(self.passed())

    def test_without_a_marker_for_this_code_it_is_a_no(self):
        self.markers = []
        self.assertFalse(self.passed())

    def test_a_commit_that_is_no_merge_is_a_no(self):
        self.commit["parents"] = [{"sha": BRANCH}]
        self.assertFalse(self.passed())

    def test_a_wrong_marker_is_a_no(self):
        for wrong in ({"expired": True}, {"name": NAME + "x"}, {"workflow_run": {"id": 7, "head_sha": MAIN}}):
            with self.subTest(wrong=wrong):
                self.markers = [dict(self.marker, **wrong)]
                self.assertFalse(self.passed())

    def test_a_wrong_run_is_a_no(self):
        right = self.run_
        for wrong in ({"head_sha": MAIN}, {"path": ".github/workflows/other.yml"}, {"event": "workflow_dispatch"},
                      {"status": "in_progress"}, {"conclusion": "failure"}, {"conclusion": None}):
            with self.subTest(wrong=wrong):
                self.run_ = dict(right, **wrong)
                self.assertFalse(self.passed())

    def answer_of_main(self, ask):
        with tempfile.TemporaryDirectory() as folder:
            output = os.path.join(folder, "output")
            with mock.patch.dict(os.environ, {"GITHUB_SHA": MERGE, "GITHUB_OUTPUT": output}), \
                    mock.patch.object(already_passed, "ask_github", ask), mock.patch("builtins.print"):
                already_passed.main()
            with open(output) as written:
                return written.read()

    def test_what_is_written_for_the_workflow(self):
        self.assertEqual("passed=yes\n", self.answer_of_main(self.ask))
        self.markers = []
        self.assertEqual("passed=no\n", self.answer_of_main(self.ask))

    def test_when_github_does_not_answer_or_says_something_odd_it_is_a_no(self):
        self.assertEqual("passed=no\n", self.answer_of_main(mock.Mock(side_effect=OSError("no line"))))
        self.assertEqual("passed=no\n", self.answer_of_main(lambda path: {}))


if __name__ == "__main__":
    unittest.main()
