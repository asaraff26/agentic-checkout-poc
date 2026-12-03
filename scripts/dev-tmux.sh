#!/usr/bin/env bash
# Open (or reattach to) a tmux session with three panes:
#   left         - python/ with the .venv activated
#   right top    - java/
#   right bottom - java/, for the AWS build (mvn -Paws)
# Used as the default VSCode terminal profile (see .vscode/settings.json).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SESSION="agentic-checkout"

if ! tmux has-session -t "$SESSION" 2>/dev/null; then
  tmux new-session -d -s "$SESSION" -n dev -c "$ROOT/python"
  tmux send-keys -t "$SESSION:dev.0" 'source .venv/bin/activate' C-m
  tmux split-window -h -t "$SESSION:dev.0" -c "$ROOT/java"
  tmux split-window -v -t "$SESSION:dev.1" -c "$ROOT/java"
  tmux select-pane -t "$SESSION:dev.2" -T aws
  tmux select-pane -t "$SESSION:dev.0"
fi

exec tmux attach-session -t "$SESSION"
