# Feature matrix — v1 honesty check

Implemented in code, pending Jaafar's build and on-device test:
HTTP/HTTPS Range multi-part up to 32, single-connection fallback, pause/resume/cancel/retry,
saved segment offsets, foreground service, progress/completion notifications, queues,
concurrency limit, global/per-download speed limits, Wi-Fi only, HTTP proxy, custom headers,
Basic Auth, expired-link update, MD5/SHA-256, open/share, categories/search/sort/filter,
bulk actions, link import/export, foreground clipboard check, WorkManager scheduling,
PIN-hidden vault, WebView tabs/bookmarks/history/incognito/link capture, unencrypted HLS
segment download and `.ts` merge with segment-index resume, in-page media grabber
(video/source elements, network/resource capture, embedded script URLs, YouTube
player-response direct formats with qualities, HLS variant expansion, basic DASH
single-representation download with segment-index resume).

Explicitly not implemented:
Torrent/magnet engine, signature-cipher deciphering, DRM bypass, audio/video muxing,
FTP/FTPS, live DASH, encrypted HLS/DRM,
external-browser extension, arbitrary public-folder/SD destination picker, vault file encryption,
Hugging Face model browser, MCP/CLI.

No button in the UI claims the unimplemented items work; Settings labels them disabled.
