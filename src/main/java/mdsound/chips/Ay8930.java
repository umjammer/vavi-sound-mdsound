/*
 * license:BSD-3-Clause
 * copyright-holders:Couriersud
 *
 * additional modifications by tildearrow, Eulous, cam900 and Grauw for furnace (particularly AY8930 emulation)
 */

package mdsound.chips;

import java.util.Arrays;


/**
 * Microchip AY8930 Enhanced Programmable Sound Generator, with its expanded mode.
 * <p>
 * port of the ay8910 core furnace carries (MAME's, extended for the AY8930), cut down to the AY8930:
 * a second register bank (0x10..0x1f), 16 bit tone periods, 5 bit volumes, an envelope a channel,
 * a duty cycle a channel and an AND/OR masked noise. writing 0xAn / 0xBn to register 0x0d enters the
 * expanded mode (bank A / B).
 * <p>
 * the chip renders at clock / 4, one step a sample, the three channels mixed to mono as furnace does.
 */
public class Ay8930 {

    public static final int CHANNELS = 3;

    private static final int AY_AFINE = 0x00;
    private static final int AY_ACOARSE = 0x01;
    private static final int AY_BFINE = 0x02;
    private static final int AY_BCOARSE = 0x03;
    private static final int AY_CFINE = 0x04;
    private static final int AY_CCOARSE = 0x05;
    private static final int AY_NOISEPER = 0x06;
    private static final int AY_ENABLE = 0x07;
    private static final int AY_AVOL = 0x08;
    private static final int AY_BVOL = 0x09;
    private static final int AY_CVOL = 0x0a;
    private static final int AY_EAFINE = 0x0b;
    private static final int AY_EACOARSE = 0x0c;
    private static final int AY_EASHAPE = 0x0d;
    private static final int AY_PORTA = 0x0e;
    private static final int AY_PORTB = 0x0f;
    private static final int AY_EBFINE = 0x10;
    private static final int AY_EBCOARSE = 0x11;
    private static final int AY_ECFINE = 0x12;
    private static final int AY_ECCOARSE = 0x13;
    private static final int AY_EBSHAPE = 0x14;
    private static final int AY_ECSHAPE = 0x15;
    private static final int AY_ADUTY = 0x16;
    private static final int AY_BDUTY = 0x17;
    private static final int AY_CDUTY = 0x18;
    private static final int AY_NOISEAND = 0x19;
    private static final int AY_NOISEOR = 0x1a;

    /** duty cycle used for AY8930 expanded mode */
    private static final int[] DUTY_CYCLE = {
            0x80000000, // 3.125 %
            0xc0000000, // 6.25 %
            0xf0000000, // 12.50 %
            0xff000000, // 25.00 %
            0xffff0000, // 50.00 %
            0xffffff00, // 75.00 %
            0xfffffff0, // 87.50 %
            0xfffffffc, // 93.75 %
            0xfffffffe  // 96.875 %
    };

    /** the YM2149 tables, as furnace uses for the AY8930 (its own levels are not measured) */
    private static final int YM_R_UP = 630, YM_R_DOWN = 801;
    private static final int[] YM2149_RES = {
            73770, 37586, 27458, 21451, 15864, 12371, 8922, 6796,
            4763, 3521, 2403, 1737, 1123, 762, 438, 251
    };
    private static final int[] YM2149_ENV_RES = {
            103350, 73770, 52657, 37586, 32125, 27458, 24269, 21451,
            18447, 15864, 14009, 12371, 10506, 8922, 7787, 6796,
            5689, 4763, 4095, 3521, 2909, 2403, 2043, 1737,
            1397, 1123, 925, 762, 578, 438, 332, 251
    };

    private static class Tone {
        int period = 1;
        int volume;
        int duty;
        int count;
        int dutyCycle;
        int output;

        void reset() {
            period = 1;
            volume = 0;
            duty = 0;
            count = 0;
            dutyCycle = 0;
            output = 0;
        }

        void setPeriod(int fine, int coarse) {
            period = Math.max(1, (fine & 0xff) | ((coarse & 0xff) << 8));
        }
    }

    private static class Envelope {
        int period = 1;
        int count;
        int step;
        int volume;
        int hold, alternate, attack, holding;

        void reset() {
            period = 1;
            count = 0;
            step = 0;
            volume = 0;
            hold = 0;
            alternate = 0;
            attack = 0;
            holding = 0;
        }

        void setPeriod(int fine, int coarse) {
            period = Math.max(1, (fine & 0xff) | ((coarse & 0xff) << 8));
        }

