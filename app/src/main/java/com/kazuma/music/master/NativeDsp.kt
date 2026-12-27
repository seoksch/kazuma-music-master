package com.kazuma.music.master

import android.os.Build

/**
 * Rust 로 만든 네이티브 오디오 DSP 코어(kazuma_dsp.so)와 대화하는 다리.
 *
 * libkazuma_dsp.so 는 rust/dsp-core 크레이트를 Android NDK 로 크로스 컴파일한 것이다
 * (GitHub Actions 에서 arm64-v8a · armeabi-v7a · x86_64 로 빌드해 jniLibs 에 넣는다).
 * 라이브러리가 없거나 자가진단이 실패하면 [ready] 가 false 가 되고, 앱은 예전처럼
 * Android 기기 Equalizer 로 이퀄라이저를 동작시킨다.
 */
object NativeDsp {
    const val BAND_COUNT = 10

    /** 이 기기에서 앱이 실행되는 ABI (arm64-v8a 등). */
    val abi: String = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"

    /** 네이티브 라이브러리를 읽었는지. */
    val available: Boolean = runCatching { System.loadLibrary("kazuma_dsp") }.isSuccess

    /** 코어 버전(네이티브 nativeVersion). 못 읽으면 0. */
    val version: Int = if (available) runCatching { nativeVersion() }.getOrDefault(0) else 0

    /** 자가진단 결과. 0 = 정상, 0 이 아니면 실패 코드, 라이브러리가 없으면 -1. */
    val selfTestResult: Int = if (available) runCatching { nativeSelfTest() }.getOrDefault(-1) else -1

    /** 네이티브 DSP 코어를 실제 재생에 쓸 수 있는 상태인지. */
    val ready: Boolean get() = available && version > 0 && selfTestResult == 0

    private external fun nativeVersion(): Int
    private external fun nativeSelfTest(): Int
    private external fun nativeCreate(sampleRate: Float, channels: Int): Long
    private external fun nativeDestroy(handle: Long)
    private external fun nativeSetGains(handle: Long, gainsDb: FloatArray, preampDb: Float, enabled: Boolean)
    private external fun nativeReset(handle: Long)
    private external fun nativeProcess(handle: Long, samples: ShortArray): ShortArray

    fun createProcessor(sampleRate: Float, channels: Int): Long =
        if (available) runCatching { nativeCreate(sampleRate, channels) }.getOrDefault(0L) else 0L

    fun destroyProcessor(handle: Long) {
        if (available && handle != 0L) runCatching { nativeDestroy(handle) }
    }

    fun setGains(handle: Long, gainsDb: FloatArray, preampDb: Float, enabled: Boolean) {
        if (available && handle != 0L) runCatching { nativeSetGains(handle, gainsDb, preampDb, enabled) }
    }

    fun reset(handle: Long) {
        if (available && handle != 0L) runCatching { nativeReset(handle) }
    }

    /** 16비트 인터리브 PCM 한 덩어리를 제자리에서 이퀄라이즈해 돌려준다. */
    fun process(handle: Long, samples: ShortArray): ShortArray =
        if (available && handle != 0L) nativeProcess(handle, samples) else samples
}
