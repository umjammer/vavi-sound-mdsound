/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package mdsound.instrument;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import vavi.util.compat.Tuple;
import mdsound.Instrument.BaseInstrument;
import mdsound.chips.Vsu;


/**
 * Nintendo Virtual Boy VSU.
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano initial version <br>
 */
public class VsuInst extends BaseInstrument {

    private static final int MAX_CHIPS = 0x02;

    private final Vsu[] chips = {new Vsu(), new Vsu()};

    public VsuInst() {
        visVolume = new int[][][] {{{0, 0}}, {{0, 0}}};
    }

    @Override
    public String getName() {
        return "VSU";
    }

    @Override
    public String getShortName() {
        return "VSU";
    }

    @Override
    public void reset(int chipId) {
        chips[chipId].reset();
    }

    @Override
    public int start(int chipId, int samplingRate, int clock, Object... option) {
        assert chipId < MAX_CHIPS;

        return chips[chipId].start(clock);
    }

    @Override
    public int read(int chipId, int adr) {
        return 0;
    }

    /** @param adr the register as a VGM gives it, the byte address &gt;&gt; 2 */
    @Override
    public int write(int chipId, int port, int adr, int data) {
        chips[chipId].write(adr, data);
        return 0;
    }

    @Override
    public void update(int chipId, int[][] outputs, int samples) {
        chips[chipId].update(outputs, samples);

        visVolume[chipId][0][0] = outputs[0][0];
        visVolume[chipId][0][1] = outputs[1][0];
    }

    @Override
    public void stop(int chipId) {
    }

    /** @param mask a bit a channel, 0..5 */
    @Override
    public synchronized void setMuteMask(int chipId, long mask) {
        chips[chipId].setMuteMask((int) mask);
    }

    //----

    private Map<String, Object> getInfo(int chipId) {
        Vsu chip = chips[chipId];

        Map<String, Object> info = new HashMap<>();
        info.put("clock", chip.getClock());
        List<Map<String, Object>> voices = new ArrayList<>();
        for (int ch = 0; ch < Vsu.CHANNELS; ch++) {
            Map<String, Object> voice = new HashMap<>();
            voice.put("keyOn", chip.isKeyOn(ch));
            voice.put("freq", chip.getFreq(ch));
            voice.put("envelope", chip.getEnvelope(ch));
            voice.put("left", chip.getLeftLevel(ch));
            voice.put("right", chip.getRightLevel(ch));
            voice.put("wave", chip.getWaveSelect(ch));
            voices.add(voice);
        }
        info.put("voices", voices);
        return info;
    }

    @Override
    public Tuple<Integer, Double> getRegulationVolume() {
        return new Tuple<>(0x100, 1d);
    }

    @Override
    public Map<String, Object> getView(int chipId, String key, Object... args) {
        Map<String, Object> result = new HashMap<>();
        switch (key) {
            case "volume" ->
                    result.put(getName(), getMonoVolume(visVolume[0][0][0], visVolume[0][0][1], visVolume[1][0][0], visVolume[1][0][1]));
            case "NAME" -> result.put(getName(), "VSU");
            case "FAMILY" -> result.put(getName(), "Nintendo Virtual Boy");
            case "VERSION" -> result.put(getName(), "1.0");
            case "CREDITS" -> result.put(getName(), "Mednafen, libvgm");
            case "info" -> result.putAll(getInfo(chipId));
        }
        return result;
    }
}
