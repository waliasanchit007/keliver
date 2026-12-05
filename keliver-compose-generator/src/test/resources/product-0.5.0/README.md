# The frozen 0.5.0 locks

Empty until the `v0.5.0` release step (RELEASING.md, Libraries, step 2): copy `core.lock.json`, `coil.lock.json`,
`material3-pickers.lock.json` and `material3-overlays.lock.json` here, each with `"frozen": true`, and `root.lock.json` and
`values.lock.json` as they are (they have no `frozen` flag; they are checked append-only). `OptionalGroupMoveTest`
then runs `checkAppendOnly(<copy>, <checked-in lock>)` for every `*.lock.json` in this folder, so no later change can
remove, move or unfreeze anything the wire was committed to. Do not edit these files afterwards.
