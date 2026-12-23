package net.createtraincontrol.ponder;

import net.createtraincontrol.block.entity.UnderfloorBlockEntity;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.createmod.ponder.api.PonderPalette;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;

public final class TrainPonderScenes {
    private TrainPonderScenes() { }

    public static void substation(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("traction_substation", "Feeding a railway from distributed substations");
        scene.configureBasePlate(0, 0, 9);
        scene.showBasePlate();
        scene.world().showSection(util.select().fromTo(4, 1, 4, 4, 1, 5), Direction.DOWN);
        scene.overlay().showText(100).text("Build a CEE large transformer from its two core halves. This example uses 40 primary turns and 10 secondary turns: CEE converts 12 kV DC to about 3 kV DC before losses.").pointAt(util.vector().topOf(4, 1, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.world().showSection(util.select().fromTo(2, 1, 2, 7, 2, 6).substract(util.select().fromTo(4, 1, 4, 4, 1, 5)), Direction.DOWN);
        scene.overlay().showText(100).text("Connect both incoming supply conductors to the primary half. Add oil and radiator panels: the transformer needs real input power and its normal CEE cooling.").pointAt(util.vector().topOf(4, 1, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.world().hideSection(util.select().fromTo(2, 1, 3, 3, 2, 6).add(util.select().position(4, 1, 3)), Direction.WEST);
        scene.overlay().showLine(PonderPalette.RED, util.vector().of(4.1875, 1.5, 5.8125), util.vector().of(7.5, 3.375, 2.5), 100);
        scene.overlay().showLine(PonderPalette.BLUE, util.vector().of(4.8125, 1.5, 5.8125), util.vector().of(7.5, 1.1875, 6.5), 100);
        scene.overlay().showText(100).text("Cutaway: use iron bus to wire secondary terminal 0 to the catenary holder and terminal 1 to a ground rod on earth. Extend the contact wire with the copper spool.").pointAt(util.vector().topOf(7, 2, 2)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(100).text("Add another powered station near a busy or distant section. Match winding ratios and output polarity before joining feeds to the same catenary.").pointAt(util.vector().topOf(7, 2, 2)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(100).text("Nearby feeds reduce the resistance carrying all train current. Compare transformer goggles and train voltage under load; insufficient generation or overheated equipment still limits supply.").pointAt(util.vector().topOf(4, 1, 5)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(100).text("Disconnect incoming power and that station stops helping. Isolate feeds with CEE switches for maintenance. Train mass and design performance stay stored; live voltage changes available traction.").pointAt(util.vector().topOf(4, 1, 4)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.markAsFinished();
    }

    public static void traction(SceneBuilder scene, SceneBuildingUtil util) {
        scene.title("underfloor_traction", "Powering trains with underfloor equipment");
        scene.configureBasePlate(0, 0, 11);
        scene.showBasePlate();
        scene.world().showSection(util.select().fromTo(1, 1, 2, 9, 1, 5), Direction.DOWN);
        for (int x : new int[] {1, 3, 5, 7, 9}) {
            scene.world().modifyBlockEntity(util.grid().at(x, 1, 3), UnderfloorBlockEntity.class, be -> {
                be.setConsumedItem(Blocks.OAK_PLANKS.asItem().getDefaultInstance());
                be.setMaterial(Blocks.OAK_PLANKS.defaultBlockState());
            });
        }
        scene.overlay().showText(100).text("Apply a building block to the top face of any underfloor unit. The copied material forms the carriage floor.").pointAt(util.vector().topOf(1, 1, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(100).text("Fill a tank with diesel. Engines draw from tanks on any carriage of the same train without pipes between them.").pointAt(util.vector().topOf(7, 1, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(120).text("Diesel is used under power. One engine at rated speed on level track uses about 1,000 mB per 1,500 blocks. Braking remains available with an empty tank.").pointAt(util.vector().topOf(1, 1, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(130);
        scene.overlay().showText(100).text("CTCS underfloor motors and standard CEE motors can be mixed; their capacities add up at 500 kW per motor. Use VVVF drives, a pantograph and a powered CEE catenary.").pointAt(util.vector().topOf(5, 1, 5)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(100).text("Assembly stores mass and performance on the server; reassemble after equipment changes. Matched VVVF and motor capacity sets top speed, while weight changes acceleration.").pointAt(util.vector().topOf(5, 1, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(100).text("Trains sharing a CEE feeder draw from the same circuit. More simultaneous loads can lower voltage and speed; separate feeds and lower wire resistance help.").pointAt(util.vector().topOf(5, 1, 5)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(100).text("Copycat and FramedBlocks materials contribute their occupied volumes. Right-click an assembled underfloor unit to read stored mass, design speed and acceleration time.").pointAt(util.vector().topOf(3, 1, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(100).text("Resistance controller: 300 kW at 50 percent, no regeneration; GTO: 300 kW at 80 percent; IGBT: 600 kW at 92 percent; SiC: 1000 kW at 98 percent. Low-carrier GTO and higher-carrier IGBT use three-phase PWM: pulse changes shape their traction and braking sounds.").pointAt(util.vector().topOf(5, 1, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(110);
        scene.overlay().showText(110).text("A train without fuel or electricity runs as an ordinary Create train. CTCS power adds its speed and acceleration, the driving HUD with the mascon, train LCDs and in-car announcements.").pointAt(util.vector().topOf(3, 1, 3)).placeNearTarget().attachKeyFrame();
        scene.idle(120);
        scene.markAsFinished();
    }
}
