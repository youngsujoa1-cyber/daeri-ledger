# Keep CameraX / MediaStore model classes referenced via reflection-free but safe defaults.
-keep class androidx.camera.** { *; }
-dontwarn androidx.camera.**

# AdMob / Play Services
-keep class com.google.android.gms.ads.** { *; }
-dontwarn com.google.android.gms.**

# Guava is pulled in by CameraX (ListenableFuture) — silence optional-dependency warnings.
-dontwarn com.google.common.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.j2objc.annotations.**
-dontwarn org.checkerframework.**
-dontwarn javax.annotation.**

# Keep Kotlin metadata for reflective access in release builds.
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod, Exceptions

# Retrofit2 — 카카오 SDK(v2-network)가 Retrofit 으로 카카오 서버를 부른다 (v1.1.12)
#  R8 이 서비스 인터페이스의 제네릭 시그니처(Call<T>)를 지우면
#  `IllegalArgumentException: Unable to create call adapter for interface ...` 로 공유가 실패한다.
-keepattributes Signature, InnerClasses, EnclosingMethod
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keepattributes AnnotationDefault
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-if interface * { @retrofit2.http.* <methods>; }
-keep,allowobfuscation interface <1>
-if interface * { @retrofit2.http.* <methods>; }
-keep,allowobfuscation interface * extends <1>
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keep class retrofit2.** { *; }
-dontwarn retrofit2.**
-dontwarn retrofit2.KotlinExtensions
-dontwarn retrofit2.KotlinExtensions$*
-dontwarn javax.annotation.**
-dontwarn kotlin.Unit
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement

# Gson — 카카오 응답 JSON 모델을 필드 이름으로 읽는다 (v1.1.12)
-keep class com.google.gson.** { *; }
-dontwarn com.google.gson.**
-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations

# OkHttp / Okio — 카카오 SDK 가 끌어오는 HTTP 클라이언트 (v1.1.12)
-keep class okhttp3.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**

# Kakao SDK (v2-share) — 카카오톡 공식 공유 (v1.1.10)
#  템플릿·업로드 응답 모델은 kotlinx.serialization 이 이름으로 읽고, 카톡 실행 인텐트·키 해시 계산도
#  SDK 내부 클래스를 거친다. 이름이 바뀌지 않게 SDK 전체를 그대로 둔다(늘어나는 크기는 작은 편).
-keep class com.kakao.sdk.** { *; }
-keep interface com.kakao.sdk.** { *; }
-dontnote com.kakao.sdk.**
-dontwarn com.kakao.sdk.**

# OkHttp (카카오 SDK 가 끌어오는 HTTP 클라이언트) — JVM 전용 TLS 제공자는 안드로이드에 없다 (v1.1.10)
-dontwarn org.bouncycastle.jsse.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.bouncycastle.**

# 이달의 추천왕 (v1.1.45) — Play 설치 리퍼러 AIDL
#  외부 SDK 없이 직접 선언한 IInstallReferrerService.Stub(DESCRIPTOR 문자열·트랜잭션 코드)이
#  R8 난독화·축소에 망가지지 않게 인터페이스 전체를 그대로 둔다.
-keep class com.android.vending.installreferrer.api.** { *; }
