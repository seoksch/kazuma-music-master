//! KAZUMA Music Master — 네이티브 오디오 DSP 코어 (Rust)
//!
//! 10밴드 그래픽 이퀄라이저를 biquad(peaking) 필터 캐스케이드로 직접 계산해서
//! 16비트 PCM 샘플을 처리한다. Android 쪽(`NativeDsp.kt` / `RustDspAudioProcessor.kt`)이
//! Media3 ExoPlayer 의 AudioProcessor 파이프라인에 끼워 재생 소리에 실시간으로 적용한다.
//!
//! - 밴드: 31 · 62 · 125 · 250 · 500 · 1k · 2k · 4k · 8k · 16k Hz (앱의 10밴드와 동일)
//! - 게인: 밴드별 -12 dB ~ +12 dB, 프리앰프 -12 dB ~ +6 dB
//! - 출력은 0.9 를 넘으면 부드럽게 눌러 주는 소프트 클리퍼를 통과한다.

use jni::objects::{JFloatArray, JObject, JShortArray};
use jni::sys::{jboolean, jfloat, jint, jlong};
use jni::JNIEnv;

/// 이퀄라이저 밴드 수. 앱의 10밴드 슬라이더와 1:1 로 맞춘다.
pub const BAND_COUNT: usize = 10;
/// 밴드 중심 주파수(Hz). MainActivity 의 EQ_FREQUENCIES_HZ 와 같은 값.
pub const EQ_FREQUENCIES_HZ: [f32; BAND_COUNT] = [
    31.0, 62.0, 125.0, 250.0, 500.0, 1_000.0, 2_000.0, 4_000.0, 8_000.0, 16_000.0,
];
/// peaking 필터의 Q. 밴드끼리 살짝 겹쳐 부드럽게 이어지도록 넉넉히 잡는다.
pub const DEFAULT_Q: f32 = 1.4;
/// 프리앰프로 줄 수 있는 가장 큰 게인(dB)과 가장 작은 게인(dB).
pub const PREAMP_MAX_DB: f32 = 6.0;
pub const PREAMP_MIN_DB: f32 = -12.0;

/// 정규화된 biquad 계수 (a0 = 1).
#[derive(Clone, Copy, Debug)]
pub struct BiquadCoeffs {
    pub b0: f32,
    pub b1: f32,
    pub b2: f32,
    pub a1: f32,
    pub a2: f32,
}

impl BiquadCoeffs {
    pub fn identity() -> Self {
        Self { b0: 1.0, b1: 0.0, b2: 0.0, a1: 0.0, a2: 0.0 }
    }

    /// RBJ Audio EQ Cookbook 의 peaking EQ. `freq_hz` 에서 정확히 `gain_db` 만큼 올리고 내린다.
    pub fn peaking(freq_hz: f32, gain_db: f32, q: f32, sample_rate: f32) -> Self {
        if gain_db.abs() < 0.01 || sample_rate <= 0.0 {
            return Self::identity();
        }
        let a = 10f32.powf(gain_db / 40.0);
        let w0 = 2.0 * std::f32::consts::PI * (freq_hz / sample_rate).clamp(1.0e-4, 0.49);
        let cos_w0 = w0.cos();
        let alpha = w0.sin() / (2.0 * q.max(0.05));
        let a0 = 1.0 + alpha / a;
        Self {
            b0: (1.0 + alpha * a) / a0,
            b1: (-2.0 * cos_w0) / a0,
            b2: (1.0 - alpha * a) / a0,
            a1: (-2.0 * cos_w0) / a0,
            a2: (1.0 - alpha / a) / a0,
        }
    }

    /// 테스트용: 이 필터의 주파수 응답 크기(선형 배율).
    pub fn magnitude_at(&self, freq_hz: f32, sample_rate: f32) -> f32 {
        let w = 2.0 * std::f32::consts::PI * freq_hz / sample_rate;
        let (c1, s1) = (w.cos(), -w.sin());
        let (c2, s2) = ((2.0 * w).cos(), -(2.0 * w).sin());
        let num_re = self.b0 + self.b1 * c1 + self.b2 * c2;
        let num_im = self.b1 * s1 + self.b2 * s2;
        let den_re = 1.0 + self.a1 * c1 + self.a2 * c2;
        let den_im = self.a1 * s1 + self.a2 * s2;
        ((num_re * num_re + num_im * num_im) / (den_re * den_re + den_im * den_im)).sqrt()
    }
}

/// biquad 하나의 지연선 상태 (transposed direct form II).
#[derive(Clone, Copy, Default)]
struct BandState {
    z1: f32,
    z2: f32,
}

