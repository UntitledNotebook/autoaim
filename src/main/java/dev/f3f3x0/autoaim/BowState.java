package dev.f3f3x0.autoaim;

import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.item.BowItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;

import java.util.Locale;

record BowState(
        boolean holdingBow,
        boolean drawing,
        boolean fullDraw,
        int useTicks,
        double pullProgress,
        double speed,
        String activeHand
) {
    static BowState from(ClientPlayerEntity player) {
        boolean mainBow = player.getMainHandStack().isOf(Items.BOW);
        boolean offBow = player.getOffHandStack().isOf(Items.BOW);
        boolean drawing = player.isUsingItem() && isBow(player.getActiveItem());
        int useTicks = drawing ? player.getItemUseTime() : 0;
        double pullProgress = drawing ? BowItem.getPullProgress(useTicks) : 0.0;
        boolean fullDraw = drawing && (useTicks >= 20 || pullProgress >= 0.999);
        String activeHand = drawing ? player.getActiveHand().name().toLowerCase(Locale.ROOT) : "none";
        return new BowState(mainBow || offBow || drawing, drawing, fullDraw, useTicks,
                pullProgress, 3.0 * pullProgress, activeHand);
    }

    private static boolean isBow(ItemStack stack) {
        return stack != null && stack.isOf(Items.BOW);
    }

    String toJson() {
        return "{"
                + "\"holding_bow\":" + holdingBow + ","
                + "\"drawing\":" + drawing + ","
                + "\"full_draw\":" + fullDraw + ","
                + "\"use_ticks\":" + useTicks + ","
                + "\"pull_progress\":" + AutoAimJson.format(pullProgress) + ","
                + "\"speed\":" + AutoAimJson.format(speed) + ","
                + "\"active_hand\":\"" + AutoAimJson.escape(activeHand) + "\""
                + "}";
    }
}