        void setShape(int shape, int mask) {
            attack = (shape & 0x04) != 0 ? mask : 0x00;
            if ((shape & 0x08) == 0) {
                // if Continue = 0, map the shape to the equivalent one which has Continue = 1
                hold = 1;
                alternate = attack;
            } else {
                hold = shape & 0x01;
                alternate = shape & 0x02;
            }
            step = mask;
            holding = 0;
            volume = step ^ attack;
        }
    }

    private boolean active;
    private int registerLatch;
    private final int[] regs = new int[16 * 2];
    private final Tone[] tone = {new Tone(), new Tone(), new Tone()};
    private final Envelope[] envelope = {new Envelope(), new Envelope(), new Envelope()};
    private int prescaleNoise;
    private int noiseValue;
    private int countNoise;
    private int rng;
    private int noiseOut;
    private int mode;
    private final int[] volEnabled = new int[CHANNELS];

    private static final int ENV_STEP_MASK = 0x1f;
    /** 2 when the clock is halved (pin 26 low) */
    private int stepMul = 1;
    private int envStepMul = 2;

    private final int[] volTable = new int[16];
    private final int[] envTable = new int[32];

    private int clock;
    private final boolean[] muted = new boolean[CHANNELS];
    private final int[] lastOut = new int[CHANNELS];

    public Ay8930() {
        buildSingleTable(YM2149_RES, volTable);
        buildSingleTable(YM2149_ENV_RES, envTable);
    }

    /** AY8910_LEGACY_OUTPUT, normalized, then moved to 0 .. 8192 */
    private static void buildSingleTable(int[] res, int[] tab) {
        double rl = 1000;
        double[] temp = new double[res.length];
        double min = 10.0, max = 0.0;
        for (int j = 0; j < res.length; j++) {
            double rt = 1.0 / YM_R_DOWN + 1.0 / rl;
            double rw = 1.0 / res[j];
            rt += 1.0 / res[j];
            rw += 1.0 / YM_R_UP;
            rt += 1.0 / YM_R_UP;
            temp[j] = rw / rt;
            if (temp[j] < min) min = temp[j];
            if (temp[j] > max) max = temp[j];
        }
        for (int j = 0; j < res.length; j++) {
            tab[j] = (short) (16384 * (((temp[j] - min) / (max - min)) - 0.25) * 0.5);
        }
        // MAME's -0.25 leaves silence at -2048 a channel; furnace's output is DC free, so is this
        int zero = tab[0];
        for (int j = 0; j < res.length; j++) {
            tab[j] -= zero;
        }
    }

    /**
     * @param halfClock pin 26 low: the clock is halved
     * @return the chip's own sample rate, clock / 4
     */
    public int start(int clock, boolean halfClock) {
        this.clock = clock;
        stepMul = halfClock ? 2 : 1;
        envStepMul = (halfClock ? 2 : 1) << 1;
        reset();
        return clock / 4;
    }

    public int getClock() {
        return clock;
    }

    private boolean isExpandedMode() {
        return (mode & 0xe) == 0xa;
    }

    private int getRegisterBank() {
        return isExpandedMode() ? (mode & 0x1) << 4 : 0;
    }

    private boolean toneEnable(int chan) {
        return ((regs[AY_ENABLE] >> chan) & 1) != 0;
    }

    private boolean noiseEnable(int chan) {
        return ((regs[AY_ENABLE] >> (3 + chan)) & 1) != 0;
    }

    private int toneVolume(Tone t) {
        return t.volume & (isExpandedMode() ? 0x1f : 0x0f);
    }

    private int toneEnvelope(Tone t) {
        return (t.volume >> (isExpandedMode() ? 5 : 4)) & 1;
    }

    private int toneDuty(Tone t) {
        return isExpandedMode() ? ((t.duty & 0x8) != 0 ? 0x8 : (t.duty & 0xf)) : 0x4;
    }

    private int getEnvelopeChan(int chan) {
        return isExpandedMode() ? chan : 0;
    }

    private int noisePeriod() {
        return Math.max(1, isExpandedMode() ? (regs[AY_NOISEPER] & 0xff) : (regs[AY_NOISEPER] & 0x1f));
    }

    private int noiseOutput() {
        return isExpandedMode() ? noiseOut & 1 : rng & 1;
    }

    private void noiseRngTick() {
        // the AY8930 LFSR algorithm is slightly different, verified from manual
        rng = (rng >>> 1) | (((rng & 1) ^ ((rng >> 2) & 1)) << 16);
    }

