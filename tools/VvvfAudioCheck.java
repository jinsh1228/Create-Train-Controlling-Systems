import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import net.createtraincontrol.client.sound.ConventionalPwmSynth;
import net.createtraincontrol.client.sound.SicV7Audio;
import net.createtraincontrol.client.sound.SiemensGtoV23Audio;
import net.createtraincontrol.train.sound.VvvfProfile;
import net.createtraincontrol.train.sound.VvvfSynth;

/** Export the in-game PWM engines and the original 0.16 PWM baseline for A/B listening. */
public final class VvvfAudioCheck {
    private static volatile long consumed;
    private interface Generator {
        void render(ByteBuffer pcm, int frames, VvvfSynth.Control control);
    }

    private static Generator engine(VvvfProfile profile, long seed, boolean legacy) {
        if (legacy || profile == VvvfProfile.SIC) {
            return new VvvfSynth(profile, seed)::render;
        }
        return new ConventionalPwmSynth(profile, seed, profile.pwmLevels() == 3)::render;
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length == 0 ? "build/vvvf-audio" : args[0]);
        Files.createDirectories(output);
        export(output.resolve("vvvf-gto-new-pwm.wav"), VvvfProfile.GTO, false);
        export(output.resolve("vvvf-gto-v016-baseline.wav"), VvvfProfile.GTO, true);
        export(output.resolve("vvvf-igbt-new-pwm.wav"), VvvfProfile.IGBT, false);
        export(output.resolve("vvvf-igbt-v016-baseline.wav"), VvvfProfile.IGBT, true);
        export(output.resolve("vvvf-sic-v016.wav"), VvvfProfile.SIC, false);
        // Both default SiC and the retained E235 option now run the V7 acoustic renderer.
        exportE235(output.resolve("vvvf-sic-v7.wav"), true);
        exportE235(output.resolve("vvvf-sic-e235-mt79.wav"), true);
        exportE235(output.resolve("vvvf-sic-e235-generic-comparison.wav"), false);
        for (int i = 1; i < args.length; i++) {
            Path source = Path.of(args[i]);
            VvvfProfile profile = VvvfProfile.read(com.google.gson.JsonParser.parseString(Files.readString(source)));
            Path target = output.resolve(source.getFileName().toString().replace(".json", ".wav"));
            if (source.getFileName().toString().equals("siemens_gto.json")) {
                exportSiemensV23(target);
            } else {
                export(target, profile, false);
            }
        }
        measure(8, 2, false);
        System.out.println("engine,voices,audio_seconds,median_wall_ms,render_budget_percent");
        for (boolean legacy : new boolean[] {true, false}) {
            for (int voices : new int[] {1, 4, 16}) {
                double[] times = new double[5];
                for (int attempt = 0; attempt < times.length; attempt++) {
                    times[attempt] = measure(voices, 5, legacy);
                }
                Arrays.sort(times);
                System.out.printf(java.util.Locale.ROOT, "%s,%d,5,%.3f,%.3f%n",
                    legacy ? "v016" : "advanced-pwm", voices, times[2], times[2] / 50);
            }
        }
        System.out.println("JVM: " + System.getProperty("java.version") + "; arch: " + System.getProperty("os.arch") + "; checksum: " + consumed);
    }

    private static double measure(int voices, int seconds, boolean legacy) {
        Generator[] generators = new Generator[voices];
        VvvfSynth.Control[] controls = new VvvfSynth.Control[voices];
        for (int i = 0; i < voices; i++) {
            generators[i] = engine(i % 2 == 0 ? VvvfProfile.GTO : VvvfProfile.IGBT, 31415 + i, legacy);
            controls[i] = new VvvfSynth.Control(12 + i, 1, true);
        }
        var pcm = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN);
        long start = System.nanoTime();
        for (int frame = 0; frame < VvvfSynth.SAMPLE_RATE * seconds; frame += 2048) {
            int count = Math.min(2048, VvvfSynth.SAMPLE_RATE * seconds - frame);
            for (int i = 0; i < voices; i++) {
                pcm.clear();
                generators[i].render(pcm, count, controls[i]);
                consumed += pcm.getShort(0);
            }
        }
        return (System.nanoTime() - start) / 1_000_000d;
    }

    private static void export(Path path, VvvfProfile profile, boolean legacy) throws Exception {
        // Real EMU rates (3.3 km/h/s up to 80 km/h, 4 km/h/s braking) so switch points are heard at their real spacing.
        double top = 80 / 3.6, accelerate = 80 / 3.3, coastEnd = accelerate + 2, stop = coastEnd + 80 / 4.0;
        int frames = (int)((stop + 1) * VvvfSynth.SAMPLE_RATE);
        var file = ByteBuffer.allocate(44 + frames * 2).order(ByteOrder.LITTLE_ENDIAN);
        file.put("RIFF".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).putInt(36 + frames * 2);
        file.put("WAVEfmt ".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).putInt(16).putShort((short)1).putShort((short)1);
        file.putInt(VvvfSynth.SAMPLE_RATE).putInt(VvvfSynth.SAMPLE_RATE * 2).putShort((short)2).putShort((short)16);
        file.put("data".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).putInt(frames * 2);
        Generator generator = engine(profile, 3104, legacy);
        for (int frame = 0; frame < frames; frame += 441) {
            double time = frame / (double)VvvfSynth.SAMPLE_RATE;
            double speed = time < accelerate ? top * time / accelerate : time < coastEnd ? top
                : Math.max(0, top * (stop - time) / (stop - coastEnd));
            boolean braking = time >= coastEnd && time < stop;
            boolean powered = time < accelerate || braking;
            double load = time >= 10 && time < 12 ? .4 : 1;
            generator.render(file, Math.min(441, frames - frame),
                new VvvfSynth.Control(speed, load, powered, braking));
        }
        Files.write(path, file.array());
    }

    // V23-B's 0.1 s sampled acoustic coordinate is only for the offline A/B check.
    // The in-game renderer receives actual train speed, never this trajectory.
    private static void exportSiemensV23(Path path) throws Exception {
        double[] q = {
            0.0000,0.0000,0.0000,0.0684,0.2613,0.5125,0.7686,1.0248,1.2810,1.5372,1.7934,2.0496,
            2.3058,2.5620,2.8182,3.0744,3.3266,3.5515,3.7388,3.9157,4.0921,4.2684,4.4448,4.6212,
            4.7976,4.9740,5.1503,5.3267,5.5031,5.6795,5.8558,6.0322,6.2086,6.3850,6.5614,6.7377,
            6.9141,7.0905,7.2669,7.4433,7.6196,7.7960,7.9724,8.1488,8.3252,8.5015,8.6779,8.8543,
            9.0307,9.2071,9.3834,9.5598,9.7362,9.9126,10.0890,10.2653,10.4417,10.6181,10.7945,10.9709,
            11.1475,11.3419,11.6875,12.0814,12.2079,12.4549,12.7728,12.9662,13.1357,13.1515,13.3278,13.7274,
            14.0512,14.3208,14.5014,14.6620,14.8857,15.1365,15.3934,15.6005,15.7926,15.9988,16.2198,16.4317,
            16.6309,16.8218,17.0139,17.2228,17.4115,17.5857,17.7541,17.9701,18.2347,18.4419,18.6625,18.8626,
            19.0601,19.2833,19.4987,19.6484,19.6778,19.7547,20.1729,20.4931,20.7239,20.9632,21.1858,21.3747,
            21.5796,21.7718,21.9620,22.2052,22.4331,22.5959,22.8028,23.0118,23.1769,23.3755,23.6334,23.8571,
            24.0388,24.2171,24.3934,24.6245,24.8476,25.0464,25.2558,25.4746,25.6880,25.8981,26.0732,26.2236,
            26.4450,26.7606,27.0074,27.1978,27.3742,27.5298,27.7512,28.0144,28.2055,28.2798,28.3908,28.7519,
            29.0216,29.1902,29.3745,29.6320,29.8605,30.0439,30.1514,30.2442,30.4513,30.7394,31.0712,31.3415,
            31.5456,31.7349,31.9698,32.1778,32.3652,32.5869,32.7966,32.9819,33.2063,33.4063,33.4693,33.6597,
            33.9638,34.2197,34.4961,34.6456,34.7927,34.9835,35.1496,35.3201,35.5230,35.7745,35.9997,36.1752,
            36.3628,36.5624,36.7400,36.8510,36.9667,37.0786,37.1674,37.1951,37.2518,37.4729,37.6483,37.8288,
            38.1406,38.5926,38.8825,39.0729,39.2455,39.3360,39.3360,39.3360,39.3360,39.5035,39.7118,40.1839,
            40.3599,40.3599,40.5080,40.7956,41.0162,41.1841,41.4447,41.5535,41.5785,41.5925,41.6090,41.6411,
            41.6613,41.6631,41.6802,41.7863,41.8951,41.9373,41.9687,41.9993,42.0023,42.0023,42.0023,42.0023,
            42.0023,42.0023,41.8501,41.8178,41.4069,41.1077,41.0598,40.9763,40.8139,40.2956,39.8872,39.8291,
            39.7574,39.7149,39.6304,39.4793,39.3351,39.0509,38.7774,38.5858,38.2810,38.0318,37.9082,37.6951,
            37.4677,37.2736,37.0165,36.8478,36.6898,36.5068,36.3849,36.2581,35.9419,35.6768,35.5434,35.3952,
            35.1087,34.9489,34.9279,34.4946,34.1063,33.9771,33.7977,33.5491,33.3537,33.1524,32.9563,32.7820,
            32.5912,32.3626,32.2052,32.0347,31.7852,31.6125,31.3209,30.9829,30.7629,30.6207,30.4795,30.3220,
            30.1397,29.9187,29.6873,29.4843,29.3105,29.0340,28.7409,28.5447,28.3797,28.1709,27.9723,27.7866,
            27.5794,27.3963,27.2579,27.1580,27.0623,26.8924,26.6986,26.6253,26.5536,26.4963,26.3846,26.2275,
            26.0301,25.8555,25.7352,25.5879,25.2998,25.0249,24.8935,24.8620,24.8156,24.6241,24.5991,24.1334,
            23.7228,23.5694,23.5163,23.5163,23.5163,23.3859,23.2757,22.8108,22.7126,22.5886,22.1149,22.0391,
            22.0391,21.7457,21.3223,20.3857,19.3506,18.7868,18.4484,18.2475,18.0347,17.8534,17.6963,17.4963,
            17.3074,17.1429,17.0015,16.8173,16.5846,16.3455,16.1285,15.8725,15.6885,15.4792,15.2210,14.9838,
            14.7480,14.5680,14.3594,14.0877,13.8600,13.6387,13.3751,13.0482,12.9042,12.8071,12.6266,12.3568,
            12.1431,11.9736,11.7675,11.5551,11.3421,11.1373,10.9821,10.8365,10.6910,10.5456,10.4002,10.2548,
            10.1094,9.9639,9.8185,9.6731,9.5277,9.3823,9.2369,9.0914,8.9460,8.8006,8.6552,8.5098,
            8.3643,8.2189,8.0735,7.9281,7.7827,7.6373,7.4918,7.3464,7.2010,7.0556,6.9102,6.7647,
            6.6193,6.4739,6.3285,6.1831,6.0376,5.8922,5.7468,5.6014,5.4560,5.3106,5.1651,5.0197,
            4.8743,4.7289,4.5835,4.4380,4.2926,4.1476,4.0160
        };
        int frames = (int)Math.round(42.67*VvvfSynth.SAMPLE_RATE);
        var file = ByteBuffer.allocate(44+frames*2).order(ByteOrder.LITTLE_ENDIAN);
        file.put("RIFF".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).putInt(36+frames*2);
        file.put("WAVEfmt ".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).putInt(16).putShort((short)1).putShort((short)1);
        file.putInt(VvvfSynth.SAMPLE_RATE).putInt(VvvfSynth.SAMPLE_RATE*2).putShort((short)2).putShort((short)16);
        file.put("data".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).putInt(frames*2);
        var synth = new SiemensGtoV23Audio();
        for(int frame=0;frame<frames;frame+=441){
            double t=frame/(double)VvvfSynth.SAMPLE_RATE;
            double pos=Math.min(t*10,q.length-1);int j=Math.min((int)pos,q.length-2);
            double speed=(q[j]+(pos-j)*(q[j+1]-q[j]))/SiemensGtoV23Audio.Q_PER_MPS;
            boolean braking=t>=22.75, powered=(t>=.30 && t<21.9)||braking;
            synth.render(file,Math.min(441,frames-frame),new VvvfSynth.Control(speed,powered?1:0,powered,braking),1);
        }
        Files.write(path,file.array());
    }

    private static void exportE235(Path path, boolean withMt79) throws Exception {
        int frames = 46 * VvvfSynth.SAMPLE_RATE;
        var file = ByteBuffer.allocate(44 + frames * 2).order(ByteOrder.LITTLE_ENDIAN);
        file.put("RIFF".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).putInt(36 + frames * 2);
        file.put("WAVEfmt ".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).putInt(16).putShort((short)1).putShort((short)1);
        file.putInt(VvvfSynth.SAMPLE_RATE).putInt(VvvfSynth.SAMPLE_RATE * 2).putShort((short)2).putShort((short)16);
        file.put("data".getBytes(java.nio.charset.StandardCharsets.US_ASCII)).putInt(frames * 2);
        var pwm = new VvvfSynth(VvvfProfile.SIC, 7904);
        var motor = new SicV7Audio(7904);
        for (int frame = 0; frame < frames; frame += 441) {
            double time = frame / (double)VvvfSynth.SAMPLE_RATE;
            double speedKmh = time < 24 ? 3 * time : time < 26 ? 72 : time < 44
                ? Math.max(0, 72 - 4 * (time - 26)) : 0;
            boolean braking = time >= 26 && time < 44;
            boolean powered = time < 24 || braking;
            var control = new VvvfSynth.Control(speedKmh / 3.6, powered ? .85 : 0, powered, braking);
            int count = Math.min(441, frames - frame);
            pwm.render(file, count, control);
            if (withMt79) {
                motor.mix(file, count, control, 1);
            }
        }
        Files.write(path, file.array());
    }

}
