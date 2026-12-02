# Upload freeze investigation (2026-12-02)

## Current implementation

The controller now compresses SDR videos locally using Mediabunny and WebCodecs in a worker. It reads source slices and writes a seekable MP4 to OPFS. Output targets H.264 at 3 Mbps, up to 1280 by 800 and 30 fps, with aspect ratio containment and source timing families. Compatible audio is copied. Other audio requires native AAC encoding support. HDR conversion is explicitly unavailable pending tone-mapping validation.

One preparation overlaps one upload, with at most one prepared item ahead. Completed compressed videos and upload manifests remain in browser storage after failed uploads. The resume button recovers them on the same origin. Interrupted encoding requires restarting conversion. Browser eviction can remove pending files.

The server supports 8 MiB upload chunks with session IDs and long byte offsets. Interrupted chunks roll back to their starting offset. Completed sessions can be queried after a lost response. Stale abandoned server sessions currently require manual cleanup.

Chromium converted a generated 3-second 1080p60 H.264/AAC clip from roughly 13.5 MB to 1.15 MB. FFmpeg verified duration and audio. The regular file-input entry point compressed and uploaded the clip to the connected frame in 3.4 seconds. Real-server checks passed for interruption rollback, offset rejection, resumption, completion recovery, and downloaded SHA-256 equality.

The HTTPS bridge is scripts/controller-https.mjs. Certificate and key arguments are required, followed by the upstream URL and optional port. The prepared bridge uses https://192.168.68.69:8443 and forwards through the PC's ADB connection. Its local certificate files are outside the repository at C:/Users/nikhi/Dev/photo-frame-local-https. Sending devices need to trust the certificate authority before WebCodecs works on this origin. The PC must stay running. Phone certificate enrollment remains a manual prerequisite.

iPhone/Android performance, 5 GB conversion reliability, and perceptual quality remain unverified. Adaptive multiple encoders, validated HDR processing, sample-based quality selection, and extra software codec fallbacks remain pending. The sections below describe the earlier investigation and initial streaming fix.

The old controller had an unbounded prepared-Blob queue, decoded previews for the entire selection, and up to three concurrent image preparations. Video conversion could wait forever on playback/frame callbacks, buffered the output in memory, and silently capped clips at 45 seconds. A rejected preparation left consumers waiting, and a rejected network worker left producers running. New selections could replace an active batch's DOM.

The Android server had six blocking workers; each idle keep-alive GET could retain a worker for 15 seconds. Upload responses advertised keep-alive even though POST connections closed. Interrupted uploads were incorrectly committed as successful media entries.

## Changes

Process one file through preparation and upload before starting the next. No original-image queue previews or prepared-Blob backlog. Upload original video Blobs without client transcoding, preserving audio and full duration. Continue after individual failures and prevent overlapping batches. Use a two-minute network inactivity deadline instead of a five-minute total upload deadline. Refresh the service-worker cache version.

Close HTTP connections promptly so idle clients cannot retain server workers. Stream into a temporary file with a 64 KiB copy buffer; reject insufficient storage and delete partial files on transfer failure. Rename completed files before publishing them.

Transfer time is O(total bytes), which is necessary to send the content. Server copy memory is O(1) per active transfer. Client preparation retains one decoded image and one output at a time, rather than a backlog proportional to the selection. File references and queue DOM remain O(number of files). Image decoding still depends on the pixel count of the largest individual image. Media-index writes still scale with library size.

## Verification

- `node dashboard/test-upload.cjs`: script syntax, one active item, mocked 8 GiB video Blob passthrough, failure continuation, overlapping-batch guard.
- Vite production build and Android Gradle assembleDebug pass.
- Installed update on USB device M0940131266 after backing up its previous APK to C:/Users/nikhi/Dev/photo-frame-backups/2026-12-02-upload/original.apk.
- On-device: 16 status requests with six idle client sockets completed in 0.46 seconds.
- On-device: interrupted upload did not publish a media entry or leave a partial file.
- On-device: 32 MiB streaming upload/download passed SHA-256 equality in 21.83 seconds. Removed the test media through the API.

Recent device logs did not show an upload OOM or ANR. These are code-confirmed failure mechanisms, not a captured trace of the user's original freeze. The 8 GiB case is a controller simulation, not an actual device transfer. Real maximum file size depends on available storage, filesystem, browser, and network. Original videos require codecs playable by the frame; there is no automatic compatibility conversion or resumable transfer. Restarting a failed file sends it from the beginning.


## Direct frame HTTPS

The frame app now serves the same controller and upload API directly on HTTPS port 8443. HTTP port 8766 remains the certificate-bootstrap entry point, including the QR code. The setup endpoint and controller links follow the frame's current LAN address. The PC HTTPS bridge is no longer required.

FrameTls generates a unique RSA certificate authority per installation and stores its signing key and server key in app-private lan-tls PKCS12 files. App backup is disabled. The root CA survives normal updates and restarts. The server certificate is renewed when the IP changes or expiry approaches, keeping the same root. Clearing app data or uninstalling removes that identity and requires trusting the new CA. Clients should install and trust HomeHQ Frame CA once using the bootstrap page. This replaces the earlier PC authority.

The device serves TLS 1.2. Initial certificate generation runs on a background thread. Keys and certificates persist across restarts. Host tests verified root persistence, IP-specific certificate replacement, signatures and validity. A strict Python TLS client verified the actual frame's certificate chain and IP hostname. Chromium completed local video conversion and upload to the frame over Wi-Fi HTTPS in 4.6 seconds with the PC bridge stopped. The browser test accepted the local certificate through its isolated test context, while independent strict TLS verification used the frame's downloaded CA. iPhone trust enrollment remains a manual step. HDR conversion remains unavailable.