/// 채널별 10밴드 이퀄라이저 + 프리앰프 + 소프트 클리퍼.
pub struct DspProcessor {
    sample_rate: f32,
    channels: usize,
    gains_db: [f32; BAND_COUNT],
    preamp_db: f32,
    enabled: bool,
    coeffs: [BiquadCoeffs; BAND_COUNT],
    /// channels * BAND_COUNT 개의 필터 상태.
    states: Vec<BandState>,
}

impl DspProcessor {
    pub fn new(sample_rate: f32, channels: usize) -> Self {
        let sr = if sample_rate.is_finite() && sample_rate > 0.0 { sample_rate } else { 44_100.0 };
        let ch = channels.clamp(1, 2);
        let mut p = Self {
            sample_rate: sr,
            channels: ch,
            gains_db: [0.0; BAND_COUNT],
            preamp_db: 0.0,
            enabled: true,
            coeffs: [BiquadCoeffs::identity(); BAND_COUNT],
            states: vec![BandState::default(); ch * BAND_COUNT],
        };
        p.rebuild_coeffs();
        p
    }

    pub fn sample_rate(&self) -> f32 {
        self.sample_rate
    }

    pub fn channels(&self) -> usize {
        self.channels
    }

    pub fn set_gains(&mut self, gains_db: &[f32; BAND_COUNT]) {
        let mut changed = false;
        for i in 0..BAND_COUNT {
            let g = gains_db[i].clamp(-12.0, 12.0);
            if (g - self.gains_db[i]).abs() > 0.001 {
                self.gains_db[i] = g;
                changed = true;
            }
        }
        if changed {
            self.rebuild_coeffs();
        }
    }

    pub fn set_preamp(&mut self, preamp_db: f32) {
        self.preamp_db = preamp_db.clamp(PREAMP_MIN_DB, PREAMP_MAX_DB);
    }

    pub fn set_enabled(&mut self, enabled: bool) {
        self.enabled = enabled;
    }

    fn rebuild_coeffs(&mut self) {
        for i in 0..BAND_COUNT {
            self.coeffs[i] =
                BiquadCoeffs::peaking(EQ_FREQUENCIES_HZ[i], self.gains_db[i], DEFAULT_Q, self.sample_rate);
        }
    }

    /// 필터 지연선을 비운다(곡을 바꿀 때 이전 곡 소리가 남지 않도록).
    pub fn reset_state(&mut self) {
        for s in self.states.iter_mut() {
            *s = BandState::default();
        }
    }

    /// 인터리브 16비트 PCM 버퍼를 제자리에서 처리한다.
    pub fn process_i16(&mut self, samples: &mut [i16]) {
        if !self.enabled {
            return;
        }
        let ch = self.channels;
        let preamp = 10f32.powf(self.preamp_db / 20.0);
        for frame in samples.chunks_mut(ch) {
            for (c, sample) in frame.iter_mut().enumerate() {
                let mut x = *sample as f32 / 32768.0 * preamp;
                let base = c * BAND_COUNT;
                for b in 0..BAND_COUNT {
                    let co = &self.coeffs[b];
                    let st = &mut self.states[base + b];
                    let y = co.b0 * x + st.z1;
                    st.z1 = co.b1 * x - co.a1 * y + st.z2;
                    st.z2 = co.b2 * x - co.a2 * y;
                    x = y;
                }
                *sample = (soft_clip(x) * 32767.0).round().clamp(-32768.0, 32767.0) as i16;
            }
        }
    }

    /// 인터리브 32비트 float PCM 버퍼를 제자리에서 처리한다(테스트·확장용).
    pub fn process_f32(&mut self, samples: &mut [f32]) {
        if !self.enabled {
            return;
        }
        let ch = self.channels;
        let preamp = 10f32.powf(self.preamp_db / 20.0);
        for frame in samples.chunks_mut(ch) {
            for (c, sample) in frame.iter_mut().enumerate() {
                let mut x = *sample * preamp;
                let base = c * BAND_COUNT;
                for b in 0..BAND_COUNT {
                    let co = &self.coeffs[b];
                    let st = &mut self.states[base + b];
                    let y = co.b0 * x + st.z1;
                    st.z1 = co.b1 * x - co.a1 * y + st.z2;
                    st.z2 = co.b2 * x - co.a2 * y;
                    x = y;
                }
                *sample = soft_clip(x);
            }
        }
    }
}

