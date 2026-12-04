package com.youngsu.daeriledger.review

import android.app.Activity
import android.util.Log
import com.google.android.play.core.review.ReviewManagerFactory
import com.youngsu.daeriledger.data.ReviewGate
import com.youngsu.daeriledger.settings.AppSettings

/**
 * Google Play 인앱 리뷰 — 운행 기록을 `ReviewGate.MILESTONE`건 넘겨 저장한 순간 딱 한 번 조용히 묻는다.
 *
 * Play 스토어가 없는 환경(에뮬레이터·테스트)이거나 리뷰 흐름이 실패하면
 * 아무 일도 없던 것처럼 넘어간다. 리뷰 흐름이 끝나면 `onDone` 을 부른다 —
 * 저장하고 화면을 닫는 흐름이 리뷰 창 뒤에서 끊기지 않게 하기 위해서다.
 */
object ReviewPrompt {

    private const val TAG = "DaeriLedgerReview"

    /**
     * @param rideCount 이번 저장까지 끝난 뒤의 총 운행 건수
     * @param onDone 리뷰 창이 끝났든 안 떴든 저장 흐름을 마저 진행한다
     */
    fun maybeAsk(
        activity: Activity,
        settings: AppSettings,
        rideCount: Int,
        onDone: () -> Unit = {}
    ) {
        if (!ReviewGate.shouldAsk(rideCount, settings.reviewAsked)) {
            onDone()
            return
        }
        // 한 번 시도했으면 다시 묻지 않는다 — Play 쪽 한도로 창이 안 떠도 저장 흐름은 그대로 끝난다
        settings.reviewAsked = true
        runCatching {
            val manager = ReviewManagerFactory.create(activity)
            manager.requestReviewFlow().addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    manager.launchReviewFlow(activity, task.result)
                        .addOnCompleteListener { done ->
                            if (!done.isSuccessful) Log.d(TAG, "리뷰 화면을 열지 못했습니다: ${done.exception?.message}")
                            onDone()
                        }
                } else {
                    Log.d(TAG, "리뷰 요청 실패: ${task.exception?.message}")
                    onDone()
                }
            }
        }.onFailure {
            Log.d(TAG, "리뷰를 요청할 수 없습니다: ${it.message}")
            onDone()
        }
    }
}
