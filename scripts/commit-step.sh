#!/usr/bin/env bash
# ---------------------------------------------------------------------------
# 每步一提交：写入 CHANGELOG → git commit → 推到远端
#
# 用法:
#   scripts/commit-step.sh "feat(replay): 实现标记插入" "ReplayAdapter 支持 START_CUT/END_CUT"
#   scripts/commit-step.sh "style: 格式化代码" -        # 跳过 changelog（仅限无行为变更）
# ---------------------------------------------------------------------------
set -euo pipefail

if [[ $# -lt 1 || -z "${1:-}" ]]; then
  cat >&2 <<'USAGE'
用法: scripts/commit-step.sh "<type>(<scope>): <摘要>" ["<changelog 条目>" | -]

  type:  feat|fix|perf|refactor|docs|test|ci|build|chore
  第二个参数省略时，直接复用提交信息作为 changelog 条目；
  传 "-" 表示本次不写 changelog。
USAGE
  exit 2
fi

MSG="$1"
ENTRY="${2:-$1}"

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

if [[ "$ENTRY" != "-" ]]; then
  python3 scripts/changelog_add.py "$MSG" "$ENTRY"
fi

git add -A
if git diff --cached --quiet; then
  echo "工作区无变更，跳过提交"
  exit 0
fi

git commit -m "$MSG"

BRANCH="$(git rev-parse --abbrev-ref HEAD)"
git push -u origin "$BRANCH"

echo "✔ 已提交并推送: $MSG (branch: $BRANCH)"
