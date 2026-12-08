package com.openwheelracing.registry;

import com.openwheelracing.OpenwheelRacing;
import com.openwheelracing.content.block.entity.RaceMonitorType;
import com.openwheelracing.content.menu.CarAssemblyMenu;
import com.openwheelracing.content.menu.CarPartsReplacementMenu;
import com.openwheelracing.content.menu.RaceDirectorMenu;
import com.openwheelracing.content.menu.RefineryMenu;
import com.openwheelracing.content.menu.RaceLightMenu;
import com.openwheelracing.content.menu.TeamVaultMenu;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.DeferredHolder;

public final class OWRMenus {
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, OpenwheelRacing.MODID);

    public static final DeferredHolder<MenuType<?>, MenuType<CarAssemblyMenu>> CAR_ASSEMBLY = MENUS.register("car_assembly",
        () -> IMenuTypeExtension.create(CarAssemblyMenu::new)
    );

    public static final DeferredHolder<MenuType<?>, MenuType<CarPartsReplacementMenu>> CAR_PARTS_REPLACEMENT = MENUS.register("car_parts_replacement",
        () -> IMenuTypeExtension.create(CarPartsReplacementMenu::new)
    );

    public static final DeferredHolder<MenuType<?>, MenuType<RefineryMenu>> REFINERY = MENUS.register("refinery",
        () -> IMenuTypeExtension.create(RefineryMenu::new)
    );

    public static final DeferredHolder<MenuType<?>, MenuType<RaceDirectorMenu>> RACE_DIRECTOR = MENUS.register("race_director",
        () -> IMenuTypeExtension.create((containerId, playerInventory, extraData) -> new RaceDirectorMenu(containerId, playerInventory, RaceMonitorType.DIRECTOR))
    );

    public static final DeferredHolder<MenuType<?>, MenuType<RaceDirectorMenu>> RACE_BOARD_TERMINAL = MENUS.register("race_board_terminal",
        () -> IMenuTypeExtension.create((containerId, playerInventory, extraData) -> new RaceDirectorMenu(containerId, playerInventory, RaceMonitorType.BOARD))
    );

    public static final DeferredHolder<MenuType<?>, MenuType<RaceDirectorMenu>> TEAM_TERMINAL = MENUS.register("team_terminal",
        () -> IMenuTypeExtension.create((containerId, playerInventory, extraData) -> new RaceDirectorMenu(containerId, playerInventory, RaceMonitorType.TEAM))
    );
    public static final DeferredHolder<MenuType<?>, MenuType<RaceLightMenu>> RACE_LIGHT = MENUS.register("race_light",
        () -> IMenuTypeExtension.create(RaceLightMenu::new));

    public static final DeferredHolder<MenuType<?>, MenuType<TeamVaultMenu>> TEAM_VAULT = MENUS.register("team_vault",
        () -> IMenuTypeExtension.create((id, inventory, data) -> new TeamVaultMenu(id, ContainerLevelAccess.NULL)));

    public static DeferredHolder<MenuType<?>, MenuType<RaceDirectorMenu>> typeFor(RaceMonitorType monitorType) {
        return switch (monitorType) {
            case DIRECTOR -> RACE_DIRECTOR;
            case BOARD -> RACE_BOARD_TERMINAL;
            case TEAM -> TEAM_TERMINAL;
        };
    }

    private OWRMenus() {
    }

    public static void register(IEventBus modBus) {
        MENUS.register(modBus);
    }
}
