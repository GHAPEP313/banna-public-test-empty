# Feature matrix — honesty check

Implemented in code, pending Jaafar's build and on-device test:
Light/Dark/System crystal Prism themes across app, browser, and share sheet;
five languages (Arabic Fusha, English, French, German, Turkish);
collapsible Settings and side-drawer lists, App section last with About page
(owner Jaafar — جعفر الصادق الإبراهيم, https://jaafarai.cv) before Exit;
HTTP/HTTPS Range multi-part up to 32, single-connection fallback, pause/resume/cancel/retry,
saved segment offsets, foreground service, progress/completion notifications, queues,
concurrency limit, global/per-download speed limits, Wi-Fi only, HTTP proxy, custom headers,
Basic Auth, expired-link update, MD5/SHA-256, open/share, categories/search/sort/filter,
bulk actions, link import/export, foreground clipboard check, WorkManager scheduling,
PIN-hidden vault (library hides vault items; unlock, open, share and PIN change require the current PIN, with a short lockout after repeated failures; completed vault files are AES-256-GCM encrypted), WebView tabs/bookmarks/history/incognito/link capture,
HLS (including AES-128) segment download and `.ts` merge with segment-index resume,
DASH download with companion-audio mux when a separate audio representation exists, FTP/FTPS passive download with REST resume,
real BitTorrent via FrostWire jlibtorrent (magnet, local/HTTP .torrent files,
progress/speed/peers/seeds, pause/resume/delete, per-file selection, metadata/resume
persistence, seeding stops at completion), in-page media grabber and share sheet,
FFmpeg audio conversion.

Explicit limits:
DRM/signature-cipher content is not bypassed; DASH muxes a companion audio
track when one is available, otherwise a single representation is saved; no
external-browser extension; a custom folder can be chosen through the system
folder picker; vault files are encrypted after completion, while in-progress
vault parts stay plaintext until they finish; no Hugging Face model browser;
no MCP/CLI.
