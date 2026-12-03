/*
 * Mednafen - Multi-system Emulator
 *
 * This program is free software; you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation; either version 2 of the License, or
 * (at your option) any later version.
 */

package mdsound.chips;

import java.util.Arrays;


/**
 * Nintendo Virtual Boy VSU (VSU-VUE), 5 wavetable channels and a noise one.
 * <p>
 * port of libvgm's emu/cores/vsu.c (from Mednafen). the chip runs at its own rate, clock / 120:
 * 120 clocks a sample, as VGMs give a 5 MHz clock.
 */
public class Vsu {

    public static final int CHANNELS = 6;

    private static final int[] TAP_LUT = {15 - 1, 11 - 1, 14 - 1, 5 - 1, 9 - 1, 7 - 1, 10 - 1, 12 - 1};

    // unsigned char / unsigned short in mednafen
    private final int[] intlControl = new int[6];
    private final int[] leftLevel = new int[6];
    private final int[] rightLevel = new int[6];
    private final int[] frequency = new int[6];
    /** channel 5/6 extra functionality tacked on too */
    private final int[] envControl = new int[6];
    private final int[] ramAddress = new int[6];
    private int sweepControl;
    private final int[][] waveData = new int[5][0x20];
    private final int[] modData = new int[0x20];

    private final int[] effFreq = new int[6];
    private final int[] envelope = new int[6];
    private final int[] wavePos = new int[6];
    private int modWavePos;

    private final int[] latcherClockDivider = new int[6];
    private final int[] freqCounter = new int[6];
    private final int[] intervalCounter = new int[6];
    private final int[] envelopeCounter = new int[6];
    private int sweepModCounter;

    private final int[] effectsClockDivider = new int[6];
    private final int[] intervalClockDivider = new int[6];
    private final int[] envelopeClockDivider = new int[6];
    private int sweepModClockDivider;

    private int noiseLatcherClockDivider;
    private int noiseLatcher;

    private int lfsr;

    private int clock;
    private int sampleRate;
    private final boolean[] muted = new boolean[6];

    /** @return the chip's own sample rate */
    public int start(int clock) {
        this.clock = clock;
        // 20 MHz / 480 = 41.667 kHz, VGMs use 5 MHz / 120
        this.sampleRate = clock / 120;
        setMuteMask(0);
        reset();
        return sampleRate;
    }

    public int getClock() {
        return clock;
    }

    public void reset() {
        sweepControl = 0;
        sweepModCounter = 0;
        sweepModClockDivider = 1;

        for (int ch = 0; ch < 6; ch++) {
            intlControl[ch] = 0;
            leftLevel[ch] = 0;
            rightLevel[ch] = 0;
            frequency[ch] = 0;
            envControl[ch] = 0;
            ramAddress[ch] = 0;

            effFreq[ch] = 0;
            envelope[ch] = 0;
            wavePos[ch] = 0;
            freqCounter[ch] = 0;
            intervalCounter[ch] = 0;
            envelopeCounter[ch] = 0;

            effectsClockDivider[ch] = 4800;
            intervalClockDivider[ch] = 4;
            envelopeClockDivider[ch] = 4;

            latcherClockDivider[ch] = 120;
        }

        noiseLatcherClockDivider = 120;
        noiseLatcher = 0;

        for (int[] w : waveData) Arrays.fill(w, 0);
        Arrays.fill(modData, 0);
    }