    private void writeReg(int r, int v) {
        if ((r & 0xf) == AY_EASHAPE) // shared register
            r &= 0xf;
        regs[r] = v & 0xff;

        switch (r) {
        case AY_AFINE, AY_ACOARSE ->
                tone[0].setPeriod(regs[AY_AFINE], regs[AY_ACOARSE] & (isExpandedMode() ? 0xff : 0xf));
        case AY_BFINE, AY_BCOARSE ->
                tone[1].setPeriod(regs[AY_BFINE], regs[AY_BCOARSE] & (isExpandedMode() ? 0xff : 0xf));
        case AY_CFINE, AY_CCOARSE ->
                tone[2].setPeriod(regs[AY_CFINE], regs[AY_CCOARSE] & (isExpandedMode() ? 0xff : 0xf));
        case AY_NOISEPER, AY_ENABLE, AY_NOISEAND, AY_NOISEOR, AY_PORTA, AY_PORTB -> {
            // no action required
        }
        case AY_AVOL -> tone[0].volume = regs[AY_AVOL];
        case AY_BVOL -> tone[1].volume = regs[AY_BVOL];
        case AY_CVOL -> tone[2].volume = regs[AY_CVOL];
        case AY_EACOARSE, AY_EAFINE -> envelope[0].setPeriod(regs[AY_EAFINE], regs[AY_EACOARSE]);
        case AY_EASHAPE -> {
            int oldMode = mode;
            mode = (v >> 4) & 0xf;
            if (oldMode != mode) {
                if (((oldMode & 0xe) == 0xa) ^ ((mode & 0xe) == 0xa)) { // expanded mode in or out
                    for (int i = 0; i < AY_EASHAPE; i++) {
                        writeReg(i, 0);
                        writeReg(i + 0x10, 0);
                    }
                }
            }
            envelope[0].setShape(regs[AY_EASHAPE], ENV_STEP_MASK);
        }
        case AY_EBFINE, AY_EBCOARSE -> envelope[1].setPeriod(regs[AY_EBFINE], regs[AY_EBCOARSE]);
        case AY_ECFINE, AY_ECCOARSE -> envelope[2].setPeriod(regs[AY_ECFINE], regs[AY_ECCOARSE]);
        case AY_EBSHAPE -> envelope[1].setShape(regs[AY_EBSHAPE], ENV_STEP_MASK);
        case AY_ECSHAPE -> envelope[2].setShape(regs[AY_ECSHAPE], ENV_STEP_MASK);
        case AY_ADUTY -> tone[0].duty = regs[AY_ADUTY];
        case AY_BDUTY -> tone[1].duty = regs[AY_BDUTY];
        case AY_CDUTY -> tone[2].duty = regs[AY_CDUTY];
        default -> regs[r] = 0; // reserved, set as 0
        }
    }

    /** @param addr 0: address, 1: data */
    public void writeYm(int addr, int data) {
        data &= 0xff;
        if ((addr & 1) != 0) {
            if (active) {
                writeReg(registerLatch + getRegisterBank(), data);
            }
        } else {
            active = (data >> 4) == 0; // mask programmed 4-bit code
            if (active) {
                registerLatch = data & 0x0f;
            }
        }
    }

    /** a VGM register write: latch the register, then write the data */
    public void write(int reg, int data) {
        writeYm(0, reg);
        writeYm(1, data);
    }

    public void reset() {
        active = false;
        registerLatch = 0;
        rng = 0x1ffff;
        mode = 0; // ay-3-8910 compatible mode
        noiseValue = 0;
        noiseOut = 0;
        Arrays.fill(regs, 0);
        for (int chan = 0; chan < CHANNELS; chan++) {
            tone[chan].reset();
            envelope[chan].reset();
        }
        countNoise = 0;
        prescaleNoise = 0;
        for (int i = 0; i < AY_PORTA; i++)
            writeReg(i, 0);
    }

