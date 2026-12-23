package net.createtraincontrol.ponder;

import net.createtraincontrol.CreateTrainControl;
import net.createtraincontrol.registry.CTBlocks;
import net.createmod.ponder.api.registration.PonderPlugin;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.minecraft.resources.ResourceLocation;

public class RailwayPonderPlugin implements PonderPlugin {
    @Override
    public String getModId() {
        return CreateTrainControl.MOD_ID;
    }

    @Override
    public void registerScenes(PonderSceneRegistrationHelper<ResourceLocation> helper) {
        helper.forComponents(ResourceLocation.fromNamespaceAndPath("create", "controls"), CreateTrainControl.location("train_monitor"))
                .addStoryBoard("zuiki_mascon", ZuikiPonderScenes::connection);
        helper.forComponents(ids("high_capacity_wire", "high_capacity_wire_spool"))
                .addStoryBoard("train_high_capacity", RailwayPowerPonderScenes::capacity);
        if (CTBlocks.MONORAIL_FEED != null) {
            helper.forComponents(ids("monorail_feed")).addStoryBoard("monorail_feed", RailwayPowerPonderScenes::monorail);
        }
        helper.forComponents(ids("underfloor_diesel_engine", "underfloor_gto_vvvf", "underfloor_igbt_vvvf", "underfloor_sic_vvvf"))
                .addStoryBoard("train_dynamics", RailwayPowerPonderScenes::dynamics);
        helper.forComponents(ids("underfloor_gto_vvvf", "underfloor_igbt_vvvf", "underfloor_sic_vvvf"))
                .addStoryBoard("train_power_flow", RailwayPowerPonderScenes::flow)
                .addStoryBoard("train_power_budget", RailwayPowerPonderScenes::budget)
                .addStoryBoard("train_grid_sag", RailwayPowerPonderScenes::sag);
        helper.forComponents(ids("underfloor_accumulator"))
                .addStoryBoard("train_accumulator", TrainInstrumentsPonderScenes::battery);
        helper.forComponents(ids("speed_limit_sign"))
                .addStoryBoard("speed_limit_sign", TrainProtectionPonderScenes::signs)
                .addStoryBoard("train_ats", TrainProtectionPonderScenes::ats);
        helper.forComponents(ids("train_detector"))
                .addStoryBoard(com.simibubi.create.Create.asResource("train_observer"), AnnouncePonderScenes::detector);
        helper.forComponents(ids("platform_speaker", "train_speaker", "train_disc_reader", "broadcast_console"))
                .addStoryBoard(com.simibubi.create.Create.asResource("train_controls"), AnnouncePonderScenes::broadcast);
        helper.forComponents(ids("underfloor_compressor")).addStoryBoard("train_compressor", TrainProtectionPonderScenes::compressor);
        helper.forComponents(ids("underfloor_resistance_controller")).addStoryBoard("train_resistance_controller", TrainProtectionPonderScenes::resistance);
        helper.forComponents(ids("underfloor_ats"))
                .addStoryBoard("train_ats", TrainProtectionPonderScenes::ats)
                .addStoryBoard("speed_limit_sign", TrainProtectionPonderScenes::signs);
        if (net.createtraincontrol.compat.Mods.NAVIGATOR) {
            helper.forComponents(ids("rail_dispatch_computer", "lcd_display_board"))
                    .addStoryBoard("rail_dispatch_computer", RailDispatchPonderScenes::control);
        }
        helper.forComponents(ids("lcd_display_board", "lcd_power_board", "micro_lcd_power_board"))
                .addStoryBoard("lcd_display_board", DisplayBoardPonderScenes::board);
        helper.forComponents(ids("lcd_power_board", "micro_lcd_power_board"))
                .addStoryBoard("lcd_power_board", DisplayBoardPonderScenes::powerBoard);
        helper.forComponents(ids("micro_lcd_power_board"))
                .addStoryBoard("micro_lcd_power_board", DisplayBoardPonderScenes::microPowerBoard);
        helper.forComponents(ids("microcomputer", "simple_gpu", "info_link_tool", "lcd_display_board", "micro_lcd_power_board"))
                .addStoryBoard("microcomputer", MicrocomputerPonderScenes::micro);
        helper.forComponents(ids("server_rack", "cpu_cluster", "info_link_tool", "lcd_display_board"))
                .addStoryBoard("control_computer", ControlComputerPonderScenes::computer);
        helper.forComponents(ids("gpu_card", "server_rack"))
                .addStoryBoard("gpu_card", ControlComputerPonderScenes::gpu);
        helper.forComponents(ids("server_rack", "optical_fiber"))
                .addStoryBoard("computer_platform", ControlComputerPonderScenes::platform);
        helper.forComponents(ids("server_rack"))
                .addStoryBoard("rack_cooling", ControlComputerPonderScenes::cooling);
        helper.forComponents(ids("station_sign"))
                .addStoryBoard("station_sign", TrainLcdPonderScenes::stationSign);
        helper.forComponents(ids("train_lcd", "train_lcd_base", "train_lcd_screen"))
                .addStoryBoard("train_lcd", TrainLcdPonderScenes::display);
        helper.forComponents(ids("train_monitor"))
                .addStoryBoard("train_monitor", TrainInstrumentsPonderScenes::monitor)
                .addStoryBoard("train_accumulator", TrainInstrumentsPonderScenes::battery);
        helper.forComponents(ResourceLocation.fromNamespaceAndPath("electroenergetics", "red_electric_motor"),
                        ResourceLocation.fromNamespaceAndPath("electroenergetics", "pantograph"),
                        ResourceLocation.fromNamespaceAndPath("electroenergetics", "catenary_holder"))
                .addStoryBoard("train_power_flow", RailwayPowerPonderScenes::flow)
                .addStoryBoard("train_power_budget", RailwayPowerPonderScenes::budget)
                .addStoryBoard("train_grid_sag", RailwayPowerPonderScenes::sag);
        helper.forComponents(ids("underfloor_gto_vvvf", "underfloor_igbt_vvvf", "underfloor_sic_vvvf"))
                .addStoryBoard("traction_substation", TrainPonderScenes::substation);
        helper.forComponents(ResourceLocation.fromNamespaceAndPath("electroenergetics", "transformer_core"),
                        ResourceLocation.fromNamespaceAndPath("electroenergetics", "catenary_holder"))
                .addStoryBoard("traction_substation", TrainPonderScenes::substation);
        helper.forComponents(ids("underfloor_diesel_engine", "underfloor_gto_vvvf", "underfloor_igbt_vvvf", "underfloor_sic_vvvf",
                        "underfloor_fuel_tank", "underfloor_motor"))
                .addStoryBoard("underfloor_traction", TrainPonderScenes::traction);
    }

    private static ResourceLocation[] ids(String... names) {
        return java.util.Arrays.stream(names).distinct().map(CreateTrainControl::location).toArray(ResourceLocation[]::new);
    }
}
