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

### 3. Ready to Use Out of the Box (No Setup Files Needed)
GitHub-built APKs launch directly into **Local Mode** with no login required and no extra files or secrets needed. All core features work right away:
- Dual Account A & Account B profiles (AnkiDroid sync + `.apkg`/`.csv` import)
- Unified review queue with Again / Hard / Good / Easy ratings
- Offline Quick Notes (`+` FAB) and interactive Home Screen Glance Widget

*(Optional: If you ever want multi-device cloud backup on a GitHub build using your own Firebase project, register `com.aistudio.ankifusion.rtxqkp` in Firebase and add `GOOGLE_SERVICES_JSON` in Repository Secrets.)*

### 4. Optional: Signed Release APK (`AnkiFusion-release.apk`)
To also export a release-signed APK, add these three **Repository Secrets** in **Settings → Secrets and variables → Actions**:
- `KEYSTORE_BASE64`: Base64-encoded `.jks` keystore (with key alias `upload`)
- `STORE_PASSWORD`: Keystore password
- `KEY_PASSWORD`: Key password
