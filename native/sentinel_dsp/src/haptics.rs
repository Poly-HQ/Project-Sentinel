use core::f32::consts::PI;
use crate::fft::fft_inplace;

const FFT_SIZE: usize = 512;
const HOP_SIZE: usize = 256;

pub const KIND_KICK: i32 = 1;
pub const KIND_SNARE: i32 = 2;
pub const KIND_RUMBLE: i32 = 3;

#[derive(Clone, Copy)]
struct Biquad {
    b0: f32,
    b1: f32,
    b2: f32,
    a1: f32,
    a2: f32,
    z1: f32,
    z2: f32,
}

impl Biquad {
    fn lowpass(sample_rate: f32, cutoff: f32, q: f32) -> Self {
        let w0 = 2.0 * PI * (cutoff / sample_rate).clamp(0.0005, 0.45);
        let (sin_w, cos_w) = w0.sin_cos();
        let alpha = sin_w / (2.0 * q);
        let norm = 1.0 / (1.0 + alpha);
        let b1 = (1.0 - cos_w) * norm;
        Self {
            b0: b1 * 0.5,
            b1,
            b2: b1 * 0.5,
            a1: (-2.0 * cos_w) * norm,
            a2: (1.0 - alpha) * norm,
            z1: 0.0,
            z2: 0.0,
        }
    }

    fn bandpass(sample_rate: f32, center: f32, q: f32) -> Self {
        let w0 = 2.0 * PI * (center / sample_rate).clamp(0.0005, 0.45);
        let (sin_w, cos_w) = w0.sin_cos();
        let alpha = sin_w / (2.0 * q);
        let norm = 1.0 / (1.0 + alpha);
        Self {
            b0: alpha * norm,
            b1: 0.0,
            b2: -alpha * norm,
            a1: (-2.0 * cos_w) * norm,
            a2: (1.0 - alpha) * norm,
            z1: 0.0,
            z2: 0.0,
        }
    }

    #[inline]
    fn process(&mut self, x: f32) -> f32 {
        let y = self.b0 * x + self.z1;
        self.z1 = self.b1 * x - self.a1 * y + self.z2;
        self.z2 = self.b2 * x - self.a2 * y;
        y
    }

    fn reset(&mut self) {
        self.z1 = 0.0;
        self.z2 = 0.0;
    }
}

pub struct HapticsDspState {
    sample_rate: f32,
    sub_lpf: Biquad,
    kick_bpf: Biquad,
    snare_bpf: Biquad,
    ring: [f32; FFT_SIZE],
    ring_pos: usize,
    hop_acc: usize,
    sub_sq_acc: f32,
    kick_sq_acc: f32,
    snare_sq_acc: f32,
    hann: [f32; FFT_SIZE],
    prev_mag: [f32; FFT_SIZE / 2],
    fft_re: [f32; FFT_SIZE],
    fft_im: [f32; FFT_SIZE],
    sub_env: f32,
    kick_env: f32,
    snare_env: f32,
    flux_bass_avg: f32,
    flux_snare_avg: f32,
    last_kick_sample: u64,
    last_snare_sample: u64,
    last_rumble_sample: u64,
    last_any_sample: u64,
    sample_clock: u64,
    prev_sub_rms: f32,
    prev_kick_rms: f32,
    prev_snare_rms: f32,
}

impl HapticsDspState {
    pub fn new(sample_rate: i32) -> Self {
        let sr = sample_rate.max(8_000) as f32;
        let mut hann = [0.0f32; FFT_SIZE];
        for (i, slot) in hann.iter_mut().enumerate() {
            *slot = 0.5 * (1.0 - (2.0 * PI * (i as f32) / ((FFT_SIZE - 1) as f32)).cos());
        }
        Self {
            sample_rate: sr,
            sub_lpf: Biquad::lowpass(sr, 95.0, 0.707),
            kick_bpf: Biquad::bandpass(sr, 110.0, 1.05),
            snare_bpf: Biquad::bandpass(sr, 950.0, 0.55),
            ring: [0.0; FFT_SIZE],
            ring_pos: 0,
            hop_acc: 0,
            sub_sq_acc: 0.0,
            kick_sq_acc: 0.0,
            snare_sq_acc: 0.0,
            hann,
            prev_mag: [0.0; FFT_SIZE / 2],
            fft_re: [0.0; FFT_SIZE],
            fft_im: [0.0; FFT_SIZE],
            sub_env: 0.015,
            kick_env: 0.015,
            snare_env: 0.015,
            flux_bass_avg: 0.08,
            flux_snare_avg: 0.08,
            last_kick_sample: 0,
            last_snare_sample: 0,
            last_rumble_sample: 0,
            last_any_sample: 0,
            sample_clock: 0,
            prev_sub_rms: 0.0,
            prev_kick_rms: 0.0,
            prev_snare_rms: 0.0,
        }
    }

