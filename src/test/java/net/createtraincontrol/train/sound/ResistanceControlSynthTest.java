package net.createtraincontrol.train.sound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.createtraincontrol.train.TrainAssembly;
import org.junit.jupiter.api.Test;

class ResistanceControlSynthTest {
    private static final int RATE = VvvfSynth.SAMPLE_RATE;

    /** Renders seconds of audio at 100-ms chunks; speed from kmh0 rising by accel km/h/s. Returns the samples. */
    private static double[] run(ResistanceControlSynth s, double seconds, double kmh0, double accel, boolean powered) {
        int chunk = RATE / 10, n = (int)(seconds * 10);
        double[] out = new double[n * chunk];
        var pcm = ByteBuffer.allocate(chunk * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (int c = 0; c < n; c++) {
            double kmh = kmh0 + accel * c / 10;
            pcm.clear();
            s.render(pcm, chunk, new VvvfSynth.Control(kmh / 3.6, 1, powered), 1);
            for (int i = 0; i < chunk; i++) {
                out[c * chunk + i] = pcm.getShort(i * 2) / 32767d;
            }
        }
        return out;
    }

    private static double rms(double[] a) {
        double sum = 0;
        for (double v : a) {
            sum += v * v;
        }
        return Math.sqrt(sum / a.length);
    }

    @Test
    void accelerationStepsStayWithinSchedule() {
        var s = new ResistanceControlSynth(1);
        var audio = run(s, 36, 0, 2.5, true); // 0 -> 90 km/h
        for (double v : audio) {
            assertTrue(Double.isFinite(v) && Math.abs(v) <= .95 + 1e-4);
        }
        int total = ResistanceControlSynth.TOP;
        assertTrue(s.stepClicks >= total - 2 && s.stepClicks <= total, "steps " + s.stepClicks);
        assertEquals(1, s.transitions);
        int before = s.stepClicks;
        run(s, 3, 90, 0, true); // constant speed, notching finished
        assertEquals(before, s.stepClicks);
    }

    @Test
    void coastingIsQuietButNotSilentAndNotchOffRattles() {
        var s = new ResistanceControlSynth(2);
        run(s, 30, 0, 2.5, true);
        run(s, 1, 75, 0, false); // notch off: rattle
        assertTrue(s.rattleClicks >= 6);
        int rattles = s.rattleClicks, steps = s.stepClicks;
        var coast = run(s, 3, 75, 0, false);
        assertEquals(rattles, s.rattleClicks);
        assertEquals(steps, s.stepClicks);
        double quiet = rms(coast);
        assertTrue(quiet > 1e-3, "whine " + quiet);
        assertTrue(quiet < rms(run(new ResistanceControlSynth(3), 3, 75, 0, true)));
        // powering again at speed re-runs a quick burst up to the speed's step
        run(s, 2, 75, 0, true);
        assertEquals(steps + ResistanceControlSynth.TOP, s.stepClicks);
    }

    @Test
    void resistorOnlyTrainSoundsResistance() {
        var resistor = new TrainAssembly.Car(30000, 0, 0, 4, 0, 0, 0, 0, 0, 1, "");
        var igbt = new TrainAssembly.Car(30000, 0, 0, 4, 0, 1, 0, 0, 0, 0, "igbt");
        assertEquals("resistance", assembly(resistor).soundProfile());
        assertEquals("igbt", assembly(resistor, igbt).soundProfile());
        assertTrue(VvvfVariants.ALL.contains(VvvfVariants.RESISTANCE));
        assertEquals("", VvvfVariants.defaultFor(0, 0, 0));
        assertTrue(VvvfVariants.choices(net.createtraincontrol.train.UnderfloorKind.RESISTOR).isEmpty());
    }

    private static TrainAssembly assembly(TrainAssembly.Car... cars) {
        return new TrainAssembly(List.of(cars), null, 0, 1, true, "");
    }

    @Test
    void writeDemoWav() throws Exception {
        var audio = run(new ResistanceControlSynth(7), 25, 0, 2.8, true);
        var data = ByteBuffer.allocate(audio.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (double v : audio) {
            data.putShort((short)Math.round(v * 32767));
        }
        var header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        header.put("RIFF".getBytes()).putInt(36 + data.capacity()).put("WAVEfmt ".getBytes()).putInt(16).putShort((short)1)
            .putShort((short)1).putInt(RATE).putInt(RATE * 2).putShort((short)2).putShort((short)16).put("data".getBytes())
            .putInt(data.capacity());
        var bytes = new ByteArrayOutputStream();
        bytes.write(header.array());
        bytes.write(data.array());
        Files.createDirectories(Path.of("build"));
        Files.write(Path.of("build/resistance-demo.wav"), bytes.toByteArray());
    }
}
