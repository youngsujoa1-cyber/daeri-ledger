package com.youngsu.daeriledger.report

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * 리포트 지도에 깔 타일 한 장을 **기다렸다가** 돌려주는 곳.
 *
 * 앱의 콜밭 지도([com.youngsu.daeriledger.map.MapTileProvider])는 화면에 그리면서
 * '없으면 나중에 다시 그려 달라'는 식(비동기)이라, 한 장의 PNG 로 굽는 리포트에는 맞지 않는다.
 * 그래서 같은 OpenStreetMap 표준 타일을 **동기로** 받아 오는 작은 엔진을 따로 둔다.
 *
 * · API 키·유료 지도 없음 — OSM 표준 타일 서버 3곳(미러)만 쓴다
 * · 메모리 캐시 + `cacheDir/report-tiles/v1` 디스크 캐시 (앱을 다시 켜도 다시 받지 않는다)
 * · 실패하면 null — 부른 쪽이 격자 바탕을 그려 지도가 빈칸이 되지 않게 한다
 * · 네트워크를 타므로 **반드시 워커 스레드**에서 부른다
 */
fun interface TileSource {
    /** 타일 한 장 (없으면 null). 좌표는 OSM 표준 z/x/y */
    fun tile(z: Int, x: Int, y: Int): Bitmap?
}

/** 인터넷이 없거나 테스트에서 지도를 비울 때 쓰는 타일 원천 */
object NoTiles : TileSource {
    override fun tile(z: Int, x: Int, y: Int): Bitmap? = null
}

class OsmTileSource(context: Context) : TileSource {

    private val app = context.applicationContext
    private val dir = File(app.cacheDir, "report-tiles/v1")

    @Volatile
    private var downloads = 0

    override fun tile(z: Int, x: Int, y: Int): Bitmap? {
        val key = "$z/$x/$y"
        mem.get(key)?.let { return it }
        val cached = readDisk(key)
        if (cached != null) {
            mem.put(key, cached)
            return cached
        }
        val fetched = download(z, x, y) ?: return null
        mem.put(key, fetched)
        saveDisk(key, fetched)
        if (++downloads % 40 == 0) pruneDisk()
        return fetched
    }

    /**
     * **이미 받아 둔 타일만** 바로 돌려준다 (v1.1.2) — 디스크도 네트워크도 건드리지 않아
     * 화면(UI) 스레드에서 불러도 된다. 하루 리포트 화면이 받아 둔 타일을 동선 지도가
     * 첫 프레임부터 그대로 쓰게 해, 화면이 열리자마자 지도가 깔린다.
     */
    fun peek(z: Int, x: Int, y: Int): Bitmap? = mem.get("$z/$x/$y")

    private fun fileOf(key: String): File {
        val parts = key.split('/')
        return File(File(dir, parts[0]), "${parts[1]}_${parts[2]}.png")
    }

    private fun readDisk(key: String): Bitmap? {
        val f = fileOf(key)
        if (!f.isFile || f.length() < 64L) return null
        return runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
    }

    private fun saveDisk(key: String, bitmap: Bitmap) {
        runCatching {
            val f = fileOf(key)
            f.parentFile?.mkdirs()
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
            if (!tmp.renameTo(f)) {
                f.delete()
                tmp.renameTo(f)
            }
        }
    }

    private fun download(z: Int, x: Int, y: Int): Bitmap? {
        for (base in PROVIDERS) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL("$base/$z/$x/$y.png").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 7000
                    readTimeout = 12000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", USER_AGENT)
                    setRequestProperty("Accept", "image/png,image/*;q=0.8")
                    setRequestProperty("Accept-Encoding", "identity")
                }
                if (conn.responseCode != 200) continue
                val type = conn.contentType ?: ""
                if (!type.contains("image", ignoreCase = true)) continue
                val bytes = conn.inputStream.use { it.readBytes() }
                val bitmap = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
                if (bitmap != null && bitmap.width >= 64) return bitmap
            } catch (t: Throwable) {
                // 다음 미러로 넘어간다
            } finally {
                runCatching { conn?.disconnect() }
            }
        }
        return null
    }

    /** 디스크 캐시가 24MB 를 넘으면 오래된 타일부터 지운다 */
    private fun pruneDisk() {
        runCatching {
            val files = dir.walkTopDown().filter { it.isFile }.toMutableList()
            var total = files.sumOf { it.length() }
            if (total <= DISK_BUDGET) return
            files.sortBy { it.lastModified() }
            for (f in files) {
                if (total <= DISK_BUDGET * 3 / 4) break
                total -= f.length()
                f.delete()
            }
        }
    }

    companion object {
        private const val USER_AGENT = "DaeriLedger/1.1 (Android; com.youngsu.daeriledger)"
        private const val DISK_BUDGET = 24L * 1024 * 1024

        /**
         * 타일 메모리 캐시 — **앱 전체가 한 벌**을 같이 쓴다 (v1.1.2).
         * 하루 리포트 화면과 동선 지도가 서로 다른 [OsmTileSource] 를 만들어도
         * 한쪽이 받아 둔 타일을 다른 쪽이 다시 내려받거나 다시 디코딩하지 않는다. [LruCache] 는 그 자체로 동기화된다.
         */
        private val mem = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
            override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
        }

        /** OSM 표준 타일 미러 — 앞에서부터 시도하고 실패하면 다음으로 */
        private val PROVIDERS = listOf(
            "https://tile.openstreetmap.org",
            "https://tile.openstreetmap.de",
            "https://a.tile.openstreetmap.fr/osmfr"
        )
    }
}
