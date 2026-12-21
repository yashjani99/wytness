# Steps only Yash can do

## 1. Google Drive: set up on 21 December 2026
Google Cloud project `wytness-518406`: Drive API on, `drive.file` scope only, two Android clients (test and release), Yash as test user, **billing disabled so it cannot be charged**. Leave billing off.
Still to do:
1. Done on 21 December 2026: Drive connected on the S26 and 11 test recordings uploaded, including one made offline. Not tested: the contact text with its Drive link.
2. Before launch, open **Audience** and choose **Publish app**. While the status is "Testing", only test users can connect and Google disconnects them after 7 days. The Branding page must be completed first.

## 2. Back up the release key
Folder: `C:\Users\Owner\.wytness-release` (both files). Copy it somewhere safe and private, such as a password manager or an encrypted USB stick. If it is lost, Google can reset the upload key for the Play version, but copies given out outside Play can't be updated. If it leaks, someone else could sign fakes that pass as Wytness. Never put it in GitHub.

## 3. Website and checker: live
https://yashjani99.github.io/wytness/ . To update it, push to `main`, then run "Publish website" under Actions.

## 4. Play Store
- Saved in Play Console as drafts on 21 December 2026: store text, icon, feature graphic, 3 phone screenshots, category, contact details and 8 of 10 App content forms. Internal test is live since 21 December 2026 (version code 1). Still open: data safety, SMS (tick the declarations), accessibility and foreground service (both need a video link), and an unfinished second content rating questionnaire.
- Text to paste is in `docs/play-listing.md`.
- Start with **Internal testing**, not production. Some personal accounts must also run a closed test with several testers before launch; Play Console says if yours does.
- **Signing: Google Play signs the Play version** (decided 21 December 2026). Its three keys (current, post-quantum, original) are in `checker/src/app-identity.json`; two are also registered in Google Cloud for Drive. Your own key signs uploads and any copy given out outside Play; those copies cannot be updated through Play.
- Before launch: install from the internal test, record, and check that the checker says Untouched. This proves which key the phone reports.
- Declarations needed: text messages, accessibility service, camera/microphone/location while recording, and data safety. Google may refuse the SMS permission; the app then falls back to you pressing send.

## 5. People
- Lawyer: right-to-record cards, sound-recording wording, privacy policy (English and French).
- Independent security review (Trail of Bits skills or a person) before release.

Before each release: `node checker/scripts/update-trust.js`, then rebuild and run every test.
