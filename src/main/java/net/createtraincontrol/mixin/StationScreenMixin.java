package net.createtraincontrol.mixin;

import com.simibubi.create.content.trains.station.AbstractStationScreen;
import com.simibubi.create.content.trains.station.GlobalStation;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.station.StationScreen;
import net.createtraincontrol.lcd.client.StationNameFields;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Adds the station name's kanji, hiragana and English spellings to Create's station screen (not the assembly screen). */
@Mixin(StationScreen.class)
public abstract class StationScreenMixin extends AbstractStationScreen {
    @Unique
    private StationNameFields frontier$names;

    private StationScreenMixin(StationBlockEntity be, GlobalStation station) {
        super(be, station);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void frontier$addNames(CallbackInfo callback) {
        if (frontier$names == null) {
            frontier$names = new StationNameFields(blockEntity.getBlockPos());
        }
        // The station texture is 9 px wider than the window it draws: its right edge holds the arrow of the confirm button.
        frontier$names.init(font, guiLeft, guiTop - StationNameFields.HEIGHT - 3, background.getWidth() - 9,
                this::addRenderableWidget, this::addRenderableOnly);
    }

    // RETURN, not TAIL: Create's removed() returns early when no train stands at the station.
    @Inject(method = "removed", at = @At("RETURN"))
    private void frontier$saveNames(CallbackInfo callback) {
        if (frontier$names != null) {
            frontier$names.save();
        }
    }
}