    pub fn reset(&mut self, sample_rate: i32) {
        let sr = if sample_rate > 0 { sample_rate.max(8_000) as f32 } else { self.sample_rate };
        self.sample_rate = sr;
        self.sub_lpf = Biquad::lowpass(sr, 95.0, 0.707);
        self.kick_bpf = Biquad::bandpass(sr, 110.0, 1.05);
        self.snare_bpf = Biquad::bandpass(sr, 950.0, 0.55);
        self.sub_lpf.reset();
        self.kick_bpf.reset();
        self.snare_bpf.reset();
        self.ring = [0.0; FFT_SIZE];
        self.ring_pos = 0;
        self.hop_acc = 0;
        self.sub_sq_acc = 0.0;
        self.kick_sq_acc = 0.0;
        self.snare_sq_acc = 0.0;
        self.prev_mag = [0.0; FFT_SIZE / 2];
        self.sub_env = 0.015;
        self.kick_env = 0.015;
        self.snare_env = 0.015;
        self.flux_bass_avg = 0.08;
        self.flux_snare_avg = 0.08;
        self.last_kick_sample = 0;
        self.last_snare_sample = 0;
        self.last_rumble_sample = 0;
        self.last_any_sample = 0;
        self.sample_clock = 0;
        self.prev_sub_rms = 0.0;
        self.prev_kick_rms = 0.0;
        self.prev_snare_rms = 0.0;
    }

    pub fn process_block(
        &mut self,
        samples: &[f32],
        frame_count: usize,
        channels: usize,
        intensity: i32,
        mode: i32,
        out_events: &mut [i32],
    ) -> usize {
        if frame_count == 0 || channels == 0 || out_events.len() < 4 {
            return 0;
        }
        let max_frames = frame_count.min(samples.len() / channels);
        let max_events = out_events.len() / 4;
        let mut emitted = 0usize;

        let gain = match intensity {
            0 => 0.65f32,
            2 => 1.18f32,
            _ => 0.92f32,
        };
        let sensitivity = match intensity {
            0 => 1.35f32,
            2 => 0.92f32,
            _ => 1.12f32,
        };

        let global_cooldown = (self.sample_rate * 0.110) as u64;
        let kick_cooldown = (self.sample_rate * 0.165) as u64;
        let snare_cooldown = (self.sample_rate * 0.190) as u64;
        let rumble_cooldown = (self.sample_rate * 0.260) as u64;

        for frame in 0..max_frames {
            let base = frame * channels;
            let mono = if channels >= 2 {
                (samples[base] + samples[base + 1]) * 0.5
            } else {
                samples[base]
            };
            let mono = if mono.is_finite() { mono } else { 0.0 };

            let sub = self.sub_lpf.process(mono);
            let kick = self.kick_bpf.process(mono);
            let snare = self.snare_bpf.process(mono);

            self.sub_sq_acc += sub * sub;
            self.kick_sq_acc += kick * kick;
            self.snare_sq_acc += snare * snare;

            self.ring[self.ring_pos] = mono;
            self.ring_pos = (self.ring_pos + 1) & (FFT_SIZE - 1);
            self.hop_acc += 1;
            self.sample_clock += 1;

            if self.hop_acc >= HOP_SIZE {
                let inv_hop = 1.0f32 / (self.hop_acc as f32);
                let sub_rms = (self.sub_sq_acc * inv_hop).sqrt();
                let kick_rms = (self.kick_sq_acc * inv_hop).sqrt();
                let snare_rms = (self.snare_sq_acc * inv_hop).sqrt();
                self.sub_sq_acc = 0.0;
                self.kick_sq_acc = 0.0;
                self.snare_sq_acc = 0.0;
                self.hop_acc = 0;

                if emitted < max_events {
                    let (bass_flux, snare_flux) = self.spectral_flux();
                    self.sub_env += 0.035 * (sub_rms - self.sub_env);
                    self.kick_env += 0.05 * (kick_rms - self.kick_env);
                    self.snare_env += 0.06 * (snare_rms - self.snare_env);
                    self.flux_bass_avg += 0.055 * (bass_flux - self.flux_bass_avg);
                    self.flux_snare_avg += 0.065 * (snare_flux - self.flux_snare_avg);

                    let sub_delta = (sub_rms - self.prev_sub_rms).max(0.0);
                    let kick_delta = (kick_rms - self.prev_kick_rms).max(0.0);
                    let snare_delta = (snare_rms - self.prev_snare_rms).max(0.0);
                    self.prev_sub_rms = sub_rms;
                    self.prev_kick_rms = kick_rms;
                    self.prev_snare_rms = snare_rms;

                    let bass_score = bass_flux * 0.85 + (kick_delta + sub_delta * 1.1) * 3.0;
                    let bass_thresh = (self.flux_bass_avg * 2.35 + self.kick_env * 0.95).max(0.18) * sensitivity;
                    let snare_score = snare_flux * 0.9 + snare_delta * 2.8;
                    let snare_thresh = (self.flux_snare_avg * 2.85 + self.snare_env * 1.15).max(0.24) * sensitivity;

                    let global_ready = self.sample_clock.saturating_sub(self.last_any_sample) >= global_cooldown;
                    let kick_ready = self.sample_clock.saturating_sub(self.last_kick_sample) >= kick_cooldown;
                    let snare_ready = self.sample_clock.saturating_sub(self.last_snare_sample) >= snare_cooldown;
                    let rumble_ready = self.sample_clock.saturating_sub(self.last_rumble_sample) >= rumble_cooldown;

                    let emitted_event = if global_ready
                        && kick_ready
                        && bass_score > bass_thresh
                        && (kick_rms > 0.065 || sub_rms > 0.075)
                    {
                        let norm = ((bass_score - bass_thresh * 0.65) / (bass_thresh * 1.95)).clamp(0.0, 1.0);
                        let raw_strength = (0.34 + norm * 0.62) * gain;
                        let strength = raw_strength.clamp(0.30, 0.96);
                        let dur = (16.0 + norm * 12.0).round() as i32;
                        self.last_kick_sample = self.sample_clock;
                        self.last_any_sample = self.sample_clock;
                        Some((KIND_KICK, (strength * 1000.0).round() as i32, dur))
                    } else if mode == 1
                        && global_ready
                        && snare_ready
                        && snare_score > snare_thresh
                        && snare_rms > 0.060
                        && bass_score < bass_thresh * 0.75
                    {
                        let norm = ((snare_score - snare_thresh * 0.7) / (snare_thresh * 2.0)).clamp(0.0, 1.0);
                        let strength = ((0.24 + norm * 0.48) * gain).clamp(0.22, 0.72);
                        let dur = (8.0 + norm * 5.0).round() as i32;
                        self.last_snare_sample = self.sample_clock;
                        self.last_any_sample = self.sample_clock;
                        Some((KIND_SNARE, (strength * 1000.0).round() as i32, dur))
                    } else if global_ready
                        && rumble_ready
                        && sub_rms > (self.sub_env * 2.15).max(0.16) * sensitivity
                        && self.sample_clock.saturating_sub(self.last_kick_sample) >= kick_cooldown
                    {
                        let norm = ((sub_rms / (self.sub_env.max(0.06) * 3.0)) - 0.5).clamp(0.0, 1.0);
                        let strength = ((0.20 + norm * 0.30) * gain).clamp(0.20, 0.48);
                        let dur = (22.0 + norm * 12.0).round() as i32;
                        self.last_rumble_sample = self.sample_clock;
                        self.last_any_sample = self.sample_clock;
                        Some((KIND_RUMBLE, (strength * 1000.0).round() as i32, dur))
                    } else {
                        None
                    };

                    if let Some((kind, strength_x1000, duration_ms)) = emitted_event {
                        let o = emitted * 4;
                        out_events[o] = frame as i32;
                        out_events[o + 1] = kind;
                        out_events[o + 2] = strength_x1000;
                        out_events[o + 3] = duration_ms;
                        emitted += 1;
                    }
                }
            }
        }

        emitted
    }