/// 0.9 를 넘는 부분만 부드럽게 눌러 찢어지는 소리(하드 클리핑)를 막는다.
fn soft_clip(x: f32) -> f32 {
    const KNEE: f32 = 0.9;
    let ax = x.abs();
    if ax <= KNEE {
        x
    } else {
        let sign = if x < 0.0 { -1.0 } else { 1.0 };
        let over = (ax - KNEE) / (1.0 - KNEE);
        sign * (KNEE + (1.0 - KNEE) * over.tanh())
    }
}

/// 코어 자가진단. 0 이면 정상.
/// 1 kHz 사인파에 1k 밴드 +6 dB 를 걸어 출력 RMS 가 약 2배가 되는지 본다.
pub fn self_test() -> i32 {
    let sample_rate = 48_000.0f32;
    let frames = 4_800usize; // 0.1초
    let mut input = Vec::with_capacity(frames * 2);
    for n in 0..frames {
        let s = (2.0 * std::f32::consts::PI * 1_000.0 * n as f32 / sample_rate).sin() * 0.2;
        input.push(s);
        input.push(s);
    }
    let mut proc = DspProcessor::new(sample_rate, 2);
    let mut gains = [0.0f32; BAND_COUNT];
    gains[5] = 6.0; // 1 kHz
    proc.set_gains(&gains);

    // 앞 10% 는 필터가 자리 잡는 구간이라 건너뛴다.
    let skip = frames / 10;
    let mut out = input.clone();
    proc.process_f32(&mut out);
    let rms_in = rms(&input[skip * 2..]);
    let rms_out = rms(&out[skip * 2..]);
    if rms_in <= 0.0 {
        return 2;
    }
    let ratio = rms_out / rms_in;
    if !(1.7..=2.3).contains(&ratio) {
        return 3;
    }
    // 게인이 0 이면 그대로 통과해야 한다.
    let mut flat = DspProcessor::new(sample_rate, 2);
    let mut bypass = input.clone();
    flat.process_f32(&mut bypass);
    let max_diff = input
        .iter()
        .zip(bypass.iter())
        .map(|(a, b)| (a - b).abs())
        .fold(0.0f32, f32::max);
    if max_diff > 1.0e-6 {
        return 4;
    }
    0
}

fn rms(xs: &[f32]) -> f32 {
    if xs.is_empty() {
        return 0.0;
    }
    (xs.iter().map(|v| v * v).sum::<f32>() / xs.len() as f32).sqrt()
}

// ───────────────────────── JNI 브리지 ─────────────────────────
// Kotlin: package com.kazuma.music.master, object NativeDsp

#[no_mangle]
pub extern "system" fn Java_com_kazuma_music_master_NativeDsp_nativeVersion<'local>(
    _env: JNIEnv<'local>,
    _this: JObject<'local>,
) -> jint {
    1
}

#[no_mangle]
pub extern "system" fn Java_com_kazuma_music_master_NativeDsp_nativeCreate<'local>(
    _env: JNIEnv<'local>,
    _this: JObject<'local>,
    sample_rate: jfloat,
    channels: jint,
) -> jlong {
    let proc = Box::new(DspProcessor::new(sample_rate, channels.max(1) as usize));
    Box::into_raw(proc) as jlong
}

#[no_mangle]
pub extern "system" fn Java_com_kazuma_music_master_NativeDsp_nativeDestroy<'local>(
    _env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
) {
    if handle != 0 {
        unsafe {
            drop(Box::from_raw(handle as *mut DspProcessor));
        }
    }
}

#[no_mangle]
pub extern "system" fn Java_com_kazuma_music_master_NativeDsp_nativeSetGains<'local>(
    env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
    gains_db: JFloatArray<'local>,
    preamp_db: jfloat,
    enabled: jboolean,
) {
    let proc = match unsafe { (handle as *mut DspProcessor).as_mut() } {
        Some(p) => p,
        None => return,
    };
    let mut buf = [0f32; BAND_COUNT];
    let len = env.get_array_length(&gains_db).unwrap_or(0) as usize;
    let n = len.min(BAND_COUNT);
    if n > 0 && env.get_float_array_region(&gains_db, 0, &mut buf[..n]).is_ok() {
        proc.set_gains(&buf);
    }
    proc.set_preamp(preamp_db);
    proc.set_enabled(enabled != 0);
}

#[no_mangle]
pub extern "system" fn Java_com_kazuma_music_master_NativeDsp_nativeReset<'local>(
    _env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
) {
    if let Some(proc) = unsafe { (handle as *mut DspProcessor).as_mut() } {
        proc.reset_state();
    }
}

