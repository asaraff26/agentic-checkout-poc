#!/usr/bin/env bash
# Publish the private repo's main to the public repo as one pull request (D-034).
#
#   scripts/publish-to-public.sh ../agentic-checkout-poc
#
# Run from a clone of the private repo (asaraff26/agentic-checkout), with the path
# to a clone of the public repo (asaraff26/agentic-checkout-poc) as the argument.
#
# The two repos have different commit histories (D-033), so this copies files, not
# commits: it makes the public tree identical to the private main, on a new branch
# publish/<date>, as a single commit made with the GitHub no-reply address. Files
# deleted or renamed in private are deleted or renamed in public too. It pushes the
# branch; you open and merge the pull request on github.com.
set -euo pipefail

PUBLIC="${1:?usage: scripts/publish-to-public.sh <path to the public repo clone>}"
PRIVATE="$(git rev-parse --show-toplevel)"
PUBLIC="$(cd "$PUBLIC" && git rev-parse --show-toplevel)"
NOREPLY_NAME="asaraff26"
NOREPLY_EMAIL="asaraff26@users.noreply.github.com"

fail() { echo "publish: $*" >&2; exit 1; }

[ "$PRIVATE" != "$PUBLIC" ] || fail "the argument must be the public repo's clone, not this one"
git -C "$PUBLIC" remote get-url origin | grep -q 'agentic-checkout-poc' \
    || fail "$PUBLIC does not look like a clone of asaraff26/agentic-checkout-poc"

# 1. Private side: publish exactly what is on origin/main.
git -C "$PRIVATE" fetch -q origin main
SRC="$(git -C "$PRIVATE" rev-parse origin/main)"
SRC_SHORT="$(git -C "$PRIVATE" rev-parse --short origin/main)"

# 2. Public side: start from a clean, up-to-date main.
[ -z "$(git -C "$PUBLIC" status --porcelain)" ] || fail "$PUBLIC has uncommitted changes"
git -C "$PUBLIC" fetch -q origin main
BRANCH="publish/$(date +%Y-%m-%d)-$SRC_SHORT"
git -C "$PUBLIC" checkout -q -B "$BRANCH" origin/main

# 3. Replace the public tree with the private one (tracked files only, so nothing
#    git-ignored, such as .env, can come across).
git -C "$PUBLIC" rm -rq --ignore-unmatch .
git -C "$PRIVATE" archive "$SRC" | tar -x -C "$PUBLIC"
git -C "$PUBLIC" add -A

if git -C "$PUBLIC" diff --cached --quiet; then
    git -C "$PUBLIC" checkout -q main
    git -C "$PUBLIC" branch -q -D "$BRANCH"
    echo "publish: nothing to publish; the public repo already matches private main ($SRC_SHORT)."
    exit 0
fi

# 4. Last checks before anything leaves the machine.
if git -C "$PUBLIC" diff --cached --name-only | grep -E '(^|/)\.env$|(^|/)\.env\.[^e]|\.pem$|\.key$|credentials\.json$'; then
    fail "a secrets-looking file is in the change above; stopping"
fi

echo "Changes to publish (private main $SRC_SHORT):"
git -C "$PUBLIC" diff --cached --stat | tail -20
read -r -p "Commit and push branch $BRANCH to the public repo? [y/N] " answer
[ "$answer" = "y" ] || [ "$answer" = "Y" ] || { echo "publish: stopped; branch $BRANCH left unpushed in $PUBLIC"; exit 1; }

git -C "$PUBLIC" -c user.name="$NOREPLY_NAME" -c user.email="$NOREPLY_EMAIL" commit -q -F - <<EOF
Publish from the private repo at $SRC_SHORT

Copies the tree of asaraff26/agentic-checkout main ($SRC) into the public
repo (D-034). The reasoning for each change is in design/DECISIONS.md and in the
private repo's pull requests.
EOF
git -C "$PUBLIC" push -q -u origin "$BRANCH"
echo
echo "Pushed $BRANCH. Open the pull request:"
echo "  https://github.com/asaraff26/agentic-checkout-poc/compare/main...$BRANCH?expand=1"
