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

### 3. Enable Google Sign-In & Cloud Sync in GitHub Builds (Required for Login)
AI Studio omits Firebase credentials when pushing to GitHub. To log in with Google in a GitHub-built APK, add these two secrets in **Settings → Secrets and variables → Actions** (copy their contents from AI Studio's file explorer):
- `GOOGLE_SERVICES_JSON`: Full contents of `app/google-services.json`
- `DEBUG_KEYSTORE_BASE64`: Full contents of `debug.keystore.base64` (ensures the APK signing SHA-1 matches Firebase)

*(Tip: Alternatively, export an APK directly from AI Studio's **Settings → Generate APK** menu, which already bundles both files.)*

### 4. Optional: Signed Release APK (`AnkiFusion-release.apk`)
To also export a release-signed APK, add these three **Repository Secrets** in **Settings → Secrets and variables → Actions**:
- `KEYSTORE_BASE64`: Base64-encoded `.jks` keystore (with key alias `upload`)
- `STORE_PASSWORD`: Keystore password
- `KEY_PASSWORD`: Key password
