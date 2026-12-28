package com.youngsu.daeriledger.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.android.vending.installreferrer.api.IInstallReferrerService

/**
 * Google Play **설치 리퍼러**(install referrer) 읽기 (v1.1.45) — 외부 SDK 없이 Play 스토어의 공식 AIDL 서비스에
 * 직접 붙는다. 초대 링크(`...&referrer=ref%3D4K8M9P`)로 설치하면 Play 가 이 문자열을 앱에 넘겨준다.
 *
 * - 첫 실행 때 한 번만 부른다([ReferralManager.checkInstallReferrer]).
 * - 에뮬레이터 · APK 직접 설치 · Play 스토어가 없는 기기에서는 서비스가 없어 [Result.Unavailable] 로 조용히 끝난다.
 * - 응답이 [TIMEOUT_MS] 안에 없으면 [Result.Timeout] — 다음 실행에 다시 해 본다.
 * - 어떤 경우에도 예외를 밖으로 던지지 않는다 (앱 실행을 막지 않는다).
 */
object InstallReferrer {

    const val ACTION = "com.google.android.finsky.BIND_GET_INSTALL_REFERRER_SERVICE"
    const val PLAY_STORE_PACKAGE = "com.android.vending"
    private const val KEY_PACKAGE_NAME = "package_name"
    private const val KEY_REFERRER = "install_referrer"
    const val TIMEOUT_MS = 5_000L

    sealed class Result {
        /** 리퍼러를 받았다 — 문자열은 비어 있을 수 있다 (Play 설치지만 초대 링크가 아닌 경우) */
        data class Received(val referrer: String) : Result()

        /** 이 기기에서는 Play 설치 리퍼러 서비스를 쓸 수 없다 (에뮬레이터 · 직접 설치 · 구형 기기) */
        object Unavailable : Result()

        /** 시간 안에 응답이 없었다 — 다음 실행에 다시 해 본다 */
        object Timeout : Result()
    }

    fun read(context: Context, onDone: (Result) -> Unit) {
        val app = context.applicationContext
        val main = Handler(Looper.getMainLooper())
        var finished = false
        val finish: (Result) -> Unit = { result ->
            if (!finished) {
                finished = true
                main.post { onDone(result) }
            }
        }
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val result = try {
                    val service = IInstallReferrerService.Stub.asInterface(binder)
                    val args = Bundle().apply { putString(KEY_PACKAGE_NAME, app.packageName) }
                    val response = service?.getInstallReferrer(args)
                    val text = response?.getString(KEY_REFERRER).orEmpty()
                    Result.Received(text)
                } catch (e: Exception) {
                    // 서비스가 죽었거나 응답 형식이 다르면 조용히 건너뛴다
                    Result.Unavailable
                } finally {
                    runCatching { app.unbindService(this) }
                }
                finish(result)
            }

            override fun onServiceDisconnected(name: ComponentName?) {}

            override fun onBindingDied(name: ComponentName?) {
                finish(Result.Unavailable)
            }

            override fun onNullBinding(name: ComponentName?) {
                finish(Result.Unavailable)
            }
        }
        val intent = Intent(ACTION).setPackage(PLAY_STORE_PACKAGE)
        val bound = try {
            app.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        } catch (e: Exception) {
            false
        }
        if (!bound) {
            finish(Result.Unavailable)
            return
        }
        main.postDelayed({
            if (!finished) {
                runCatching { app.unbindService(connection) }
                finish(Result.Timeout)
            }
        }, TIMEOUT_MS)
    }
}
