undefined// preallocated file for a different rendition.
            runCatching { part.delete() }
            update(id, persist = true) {
                it.downloadedBytes = 0L
                it.segmentProgress = mutableListOf()
            }
            runRangeRestartOnce { downloadSingle(id, client, part) }
            return
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            // Network drop: stay retryable; resume continues the
            // segments (or the outer proxy-dead fallback decides
            // when nothing landed). Never restart as single-stream
            // over a preallocated file.
            throw e
        } catch (e: Exception) {
            val landed = synchronized(progress) { progress.sum() }
            if (landed > 0L || segmentedResume) throw e
            // Proxy rejected the segment shape (e.g. answered 200 to
            // a Range request) before any byte landed: reset the
            // preallocation and take the proven single stream.
            runCatching { part.delete() }
            update(id, persist = true) {
                it.downloadedBytes = 0L
                it.segmentProgress = mutableListOf()
            }
            runRangeRestartOnce { downloadSingle(id, client, part) }
            return
        }
        val finished = synchronized(progress) { progress.sum() }
        update(id, persist = true) {
            it.segmentProgress = synchronized(progress) {
                progress.toMutableList()
            }
            it.downloadedBytes = finished
        }
        if (finished < total) {
            throw IllegalStateException(
                tr("لم تكتمل كل الأجزاء ($finished/$total)")
            )
        }
    }

    /**
     * 1.0.22 proxy path, 1.0.23 parallel: the proxy /stream is
     * ordinary resumable HTTP — never the googlevideo shape ladder.
     * A fresh file over 2 MB with confirmed Range support downloads
     * in up to 4 parallel Range segments (the single connection was
     * the slow path on Jaafar's phone); everything else keeps the
     * single-stream Range resume (downloadSingle sends
     * `Range: bytes=<landed>-` and appends on 206, restarts cleanly
     * on 200). An existing single-stream partial is NEVER converted
     * to segments mid-file — that would mix a contiguous prefix with
     * a preallocated sparse file and corrupt it. If the proxy itself
     * refuses (403/404/410/HTML stub) or is unreachable before any
     * byte landed, the SAME item falls back on-device: a fresh
     * Innertube/player googlevideo URL for the same itag is adopted
     * on this item (no alternate items are ever queued). A mid-file
     * network drop stays retryable on the proxy so resume continues
     * where it stopped instead of switching paths.
     */
    private suspend fun downloadYouTubeProxy(id: String, client: OkHttpClient) {
        try {
            val item = find(id) ?: return
            val probe = probe(client, item)
            // A segmented partial is preallocated to full length:
            // its landed bytes are the segment offsets, not the file
            // length (which would read as "complete" with holes).
            val landedBefore = if (item.segmentProgress.size > 1) {
                item.segmentProgress.sum()
            } else {
                maxOf(item.downloadedBytes, runCatching {
                    val existingPart = partFile(item)
                    if (existingPart.exists()) existingPart.length() else 0L
                }.getOrDefault(0L))
            }
            if (landedBefore > 0 && item.totalBytes > 0 &&
                probe.totalBytes > 0 && probe.totalBytes != item.totalBytes) {
                throw NonRetryableDownload(
                    tr("حجم الرابط الجديد مختلف عن الملف الأصلي، فلم يُستبدل حتى لا يختلط التنزيل أو يعيد من الصفر. الصق رابط نفس الملف."))
            }
            update(id) {
                if (probe.totalBytes > 0) it.totalBytes = probe.totalBytes
                it.supportsRange = probe.supportsRange
                it.etag = probe.etag
                it.lastModified = probe.lastModified
                if (_settings.value.autoCategorize) {
                    it.category = FileTypes.categoryFor(it.fileName)
                }
                if (it.localPath.isBlank()) {
                    it.localPath = destinationFile(it).absolutePath
                }
            }
            val current = find(id) ?: return
            if (runCatching { tryCompleteFromDisk(id) }.getOrDefault(false)) return
            val part = partFile(current)
            part.parentFile?.mkdirs()
            downloadYouTubeProxyBody(id, client, part, probe)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (pauseFlags[id] == true) throw e
            val current = find(id) ?: throw e
            val segmented = current.segmentProgress.size > 1
            val landed = if (segmented) {
                current.segmentProgress.sum()
            } else {
                runCatching {
                    val part = partFile(current)
                    if (part.exists()) part.length() else 0L
                }.getOrDefault(0L)
            }
            val proxyDead = e is NonRetryableDownload ||
                (e is IOException && landed == 0L)
            if (!proxyDead) throw e
            if (segmented) {
                // The on-device ladder resumes by contiguous offset;
                // handing it a preallocated file with holes would
                // "complete" a corrupt file. Reset this item's
                // partial first — same item, fresh bytes.
                runCatching { partFile(current).delete() }
                update(id, persist = true) {
                    it.downloadedBytes = 0L
                    it.segmentProgress = mutableListOf()
                }
            }
            youTubeProxyFailed.add(id)
            // Fall back on-device (Innertube, then player page). The
            // proxy must not be re-adopted here or the two paths
            // would ping-pong; refreshGoogleVideoUrl(allowProxy=false).
            youTubeDiag[id] = "proxy failed, on-device fallback"
            if (!refreshGoogleVideoUrl(id, client, 0, allowProxy = false)) throw e
            val refreshed = find(id) ?: throw e
            if (isGoogleVideoUrl(refreshed.url)) {
                downloadGoogleVideo(id, client)
                return
            }
            throw e
        }
    }

    /**
     * YouTube googlevideo path. The old flow probed with a Range header,
     * then a plain GET whose body was thrown away, then downloaded —
     * fresh signed URLs answer that dance with an instant HTTP 403 at
     * 0%. The player instead asks for sequential byte windows with the
     * `range` query parameter and the page's UA/Referer/cookies, which
     * is exactly what happens here. On 403 (or an already-expired link)
     * a fresh signed URL for the same itag is re-extracted from the
     * source page and the download continues from the landed offset;
     * the dead URL is never retried as-is.
     */
    private suspend fun downloadGoogleVideo(id: String, client: OkHttpClient) {
        var refreshes = 0
        // Request shape: 0 = `range` query windows (player style),
        // 3 = same windows over HttpURLConnection (the transport
        // the listing deep-probe passed with on the phone),
        // 1 = one plain GET, 2 = Range-header windows. Captured
        // MWEB itag-18 URLs 403 on shape 0 from some edges while the
        // same URL serves shape 1/2, and vice versa for VR URLs, so
        // a 403 walks the shapes before the URL is declared dead.
        // كعبورة edit merged: player-captured URL starts with a
        // Range HEADER (shape 2, as the player session expects);
        // Innertube-minted URL starts with range QUERY (shape 0).
        // The ladder still walks every shape before refresh.
        fun shapeOrder(url: String): List<Int> =
            if (isInnertubeGoogleVideoUrl(url)) listOf(0, 3, 1, 2)
            else listOf(2, 0, 3, 1)
        var shapes = shapeOrder(find(id)?.url ?: "")
        var shapeIndex = 0
        var shape = shapes[0]
        // The captured URL is tried FIRST, exactly as the player
        // minted it. Pre-swapping it for an Innertube URL (the old
        // behaviour) destroyed the one working path whenever the
        // swapped URL was PO-gated on this egress: every shape and
        // refresh retried the dead swap and the captured original
        // was never attempted. Refresh happens only after a real 403.
        while (true) {
            val item = find(id) ?: return
            // 1.0.22: a refresh may adopt the proxy stream URL; it
            // downloads as normal resumable HTTP, not via the shapes
            // below. If the proxy then dies, downloadYouTubeProxy
            // falls back on-device itself.
            if (isYouTubeProxyUrl(item.url)) {
                downloadYouTubeProxy(id, client)
                return
            }
            if (isExpiredGoogleVideoUrl(item.url) && refreshes < 3) {
                if (!refreshGoogleVideoUrl(id, client, refreshes)) break
                refreshes++
                shapes = shapeOrder(find(id)?.url ?: "")
                shapeIndex = 0
                shape = shapes[0]
                continue
            }
            try {
                downloadGoogleVideoWindows(id, client, shape)
                return
            } catch (e: GoogleVideoForbidden) {
                if (shapeIndex < shapes.lastIndex) {
                    shapeIndex++
                    shape = shapes[shapeIndex]
                    continue
                }
                if (refreshes >= 3 || !refreshGoogleVideoUrl(id, client, refreshes)) {
                    val diag = youTubeDiag[id]
                        ?: if (youTubeVideoId(item.sourceUrl, item.url) == null)
                            "no source page" else "refresh failed"
                    throw NonRetryableDownload(
                        tr("HTTP 403: الخادم رفض رابط التحميل — غالباً انتهت صلاحية الرابط الموقّع. ") +
                            "(" + diag + ")"
                    )
                }
                refreshes++
                shapes = shapeOrder(find(id)?.url ?: "")
                shapeIndex = 0
                shape = shapes[0]
            }
        }
        throw httpFailure(403, "HTTP 403")
    }

    private class GoogleVideoForbidden : Exception("googlevideo 403")

    private suspend fun downloadGoogleVideoWindows(id: String, client: OkHttpClient, shape: Int = 0) {
        val item = find(id) ?: return
        val clen = mediaUrlParam(item.url, "clen")?.toLongOrNull() ?: -1L
        // A googlevideo URL advertising a few dozen bytes is an
        // error stub, not a video: treat it as forbidden so the
        // refresh ladder replaces it instead of "completing" a
        // 31-byte file.
        if (clen in 1 until 16 * 1024L) throw GoogleVideoForbidden()
        update(id) {
            if (clen > 0) it.totalBytes = clen
            it.supportsRange = true
            if (_settings.value.autoCategorize) it.category = FileTypes.categoryFor(it.fileName)
            if (it.localPath.isBlank()) it.localPath = destinationFile(it).absolutePath
        }
        val current = find(id) ?: return
        if (runCatching { tryCompleteFromDisk(id) }.getOrDefault(false)) return
        val part = partFile(current)
        part.parentFile?.mkdirs()
        // vc67: a fresh file over 4 MB downloads as N contiguous
        // chunks on several connections instead of one at ~28 KB/s.
        // Only the two range-window shapes qualify; any failure here
        // deletes the preallocation and falls through to the proven
        // single-stream window loop on the same URL.
        val partLength = if (part.isFile) part.length() else 0L
        // vc78: parallel windows are off. "404 لم يعد موجوداً" reports on
        // YouTube started after this path went in; the single stream is
        // the proven shape and comes back only once logs show the server
        // accepts the parallel requests.
        if (false && (shape == 0 || shape == 2) &&
            clen > 4L * 1024L * 1024L &&
            current.connections > 1 && current.speedLimitBps <= 0L &&
            partLength == 0L
        ) {
            val parallelOk = runCatching {
                downloadGoogleVideoParallel(id, client, shape, clen)
            }.isSuccess
            if (parallelOk) return
            runCatching { part.delete() }
            update(id, persist = true) {
                it.downloadedBytes = 0L
                it.segmentProgress = mutableListOf()
            }
            Diagnostics.trace("yt-parallel", "fallback single id=" + id.takeLast(6))
        }
        var offset = if (part.exists()) part.length() else 0L
        if (clen > 0 && offset > clen) { part.delete(); offset = 0L }
        update(id) { it.downloadedBytes = offset; it.segmentProgress = mutableListOf(offset) }
        // Bounded 1 MiB windows: several googlevideo clients
        // 403 larger/open-ended range requests while serving
        // bounded ones, and the player itself asks in windows.
        val window = 1024L * 1024
        RandomAccessFile(part, "rw").use { raf ->
            raf.seek(offset)
            while (clen <= 0 || offset < clen) {
                if (pauseFlags[id] == true) throw CancellationException("paused")
                // Plain GET (shape 1) takes the whole remainder in one
                // request; re-asking plain per window would append the
                // file to itself. Resuming (offset > 0) cannot go
                // plain, so it falls back to a Range header.
                val plain = shape == 1 && offset == 0L
                val end = when {
                    plain && clen > 0 -> clen - 1
                    clen > 0 -> min(offset + window - 1, clen - 1)
                    else -> offset + window - 1
                }
                val baseUrl = find(id)?.url ?: return
                val url = if (shape == 0 || shape == 3) googleVideoRangeUrl(baseUrl, offset, end)
                    else normalizeMediaUrl(baseUrl)
                val builder = requestBuilder(find(id) ?: return, url)
                // VR URLs: VR UA, never browser cookies. Captured
                // player URLs (MWEB/WEB): keep the exact WebView
                // session UA/cookies stored on the item — that is
                // what the player sent and what worked on
                // 2026-12-19; overriding with a synthetic UA and
                // stripping cookies 403s fresh captures at 0%.
                val gvClient = googleVideoClient(baseUrl)
                if (isInnertubeGoogleVideoUrl(baseUrl)) {
                    builder.header("User-Agent", youTubeUaForClient(gvClient))
                    builder.removeHeader("Cookie")
                } else if ((find(id)?.headers ?: "").lines()
                        .none { it.startsWith("User-Agent:", true) }
                ) {
                    builder.header("User-Agent", youTubeUaForClient(gvClient))
                }
                val src = find(id)?.sourceUrl ?: ""
                builder.header(
                    "Referer",
                    if (youTubeVideoId(src) != null) src
                    else if (gvClient == "MWEB") "https://m.youtube.com/"
                    else "https://www.youtube.com/"
                )
                builder.header("Origin", "https://www.youtube.com")
                if (!plain && shape != 0 && shape != 3) {
                    builder.header("Range", "bytes=" + offset + "-" + end)
                }
                val request = builder.build()
                var windowBytes = 0L
                var fullBody = false
                // Shape 3 mirrors the deep-probe transport exactly
                // (HttpURLConnection, range query, same headers):
                // on the phone the probe passed while the OkHttp
                // download 403'd, so transport is part of the ladder
                // before the URL is declared dead and refreshed.
                val shape3Conn = if (shape == 3) {
                    (java.net.URL(url).openConnection()
                        as java.net.HttpURLConnection).apply {
                        instanceFollowRedirects = false
                        connectTimeout = 30000
                        readTimeout = 60000
                        for (name in request.headers.names()) {
                            setRequestProperty(name, request.header(name))
                        }
                    }
                } else null
                val responseCode = shape3Conn?.responseCode ?: -1
                runCatching {
                    Diagnostics.trace(
                        "yt-window",
                        "shape=" + shape + " from=" + offset + " to=" + end +
                            " expire=" + (mediaUrlParam(baseUrl, "expire") ?: "-") +
                            " clen=" + clen
                    )
                }
                val okHttpResponse = if (shape3Conn == null) {
                    client.newCall(request).execute()
                } else null
                try {
                    val code = okHttpResponse?.code ?: responseCode
                    if (code == 403) throw GoogleVideoForbidden()
                    if (shape == 2 && code == 200) {
                        // Server ignored the Range header: at offset 0
                        // this is the whole file; mid-file it would
                        // corrupt the partial, so try the next shape.
                        if (offset > 0) throw GoogleVideoForbidden()
                        fullBody = true
                    }
                    if (code !in 200..299 && code != 206) {
                        throw httpFailure(code, "HTTP $code")
                    }
                    rejectHtmlBody(
                        current,
                        okHttpResponse?.header("Content-Type")
                            ?: shape3Conn?.getHeaderField("Content-Type")
                    )
                    val bodyStream = okHttpResponse?.body?.byteStream()
                        ?: shape3Conn?.inputStream
                        ?: throw IllegalStateException(tr("استجابة فارغة من الخادم"))
                    val startedAt = System.currentTimeMillis()
                    var sessionBytes = 0L
                    var lastPersist = System.currentTimeMillis()
                    bodyStream.use { input ->
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            if (pauseFlags[id] == true) throw CancellationException("paused")
                            val read = input.read(buffer)
                            if (read <= 0) break
                            raf.write(buffer, 0, read)
                            offset += read
                            windowBytes += read
                            sessionBytes += read
                            throttle(id, read, startedAt, sessionBytes)
                            val now = System.currentTimeMillis()
                            if (now - lastPersist > 700) {
                                lastPersist = now
                                val snapshot = offset
                                update(id, persist = true) {
                                    it.downloadedBytes = snapshot
                                    it.segmentProgress = mutableListOf(snapshot)
                                    it.speedBytesPerSec = estimateSpeed(snapshot)
                                }
                                Notifications.progress(appContext, find(id))
                            }
                        }
                    }
                } finally {
                    okHttpResponse?.close()
                    shape3Conn?.disconnect()
                }
                update(id) {
                    it.downloadedBytes = offset
                    it.segmentProgress = mutableListOf(offset)
                }
                if (windowBytes == 0L) break
                if (fullBody) break
                if (clen <= 0 && windowBytes < window) break
            }
        }
        if (clen > 0 && offset < clen) {
            throw IllegalStateException(tr("انقطع التنزيل قبل الاكتمال ($offset/$clen بايت)"))
        }
        update(id) {
            it.downloadedBytes = offset
            it.segmentProgress = mutableListOf(offset)
            if (it.totalBytes <= 0) it.totalBytes = offset
        }
    }

    /**
     * vc67: googlevideo window requests are independent bounded
     * ranges, so a fresh file is split into contiguous chunks and each
     * worker loops its own 1 MiB windows with its own handle on the
     * preallocated .part. A fresh share tap used to crawl at ~28 KB/s
     * on one connection while the player itself runs several.
     */
    private suspend fun downloadGoogleVideoParallel(
        id: String,
        client: OkHttpClient,
        shape: Int,
        clen: Long
    ) {
        val item = find(id) ?: return
        val part = partFile(item)
        part.parentFile?.mkdirs()
        val wanted = item.connections.coerceIn(1, 8)
        val chunkCount = min(wanted, max(1, (clen / (2L * 1024L * 1024L)).toInt()))
        if (chunkCount <= 1) throw IllegalStateException("no parallel chunks")
        val chunk = clen / chunkCount
        val progress = MutableList(chunkCount) { 0L }
        RandomAccessFile(part, "rw").use { it.setLength(clen) }
        update(id, persist = true) {
            it.downloadedBytes = 0L
            it.segmentProgress = MutableList(chunkCount) { 0L }
        }
        Diagnostics.trace(
            "yt-parallel",
            "chunks=" + chunkCount + " clen=" + clen + " shape=" + shape
        )
        coroutineScope {
            (0 until chunkCount).map { index ->
                async(Dispatchers.IO) {
                    val start = index.toLong() * chunk
                    val endExclusive = if (index == chunkCount - 1) clen
                        else (index + 1).toLong() * chunk
                    googleVideoChunk(
                        id, client, shape, start, endExclusive, progress, index
                    )
                }
            }.awaitAll()
        }
        val landed = synchronized(progress) { progress.sum() }
        if (landed < clen) {
            throw IllegalStateException(
                tr("لم تكتمل كل الأجزاء ($landed/$clen)")
            )
        }
        update(id, persist = true) {
            it.downloadedBytes = clen
            it.totalBytes = clen
            it.segmentProgress = mutableListOf(clen)
        }
    }

    /** One contiguous chunk of a parallel googlevideo download. */
    private fun googleVideoChunk(
        id: String,
        client: OkHttpClient,
        shape: Int,
        start: Long,
        endExclusive: Long,
        progress: MutableList<Long>,
        index: Int
    ) {
        val item = find(id) ?: return
        val part = partFile(item)
        val window = 1024L * 1024
        var lastPersist = System.currentTimeMillis()
        RandomAccessFile(part, "rw").use { raf ->
            var offset = start
            while (offset < endExclusive) {
                if (pauseFlags[id] == true) throw CancellationException("paused")
                val current = find(id) ?: return
                val end = min(offset + window - 1, endExclusive - 1)
                val request = googleVideoWindowRequest(current, client, shape, offset, end)
                client.newCall(request).execute().use { response ->
                    val code = response.code
                    if (code == 403 || code == 416) throw GoogleVideoForbidden()
                    if (code !in 200..299 && code != 206) {
                        throw httpFailure(code, "HTTP $code")
                    }
                    // Shape 2 (Range header) answered 200: the server
                    // ignored the range, so this chunk would corrupt
                    // the file. Let the ladder take another shape.
                    if (shape == 2 && code == 200) throw GoogleVideoForbidden()
                    rejectHtmlBody(current, response.header("Content-Type"))
                    val body = response.body
                        ?: throw IllegalStateException(tr("استجابة فارغة من الخادم"))
                    var windowBytes = 0L
                    raf.seek(offset)
                    body.byteStream().use { input ->
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            if (pauseFlags[id] == true) {
                                throw CancellationException("paused")
                            }
                            val read = input.read(buffer)
                            if (read <= 0) break
                            raf.write(buffer, 0, read)
                            offset += read
                            windowBytes += read
                            val snapshot = synchronized(progress) {
                                progress[index] = progress[index] + read
                                progress.sum()
                            }
                            val now = System.currentTimeMillis()
                            if (now - lastPersist > 700) {
                                lastPersist = now
                                update(id, persist = true) {
                                    it.downloadedBytes = snapshot
                                    it.speedBytesPerSec = estimateSpeed(snapshot)
                                }
                                Notifications.progress(appContext, find(id))
                            }
                        }
                    }
                    if (windowBytes == 0L) {
                        throw IllegalStateException(tr("نافذة فارغة من الخادم"))
                    }
                }
            }
        }
    }

    /** A googlevideo window request in the given shape. */
    private fun googleVideoWindowRequest(
        item: DownloadItem,
        client: OkHttpClient,
        shape: Int,
        offset: Long,
        end: Long
    ): Request {
        val baseUrl = item.url
        val url = if (shape == 0) googleVideoRangeUrl(baseUrl, offset, end)
            else normalizeMediaUrl(baseUrl)
        val builder = requestBuilder(item, url)
        val gvClient = googleVideoClient(baseUrl)
        if (isInnertubeGoogleVideoUrl(baseUrl)) {
            builder.header("User-Agent", youTubeUaForClient(gvClient))
            builder.removeHeader("Cookie")
        } else if (item.headers.lines().none { it.startsWith("User-Agent:", true) }) {
            builder.header("User-Agent", youTubeUaForClient(gvClient))
        }
        val src = item.sourceUrl
        builder.header(
            "Referer",
            if (youTubeVideoId(src) != null) src
            else if (gvClient == "MWEB") "https://m.youtube.com/"
            else "https://www.youtube.com/"
        )
        builder.header("Origin", "https://www.youtube.com")
        if (shape == 2) {
            builder.header("Range", "bytes=" + offset + "-" + end)
        }
        return builder.build()
    }

    /**
     * Probe a candidate with the download stack itself (OkHttp,
     * 1 MiB range-query window, download headers). The listing
     * deep-probe uses HttpURLConnection and passed on the phone
     * while the OkHttp download answered 403, so a refreshed URL
     * is only adopted when OkHttp can actually read it (1.0.20).
     */
    private fun googleVideoOkHttpProbeOk(
        client: OkHttpClient,
        url: String,
        ua: String,
        videoId: String
    ): Boolean = runCatching {
        val clen = mediaUrlParam(url, "clen")?.toLongOrNull() ?: -1L
        val end = if (clen > 0) min(1024L * 1024 - 1, clen - 1)
            else 1024L * 1024 - 1
        val request = Request.Builder()
            .url(googleVideoRangeUrl(url, 0L, end))
            .header("User-Agent", ua)
            .header("Referer", "https://www.youtube.com/watch?v=" + videoId)
            .header("Origin", "https://www.youtube.com")
            .header("Accept", "*/*")
            .header("Accept-Encoding", "identity")
            .build()
        client.newCall(request).execute().use { response ->
            (response.code == 200 || response.code == 206) &&
                (response.body?.byteStream()?.read() ?: -1) >= 0
        }
    }.getOrDefault(false)

    /**
     * Ask YouTube's Innertube player endpoint for this video as an
     * ANDROID_VR client and adopt the matching itag's direct
     * URL. Uses the API key the watch page itself publishes; no
     * signatureCipher deciphering and no DRM bypass — only formats the
     * endpoint returns with a plain `url`.
     */
    private fun refreshViaInnertube(
        id: String,
        client: OkHttpClient,
        item: DownloadItem,
        videoId: String,
        itag: String,
        attempt: Int = 0
    ): Boolean {
        // Rotate the ladder on each refresh: re-minting from the
        // client whose URL just 403'd on this egress loops the
        // same failure (1.0.20). IOS_PRODUCER leads on odd attempts.
        val clientLadder = if (attempt % 2 == 1 &&
            YOUTUBE_INNERTUBE_CLIENTS.size > 1
        ) {
            listOf(
                YOUTUBE_INNERTUBE_CLIENTS[1],
                YOUTUBE_INNERTUBE_CLIENTS[0]
            ) + YOUTUBE_INNERTUBE_CLIENTS.drop(2)
        } else {
            YOUTUBE_INNERTUBE_CLIENTS
        }
        // Client ladder (VISIONOS -> IOS_PRODUCER -> ANDROID_VR last:
        // VR was leashed by YouTube and 403s mid-file). Verified live
        // 2026-12-21: VISIONOS answers LOGIN_REQUIRED with no
        // visitorData, but that response carries
        // responseContext.visitorData and retrying with it returns OK
        // + direct URLs that deep-probe clean; ANDROID_VR stays
        // LOGIN_REQUIRED even with it. So: pass 1 collects the token,
        // pass 2 retries the ladder with it. Every candidate is
        // deep-probed (start/middle/end) before adoption.
        val progressiveItags = setOf("18", "22", "37", "38", "43", "44", "45", "46")
        var visitorData: String? = null
        for (pass in 0..1) {
        for (innertube in clientLadder) {
            val payload = org.json.JSONObject().apply {
                put("videoId", videoId)
                put("context", org.json.JSONObject().put("client", org.json.JSONObject().apply {
                    put("clientName", innertube.name)
                    put("clientVersion", innertube.version)
                    put("hl", "en")
                    put("gl", "US")
                    put("userAgent", innertube.userAgent)
                    for ((k, v) in innertube.extra) put(k, v)
                    if (!visitorData.isNullOrBlank()) {
                        put("visitorData", visitorData)
                    }
                }))
                put("playbackContext", org.json.JSONObject().put(
                    "contentPlaybackContext",
                    org.json.JSONObject().put("html5Preference", "HTML5_PREF_WANTS")
                ))
                put("racyCheckOk", true)
                put("contentCheckOk", true)
            }
            val request = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
                .header("User-Agent", innertube.userAgent)
                .header("Content-Type", "application/json")
                .header("X-YouTube-Client-Name", innertube.id)
                .header("X-YouTube-Client-Version", innertube.version)
                .header("Origin", "https://www.youtube.com")
                .header("Referer", "https://www.youtube.com/watch?v=" + videoId)
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()
            val body = runCatching {
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) null else response.body?.string()
                }
            }.getOrNull() ?: continue
            val root = runCatching { org.json.JSONObject(body) }.getOrNull() ?: continue
            if (visitorData.isNullOrBlank()) {
                visitorData = youTubeResponseVisitorData(root)
            }
            val status = root.optJSONObject("playabilityStatus")?.optString("status") ?: ""
            if (status.isNotBlank() && status != "OK") {
                youTubeDiag[id] = innertube.name + ": " + status
                // Go straight to the visitorData pass: VISIONOS with
                // the token beats IOS_PRODUCER adaptive-only formats.
                if (pass == 0 && !visitorData.isNullOrBlank()) break
                continue
            }
            val streaming = root.optJSONObject("streamingData") ?: continue
            val formats = mutableListOf<org.json.JSONObject>()
            for (listKey in listOf("formats", "adaptiveFormats")) {
                val array = streaming.optJSONArray(listKey) ?: continue
                for (i in 0 until array.length()) {
                    array.optJSONObject(i)?.let { formats += it }
                }
            }
            val direct = formats.filter {
                val u = it.optString("url")
                u.startsWith("http") && !isExpiredGoogleVideoUrl(u)
            }
            val exact = direct.filter { it.optInt("itag", -1).toString() == itag }
            val candidates = when {
                exact.isNotEmpty() || item.downloadedBytes > 0L -> exact
                // A progressive (video+audio) item must never silently
                // become a video-only adaptive stream.
                itag in progressiveItags -> direct.filter {
                    it.optInt("itag", -1).toString() in progressiveItags
                }.ifEmpty {
                    // VISIONOS/IOS_PRODUCER carry no progressive itag;
                    // with nothing downloaded yet, the closest-height
                    // adaptive video beats a dead ANDROID_VR 403.
                    val wantHeight = when (itag) {
                        "18", "43" -> 360; "22", "44" -> 720
                        "37", "45" -> 1080; else -> 360
                    }
                    direct.filter {
                        it.optString("mimeType").startsWith("video/")
                    }.sortedWith(compareBy(
                        { kotlin.math.abs(it.optInt("height", 0) - wantHeight) },
                        { if (it.optString("mimeType").contains("mp4")) 0 else 1 }
                    ))
                }
                else -> {
                    val wantAudio = itag in setOf(
                        "139", "140", "141", "249", "250", "251", "256", "258"
                    )
                    val wantHeight = item.sourceQuality.let {
                        Regex("(\\d{3,4})p").find(it)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                    }
                    direct
                        .filter {
                            val mime = it.optString("mimeType")
                            if (wantAudio) mime.startsWith("audio/")
                            else mime.startsWith("video/")
                        }
                        .sortedWith(compareBy(
                            { kotlin.math.abs((it.optInt("height", 0)) - wantHeight) },
                            { if (it.optString("mimeType").contains("mp4")) 0 else 1 }
                        ))
                }
            }
            for (format in candidates) {
                val fresh = format.optString("url")
                if (!googleVideoDeepProbeOk(fresh, innertube.userAgent, videoId) ||
                    !googleVideoOkHttpProbeOk(client, fresh, innertube.userAgent, videoId)
                ) {
                    youTubeDiag[id] = innertube.name + " OK, deep probe 403"
                    continue
                }
                update(id, persist = true) {
                    it.url = normalizeMediaUrl(fresh)
                    it.error = ""
                    it.sourceItag = format.optInt("itag", -1).toString()
                    if (it.sourceUrl.isBlank()) {
                        it.sourceUrl = "https://www.youtube.com/watch?v=" + videoId
                    }
                    val kept = SecurityPolicy.stripSensitiveHeaders(it.headers)
                        .lines()
                        .filter { line -> !line.startsWith("User-Agent:", true) }
                        .filter { line -> !line.startsWith("Referer:", true) }
                    it.headers = (listOf(
                        "User-Agent: " + innertube.userAgent,
                        "Referer: https://www.youtube.com/watch?v=" + videoId
                    ) + kept).joinToString("\n")
                    it.headersEnc = ""
                    val freshClen = mediaUrlParam(fresh, "clen")?.toLongOrNull()
                        ?: format.optString("contentLength").toLongOrNull() ?: -1L
                    if (freshClen > 0) it.totalBytes = freshClen
                }
                return true
            }
        }
        if (visitorData.isNullOrBlank()) break
        }
        return false
    }

    /**
     * Adopt the proxy stream URL for the same video+itag (1.0.22).
     * Refuses when the proxy reports a size that contradicts a known
     * total with bytes already landed (mixing two renditions would
     * corrupt the partial); the on-device ladder then decides.
     */
    private fun refreshViaYouTubeProxy(
        id: String,
        item: DownloadItem,
        videoId: String,
        itag: String
    ): Boolean {
        val result = runCatching { fetchYouTubeProxyFormats(videoId) }
            .getOrNull() ?: return false
        val media = result.second.firstOrNull {
            mediaUrlParam(it.url, "itag") == itag
        } ?: return false
        val freshAudio = if (item.muxAudioUrl.isNotBlank()) {
            bestYouTubeCompanionAudio(
                media, result.second.filter { it.kind == "صوت" }
            )
        } else null
        val landed = maxOf(item.downloadedBytes, runCatching {
            val part = partFile(item)
            if (part.exists()) part.length() else 0L
        }.getOrDefault(0L))
        if (item.totalBytes > 0 && media.sizeBytes > 0 &&
            media.sizeBytes != item.totalBytes &&
            landed > 0) return false
        update(id, persist = true) {
            it.url = media.url
            it.error = ""
            it.sourceItag = itag
            if (it.sourceUrl.isBlank()) {
                it.sourceUrl = "https://www.youtube.com/watch?v=" + videoId
            }
            // Proxy requests carry no browser cookies/session headers.
            it.headers = listOf(
                "User-Agent: " + YOUTUBE_MWEB_UA,
                "Referer: https://www.youtube.com/watch?v=" + videoId
            ).joinToString("\n")
            it.headersEnc = ""
            if (media.sizeBytes > 0) it.totalBytes = media.sizeBytes
            if (freshAudio != null) {
                it.muxAudioUrl = freshAudio.url
                it.muxAudioItag =
                    mediaUrlParam(freshAudio.url, "itag") ?: ""
                it.muxAudioBytes = freshAudio.sizeBytes
            }
            it.supportsRange = true
        }
        youTubeDiag[id] = "proxy stream adopted"
        return true
    }

    /**
     * Re-extract a fresh signed googlevideo URL for the same itag from
     * the source page (watch page, then embed page) using the captured
     * browser headers/cookies. Returns false when no fresh URL exists.
     */
    private fun refreshGoogleVideoUrl(
        id: String,
        client: OkHttpClient,
        attempt: Int = 0,
        allowProxy: Boolean = true
    ): Boolean {
        val item = find(id) ?: return false
        val itag = item.sourceItag.ifBlank { mediaUrlParam(item.url, "itag") ?: "" }
        if (itag.isBlank()) return false
        // 1.0.22: the proxy is the FIRST refresh path too — a dead
        // googlevideo URL is replaced by the proxy stream for the
        // same itag before any on-device re-extraction. Callers that
        // just watched the proxy fail pass allowProxy=false.
        val proxyVideoId = youTubeVideoId(item.sourceUrl, item.url)
        if (allowProxy && id !in youTubeProxyFailed &&
            proxyVideoId != null &&
            refreshViaYouTubeProxy(id, item, proxyVideoId, itag)) return true
        // General cause, not one video: formats handed to the WebView
        // player increasingly carry a PO-token / throttling signature
        // that googlevideo answers 403 to any non-player client, fresh
        // or not. The same video requested through YouTube's own
        // Innertube player endpoint as an ANDROID_VR client
        // returns direct format URLs that download normally, so that
        // is tried first; the watch-page re-extract below is fallback.
        val videoId = youTubeVideoId(item.sourceUrl, item.url)
        if (videoId != null && refreshViaInnertube(id, client, item, videoId, itag, attempt)) return true
        val pages = mutableListOf<String>()
        if (item.sourceUrl.startsWith("http")) pages += item.sourceUrl
        if (videoId != null) {
            pages += "https://www.youtube.com/watch?v=" + videoId
            pages += "https://www.youtube.com/embed/" + videoId
        }
        for (page in pages.distinct()) {
            // Fetch as a mobile browser, never with the item's
            // captured/VR headers: those return a bot/consent page
            // with no player response on the phone's egress.
            val html = runCatching {
                val request = Request.Builder().url(page)
                    .header("User-Agent", YOUTUBE_MWEB_UA)
                    .header("Accept-Language", "en-US,en;q=0.8")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) null else response.body?.string()
                }
            }.getOrNull() ?: continue
            val fresh = freshYouTubeFormatUrl(html, itag) ?: continue
            if (fresh == item.url || isExpiredGoogleVideoUrl(fresh)) continue
            // Probe before adopting: an unprobed watch-page URL
            // that still 403s must not replace the captured one.
            val probeOk = runCatching {
                val probe = Request.Builder()
                    .url(googleVideoRangeUrl(fresh, 0L, 0L))
                    .header("User-Agent", YOUTUBE_MWEB_UA)
                    .header("Referer", page)
                    .header("Origin", "https://www.youtube.com")
                    .build()
                client.newCall(probe).execute().use { response ->
                    response.code == 200 || response.code == 206
                }
            }.getOrDefault(false)
            if (!probeOk) continue
            update(id, persist = true) {
                it.url = fresh
                it.error = ""
                val kept = SecurityPolicy.stripSensitiveHeaders(it.headers)
                    .lines()
                    .filter { line -> !line.startsWith("User-Agent:", true) }
                    .filter { line -> !line.startsWith("Referer:", true) }
                it.headers = (listOf(
                    "User-Agent: " + YOUTUBE_MWEB_UA,
                    "Referer: " + page
                ) + kept).joinToString("\n")
                it.headersEnc = ""
                val freshClen = mediaUrlParam(fresh, "clen")?.toLongOrNull() ?: -1L
                if (freshClen > 0) it.totalBytes = freshClen
            }
            return true
        }
        return false
    }

    /** Signed TikTok link went stale: HTML page, 403, 404 or 410. */
    private class TikTokStaleLink(message: String) : Exception(message)

    /**
     * TikTok CDN path. The generic flow probed the signed URL with a
     * one-byte Range request (and the sheet/browser size check probed
     * with HEAD/Range before that), then downloaded — TikTok answers
     * that dance, or a request without its player's UA/Referer/cookies,
     * with an HTML page at 0% while Facebook/Instagram download fine.
     * Here there is no probe at all: one connection with the captured
     * browser headers, resuming by Range only from landed bytes. On
     * HTML/403/expired a fresh signed URL is re-extracted from the
     * source page (clean no-watermark rendition first, same quality)
     * and the download continues; the dead URL is never retried.
     */
    private suspend fun downloadTikTok(id: String, client: OkHttpClient) {
        var refreshes = 0
        while (true) {
            try {
                downloadTikTokOnce(id, client)
                return
            } catch (e: TikTokStaleLink) {
                if (refreshes >= 2 || !refreshTikTokUrl(id, client)) {
                    throw NonRetryableDownload(
                        e.message ?: tr("رابط تيك توك منتهي الصلاحية")
                    )
                }
                refreshes++
            }
        }
    }

    private suspend fun downloadTikTokOnce(id: String, client: OkHttpClient) {
        val item = find(id) ?: return
        update(id) {
            it.supportsRange = true
            if (_settings.value.autoCategorize) it.category = FileTypes.categoryFor(it.fileName)
            if (it.localPath.isBlank()) it.localPath = destinationFile(it).absolutePath
        }
        val current = find(id) ?: return
        if (runCatching { tryCompleteFromDisk(id) }.getOrDefault(false)) return
        val part = partFile(current)
        part.parentFile?.mkdirs()
        var existing = if (part.exists()) part.length() else 0L
        if (current.totalBytes > 0 && existing > current.totalBytes) {
            part.delete(); existing = 0L
        }
        val request = requestBuilder(current).apply {
            if (existing > 0) header("Range", "bytes=$existing-")
        }.build()
        client.newCall(request).execute().use { response ->
            if (response.code == 416 && existing > 0 &&
                current.totalBytes > 0 && existing >= current.totalBytes) {
                return // already complete on disk; validation decides
            }
            if (response.code == 403 || response.code == 404 ||
                response.code == 410 || response.code == 416
            ) {
                throw TikTokStaleLink(
                    tr("HTTP ${response.code}: الخادم رفض رابط تيك توك — غالباً انتهت صلاحية الرابط الموقّع. ") +
                        tr("أعد الشير من التطبيق لاستخراج رابط جديد ثم حمّل من جديد")
                )
            }
            if (!response.isSuccessful && response.code != 206) {
                throw httpFailure(response.code, "HTTP ${response.code}: ${response.message}")
            }
            if (isHtmlContentType(response.header("Content-Type"))) {
                throw TikTokStaleLink(
                    tr("الخادم رجّع صفحة HTML بدل ملف الفيديو — الرابط منتهي الصلاحية ") +
                        tr("أو يحتاج تسجيل دخول. أعد الشير من التطبيق لاستخراج رابط جديد")
                )
            }
            val append = existing > 0 && response.code == 206
            if (append) {
                val rangeStart = response.header("Content-Range")
                    ?.substringAfter("bytes ", "")?.substringBefore('-')
                    ?.toLongOrNull()
                if (rangeStart != null && rangeStart != existing) {
                    throw TikTokStaleLink(tr("الخادم أعاد نطاقاً غير متطابق — أعد الشير لاستخراج رابط جديد"))
                }
            }
            if (!append && existing > 0 && !_settings.value.restartNonResumable &&
                item.downloadedBytes > 0L && item.supportsRange.not() &&
                response.header("Accept-Ranges")?.contains("none", true) == true) {
                throw NonRetryableDownload(
                    tr("الخادم لا يدعم الاستئناف، وبقي الجزء المنزَّل محفوظاً")
                )
            }
            if (!append && existing > 0) {
                part.delete()
                update(id) { it.downloadedBytes = 0L; it.segmentProgress = mutableListOf() }
            }
            val body = response.body ?: throw IllegalStateException(tr("استجابة فارغة من الخادم"))
            val totalFromHeader = response.header("Content-Range")?.substringAfter('/')?.toLongOrNull()
                ?: body.contentLength().takeIf { it > 0 }?.plus(if (append) existing else 0L)
                ?: current.totalBytes
            update(id) {
                it.totalBytes = totalFromHeader
                it.downloadedBytes = if (append) existing else 0L
            }
            RandomAccessFile(part, "rw").use { raf ->
                raf.seek(if (append) existing else 0L)
                if (!append) raf.setLength(0L)
                val buffer = ByteArray(128 * 1024)
                var downloaded = if (append) existing else 0L
                var sessionBytes = 0L
                var firstChunk = true
                val startedAt = System.currentTimeMillis()
                var lastPersist = System.currentTimeMillis()
                body.byteStream().use { input ->
                    while (true) {
                        if (pauseFlags[id] == true) throw CancellationException("paused")
                        val read = input.read(buffer)
                        if (read <= 0) break
                        if (firstChunk) {
                            firstChunk = false
                            // An HTML error page can arrive with a
                            // video Content-Type; never write it to disk.
                            val head = String(buffer, 0, min(read, 512), Charsets.UTF_8)
                                .trimStart('\uFEFF', ' ', '\t', '\r', '\n').lowercase()
                            if (head.startsWith("<!doctype") || head.startsWith("<html") ||
                                head.startsWith("<?xml") ||
                                (head.startsWith("{") && head.contains("\"error\""))) {
                                throw TikTokStaleLink(
                                    tr("الخادم رجّع صفحة HTML بدل ملف الفيديو — الرابط منتهي الصلاحية ") +
                                        tr("أو يحتاج تسجيل دخول. أعد الشير من التطبيق لاستخراج رابط جديد")
                                )
                            }
                        }
                        raf.write(buffer, 0, read)
                        downloaded += read
                        sessionBytes += read
                        throttle(id, read, startedAt, sessionBytes)
                        val now = System.currentTimeMillis()
                        if (now - lastPersist > 700) {
                            lastPersist = now
                            val snapshot = downloaded
                            update(id, persist = true) {
                                it.downloadedBytes = snapshot
                                it.segmentProgress = mutableListOf(snapshot)
                                it.speedBytesPerSec = estimateSpeed(snapshot)
                            }
                            Notifications.progress(appContext, find(id))
                        }
                    }
                }
                if (downloaded <= 0L) {
                    throw TikTokStaleLink(
                        tr("الخادم رجّع صفحة HTML بدل ملف الفيديو — الرابط منتهي الصلاحية ") +
                            tr("أو يحتاج تسجيل دخول. أعد الشير من التطبيق لاستخراج رابط جديد")
                    )
                }
                if (totalFromHeader > 0 && downloaded < totalFromHeader) {
                    throw IllegalStateException(
                        tr("انقطع التنزيل قبل الاكتمال ($downloaded/$totalFromHeader بايت)")
                    )
                }
                update(id) {
                    it.downloadedBytes = downloaded
                    it.segmentProgress = mutableListOf(downloaded)
                    if (it.totalBytes <= 0) it.totalBytes = downloaded
                }
            }
        }
    }

    /**
     * Re-extract a fresh signed TikTok URL from the source page using
     * the same staged routes as the share sheet (browser view, crawler
     * og:video, embed page, oEmbed), with the captured cookies/UA.
     * Clean no-watermark renditions at the chosen quality win; the
     * watermarked downloadAddr is only a last resort. Landed bytes are
     * kept only when the fresh rendition is the same size, otherwise
     * the partial file is reset so two renditions never mix.
     */
    private fun refreshTikTokUrl(id: String, client: OkHttpClient): Boolean {
        val item = find(id) ?: return false
        // 1.0.19: recover the id from wherever it survived (source,
        // the signed URL itself, headers Referer, or a numeric name)
        // so refresh does not give up and surface the HTML page.
        val videoId = tiktokVideoId(item.sourceUrl)
            ?: tiktokVideoId(item.url)
            ?: item.headers.lines()
                .firstOrNull { it.startsWith("Referer:", true) }
                ?.let { tiktokVideoId(it.substringAfter(':').trim()) }
            ?: Regex("""\d{15,25}""").find(item.fileName)?.value
        val source = item.sourceUrl.takeIf { isTikTokPageUrl(it) }
            ?: videoId?.let { "https://www.tiktok.com/video/$it" }
            ?: return false
        val crawlerUa = "facebookexternalhit/1.1 " +
            "(+http://www.facebook.com/externalhit_uatext.php)"
        val pages = mutableListOf<Pair<String, String?>>()
        pages += source to null
        pages += source to crawlerUa
        if (videoId != null) {
            pages += "https://www.tiktok.com/embed/v2/$videoId" to null
        }
        pages += ("https://www.tiktok.com/oembed?url=" +
            java.net.URLEncoder.encode(source, "UTF-8")) to null

        val collected = mutableListOf<DetectedMedia>()
        var resolvedSource = source
        // Session cookies the watch page sets while re-extracting.
        // The fresh CDN rendition is only served with them (without,
        // TikTok answers an HTML 403 page at 0%), so they are adopted
        // into the item headers together with the fresh URL.
        var sessionCookies = ""
        for ((page, uaOverride) in pages.distinct()) {
            val fetched = runCatching {
                val builder = requestBuilder(item, page)
                    .header("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")
                    .header("Referer", "https://www.tiktok.com/")
                // A bare downloader UA gets a bot page with no
                // rendition in it; the watch page must look like the
                // phone browser that captured the link.
                val capturedUa = item.headers.lines()
                    .firstOrNull { it.startsWith("User-Agent:", true) }
                    ?.substringAfter(':')?.trim().orEmpty()
                if (uaOverride != null) {
                    builder.header("User-Agent", uaOverride)
                } else if (capturedUa.isBlank() ||
                    capturedUa.startsWith("JaafarPrismDownload")
                ) {
                    builder.header("User-Agent", mobileChromeUa(appContext))
                }
                client.newCall(builder.build()).execute().use { response ->
                    sessionCookies = mergeCookieValues(
                        sessionCookies,
                        cookieHeaderFromSetCookie(
                            response.headers("Set-Cookie")
                        )
                    )
                    if (!response.isSuccessful) null
                    else response.request.url.toString() to (response.body?.string() ?: "")
                }
            }.getOrNull() ?: continue
            if (isTikTokPageUrl(fetched.first)) resolvedSource = fetched.first
            collected += parseEmbeddedMedia(fetched.second, item.fileName)
            val early = pickFreshTikTokMedia(
                collected, item.url, item.sourceQuality, item.totalBytes
            )
            // Stop early only on a clean rendition; a watermarked-only
            // hit keeps looking for the clean one on later routes.
            if (early != null && !early.note.contains("بعلامة مائية")) {
                return adoptFreshTikTokUrl(
                    id, item, early, resolvedSource, sessionCookies
                )
            }
        }
        val fresh = pickFreshTikTokMedia(
            collected, item.url, item.sourceQuality, item.totalBytes
        ) ?: return false
        return adoptFreshTikTokUrl(
            id, item, fresh, resolvedSource, sessionCookies
        )
    }

    private fun adoptFreshTikTokUrl(
        id: String,
        item: DownloadItem,
        fresh: DetectedMedia,
        resolvedSource: String,
        sessionCookies: String = ""
    ): Boolean {
        if (fresh.url == item.url && sessionCookies.isBlank()) return false
        val part = partFile(item)
        val landed = if (part.exists()) part.length() else 0L
        val sameSize = fresh.sizeBytes > 0 && item.totalBytes > 0 &&
            fresh.sizeBytes == item.totalBytes
        val sameQuality = fresh.quality.isBlank() || item.sourceQuality.isBlank() ||
            fresh.quality == item.sourceQuality
        val keepBytes = landed > 0 && (sameSize ||
            (fresh.sizeBytes <= 0 && sameQuality))
        if (landed > 0 && !keepBytes) runCatching { part.delete() }
        // Point the captured Referer at the resolved watch page and
        // merge in the session cookies the re-extraction just set
        // (ttwid / tt_chain_token): without them the fresh rendition
        // is answered with an HTML 403 page, exactly like the stale
        // one. Cookies captured at extraction are kept, fresh values
        // win per name; the UA stays untouched.
        val capturedCookies = item.headers.lines()
            .firstOrNull { it.startsWith("Cookie:", true) }
            ?.substringAfter(':')?.trim()
        val mergedCookies = mergeCookieValues(capturedCookies, sessionCookies)
        val headerLines = item.headers.lines()
            .filterNot { it.startsWith("Referer:", true) }
            .filterNot { it.startsWith("Cookie:", true) }
            .toMutableList()
        headerLines += "Referer: $resolvedSource"
        if (mergedCookies.isNotBlank()) {
            headerLines += "Cookie: $mergedCookies"
        }
        update(id, persist = true) {
            it.url = fresh.url
            it.sourceUrl = resolvedSource
            if (fresh.quality.isNotBlank()) it.sourceQuality = fresh.quality
            it.headers = headerLines.joinToString("\n")
            it.error = ""
            it.etag = ""
            it.lastModified = ""
            if (fresh.sizeBytes > 0) it.totalBytes = fresh.sizeBytes
            else if (!keepBytes) it.totalBytes = -1L
            if (!keepBytes) {
                it.downloadedBytes = 0L
                it.segmentProgress = mutableListOf()
            }
        }
        return true
    }

    /** A 416 on a stale partial: the caller restarts once from zero. */
    private class RangeRestartException : Exception("range restart")

    private data class HttpContentRange(
        val start: Long,
        val end: Long,
        val total: Long?
    )

    private fun parseHttpContentRange(value: String?): HttpContentRange? {
        val match = Regex("bytes\\s+(\\d+)-(\\d+)/(\\d+|\\*)", RegexOption.IGNORE_CASE)
            .matchEntire(value?.trim().orEmpty()) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].toLongOrNull() ?: return null
        val total = match.groupValues[3].toLongOrNull()
        if (end < start || (total != null && end >= total)) return null
        return HttpContentRange(start, end, total)
    }

    private suspend fun downloadSegment(
        id: String,
        client: OkHttpClient,
        part: File,
        index: Int,
        start: Long,
        end: Long,
        progress: MutableList<Long>
    ) {
        var offset = start + progress[index]
        if (offset > end) return
        val item = find(id) ?: return
        val request = requestBuilder(item)
            .header("Range", "bytes=$offset-$end")
            .apply {
                if (item.etag.isNotBlank()) header("If-Range", item.etag)
                else if (item.lastModified.isNotBlank()) header("If-Range", item.lastModified)
            }
            .build()
        client.newCall(request).execute().use { response ->
            if (response.code == 416) {
                throw RangeRestartException()
            }
            if (response.code != 206) {
                throw httpFailure(response.code, tr("الخادم رفض طلب الجزء ${index + 1}"))
            }
            rejectHtmlBody(item, response.header("Content-Type"))
            val range = parseHttpContentRange(response.header("Content-Range"))
                ?: throw IllegalStateException(tr("استجابة نطاق HTTP غير صالحة"))
            if (range.start != offset || range.end > end ||
                (range.total != null && item.totalBytes > 0 && range.total != item.totalBytes)
            ) {
                throw IllegalStateException(tr("استجابة نطاق HTTP غير متطابقة"))
            }
            val expectedEnd = min(end, (range.total ?: item.totalBytes.takeIf { it > 0 } ?: end + 1L) - 1L)
            if (range.end != expectedEnd) {
                throw IllegalStateException(tr("استجابة نطاق HTTP غير مكتملة"))
            }
            val body = response.body ?: throw IllegalStateException(tr("استجابة فارغة من الخادم"))
            RandomAccessFile(part, "rw").use { raf ->
                raf.seek(offset)
                val buffer = ByteArray(128 * 1024)
                val startedAt = System.currentTimeMillis()
                var sessionBytes = 0L
                var lastPersist = System.currentTimeMillis()
                body.byteStream().use { input ->
                    while (true) {
                        if (pauseFlags[id] == true) throw CancellationException("paused")
                        // A sibling segment failed: stop writing so
                        // the caller's reset/fallback cannot race us.
                        if (!currentCoroutineContext().isActive) {
                            throw CancellationException("segment cancelled")
                        }
                        val read = input.read(buffer)
                        if (read <= 0) break
                        val allowed = min(read.toLong(), end - offset + 1).toInt()
                        if (allowed <= 0) break
                        raf.write(buffer, 0, allowed)
                        offset += allowed
                        sessionBytes += allowed
                        synchronized(progress) { progress[index] += allowed }
                        throttle(id, allowed, startedAt, sessionBytes)
                        val now = System.currentTimeMillis()
                        if (now - lastPersist > 700) {
                            lastPersist = now
                            val snapshot = synchronized(progress) { progress.toMutableList() }
                            update(id, persist = true) {
                                it.segmentProgress = snapshot
                                it.downloadedBytes = snapshot.sum()
                                it.speedBytesPerSec = estimateSpeed(snapshot.sum())
                            }
                            Notifications.progress(appContext, find(id))
                        }
                    }
                }
                if (offset - range.start != range.end - range.start + 1L) {
                    throw IllegalStateException(tr("انقطع تنزيل الجزء قبل الاكتمال"))
                }
            }
        }
        val snapshot = synchronized(progress) { progress.toMutableList() }
        update(id) {
            it.segmentProgress = snapshot
            it.downloadedBytes = snapshot.sum()
        }
    }

    /**
     * One clean restart per download: a stale partial that the server
     * now answers with 416 is dropped and fetched again from zero,
     * never retried on the same unsatisfiable range.
     */
    private suspend fun runRangeRestartOnce(block: suspend () -> Unit) {
        var restarts = 0
        while (true) {
            try {
                block()
                return
            } catch (e: RangeRestartException) {
                // Two clean restarts from zero, then a real failure.
                restarts++
                if (restarts > 2) {
                    throw httpFailure(
                        416,
                        tr("HTTP 416: الخادم رفض النطاق المطلوب — احذف العنصر وأعد التنزيل")
                    )
                }
            }
        }
    }

    /**
     * Drop every byte a 416 could have been answered against: the
     * part file, its segment sidecars and the stored validator, so
     * the next attempt starts at 0 with no Range header at all.
     */
    private fun resetPartialForRestart(id: String, part: File) {
        val existing = runCatching { if (part.exists()) part.length() else 0L }
            .getOrDefault(0L)
        runCatching { if (part.exists()) part.delete() }
        runCatching {
            val dir = part.parentFile
            val stem = part.name.substringBeforeLast('.')
            dir?.listFiles()?.forEach { f ->
                if (f != part && f.name.startsWith(stem)) runCatching { f.delete() }
            }
        }
        update(id, persist = true) {
            it.downloadedBytes = 0L
            it.segmentProgress = mutableListOf()
            it.etag = ""
        }
        Diagnostics.trace(
            "dl-all",
            "416 reset partial " + id.takeLast(6) + " dropped=" + existing + "B"
        )
    }

    private suspend fun downloadSingle(id: String, client: OkHttpClient, part: File) {
        val item = find(id) ?: return
        val existing = if (part.exists()) part.length() else 0L
        val request = requestBuilder(item).apply {
            if (existing > 0) {
                // Always ask for the remainder when a partial exists,
                // even if the probe could not confirm Range support
                // (signed CDNs often refuse the probe but honour Range).
                header("Range", "bytes=$existing-")
                if (item.etag.isNotBlank()) header("If-Range", item.etag)
            }
        }.build()
        client.newCall(request).execute().use { response ->
            if (response.code == 416 && existing <= 0L) {
                throw httpFailure(
                    416,
                    tr("HTTP 416: الخادم رفض النطاق المطلوب — احذف العنصر وأعد التنزيل")
                )
            }
            if (response.code == 416 && existing > 0L) {
                // The partial we hold is past the file the server has
                // now (expired/replaced CDN file): the range can never
                // be satisfied. This is not corruption — drop every
                // byte, clear the validator, and start over from zero
                // with no Range header.
                resetPartialForRestart(id, part)
                throw RangeRestartException()
            }
            if (!response.isSuccessful && response.code != 206) {
                throw httpFailure(response.code, "HTTP ${response.code}: ${response.message}")
            }
            rejectHtmlBody(item, response.header("Content-Type"))
            val contentRange = if (response.code == 206) {
                parseHttpContentRange(response.header("Content-Range"))
                    ?: throw IllegalStateException(tr("استجابة نطاق HTTP غير صالحة"))
            } else null
            if (contentRange != null && contentRange.start != existing) {
                throw IllegalStateException(tr("استجابة نطاق HTTP غير متطابقة"))
            }
            Diagnostics.trace(
                "dl-all",
                "http id=" + id.takeLast(6) +
                    " code=" + response.code +
                    " from=" + existing +
                    " to=" + (contentRange?.end ?: -1L) +
                    " total=" + (contentRange?.total ?: item.totalBytes) +
                    " len=" + (response.body?.contentLength() ?: -1L) +
                    " url=" + cleanUrlHash(item.url)
            )
            val append = existing > 0 && response.code == 206
            if (!append && existing > 0) {
                part.delete()
                update(id) { it.downloadedBytes = 0L; it.segmentProgress = mutableListOf() }
            }
            val body = response.body ?: throw IllegalStateException(tr("استجابة فارغة من الخادم"))
            val totalFromHeader = contentRange?.total
                ?: body.contentLength().takeIf { it > 0 }?.plus(if (append) existing else 0L)
                ?: item.totalBytes
            if (response.code == 206 && totalFromHeader <= 0L) {
                throw IllegalStateException(tr("استجابة نطاق HTTP بلا حجم كلي صالح"))
            }
            update(id) {
                it.totalBytes = totalFromHeader
                it.downloadedBytes = if (append) existing else 0L
            }
            RandomAccessFile(part, "rw").use { raf ->
                raf.seek(if (append) existing else 0L)
                if (!append) raf.setLength(0L)
                val buffer = ByteArray(128 * 1024)
                var downloaded = if (append) existing else 0L
                var sessionBytes = 0L
                val startedAt = System.currentTimeMillis()
                var lastPersist = System.currentTimeMillis()
                body.byteStream().use { input ->
                    while (true) {
                        if (pauseFlags[id] == true) throw CancellationException("paused")
                        val read = input.read(buffer)
                        if (read <= 0) break
                        raf.write(buffer, 0, read)
                        downloaded += read
                        sessionBytes += read
                        throttle(id, read, startedAt, sessionBytes)
                        val now = System.currentTimeMillis()
                        if (now - lastPersist > 700) {
                            lastPersist = now
                            val snapshot = downloaded
                            update(id, persist = true) {
                                it.downloadedBytes = snapshot
                                it.segmentProgress = mutableListOf(snapshot)
                                it.speedBytesPerSec = estimateSpeed(snapshot)
                            }
                            Notifications.progress(appContext, find(id))
                        }
                    }
                }
                if (totalFromHeader > 0 && downloaded < totalFromHeader) {
                    throw IllegalStateException(
                        tr("انقطع التنزيل قبل الاكتمال ($downloaded/$totalFromHeader بايت)")
                    )
                }
                update(id) {
                    it.downloadedBytes = downloaded
                    it.segmentProgress = mutableListOf(downloaded)
                    if (it.totalBytes <= 0) it.totalBytes = downloaded
                }
            }
        }
    }

    private suspend fun downloadHls(id: String) {
        val item = find(id) ?: return
        val client = clientFor(item)
        val playlistUrl = item.url
        val playlist = fetchText(client, item, playlistUrl)
        val resolvedPlaylist = resolveVariant(client, item, playlistUrl, playlist)
        val segmentUrls = parseHlsSegments(resolvedPlaylist.first, resolvedPlaylist.second)
        if (segmentUrls.isEmpty()) throw IllegalStateException(tr("لم أجد مقاطع HLS في قائمة التشغيل"))
        val part = partFile(item)
        part.parentFile?.mkdirs()
        var next = item.hlsNextSegment.coerceIn(0, segmentUrls.size)
        if (!part.exists()) next = 0
        update(id) {
            it.isHls = true
            it.hlsTotalSegments = segmentUrls.size
            it.hlsNextSegment = next
            it.totalBytes = -1L
            it.downloadedBytes = if (part.exists()) part.length() else 0L
        }
        RandomAccessFile(part, "rw").use { raf ->
            if (next == 0) raf.setLength(0L)
            raf.seek(raf.length())
            while (next < segmentUrls.size) {
                if (pauseFlags[id] == true) throw CancellationException("paused")
                val segment = segmentUrls[next]
                val request = requestBuilder(item, segment.url).build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IllegalStateException(tr("فشل مقطع HLS ${next + 1}: HTTP ${response.code}"))
                    val body = response.body ?: throw IllegalStateException(tr("مقطع HLS فارغ"))
                    val buffer = ByteArray(128 * 1024)
                    val startedAt = System.currentTimeMillis()
                    var sessionBytes = 0L
                    val rawInput = body.byteStream()
                    val input = if (segment.keyUrl == null) {
                        rawInput
                    } else {
                        val key = hlsKeyCache[segment.keyUrl]
                            ?: fetchBytes(client, item, segment.keyUrl).also {
                                hlsKeyCache[segment.keyUrl] = it
                            }
                        val iv = segment.iv ?: ByteArray(16).also { bytes ->
                            if (segment.sequence < 0L) {
                                throw IllegalStateException(tr("رقم مقطع HLS غير صالح"))
                            }
                            var sequence = segment.sequence
                            for (index in bytes.indices.reversed()) {
                                bytes[index] = (sequence and 0xffL).toByte()
                                sequence = sequence ushr 8
                            }
                        }
                        val cipher = javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding")
                        cipher.init(
                            javax.crypto.Cipher.DECRYPT_MODE,
                            javax.crypto.spec.SecretKeySpec(key, "AES"),
                            javax.crypto.spec.IvParameterSpec(iv)
                        )
                        javax.crypto.CipherInputStream(rawInput, cipher)
                    }
                    input.use { inputStream ->
                        while (true) {
                            if (pauseFlags[id] == true) throw CancellationException("paused")
                            val read = inputStream.read(buffer)
                            if (read <= 0) break
                            raf.write(buffer, 0, read)
                            sessionBytes += read
                            throttle(id, read, startedAt, sessionBytes)
                        }
                    }
                }
                next++
                val downloaded = raf.length()
                val snapshotNext = next
                update(id, persist = true) {
                    it.hlsNextSegment = snapshotNext
                    it.downloadedBytes = downloaded
                    it.speedBytesPerSec = estimateSpeed(downloaded)
                }
                Notifications.progress(appContext, find(id))
            }
        }
        update(id) {
            it.totalBytes = part.length()
            it.downloadedBytes = part.length()
        }
    }

    // ── DASH (MPD) ──────────────────────────────────────────────────────────
    // Basic original DASH support: SegmentTemplate (with SegmentTimeline or
    // fixed duration), SegmentList, and SegmentBase single-file manifests.
    // Downloads ONE representation (the quality the user picked, otherwise
    // the highest-bandwidth video track). Audio is a separate track in DASH
    // and is not muxed here — the UI says so honestly. DRM-protected
    // manifests are refused; live/dynamic manifests download the
    // currently available window.

    private data class DashTemplate(
        var media: String = "",
        var initialization: String = "",
        var timescale: Long = 1L,
        var duration: Long = 0L,
        var startNumber: Long = 1L,
        val timeline: MutableList<LongArray> = mutableListOf() // [t, d, r]
    )

    private data class DashRep(
        var id: String = "",
        var bandwidth: Long = 0L,
        var width: Int = 0,
        var height: Int = 0,
        var mimeType: String = "",
        var baseUrl: String = "",
        var template: DashTemplate? = null,
        var segmentListInit: String = "",
        val segmentList: MutableList<String> = mutableListOf(),
        var segmentBase: Boolean = false
    )

    private suspend fun downloadDash(id: String) {
        val item = find(id) ?: return
        val client = clientFor(item)
        val manifest = fetchText(client, item, item.url)
        val segmentUrls = parseDashSegments(item.url, manifest, item.dashRepresentationId)
        if (segmentUrls.isEmpty()) {
            throw IllegalStateException(tr("لم أجد مقاطع DASH قابلة للتنزيل في هذا البيان"))
        }
        val part = partFile(item)
        part.parentFile?.mkdirs()
        var next = item.dashNextSegment.coerceIn(0, segmentUrls.size)
        if (!part.exists()) next = 0
        update(id) {
            it.isDash = true
            it.dashTotalSegments = segmentUrls.size
            it.dashNextSegment = next
            it.totalBytes = -1L
            it.downloadedBytes = if (part.exists()) part.length() else 0L
        }
        RandomAccessFile(part, "rw").use { raf ->
            if (next == 0) raf.setLength(0L)
            raf.seek(raf.length())
            while (next < segmentUrls.size) {
                if (pauseFlags[id] == true) throw CancellationException("paused")
                val segmentUrl = segmentUrls[next]
                val request = requestBuilder(item, segmentUrl).build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException(tr("فشل مقطع DASH ${next + 1}: HTTP ${response.code}"))
                    }
                    val body = response.body ?: throw IllegalStateException(tr("مقطع DASH فارغ"))
                    val buffer = ByteArray(128 * 1024)
                    val startedAt = System.currentTimeMillis()
                    var sessionBytes = 0L
                    body.byteStream().use { input ->
                        while (true) {
                            if (pauseFlags[id] == true) throw CancellationException("paused")
                            val read = input.read(buffer)
                            if (read <= 0) break
                            raf.write(buffer, 0, read)
                            sessionBytes += read
                            throttle(id, read, startedAt, sessionBytes)
                        }
                    }
                }
                next++
                val downloaded = raf.length()
                val snapshotNext = next
                update(id, persist = true) {
                    it.dashNextSegment = snapshotNext
                    it.downloadedBytes = downloaded
                    it.speedBytesPerSec = estimateSpeed(downloaded)
                }
                Notifications.progress(appContext, find(id))
            }
        }
        update(id) {
            it.totalBytes = part.length()
            it.downloadedBytes = part.length()
        }
        // vc70: DASH keeps the audio in its own representation, so a
        // video-only download played silent and still counted as done.
        runCatching { muxDashAudio(id, find(id) ?: item, client, manifest) }
    }

    /**
     * vc70: fetch the audio representation of the same DASH manifest and
     * mux it into the downloaded video. A manifest with no audio track is
     * reported in the trace instead of shipping a silent file that claims
     * success.
     */
    private suspend fun muxDashAudio(
        id: String,
        item: DownloadItem,
        client: OkHttpClient,
        manifest: String
    ) {
        if (item.muxAudioUrl.isNotBlank()) return
        // vc72: say exactly what the manifest holds before deciding.
        runCatching {
            val videoReps = Regex("""mimeType="video""").findAll(manifest).count()
            val audioReps = Regex("""mimeType="audio""").findAll(manifest).count()
            val drm = manifest.contains("ContentProtection", true)
            Diagnostics.trace(
                "dash-audio",
                "manifest id=" + id.takeLast(6) + " bytes=" + manifest.length +
                    " repsVideo=" + videoReps + " repsAudio=" + audioReps +
                    " drm=" + drm
            )
        }
        val audioSegments = runCatching {
            parseDashSegments(item.url, manifest, "", preferAudio = true)
        }.getOrElse { err ->
            Diagnostics.trace(
                "dash-audio",
                "parse failed id=" + id.takeLast(6) +
                    " err=" + (err.message ?: err.javaClass.simpleName).take(90)
            )
            emptyList()
        }
        if (audioSegments.isEmpty()) {
            Diagnostics.trace(
                "dash-audio",
                "none id=" + id.takeLast(6) + " reason=no-audio-representation"
            )
            return
        }
        Diagnostics.trace(
            "dash-audio",
            "segments=" + audioSegments.size +
                " first=" + cleanUrlHash(audioSegments.first())
        )
        val video = partFile(item)
        if (!video.isFile || video.length() == 0L) return
        val dir = video.parentFile ?: return
        val audioTemp = File(dir, item.id + ".dash-audio.tmp")
        if (audioTemp.exists()) audioTemp.delete()
        var bytes = 0L
        try {
            audioTemp.outputStream().use { output ->
                audioSegments.forEachIndexed { index, segmentUrl ->
                    if (pauseFlags[id] == true) throw CancellationException("paused")
                    val request = requestBuilder(item, segmentUrl).build()
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            Diagnostics.trace(
                                "dash-audio",
                                "seg=" + index + " code=" + response.code
                            )
                            throw IllegalStateException(
                                tr("فشل مقطع صوت DASH ${index + 1}")
                            )
                        }
                        val body = response.body ?: return@use
                        body.byteStream().use { input ->
                            val buffer = ByteArray(128 * 1024)
                            while (true) {
                                if (pauseFlags[id] == true) {
                                    throw CancellationException("paused")
                                }
                                val read = input.read(buffer)
                                if (read <= 0) break
                                output.write(buffer, 0, read)
                                bytes += read
                            }
                        }
                    }
                }
            }
            Diagnostics.trace(
                "dash-audio",
                "segments=" + audioSegments.size + " bytes=" + bytes
            )
            if (bytes <= 0L) return
            val muxed = File(dir, item.id + ".dash-mux.mp4")
            if (muxed.exists()) muxed.delete()
            val ok = VideoAudioMuxer.muxVideoAudio(video, audioTemp, muxed)
            if (!ok || !muxed.isFile || muxed.length() == 0L) {
                Diagnostics.trace("dash-audio", "mux failed audio=" + bytes)
                runCatching { muxed.delete() }
                return
            }
            if (video.delete()) muxed.renameTo(video)
            update(id, persist = true) {
                it.totalBytes = video.length()
                it.downloadedBytes = video.length()
            }
            Diagnostics.trace(
                "dash-audio",
                "muxed bytes=" + video.length() + " audio=" + bytes
            )
        } finally {
            runCatching { if (audioTemp.exists()) audioTemp.delete() }
        }
    }

    private fun parseDashSegments(
        manifestUrl: String,
        manifest: String,
        wantedRepId: String,
        preferAudio: Boolean = false
    ): List<String> {
        if (manifest.contains("ContentProtection", ignoreCase = true)) {
            throw IllegalStateException(tr("هذا البث محمي بـ DRM، ولا يمكن تنزيله"))
        }
        var presentationDurationSec = 0.0
        var dynamic = false
        var availabilityStartEpochSec = 0L
        var timeShiftBufferSec = 0.0
        val reps = mutableListOf<DashRep>()
        val baseStack = mutableListOf(manifestUrl)
        val templateStack = mutableListOf<DashTemplate>()
        var adaptationMime = ""
        var current: DashRep? = null
        var inBaseUrl = false
        var inSegmentList = false
        val baseUrlText = StringBuilder()

        val factory = org.xmlpull.v1.XmlPullParserFactory.newInstance()
        factory.isNamespaceAware = true
        val parser = factory.newPullParser()
        parser.setInput(manifest.reader())
        var event = parser.eventType
        while (event != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            when (event) {
                org.xmlpull.v1.XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "MPD" -> {
                            dynamic = parser.getAttributeValue(null, "type")
                                ?.equals("dynamic", true) == true
                            presentationDurationSec = parseIsoDuration(
                                parser.getAttributeValue(null, "mediaPresentationDuration") ?: ""
                            )
                            availabilityStartEpochSec = runCatching {
                                java.time.Instant.parse(
                                    parser.getAttributeValue(null, "availabilityStartTime") ?: ""
                                ).epochSecond
                            }.getOrDefault(0L)
                            timeShiftBufferSec = parseIsoDuration(
                                parser.getAttributeValue(null, "timeShiftBufferDepth") ?: ""
                            )
                        }
                        "Period" -> {
                            val periodDuration = parseIsoDuration(
                                parser.getAttributeValue(null, "duration") ?: ""
                            )
                            if (periodDuration > 0) presentationDurationSec = periodDuration
                        }
                        "BaseURL" -> { inBaseUrl = true; baseUrlText.setLength(0) }
                        "AdaptationSet" -> {
                            adaptationMime = parser.getAttributeValue(null, "mimeType")
                                ?: parser.getAttributeValue(null, "contentType") ?: ""
                        }
                        "Representation" -> {
                            current = DashRep(
                                id = parser.getAttributeValue(null, "id") ?: "",
                                bandwidth = parser.getAttributeValue(null, "bandwidth")?.toLongOrNull() ?: 0L,
                                width = parser.getAttributeValue(null, "width")?.toIntOrNull() ?: 0,
                                height = parser.getAttributeValue(null, "height")?.toIntOrNull() ?: 0,
                                mimeType = parser.getAttributeValue(null, "mimeType") ?: adaptationMime,
                                baseUrl = baseStack.last(),
                                template = templateStack.lastOrNull()
                            )
                        }
                        "SegmentTemplate" -> {
                            val template = DashTemplate(
                                media = parser.getAttributeValue(null, "media") ?: "",
                                initialization = parser.getAttributeValue(null, "initialization") ?: "",
                                timescale = parser.getAttributeValue(null, "timescale")?.toLongOrNull() ?: 1L,
                                duration = parser.getAttributeValue(null, "duration")?.toLongOrNull() ?: 0L,
                                startNumber = parser.getAttributeValue(null, "startNumber")?.toLongOrNull() ?: 1L
                            )
                            templateStack += template
                            current?.template = template
                        }
                        "S" -> {
                            val template = templateStack.lastOrNull()
                            if (template != null) {
                                val t = parser.getAttributeValue(null, "t")?.toLongOrNull() ?: -1L
                                val d = parser.getAttributeValue(null, "d")?.toLongOrNull() ?: 0L
                                val r = parser.getAttributeValue(null, "r")?.toLongOrNull() ?: 0L
                                if (d > 0) template.timeline += longArrayOf(t, d, r)
                            }
                        }
                        "SegmentList" -> inSegmentList = true
                        "Initialization" -> {
                            val source = parser.getAttributeValue(null, "sourceURL") ?: ""
                            if (inSegmentList && source.isNotBlank()) {
                                current?.segmentListInit = resolveUrl(baseStack.last(), source)
                            }
                        }
                        "SegmentURL" -> {
                            val media = parser.getAttributeValue(null, "media") ?: ""
                            if (media.isNotBlank()) {
                                current?.segmentList?.add(resolveUrl(baseStack.last(), media))
                            }
                        }
                        "SegmentBase" -> current?.segmentBase = true
                    }
                }
                org.xmlpull.v1.XmlPullParser.TEXT -> {
                    if (inBaseUrl) baseUrlText.append(parser.text ?: "")
                }
                org.xmlpull.v1.XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "BaseURL" -> {
                            inBaseUrl = false
                            val value = baseUrlText.toString().trim()
                            if (value.isNotBlank()) {
                                baseStack += resolveUrl(baseStack.last(), value)
                                current?.baseUrl = baseStack.last()
                            }
                        }
                        "SegmentTemplate" -> {
                            if (templateStack.isNotEmpty()) templateStack.removeAt(templateStack.lastIndex)
                        }
                        "SegmentList" -> inSegmentList = false
                        "Representation" -> {
                            current?.let { reps += it }
                            current = null
                        }
                        "AdaptationSet", "Period" -> {
                            // BaseURL entries pushed inside a set/period do not
                            // apply to later siblings; keep the manifest root.
                            while (baseStack.size > 1) baseStack.removeAt(baseStack.lastIndex)
                            adaptationMime = ""
                        }
                    }
                }
            }
            event = parser.next()
        }

        if (reps.isEmpty()) return emptyList()
        val audioRep: DashRep? = if (preferAudio) {
            reps.filter { it.mimeType.contains("audio", true) }
                .maxByOrNull { it.bandwidth }
        } else null
        val chosen = reps.firstOrNull { wantedRepId.isNotBlank() && it.id == wantedRepId }
            ?: audioRep
            ?: reps.filter { it.mimeType.contains("video", true) || it.height > 0 }
                .maxByOrNull { it.bandwidth }
            ?: reps.maxByOrNull { it.bandwidth }
            ?: reps.first()

        val segments = mutableListOf<String>()
        val template = chosen.template
        when {
            chosen.segmentList.isNotEmpty() -> {
                if (chosen.segmentListInit.isNotBlank()) segments += chosen.segmentListInit
                segments += chosen.segmentList
            }
            template != null && template.media.isNotBlank() -> {
                if (template.initialization.isNotBlank()) {
                    segments += resolveUrl(
                        chosen.baseUrl,
                        dashSubstitute(template.initialization, chosen, template.startNumber, 0L)
                    )
                }
                val times = mutableListOf<Long>()
                if (template.timeline.isNotEmpty()) {
                    var cursor = 0L
                    template.timeline.forEachIndexed { index, entry ->
                        var t = if (entry[0] >= 0) entry[0] else cursor
                        val d = entry[1]
                        var repeats = entry[2]
                        if (repeats < 0) {
                            val nextT = template.timeline.getOrNull(index + 1)?.get(0) ?: -1L
                            val endTime = when {
                                nextT > t -> nextT
                                presentationDurationSec > 0 ->
                                    (presentationDurationSec * template.timescale).toLong()
                                else -> t + d
                            }
                            repeats = ((endTime - t) / d - 1).coerceAtLeast(0)
                        }
                        var count = 0L
                        while (count <= repeats && times.size < 20000) {
                            times += t
                            t += d
                            count++
                        }
                        cursor = t
                    }
                }
                if (times.isNotEmpty()) {
                    times.forEachIndexed { index, time ->
                        segments += resolveUrl(
                            chosen.baseUrl,
                            dashSubstitute(template.media, chosen, template.startNumber + index, time)
                        )
                    }
                } else if (dynamic && template.duration > 0 && availabilityStartEpochSec > 0L) {
                    // Live DASH: download the currently available window.
                    val segmentSeconds = template.duration.toDouble() /
                        template.timescale.coerceAtLeast(1)
                    val elapsed = (System.currentTimeMillis() / 1000L -
                        availabilityStartEpochSec).coerceAtLeast(0L)
                    val latest = (elapsed / segmentSeconds).toLong()
                    val window = if (timeShiftBufferSec > 0) {
                        (timeShiftBufferSec / segmentSeconds).toLong().coerceIn(1L, 20000L)
                    } else 120L
                    val first = (latest - window + 1).coerceAtLeast(0L)
                    for (index in first..latest) {
                        segments += resolveUrl(
                            chosen.baseUrl,
                            dashSubstitute(
                                template.media, chosen,
                                template.startNumber + index,
                                index * template.duration
                            )
                        )
                    }
                } else if (template.duration > 0 && presentationDurationSec > 0) {
                    val segmentSeconds = template.duration.toDouble() / template.timescale.coerceAtLeast(1)
                    val count = kotlin.math.ceil(presentationDurationSec / segmentSeconds).toInt()
                        .coerceIn(1, 20000)
                    for (index in 0 until count) {
                        segments += resolveUrl(
                            chosen.baseUrl,
                            dashSubstitute(
                                template.media, chosen,
                                template.startNumber + index,
                                index * template.duration
                            )
                        )
                    }
                }
            }
            chosen.segmentBase || chosen.baseUrl != manifestUrl -> {
                // Single-file representation: BaseURL is the media file itself.
                segments += chosen.baseUrl
            }
        }
        return segments.distinct()
    }

    private fun dashSubstitute(template: String, rep: DashRep, number: Long, time: Long): String {
        var result = template
            .replace("\$RepresentationID\$", rep.id)
            .replace("\$Bandwidth\$", rep.bandwidth.toString())
        result = Regex("""\${'$'}Number%0(\d+)d\$""").replace(result) { match ->
            val width = match.groupValues[1].toIntOrNull() ?: 1
            number.toString().padStart(width, '0')
        }
        result = result.replace("\$Number\$", number.toString())
        result = Regex("""\${'$'}Time%0(\d+)d\$""").replace(result) { match ->
            val width = match.groupValues[1].toIntOrNull() ?: 1
            time.toString().padStart(width, '0')
        }
        result = result.replace("\$Time\$", time.toString())
        return result.replace("\$\$", "\$")
    }

    private fun parseIsoDuration(value: String): Double {
        if (value.isBlank()) return 0.0
        val match = Regex("""P(?:(\d+(?:\.\d+)?)D)?T?(?:(\d+(?:\.\d+)?)H)?(?:(\d+(?:\.\d+)?)M)?(?:(\d+(?:\.\d+)?)S)?""")
            .find(value) ?: return 0.0
        val days = match.groupValues[1].toDoubleOrNull() ?: 0.0
        val hours = match.groupValues[2].toDoubleOrNull() ?: 0.0
        val minutes = match.groupValues[3].toDoubleOrNull() ?: 0.0
        val seconds = match.groupValues[4].toDoubleOrNull() ?: 0.0
        return days * 86400 + hours * 3600 + minutes * 60 + seconds
    }

    private fun resolveVariant(
        client: OkHttpClient,
        item: DownloadItem,
        baseUrl: String,
        playlist: String
    ): Pair<String, String> {
        if (!playlist.contains("#EXT-X-STREAM-INF")) return baseUrl to playlist
        val lines = playlist.lines()
        var bestUrl: String? = null
        var bestBandwidth = -1L
        for (index in lines.indices) {
            val line = lines[index].trim()
            if (line.startsWith("#EXT-X-STREAM-INF")) {
                val bandwidth = Regex("BANDWIDTH=(\\d+)").find(line)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                val uri = lines.drop(index + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }?.trim()
                if (uri != null && bandwidth >= bestBandwidth) {
                    bestBandwidth = bandwidth
                    bestUrl = resolveUrl(baseUrl, uri)
                }
            }
        }
        val variantUrl = bestUrl ?: return baseUrl to playlist
        return variantUrl to fetchText(client, item, variantUrl)
    }

    private data class HlsSegment(
        val url: String,
        val keyUrl: String? = null,
        val iv: ByteArray? = null,
        val sequence: Long = 0L
    )

    private fun parseHlsSegments(baseUrl: String, playlist: String): List<HlsSegment> {
        val segments = mutableListOf<HlsSegment>()
        var sequence = 0L
        var keyUrl: String? = null
        var keyIv: ByteArray? = null
        playlist.lines().forEach { raw ->
            val line = raw.trim()
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    sequence = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                }
                line.startsWith("#EXT-X-KEY:") -> {
                    val method = Regex("METHOD=([^,]+)").find(line)?.groupValues?.get(1)
                        ?.trim()?.uppercase(Locale.US) ?: "NONE"
                    when (method) {
                        "NONE" -> { keyUrl = null; keyIv = null }
                        "AES-128" -> {
                            val uri = Regex("URI=\"([^\"]+)\"").find(line)?.groupValues?.get(1)
                                ?: throw IllegalStateException(tr("قائمة HLS بلا رابط مفتاح AES-128"))
                            keyUrl = resolveUrl(baseUrl, uri)
                            val ivHex = Regex("IV=0x([0-9a-fA-F]+)").find(line)?.groupValues?.get(1)
                            keyIv = ivHex?.let { hex ->
                                val padded = hex.padStart(32, '0').takeLast(32)
                                ByteArray(16) { index ->
                                    padded.substring(index * 2, index * 2 + 2).toInt(16).toByte()
                                }
                            }
                        }
                        else -> throw IllegalStateException(
                            tr("هذا البث محمي بتشفير DRM، ولا يمكن تنزيله")
                        )
                    }
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    Regex("URI=\"([^\"]+)\"").find(line)?.groupValues?.get(1)?.let {
                        segments += HlsSegment(resolveUrl(baseUrl, it), keyUrl, keyIv, sequence)
                    }
                }
                line.isNotBlank() && !line.startsWith("#") -> {
                    segments += HlsSegment(resolveUrl(baseUrl, line), keyUrl, keyIv, sequence)
                    sequence++
                }
            }
        }
        return segments
    }

    private fun fetchBytes(client: OkHttpClient, item: DownloadItem, url: String): ByteArray {
        client.newCall(requestBuilder(item, url).build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException(tr("HTTP ${response.code} عند جلب مفتاح HLS"))
            }
            val body = response.body ?: throw IllegalStateException(tr("مفتاح HLS فارغ"))
            val bytes = body.byteStream().use { SecurityPolicy.readLimited(it, 16) }
                ?: throw IllegalStateException(tr("مفتاح HLS AES-128 غير صالح"))
            if (bytes.size != 16) throw IllegalStateException(tr("مفتاح HLS AES-128 غير صالح"))
            return bytes
        }
    }

    private fun fetchText(client: OkHttpClient, item: DownloadItem, url: String): String {
        client.newCall(requestBuilder(item, url).build()).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException(tr("HTTP ${response.code} عند قراءة قائمة البث"))
            return response.body?.string() ?: throw IllegalStateException(tr("قائمة البث فارغة"))
        }
    }

    private fun resolveUrl(base: String, relative: String): String {
        return try { URI(base).resolve(relative).toString() } catch (_: Exception) { relative }
    }

    private data class Probe(
        val totalBytes: Long,
        val supportsRange: Boolean,
        val etag: String,
        val lastModified: String,
        val fileName: String
    )

    private fun probe(client: OkHttpClient, item: DownloadItem): Probe {
        // A one-byte Range request is more reliable than HEAD on many file hosts.
        val request = requestBuilder(item).header("Range", "bytes=0-0").build()
        client.newCall(request).execute().use { response ->
            if (response.code == 403 || response.code == 405 || response.code == 416) {
                // Some signed CDNs refuse the Range probe itself while the
                // plain GET works; retry once without Range, single-stream.
                return probePlainGet(client, item, response.code)
            }
            if (!response.isSuccessful && response.code != 206) {
                throw httpFailure(response.code, "HTTP ${response.code}: ${response.message}")
            }
            rejectHtmlBody(item, response.header("Content-Type"))
            val contentRange = response.header("Content-Range")
            val total = contentRange?.substringAfter('/')?.toLongOrNull()
                ?: response.body?.contentLength()?.takeIf { it > 0 }
                ?: -1L
            val disposition = response.header("Content-Disposition") ?: ""
            val nameFromHeader = Regex("filename\\*=UTF-8''([^;]+)|filename=\"?([^\";]+)\"?")
                .find(disposition)?.groupValues?.firstOrNull { it.isNotBlank() && !it.contains("filename") }
            return Probe(
                totalBytes = total,
                supportsRange = response.code == 206,
                etag = response.header("ETag") ?: "",
                lastModified = response.header("Last-Modified") ?: "",
                fileName = FileTypes.sanitize(nameFromHeader ?: item.fileName)
            )
        }
    }

    private fun probePlainGet(client: OkHttpClient, item: DownloadItem, probeCode: Int): Probe {
        client.newCall(requestBuilder(item).build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw httpFailure(response.code, "HTTP ${response.code}: ${response.message}")
            }
            rejectHtmlBody(item, response.header("Content-Type"))
            return Probe(
                totalBytes = response.body?.contentLength()?.takeIf { it > 0 } ?: -1L,
                supportsRange = false,
                etag = response.header("ETag") ?: "",
                lastModified = response.header("Last-Modified") ?: "",
                fileName = item.fileName
            )
        }
    }

    /**
     * vc71: renditions of ONE video, bucketed by the post it came from
     * AND the video file itself. vc67 bucketed by the page only, so on a
     * page holding several videos a failed download retried another
     * post's video and the user got a file they never picked. A bucket
     * that does not name the same video is never offered.
     */
    private val videoAlternates =
        ConcurrentHashMap<String, MutableList<String>>()

    /** In-memory only: a retry happens inside one run. */
    private val triedVideoUrls =
        ConcurrentHashMap<String, MutableSet<String>>()

    fun registerVideoAlternates(sourceUrl: String, urls: List<String>) {
        val post = sourceUrl.trim().substringBefore('#')
        if (post.isBlank() || urls.isEmpty()) return
        urls.forEach { raw ->
            val clean = normalizeMediaUrl(raw)
            if (!clean.startsWith("http")) return@forEach
            val key = post + "|" + videoIdentity(clean)
            val list = videoAlternates.getOrPut(key) { mutableListOf() }
            if (clean !in list) list.add(clean)
        }
    }

    /**
     * Identity of one video file across its renditions: the numeric pair
     * in the CDN file name (the same video served at another size keeps
     * it). A URL with no numbers falls back to its file name.
     */
    private fun videoIdentity(url: String): String {
        val path = url.substringBefore('?').substringBefore('#')
        val file = path.substringAfterLast('/')
        val nums = Regex("""\d{6,}""").findAll(file).map { it.value }.toList()
        if (nums.isNotEmpty()) return nums.take(2).joinToString("_")
        return file.lowercase(Locale.US)
    }

    /** True for a row whose bytes are a video container. */
    private fun isVideoDownload(item: DownloadItem): Boolean {
        val ext = item.fileName.substringAfterLast('.', "").lowercase(Locale.US)
        return ext in setOf("mp4", "m4v", "mov", "webm", "mkv", "3gp", "ts")
    }

    /** Post id an item came from, for the trace. */
    private fun videoPostId(item: DownloadItem): String =
        facebookPostIdFromUrl(item.sourceUrl).ifBlank { "-" }

    /**
     * Next untried rendition of the SAME video from the SAME post, or
     * null. Different videos never share a bucket, so a failure can no
     * longer land on someone else's video.
     */
    private fun nextVideoAlternate(item: DownloadItem): String? {
        val post = item.sourceUrl.trim().substringBefore('#')
        if (post.isBlank()) return null
        val list = videoAlternates[post + "|" + videoIdentity(item.url)]
            ?: return null
        if (list.size < 2) return null
        val tried = triedVideoUrls.getOrPut(item.id) {
            java.util.Collections.synchronizedSet(mutableSetOf(item.url))
        }
        tried.add(item.url)
        return list.firstOrNull { it !in tried }
    }

    private fun isSignedCdnUrl(url: String): Boolean {
        val lower = url.lowercase()
        return isGoogleVideoUrl(url) || isTikTokCdnUrl(url) ||
            isYouTubeProxyUrl(url) ||
            lower.contains("fbcdn.net") || lower.contains("cdninstagram.com")
    }

    /** 403/404/410 on a signed link will not heal by retrying the same URL. */
    /** Short stable fingerprint of a URL, safe to write to a log. */
    private fun cleanUrlHash(url: String): String = runCatching {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(url.substringBefore('?').toByteArray(Charsets.UTF_8))
        digest.take(4).joinToString("") { String.format("%02x", it) }
    }.getOrDefault("-")

    private fun httpFailure(code: Int, detail: String): Exception = when (code) {
        403 -> NonRetryableDownload(
            tr("HTTP 403: الخادم رفض رابط التحميل — غالباً انتهت صلاحية الرابط الموقّع. ") +
                tr("أعد الشير من التطبيق لاستخراج رابط جديد ثم حمّل من جديد")
        )
        404, 410 -> NonRetryableDownload(
            tr("HTTP $code: الملف لم يعد موجوداً على الخادم — أعد الشير لاستخراج رابط جديد")
        )
        else -> IllegalStateException(detail)
    }

    private fun expectsMedia(item: DownloadItem): Boolean {
        if (item.convertToAudio.isNotBlank() || item.isHls || item.isDash) return true
        val ext = item.fileName.substringAfterLast('.', "").lowercase()
        return ext in setOf(
            "mp4", "m4v", "mov", "webm", "mkv", "avi", "3gp", "ogv", "ts",
            "mp3", "m4a", "aac", "ogg", "oga", "wav", "flac", "opus"
        )
    }

    private fun rejectHtmlBody(item: DownloadItem, contentType: String?) {
        if (expectsMedia(item) && isHtmlContentType(contentType)) {
            throw NonRetryableDownload(
                tr("الخادم رجّع صفحة HTML بدل ملف الفيديو — الرابط منتهي الصلاحية ") +
                    tr("أو يحتاج تسجيل دخول. أعد الشير من التطبيق لاستخراج رابط جديد")
            )
        }
    }

    /**
     * Last gate before a download may call itself completed: sniff the
     * landed bytes so a tiny HTML error page never becomes "Instagram.mp4
     * مكتمل 892 B" again. The fake part file is removed.
     */
    /** A photo download: an image file taken from a social post page. */
    private fun isPhotoDownload(item: DownloadItem): Boolean {
        val name = item.fileName.lowercase(java.util.Locale.US)
        val photo = name.endsWith(".jpg") || name.endsWith(".jpeg") ||
            name.endsWith(".png") || name.endsWith(".webp")
        if (!photo) return false
        val src = item.sourceUrl.lowercase(java.util.Locale.US)
        return item.sourceQuality == "أصلي" || src.contains("facebook") ||
            src.contains("instagram") || src.contains("fb.watch")
    }

    /**
     * Blank placeholders (a silhouette avatar, a flat colour block) and
     * sub-300px thumbnails are Facebook chrome, not post photos.
     */
    private fun isUnusablePhoto(file: File): Boolean = runCatching {
        val bounds = android.graphics.BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        android.graphics.BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth in 1..299 || bounds.outHeight in 1..299) {
            return@runCatching true
        }
        val small = android.graphics.BitmapFactory.decodeFile(
            file.absolutePath,
            android.graphics.BitmapFactory.Options().apply { inSampleSize = 8 }
        ) ?: return@runCatching false
        var sum = 0.0
        var sumSq = 0.0
        var n = 0
        var y = 0
        while (y < small.height) {
            var x = 0
            while (x < small.width) {
                val c = small.getPixel(x, y)
                val lum = 0.299 * android.graphics.Color.red(c) +
                    0.587 * android.graphics.Color.green(c) +
                    0.114 * android.graphics.Color.blue(c)
                sum += lum
                sumSq += lum * lum
                n++
                x += 2
            }
            y += 2
        }
        runCatching { small.recycle() }
        if (n == 0) return@runCatching false
        val mean = sum / n
        val variance = (sumSq / n) - mean * mean
        variance < 4.0
    }.getOrDefault(false)

    private fun validateDownloaded(item: DownloadItem) {
        if (!expectsMedia(item)) return
        val part = partFile(item)
        val finalFile = stagingFile(item)
        val partLength = if (part.isFile) part.length() else -1L
        val finalLength = if (finalFile.isFile) finalFile.length() else -1L
        // Prefer whichever candidate is actually complete; a partial
        // final file from an interrupted copy must not hide a complete
        // .part, and a stale .part must not hide a complete final file.
        val file = when {
            item.totalBytes > 0L && partLength >= item.totalBytes -> part
            item.totalBytes > 0L && finalLength >= item.totalBytes -> finalFile
            partLength > 0L -> part
            else -> finalFile
        }
        if (!file.isFile) return
        // A post photo that is a blank placeholder (one flat colour) or
        // a UI-sized thumbnail is suspicious, but the file belongs to the
        // user: flag it and keep it.
        if (isPhotoDownload(item) && isUnusablePhoto(file)) {
            // Never delete the user's file on a guess: a solid-colour
            // frame can still be a real photo (a logo post, a dark
            // shot). Record it and leave the decision to the user.
            Diagnostics.trace(
                "dl-all",
                "photo-suspect id=" + item.id.takeLast(6) +
                    " name=" + item.fileName.take(40)
            )
        }
        val head = ByteArray(512)
        val read = runCatching {
            file.inputStream().use { input ->
                var n = 0
                while (n < head.size) {
                    val r = input.read(head, n, head.size - n)
                    if (r < 0) break
                    n += r
                }
                n
            }
        }.getOrDefault(0).coerceAtLeast(0)
        val ext = if (item.isHls) "ts" else item.fileName.substringAfterLast('.', "")
        // 1.0.19: real video, wrong extension (Iconicma): rename to
        // the detected container instead of failing after 100%.
        val detectedExt = detectedContainerExtension(head.copyOf(read))
        val aliasExts = mapOf(
            "mp4" to setOf("mp4", "m4v", "mov", "3gp", "m4a"),
            "webm" to setOf("webm", "mkv"),
            "ogv" to setOf("ogv", "ogg", "oga", "opus"),
            "avi" to setOf("avi", "wav")
        )
        if (detectedExt != null && ext.isNotBlank() &&
            ext.lowercase() !in (aliasExts[detectedExt] ?: setOf(detectedExt)) &&
            !item.isHls && !item.isDash && item.muxAudioUrl.isBlank()
        ) {
            val newName = item.fileName.substringBeforeLast('.', item.fileName) +
                "." + detectedExt
            update(item.id, persist = true) {
                it.fileName = newName
                it.localPath = File(
                    destinationDirectory(false, it.saveFolder, newName), newName
                ).absolutePath
                if (it.stagingPath.isNotBlank()) {
                    it.stagingPath = File(
                        File(it.stagingPath).parentFile, newName
                    ).absolutePath
                }
            }
            item.fileName = newName
        }
        val error = validateMediaBytes(head.copyOf(read), file.length(), ext)
        if (error != null) {
            // Never delete a large landed file on a container guess:
            // keep bytes for retry/inspection, delete only tiny/HTML.
            if (file.length() < 1024 * 1024L) runCatching { file.delete() }
            throw NonRetryableDownload(error)
        }
    }

    private fun clientFor(item: DownloadItem): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            // http -> https upgrades still follow; https -> http is
            // refused by the network interceptor below (OkHttp's
            // followSslRedirects=false would block both directions).
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .addNetworkInterceptor { chain ->
                var request = chain.request()
                val original = request.tag(OriginalHost::class.java)
                if (original != null &&
                    !request.url.host.equals(original.host, ignoreCase = true)
                ) {
                    // Redirect crossed hosts: credentials/API keys stay
                    // behind. A Cookie may follow only to a sibling CDN
                    // host on the same registrable domain, matching
                    // browser cookie scope for segment downloads.
                    val builder = request.newBuilder()
                        .removeHeader("Authorization")
                        .removeHeader("X-Api-Key")
                    if (!SecurityPolicy.sameSiteHosts(
                            original.host, request.url.host
                        )
                    ) {
                        builder.removeHeader("Cookie")
                    }
                    request = builder.build()
                }
                val response = chain.proceed(request)
                if (response.isRedirect) {
                    val location = response.header("Location")
                    val target = location?.let { request.url.resolve(it) }
                    if (request.url.scheme == "https" &&
                        target?.scheme == "http"
                    ) {
                        response.close()
                        throw IOException(
                            tr("حُظر تحويل من HTTPS إلى HTTP غير الآمن")
                        )
                    }
                }
                response
            }
        if (item.proxyHost.isNotBlank() && item.proxyPort in 1..65535) {
            builder.proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress(item.proxyHost, item.proxyPort)))
            if (item.proxyUsername.isNotBlank()) {
                builder.proxyAuthenticator { _, response ->
                    val credential = Credentials.basic(item.proxyUsername, item.proxyPassword)
                    if (response.request.header("Proxy-Authorization") == credential) null
                    else response.request.newBuilder().header("Proxy-Authorization", credential).build()
                }
            }
        }
        return builder.build()
    }

    private fun requestBuilder(item: DownloadItem, url: String = item.url): Request.Builder {
        val builder = Request.Builder().url(url)
            .header("User-Agent", "JaafarPrismDownload/1.0 (Android)")
            .header("Accept", "*/*")
            .header("Accept-Encoding", "identity")
            .tag(OriginalHost::class.java, OriginalHost(SecurityPolicy.hostOf(url)))
        // Item headers (browser User-Agent / Referer / Cookie captured
        // for the final media URL) replace the defaults via header().
        // Authorization/API keys go only to the exact host; a Cookie
        // may follow to a same-site CDN segment host (see
        // SecurityPolicy.headersForTarget).
        SecurityPolicy.headersForTarget(item.headers, item.url, url)
            .forEach { (name, value) ->
                runCatching { builder.header(name, value) }
            }
        if (item.username.isNotBlank() &&
            SecurityPolicy.sameHost(item.url, url)
        ) {
            builder.header("Authorization", Credentials.basic(item.username, item.password))
        }
        if (isYouTubeProxyUrl(url)) {
            // 1.0.22: nothing sensitive ever rides to the proxy, even
            // if an old item stored browser cookies for this host.
            builder.removeHeader("Cookie")
            builder.removeHeader("Authorization")
            builder.removeHeader("X-Api-Key")
            val hasReferer = item.headers.lines()
                .any { it.startsWith("Referer:", true) }
            if (!hasReferer && youTubeVideoId(item.sourceUrl) != null) {
                builder.header("Referer", item.sourceUrl)
            }
        }
        if (isGoogleVideoUrl(url)) {
            // The player sends the YouTube origin; a bare downloader UA
            // with no Referer/Origin is what fresh signed URLs 403 on.
            val hasReferer = item.headers.lines().any { it.startsWith("Referer:", true) }
            if (!hasReferer) {
                builder.header("Referer", item.sourceUrl.ifBlank { "https://www.youtube.com/" })
            }
            builder.header("Origin", "https://www.youtube.com")
        }
        if (isTikTokCdnUrl(url)) {
            // TikTok's CDN answers an HTML page (not the file) when the
            // request does not look like its own player: captured
            // browser UA/cookies stay, Referer is the watch page the
            // link was extracted from, Origin is TikTok itself.
            val hasUa = item.headers.lines().any { it.startsWith("User-Agent:", true) }
            if (!hasUa) builder.header("User-Agent", mobileChromeUa(appContext))
            builder.header(
                "Referer",
                if (isTikTokPageUrl(item.sourceUrl)) item.sourceUrl
                else "https://www.tiktok.com/"
            )
            builder.header("Origin", "https://www.tiktok.com")
            builder.header("Accept", "video/mp4,video/*;q=0.9,*/*;q=0.8")
            builder.header("Sec-Fetch-Dest", "video")
            builder.header("Sec-Fetch-Mode", "no-cors")
            builder.header("Sec-Fetch-Site", "cross-site")
        }
        return builder
    }

    private fun buildRanges(total: Long, connections: Int): List<Pair<Long, Long>> {
        val count = connections.coerceIn(1, 32)
        val chunk = total / count
        return List(count) { index ->
            val start = index * chunk
            val end = if (index == count - 1) total - 1 else (index + 1) * chunk - 1
            start to end
        }.filter { it.second >= it.first }
    }

    private suspend fun throttle(id: String, bytes: Int, startedAt: Long, sessionBytes: Long) {
        val item = find(id)
        val perItemLimit = item?.speedLimitBps ?: 0L
        if (perItemLimit > 0) {
            val expectedMs = sessionBytes * 1000L / perItemLimit
            val elapsed = System.currentTimeMillis() - startedAt
            if (expectedMs > elapsed) delay(min(expectedMs - elapsed, 1000L))
        }
        val globalLimit = _settings.value.globalSpeedLimitBps
        if (globalLimit > 0) {
            synchronized(this) {
                val now = System.currentTimeMillis()
                if (now - globalWindowStart >= 1000L) {
                    globalWindowStart = now
                    globalWindowBytes = 0L
                }
                globalWindowBytes += bytes
            }
            val over = synchronized(this) { globalWindowBytes - globalLimit }
            if (over > 0) delay(min(1000L, max(10L, over * 1000L / globalLimit)))
        }
    }

    private val speedSamples = ConcurrentHashMap<String, Pair<Long, Long>>()
    private val hlsKeyCache = ConcurrentHashMap<String, ByteArray>()
    private fun estimateSpeed(downloaded: Long): Long {
        // Coarse UI speed from total progress changes; exact per-connection accounting is in notifications.
        val now = System.currentTimeMillis()
        val key = "global"
        val previous = speedSamples[key]
        speedSamples[key] = now to downloaded
        if (previous == null || now <= previous.first) return 0L
        return ((downloaded - previous.second).coerceAtLeast(0L) * 1000L) / (now - previous.first)
    }

    private fun finalizeFile(item: DownloadItem) {
        val part = partFile(item)
        val target = stagingFile(item)
        target.parentFile?.mkdirs()
        val partLength = if (part.isFile) part.length() else -1L
        val targetLength = if (target.isFile) target.length() else -1L
        val partComplete = partLength > 0L &&
            (item.totalBytes <= 0L || partLength >= item.totalBytes)
        val targetComplete = targetLength > 0L &&
            (item.totalBytes <= 0L || targetLength >= item.totalBytes)

        if (targetComplete && !partComplete) {
            // Already finalized before a process death; drop any stale
            // partial .part so it can never shadow the real file.
            if (part.exists()) runCatching { part.delete() }
            return
        }
        if (!part.isFile) {
            if (target.isFile) return
            throw IllegalStateException(tr("ملف التنزيل المؤقت غير موجود"))
        }
        if (target.exists() && !target.delete()) {
            throw IllegalStateException(tr("تعذر استبدال الملف النهائي"))
        }
        if (!part.renameTo(target)) {
            // Copy fallback: only delete the .part after the copy is
            // verified byte-for-byte by length. An interrupted copy
            // leaves the complete .part for the next local finalize.
            part.copyTo(target, overwrite = true)
            if (!target.isFile || target.length() != partLength) {
                runCatching { target.delete() }
                throw IllegalStateException(tr("تعذر نقل ملف التنزيل إلى مكانه النهائي"))
            }
            part.delete()
        }
    }

    /** Public Download/<app folder> root (path only on Android 10+). */
    fun downloadDirectory(folderName: String? = null): File =
        PublicDownloads.publicRoot(
            folderName?.takeIf { it.isNotBlank() }
                ?: _settings.value.downloadFolderName
        )

    /**
     * Public destination directory for a new download:
     * Download/TRISM+/<type> (hidden file = private vault). The file
     * is staged app-specifically while downloading and published here
     * through MediaStore on completion.
     */
    fun destinationDirectory(
        hiddenFile: Boolean,
        saveFolder: String,
        fileName: String = "",
        category: String? = null
    ): File = if (hiddenFile) vaultDirectory() else {
        PublicDownloads.publicDirectory(
            saveFolder.takeIf { it.isNotBlank() }
                ?: _settings.value.downloadFolderName,
            category,
            fileName
        )
    }

    /** Current download root label for UI (custom SAF or default). */
    fun currentDownloadRootLabel(): String =
        _settings.value.customDownloadTreeLabel.ifBlank {
            downloadDirectory().absolutePath
        }

    /** Display destination incl. type folder, custom-path aware. */
    fun destinationLabel(
        hiddenFile: Boolean,
        saveFolder: String,
        fileName: String = "",
        category: String? = null
    ): String {
        if (hiddenFile) return vaultDirectory().absolutePath
        val cat = DownloadPaths.categoryFolder(category, fileName)
        val custom = _settings.value.customDownloadTreeLabel
        return if (custom.isNotBlank()) "$custom/$cat"
        else destinationDirectory(false, saveFolder, fileName, category).absolutePath
    }

    private fun stagingFile(item: DownloadItem): File =
        if (item.stagingPath.isNotBlank()) File(item.stagingPath)
        else File(item.localPath)

    private fun openItemInputStream(
        item: DownloadItem,
        source: File
    ): java.io.InputStream {
        if (source.isFile) {
            runCatching { return source.inputStream() }
        }
        return PublicDownloads.openInputStream(appContext, item.mediaUri)
            ?: throw IllegalStateException(tr("الملف غير موجود"))
    }

    /** Assign intended public path + staging path for a new item. */
    private fun assignDestination(item: DownloadItem) {
        val category = if (item.isTorrent) "تورنت" else {
            DownloadPaths.categoryFolder(item.category, item.fileName)
        }
        // The public folder is always by file type, regardless of
        // the auto-categorize display setting.
        item.category = category
        val folder = item.saveFolder.takeIf { it.isNotBlank() }
            ?: _settings.value.downloadFolderName
        item.saveFolder = DownloadPaths.appFolder(folder)
        if (item.hiddenInVault) {
            val target = uniqueTarget(
                vaultDirectory(), FileTypes.sanitize(item.fileName)
            )
            item.fileName = target.name
            item.localPath = target.absolutePath
            item.stagingPath = target.absolutePath
            return
        }
        val publicDir = destinationDirectory(
            false, item.saveFolder, item.fileName, category
        )
        val stagingDir = PublicDownloads.stagingDirectory(
            appContext, item.saveFolder, category, item.fileName
        )
        val existing = PublicDownloads.existingNames(
            appContext, item.saveFolder, category, item.fileName,
            _settings.value.customDownloadTreeUri
        ).toMutableSet()
        _items.value.forEach { other ->
            if (other.id != item.id) {
                existing += File(other.localPath).name
                if (other.stagingPath.isNotBlank()) {
                    existing += File(other.stagingPath).name
                }
            }
        }
        var name = FileTypes.sanitize(item.fileName)
        var counter = 1
        while (name in existing || File(publicDir, name).exists() ||
            File(stagingDir, name).exists() ||
            File(stagingDir, "$name.part").exists()
        ) {
            val ext = item.fileName.substringAfterLast('.', "")
            val base = item.fileName.substringBeforeLast('.', item.fileName)
            name = FileTypes.sanitize(
                if (ext.isBlank()) "$base-$counter" else "$base-$counter.$ext"
            )
            counter++
        }
        item.fileName = name
        item.localPath = File(publicDir, name).absolutePath
        item.stagingPath = File(stagingDir, name).absolutePath
    }

    private fun destinationFile(item: DownloadItem): File {
        if (item.localPath.isBlank()) assignDestination(item)
        return File(item.localPath)
    }

    private fun partFile(item: DownloadItem): File =
        File(stagingFile(item).absolutePath + ".part")

    private fun isWifiConnected(): Boolean {
        val manager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = manager.activeNetwork ?: return false
        val caps = manager.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private fun ensureService() {
        // Foreground-service start can be refused by the system; that
        // must never crash a download that is otherwise fine.
        runCatching {
            val intent = Intent(appContext, DownloadService::class.java)
            ContextCompat.startForegroundService(appContext, intent)
        }
    }

    private fun stopServiceIfIdle() {
        runCatching {
            if (_items.value.none { it.isActive }) {
                appContext.stopService(Intent(appContext, DownloadService::class.java))
            }
        }
    }

    fun find(id: String): DownloadItem? = _items.value.firstOrNull { it.id == id }?.copyItem()

    private fun mutate(block: (MutableList<DownloadItem>) -> Unit) {
        synchronized(this) {
            val list = _items.value.map { it.copyItem() }.toMutableList()
            block(list)
            _items.value = list
            persistLocked(list)
        }
    }

    private fun update(id: String, persist: Boolean = true, block: (DownloadItem) -> Unit) {
        synchronized(this) {
            val list = _items.value.map { it.copyItem() }.toMutableList()
            val item = list.firstOrNull { it.id == id } ?: return
            block(item)
            // Active-time accounting: fold the running stretch into
            // activeMillis on every update (progress updates land
            // ~every 700ms, so persisted state stays accurate across
            // process death) and freeze the timer the moment the
            // item leaves DOWNLOADING/CONVERTING — failed, paused,
            // cancelled and completed items never keep counting.
            val now = System.currentTimeMillis()
            if (item.activeSince > 0L) {
                item.activeMillis += (now - item.activeSince).coerceAtLeast(0L)
                item.activeSince = 0L
            }
            if (item.isActive) item.activeSince = now
            _items.value = list
            if (persist) persistLocked(list)
        }
    }

    private fun persist() {
        synchronized(this) { persistLocked(_items.value) }
    }
    private fun persistLocked(list: List<DownloadItem>) {
        // A storage hiccup while saving state must not crash the app,
        // least of all at the completion moment.
        if (initialized) runCatching { store.saveDownloads(list) }
    }
}
