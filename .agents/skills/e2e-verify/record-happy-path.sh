#!/usr/bin/env bash
set -u

hold_open=1
if [[ "${1:-}" == "--no-hold" ]]; then
    hold_open=0
fi

script_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
repo_root=$(cd -- "$script_dir/../../.." && pwd)
cd "$repo_root" || exit 1

DIR='build/e2e/MatchE2ETest/players complete a match and recover their pre-match state at the lobby'
mkdir -p -- "$repo_root/build/e2e"
if ! RESULT=$(mktemp "$repo_root/build/e2e/happy-path-recording-gradle.XXXXXX"); then
    echo 'Failed to create the Gradle log file' >&2
    exit 1
fi
rm -rf -- "$DIR"
if [[ -t 1 ]]; then
    clear
fi
cat <<'EOF'
================================================================================
ketto recorded happy-path verification (verification only, no repository edits)
Paper + offline mode + MCProtocolLib bot clients: Alice / Bob / Admin

Command:
./gradlew e2eTest --tests 'net.ninebolt.ketto.e2e.MatchE2ETest.players complete*'

The existing E2E scenario verifies:
  1. Alice/Bob click the join sign with real protocol useBlock packets
  2. Countdown, then teleportation to separate arena spawns
  3. Diamond sword kit application and temporary removal of carried items
  4. Alice defeats Bob with real protocol attack packets
  5. Lobby return plus inventory/game mode/flight restoration
  6. Win/Lose stats, Japanese localization, and joining again

Note: the bots are headless. The live log below is the visual evidence of the
real protocol events and server responses.
================================================================================

EOF
python3 -u "$script_dir/follow-happy-path.py" "$DIR" &
follower_pid=$!
./gradlew e2eTest --tests 'net.ninebolt.ketto.e2e.MatchE2ETest.players complete*' >"$RESULT" 2>&1 &
runpid=$!
wait "$runpid"
exit_code=$?
sleep 1
kill "$follower_pid" 2>/dev/null || true
wait "$follower_pid" 2>/dev/null || true

echo
echo '----- Gradle result -----'
grep -E 'MatchE2ETest|BUILD (SUCCESSFUL|FAILED)' "$RESULT" || tail -20 "$RESULT"

echo
echo '----- Server authoritative assertions (RCON excerpts) -----'
if [[ -f "$DIR/paper-build.txt" ]]; then
    printf 'Paper version: %s\n' "$(cat "$DIR/paper-build.txt")"
else
    echo 'Paper version: <missing>'
fi

show_assertion() {
    label=$1
    needle=$2
    printf '%s:\n' "$label"
    matches=$(grep -A1 -F -- "$needle" "$DIR/rcon.log" 2>/dev/null | tail -2)
    if [[ -z "$matches" ]]; then
        echo "  <missing assertion: $needle>"
    else
        printf '%s\n' "$matches" | sed 's/^/  /'
    fi
}

show_assertion "Alice mainhand diamond sword at game start" "execute if items entity Alice weapon.mainhand minecraft:diamond_sword"
show_assertion "Bob mainhand diamond sword at game start" "execute if items entity Bob weapon.mainhand minecraft:diamond_sword"
show_assertion "Alice bread x3 restored" "execute if items entity Alice hotbar.0 minecraft:bread[count=3]"
show_assertion "Alice sword removed after restore" "execute unless items entity Alice inventory.* minecraft:diamond_sword"
show_assertion "Alice returned to lobby" "data get entity Alice Pos"
show_assertion "Alice creative mode restored" "execute if entity @a[name=Alice,gamemode=creative]"
show_assertion "Alice flight permission restored" "data get entity Alice abilities.mayfly"
show_assertion "Bob apple x5 restored" "execute if items entity Bob hotbar.0 minecraft:apple[count=5]"
show_assertion "Bob sword removed after restore" "execute unless items entity Bob inventory.* minecraft:diamond_sword"
show_assertion "Bob returned to lobby" "data get entity Bob Pos"
show_assertion "Final sign line 2" "data get block 0 65 0 front_text.messages[2]"
show_assertion "Final sign line 3" "data get block 0 65 0 front_text.messages[3]"

echo
if [[ "$exit_code" == "0" ]]; then
    echo 'RESULT: PASS — sign join, teleport, combat/death, restoration, stats, and rejoin verified on a real server'
else
    echo 'RESULT: FAIL'
fi
echo "Gradle log: $RESULT"
echo "Evidence directory: $repo_root/$DIR"
if [[ "$hold_open" == "1" ]]; then
    echo 'This terminal remains open for recording review.'
    while true; do sleep 3600; done
fi
exit "$exit_code"
