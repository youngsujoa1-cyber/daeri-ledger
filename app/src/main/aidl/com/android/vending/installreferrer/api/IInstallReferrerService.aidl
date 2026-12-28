// Google Play 설치 리퍼러 서비스 — Play Install Referrer 라이브러리가 쓰는 것과 같은 공식 AIDL 인터페이스 (v1.1.45).
// 외부 SDK 를 더하지 않으려고 이 인터페이스만 직접 선언해 Play 스토어(`com.android.vending`) 서비스에 붙는다.
package com.android.vending.installreferrer.api;

import android.os.Bundle;

interface IInstallReferrerService {
    Bundle getInstallReferrer(in Bundle args);
}
