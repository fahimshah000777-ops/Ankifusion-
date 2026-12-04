# AnkiFusion

Dual-profile Anki companion app for Android with Quick Notes, an offline interactive Glance home screen widget, and Google-authenticated Cloud Firestore sync.

## Export APK from GitHub

Every push to `main` or `master` automatically builds an installable APK via `.github/workflows/build-apk.yml`.

### 1. Download from GitHub Actions (No extra setup required)
1. Push this repository to GitHub.
2. Open your repository on GitHub and click the **Actions** tab.
3. Select the latest **Build & Export APK** workflow run (or click **Run workflow** to trigger one manually).
4. Scroll down to **Artifacts** and click **AnkiFusion-APK** to download the zip containing `AnkiFusion-debug.apk`.

### 2. Publish to GitHub Releases
- Push a version tag such as `v1.0.0`, **or** trigger **Run workflow** with **Create a GitHub Release with attached APK** checked.
- Download `AnkiFusion-debug.apk` directly from the repository's **Releases** page.

### 3. Using Offline vs. Enabling Cloud Sync in GitHub Builds
GitHub-built APKs work immediately in **Offline Local Mode**: tap **Continue Offline (Local Anki)** on the welcome screen to use Account A & B, AnkiDroid sync, `.apkg`/`.csv` import, Quick Notes, and the home screen widget locally without signing in.

If you later want multi-device Google Sign-In & Cloud Firestore sync on a GitHub-built APK, register package `com.aistudio.ankifusion.rtxqkp` in your own Firebase project (with Firestore enabled) and add these secrets in **Settings → Secrets and variables → Actions**:
- `GOOGLE_SERVICES_JSON`: Full contents of your Firebase `google-services.json`
- `DEBUG_KEYSTORE_BASE64`: Optional Base64-encoded debug keystore whose SHA-1 matches your Firebase Android app registration

### 4. Optional: Signed Release APK (`AnkiFusion-release.apk`)
To also export a release-signed APK, add these three **Repository Secrets** in **Settings → Secrets and variables → Actions**:
- `KEYSTORE_BASE64`: Base64-encoded `.jks` keystore (with key alias `upload`)
- `STORE_PASSWORD`: Keystore password
- `KEY_PASSWORD`: Key password
