# MediaVault 1.8

[Download for ARM64](https://github.com/pastemedia/Free-Video-Downloader-/releases/download/v1.8/MediaVault-1.8-arm64-v8a.apk) · [Universal APK](https://github.com/pastemedia/Free-Video-Downloader-/releases/download/v1.8/MediaVault-1.8-universal.apk) · [Release notes and checksums](https://github.com/pastemedia/Free-Video-Downloader-/releases/tag/v1.8)

MediaVault is an Android downloader and encrypted media library. Requires Android 10 or newer and enough free space for input, conversion and encryption. Allow at least twice the expected file size, plus space for the app and its native runtimes. Supported processors are arm64-v8a, armeabi-v7a and x86_64.

## Choosing a build

Choose MediaVault-1.8-arm64-v8a.apk for an ARM64 Android system. Use MediaVault-1.8-universal.apk if unsure. Both APKs have the same app identity. Install only one. Android 10 is the minimum. Some FFmpeg libraries require 4 KiB page compatibility. Media conversion on 16 KiB page devices is unverified and may fail.

## Batch downloads and playlists

1. Choose **Home → Batch, playlist or schedule**. For a single scheduled job, enter one link and choose **Review links**.
2. Paste up to 50 public HTTPS links, one per line, or import a plain UTF-8 .txt file up to 256 KiB. For a playlist, paste its URL and tap **Load playlist**. This checks the first 50 entries. Availability varies by site. Flagged live, private and protected entries are skipped.
3. Review the list and uncheck unwanted items. Auto requests the highest available MP4 up to 2160p for video. It keeps supported original documents and original video containers where available. Direct audio links use MP3 for MP3 sources and M4A otherwise. Select MP3 or M4A explicitly for audio-only posts. A requested exact video height can fail if the service lacks that format.
4. Choose **Schedule** for a future date and local time or queue immediately. Android treats the time as the earliest start. Battery and network constraints still apply. Entries resolve individually when their transfers start. Existing active, paused or saved jobs with the same normalized URL and format are skipped.
5. In **Transfers**, search by title or use filters. Pause all and Resume all apply to matching rows. A scheduled job resumed early retains its original start time. Search also works in Library.

## Optional extractor updates

The app ships with yt-dlp 2026.12.12. Settings offers **Update now**, opt-in daily automatic checks on unmetered connections, and **Restore bundled** to disable automatic updates and return to the original extractor. Switching off automatic checks alone leaves the installed version selected.

Updates run executable Python code from the official yt-dlp stable GitHub release. MediaVault checks the release URL, size, GitHub SHA-256 digest and archive structure before selecting it. The digest and binary depend on the same GitHub publisher. There is no independent publisher signature check. Leave this off if you prefer the APK-bundled version. New extractor releases may be incompatible with the bundled Android runtime. Restore bundled if analysis fails after an update. The manual check uses your current network.

## Background downloads

Start a download while MediaVault is open. On Android 13 or later, choose **Allow** when the notification prompt appears to see progress outside the app. You can switch apps or turn off the screen. Tap a download notification to return to Transfers. The notification omits titles and links. Percentages depend on the server reporting a size.

Open **Settings → Background downloads** to check notification status and enable or manage alerts. After a denial, enable notifications for MediaVault and the Downloads channel in Android settings. Notification permission controls visibility. Android can run foreground data transfers even when permission is denied. Android battery restrictions, data limits or a force stop can delay or interrupt work. Reopen the app and check Transfers if a job stalls. No battery exemption or unrestricted storage access is requested.

## Protection

Open **Settings → Protection** for counts and controls. The built-in browser filters requests against 103,021 ad and tracker domains and 125,188 threat domains in the bundled lists. Matching includes subdomains. Same-site ads, some redirects and video ads can get through. These filters do not cover other apps or every connection made by the social media extractor.

- New files are checked before conversion and converted outputs are checked before vault storage. Scans run locally and add a read pass for large files. A finding blocks the transfer.
- Use **Scan vault** after upgrading or updating the lists. You can also scan one saved item in Library. A flagged saved item stays encrypted and is marked Quarantined. Playback, sharing and export are disabled. Deletion is permanent. Some legitimate files may trigger warnings.
- **Scan file** opens the Android file picker. This check reports findings without changing the original file. A cloud provider may need to retrieve the selected file. MediaVault does not upload files or hashes for scanning. Keep the panel open until a manual scan finishes.
- **Update protection lists** contacts GitHub over HTTPS to fetch HaGeZi LIGHT and TIF mini domain lists and Romain Marcoux's SHA-256 data. The app checks the list format and size before switching. Updates are manual. The lists rely on the upstream publishers. Attribution, URLs and licenses are in app/src/main/assets/protection.

The bundled scanner compares the entire file against 145,377 known hashes and checks selected executable and script headers. It checks the first 512 KiB of recognized PDF and legacy Office documents for selected active objects and macro indicators. It does not unpack archives or monitor installed apps. New or changed malware can escape detection. A scan with no findings cannot establish safety. Keep Android, System WebView and Google Play Protect up to date.

## Browser and one-tap downloads

1. Select **Browser**. The start screen displays a search field, quick links and bookmarks without starting Android WebView or making a request. Tap a shortcut or enter a site or search term and press **Go**. Plain search terms go to Brave Search.
2. Start playback. The app lists supported direct media requests and HTML video/audio sources below the page. Select a detected item or **Page**. For social posts with separate streams, prefer **Page** to get the complete video and sound.
3. Tap **Save to vault** to request the highest listed MP4 resolution up to 2160p, or the first available format if no MP4 is listed. Select **Formats** to send a link to Home, then **Analyze link** to choose quality or audio. Detection never starts a download on its own.
4. Tap the star to save, open or remove encrypted bookmarks. Closing the Browser tab ends the in-app browser session. Download records and bookmarks remain until deleted.

The house button next to the address field closes the current web session and returns to the start screen. If a page fails to open, tap **Retry** or **Browser start**. If WebView is unavailable, update Android System WebView and Chrome in Google Play and reopen MediaVault. For a public HTTPS media link, **Use in Home** lets you analyze the link without opening WebView. Avoid uninstalling MediaVault or clearing its data because this deletes your library.

The built-in browser uses Android System WebView. Keep it updated. JavaScript is enabled for playback. The app disables cookies, DOM storage, pop-ups, local file access and location, blocks selected advertising and tracking domains, and requests HTTPS and Safe Browsing. It clears WebView history and cache on normal tab close. These settings can break login flows or playback. They do not guarantee anonymity or erase every system, network or website record. Use only trusted public sites. Brave Shields applies only in the optional external Brave browser.

## File management

- **Transfers** filters active, paused and failed jobs. Pause applies during queuing, link resolution, retry waits and network downloads. Conversion and encryption can be cancelled. Resume can restart from zero if the host does not support safe continuation. A pause may take time to release an outstanding network request. Interrupted files remain in private working storage until resumed or deleted.
- **Library** filters video, audio and documents. **Play** uses the offline player for supported media. **Share** asks for confirmation and gives a selected app temporary read access. New reads expire after ten minutes. Copies already made by the recipient remain accessible to it. Some apps require a seekable file. Use Save as if that happens.
- **Save as / SD** opens Android's file picker after confirmation. Choose the SD card if Android exposes it. The copy is unencrypted, and the encrypted original remains in internal storage. Keep MediaVault running until the copy finishes. This is an export after download. It still requires internal storage.
- Direct public URLs ending in M4V, MOV, AVI, WMV, MKV or WebM can be saved in the original container. Playback depends on the phone and the codecs. Direct PDF, UTF-8 TXT, legacy DOC and XLS files are stored in their original format. Document checks are limited to signatures, text decoding and basic format markers. Office files with unusual layouts may be rejected. No document is opened automatically. Protection checks for a limited set of indicators and can miss malicious macros or scripts. Only open documents from trusted sources.

## Faster downloads

**Settings → Parallel downloads** is enabled by default. For fresh media files of at least 12 MiB, the app can use three concurrent connections when the server advertises byte ranges, a known size, identity encoding and a strong ETag. Each additional response must match the final URL, requested interval, size and ETag. Rejected ranges fall back to the original stream when possible. Pausing can discard noncontiguous chunks. Try switching this off if a host throttles multiple connections or if you want to minimize extra data usage. Resumed transfers use one stream.

The speed next to a running transfer is an estimate from recently received bytes. It excludes scanning, conversion and encryption. Multiple connections can help when a host limits individual streams. They do not increase the bandwidth of your internet service.

For a quick audio download, choose M4A when the source is AAC. MediaVault can copy compatible audio without encoding it a second time. MP3 sources can also be copied to MP3. Converting AAC or Opus to MP3 still requires encoding.

Newly queued items can reuse an analyzed stream selection once for up to two minutes. Expired URLs are resolved again. The temporary selection stays in app memory and contains at most eight jobs. Pending jobs still use the encrypted source link after a restart.

Separate video and audio files download concurrently within one job. Download percentages combine their byte counts when sizes are available. Up to two jobs can run at once. The app checks media and encrypts it after processing. Server throttling, network conditions and Android background limits can still affect download time.

## Security update

Install MediaVault-1.8-universal.apk over the earlier personal APK. Do not uninstall to fix a signature mismatch. Uninstallation deletes private media and keys. This release retains the original vault format and signing identity.

- There is no app lock, idle timer or biometric prompt. Anyone with access to your unlocked phone can open, share, delete and export files. Use a device screen lock. Sharing, export and deletion still show confirmation dialogs.
- The app hides its task from Recents, rejects obscured touches, requests overlay hiding on Android 12+, excludes vault data from Android backup and device transfer, and suppresses notification details on secure lock screens.
- Use public HTTPS domain names. Numeric IP links, local names and suspicious file signatures are rejected. Downloads omit site-provided Referer and Origin headers, and drop optional headers on cross-host redirects. Some sites may refuse the download.

## Optional Brave browsing

Install the official stable Brave Android app from Google Play. In Brave settings choose aggressive tracker and ad blocking if available. Review cookie settings and keep Safe Browsing enabled. On Home, choose **Browse with Brave** or enter an HTTPS address and choose **Open link in Brave**. Review the destination and tap **Open Brave**. Share a public link back to MediaVault from Brave to analyze it.

MediaVault checks the package and [Brave's published signing certificate](https://brave.com/.well-known/assetlinks.json) before requesting a browser Custom Tab. The browser runs separately and may open its normal window. Without a matching Brave installation the action stays closed. MediaVault checks the initial address only. Brave handles subsequent requests, redirects, site permissions, cookies and history. This is not guaranteed private browsing. The complete link, including any query token, goes to Brave after confirmation. The vault screen protections do not extend to Brave. Brave Shields does not filter the app's own download requests.

## Install and use

1. Compare the APK's SHA-256 digest with the supplied checksum. On Windows run `Get-FileHash .\MediaVault-1.8-universal.apk`. On Linux run `sha256sum MediaVault-1.8-universal.apk`.
2. Open the APK on your phone. If Android asks, temporarily allow installation from the app opening this file. Keep Play Protect on and revoke that install permission afterwards.
3. Open MediaVault. Home appears automatically once protection lists have loaded.
4. Paste a public HTTPS URL or share plain text from another app to MediaVault. Tap **Analyze link**. Only save media you are authorized to download. Select MP4 video, M4A or MP3. Original means the file's existing resolution. Sizes are estimates of the input when known. Compatible audio retains its original bitrate. When the app must convert audio-only files, it targets 192 kbps.
5. Tap **Download to vault**. Allow notifications to see background activity. Use **Transfers** for progress, pause, resume, cancellation and retries. **Settings** can limit new transfers to Wi-Fi. Large transfers need sufficient space for the encrypted vault and working files.
6. Tap **Play** in **Library**. **Export** makes an unencrypted copy in Movies/MediaVault or Music/MediaVault. Deleting the vault item does not remove exported copies. Export important files before clearing app data, uninstalling, or changing signing keys.

## Supported links

Direct MP4, M4A, MP3, WAV, FLAC, AAC, Opus and Ogg links and individual public posts supported by the bundled yt-dlp extractor. Instagram, Facebook, YouTube and other sites can change availability by location, client, network, media or date. Only individual HTTPS file streams qualify. The app can combine separate audio and video, and offers reported MP4 heights through 2160p. Some codecs cannot play on every phone. No accounts, browser cookies, sign-in, live streams, DRM handling, segmented HLS or fragment-only streams. Single-link analysis selects the first entry. Use Load playlist to review multiple entries. Direct video can be silent.

## Security model

- The Android Keystore AES-256 key remains app-bound and available to background jobs. Existing encrypted files keep the same key across this update.
- AES-GCM protects saved media in 256 KiB chunks bound to the item ID, file length and offset. Titles and URLs are encrypted separately. The database retains status, time, format and size in plaintext. Playback reads decrypted chunks into memory.
- Temporary input and conversion files are unencrypted inside private no-backup storage. Cleanup runs after completion, cancellation or terminal failure. Interrupted jobs can keep partial files for a later retry. The app disables Android backup and requests secure windows. These protections do not defend against a compromised OS, root, or all malicious media.
- The phone contacts the linked sites, thumbnails and media hosts directly. They can see the phone's IP address and relevant request headers. No analytics, ad SDK or cloud vault. Extractor updates are optional. Public IPv4, HTTPS and port 443 are required. Network restrictions may exclude IPv6-only sites and networks. File signatures, local-only FFmpeg input and Android track validation reduce risk. The additional scanner has the limitations described above.
- Retries can resume a partial transfer if the original and final URLs still match, the server honors Range, and the same strong ETag is returned with a complete tail range. Otherwise the transfer starts again. There is no daily quota. Very large files remain subject to space, filesystem and server limits. Android background limits, battery restrictions and network conditions can interrupt work.

## Build and update

Use Android Studio with JDK 17, SDK Platform 35 and Build Tools 35.0.0. Set ANDROID_HOME or create local.properties with sdk.dir. From the project directory run:

```sh
./gradlew testReleaseUnitTest assembleRelease
python3 -I -S tests/resolver.py
```

The second command uses Python 3.12 and an offline simulated response. The universal and per-CPU APKs in app/build/outputs/apk/release are unsigned. Sign using Android Studio's **Generate Signed Bundle / APK** or SDK apksigner with your own private key. Keep that key and password backed up separately. Installing an update requires the same application ID, matching signer and increased version code. A new signing identity requires exporting your files and uninstalling first.

The bundled extractor in app/src/main/res/raw/ytdlp is the upstream [yt-dlp 2026.12.12 release](https://github.com/yt-dlp/yt-dlp/releases/tag/2026.12.12) with SHA-256 `64dc23fcd1838b1c085d20b4e60c63add7d8847f93348f58f28dc91ddf9a07cf`. For future bundled updates verify upstream provenance and digest, replace this resource, increment versionCode and rebuild. Android runtime and FFmpeg packages come from [youtubedl-android](https://github.com/yausername/youtubedl-android) 0.18.1. Review upstream third-party license, attribution and corresponding source obligations before redistribution. This build is not a Play Store submission.

## Device verification checklist

- Verify obscured touches are rejected. Check export confirmation, missing or mismatched Brave, browser confirmation and Share return.
- Test WebView media detection, page fallback, bookmarks, session clearing, two concurrent transfers, pausing, resuming, document signatures, file sharing and SD-card export.
- Test cold start, five minutes idle, screen-off and app switching without app authentication. Verify playback pauses on leaving the app and downloads continue. Test notification access granted and denied. Tap an active notification to return to Transfers.
- Use your own public Instagram reel, Facebook video, YouTube clip and direct file. Check unavailable, private, invalid and deleted links. Verify offered resolutions, playback, seeking, separate tracks, MP3 and M4A.
- Test duplicate requests, Wi-Fi waiting, network interruption, restart, partial resume, insufficient storage, cancellation during each phase and retry.
- Test denied notifications, app restart, gallery export, export failure, deletion and no public media before export. Verify temporary file cleanup.
- Verify native runtime startup on each supported CPU and on a 16 KiB page-size device before wider use.

## License and third-party software

See the repository [GPL v3 license](LICENSE). Third-party software and data retain their respective licenses. See the [protection data sources and licenses](app/src/main/assets/protection/NOTICE.txt), [yt-dlp source](https://github.com/yt-dlp/yt-dlp/tree/2026.12.12) and [Android runtime and FFmpeg build project](https://github.com/yausername/youtubedl-android). Dependency versions are in [app/build.gradle](app/build.gradle).
