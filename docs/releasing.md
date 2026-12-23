# Release a version

A tag such as `v0.1.0` starts the workflow [`release.yml`](../.github/workflows/release.yml). It builds and tests the
packages, then creates a **draft** release that only maintainers see. Nothing is public until you publish the draft.

The app on Windows and Linux looks for the newest published release when it starts. So publishing the draft offers the
update to everyone. Drafts and pre-releases are not offered.

## Once: the Android signing key

Without this key, a release has no APK and the rest works.

Android only updates an app when the new version is signed with the same key. **If you lose the key or its password,
nobody can update the app anymore.** Keep a copy of both somewhere safe, outside this repository.

These commands are for PowerShell, in a folder outside the repository. Create the key; `keytool` comes with the JDK and
asks for a password and a name:

```powershell
& "$env:JAVA_HOME\bin\keytool.exe" -genkeypair -keystore release.jks -alias vn-patch-radar -keyalg RSA -keysize 4096 -validity 20000
```

The name you enter is visible to everyone in every APK. Then add three secrets to the repository. The last command asks
for the password:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\release.jks")) | gh secret set ANDROID_KEYSTORE_BASE64 --repo martin-t-t/vn-patch-radar
gh secret set ANDROID_KEY_ALIAS --body vn-patch-radar --repo martin-t-t/vn-patch-radar
gh secret set ANDROID_KEYSTORE_PASSWORD --repo martin-t-t/vn-patch-radar
```

## Before the first public release

- [ ] Optional: choose a licence and add it as `LICENSE`. Without one, others may not reuse the code.
- [ ] Read the [VNDB data licence](https://vndb.org/d17#4) and check that the app meets its terms.

## Each release

1. Set `app.version` in `gradle.properties`, as three numbers below 100, and merge that into `main`.
2. Tag that commit and push the tag:

   ```sh
   git tag v0.1.0 && git push origin v0.1.0
   ```

3. When the workflow is done, install the packages of the draft on each device, over the previous version. Check that
   settings and matches are still there.
4. Edit the notes and publish the draft.

To get packages for testing without a tag, open the **Packages** workflow, choose **Run workflow**, and download them from
the finished run. The APK is not included, as it would be unsigned; use `:androidApp:assembleDebug` instead.
