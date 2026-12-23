use core::f32::consts::PI;

pub fn fft_inplace(re: &mut [f32], im: &mut [f32], inverse: bool) {
    let n = re.len();
    if n <= 1 || n != im.len() || !n.is_power_of_two() {
        return;
    }

    let mut j = 0usize;
    for i in 1..n {
        let mut bit = n >> 1;
        while (j & bit) != 0 {
            j ^= bit;
            bit >>= 1;
        }
        j ^= bit;
        if i < j {
            re.swap(i, j);
            im.swap(i, j);
        }
    }

    let sign = if inverse { 1.0f32 } else { -1.0f32 };
    let mut len = 2usize;
    while len <= n {
        let half = len >> 1;
        let angle = sign * (2.0 * PI) / (len as f32);
        let (w_step_i, w_step_r) = angle.sin_cos();
        let mut start = 0usize;
        while start < n {
            let mut wr = 1.0f32;
            let mut wi = 0.0f32;
            for k in 0..half {
                let a = start + k;
                let b = a + half;
                let rb = re[b];
                let ib = im[b];
                let tr = rb * wr - ib * wi;
                let ti = rb * wi + ib * wr;
                let ra = re[a];
                let ia = im[a];
                re[b] = ra - tr;
                im[b] = ia - ti;
                re[a] = ra + tr;
                im[a] = ia + ti;
                let next_wr = wr * w_step_r - wi * w_step_i;
                let next_wi = wr * w_step_i + wi * w_step_r;
                wr = next_wr;
                wi = next_wi;
            }
            start += len;
        }
        len <<= 1;
    }

    if inverse {
        let scale = 1.0f32 / (n as f32);
        for i in 0..n {
            re[i] *= scale;
            im[i] *= scale;
        }
    }
}
