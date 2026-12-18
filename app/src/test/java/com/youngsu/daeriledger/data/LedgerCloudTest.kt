package com.youngsu.daeriledger.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.URLDecoder
import java.util.Random

/**
 * **투폰·쓰리폰 묶기** 서버 통신 (`LedgerCloud`, v1.1.30) — HTTP 길만 가짜 Firestore 서버로 갈아 끼워 본다.
 *
 * 가짜 서버는 `docs/firestore-rules-v1.1.26.rules` 의 규칙을 그대로 흉내 낸다:
 *  - `pair_codes/{code}` `allow get` 은 `resource.data.expiresAt` 을 보므로 **없는 문서 GET 은 404 가 아니라 403**
 *  - `pair_codes` `allow create` 는 구성원만, `allow update` 는 `resource.data.uid == 내 uid` 일 때만
 *
 * v1.1.26 버그: `createPairCode` 가 쓰기 전에 `GET pair_codes/{code}` 로 비었는지 봤고, 그 403 을
 * "남이 쓰는 코드"로 오해해 8번 다 건너뛰고 실패했다 → 이제는 사전 GET 없이 바로 PATCH 로 만든다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LedgerCloudTest {

    private lateinit var store: LedgerSyncStore

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        store = LedgerSyncStore(context)
        store.clearAllForTest()
    }

    // ------------------------------------------------------------ 가짜 Firestore (규칙 포함)

    private class FakeFirestore : LedgerHttp {
        val docs = HashMap<String, JSONObject>()   // "pair_codes/123456" → fields JSONObject
        val calls = ArrayList<String>()
        val tokens = HashMap<String, String>()     // token → Firebase uid
        var now: Long = 1_800_000_000_000L
        var identitySignUp: JSONObject? = null

        override fun call(
            method: String,
            url: String,
            token: String?,
            body: String?,
            contentType: String
        ): LedgerHttpResponse {
            if (url.contains("identitytoolkit.googleapis.com") && url.contains("accounts:signUp")) {
                calls.add("POST signUp")
                val res = identitySignUp ?: return err(400, "INVALID")
                return LedgerHttpResponse(200, res.toString())
            }
            if (url.contains("/documents:commit")) {
                calls.add("POST :commit")
                return LedgerHttpResponse(200, "{}")
            }
            val path = url.substringAfter("/documents/").substringBefore("?")
            calls.add("$method $path")
            val uid = tokens[token.orEmpty()].orEmpty()
            val masks = url.substringAfter("?", "").split("&")
                .filter { it.startsWith("updateMask.fieldPaths=") }
                .map { URLDecoder.decode(it.removePrefix("updateMask.fieldPaths="), "UTF-8") }
            val existing = docs[path]
            val bodyFields = if (body.isNullOrBlank()) JSONObject() else
                JSONObject(body).optJSONObject("fields") ?: JSONObject()
            return when (method) {
                "GET" -> get(path, uid, existing)
                "PATCH" -> patch(path, uid, existing, masks, bodyFields)
                else -> err(404, "NOT_FOUND")
            }
        }

        private fun get(path: String, uid: String, existing: JSONObject?): LedgerHttpResponse = when {
            path.startsWith("pair_codes/") -> {
                val code = path.substringAfter("pair_codes/")
                val ok = uid.isNotBlank() && code.matches(Regex("^[0-9]{6}$")) && existing != null &&
                    longField(existing, "expiresAt") > now
                // 없는 문서·만료·형식 오류는 모두 규칙 평가가 실패해 403 이다 (404 가 아니다)
                if (ok) okDoc(existing!!) else err(403, "PERMISSION_DENIED")
            }
            path.startsWith("ledger_members/") -> {
                val target = path.substringAfter("ledger_members/")
                if (uid.isNotBlank() && uid == target && existing != null) okDoc(existing) else err(403, "PERMISSION_DENIED")
            }
            path.startsWith("ledger_groups/") -> {
                if (uid.isNotBlank() && existing != null && boolMapKeys(existing, "memberUids").contains(uid)) okDoc(existing)
                else err(403, "PERMISSION_DENIED")
            }
            else -> err(404, "NOT_FOUND")
        }

        private fun patch(
            path: String,
            uid: String,
            existing: JSONObject?,
            masks: List<String>,
            bodyFields: JSONObject
        ): LedgerHttpResponse {
            // updateMask: 마스크에 있고 본문에 없는 칸은 지워진다
            val result = JSONObject((existing ?: JSONObject()).toString())
            for (mask in masks) {
                val value = bodyValue(bodyFields, mask)
                if (value == null) removePath(result, mask) else setPath(result, mask, value)
            }
            val allowed = when {
                path.startsWith("pair_codes/") -> {
                    val code = path.substringAfter("pair_codes/")
                    if (existing == null) {
                        // allow create
                        uid.isNotBlank() && code.matches(Regex("^[0-9]{6}$")) &&
                            result.has("groupId") && result.has("uid") && result.has("deviceId") &&
                            result.has("createdAt") && result.has("expiresAt") &&
                            strField(result, "uid") == uid &&
                            longField(result, "expiresAt") > now &&
                            longField(result, "expiresAt") <= now + 900_000L &&
                            boolMapKeys(docs["ledger_groups/${strField(result, "groupId")}"], "memberUids").contains(uid)
                    } else {
                        // allow update: resource.data.uid == request.auth.uid
                        uid.isNotBlank() && strField(existing, "uid") == uid
                    }
                }
                path.startsWith("ledger_members/") -> {
                    val target = path.substringAfter("ledger_members/")
                    uid.isNotBlank() && uid == target && result.has("groupId") && result.has("updatedAt")
                }
                path.startsWith("ledger_groups/") -> canUpdateGroup(uid, existing, result)
                else -> false
            }
            if (!allowed) return err(403, "PERMISSION_DENIED")
            docs[path] = result
            return okDoc(result)
        }

        private fun canUpdateGroup(uid: String, existing: JSONObject?, result: JSONObject): Boolean {
            if (uid.isBlank() || existing == null) return false
            val ownerSame = strField(result, "ownerUid") == strField(existing, "ownerUid")
            val createdSame = longField(result, "createdAt") == longField(existing, "createdAt")
            if (!ownerSame || !createdSame) return false
            val oldMembers = boolMapKeys(existing, "memberUids")
            val newMembers = boolMapKeys(result, "memberUids")
            val oldDevices = mapFields(existing, "devices")?.keys()?.asSequence()?.toSet() ?: emptySet()
            val newDevices = mapFields(result, "devices")?.keys()?.asSequence()?.toSet() ?: emptySet()
            val devicesOk = newDevices.size <= 3
            // 구성원 갱신 — 이미 구성원
            if (uid in oldMembers) return devicesOk && newMembers.size <= 6
            // 새 기기 합류 — 이번에 나 하나만 구성원·기기로 더해졌을 때, 빈 자리가 있을 때
            return devicesOk && oldDevices.size < 3 &&
                uid in newMembers &&
                (newMembers - oldMembers) == setOf(uid) &&
                oldMembers.all { it in newMembers } &&
                (newDevices - oldDevices).size == 1 &&
                oldDevices.all { it in newDevices }
        }

        private fun okDoc(fields: JSONObject) =
            LedgerHttpResponse(200, JSONObject().put("name", "doc").put("fields", fields).toString())

        private fun err(code: Int, message: String) =
            LedgerHttpResponse(code, JSONObject().put("error", JSONObject().put("message", message)).toString())

        /** 본문 fields 에서 마스크 경로("devices.d1.uid")가 가리키는 필드 값({"stringValue":...}) */
        private fun bodyValue(fields: JSONObject, path: String): JSONObject? {
            val parts = path.split(".")
            var cur = fields
            for (i in 0 until parts.size - 1) {
                cur = cur.optJSONObject(parts[i])?.optJSONObject("mapValue")?.optJSONObject("fields") ?: return null
            }
            return cur.optJSONObject(parts.last())
        }

        private fun setPath(fields: JSONObject, path: String, value: JSONObject) {
            val parts = path.split(".")
            var cur = fields
            for (i in 0 until parts.size - 1) {
                val name = parts[i]
                var inner = cur.optJSONObject(name)?.optJSONObject("mapValue")?.optJSONObject("fields")
                if (inner == null) {
                    inner = JSONObject()
                    cur.put(name, JSONObject().put("mapValue", JSONObject().put("fields", inner)))
                }
                cur = inner
            }
            cur.put(parts.last(), value)
        }

        private fun removePath(fields: JSONObject, path: String) {
            val parts = path.split(".")
            var cur = fields
            for (i in 0 until parts.size - 1) {
                cur = cur.optJSONObject(parts[i])?.optJSONObject("mapValue")?.optJSONObject("fields") ?: return
            }
            cur.remove(parts.last())
        }

        fun wrap(fields: JSONObject): JSONObject = JSONObject().put("mapValue", JSONObject().put("fields", fields))
    }
    companion object {
        private fun strField(fields: JSONObject?, key: String): String =
            fields?.optJSONObject(key)?.optString("stringValue").orEmpty()

        private fun longField(fields: JSONObject?, key: String): Long =
            fields?.optJSONObject(key)?.optString("integerValue")?.toLongOrNull() ?: -1L

        private fun mapFields(fields: JSONObject?, key: String): JSONObject? =
            fields?.optJSONObject(key)?.optJSONObject("mapValue")?.optJSONObject("fields")

        private fun boolMapKeys(fields: JSONObject?, key: String): Set<String> {
            val m = mapFields(fields, key) ?: return emptySet()
            val out = HashSet<String>()
            val it = m.keys()
            while (it.hasNext()) {
                val k = it.next()
                if (m.optJSONObject(k)?.optBoolean("booleanValue", false) == true) out.add(k)
            }
            return out
        }

        private fun str(v: String): JSONObject = JSONObject().put("stringValue", v)
        private fun num(v: Long): JSONObject = JSONObject().put("integerValue", v.toString())
        private fun bool(v: Boolean): JSONObject = JSONObject().put("booleanValue", v)

        /** 기기 칸 하나의 fields — Firestore 의 devices.<deviceId>.mapValue.fields 모양 */
        private fun deviceFields(uid: String, model: String = "SM-S936N", googleUid: String = ""): JSONObject =
            JSONObject().apply {
                put("uid", str(uid))
                put("model", str(model))
                put("joinedAt", num(1_000L))
                put("lastSyncAt", num(1_000L))
                put("googleUid", str(googleUid))
            }

        /** 일지 문서를 가짜 서버에 심는다 — devices 는 (deviceId to fields) 목록 */
        private fun seedGroup(
            fake: FakeFirestore,
            gid: String,
            ownerUid: String,
            devices: List<Pair<String, JSONObject>>,
            memberUids: List<String>? = null
        ) {
            val members = memberUids ?: devices.flatMap {
                listOf(strField(it.second, "uid"), strField(it.second, "googleUid"))
            }.filter { it.isNotBlank() }.distinct()
            val deviceFieldMap = JSONObject()
            devices.forEach { (id, fields) ->
                deviceFieldMap.put(id, JSONObject().put("mapValue", JSONObject().put("fields", fields)))
            }
            val memberFieldMap = JSONObject()
            members.forEach { memberFieldMap.put(it, bool(true)) }
            fake.docs["ledger_groups/$gid"] = JSONObject().apply {
                put("ownerUid", str(ownerUid))
                put("createdAt", num(1_000L))
                put("updatedAt", num(1_000L))
                put("memberUids", JSONObject().put("mapValue", JSONObject().put("fields", memberFieldMap)))
                put("devices", JSONObject().put("mapValue", JSONObject().put("fields", deviceFieldMap)))
            }
        }

        private fun seedPairCode(fake: FakeFirestore, code: String, ownerUid: String, groupId: String) {
            fake.docs["pair_codes/$code"] = JSONObject().apply {
                put("groupId", str(groupId))
                put("uid", str(ownerUid))
                put("deviceId", str("dx"))
                put("createdAt", num(fake.now - 1_000))
                put("expiresAt", num(fake.now + 300_000))
            }
        }
    }

    // ------------------------------------------------------------ 6자리 코드 만들기 (v1.1.30)

    @Test
    fun `없는 6자리 코드는 사전 GET 403 없이 바로 PATCH 로 만들어지고 다른 폰이 읽을 수 있다`() {
        val fake = FakeFirestore()
        fake.tokens["tok-owner"] = "uidOwner"
        fake.tokens["tok-other"] = "uidOther"
        seedGroup(fake, "g-group1", "uidOwner", listOf("d1" to deviceFields("uidOwner")))
        val cloud = LedgerCloud(store, fake)
        val now = fake.now

        val expected = LedgerSync.newPairCode(Random(42))
        val code = cloud.createPairCode("tok-owner", "g-group1", "uidOwner", "d1", now, Random(42))

        assertEquals(expected, code)
        // 예전 버그: 쓰기 전에 `GET pair_codes/{code}` → 없는 문서는 규칙이 403 → "이미 있는 코드"로 오해 → 8번 모두 건너뛰고 실패.
        // 이제는 GET 한 번도 없이 첫 코드 PATCH 로 끝난다.
        assertEquals(listOf("PATCH pair_codes/$code"), fake.calls)
        assertEquals("g-group1", strField(fake.docs["pair_codes/$code"], "groupId"))
        assertEquals("uidOwner", strField(fake.docs["pair_codes/$code"], "uid"))
        assertEquals(now + LedgerSync.PAIR_CODE_TTL_MS, longField(fake.docs["pair_codes/$code"], "expiresAt"))
        assertEquals(now, longField(fake.docs["pair_codes/$code"], "createdAt"))

        // 다른 로그인 사용자도 유효한 코드는 읽을 수 있다 (규칙 allow get)
        val doc = cloud.readPairCode("tok-other", code)
        assertNotNull(doc)
        assertEquals("g-group1", doc!!.groupId)
        assertEquals(now + LedgerSync.PAIR_CODE_TTL_MS, doc.expiresAt)

        // 없는 코드를 읽으면 규칙이 403 을 주므로 null 로 돌아온다
        assertNull(cloud.readPairCode("tok-other", "000000".takeIf { it != code } ?: "999999"))
    }

    @Test
    fun `남이 쓰는 코드가 뽑히면 403 이라 다음 랜덤 코드로 다시 만들고 남의 코드는 건드리지 않는다`() {
        val fake = FakeFirestore()
        fake.tokens["tok-owner"] = "uidOwner"
        seedGroup(fake, "g-group1", "uidOwner", listOf("d1" to deviceFields("uidOwner")))
        val seq = Random(7)
        val taken = LedgerSync.newPairCode(seq)
        val free = LedgerSync.newPairCode(seq)
        seedPairCode(fake, taken, ownerUid = "uidOther", groupId = "g-other")
        val cloud = LedgerCloud(store, fake)

        val code = cloud.createPairCode("tok-owner", "g-group1", "uidOwner", "d1", fake.now, Random(7))

        assertEquals(free, code)
        assertFalse(taken == code)
        // 두 번 다 PATCH 만 했다 — GET 은 없다
        assertEquals(listOf("PATCH pair_codes/$taken", "PATCH pair_codes/$code"), fake.calls)
        // 남의 코드는 그대로 남아 있다
        assertEquals("uidOther", strField(fake.docs["pair_codes/$taken"], "uid"))
        assertEquals("g-other", strField(fake.docs["pair_codes/$taken"], "groupId"))
        // 새로 만든 코드는 내 것이다
        assertEquals("g-group1", strField(fake.docs["pair_codes/$code"], "groupId"))
        assertEquals("uidOwner", strField(fake.docs["pair_codes/$code"], "uid"))
    }

    @Test
    fun `여덟 번 모두 남의 코드면 403 으로 실패한다`() {
        val fake = FakeFirestore()
        fake.tokens["tok-owner"] = "uidOwner"
        seedGroup(fake, "g-group1", "uidOwner", listOf("d1" to deviceFields("uidOwner")))
        val seq = Random(11)
        repeat(8) {
            val c = LedgerSync.newPairCode(seq)
            if (!fake.docs.containsKey("pair_codes/$c")) seedPairCode(fake, c, "uidOther", "g-other")
        }
        val cloud = LedgerCloud(store, fake)

        val e = runCatching {
            cloud.createPairCode("tok-owner", "g-group1", "uidOwner", "d1", fake.now, Random(11))
        }.exceptionOrNull()

        assertTrue(e is LedgerCloudException)
        assertEquals(403, (e as LedgerCloudException).code)
        assertEquals(8, fake.calls.size)
        assertTrue(fake.calls.all { it.startsWith("PATCH pair_codes/") })
    }

    @Test
    fun `일지 구성원이 아니면 코드를 만들 때 규칙의 create 에 막혀 403 이다`() {
        val fake = FakeFirestore()
        fake.tokens["tok-owner"] = "uidOwner"
        seedGroup(fake, "g-group1", "uidOwner", listOf("d1" to deviceFields("uidOwner")))
        val cloud = LedgerCloud(store, fake)

        val e = runCatching {
            cloud.createPairCode("tok-owner", "g-group1", "uidOwner", "d1", fake.now).let { }
            // 다른 일지 id 로 시도 — 구성원이 아니므로 create 규칙의 groupDoc(memberUids) 검사에서 막힌다
            cloud.createPairCode("tok-owner", "g-not-mine", "uidOwner", "d1", fake.now)
        }.exceptionOrNull()

        assertTrue(e is LedgerCloudException)
        assertEquals(403, (e as LedgerCloudException).code)
    }

    // ------------------------------------------------------------ 같은 구글 계정 합류 · 로그아웃

    @Test
    fun `일지에 적어 둔 내 일지 id 를 읽고 없으면 null 이다`() {
        val fake = FakeFirestore()
        fake.tokens["tok-google"] = "uidGoogle"
        val cloud = LedgerCloud(store, fake)

        // 없는 문서(규칙이 403)는 null
        assertNull(cloud.readMemberGroupId("uidGoogle", "tok-google"))
        assertNull(cloud.readMemberGroupId("uidOther", "tok-google"))

        cloud.writeMemberGroupId("uidGoogle", "tok-google", "g-group1", fake.now)
        assertEquals("g-group1", cloud.readMemberGroupId("uidGoogle", "tok-google"))
    }

    @Test
    fun `같은 구글 계정의 두 번째 폰은 이미 구성원이라 바로 일지에 합류한다`() {
        val fake = FakeFirestore()
        fake.tokens["tok-google"] = "uidGoogle"
        seedGroup(fake, "g-group1", "uidGoogle", listOf("d1" to deviceFields("uidGoogle", googleUid = "uidGoogle")))
        val cloud = LedgerCloud(store, fake)
        cloud.writeMemberGroupId("uidGoogle", "tok-google", "g-group1", fake.now)

        val savedGroup = cloud.readMemberGroupId("uidGoogle", "tok-google")
        assertEquals("g-group1", savedGroup)

        // 두 번째 폰 — 같은 구글 계정이라 auth uid 가 이미 memberUids 에 있다
        cloud.joinGroup("tok-google", "uidGoogle", "g-group1", "d2", "SM-G991N", fake.now, "uidGoogle")

        val group = cloud.readGroup("tok-google", "g-group1")
        assertEquals(listOf("d1", "d2"), group.devices.map { it.deviceId })
        assertEquals("SM-G991N", group.devices.first { it.deviceId == "d2" }.model)
        assertEquals(setOf("uidGoogle"), group.memberUids.toSet())
    }

    @Test
    fun `구글 로그아웃은 기기 uid 를 익명으로 바꾸고 다른 폰이 안 쓰면 옛 구글 uid 를 구성원에서 뺀다`() {
        val fake = FakeFirestore()
        fake.tokens["tok-google"] = "uidGoogle"
        fake.tokens["tok-anon"] = "uidAnon"
        seedGroup(fake, "g-group1", "uidGoogle", listOf("d1" to deviceFields("uidGoogle", googleUid = "uidGoogle")))
        val cloud = LedgerCloud(store, fake)

        cloud.switchDeviceToAnonymous(
            token = "tok-google", groupId = "g-group1", deviceId = "d1",
            newUid = "uidAnon", oldGoogleUid = "uidGoogle", removeOldGoogle = true, now = fake.now
        )

        // 새 익명 세션으로 일지를 읽을 수 있고, 이 기기 칸은 익명으로 바뀌었다
        val group = cloud.readGroup("tok-anon", "g-group1")
        assertEquals(listOf("d1"), group.devices.map { it.deviceId })
        assertEquals("uidAnon", group.devices[0].uid)
        assertEquals("", group.devices[0].googleUid)
        assertEquals(setOf("uidAnon"), group.memberUids.toSet())
        // 옛 구글 uid 는 더 이상 구성원이 아니다
        val e = runCatching { cloud.readGroup("tok-google", "g-group1") }.exceptionOrNull()
        assertTrue(e is LedgerCloudException && e.code == 403)
    }

    @Test
    fun `다른 폰도 같은 구글 계정을 쓰면 옛 구글 uid 를 구성원에 남긴다`() {
        val fake = FakeFirestore()
        fake.tokens["tok-google"] = "uidGoogle"
        fake.tokens["tok-anonB"] = "uidAnonB"
        seedGroup(
            fake, "g-group1", "uidGoogle",
            listOf(
                "d1" to deviceFields("uidAnonA", googleUid = "uidGoogle"),
                "d2" to deviceFields("uidGoogle", googleUid = "uidGoogle")
            )
        )
        val cloud = LedgerCloud(store, fake)

        cloud.switchDeviceToAnonymous(
            token = "tok-google", groupId = "g-group1", deviceId = "d2",
            newUid = "uidAnonB", oldGoogleUid = "uidGoogle", removeOldGoogle = false, now = fake.now
        )

        // 1번 폰은 같은 구글 계정(uidGoogle)으로 계속 구성원이다
        val viaGoogle = cloud.readGroup("tok-google", "g-group1")
        assertEquals(listOf("d1", "d2"), viaGoogle.devices.map { it.deviceId })
        assertEquals(setOf("uidAnonA", "uidGoogle", "uidAnonB"), viaGoogle.memberUids.toSet())
        assertEquals("uidAnonB", viaGoogle.devices.first { it.deviceId == "d2" }.uid)
        assertEquals("", viaGoogle.devices.first { it.deviceId == "d2" }.googleUid)
        // 로그아웃한 폰의 새 익명 세션도 구성원이다
        assertEquals("uidAnonB", cloud.readGroup("tok-anonB", "g-group1").devices.first { it.deviceId == "d2" }.uid)
    }

    @Test
    fun `새 익명 세션 만들기는 세션을 저장하지 않는다`() {
        val fake = FakeFirestore()
        fake.identitySignUp = JSONObject().apply {
            put("idToken", "anonTok")
            put("refreshToken", "anonRef")
            put("localId", "uidAnon")
            put("expiresIn", "3600")
        }
        val cloud = LedgerCloud(store, fake)

        val id = cloud.createAnonymousIdentity()

        assertEquals("uidAnon", id.uid)
        assertEquals("anonTok", id.idToken)
        assertEquals("anonRef", id.refreshToken)
        assertEquals(listOf("POST signUp"), fake.calls)
        // 저장은 부르는 쪽이 서버를 다 고친 뒤에 한다
        assertEquals("", store.uid)
        assertEquals("", store.idToken)
    }
}
