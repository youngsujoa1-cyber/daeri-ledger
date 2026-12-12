package com.youngsu.daeriledger.auto

import com.youngsu.daeriledger.data.SeenCall

/**
 * 접근성 서비스와 화면(미니 아이콘·오늘 탭)을 잇는 프로세스 안 알림판.
 *
 * 서비스가 콜을 잡으면 여기에 알리고, 켜져 있는 미니 아이콘이 배지·짧은 칩을 띄운다.
 * 앱이 꺼져 있으면 듣는 쪽이 없으니 그냥 지나간다 (DB 에는 이미 저장돼 있다).
 */
object SeenCallBus {

    interface Listener {
        /** 새 콜이 잡혔거나 상태가 올라갔다. `ride` 는 자동 입력된 경우에만 있다 */
        fun onSeenCall(call: SeenCall, ride: com.youngsu.daeriledger.data.Ride?)
    }

    private val listeners = java.util.concurrent.CopyOnWriteArrayList<Listener>()

    fun add(listener: Listener) {
        if (!listeners.contains(listener)) listeners.add(listener)
    }

    fun remove(listener: Listener) {
        listeners.remove(listener)
    }

    fun publish(call: SeenCall, ride: com.youngsu.daeriledger.data.Ride? = null) {
        listeners.forEach { runCatching { it.onSeenCall(call, ride) } }
    }

    fun hasListeners(): Boolean = listeners.isNotEmpty()
}
