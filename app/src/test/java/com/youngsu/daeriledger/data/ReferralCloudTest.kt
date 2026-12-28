package com.youngsu.daeriledger.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * **이달의 추천왕** 서버 통신 (`ReferralCloud`, v1.1.45) — HTTP 길을 가짜 Firestore 로 갈아 끼워 본다.
 * 로그인 토큰 없이(공개 규칙) 문서 get/create/patch 와 runQuery 가 규칙대로 가는지, 409·403 을 어떻게 읽는지 확인한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ReferralCloudTest {

    private val base = "https://firestore.googleapis.com/v1/projects/daeri-ledger-spots/databases/(default)/documents"

    private data class Call(val method: String, val url: String, val token: String?, val body: String?)

    private class FakeHttp : LedgerHttp {
        val calls = ArrayList<Call>()
        var responder: (Call) -> LedgerHttpResponse = { LedgerHttpResponse(404, "{}") }

        override fun call(
            method: String,
            url: String,
            token: String?,
            body: String?,
            contentType: String
        ): LedgerHttpResponse {
            val c = Call(method, url, token, body)
            calls.add(c)
            return responder(c)
        }
    }

    private fun doc(fields: JSONObject, extra: JSONObject.() -> Unit = {}): String =
        JSONObject().apply {
            put("name", "projects/daeri-ledger-spots/databases/(default)/documents/x/y")
            put("fields", fields)
            extra()
        }.toString()

    private fun strField(v: String) = JSONObject().put("stringValue", v)
    private fun tsField(v: String) = JSONObject().put("timestampValue", v)

    // ------------------------------------------------------------ 파싱

    @Test
    fun `이벤트 시각은 필드가 아니라 서버 createTime 을 쓴다`() {
        val doc = JSONObject(doc(JSONObject().apply {
            put("month", strField("2026-12"))
            put("inviterCode", strField("4K8M9P"))
            put("refereeHash", strField("0123456789abcdef0123456789abcdef"))
            // 클라이언트가 보낸 시각은 일부러 다르게
            put("qualifiedAt", tsField("2026-12-01T00:00:00Z"))
        }) {
            put("createTime", "2026-12-28T05:18:09.123456Z")
        })
        val event = ReferralCloud.parseEventDoc(doc)!!
        assertEquals("4K8M9P", event.inviterCode)
        assertEquals("0123456789abcdef0123456789abcdef", event.refereeHash)
        assertEquals("2026-12", event.month)
        assertEquals(java.time.Instant.parse("2026-12-28T05:18:09.123456Z").toEpochMilli(), event.qualifiedAt)
    }

    @Test
    fun `createTime 이 없으면 qualifiedAt 필드를 쓴다`() {
        val doc = JSONObject(doc(JSONObject().apply {
            put("month", strField("2026-12"))
            put("inviterCode", strField("4K8M9P"))
            put("refereeHash", strField("0123456789abcdef0123456789abcdef"))
            put("qualifiedAt", tsField("2026-12-02T03:04:05Z"))
        }))
        val event = ReferralCloud.parseEventDoc(doc)!!
        assertEquals(java.time.Instant.parse("2026-12-02T03:04:05Z").toEpochMilli(), event.qualifiedAt)
    }

    @Test
    fun `runQuery 응답 배열에서 문서만 꺼내 이벤트로 읽는다`() {
        val one = JSONObject(doc(JSONObject().apply {
            put("month", strField("2026-12"))
            put("inviterCode", strField("4K8M9P"))
            put("refereeHash", strField("0123456789abcdef0123456789abcdef"))
            put("qualifiedAt", tsField("2026-12-02T03:04:05Z"))
        }) {
            put("createTime", "2026-12-02T03:04:06Z")
        })
        val response = JSONArray().apply {
            put(JSONObject().put("document", one))
            put(JSONObject().put("readTime", "2026-12-28T05:00:00Z")) // 문서 없는 행은 건너뛴다
        }.toString()
        val events = ReferralCloud.parseEventsResponse(response)
        assertEquals(1, events.size)
        assertEquals("4K8M9P", events[0].inviterCode)
    }

    @Test
    fun `프로필 문서를 읽으면 createdAt 원문을 그대로 들고 있다`() {
        val d = JSONObject(doc(JSONObject().apply {
            put("code", strField("4K8M9P"))
            put("nickname", strField("밤길기사"))
            put("ownerHash", strField("0123456789abcdef0123456789abcdef"))
            put("createdAt", tsField("2026-12-28T05:00:00.500Z"))
            put("updatedAt", tsField("2026-12-28T05:00:00.500Z"))
        }))
        val p = ReferralCloud.parseProfileDoc(d)!!
        assertEquals("4K8M9P", p.code)
        assertEquals("밤길기사", p.nickname)
        assertEquals("2026-12-28T05:00:00.500Z", p.createdAtText)
        assertTrue(p.createdAt > 0)
    }

    @Test
    fun `문서에 code 가 없으면 프로필이 아니다`() {
        val d = JSONObject(doc(JSONObject().put("nickname", strField("밤길기사"))))
        assertNull(ReferralCloud.parseProfileDoc(d))
    }

    // ------------------------------------------------------------ 프로필 ensure

    @Test
    fun `프로필이 없으면 POST 로 만들고 값이 규칙 모양이다`() {
        val http = FakeHttp()
        http.responder = { c ->
            if (c.method == "GET") LedgerHttpResponse(404, "{}") else LedgerHttpResponse(200, "{}")
        }
        val cloud = ReferralCloud("KEY", http)
        val result = cloud.ensureProfile("4K8M9P", "  밤길   기사 ", "0123456789abcdef0123456789abcdef")
        assertEquals(ReferralCloud.EnsureResult.Ok(created = true), result)
        assertEquals(2, http.calls.size)
        val get = http.calls[0]
        val post = http.calls[1]
        assertEquals("GET", get.method)
        assertTrue(get.url.startsWith("$base/referral_profiles/4K8M9P?key=KEY"))
        assertNull("로그인 토큰 없음", get.token)
        assertEquals("POST", post.method)
        assertTrue(post.url.startsWith("$base/referral_profiles?documentId=4K8M9P&key=KEY"))
        val fields = JSONObject(post.body!!).getJSONObject("fields")
        assertEquals("4K8M9P", fields.getJSONObject("code").getString("stringValue"))
        assertEquals("밤길 기사", fields.getJSONObject("nickname").getString("stringValue"))
        assertEquals("0123456789abcdef0123456789abcdef", fields.getJSONObject("ownerHash").getString("stringValue"))
        assertTrue(fields.getJSONObject("createdAt").has("timestampValue"))
        assertTrue(fields.getJSONObject("updatedAt").has("timestampValue"))
    }

    @Test
    fun `내 프로필이 이미 같은 닉네임이면 아무것도 쓰지 않는다`() {
        val http = FakeHttp()
        http.responder = { c ->
            if (c.method == "GET") {
                LedgerHttpResponse(200, doc(JSONObject().apply {
                    put("code", strField("4K8M9P"))
                    put("nickname", strField("밤길기사"))
                    put("ownerHash", strField("0123456789abcdef0123456789abcdef"))
                    put("createdAt", tsField("2026-12-28T05:00:00Z"))
                    put("updatedAt", tsField("2026-12-28T05:00:00Z"))
                }))
            } else LedgerHttpResponse(500, "{}")
        }
        val cloud = ReferralCloud("KEY", http)
        val result = cloud.ensureProfile("4K8M9P", "밤길기사", "0123456789abcdef0123456789abcdef")
        assertEquals(ReferralCloud.EnsureResult.Ok(created = false), result)
        assertEquals(1, http.calls.size)
        assertEquals("GET", http.calls[0].method)
    }

    @Test
    fun `닉네임이 바뀌면 PATCH 로 고치고 createdAt 원문을 그대로 돌려 보낸다`() {
        val http = FakeHttp()
        val created = "2026-12-28T05:00:00.500Z"
        http.responder = { c ->
            if (c.method == "GET") {
                LedgerHttpResponse(200, doc(JSONObject().apply {
                    put("code", strField("4K8M9P"))
                    put("nickname", strField("밤길기사"))
                    put("ownerHash", strField("0123456789abcdef0123456789abcdef"))
                    put("createdAt", tsField(created))
                    put("updatedAt", tsField(created))
                }))
            } else LedgerHttpResponse(200, "{}")
        }
        val cloud = ReferralCloud("KEY", http)
        val result = cloud.ensureProfile("4K8M9P", "새 닉네임", "0123456789abcdef0123456789abcdef")
        assertEquals(ReferralCloud.EnsureResult.Ok(created = false), result)
        val patch = http.calls.last()
        assertEquals("PATCH", patch.method)
        assertTrue(patch.url.startsWith("$base/referral_profiles/4K8M9P?key=KEY"))
        val fields = JSONObject(patch.body!!).getJSONObject("fields")
        assertEquals("새 닉네임", fields.getJSONObject("nickname").getString("stringValue"))
        assertEquals(created, fields.getJSONObject("createdAt").getString("timestampValue"))
    }

    @Test
    fun `같은 코드를 다른 기기가 먼저 썼으면 CodeTaken 이고 덮어쓰지 않는다`() {
        val http = FakeHttp()
        http.responder = { c ->
            if (c.method == "GET") {
                LedgerHttpResponse(200, doc(JSONObject().apply {
                    put("code", strField("4K8M9P"))
                    put("nickname", strField("다른기사"))
                    put("ownerHash", strField("ffffffffffffffffffffffffffffffff"))
                    put("createdAt", tsField("2026-12-28T05:00:00Z"))
                    put("updatedAt", tsField("2026-12-28T05:00:00Z"))
                }))
            } else LedgerHttpResponse(200, "{}")
        }
        val cloud = ReferralCloud("KEY", http)
        val result = cloud.ensureProfile("4K8M9P", "밤길기사", "0123456789abcdef0123456789abcdef")
        assertTrue(result is ReferralCloud.EnsureResult.CodeTaken)
        assertEquals(1, http.calls.size)
    }

    @Test
    fun `프로필 create 가 403 이면 규칙 안내를 담아 돌려준다`() {
        val http = FakeHttp()
        http.responder = { c ->
            if (c.method == "GET") LedgerHttpResponse(404, "{}") else LedgerHttpResponse(403, "{}")
        }
        val cloud = ReferralCloud("KEY", http)
        val result = cloud.ensureProfile("4K8M9P", "밤길기사", "0123456789abcdef0123456789abcdef")
        assertTrue(result is ReferralCloud.EnsureResult.Error)
        val error = result as ReferralCloud.EnsureResult.Error
        assertEquals(403, error.code)
        assertTrue(error.message.isNotBlank())
    }

    @Test
    fun `create 409 는 다시 읽어 내 프로필이면 통과다`() {
        var gets = 0
        val http = FakeHttp()
        http.responder = { c ->
            when {
                c.method == "GET" -> {
                    gets++
                    if (gets == 1) LedgerHttpResponse(404, "{}")
                    else LedgerHttpResponse(200, doc(JSONObject().apply {
                        put("code", strField("4K8M9P"))
                        put("nickname", strField("밤길기사"))
                        put("ownerHash", strField("0123456789abcdef0123456789abcdef"))
                        put("createdAt", tsField("2026-12-28T05:00:00Z"))
                        put("updatedAt", tsField("2026-12-28T05:00:00Z"))
                    }))
                }
                else -> LedgerHttpResponse(409, "{}")
            }
        }
        val cloud = ReferralCloud("KEY", http)
        val result = cloud.ensureProfile("4K8M9P", "밤길기사", "0123456789abcdef0123456789abcdef")
        assertEquals(ReferralCloud.EnsureResult.Ok(created = false), result)
    }

    // ------------------------------------------------------------ 인정 이벤트

    @Test
    fun `인정 이벤트는 기기해시 문서 id 로 만들고 409 는 이미 인정으로 본다`() {
        val hash = "0123456789abcdef0123456789abcdef"
        val http = FakeHttp()
        http.responder = { LedgerHttpResponse(200, "{}") }
        val cloud = ReferralCloud("KEY", http)
        val first = cloud.createEvent("2026-12", "4K8M9P", hash, nowMillis = 1_800_000_000_000L)
        assertEquals(ReferralCloud.SubmitResult.Created, first)
        val post = http.calls[0]
        assertEquals("POST", post.method)
        // 문서 id = 기기 해시 — 달이 바뀌어도 같은 기기는 평생 한 줄만 생긴다
        assertTrue(post.url.startsWith("$base/referral_events?documentId=$hash&key=KEY"))
        assertNull(post.token)
        val fields = JSONObject(post.body!!).getJSONObject("fields")
        assertEquals("2026-12", fields.getJSONObject("month").getString("stringValue"))
        assertEquals("4K8M9P", fields.getJSONObject("inviterCode").getString("stringValue"))
        assertEquals(hash, fields.getJSONObject("refereeHash").getString("stringValue"))
        assertTrue(fields.getJSONObject("qualifiedAt").has("timestampValue"))

        http.responder = { LedgerHttpResponse(409, "{}") }
        assertEquals(ReferralCloud.SubmitResult.AlreadyExists, cloud.createEvent("2026-12", "4K8M9P", hash))
        assertEquals(ReferralCloud.SubmitResult.AlreadyExists, cloud.createEvent("2027-01", "4K8M9P", hash))
    }

    @Test
    fun `인정 이벤트가 403 이면 규칙 거절로 돌려준다`() {
        val http = FakeHttp()
        http.responder = { LedgerHttpResponse(403, "{}") }
        val cloud = ReferralCloud("KEY", http)
        val r = cloud.createEvent("2026-12", "4K8M9P", "0123456789abcdef0123456789abcdef")
        assertTrue(r is ReferralCloud.SubmitResult.Error)
        assertEquals(403, (r as ReferralCloud.SubmitResult.Error).code)
    }

    @Test
    fun `runQuery 는 그 달 이벤트만 달라고 보낸다`() {
        val http = FakeHttp()
        val body = JSONArray().put(JSONObject().put("document", JSONObject(doc(JSONObject().apply {
            put("month", strField("2026-12"))
            put("inviterCode", strField("4K8M9P"))
            put("refereeHash", strField("0123456789abcdef0123456789abcdef"))
            put("qualifiedAt", tsField("2026-12-02T03:04:05Z"))
        }) {
            put("createTime", "2026-12-02T03:04:05Z")
        }))).toString()
        http.responder = { LedgerHttpResponse(200, body) }
        val cloud = ReferralCloud("KEY", http)
        val events = cloud.fetchEvents("2026-12")
        assertEquals(1, events.size)
        val call = http.calls[0]
        assertEquals("POST", call.method)
        assertTrue(call.url.startsWith("$base:runQuery?key=KEY"))
        val q = JSONObject(call.body!!).getJSONObject("structuredQuery")
        assertEquals("referral_events", q.getJSONArray("from").getJSONObject(0).getString("collectionId"))
        val f = q.getJSONObject("where").getJSONObject("fieldFilter")
        assertEquals("month", f.getJSONObject("field").getString("fieldPath"))
        assertEquals("EQUAL", f.getString("op"))
        assertEquals("2026-12", f.getJSONObject("value").getString("stringValue"))
        assertEquals(ReferralCloud.FETCH_LIMIT, q.getInt("limit"))
    }

    @Test
    fun `순위표 조회가 실패하면 예외를 던진다`() {
        val http = FakeHttp()
        http.responder = { LedgerHttpResponse(403, "{}") }
        val cloud = ReferralCloud("KEY", http)
        var threw = false
        try {
            cloud.fetchEvents("2026-12")
        } catch (e: LedgerCloudException) {
            threw = true
            assertEquals(403, e.code)
        }
        assertTrue(threw)
    }

    @Test
    fun `프로필이 없으면 null 이다`() {
        val http = FakeHttp()
        http.responder = { LedgerHttpResponse(404, "{}") }
        val cloud = ReferralCloud("KEY", http)
        assertNull(cloud.getProfile("4K8M9P"))
    }

    @Test
    fun `키가 비면 enabled 가 false 다`() {
        val cloud = ReferralCloud("", FakeHttp())
        assertFalse(cloud.enabled)
        assertTrue(ReferralCloud("KEY", FakeHttp()).enabled)
        assertNotNull(ReferralCloud.eventDocId("0123456789abcdef0123456789abcdef"))
        assertEquals("0123456789abcdef0123456789abcdef", ReferralCloud.eventDocId("0123456789abcdef0123456789abcdef"))
    }
}
