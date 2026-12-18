#!/usr/bin/env python3
"""Read-only GitHub Environment audit bridge.

Requires a fine-grained PAT with repository Administration: read.
This script performs exactly one GET request and never changes repository settings.
"""
from __future__ import annotations

import json
import os
import sys
import urllib.error
import urllib.parse
import urllib.request

OWNER = "hambasahayasejagat-netizen"
REPO = "AI-GAMER-SUPER-AGENT"
ENVIRONMENT = "android-release-approval"
API = (
    f"https://api.github.com/repos/{OWNER}/{REPO}/environments/"
    + urllib.parse.quote(ENVIRONMENT, safe="")
)


def main() -> int:
    token = os.environ.get("GH_ENV_BRIDGE_TOKEN", "").strip()
    if not token:
        print("ERROR: GH_ENV_BRIDGE_TOKEN belum disetel di lingkungan Termux.", file=sys.stderr)
        return 2

    request = urllib.request.Request(
        API,
        headers={
            "Accept": "application/vnd.github+json",
            "Authorization": f"Bearer {token}",
            "X-GitHub-Api-Version": "2022-11-28",
            "User-Agent": "AI-GAMER-SUPER-AGENT-env-audit",
        },
        method="GET",
    )
    try:
        with urllib.request.urlopen(request, timeout=20) as response:
            payload = json.loads(response.read().decode("utf-8"))
    except urllib.error.HTTPError as exc:
        if exc.code == 404:
            print(json.dumps({
                "environment": ENVIRONMENT,
                "status": "NOT_FOUND_OR_NOT_VISIBLE",
                "http_status": 404,
                "write_performed": False,
            }, indent=2))
            return 0
        print(f"ERROR: GitHub API returned HTTP {exc.code}.", file=sys.stderr)
        return 1
    except (urllib.error.URLError, TimeoutError, json.JSONDecodeError) as exc:
        print(f"ERROR: request failed ({type(exc).__name__}).", file=sys.stderr)
        return 1

    rules = payload.get("protection_rules") or []
    reviewer_rule = next(
        (rule for rule in rules if rule.get("type") == "required_reviewers"), None
    )
    branch_policy = payload.get("deployment_branch_policy")
    reviewers = (reviewer_rule or {}).get("reviewers") or []

    report = {
        "repository": f"{OWNER}/{REPO}",
        "environment": payload.get("name", ENVIRONMENT),
        "environment_id": payload.get("id"),
        "required_reviewers_rule": reviewer_rule is not None,
        "reviewers": [
            {
                "type": item.get("type"),
                "name": item.get("reviewer", {}).get("login")
                or item.get("reviewer", {}).get("name"),
            }
            for item in reviewers
        ],
        "prevent_self_review": (
            reviewer_rule.get("prevent_self_review")
            if reviewer_rule is not None else None
        ),
        "wait_timer_minutes": next(
            (rule.get("wait_timer") for rule in rules if rule.get("type") == "wait_timer"),
            None,
        ),
        "deployment_branch_policy": branch_policy,
        "deployment_branch_policy_configured": branch_policy is not None,
        "write_performed": False,
        "note": "Read-only audit; no settings were changed.",
    }
    print(json.dumps(report, indent=2, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
