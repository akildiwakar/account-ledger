#!/bin/sh
# PostToolUse hook: money must never be floating point (AGENTS.md, invariant 1).
# Reads the hook payload on stdin. If the edited file is production Java and declares or casts to
# double/float, exit 2 so Claude sees the offending lines and fixes them.
# Exit 0 (allow) when the file is out of scope or jq is unavailable: a guard must never break a session.

command -v jq >/dev/null 2>&1 || exit 0
file=$(jq -r '.tool_input.file_path // empty')

case "$file" in
  */src/main/java/*.java) ;;
  *) exit 0 ;;
esac
[ -f "$file" ] || exit 0

# Blank out string literals and // comments first, so a message like "double settlement" or a
# comment like "never use double" doesn't trip the check. Line numbers are preserved.
hits=$(sed -e 's/"[^"]*"/""/g' -e 's#//.*##' "$file" | grep -nwE 'double|float|Double|Float')
if [ -n "$hits" ]; then
  echo "Floating-point type in production code: $file" >&2
  echo "$hits" >&2
  echo "Money is a long count of minor units (docs/adr/0001). Use Money/Rate instead." >&2
  exit 2
fi
exit 0
