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
import mdsound.chips.Ay8930;


/**
 * Microchip AY8930, with its expanded mode.
 * <p>
 * option[0]: Boolean, pin 26 low (the clock halved), false if absent
 *
 * @author <a href="mailto:umjammer@gmail.com">Naohide Sano</a> (nsano)
 * @version 0.00 2026-12-04 nsano initial version <br>
 */
public class Ay8930Inst extends BaseInstrument {

    private static final int MAX_CHIPS = 0x02;

    private final Ay8930[] chips = {new Ay8930(), new Ay8930()};

    public Ay8930Inst() {
        visVolume = new int[][][] {{{0, 0}}, {{0, 0}}};
    }

    @Override
    public String getName() {
        return "AY8930";
    }

    @Override
    public String getShortName() {
        return "AY30";
    }

    @Override
    public void reset(int chipId) {
        chips[chipId].reset();
    }

    @Override
    public int start(int chipId, int samplingRate, int clock, Object... option) {
        assert chipId < MAX_CHIPS;

        boolean halfClock = option != null && option.length > 0 && option[0] instanceof Boolean b && b;
        return chips[chipId].start(clock, halfClock);
    }

    @Override
    public int read(int chipId, int adr) {
        return 0;
    }

    /** @param adr the register, 0..15 (the bank is chosen by register 0x0d) */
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

    /** @param mask a bit a channel, 0..2 */
    @Override
    public synchronized void setMuteMask(int chipId, long mask) {
        chips[chipId].setMuteMask((int) mask);
    }

    //----

    private Map<String, Object> getInfo(int chipId) {
        Ay8930 chip = chips[chipId];

        Map<String, Object> info = new HashMap<>();
        info.put("clock", chip.getClock());
        info.put("expanded", chip.isExpanded());
        int[] regs = new int[32];
        for (int i = 0; i < 32; i++) regs[i] = chip.getRegister(i);
        info.put("registers", regs);
        List<Map<String, Object>> voices = new ArrayList<>();
        for (int ch = 0; ch < Ay8930.CHANNELS; ch++) {
            Map<String, Object> voice = new HashMap<>();
            voice.put("period", chip.getTonePeriod(ch));
            voice.put("volume", chip.getToneVolume(ch));
            voice.put("envelope", chip.isToneEnvelope(ch));
            voice.put("envelopeVolume", chip.getEnvelopeVolume(ch));
            voice.put("duty", chip.getDuty(ch));
            voice.put("output", chip.getLastOutput(ch));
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
            case "NAME" -> result.put(getName(), "AY8930");
            case "FAMILY" -> result.put(getName(), "PSG");
            case "VERSION" -> result.put(getName(), "1.0");
            case "CREDITS" -> result.put(getName(), "Couriersud (MAME), tildearrow, Eulous, cam900, Grauw (furnace)");
            case "info" -> result.putAll(getInfo(chipId));
        }
        return result;
    }
}
