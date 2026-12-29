# The frozen 0.5.0 locks

Filled at the 0.5.0 freeze, 2026-12-29 (RELEASING.md, "The 0.5.0 checklist", rows F2–F3): after the extras lock's pre-freeze
reset, `bash scripts/keliver-freeze-locks.sh .` set `"frozen": true` in `core.lock.json`, `coil.lock.json`,
`material3-pickers.lock.json` and `material3-overlays.lock.json` and copied them here, with `root.lock.json`,
`values.lock.json` and `core-extras.lock.json` as they are (those three have no `frozen` flag; they are checked
append-only). `OptionalGroupMoveTest` then runs `checkAppendOnly(<copy>, <checked-in lock>)` for every group lock in this
folder (and the root's and values' checks), and `ExtrasLockTest` holds the extras lock to its copy, so no later change can
remove, move or unfreeze anything the wire was committed to. Once any group lock is frozen or any copy exists, all seven
copies must exist and the four group locks must be frozen: a missing one fails instead of passing vacuously.
`core.lock.json` (level 44) and `material3-pickers.lock.json` (level 5) were copied once more on the same day, before 0.5.0 was
published, for three appended arguments (design §45.8); by hand, because the script refuses a frozen lock.
Do not edit these files afterwards. `scripts/keliver-freeze-rehearsal.sh` shows each of these guards failing on a broken freeze.
