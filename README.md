# storage-saver

An Android app that finds photos and videos present on two phones, so the copies on the main
phone can be removed to free space.

## Status

Step 1 of 5 is written. It has not been compiled or run yet.

| Step | What it adds | State |
|---|---|---|
| 1 | Scan this phone, fingerprint every photo and video, show the totals | written, untested |
| 2 | Export the fingerprint list, import the other phone's list, show matches | not started |
| 3 | Review matches and move the confirmed ones to trash | not started |
| 4 | Direct phone-to-phone pairing instead of a file | not started |
| 5 | Matching for resized or recompressed copies | not started |

## Build and run

1. Open this folder in Android Studio and let it sync.
2. If Android Studio offers to upgrade the Android Gradle Plugin or Gradle, accept.
3. Connect a phone with USB debugging on (Android 11 or newer) and press Run.

There is no `gradlew` script in the repo; Android Studio does not need one. To build from a
terminal, generate it once with `gradle wrapper`.

## How step 1 works

- `MediaScanner` lists every image and video in `MediaStore` and computes a SHA-256 hash of each
  file's bytes. Two files with the same hash are the same file.
- `IndexDb` stores the results in a local SQLite database. A file whose size and modified time
  have not changed is not hashed again, so a stopped scan continues where it left off.
- `ScanViewModel` and `MainActivity` are the single screen: permission request, scan button,
  progress, and totals.

Nothing leaves the phone.

## Known limits

- Hashing runs only while the app is open. The first scan of a large library can take a long
  time; the screen is kept on during it.
- On Android 14 and newer, choosing "Select photos" instead of "Allow all" makes the app see
  only the selected photos.
- Exact hashes do not match copies that were resized or recompressed, for example photos sent
  through a messaging app. Step 5 covers those.
