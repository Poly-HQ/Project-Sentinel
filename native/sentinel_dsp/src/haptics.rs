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
    full_sq_acc: f32,
    hann: [f32; FFT_SIZE],
    prev_mag: [f32; FFT_SIZE / 2],
    fft_re: [f32; FFT_SIZE],
    fft_im: [f32; FFT_SIZE],
    sub_env: f32,
    kick_env: f32,
    snare_env: f32,
    flux_bass_avg: f32,
    flux_snare_avg: f32,
    bass_ratio_ema: f32,
    sub_density_ema: f32,
    rhythm_score: f32,
    last_kick_interval: f32,
    dance_factor: f32,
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
            full_sq_acc: 0.0,
            hann,
            prev_mag: [0.0; FFT_SIZE / 2],
            fft_re: [0.0; FFT_SIZE],
            fft_im: [0.0; FFT_SIZE],
            sub_env: 0.015,
            kick_env: 0.015,
            snare_env: 0.015,
            flux_bass_avg: 0.08,
            flux_snare_avg: 0.08,
            bass_ratio_ema: 0.30,
            sub_density_ema: 0.0,
            rhythm_score: 0.0,
            last_kick_interval: 0.0,
            dance_factor: 0.0,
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
        self.full_sq_acc = 0.0;
        self.prev_mag = [0.0; FFT_SIZE / 2];
        self.sub_env = 0.015;
        self.kick_env = 0.015;
        self.snare_env = 0.015;
        self.flux_bass_avg = 0.08;
        self.flux_snare_avg = 0.08;
        self.bass_ratio_ema = 0.30;
        self.sub_density_ema = 0.0;
        self.rhythm_score = 0.0;
        self.last_kick_interval = 0.0;
        self.dance_factor = 0.0;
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
            0 => 0.50f32,
            2 => 0.95f32,
            _ => 0.72f32,
        };
        let sensitivity = match intensity {
            0 => 1.40f32,
            2 => 0.95f32,
            _ => 1.15f32,
        };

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
            self.full_sq_acc += mono * mono;

            self.ring[self.ring_pos] = mono;
            self.ring_pos = (self.ring_pos + 1) & (FFT_SIZE - 1);
            self.hop_acc += 1;
            self.sample_clock += 1;

            if self.hop_acc >= HOP_SIZE {
                let inv_hop = 1.0f32 / (self.hop_acc as f32);
                let sub_rms = (self.sub_sq_acc * inv_hop).sqrt();
                let kick_rms = (self.kick_sq_acc * inv_hop).sqrt();
                let snare_rms = (self.snare_sq_acc * inv_hop).sqrt();
                let full_rms = (self.full_sq_acc * inv_hop).sqrt();
                self.sub_sq_acc = 0.0;
                self.kick_sq_acc = 0.0;
                self.snare_sq_acc = 0.0;
                self.full_sq_acc = 0.0;
                self.hop_acc = 0;

                if emitted < max_events {
                    let (bass_flux, snare_flux) = self.spectral_flux();
                    self.sub_env += 0.035 * (sub_rms - self.sub_env);
                    self.kick_env += 0.05 * (kick_rms - self.kick_env);
                    self.snare_env += 0.06 * (snare_rms - self.snare_env);
                    self.flux_bass_avg += 0.055 * (bass_flux - self.flux_bass_avg);
                    self.flux_snare_avg += 0.065 * (snare_flux - self.flux_snare_avg);

                    let sub_ratio = (sub_rms / (full_rms + 0.04)).clamp(0.0, 1.0);
                    self.bass_ratio_ema += 0.008 * (sub_ratio - self.bass_ratio_ema);
                    let sub_hot = if sub_rms > 0.26 && sub_ratio > 0.62 { 1.0f32 } else { 0.0f32 };
                    self.sub_density_ema += 0.010 * (sub_hot - self.sub_density_ema);
                    let since_kick_sec = (self.sample_clock.saturating_sub(self.last_kick_sample) as f32) / self.sample_rate;
                    if since_kick_sec > 0.75 {
                        self.rhythm_score = (self.rhythm_score - 0.0045).max(0.0);
                    }
                    let sub_dom = ((self.bass_ratio_ema - 0.54) / 0.28).clamp(0.0, 1.0);
                    let boost_dom = ((self.sub_density_ema - 0.30) / 0.45).clamp(0.0, 1.0);
                    let raw_target = (sub_dom * (0.55 + 0.45 * self.rhythm_score) + boost_dom * 0.35).clamp(0.0, 1.0);
                    let target_dance = if mode == 2 { 1.0 } else { raw_target };
                    let rate = if target_dance > self.dance_factor { 0.014 } else { 0.008 };
                    self.dance_factor += rate * (target_dance - self.dance_factor);
                    let df = if mode == 2 { 1.0 } else { self.dance_factor.clamp(0.0, 1.0) };

                    let global_cooldown = (self.sample_rate * (0.175 - 0.045 * df)) as u64;
                    let kick_cooldown = (self.sample_rate * (0.240 - 0.075 * df)) as u64;
                    let snare_cooldown = (self.sample_rate * (0.260 - 0.040 * df)) as u64;
                    let rumble_cooldown = (self.sample_rate * (0.420 - 0.140 * df)) as u64;

                    let sub_delta = (sub_rms - self.prev_sub_rms).max(0.0);
                    let kick_delta = (kick_rms - self.prev_kick_rms).max(0.0);
                    let snare_delta = (snare_rms - self.prev_snare_rms).max(0.0);
                    self.prev_sub_rms = sub_rms;
                    self.prev_kick_rms = kick_rms;
                    self.prev_snare_rms = snare_rms;

                    let bass_score = bass_flux * 0.85 + (kick_delta + sub_delta * 1.1) * 3.0;
                    let bass_mult = 2.75 - 0.50 * df;
                    let kick_env_mult = 1.15 - 0.27 * df;
                    let bass_floor = 0.24 - 0.07 * df;
                    let bass_thresh = (self.flux_bass_avg * bass_mult + self.kick_env * kick_env_mult).max(bass_floor) * sensitivity;
                    let kick_rms_gate = 0.095 - 0.025 * df;
                    let sub_rms_gate = 0.115 - 0.030 * df;
                    let kick_gain = gain * (0.85 + 0.30 * df);
                    let snare_score = snare_flux * 0.9 + snare_delta * 2.8;
                    let snare_thresh = (self.flux_snare_avg * 3.20 + self.snare_env * 1.35).max(0.30) * sensitivity;
                    let rumble_gate = (self.sub_env * (2.35 - 0.35 * df)).max(0.24 - 0.04 * df) * sensitivity;
                    let heavy_kick_thresh = (self.flux_bass_avg * 2.6 + self.kick_env * 1.05).max(0.22);

                    let global_ready = self.sample_clock.saturating_sub(self.last_any_sample) >= global_cooldown;
                    let kick_ready = self.sample_clock.saturating_sub(self.last_kick_sample) >= kick_cooldown;
                    let snare_ready = self.sample_clock.saturating_sub(self.last_snare_sample) >= snare_cooldown;
                    let rumble_ready = self.sample_clock.saturating_sub(self.last_rumble_sample) >= rumble_cooldown;

                    let emitted_event = if global_ready
                        && kick_ready
                        && bass_score > bass_thresh
                        && (kick_rms > kick_rms_gate || sub_rms > sub_rms_gate)
                    {
                        if self.last_kick_sample > 0 {
                            let ioi = (self.sample_clock.saturating_sub(self.last_kick_sample) as f32) / self.sample_rate;
                            if sub_rms > 0.16 && bass_score > heavy_kick_thresh && (0.34..=0.58).contains(&ioi) {
                                let consistent = self.last_kick_interval > 0.0
                                    && (ioi - self.last_kick_interval).abs() < 0.055;
                                let bump = if consistent { 0.24 } else { 0.08 };
                                self.rhythm_score = (self.rhythm_score + bump).min(1.0);
                                self.last_kick_interval = ioi;
                            } else if ioi > 0.90 {
                                self.rhythm_score = (self.rhythm_score - 0.15).max(0.0);
                                self.last_kick_interval = 0.0;
                            }
                        }
                        let norm = ((bass_score - bass_thresh * 0.65) / (bass_thresh * 1.95)).clamp(0.0, 1.0);
                        let strength = ((0.26 + norm * 0.58) * kick_gain).clamp(0.22, 0.96);
                        let dur = (14.0 + norm * 9.0 + df * 7.0).round() as i32;
                        self.last_kick_sample = self.sample_clock;
                        self.last_any_sample = self.sample_clock;
                        Some((KIND_KICK, (strength * 1000.0).round() as i32, dur))
                    } else if mode != 0
                        && global_ready
                        && snare_ready
                        && snare_score > snare_thresh
                        && snare_rms > 0.095
                        && bass_score < bass_thresh * 0.75
                    {
                        let norm = ((snare_score - snare_thresh * 0.7) / (snare_thresh * 2.0)).clamp(0.0, 1.0);
                        let strength = ((0.20 + norm * 0.38) * gain).clamp(0.18, 0.58);
                        let dur = (8.0 + norm * 5.0).round() as i32;
                        self.last_snare_sample = self.sample_clock;
                        self.last_any_sample = self.sample_clock;
                        Some((KIND_SNARE, (strength * 1000.0).round() as i32, dur))
                    } else if df >= 0.65
                        && global_ready
                        && rumble_ready
                        && sub_rms > rumble_gate
                        && self.sample_clock.saturating_sub(self.last_kick_sample) >= kick_cooldown
                    {
                        let norm = ((sub_rms / (self.sub_env.max(0.06) * 3.0)) - 0.5).clamp(0.0, 1.0);
                        let strength = ((0.20 + norm * 0.34 + (df - 0.65).max(0.0) * 0.35) * gain).clamp(0.18, 0.64);
                        let dur = (22.0 + norm * 14.0 + df * 8.0).round() as i32;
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