    /** one step of advance (clock / 4 periods), three channel outputs into out */
    private void step(int advance, int[] out) {
        for (int chan = 0; chan < CHANNELS; chan++) {
            Tone t = tone[chan];
            int period = Math.max(1, t.period) * (stepMul << 1);
            t.count += advance << (isExpandedMode() ? 5 : 0);
            if (t.count >= period) {
                t.dutyCycle = (t.dutyCycle - (t.count / period)) & 0x1f;
                t.output = isExpandedMode() ? (DUTY_CYCLE[toneDuty(t)] >>> t.dutyCycle) & 1 : t.dutyCycle & 1;
                t.count = t.count % period;
            }
        }

        int periodNoise = noisePeriod() * stepMul;
        countNoise += advance;
        if (countNoise >= periodNoise) {
            // toggle the prescaler output. Noise is no different to channels.
            countNoise = 0;
            prescaleNoise = (prescaleNoise + 1) & 3;
            if (isExpandedMode()) {
                // a counter whose period is determined by the LFSR, AND/OR masked:
                // the least significant byte of the LFSR is ANDed with the AND mask, then ORed with the OR mask
                noiseValue = (short) (noiseValue + 1);
                if (noiseValue >= (((rng & 0xff) & (regs[AY_NOISEAND] & 0xff)) | (regs[AY_NOISEOR] & 0xff))) {
                    noiseValue = 0;
                    // a 1 bit latch is flipped: the noise output
                    noiseOut ^= 1;
                    noiseRngTick();
                }
            } else if (prescaleNoise == 0) {
                noiseRngTick();
            }
        }

        for (int chan = 0; chan < CHANNELS; chan++) {
            volEnabled[chan] = (tone[chan].output | (toneEnable(chan) ? 1 : 0)) & (noiseOutput() | (noiseEnable(chan) ? 1 : 0));
        }

        // update envelope
        for (int chan = 0; chan < (isExpandedMode() ? CHANNELS : 1); chan++) {
            Envelope e = envelope[chan];
            if (e.holding == 0) {
                int period = Math.max(1, e.period) * envStepMul;
                e.count += advance;
                if (e.count >= period) {
                    e.count %= period;
                    e.step--;

                    // check envelope current position
                    if (e.step < 0) {
                        if (e.hold != 0) {
                            if (e.alternate != 0)
                                e.attack ^= ENV_STEP_MASK;
                            e.holding = 1;
                            e.step = 0;
                        } else {
                            // if CountEnv has looped an odd number of times (usually 1), invert the output.
                            if (e.alternate != 0 && (e.step & (ENV_STEP_MASK + 1)) != 0)
                                e.attack ^= ENV_STEP_MASK;
                            e.step &= ENV_STEP_MASK;
                        }
                    }
                }
            }
            e.volume = e.step ^ e.attack;
        }

        for (int chan = 0; chan < CHANNELS; chan++) {
            Tone t = tone[chan];
            if (toneEnvelope(t) != 0) {
                int envVolume = envelope[getEnvelopeChan(chan)].volume;
                if (!isExpandedMode()) {
                    envVolume >>= 1;
                    out[chan] = volTable[volEnabled[chan] != 0 ? envVolume : 0];
                } else {
                    out[chan] = envTable[volEnabled[chan] != 0 ? envVolume : 0];
                }
            } else {
                if (isExpandedMode())
                    out[chan] = envTable[volEnabled[chan] != 0 ? toneVolume(t) : 0];
                else
                    out[chan] = volTable[volEnabled[chan] != 0 ? toneVolume(t) : 0];
            }
        }
    }

    private final int[] out = new int[CHANNELS];

    /** renders at the chip's own rate, {@link #start} returned it */
    public void update(int[][] outputs, int samples) {
        for (int i = 0; i < samples; i++) {
            step(1, out);
            int sum = 0;
            for (int ch = 0; ch < CHANNELS; ch++) {
                lastOut[ch] = out[ch];
                if (!muted[ch]) sum += out[ch];
            }
            outputs[0][i] = sum;
            outputs[1][i] = sum;
        }
    }

    public void setMuteMask(int muteMask) {
        for (int ch = 0; ch < CHANNELS; ch++)
            muted[ch] = ((muteMask >> ch) & 1) != 0;
    }

    // for views

    public boolean isExpanded() {
        return isExpandedMode();
    }

    /** @param r 0..0x1f, 0x10.. the expanded bank */
    public int getRegister(int r) {
        return regs[r & 0x1f];
    }

    public int getTonePeriod(int ch) {
        return tone[ch].period;
    }

    public int getToneVolume(int ch) {
        return toneVolume(tone[ch]);
    }

    public boolean isToneEnvelope(int ch) {
        return toneEnvelope(tone[ch]) != 0;
    }

    public int getDuty(int ch) {
        return toneDuty(tone[ch]);
    }

    public int getEnvelopeVolume(int ch) {
        return envelope[getEnvelopeChan(ch)].volume;
    }

    public int getLastOutput(int ch) {
        return lastOut[ch];
    }
}
