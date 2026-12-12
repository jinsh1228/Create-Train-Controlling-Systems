import com.simibubi.create.content.trains.track.BezierConnection;
import net.createmod.catnip.data.Couple;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import java.io.*;

/**
 * Development helper for tools/koya/design.py: evaluates Create's own BezierConnection geometry so the track designer
 * checks the same curve the game builds. Reads lines "x1 y1 z1 ax1 az1 x2 y2 z2 ax2 az2 samples" (block positions and
 * horizontal end axes pointing along the curve) and prints "length radius x z y x z y ...".
 */
public final class BezierServer {
    public static void main(String[] args) throws IOException {
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        PrintStream out = new PrintStream(new BufferedOutputStream(System.out), false);
        String line;
        while ((line = in.readLine()) != null) {
            String[] t = line.trim().split("\\s+");
            if (t.length < 11) { out.println("ERR"); out.flush(); continue; }
            int x1 = Integer.parseInt(t[0]), y1 = Integer.parseInt(t[1]), z1 = Integer.parseInt(t[2]);
            double ax1 = Double.parseDouble(t[3]), az1 = Double.parseDouble(t[4]);
            int x2 = Integer.parseInt(t[5]), y2 = Integer.parseInt(t[6]), z2 = Integer.parseInt(t[7]);
            double ax2 = Double.parseDouble(t[8]), az2 = Double.parseDouble(t[9]);
            int n = Integer.parseInt(t[10]);
            BlockPos p1 = new BlockPos(x1, y1, z1), p2 = new BlockPos(x2, y2, z2);
            // The start of a curve is the block centre; Create's TrackBlock.getCurveStart adds the axis-independent offset for these shapes.
            Vec3 s1 = new Vec3(x1 + .5, y1, z1 + .5), s2 = new Vec3(x2 + .5, y2, z2 + .5);
            BezierConnection c = new BezierConnection(Couple.create(p1, p2), Couple.create(s1, s2),
                Couple.create(new Vec3(ax1, 0, az1), new Vec3(ax2, 0, az2)), Couple.create(new Vec3(0, 1, 0), new Vec3(0, 1, 0)), true, false, null);
            StringBuilder b = new StringBuilder();
            b.append(c.getLength()).append(' ').append(c.getRadius());
            for (int i = 0; i <= n; i++) {
                Vec3 p = c.getPosition((double) i / n);
                b.append(' ').append(String.format("%.3f %.3f %.3f", p.x, p.z, p.y));
            }
            out.println(b);
            out.flush();
        }
    }
}
