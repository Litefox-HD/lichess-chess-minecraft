package dev.lichesschess;

import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;

import java.util.function.Consumer;

/** One-row chest GUI where the player picks the promotion piece. Items can't be taken out. */
public class PromotionMenu extends ChestMenu {
    private final Consumer<Character> onChoice;
    private final Runnable onCancel;
    private boolean done;

    public PromotionMenu(int id, Inventory inv, SimpleContainer container,
                         Consumer<Character> onChoice, Runnable onCancel) {
        super(MenuType.GENERIC_9x1, id, inv, container, 1);
        this.onChoice = onChoice;
        this.onCancel = onCancel;
    }

    private static char promoFor(int slot) {
        return switch (slot) {
            case 2 -> 'q';
            case 3 -> 'r';
            case 4 -> 'b';
            case 5 -> 'n';
            default -> 0;
        };
    }

    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        char promo = (slotId >= 0 && slotId < 9 && clickType == ClickType.PICKUP) ? promoFor(slotId) : 0;
        if (promo != 0 && !done) {
            done = true;
            onChoice.accept(promo);
            player.closeContainer();
            return;
        }
        sendAllDataToRemote(); // undo whatever the client predicted
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    @Override
    public void removed(Player player) {
        super.removed(player);
        if (!done) {
            done = true;
            onCancel.run();
        }
    }
}
