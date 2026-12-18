# GitHub Environment read-only bridge

Target: `hambasahayasejagat-netizen/AI-GAMER-SUPER-AGENT`
Environment: `android-release-approval`

This bridge reads the Environment configuration only. It performs one HTTP GET
request and has no write, delete, deployment, workflow, or secret-management
operation.

## Minimum GitHub credential

Create a fine-grained Personal Access Token restricted to this repository with:

- Repository permissions: **Administration — Read-only**
- No Contents, Actions, Secrets, Workflows, or Administration write permission.
- Set a short expiration and revoke the token when the audit is complete.

The token must never be pasted into ChatGPT, committed to Git, placed in shell
history, or included in an Issue/comment.

## Termux setup

From the repository directory, store the token in a private local file. Use
Termux's private app storage and restrictive permissions:

```sh
mkdir -p "$HOME/.config/ai-gamer"
chmod 700 "$HOME/.config/ai-gamer"
umask 077
read -rsp "Fine-grained GitHub token: " GH_TOKEN
printf '\n'
printf '%s' "$GH_TOKEN" > "$HOME/.config/ai-gamer/env-audit-token"
unset GH_TOKEN
chmod 600 "$HOME/.config/ai-gamer/env-audit-token"
```

Run the audit:

```sh
cd ~/AI-GAMER-SUPER-AGENT
GH_ENV_BRIDGE_TOKEN="$(cat "$HOME/.config/ai-gamer/env-audit-token")" \
  python tools/github_environment_readonly_audit.py
```

The output reports whether a required-reviewers rule exists, the reviewer
identities returned by GitHub, self-review prevention (when exposed by the
API), and the deployment branch policy. HTTP 404 is reported as
`NOT_FOUND_OR_NOT_VISIBLE`; it does not distinguish a missing Environment
from insufficient visibility.

## Scope and safety

- Read-only: no GitHub settings are modified.
- No token value is printed or sent to GitHub Issues.
- This audit does not authorize MediaProjection device testing.
- Do not enable or change reviewer/branch protections using this token.
- If changes are later requested, obtain explicit approval and use a separate
  narrowly scoped write credential only for that approved change.
