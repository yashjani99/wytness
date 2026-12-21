# Steps only Yash can do

## 1. Google Drive (free, about 10 minutes)
1. Open https://console.cloud.google.com/projectcreate and create a project named `Wytness`.
2. Open https://console.cloud.google.com/apis/library/drive.googleapis.com, check the project is Wytness, press **Enable**.
3. Open https://console.cloud.google.com/auth/overview, press **Get started**. App name `Wytness`, your email, audience **External**, finish.
4. Under **Data access**, add the scope `https://www.googleapis.com/auth/drive.file`. No other scope.
5. Under **Clients**, create a client: type **Android**, package `com.wytness.app`, SHA-1:
   `07:07:20:A5:45:F6:9B:A6:94:92:C6:CE:6E:0A:18:6C:DD:24:D3:75` (test version)
6. Create a second Android client, same package, SHA-1:
   `F6:64:78:2B:FC:0D:1A:B9:0B:8C:D3:7B:6B:97:3C:E6:03:26:F3:71` (release version)
7. Under **Audience**, add your own Google address as a test user. While the status is "Testing", Google disconnects the app after 7 days; choose **Publish app** before launch.
8. Wait a few minutes, then press Connect Google Drive in Wytness. Nothing needs copying into the app.

## 2. Back up the release key
Folder: `C:\Users\Owner\.wytness-release` (both files). Copy it somewhere safe and private, such as a password manager or an encrypted USB stick. If it is lost, the app can't be updated. If it leaks, someone else could sign fakes that pass as Wytness. Never put it in GitHub.

## 3. Website and checker
1. Fill in `site/config.json`: public address, a contact email you are happy to make public, the name of the person responsible for privacy, and a start date.
2. Free GitHub Pages needs a public repository. Decide whether the code can be public.
3. In the repository's Settings, Pages, choose **GitHub Actions**, then run "Publish website".

## 4. Play Store
- When creating the app, choose to **use your own app signing key** and give Play the release key. Otherwise Google signs with a different key and the checker will not recognise the app.
- Declarations needed: text messages, accessibility service, camera/microphone/location while recording, and data safety. Google may refuse the SMS permission; the app then falls back to you pressing send.

## 5. People
- Lawyer: right-to-record cards, sound-recording wording, privacy policy (English and French).
- Independent security review (Trail of Bits skills or a person) before release.

Before each release: `node checker/scripts/update-trust.js`, then rebuild and run every test.
