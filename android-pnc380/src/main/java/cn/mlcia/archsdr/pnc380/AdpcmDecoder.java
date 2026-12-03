package cn.mlcia.archsdr.pnc380;

import java.util.Arrays;

final class AdpcmDecoder {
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
    private static final byte[] SYNC = {'S', 'Y', 'N', 'C'};

    private int stepIndex;
    private int predictor;
    private int step;
    private int syncMatched;
    private int phase;
    private int syncCounter;
    private int syncBufferIndex;
    private final byte[] syncBuffer = new byte[4];

    byte[] decode(byte[] data, int length) {
        byte[] output = new byte[length * 4];
        int outputLength = 0;
        for (int i = 0; i < length; i++) {
            int value = data[i] & 0xFF;
            if (phase == 0) {
                if (value != (SYNC[syncMatched] & 0xFF)) syncMatched = 0;
                else syncMatched++;
                if (syncMatched == 4) {
                    syncBufferIndex = 0;
                    phase = 1;
                }
            } else if (phase == 1) {
                syncBuffer[syncBufferIndex++] = (byte) value;
                if (syncBufferIndex == 4) {
                    stepIndex = (short) ((syncBuffer[0] & 0xFF) | ((syncBuffer[1] & 0xFF) << 8));
                    predictor = (short) ((syncBuffer[2] & 0xFF) | ((syncBuffer[3] & 0xFF) << 8));
                    syncCounter = 1000;
                    phase = 2;
                }
            } else {
                int low = decodeNibble(value & 0x0F);
                output[outputLength++] = (byte) low;
                output[outputLength++] = (byte) (low >> 8);
                int high = decodeNibble((value >> 4) & 0x0F);
                output[outputLength++] = (byte) high;
                output[outputLength++] = (byte) (high >> 8);
                if (syncCounter == 0) {
                    syncMatched = 0;
                    phase = 0;
                } else {
                    syncCounter--;
                }
            }
        }
        return Arrays.copyOf(output, outputLength);
    }

    private int decodeNibble(int nibble) {
        stepIndex += INDEX_TABLE[nibble];
        stepIndex = Math.max(0, Math.min(88, stepIndex));
        int diff = step >> 3;
        if ((nibble & 1) != 0) diff += step >> 2;
        if ((nibble & 2) != 0) diff += step >> 1;
        if ((nibble & 4) != 0) diff += step;
        if ((nibble & 8) != 0) diff = -diff;
        predictor += diff;
        predictor = Math.max(-32768, Math.min(32767, predictor));
        step = STEP_TABLE[stepIndex];
        return predictor;
    }
}