    /** @param a the register address as a VGM gives it: the byte address &gt;&gt; 2 */
    public void write(int a, int v) {
        a <<= 2;
        a &= 0x7ff;
        v &= 0xff;

        if (a < 0x280) {
            waveData[a >> 7][(a >> 2) & 0x1f] = v & 0x3f;
        } else if (a < 0x400) {
            modData[(a >> 2) & 0x1f] = v;
        } else if (a < 0x600) {
            int ch = (a >> 6) & 0xf;

            if (ch > 5) {
                if (a == 0x580 && (v & 1) != 0) {
                    for (int i = 0; i < 6; i++)
                        intlControl[i] &= ~0x80;
                }
            } else {
                switch ((a >> 2) & 0xf) {
                case 0x0:
                    intlControl[ch] = v & ~0x40;

                    if ((v & 0x80) != 0) {
                        effFreq[ch] = frequency[ch];
                        if (ch == 5)
                            freqCounter[ch] = 10 * (2048 - effFreq[ch]);
                        else
                            freqCounter[ch] = 2048 - effFreq[ch];
                        intervalCounter[ch] = (v & 0x1f) + 1;
                        envelopeCounter[ch] = (envControl[ch] & 0x7) + 1;

                        if (ch == 4) {
                            sweepModCounter = (sweepControl >> 4) & 7;
                            sweepModClockDivider = (sweepControl & 0x80) != 0 ? 8 : 1;
                            modWavePos = 0;
                        }

                        wavePos[ch] = 0;

                        if (ch == 5)
                            lfsr = 1;

                        effectsClockDivider[ch] = 4800;
                        intervalClockDivider[ch] = 4;
                        envelopeClockDivider[ch] = 4;
                    }
                    break;
                case 0x1:
                    leftLevel[ch] = (v >> 4) & 0xf;
                    rightLevel[ch] = v & 0xf;
                    break;
                case 0x2:
                    frequency[ch] = (frequency[ch] & 0xff00) | v;
                    effFreq[ch] = (effFreq[ch] & 0xff00) | v;
                    break;
                case 0x3:
                    frequency[ch] = (frequency[ch] & 0x00ff) | ((v & 0x7) << 8);
                    effFreq[ch] = (effFreq[ch] & 0x00ff) | ((v & 0x7) << 8);
                    break;
                case 0x4:
                    envControl[ch] = (envControl[ch] & 0xff00) | v;
                    envelope[ch] = (v >> 4) & 0xf;
                    break;
                case 0x5:
                    envControl[ch] &= 0x00ff;
                    if (ch == 4 || ch == 5)
                        envControl[ch] |= (v & 0x73) << 8;
                    else
                        envControl[ch] |= (v & 0x03) << 8;
                    break;
                case 0x6:
                    ramAddress[ch] = v & 0xf;
                    break;
                case 0x7:
                    if (ch == 4) {
                        sweepControl = v;
                    }
                    break;
                }
            }
        }
    }

    private void calcCurrentOutput(int ch, int[] out) {
        if ((intlControl[ch] & 0x80) == 0 || muted[ch])
            return;

        int wd;
        if (ch == 5) {
            wd = noiseLatcher;
        } else {
            if (ramAddress[ch] > 4)
                wd = 0x20;
            else
                wd = waveData[ramAddress[ch]][wavePos[ch]];
        }
        int lOl = envelope[ch] * leftLevel[ch];
        if (lOl != 0) {
            lOl >>= 3;
            lOl += 1;
        }

        int rOl = envelope[ch] * rightLevel[ch];
        if (rOl != 0) {
            rOl >>= 3;
            rOl += 1;
        }

        wd -= 0x20;
        out[0] += wd * lOl;
        out[1] += wd * rOl;
    }

