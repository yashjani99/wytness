# Wytness version 1 design

Status: approach B (continuous recording, cut without stopping) approved by Yash 2026-12-21,
who asked for all steps to be completed. Items marked **[call]** are Claude's decisions,
not Yash's; each can be changed.

## Intent
One tap records video that seals itself every few seconds and copies itself to the user's own
Google Drive. Anyone can check it later, free, without trusting Wytness or a server.
Failure would be: a doctored recording that passes; a genuine one that fails; lost moments.

## Approaches considered for cutting video
- A. Stop/restart the recorder: simplest, but drops moments at each cut. Rejected.
- **B. One continuous encoder, cut at keyframes into self-playing MP4 pieces. Chosen.**
- C. One long file sealed by byte range: tidy, but sections do not play alone. Rejected.

## Recording folder
    start.json               signed: who/what/when, keys, attestation
    chunk-00000.mp4          video + audio
    chunk-00000.sensors.jsonl  GPS, accelerometer, gyroscope
    chunk-00000.json         signed manifest
    chunk-00000.ots          public timestamp receipt (when obtained)
    end.json                 signed: chunk count, reason

## Changes from the compliance doc's manifest, and why  [call]
1. **The signature covers the whole manifest**, not only the video hash. Otherwise time, place
   and mode could be edited unnoticed.
2. **The chain links manifests** (`prev` = SHA-256 of the previous record's signed bytes), so it
   covers everything, including the start record.
3. **`end.json` is signed and states the chunk count.** Without it, cutting off the end is invisible.
   No end record = "ended unexpectedly": phone died, or the end was removed. We say both.
4. **`sha256` covers the video file alone; `sensors_sha256` covers the sensor file.** The doc hashed
   them together; the website mock hashed video alone. Separate hashes let either be checked.
5. **One fresh hardware key per recording, destroyed when the recording ends.** Nobody, including
   the owner, can re-sign an edited copy later. Recordings also cannot be linked by key.
   Keys are prepared ahead of time so starting stays fast.
6. **The post-quantum key is bound to the hardware key**: the attestation challenge is
   SHA-256("wytness-key-v1" || PQ public key).
7. **Play Integrity is left out.** Reading its verdict needs a server or publishing a secret. Key
   attestation already reports boot state (locked/unlocked/modified) and which app made the key.
8. **Receipts are sidecar files**, since they arrive after signing.
9. Coordinates are strings with 6 decimals; no floating-point numbers are ever signed.

### Signed bytes
Manifest minus its `signatures` field, as canonical JSON: keys sorted by UTF-16 code unit, no
whitespace, integers only, minimal string escaping (RFC 8785 subset), UTF-8. The signature input is
`"wytness-manifest-v1\n"` + those bytes. Signatures: ECDSA P-256/SHA-256 (DER) and ML-DSA-65.

## Checker verdicts
- **Untouched**: hashes, chain, both signatures, end record all good, and the key is proven to be
  in genuine phone hardware, made by the real Wytness app, on a phone with verified boot.
- **Tampered**, naming the pieces.
- **Missing pieces**, naming them.
- **Ended unexpectedly**: everything present is good, but no end record.
- **Origin not proven**: files are consistent, but attestation fails. Never shown as "untouched".
Timestamps are shown separately: confirmed at time T, pending, or none.
The checker is a self-contained static page; files never leave the browser. Its only network call
looks up a Bitcoin block by height. The same code runs as a command-line tool.

## Timestamps
The newest unstamped record is submitted; the chain means it also covers everything earlier.
Only a salted hash is sent.

## Capture
CameraX feeds a SurfaceTexture; a GL thread draws each frame to the H.264 encoder and, when
visible, the preview. The preview can come and go (screen lock) without disturbing recording.
First cut after ~1 s, then every ~4 s, always at a keyframe. Audio samples go to the piece whose
time range holds them; none are dropped or repeated.
"Under 1 s from tap to first sealed frame" is read as: first frame recorded in under 1 s.

## Triggers
Button; widget; volume-down x3 through an accessibility service, which opens the recorder over the
lock screen (Android forbids starting the camera invisibly from the background). Must be proven on
the S26, screen off included.

## Rights cards
Card files carry `reviewed_by` and `reviewed_on`. Without both, the app shows the fallback card.
No card has been reviewed, so **every country shows the fallback today**.

## Not in version 1  [call]
Simultaneous front camera, dashcam rolling loop, side-by-side rental view, mode-specific PDF
layouts, second (RFC 3161) timestamp source, SynthID.

## Needs Yash's accounts
Google Cloud OAuth setup for Drive; release signing key; Play Console; GitHub Pages; lawyer review.
