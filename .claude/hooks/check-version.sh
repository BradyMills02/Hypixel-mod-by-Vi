#!/usr/bin/env bash
# Stop hook: warns when mod code changed but the version or What's New did not (see CLAUDE.md).
grep -q '"stop_hook_active": *true' && exit 0   # already warned this turn
cd "$(git rev-parse --show-toplevel 2>/dev/null)" || exit 0

props=modid/gradle.properties
news=modid/src/main/resources/assets/modbyvi/whats_new.json
base=$(git log -1 --format=%H -- "$news")
[ -n "$base" ] || exit 0

ver() { grep '^mod_version=' | cut -d= -f2 | tr -d '\r '; }
now=$(ver < "$props")
top=$(grep -m1 '"version"' "$news" | cut -d'"' -f4)

if [ "$now" != "$top" ]; then
  echo "Version check: gradle.properties says $now but the top of whats_new.json says $top." >&2
  exit 2
fi

code=$( { git diff --name-only "$base" -- modid/src/main; git ls-files --others --exclude-standard modid/src/main; } | grep -vx "$news")
if [ -n "$code" ] && [ "$now" = "$(git show "$base:$props" | ver)" ]; then
  echo "Version check: mod code changed but the version is still $now. If players will notice, raise mod_version and add a whats_new.json entry. If not, say so and stop." >&2
  exit 2
fi
exit 0
