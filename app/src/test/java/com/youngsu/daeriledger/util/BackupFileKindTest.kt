package com.youngsu.daeriledger.util

import org.junit.Assert.assertEquals
import org.junit.Test

/** 백업 파일 형식 가르기 — 확장자와 앞부분 바이트 (v1.0.51) */
class BackupFileKindTest {

    @Test
    fun `확장자로 JSON 과 타 앱 백업을 가른다`() {
        assertEquals(BackupFileKind.Kind.JSON, BackupFileKind.ofName("daeri-ledger-backup-2026-12-03.json"))
        assertEquals(BackupFileKind.Kind.JSON, BackupFileKind.ofName("  BACKUP.JSON "))
        assertEquals(BackupFileKind.Kind.OTHER, BackupFileKind.ofName("dcb_teras.zip"))
        assertEquals(BackupFileKind.Kind.OTHER, BackupFileKind.ofName("dcb_teras.db"))
        assertEquals(BackupFileKind.Kind.OTHER, BackupFileKind.ofName("dcb_teras.sqlite3"))
        // Google Drive 는 확장자를 모를 때가 있다
        assertEquals(BackupFileKind.Kind.UNKNOWN, BackupFileKind.ofName("backup"))
        assertEquals(BackupFileKind.Kind.UNKNOWN, BackupFileKind.ofName(null))
        assertEquals(BackupFileKind.Kind.UNKNOWN, BackupFileKind.ofName(""))
    }

    @Test
    fun `이름을 모르면 앞부분 바이트로 가른다`() {
        assertEquals(BackupFileKind.Kind.OTHER, BackupFileKind.ofHeader("PK\u0003\u0004".toByteArray(Charsets.ISO_8859_1)))
        assertEquals(
            BackupFileKind.Kind.OTHER,
            BackupFileKind.ofHeader("SQLite format 3\u0000".toByteArray(Charsets.ISO_8859_1))
        )
        assertEquals(BackupFileKind.Kind.JSON, BackupFileKind.ofHeader("{\"rides\":[]}".toByteArray()))
        assertEquals(BackupFileKind.Kind.JSON, BackupFileKind.ofHeader("\n  [{\"a\":1}]".toByteArray()))
        assertEquals(BackupFileKind.Kind.UNKNOWN, BackupFileKind.ofHeader("hello".toByteArray()))
        assertEquals(BackupFileKind.Kind.UNKNOWN, BackupFileKind.ofHeader(null))
    }

    @Test
    fun `이름이 있으면 바이트를 보지 않는다`() {
        // Google Drive 가 `.zip` 인데 앞부분이 다르게 와도 이름을 믿는다
        assertEquals(BackupFileKind.Kind.OTHER, BackupFileKind.ofName("dcb_teras.zip"))
        assertEquals(BackupFileKind.Kind.JSON, BackupFileKind.ofName("x.json"))
    }
}
