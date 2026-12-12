#!/usr/bin/env bash
# End-to-end smoke test: boots a real Forge 1.7.10 dedicated server with the REOBFUSCATED, shaded mod jar
# (exactly what players download), types a scripted console session, and checks the server log.
#
# It catches the things unit tests cannot: relocation mistakes, class-loading errors under FML's
# LaunchClassLoader, event handlers FML cannot call, and a mod that crashes the server on startup.
#
# Usage: scripts/smoke-test.sh            (needs JDK 25 to run Gradle; the server itself runs on Java 8)
set -u

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
RUN_DIR="$ROOT/forge/1.7.10/run/obfuscated"
LOG="${SMOKE_LOG:-$ROOT/forge/1.7.10/build/smoke-test.log}"
COMMANDS="$ROOT/scripts/smoke-commands.txt"
# Not a real token: Discord answers 401, which exercises the whole HTTPS/JSON/relocation stack.
# It is assembled from pieces on purpose so no token-shaped literal sits in the repository (secret scanners
# cannot tell a fake from a real one).
FAKE_TOKEN="$(printf '%s.%s.%s' 'MTAwMDAwMDAwMDAwMDAwMDAw' 'GxxxXX' 'not_a_real_token_smoke_test_only')"

mkdir -p "$(dirname "$LOG")" "$RUN_DIR"
rm -rf "$RUN_DIR/config/DiscordSync" "$RUN_DIR/crash-reports" "$RUN_DIR/world"
printf 'eula=true\n' > "$RUN_DIR/eula.txt"
cat > "$RUN_DIR/server.properties" <<'PROPS'
online-mode=false
server-port=25599
motd=DiscordSync smoke test
max-players=7
level-type=FLAT
# Keep the coordinates in the dropped-item command inside a loaded spawn chunk.
level-seed=-4355030057192553285
generate-structures=false
PROPS
: > "$LOG"

echo "==> booting the server (first run downloads Minecraft; this can take a few minutes)"
(
  # wait for the server to finish starting, then type the scripted commands
  for _ in $(seq 1 480); do
    grep -q 'Done (' "$LOG" 2>/dev/null && break
    sleep 1
  done
  sleep 2
  while IFS= read -r line || [ -n "$line" ]; do
    case "$line" in
      ''|\#*) continue ;;
      sleep\ *) sleep "${line#sleep }" ;;
      *) printf '%s\n' "$line"; sleep 1.5 ;;
    esac
  done < "$COMMANDS"
  printf 'stop\n'
  sleep 1
) | DISCORDSYNC_TOKEN="$FAKE_TOKEN" "$ROOT/gradlew" -p "$ROOT" :forge:1.7.10:runObfServer \
      -PserverInput=stdin --console=plain > "$LOG" 2>&1
GRADLE_EXIT=$?

echo "==> server exited with code $GRADLE_EXIT; checking the log ($LOG)"
FAILURES=0
pass() { echo "  ok    $1"; }
fail() { echo "  FAIL  $1"; FAILURES=$((FAILURES + 1)); }
expect() { if grep -qF -- "$2" "$LOG"; then pass "$1"; else fail "$1  (missing: $2)"; fi; }
reject() { if grep -qE -- "$2" "$LOG"; then fail "$1  (found: $(grep -E -m1 -- "$2" "$LOG"))"; else pass "$1"; fi; }

[ "$GRADLE_EXIT" -eq 0 ] && pass "server shut down and exited cleanly" || fail "server exit code was $GRADLE_EXIT"
expect "the mod was discovered by Forge"            "discordsync"
expect "the server finished starting"               "Done ("
expect "a default config was created"               "Created a default config"
expect "the server summoned a dropped item"          "Object successfully summoned"

# nothing may blow up while the mod is loaded or used (known vanilla noise is excluded)
reject "no class-loading or access errors"          "NoClassDefFoundError|ClassNotFoundException|IllegalAccessError|NoSuchMethodError|NoSuchFieldError|AbstractMethodError|LinkageError|VerifyError"
reject "no unexpected exception in DiscordSync"     "\[DiscordSync[^]]*\].*Exception"
reject "the server did not crash"                   "Encountered an unexpected exception|crash report has been saved"
reject "FML did not report event dispatch errors"   "Exception caught during firing event"

# /discord help and the issue tracker link
expect "/discord shows the help"                    "DiscordSync v"
expect "/discord help lists the bugs command"       "/discord bugs"
expect "/discord bugs shows the issue tracker"      "https://github.com/RobotHanzo/DiscordSync/issues"
expect "/discord status works"                      "DiscordSync status"

# the interactive config menu
expect "the config menu lists the sections"         "DiscordSync settings"
expect "a section page renders"                     "Bot status"
expect "set applies a value"                        "presence.text = {online} of {max} players - saved and applied"
expect "invalid values are rejected"                "must be between 0 and 4"
expect "get shows a value"                          "chat.max-length = 100"
expect "reset restores the default"                 "presence.text = {online}/{max} players online"
expect "lists can be edited"                        "discord.admin-role-ids = 123456789012345678"
expect "unknown subcommands are explained"          "Unknown subcommand 'nonsense'"

# item pictures: the real Minecraft client is fetched from Mojang, checked, and turned into a texture/font library
expect "the Minecraft client was fetched and verified" "client saved as client-1.7.10.jar"
expect "item pictures became ready"                 "Item pictures are ready"
expect "/discord status reports item pictures"      "Item pictures: ready"
expect "/discord map is wired in"                   "Only players can hold a map"
expect "the item sharing settings render"           "Item sharing"
expect "the image settings render"                  "Discord images"
expect "the texture settings render"                "Textures"

# reload: the file the mod itself wrote must be accepted again, and Discord must be contacted over HTTPS
expect "reload accepts the file the mod wrote"      "Configuration reloaded"
reject "reload did not reject its own file"         "The configuration has errors"
expect "the Discord token was rejected by Discord"  "The Discord bot token is invalid"

# clean shutdown leaves no crash marker behind
expect "the server stopped normally"                "Stopping the server"
if [ -e "$RUN_DIR/config/DiscordSync/.running" ]; then fail "the run marker was cleaned up on shutdown"; else pass "the run marker was cleaned up on shutdown"; fi
[ -d "$RUN_DIR/crash-reports" ] && fail "no crash report was written" || pass "no crash report was written"

echo
if [ "$FAILURES" -eq 0 ]; then
  echo "SMOKE TEST PASSED"
  exit 0
fi
echo "SMOKE TEST FAILED ($FAILURES check(s)); last 60 log lines:"
tail -n 60 "$LOG"
exit 1
