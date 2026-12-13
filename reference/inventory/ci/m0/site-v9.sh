# shellcheck shell=bash
# Sourced by ci/device.sh and ci/ios.sh on the local-maven route only, after W3's static rows and
# before M0's (MS4-32 slice 4). M0's rows (m0/android-timing.sh, m0/ios-timing.sh) run against
# W3's static site "at v9": on the other two routes W5's update rows publish v8 ("Garage") and
# v9 ("Cellar") on the way. The local-maven route does not run W5's rows, so this brings the site
# to the same state with the same two publishes and nothing else: the screen's title edited the
# way W5 does and the CLI called as W3's w3_publish calls it. Uses W3's w3_title, w3_publish and
# w3_signed_sequence (defined by w3/android-static.sh or w3/ios-static.sh), W3, EV, ok and bad.
echo "--- M0 prerequisite (local-maven): the static site at v9"
w3_title Attic Garage && w3_publish v8-update && grep -q "published v8 (sequence 8, channel stable" "$EV/w3-publish-v8-update.log" && w3_signed_sequence 8 \
  && ok "M0 (site): keliver-publish wrote v8 (\"Garage\"), the bundle W5's rows would have published" \
  || { bad "M0 (site): publish v8"; tail -20 "$EV/w3-publish-v8-update.log"; }
w3_title Garage Cellar && w3_publish v9-update && grep -q "published v9 (sequence 9, channel stable" "$EV/w3-publish-v9-update.log" && w3_signed_sequence 9 \
  && ok "M0 (site): keliver-publish wrote v9 (\"Cellar\"): the site is at v9, which M0's T1-T4 expect" \
  || { bad "M0 (site): publish v9"; tail -20 "$EV/w3-publish-v9-update.log"; }
cp "$W3/site/bundles/index.json" "$EV/w3-index-v9.json" 2>/dev/null
