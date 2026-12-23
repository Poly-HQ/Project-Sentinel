mod fft;
mod haptics;
mod pcm;

use core::slice;
use haptics::HapticsDspState;
use jni_sys::{jarray, jboolean, jfloatArray, jint, jintArray, jlong, jobject, JNIEnv, JNI_ABORT, JNI_TRUE};

#[no_mangle]
pub extern "C" fn Java_com_music_bitchord_playback_audio_SentinelDspNative_nativeCreateHaptics(
    _env: *mut JNIEnv,
    _class: jobject,
    sample_rate: jint,
) -> jlong {
    let state = Box::new(HapticsDspState::new(sample_rate));
    Box::into_raw(state) as jlong
}

#[no_mangle]
pub extern "C" fn Java_com_music_bitchord_playback_audio_SentinelDspNative_nativeResetHaptics(
    _env: *mut JNIEnv,
    _class: jobject,
    handle: jlong,
    sample_rate: jint,
) {
    if handle == 0 {
        return;
    }
    let state = unsafe { &mut *(handle as *mut HapticsDspState) };
    state.reset(sample_rate);
}

#[no_mangle]
pub extern "C" fn Java_com_music_bitchord_playback_audio_SentinelDspNative_nativeDestroyHaptics(
    _env: *mut JNIEnv,
    _class: jobject,
    handle: jlong,
) {
    if handle == 0 {
        return;
    }
    unsafe {
        drop(Box::from_raw(handle as *mut HapticsDspState));
    }
}

#[no_mangle]
pub extern "C" fn Java_com_music_bitchord_playback_audio_SentinelDspNative_nativeProcessHaptics(
    env: *mut JNIEnv,
    _class: jobject,
    handle: jlong,
    samples: jfloatArray,
    frame_count: jint,
    channels: jint,
    intensity: jint,
    mode: jint,
    out_events: jintArray,
) -> jint {
    if handle == 0 || samples.is_null() || out_events.is_null() || frame_count <= 0 || channels <= 0 {
        return 0;
    }
    let fns = unsafe { &**env };
    let sample_len = unsafe { (fns.GetArrayLength.unwrap())(env, samples as jarray) };
    let event_len = unsafe { (fns.GetArrayLength.unwrap())(env, out_events as jarray) };
    if sample_len <= 0 || event_len < 4 {
        return 0;
    }
    let samples_ptr = unsafe { (fns.GetFloatArrayElements.unwrap())(env, samples, core::ptr::null_mut()) };
    if samples_ptr.is_null() {
        return 0;
    }
    let events_ptr = unsafe { (fns.GetIntArrayElements.unwrap())(env, out_events, core::ptr::null_mut()) };
    if events_ptr.is_null() {
        unsafe { (fns.ReleaseFloatArrayElements.unwrap())(env, samples, samples_ptr, JNI_ABORT) };
        return 0;
    }
    let state = unsafe { &mut *(handle as *mut HapticsDspState) };
    let samples_slice = unsafe { slice::from_raw_parts(samples_ptr, sample_len as usize) };
    let events_slice = unsafe { slice::from_raw_parts_mut(events_ptr, event_len as usize) };
    let count = state.process_block(
        samples_slice,
        frame_count as usize,
        channels as usize,
        intensity,
        mode,
        events_slice,
    );
    unsafe {
        (fns.ReleaseFloatArrayElements.unwrap())(env, samples, samples_ptr, JNI_ABORT);
        (fns.ReleaseIntArrayElements.unwrap())(env, out_events, events_ptr, 0);
    }
    count as jint
}