    fn spectral_flux(&mut self) -> (f32, f32) {
        let pos = self.ring_pos;
        for i in 0..FFT_SIZE {
            let s = self.ring[(pos + i) & (FFT_SIZE - 1)];
            self.fft_re[i] = s * self.hann[i];
            self.fft_im[i] = 0.0;
        }
        fft_inplace(&mut self.fft_re, &mut self.fft_im, false);

        let bin_hz = self.sample_rate / (FFT_SIZE as f32);
        let bass_lo = (25.0 / bin_hz).floor().max(1.0) as usize;
        let bass_hi = (190.0 / bin_hz).ceil().min((FFT_SIZE / 2 - 1) as f32) as usize;
        let snare_lo = (250.0 / bin_hz).floor().max(bass_hi as f32) as usize;
        let snare_hi = (2600.0 / bin_hz).ceil().min((FFT_SIZE / 2 - 1) as f32) as usize;

        let mut bass_flux = 0.0f32;
        let mut snare_flux = 0.0f32;
        let mut bass_bins = 0usize;
        let mut snare_bins = 0usize;

        let norm_fft = 2.0f32 / (FFT_SIZE as f32);
        for bin in 1..(FFT_SIZE / 2) {
            let re = self.fft_re[bin];
            let im = self.fft_im[bin];
            let mag = (re * re + im * im).sqrt() * norm_fft;
            let comp = (1.0 + 6.0 * mag).ln();
            let prev = self.prev_mag[bin];
            self.prev_mag[bin] = comp;
            let diff = comp - prev;
            if diff > 0.0 {
                if bin >= bass_lo && bin <= bass_hi {
                    bass_flux += diff * if bin * (bin_hz as usize) < 100 { 1.25 } else { 1.0 };
                    bass_bins += 1;
                } else if bin >= snare_lo && bin <= snare_hi {
                    snare_flux += diff;
                    snare_bins += 1;
                }
            }
        }

        if bass_bins > 0 {
            bass_flux /= (bass_bins as f32).sqrt();
        }
        if snare_bins > 0 {
            snare_flux /= (snare_bins as f32).sqrt();
        }
        (bass_flux, snare_flux)
    }
}