    private void update(int clocks, int[] out) {
        out[0] = 0;
        out[1] = 0;

        for (int ch = 0; ch < 6; ch++) {
            int remClocks = clocks;

            if ((intlControl[ch] & 0x80) == 0 || muted[ch])
                continue; // channel disabled - don't add anything to output

            while (remClocks > 0) {
                int chunkClocks = remClocks;

                if (chunkClocks > effectsClockDivider[ch])
                    chunkClocks = effectsClockDivider[ch];

                if (ch == 5) {
                    if (chunkClocks > noiseLatcherClockDivider)
                        chunkClocks = noiseLatcherClockDivider;
                } else {
                    if (effFreq[ch] >= 2040) {
                        if (chunkClocks > latcherClockDivider[ch])
                            chunkClocks = latcherClockDivider[ch];
                    } else {
                        if (chunkClocks > freqCounter[ch])
                            chunkClocks = freqCounter[ch];
                    }
                }

                freqCounter[ch] -= chunkClocks;
                while (freqCounter[ch] <= 0) {
                    if (ch == 5) {
                        int feedback = ((lfsr >> 7) & 1) ^ ((lfsr >> TAP_LUT[(envControl[5] >> 12) & 0x7]) & 1);
                        lfsr = ((lfsr << 1) & 0x7fff) | feedback;

                        freqCounter[ch] += 10 * (2048 - effFreq[ch]);
                    } else {
                        freqCounter[ch] += 2048 - effFreq[ch];
                        wavePos[ch] = (wavePos[ch] + 1) & 0x1f;
                    }
                }

                latcherClockDivider[ch] -= chunkClocks;
                while (latcherClockDivider[ch] <= 0)
                    latcherClockDivider[ch] += 120;

                if (ch == 5) {
                    noiseLatcherClockDivider -= chunkClocks;
                    if (noiseLatcherClockDivider == 0) {
                        noiseLatcherClockDivider = 120;
                        noiseLatcher = ((lfsr & 1) << 6) - (lfsr & 1); // 0x3F or 0x00
                    }
                }

                effectsClockDivider[ch] -= chunkClocks;
                while (effectsClockDivider[ch] <= 0) {
                    effectsClockDivider[ch] += 4800;

                    intervalClockDivider[ch]--;
                    while (intervalClockDivider[ch] <= 0) {
                        intervalClockDivider[ch] += 4;

                        if ((intlControl[ch] & 0x20) != 0) {
                            intervalCounter[ch]--;
                            if (intervalCounter[ch] == 0) {
                                intlControl[ch] &= ~0x80;
                            }
                        }

                        envelopeClockDivider[ch]--;
                        while (envelopeClockDivider[ch] <= 0) {
                            envelopeClockDivider[ch] += 4;

                            if ((envControl[ch] & 0x0100) != 0) { // enveloping enabled?
                                envelopeCounter[ch]--;
                                if (envelopeCounter[ch] == 0) {
                                    envelopeCounter[ch] = (envControl[ch] & 0x7) + 1;

                                    if ((envControl[ch] & 0x0008) != 0) { // grow
                                        if (envelope[ch] < 0xf || (envControl[ch] & 0x200) != 0)
                                            envelope[ch] = (envelope[ch] + 1) & 0xf;
                                    } else { // decay
                                        if (envelope[ch] > 0 || (envControl[ch] & 0x200) != 0)
                                            envelope[ch] = (envelope[ch] - 1) & 0xf;
                                    }
                                }
                            }
                        }
                    }

                    if (ch == 4) {
                        sweepModClockDivider--;
                        while (sweepModClockDivider <= 0) {
                            sweepModClockDivider += (sweepControl & 0x80) != 0 ? 8 : 1;

                            if (((sweepControl >> 4) & 0x7) != 0 && (envControl[ch] & 0x4000) != 0) {
                                if (sweepModCounter != 0)
                                    sweepModCounter--;

                                if (sweepModCounter == 0) {
                                    sweepModCounter = (sweepControl >> 4) & 0x7;

                                    if ((envControl[ch] & 0x1000) != 0) { // modulation
                                        if (modWavePos < 32 || (envControl[ch] & 0x2000) != 0) {
                                            modWavePos &= 0x1f;

                                            effFreq[ch] = effFreq[ch] + (byte) modData[modWavePos];
                                            if (effFreq[ch] < 0) {
                                                effFreq[ch] = 0;
                                            } else if (effFreq[ch] > 0x7ff) {
                                                effFreq[ch] = 0x7ff;
                                            }
                                            modWavePos++;
                                        }
                                    } else { // sweep
                                        int delta = effFreq[ch] >> (sweepControl & 0x7);
                                        int newFreq = effFreq[ch] + ((sweepControl & 0x8) != 0 ? delta : -delta);

                                        if (newFreq < 0)
                                            effFreq[ch] = 0;
                                        else if (newFreq > 0x7ff)
                                            intlControl[ch] &= ~0x80;
                                        else
                                            effFreq[ch] = newFreq;
                                    }
                                }
                            }
                        }
                    }
                }
                remClocks -= chunkClocks;
            }

            calcCurrentOutput(ch, out);
        }
    }

    private final int[] out = new int[2];

    /** renders at the chip's own rate, {@link #start} returned it */
    public void update(int[][] outputs, int samples) {
        for (int i = 0; i < samples; i++) {
            update(120, out);
            // the used range is +-0x400 a channel, boosted by 8 as libvgm does
            outputs[0][i] = out[0] << 3;
            outputs[1][i] = out[1] << 3;
        }
    }

    public void setMuteMask(int muteMask) {
        for (int ch = 0; ch < 6; ch++)
            muted[ch] = ((muteMask >> ch) & 1) != 0;
    }

    // for views

    public boolean isKeyOn(int ch) {
        return (intlControl[ch] & 0x80) != 0;
    }

    public int getFreq(int ch) {
        return effFreq[ch];
    }

    public int getEnvelope(int ch) {
        return envelope[ch];
    }

    public int getLeftLevel(int ch) {
        return leftLevel[ch];
    }

    public int getRightLevel(int ch) {
        return rightLevel[ch];
    }

    public int getWaveSelect(int ch) {
        return ramAddress[ch];
    }
}
