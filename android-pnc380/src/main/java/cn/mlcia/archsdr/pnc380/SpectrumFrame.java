package cn.mlcia.archsdr.pnc380;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

final class SpectrumFrame {
    private static final int[] INDEX_TABLE = {
            -1, -1, -1, -1, 2, 4, 6, 8,
            -1, -1, -1, -1, 2, 4, 6, 8
    };
    private static final int[] STEP_TABLE = {
            7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31,
            34, 37, 41, 45, 50, 55, 60, 66, 73, 80, 88, 97, 107, 118,
            130, 143, 157, 173, 190, 209, 230, 253, 279, 307, 337, 371,
            408, 449, 494, 544, 598, 658, 724, 796, 876, 963, 1060,
            1166, 1282, 1411, 1552, 1707, 1878, 2066, 2272, 2499, 2749,
            3024, 3327, 3660, 4026, 4428, 4871, 5358, 5894, 6484, 7132,
            7845, 8630, 9493, 10442, 11487, 12635, 13899, 15289, 16818,
            18500, 20350, 22385, 24623, 27086, 29794, 32767
    };
    private static final int FFT_PAD_SAMPLES = 10;

    final float[] levels;
    final long centerFrequency;
    final int sampleRate;
    final int fftSize;

    private SpectrumFrame(float[] levels, long centerFrequency, int sampleRate, int fftSize) {
        this.levels = levels;
        this.centerFrequency = centerFrequency;
        this.sampleRate = sampleRate;
        this.fftSize = fftSize;
    }

    static SpectrumFrame decode(byte[] data, String compression, long centerFrequency,
                                int sampleRate, int fftSize) throws Exception {
        if (data == null || data.length == 0) throw new Exception("频谱数据为空");
        float[] values;
        if ("none".equalsIgnoreCase(compression)) {
            int count = data.length / 4;
            ByteBuffer buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
            values = new float[count];
            for (int i = 0; i < count; i++) values[i] = buffer.getFloat();
        } else {
            short[] decoded = decodeRawAdpcm(data);
            int count = Math.max(0, decoded.length - FFT_PAD_SAMPLES);
            if (fftSize > 0) count = Math.min(count, fftSize);
            values = new float[count];
            for (int i = 0; i < count; i++) values[i] = decoded[i + FFT_PAD_SAMPLES] / 100f;
        }
        if (values.length == 0) throw new Exception("频谱解码失败");
        return new SpectrumFrame(values, centerFrequency, sampleRate, fftSize);
    }

    private static short[] decodeRawAdpcm(byte[] data) {
        short[] output = new short[data.length * 2];
        int stepIndex = 0;
        int predictor = 0;
        int step = 0;
        int outputIndex = 0;
        for (byte value : data) {
            int unsigned = value & 0xFF;
            int low = decodeNibble(unsigned & 0x0F, stepIndex, predictor, step);
            stepIndex = low >>> 24;
            predictor = (short) low;
            step = STEP_TABLE[stepIndex];
            output[outputIndex++] = (short) predictor;

            int high = decodeNibble((unsigned >> 4) & 0x0F, stepIndex, predictor, step);
            stepIndex = high >>> 24;
            predictor = (short) high;
            step = STEP_TABLE[stepIndex];
            output[outputIndex++] = (short) predictor;
        }
        return Arrays.copyOf(output, outputIndex);
    }

    private static int decodeNibble(int nibble, int stepIndex, int predictor, int step) {
        stepIndex = Math.max(0, Math.min(88, stepIndex + INDEX_TABLE[nibble]));
        int diff = step >> 3;
        if ((nibble & 1) != 0) diff += step >> 2;
        if ((nibble & 2) != 0) diff += step >> 1;
        if ((nibble & 4) != 0) diff += step;
        if ((nibble & 8) != 0) diff = -diff;
        predictor = Math.max(-32768, Math.min(32767, predictor + diff));
        return (stepIndex << 24) | (predictor & 0xFFFF);
    }
}
