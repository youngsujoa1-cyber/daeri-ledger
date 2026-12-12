package com.youngsu.daeriledger.data

/**
 * `백업 복원 / 타 앱 가져오기` 한 메뉴에서 고른 파일이 무엇인지 알아낸다 (v1.0.34).
 *
 * **파일 형식 판별의 한 곳** — 화면에서 쓰는 [com.youngsu.daeriledger.util.BackupFileKind] 가
 * 이름·앞부분 판별을 이 객체에 그대로 맡긴다 (v1.1.0 병합 때 Pro 쪽 판별 코드와 합침).
 *
 * 파일 선택기는 Google Drive 파일 이름을 그대로 보여 주지만, 공급자에 따라
 * 이름이 `primary:대리장부-2026-12-04.json` 처럼 경로가 섞여 오기도 하고
 * 이름이 아예 비어 오기도 한다. 그래서 **확장자 먼저 → 파일 앞부분(매직 바이트)** 순서로 본다.
 *
 * `.json` → 우리 앱 백업 복원 · `.zip`(dcb_teras) / `.db`(.sqlite) → `대리 가계부` DB 가져오기.
 */
object BackupKind {

    enum class Kind { JSON, DCB, UNKNOWN }

    /** 파일 이름 확장자로 판별 — 이름에 경로가 섞여 와도 마지막 점 뒤만 본다 */
    fun fromName(fileName: String?): Kind {
        val name = fileName?.trim()?.lowercase().orEmpty()
        if (name.isEmpty()) return Kind.UNKNOWN
        return when {
            name.endsWith(".json") -> Kind.JSON
            name.endsWith(".zip") -> Kind.DCB
            name.endsWith(".db") -> Kind.DCB
            name.endsWith(".sqlite") -> Kind.DCB
            name.endsWith(".sqlite3") -> Kind.DCB
            name.endsWith(".bak") -> Kind.DCB
            else -> Kind.UNKNOWN
        }
    }

    /** 파일 앞부분으로 판별 — UTF-8 BOM·공백을 건너뛴 첫 글자가 `{` 면 JSON, ZIP·SQLite 매직이면 DB */
    fun fromHeader(header: ByteArray?): Kind {
        val h = header ?: return Kind.UNKNOWN
        if (h.isEmpty()) return Kind.UNKNOWN

        // ZIP: 50 4B 03 04 (또는 빈 압축 50 4B 05 06)
        if (h.size >= 4 && h[0] == 0x50.toByte() && h[1] == 0x4B.toByte()) {
            val third = h[2].toInt() and 0xFF
            if (third == 0x03 || third == 0x05) return Kind.DCB
        }
        // SQLite: "SQLite format 3\u0000"
        val sqlite = "SQLite format 3".toByteArray(Charsets.US_ASCII)
        if (h.size >= sqlite.size && sqlite.indices.all { h[it] == sqlite[it] }) return Kind.DCB

        // JSON: BOM(EF BB BF)과 공백·줄바꿈을 건너뛰고 첫 글자가 { 또는 [
        var i = 0
        if (h.size >= 3 && h[0] == 0xEF.toByte() && h[1] == 0xBB.toByte() && h[2] == 0xBF.toByte()) i = 3
        while (i < h.size) {
            val c = h[i].toInt() and 0xFF
            val isSpace = c == ' '.code || c == '\n'.code || c == '\r'.code || c == '\t'.code
            if (!isSpace) {
                return if (c == '{'.code || c == '['.code) Kind.JSON else Kind.UNKNOWN
            }
            i++
        }
        return Kind.UNKNOWN
    }

    /** 확장자를 믿을 수 있으면 그대로, 아니면 앞부분으로 */
    fun detect(fileName: String?, header: ByteArray?): Kind {
        val byName = fromName(fileName)
        if (byName != Kind.UNKNOWN) return byName
        return fromHeader(header)
    }
}
