package mdsound.instrument;

import java.util.HashMap;
import java.util.Map;

import mdsound.Instrument;
import mdsound.Instrument.PannableInstrument;
import mdsound.chips.Sn76489;


public class Sn76489Inst extends Instrument.BaseInstrument implements PannableInstrument {

    public static final int DefaultClockValue = 3579545;
    public static final int MAX_CHIPS = 2;

    private final Sn76489[] chips = {new Sn76489(), new Sn76489()};

    public Sn76489Inst() {
        // 0..Main
        visVolume = new int[][][] {{{0, 0}}, {{0, 0}}};
    }

    @Override
    public String getName() {
        return "SN76489";
    }

    @Override
    public String getShortName() {
        return "DCSG";
    }

    @Override
    public void init() {
    }

    @Override
    public void reset(int chipId) {
        chips[chipId].reset();
    }

    /**
     * @param option the VGM header's noise: feedback (0x28), unused (0x29), shift register width (0x2a),
     *               flags (0x2b), as {@code Integer}s; none: Sega's VDP
     */
    @Override
    public int start(int chipId, int samplingRate, int clock, Object... option) {
        int r = chips[chipId].start(samplingRate, clock);
        if (option != null && option.length >= 3 && option[0] instanceof Integer fb && option[2] instanceof Integer w)
            chips[chipId].configNoise(fb, w);
        return r;
    }

    @Override
    public int read(int chipId, int adr) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int write(int chipId, int port, int adr, int data) {
        chips[chipId].write(data);
        return 0;
    }

    @Override
    public void update(int chipId, int[][] buffer, int length) {
        chips[chipId].update(buffer, length);

        visVolume[chipId][0][0] = chips[chipId].getVolume()[0][0];
        visVolume[chipId][0][1] = chips[chipId].getVolume()[0][1];
    }

    @Override
    public void stop(int chipId) {
    }

    @Override
    public synchronized void setMuteMask(int chipId, long mask) {
        chips[chipId].setMute(~(int) mask & 0x0f);
    }

    @Override
    public synchronized void setPan(int chipId, int data) {
        chips[chipId].writeGGStereo(data);
    }

    // ----

    @Override
    public Map<String, Object> getView(int chipId, String key, Object... args) {
        Map<String, Object> result = new HashMap<>();
        switch (key) {
            case "volume" ->
                    result.put(getName(), getMonoVolume(visVolume[0][0][0], visVolume[0][0][1], visVolume[1][0][0], visVolume[1][0][1]));
            case "register" -> result.put(getName(), chips[0].registers);
        }
        return result;
    }
}
