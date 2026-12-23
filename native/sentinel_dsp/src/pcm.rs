#[inline]
fn xorshift32(state: &mut u32) -> f32 {
    let mut x = *state;
    if x == 0 {
        x = 0x6D2B_79F5;
    }
    x ^= x << 13;
    x ^= x >> 17;
    x ^= x << 5;
    *state = x;
    (x >> 8) as f32 * (1.0 / 16_777_216.0)
}

pub fn decode_pcm16_to_f32(src: &[u8], dst: &mut [f32], sample_count: usize) {
    let count = sample_count.min(dst.len()).min(src.len() / 2);
    let inv = 1.0f32 / 32768.0f32;
    for i in 0..count {
        let off = i * 2;
        let sample = i16::from_le_bytes([src[off], src[off + 1]]);
        dst[i] = (sample as f32) * inv;
    }
}

pub fn encode_f32_to_pcm16(
    src: &[f32],
    dst: &mut [u8],
    sample_count: usize,
    dither: bool,
    rng_state: &mut u32,
) {
    let count = sample_count.min(src.len()).min(dst.len() / 2);
    for i in 0..count {
        let f = src[i];
        let q: i16 = if f.is_nan() || f == 0.0 {
            0
        } else {
            let exact = f * 32768.0f32;
            let on_grid = exact == exact.floor();
            let jitter = if dither && !on_grid {
                xorshift32(rng_state) - xorshift32(rng_state)
            } else {
                0.0
            };
            let scaled = exact + jitter;
            if scaled <= -32768.0f32 {
                i16::MIN
            } else if scaled >= 32767.0f32 {
                i16::MAX
            } else {
                scaled.round() as i16
            }
        };
        let bytes = q.to_le_bytes();
        let off = i * 2;
        dst[off] = bytes[0];
        dst[off + 1] = bytes[1];
    }
}
