# Third-party notices

## Prism

This Android project is an original Android implementation. Its visual design
faithfully follows Prism's MIT-licensed design tokens (colors, spectrum
gradient, status and file-type tints, radii) from app/src/design/tokens.css,
adapted for phone width. Prism is open source under the MIT License.

MIT License

Copyright (c) 2026 Jan Sechovec and Prism contributors

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

## 1DM+

1DM+ is proprietary software owned by its respective owners. No 1DM+ code,
assets, or decompiled material is included in this project. Only general
feature ideas were independently implemented.

## Build dependencies

AndroidX, Jetpack Compose, WorkManager, Kotlin, and OkHttp are fetched at build
time and remain under their respective licenses.

## FFmpegKit (audio) / FFmpeg

Audio conversion uses `dev.ffmpegkit-maintained:ffmpeg-kit-audio`, the
maintained continuation of FFmpegKit, fetched at build time from Maven
Central. FFmpegKit and the bundled FFmpeg audio libraries (including LAME,
Vorbis and Opus) are licensed under the GNU Lesser General Public License
v3.0. No Snaptube code or assets are included; only the general
download-sheet feature idea was independently implemented.

## FrostWire jlibtorrent / libtorrent

BitTorrent support uses `com.frostwire:jlibtorrent-android:2.1.3.4`, fetched at
build time from FrostWire's Maven repository. jlibtorrent is an MIT-licensed
Java wrapper around libtorrent; the AAR bundles native libraries for
armeabi-v7a, arm64-v8a, x86, and x86_64. Copyright remains with FrostWire and
the libtorrent contributors under their respective licenses.
