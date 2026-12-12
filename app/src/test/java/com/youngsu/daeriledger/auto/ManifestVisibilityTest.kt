package com.youngsu.daeriledger.auto

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * **v1.1.4 — `QUERY_ALL_PACKAGES` 없이도 대리 앱을 볼 수 있는지** 매니페스트로 확인한다.
 *
 * Google Play 는 "설치된 앱 전체 조회"(`QUERY_ALL_PACKAGES`)를 앱의 핵심 기능이 모든 앱을 찾는
 * 경우에만 허용한다. 대리장부는 대리 콜 앱과 운전 중에 쓰는 앱만 알면 되므로 권한을 없애고
 * `AndroidManifest.xml` 의 `<queries>` 에 패키지를 하나씩 적었다.
 *
 * 시스템은 `<queries>` 에 적은 앱만 `getInstalledApplications()`·`getLaunchIntentForPackage()`·
 * `getApplicationIcon()` 결과에 넣어 준다. 그래서 아래 두 가지가 어긋나면
 *   - 앱 고르기(스티커) 화면에서 그 앱이 사라지고
 *   - 스티커 아이콘·이름을 읽지 못한다.
 * 이 검사는 코드가 아는 대리 앱([CallPrograms.KNOWN])이 모두 매니페스트에 선언돼 있는지,
 * 그리고 전체 조회 권한이 다시 들어오지 않았는지 확인한다.
 */
class ManifestVisibilityTest {

    private val manifest: String by lazy {
        // 단위 테스트의 작업 폴더는 모듈 폴더(app) 다
        File("src/main/AndroidManifest.xml").readText()
    }

    /** `<queries>` 안에서만 `<package android:name="…" />` 를 모은다 (uses-permission 등과 섞이지 않게) */
    private fun declaredPackages(): Set<String> {
        val queries = Regex("""<queries>(.*?)</queries>""", RegexOption.DOT_MATCHES_ALL)
            .find(manifest)?.groupValues?.get(1) ?: return emptySet()
        return Regex("""<package\s+android:name="([^"]+)"""")
            .findAll(queries)
            .map { it.groupValues[1] }
            .toSet()
    }

    @Test
    fun `설치된 앱 전체 조회 권한이 없다`() {
        // 주석에 이름이 남아 있는 것은 괜찮지만, 실제 권한 선언은 없어야 한다
        assertFalse(
            "QUERY_ALL_PACKAGES 는 Play 정책상 쓸 수 없다 — <queries> 로 좁혀야 한다",
            manifest.contains("<uses-permission android:name=\"android.permission.QUERY_ALL_PACKAGES\"")
        )
        assertFalse(
            "QUERY_ALL_PACKAGES 선언이 남아 있다",
            Regex("""uses-permission[^>]*QUERY_ALL_PACKAGES""").containsMatchIn(manifest)
        )
    }

    @Test
    fun `코드가 아는 대리 앱은 모두 queries 에 선언돼 있다`() {
        val declared = declaredPackages()
        val missing = CallPrograms.KNOWN.map { it.packageName }.filterNot { it in declared }
        assertTrue(
            "매니페스트 <queries> 에 빠진 대리 앱: $missing",
            missing.isEmpty()
        )
    }

    @Test
    fun `운전 중에 스티커로 띄우는 일반 앱도 선언돼 있다`() {
        val declared = declaredPackages()
        // 대리장부가 이미 알고 있는 내비·지도·카톡 — 스티커 목록에 남아야 한다
        listOf(
            "com.skt.tmap.ku",
            "com.locnall.KimGiSa",
            "com.nhn.android.nmap",
            "com.google.android.apps.maps",
            "com.kakao.talk"
        ).forEach { pkg ->
            assertTrue("매니페스트 <queries> 에 $pkg 가 없다", pkg in declared)
        }
    }

    @Test
    fun `queries 목록은 중복 없이 짧게 유지한다`() {
        val queries = Regex("""<queries>(.*?)</queries>""", RegexOption.DOT_MATCHES_ALL)
            .find(manifest)?.groupValues?.get(1).orEmpty()
        val names = Regex("""<package\s+android:name="([^"]+)"""")
            .findAll(queries)
            .map { it.groupValues[1] }
            .toList()
        val duplicates = names.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        assertTrue("중복 선언: $duplicates", duplicates.isEmpty())
        // 전체 조회로 되돌아가지 않게 목록이 과하게 커지면 알린다 (지금 40여 개)
        assertTrue("queries 가 너무 많다 (${names.size}개) — 꼭 쓰는 앱만 남긴다", names.size <= 60)
    }
}