#[no_mangle]
pub extern "C" fn Java_com_music_bitchord_playback_audio_SentinelDspNative_nativeFft(
    env: *mut JNIEnv,
    _class: jobject,
    real: jfloatArray,
    imag: jfloatArray,
    size: jint,
    inverse: jboolean,
) {
    if real.is_null() || imag.is_null() || size <= 1 {
        return;
    }
    let n = size as usize;
    if !n.is_power_of_two() {
        return;
    }
    let fns = unsafe { &**env };
    let re_len = unsafe { (fns.GetArrayLength.unwrap())(env, real as jarray) };
    let im_len = unsafe { (fns.GetArrayLength.unwrap())(env, imag as jarray) };
    if re_len < 0 || im_len < 0 || (re_len as usize) < n || (im_len as usize) < n {
        return;
    }
    let re_ptr = unsafe { (fns.GetFloatArrayElements.unwrap())(env, real, core::ptr::null_mut()) };
    let im_ptr = unsafe { (fns.GetFloatArrayElements.unwrap())(env, imag, core::ptr::null_mut()) };
    if re_ptr.is_null() || im_ptr.is_null() {
        if !re_ptr.is_null() {
            unsafe { (fns.ReleaseFloatArrayElements.unwrap())(env, real, re_ptr, JNI_ABORT) };
        }
        if !im_ptr.is_null() {
            unsafe { (fns.ReleaseFloatArrayElements.unwrap())(env, imag, im_ptr, JNI_ABORT) };
        }
        return;
    }
    let re_slice = unsafe { slice::from_raw_parts_mut(re_ptr, n) };
    let im_slice = unsafe { slice::from_raw_parts_mut(im_ptr, n) };
    fft::fft_inplace(re_slice, im_slice, inverse == JNI_TRUE);
    unsafe {
        (fns.ReleaseFloatArrayElements.unwrap())(env, real, re_ptr, 0);
        (fns.ReleaseFloatArrayElements.unwrap())(env, imag, im_ptr, 0);
    }
}

#[no_mangle]
pub extern "C" fn Java_com_music_bitchord_playback_audio_SentinelDspNative_nativeDecodePcm16(
    env: *mut JNIEnv,
    _class: jobject,
    src: jobject,
    src_offset: jint,
    dst: jfloatArray,
    sample_count: jint,
) {
    if src.is_null() || dst.is_null() || sample_count <= 0 || src_offset < 0 {
        return;
    }
    let fns = unsafe { &**env };
    let addr = unsafe { (fns.GetDirectBufferAddress.unwrap())(env, src) } as *const u8;
    let cap = unsafe { (fns.GetDirectBufferCapacity.unwrap())(env, src) };
    if addr.is_null() || cap <= src_offset as i64 {
        return;
    }
    let available = (cap - src_offset as i64) as usize;
    let count = sample_count as usize;
    let dst_len = unsafe { (fns.GetArrayLength.unwrap())(env, dst as jarray) };
    if dst_len < 0 || (dst_len as usize) < count || available < count * 2 {
        return;
    }
    let dst_ptr = unsafe { (fns.GetFloatArrayElements.unwrap())(env, dst, core::ptr::null_mut()) };
    if dst_ptr.is_null() {
        return;
    }
    let src_slice = unsafe { slice::from_raw_parts(addr.add(src_offset as usize), count * 2) };
    let dst_slice = unsafe { slice::from_raw_parts_mut(dst_ptr, count) };
    pcm::decode_pcm16_to_f32(src_slice, dst_slice, count);
    unsafe {
        (fns.ReleaseFloatArrayElements.unwrap())(env, dst, dst_ptr, 0);
    }
}

#[no_mangle]
pub extern "C" fn Java_com_music_bitchord_playback_audio_SentinelDspNative_nativeEncodePcm16(
    env: *mut JNIEnv,
    _class: jobject,
    src: jfloatArray,
    dst: jobject,
    dst_offset: jint,
    sample_count: jint,
    dither: jboolean,
    seed: jint,
) -> jint {
    if src.is_null() || dst.is_null() || sample_count <= 0 || dst_offset < 0 {
        return seed;
    }
    let fns = unsafe { &**env };
    let addr = unsafe { (fns.GetDirectBufferAddress.unwrap())(env, dst) } as *mut u8;
    let cap = unsafe { (fns.GetDirectBufferCapacity.unwrap())(env, dst) };
    if addr.is_null() || cap <= dst_offset as i64 {
        return seed;
    }
    let available = (cap - dst_offset as i64) as usize;
    let count = sample_count as usize;
    let src_len = unsafe { (fns.GetArrayLength.unwrap())(env, src as jarray) };
    if src_len < 0 || (src_len as usize) < count || available < count * 2 {
        return seed;
    }
    let src_ptr = unsafe { (fns.GetFloatArrayElements.unwrap())(env, src, core::ptr::null_mut()) };
    if src_ptr.is_null() {
        return seed;
    }
    let src_slice = unsafe { slice::from_raw_parts(src_ptr, count) };
    let dst_slice = unsafe { slice::from_raw_parts_mut(addr.add(dst_offset as usize), count * 2) };
    let mut rng_state = seed as u32;
    pcm::encode_f32_to_pcm16(src_slice, dst_slice, count, dither == JNI_TRUE, &mut rng_state);
    unsafe {
        (fns.ReleaseFloatArrayElements.unwrap())(env, src, src_ptr, JNI_ABORT);
    }
    rng_state as jint
}
