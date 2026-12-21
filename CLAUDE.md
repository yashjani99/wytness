# Wytness

Android app (Kotlin) that records tamper-evident video. Every few seconds of footage is
hashed, chained, signed in hardware and timestamped, so anyone can later verify it is untouched.
Owner: Yash (solo dev, Ontario). Yash does not write code; Claude writes all of it.

## Reference docs (read before big decisions)
- Architecture: https://claude.ai/artifact/3yzTRP6EA1qETkxLogzW9c
- Documentation and compliance: https://claude.ai/artifact/7LNKD1PBEiVfLgv9yLwcQ4
- App design (screens, icon, setup tour): https://claude.ai/artifact/Fvu5L27cFu3bwu7v7Rrhep
- Website mock (checker, APK download): https://claude.ai/artifact/3CCdNEHmf29WP7M6UuRcdH

## Hard constraints
- No own server. Footage goes to the user's Google Drive (drive.file scope) plus a local copy.
- Near-zero running cost. Free services only: OpenTimestamps, GitHub Pages for the web checker.
- Safety features are free forever. Paid features (rental, insurance, business) come later.
- Never claim recordings are "court-admissible" or "official". Say "tamper-evident".
- Right-to-record cards ship only after legal review; unreviewed countries show the fallback card.
- No analytics or ad SDKs in safety features.

## Stack
- Kotlin, Jetpack Compose, minSdk 26, targetSdk latest stable
- CameraX, foreground service (type camera|microphone|location), WorkManager
- Android Keystore (StrongBox if available) + Key Attestation; ML-DSA post-quantum signature
- SHA-256 hash chain; manifest JSON per chunk (format in the compliance doc)
- Google Drive REST API v3; OpenTimestamps for receipts
- iPhone later in Swift, same manifest format

## Modules
capture · seal · triggers · modes · storage · alerts · timestamp · rights · reports · checker (web)

## Modes (config files, not separate code paths)
Quick Record (default), Safety, Car accident, Witness, Rental walkthrough, Handover,
Dashcam, Unboxing, Workplace incident, Police stop.

## Version 1 scope
All triggers (button, widget, volume-down x3), capture + sealing, Drive upload + local
backup, trusted-contact SMS with Drive link, PDF certificate, web checker, setup tour,
right-to-record card for researched countries.

## UX rules
- Record is one tap from launch; under 1 s from tap to first sealed frame.
- Stop needs a 2-second hold. Touch targets >= 44 px. Main actions in thumb reach.
- WCAG 2.1 AA: contrast 4.5:1, TalkBack labels, font scale to 200%.
- Colours: navy #0A1628, surface #13233D, teal #2BC4A9, record red #E5484D.
  Fonts: Space Grotesk (headings), Inter (body).

## Skills to use
- superpowers (obra): brainstorm -> write-plan -> execute-plan for each feature; TDD and
  systematic debugging always. Plan before touching code.
- Trail of Bits security skills: audit the seal, Keystore, signature and manifest code,
  and the web checker, before each release. This app's whole value is that it can't be faked.
- web-asset-generator: launcher icons, favicon and social preview images from the icon design.
- frontend-design: the public website and web checker (bold, not generic; match app colours).
- webapp-testing / playwright-skill: test the web checker end to end (good file, tampered
  file, missing chunk, wrong manifest).
- pdf (anthropics/skills): reference for the PDF certificate layout and checks.
- skill-creator: turn repeated Wytness workflows into project skills (e.g. "add a new mode",
  "add a country rights card").
Not used now: Expo skills (we're native Kotlin), ios-simulator-skill (iPhone comes later).

## How to work
- Build in small, testable steps; run the build and tests before saying something works.
- Explain choices in plain language; Yash approves direction, not code details.
- Ask before adding any paid service or anything that sends user data off the phone.
