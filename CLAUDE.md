# Working on agentic-checkout

This repo is a POC and the material for an article: converting a legacy 8-step e-commerce checkout into an AI-native one, and using AI only where it earns its place (accuracy, latency, cost). Work on it happens in more than one Claude session (claude.ai chat and Claude Code in VS Code), so **the repo is the shared memory**. Anything that matters must end up in a file here, not only in a conversation.

There are two repos with the same files (D-033, D-034):

- **`asaraff26/agentic-checkout`** (private): where the work happens. Branches and pull requests go here.
- **`asaraff26/agentic-checkout-poc`** (public): the published copy. It changes only through a publish pull request made with `scripts/publish-to-public.sh`, when the owner is satisfied with the private repo's `main`. Don't start work there.

Their commit histories differ (the public one was rewritten to drop a personal email), so changes move as files, never as commits or merges.

## Read first

1. `design/DECISIONS.md`: every decision so far and why. Read it before proposing changes, so you don't reopen something already settled.
2. The design doc for the area you're touching: `design/LEGACY_ARCHITECTURE.md`, `design/ARCHITECTURE.md` (target, AI candidates and scorecard), `design/ORDER_MODEL.md`, `design/LOCAL_SHOP.md`, `design/tests/`.

## Rules

- **Design first.** `design/` is the source of truth. Change the design before (or with) the code, never code alone. Code is generated from the design.
- **Record every decision in `design/DECISIONS.md`** in the same commit as the change it explains. Use the format in that file. Record the reasoning, the alternatives considered and anything rejected: the article depends on the "why", not just the "what".
- **A decision changes, it doesn't disappear.** If a later decision replaces an earlier one, add a new entry and mark the old one "Superseded by D-xxx". Never edit history away.
- **Note where it was decided** (`chat` or `vscode`) so the two sessions can be told apart.
- **Diagrams are Mermaid** inside the Markdown files, so changes show as diffs.
- **Changes go through a branch and a pull request.** Don't push to `main`.
- **Test data only:** fake tokens, no card numbers, no real customers, and never real AWS (`AWS_ENDPOINT_URL` must point at the emulator).
- **Commit messages explain why**, not only what. They're the second place the reasoning is kept.
- **No personal email in commits.** Author and committer use the GitHub no-reply address (`asaraff26@users.noreply.github.com`) or the assistant's own no-reply address.
