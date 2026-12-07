import math

class ToneDecoder:
    CTCSS_TONES = [
        67.0, 69.3, 71.9, 74.4, 77.0, 79.7, 82.5, 85.4,
        88.5, 91.5, 94.8, 97.4, 100.0, 103.5, 107.2, 110.9,
        114.8, 118.8, 123.0, 127.3, 131.8, 136.5, 141.3, 146.2,
        151.4, 156.7, 159.8, 162.2, 165.5, 167.9, 171.3, 173.8,
        177.3, 179.9, 183.5, 186.2, 189.9, 192.8, 196.6, 199.5,
        203.5, 206.5, 210.7, 218.1, 225.7, 229.1, 233.6, 241.8,
        250.3, 254.1,
    ]
    DCS_LABELS = [
        '023','025','026','031','032','036','043','047','051','053','054','065','071','072','073','074',
        '114','115','116','122','125','131','132','134','143','145','152','155','156','162','165','172',
        '174','205','212','223','225','226','243','244','245','246','251','252','255','261','263','265',
        '266','271','274','306','311','315','325','331','332','343','346','351','356','364','365','371',
        '411','412','413','423','431','432','445','446','452','454','455','462','464','465','466','503',
        '506','516','523','526','532','546','565','606','612','624','627','631','632','654','662','664',
        '703','712','723','731','732','734','743','754',
    ]

    def __init__(self, rate=48000):
        self.rate = rate
        self.dcs_codes = [int(x, 8) for x in self.DCS_LABELS]
        self.reset()

    def reset(self):
        self.buffer = []
        self.ctcss_hz = None
        self.ctcss_snr = 0.0
        self.ctcss_hits = 0
        self.ctcss_last = None
        self.dcs_code = None
        self.dcs_inverted = False
        self.dc_alpha = max(0.9, 1.0 - 2.0 * math.pi * 5.0 / self.rate)
        self.dc_x1 = 0.0
        self.dc_y1 = 0.0
        wc = math.tan(math.pi * 300.0 / self.rate)
        wc2 = wc * wc
        norm = 1.0 / (1.0 + math.sqrt(2.0) * wc + wc2)
        self.b0 = wc2 * norm
        self.b1 = 2.0 * self.b0
        self.b2 = self.b0
        self.a0 = 2.0 * (wc2 - 1.0) * norm
        self.a1 = (1.0 - math.sqrt(2.0) * wc + wc2) * norm
        self.lx1 = self.lx2 = self.ly1 = self.ly2 = 0.0
        self.last_bit = 0
        self.prev_input = 0
        self.pll_phase = 0
        self.pll_inc = int(134.4 / self.rate * 4294967296.0)
        self.shift_reg = 0
        self.total_bits = 0
        self.match_code = -1
        self.match_inv = 0
        self.match_count = 0
        self.bits_since_match = -1
        self.dcs_confirmed = False
        self.dcs_confirmed_code = -1
        self.dcs_confirmed_inv = 0

    def _find_dcs_code(self, shift_reg):
        data12 = (shift_reg >> 11) & 0xFFF
        if (data12 & 0xE00) == 0x800:
            code9 = data12 & 0x1FF
            if code9 in self.dcs_codes:
                return self.dcs_codes.index(code9), 0
        comp = (shift_reg ^ 0x7FFFFF) & 0x7FFFFF
        data12 = (comp >> 11) & 0xFFF
        if (data12 & 0xE00) == 0x800:
            code9 = data12 & 0x1FF
            if code9 in self.dcs_codes:
                return self.dcs_codes.index(code9), 1
        return None

    def _dcs_check(self):
        if self.total_bits < 23:
            return
        if self.bits_since_match >= 0:
            self.bits_since_match += 1
            if self.bits_since_match < 23:
                return
        found = self._find_dcs_code(self.shift_reg & 0x7FFFFF)
        if found:
            idx, inv = found
            if self.bits_since_match == 23 and idx == self.match_code and inv == self.match_inv:
                self.match_count += 1
            else:
                self.match_code = idx
                self.match_inv = inv
                self.match_count = 1
            self.bits_since_match = 0
            if self.match_count >= 3:
                self.dcs_confirmed = True
                self.dcs_confirmed_code = idx
                self.dcs_confirmed_inv = inv
        elif self.bits_since_match >= 23:
            self.match_code = -1
            self.match_count = 0
            self.bits_since_match = -1

    def _process_dcs_samples(self, pcm):
        for sample in pcm:
            x = float(sample)
            y = x - self.dc_x1 + self.dc_alpha * self.dc_y1
            self.dc_x1 = x
            self.dc_y1 = y
            out = (self.b0 * y + self.b1 * self.lx1 + self.b2 * self.lx2
                   - self.a0 * self.ly1 - self.a1 * self.ly2)
            self.lx2, self.lx1 = self.lx1, y
            self.ly2, self.ly1 = self.ly1, out
            if out > 500.0:
                bit = 1
            elif out < -500.0:
                bit = 0
            else:
                bit = self.last_bit
            if bit != self.prev_input:
                phase = self.pll_phase
                err = phase if phase < 0x80000000 else phase - 0x100000000
                self.pll_phase = (self.pll_phase - (err >> 2)) & 0xFFFFFFFF
            self.prev_input = bit
            prev = self.pll_phase
            self.pll_phase = (self.pll_phase + self.pll_inc) & 0xFFFFFFFF
            if prev < 0x80000000 <= self.pll_phase:
                self.shift_reg = ((self.shift_reg >> 1) | (bit << 22)) & 0x7FFFFF
                self.total_bits += 1
                self._dcs_check()
            self.last_bit = bit

    def _goertzel_power(self, samples, freq):
        coeff = 2.0 * math.cos(2.0 * math.pi * freq / self.rate)
        q1 = q2 = 0.0
        for sample in samples:
            q0 = coeff * q1 - q2 + float(sample)
            q2, q1 = q1, q0
        return q1 * q1 + q2 * q2 - coeff * q1 * q2

    def _analyze_ctcss(self):
        powers = [self._goertzel_power(self.buffer, f) for f in self.CTCSS_TONES]
        peak_idx = max(range(len(powers)), key=powers.__getitem__)
        peak = max(0.0, powers[peak_idx])
        others = [p for i, p in enumerate(powers) if i != peak_idx]
        floor = sum(max(1.0, p) for p in others) / max(1, len(others))
        snr = 10.0 * math.log10(max(1.0, peak) / floor)
        candidate = self.CTCSS_TONES[peak_idx] if snr >= 10.0 else None
        if candidate is not None and candidate == self.ctcss_last:
            self.ctcss_hits += 1
        else:
            self.ctcss_last = candidate
            self.ctcss_hits = 1 if candidate is not None else 0
        if candidate is not None and self.ctcss_hits >= 2:
            self.ctcss_hz = candidate
            self.ctcss_snr = snr
        elif candidate is None:
            self.ctcss_hz = None
            self.ctcss_snr = 0.0

    def process(self, pcm, available=True):
        if not available:
            self.reset()
            return
        self.buffer.extend(int(x) for x in pcm)
        self._process_dcs_samples(pcm)
        if len(self.buffer) >= self.rate:
            self._analyze_ctcss()
            del self.buffer[:-self.rate // 2]

    def snapshot(self, enabled, available):
        dcs = None
        if self.dcs_confirmed and 0 <= self.dcs_confirmed_code < len(self.DCS_LABELS):
            dcs = 'DCS ' + self.DCS_LABELS[self.dcs_confirmed_code] + ('I' if self.dcs_confirmed_inv else 'N')
        return {
            'enabled': bool(enabled),
            'available': bool(available),
            'ctcss': self.ctcss_hz,
            'ctcssSnr': round(self.ctcss_snr, 1) if self.ctcss_hz else 0.0,
            'dcs': dcs,
        }
