# Play Console: what to paste

**App name:** Wytness
**Short description:** Record video that shows if anyone changed it. Free, private, no ads.
**Privacy policy:** https://yashjani99.github.io/wytness/privacy.html
**Website:** https://yashjani99.github.io/wytness/
**Contact:** yashjani.ca@gmail.com
**File to upload:** `app/build/outputs/bundle/release/app-release.aab`

**Full description**
Wytness seals your video as you film. Every few seconds is fingerprinted, linked to the piece before it and signed by a key kept in your phone's secure hardware. Later, anyone can check in a browser whether the recording was changed.

- One tap to record, or press volume down three times
- Guided modes for a car accident, rental walkthrough, unboxing and more
- Safety mode texts your trusted contacts
- Copies stay on your phone and, if you choose, in your own Google Drive
- A PDF certificate that explains how to check the recording
- No Wytness servers, no ads, no tracking

Wytness makes recordings tamper-evident. It can't prove that what was in front of the camera was real, and it can't promise that a court will accept a recording. Laws on recording differ, so check the rules where you are.

**Permissions form**
- SEND_SMS: Safety mode texts contacts the user picked, from the user's own number, when the user starts it. Without permission the user presses send.
- Accessibility service: only detects three presses of volume down, so recording can start on a locked phone. Off until the user agrees. Reads no screen content.
- Camera, microphone and location while recording: started by the user, with a visible notification.

**Data safety form:** the developer receives no data. Read Google's definitions as you answer: uploads to the user's own Drive and texts to contacts are started by the user.

# Form answers, in Play Console order

**Create app:** Wytness · English (Canada) · App · Free. The two declarations (program policies, US export laws) are legal statements, so Yash ticks them.
**Signing:** let Google manage the app signing key; its fingerprints are already in the checker.
**Graphics:** `docs/play/icon-512.png`, `docs/play/feature-1024x500.png`, `docs/play/phone-1-home.png`, `docs/play/phone-2-seal.png`, `docs/play/phone-3-library.png` (4 screenshots are needed to be eligible for promotion).
**Category:** Tools.

| Form | Answer |
|---|---|
| Privacy policy | https://yashjani99.github.io/wytness/privacy.html |
| App access | All functions available without special access. No login. Google Drive is optional. |
| Ads | No ads |
| Content rating | Category: utility. No violence, sex, language, drugs or gambling in the app. Users can share recordings and location with contacts they choose; no public sharing or chat inside the app. |
| Target audience | 18 and over |
| News, government, financial, health | No to all |
| Advertising ID | Not used |

**Data safety (suggested, cautious answers; Yash confirms)**
- Collects or shares data: Yes. Google counts data leaving the phone, even though it goes to the user's own Drive or contacts and never to the developer.
- Types: precise and approximate location, videos, voice or sound recordings. Optional. Purpose: app functionality.
- Shared: No, because each transfer is started by the user (Drive, texts). Check this against Google's wording.
- All data encrypted in transit: No. Drive and timestamps are, but ordinary texts are not.
- Account creation: none. Users delete data in the app and in their own Drive.

**SMS permission:** SEND_SMS only. Choose the physical safety / emergency alerts exception. Core feature: Safety mode.

**Precise location (saved 21 December 2026):** one-time location sharing and automated location tagging. Approximate location can't show which intersection or building. The location button doesn't fit because recording can start from a locked phone and must keep updating.

**Accessibility:** not an accessibility tool. Purpose: app functionality. The app explains the use and asks for agreement before opening the setting.

**Foreground services:** camera, microphone and location. "The user starts a video recording. It must continue when the screen locks, because stopping would lose evidence. A notification stays visible and the user can stop at any time."

**Demo videos Google is likely to ask for (Yash films):** 1) agree to the volume shortcut, turn it on, press three times, recording starts; 2) start recording, lock the phone, show the notification, stop; 3) start Safety mode and show the text sent.
