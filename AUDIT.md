# MediaVault 1.2 audit

This is a source, build and offline test review of the personal Android app. It covers storage, transfer handling, startup compatibility, package contents and the browser handoff. It does not certify the app or measure performance on a physical phone.

## Findings addressed

| Area | Finding in 1.1 | Change in 1.2 |
| --- | --- | --- |
| Startup | An Android 11 content-capture setting ran unconditionally on Android 10. | Call it only on API 30+. Android 10 retains the secure window and autofill controls. |
| Transfers | Matching a range prefix alone could accept a truncated tail. ETags could be reused after a source URL change. | Require a matching strong ETag, original and final URL fingerprints, exact start and final byte, and consistent total length. Restart from zero when the server sends a full response. |
| File validation | The signature was checked after writing the download. | Check the first 16 bytes before writing new media. Keep the size limit and Android track check after conversion. File signatures alone cannot identify all malicious files. |
| Storage | Source, converted and encrypted files could coexist through sealing. | Release source tracks before encryption. Clear failed outputs and non-resumable files on retry. Retain resumable input only in private storage. |
| Memory | Encryption allocated an input block and concatenated another array for each chunk. | Reuse a 256 KiB input buffer, write the IV and encrypted payload separately and clear replaced playback buffers. The existing vault format is preserved. |
| Queue | Repeated taps could race with database insertion. Direct files were probed again on worker startup. | Serialize submissions within the active screen and carry a direct-file flag through the work request. The actual transfer still validates the response. |
| Packaging | Every user downloaded three sets of native libraries. | Provide a smaller ARM64-only APK and retain a universal option. This reduces download size on ARM64. No device battery or throughput measurements were taken. |

## Remaining limits

- Five ARM64 libraries inside the FFmpeg bundle use 4 KiB ELF segment alignment. These include libsharpyuv and four WebP libraries. Conversion may fail on devices with 16 KiB pages without compatibility mode. APK ZIP alignment does not resolve that limitation.
- The app lock gates the interface. The Keystore key is available to background jobs. Unfinished media can exist unencrypted inside private app storage during processing, interruptions or process death. Exported copies are public.
- Brave is a separate verified app. Its cookies, history, pages and Shields are controlled by Brave. Live website compatibility, browser behavior and protection against every threat cannot be established offline.
- The review did not include a complete third-party dependency vulnerability scan. Use the device verification checklist in README.md before wider distribution.

## Verification

- Full release lint went from 27 errors and 8 warnings to 0 errors and 5 warnings. Most original errors were repeated Media3 API opt-in diagnostics. Four remaining warnings suggest counting reclaimable cache space, while the app conservatively checks free bytes. One suggests migrating the Room build from KAPT to KSP.
- All 14 JVM tests passed, including transfer range handling and cross-version vault layout. The offline extractor test passed with a simulated HTTPS response.
- APK v3 signatures and ZIP alignment verified. Both variants use the 1.1 certificate and Android package app.mediavault, version code 3.
- The ARM64 APK is 78.7 MiB, 53.9% smaller than the 170.9 MiB 1.1 APK. The 1.2 universal APK is 170.9 MiB.