#[no_mangle]
pub extern "system" fn Java_com_kazuma_music_master_NativeDsp_nativeProcess<'local>(
    mut env: JNIEnv<'local>,
    _this: JObject<'local>,
    handle: jlong,
    samples: JShortArray<'local>,
) -> JShortArray<'local> {
    let empty = |env: &mut JNIEnv<'local>| -> JShortArray<'local> {
        env.new_short_array(0).expect("new_short_array")
    };
    let len = match env.get_array_length(&samples) {
        Ok(n) if n > 0 => n as usize,
        _ => return empty(&mut env),
    };
    let mut buf = vec![0i16; len];
    if env.get_short_array_region(&samples, 0, &mut buf).is_err() {
        return empty(&mut env);
    }
    if let Some(proc) = unsafe { (handle as *mut DspProcessor).as_mut() } {
        proc.process_i16(&mut buf);
    }
    let out = match env.new_short_array(len as i32) {
        Ok(a) => a,
        Err(_) => return empty(&mut env),
    };
    if env.set_short_array_region(&out, 0, &buf).is_err() {
        return empty(&mut env);
    }
    out
}

#[no_mangle]
pub extern "system" fn Java_com_kazuma_music_master_NativeDsp_nativeSelfTest<'local>(
    _env: JNIEnv<'local>,
    _this: JObject<'local>,
) -> jint {
    self_test()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn peaking_gain_at_center_frequency() {
        let c = BiquadCoeffs::peaking(1_000.0, 6.0, 1.4, 48_000.0);
        let mag = c.magnitude_at(1_000.0, 48_000.0);
        let db = 20.0 * mag.log10();
        assert!((db - 6.0).abs() < 0.1, "1 kHz gain was {db} dB");
    }

    #[test]
    fn peaking_cut_at_center_frequency() {
        let c = BiquadCoeffs::peaking(125.0, -9.0, 1.4, 44_100.0);
        let db = 20.0 * c.magnitude_at(125.0, 44_100.0).log10();
        assert!((db + 9.0).abs() < 0.15, "125 Hz cut was {db} dB");
    }

    #[test]
    fn flat_eq_is_transparent() {
        let mut p = DspProcessor::new(48_000.0, 2);
        let mut buf: Vec<f32> = (0..2000).map(|i| ((i as f32) * 0.05).sin() * 0.4).collect();
        let orig = buf.clone();
        p.process_f32(&mut buf);
        for (a, b) in orig.iter().zip(buf.iter()) {
            assert!((a - b).abs() < 1.0e-6);
        }
    }

    #[test]
    fn i16_processing_boosts_band_and_keeps_range() {
        let sr = 44_100.0f32;
        let frames = 8_820usize;
        let mut pcm = Vec::with_capacity(frames * 2);
        for n in 0..frames {
            let s = (2.0 * std::f32::consts::PI * 1_000.0 * n as f32 / sr).sin() * 0.25;
            let v = (s * 32767.0) as i16;
            pcm.push(v);
            pcm.push(v);
        }
        let mut p = DspProcessor::new(sr, 2);
        let mut g = [0f32; BAND_COUNT];
        g[5] = 6.0;
        p.set_gains(&g);
        p.process_i16(&mut pcm);
        let skip = 882 * 2;
        let rms_out: f32 = {
            let xs = &pcm[skip..];
            (xs.iter().map(|v| (*v as f32 / 32768.0).powi(2)).sum::<f32>() / xs.len() as f32).sqrt()
        };
        let expected = 0.25 / 2f32.sqrt() * 2.0; // 사인 RMS × 6 dB
        assert!((rms_out - expected).abs() / expected < 0.12, "rms {rms_out} vs {expected}");
    }

    #[test]
    fn loud_signal_is_soft_clipped_not_wrapped() {
        let mut p = DspProcessor::new(48_000.0, 1);
        let mut g = [0f32; BAND_COUNT];
        for v in g.iter_mut() {
            *v = 12.0;
        }
        p.set_gains(&g);
        p.set_preamp(6.0);
        let mut pcm: Vec<i16> = (0..4800).map(|i| if i % 2 == 0 { 30000 } else { -30000 }).collect();
        p.process_i16(&mut pcm);
        assert!(pcm.iter().all(|v| *v >= -32768));
        assert!(pcm.iter().any(|v| *v > 30000));
    }

    #[test]
    fn self_test_passes() {
        assert_eq!(self_test(), 0);
    }

    #[test]
    fn disabled_processor_passes_through() {
        let mut p = DspProcessor::new(48_000.0, 2);
        let mut g = [0f32; BAND_COUNT];
        g[0] = 12.0;
        p.set_gains(&g);
        p.set_enabled(false);
        let mut buf = vec![0.1f32, -0.1, 0.2, -0.2];
        let orig = buf.clone();
        p.process_f32(&mut buf);
        assert_eq!(orig, buf);
    }
}
