# shellcheck shell=bash
# Sourced by ci/device.sh and ci/ios.sh on the local-maven route only, after W3's static rows and
# before M0's (MS4-32 slice 4). M0's rows (m0/android-timing.sh, m0/ios-timing.sh) run against
# W3's static site "at v9": on the other two routes the site gets there through W2's v7 (an unchanged
# publish, "v7-embed") and W5's update rows (v8 "Garage", v9 "Cellar"). This route runs neither W2
# nor W5's rows, and W3 leaves the site at v6 (v7 removed), whose next sequence is 7. So this makes
# the same three publishes and nothing else: an unchanged v7 (as W2's), then the screen's title edited
# the way W5 does for v8 and v9, the CLI called as W3's w3_publish calls it. v9 is at the host's stored
# rollback floor (9, set by S9), so it loads; v7 and v8 are below it and never run. Uses W3's
# w3_title, w3_publish and w3_signed_sequence (defined by w3/android-static.sh or w3/ios-static.sh),
# W3, EV, ok and bad.
echo "--- M0 prerequisite (local-maven): the static site at v9"
w3_publish v7-m0 && grep -q "published v7 (sequence 7, channel stable" "$EV/w3-publish-v7-m0.log" && w3_signed_sequence 7 \
  && ok "M0 (site): keliver-publish wrote v7 unchanged (W2's publish on the other routes), so the next two are v8 and v9" \
  || { bad "M0 (site): publish v7"; tail -20 "$EV/w3-publish-v7-m0.log"; }
w3_title Attic Garage && w3_publish v8-update && grep -q "published v8 (sequence 8, channel stable" "$EV/w3-publish-v8-update.log" && w3_signed_sequence 8 \
  && ok "M0 (site): keliver-publish wrote v8 (\"Garage\"), the bundle W5's rows would have published" \
  || { bad "M0 (site): publish v8"; tail -20 "$EV/w3-publish-v8-update.log"; }
w3_title Garage Cellar && w3_publish v9-update && grep -q "published v9 (sequence 9, channel stable" "$EV/w3-publish-v9-update.log" && w3_signed_sequence 9 \
  && ok "M0 (site): keliver-publish wrote v9 (\"Cellar\"): the site is at v9, which M0's T1-T4 expect" \
  || { bad "M0 (site): publish v9"; tail -20 "$EV/w3-publish-v9-update.log"; }
cp "$W3/site/bundles/index.json" "$EV/w3-index-v9.json" 2>/dev/null
