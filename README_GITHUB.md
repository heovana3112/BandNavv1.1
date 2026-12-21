# Build BandNav APK with GitHub Actions

1. Upload the contents of this `BandNav` folder to a GitHub repository (the project files must be at the repository root; do not upload the outer ZIP file).
2. Use the default branch named `main`.
3. Open the repository's **Actions** tab. If prompted, enable GitHub Actions.
4. The workflow runs on every push to `main`. You can also select **Build BandNav APK** and choose **Run workflow**.
5. Open the completed workflow run, find **Artifacts**, and download `BandNav-debug-apk`.
6. Extract the downloaded artifact ZIP. It contains `app-debug.apk`.

The workflow uses Java 17, Android SDK Platform 35, and Gradle 8.13. It invokes the installed Gradle command directly, so this source package does not need the Gradle wrapper executable.

This is a debug APK for testing, not a signed release APK for Play Store distribution.
