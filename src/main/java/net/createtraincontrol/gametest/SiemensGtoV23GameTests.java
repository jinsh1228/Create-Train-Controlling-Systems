package net.createtraincontrol.gametest;

import net.createtraincontrol.CreateTrainControl;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import net.createfrontier.CreateFrontier;
import net.createtraincontrol.client.sound.SiemensGtoV23Audio;
import net.createtraincontrol.train.sound.VvvfSynth;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateTrainControl.MOD_ID)
@PrefixGameTestTemplate(false)
public class SiemensGtoV23GameTests {
    private static ByteBuffer buffer(int frames) {
        return ByteBuffer.allocate(frames*2).order(ByteOrder.LITTLE_ENDIAN);
    }

    @GameTest(template = "test_empty", timeoutTicks = 200)
    public static void siemensV23IsStatefulSpeedControlledAndBounded(GameTestHelper h) {
        double[] power={11.5,13.3,15.3,19.1,26.7};
        double[] brake={11.2,13.1,14.9,21.2,26.2,28.8};
        for(int i=0;i<power.length;i++)
            h.assertTrue(SiemensGtoV23Audio.powerBand(power[i])==i
                && SiemensGtoV23Audio.powerBand(power[i]-.001)==i-1,"Power PWM region boundary");
        for(int i=0;i<brake.length;i++)
            h.assertTrue(SiemensGtoV23Audio.brakeBand(brake[i])==i
                && SiemensGtoV23Audio.brakeBand(brake[i]-.001)==i-1,"Brake PWM region boundary");
        var a=new SiemensGtoV23Audio();var b=new SiemensGtoV23Audio();
        for(var c:java.util.List.of(new VvvfSynth.Control(.8,1,true),
            new VvvfSynth.Control(6,1,true),new VvvfSynth.Control(15,1,true),
            new VvvfSynth.Control(15,.8,true,true),new VvvfSynth.Control(6,.8,true,true),
            new VvvfSynth.Control(4,0,false),VvvfSynth.SILENT)){
            var whole=buffer(44100);var split=buffer(44100);
            a.render(whole,44100,c,1);
            for(int n:new int[]{1,17,16367,27715})b.render(split,n,c,1);
            h.assertTrue(Arrays.equals(whole.array(),split.array()),"Oscillators, PWM filters and gain control survive PCM splits");
            h.assertTrue(Math.abs(a.frequency()-2*SiemensGtoV23Audio.Q_PER_MPS*c.speedMps())<.01,"Pitch follows speed");
            int peak=0;for(int i=0;i<whole.position();i+=2)peak=Math.max(peak,Math.abs(whole.getShort(i)));
            h.assertTrue(peak<32767 && (!c.powered()||peak>100),"PCM bounded and powered sound audible");
        }
        var rolling=new SiemensGtoV23Audio();var muted=new SiemensGtoV23Audio();
        var coast=new VvvfSynth.Control(8,0,false);var aBuf=buffer(44100);var bBuf=buffer(44100);
        rolling.render(aBuf,44100,coast,1);muted.render(bBuf,44100,coast,0);
        h.assertFalse(Arrays.equals(aBuf.array(),bBuf.array()),"Motor layer audible while coasting");
        h.assertTrue(Arrays.equals(bBuf.array(),new byte[bBuf.capacity()]),"No artificial noise or PWM when coasting with motor muted");
        var tail=buffer(88200);rolling.render(tail,88200,VvvfSynth.SILENT,1);
        for(int i=160000;i<tail.capacity();i+=2)h.assertTrue(Math.abs(tail.getShort(i))<=1,"Stopped train fades to silence");
        h.succeed();
    }
}
