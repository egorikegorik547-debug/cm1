package ru.friend.combatmarker;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import java.lang.reflect.Method;
import java.util.Optional;

@Mod.EventBusSubscriber(modid = CombatMarkerMod.MODID, value = Dist.CLIENT)
public class JeiHookHandler {

    @SubscribeEvent
    public static void onScreenKeyPressed(ScreenEvent.KeyPressed.Pre event) {
        // Клавиша K (или кнопка закрепления рецепта) в любом инвентаре или окне JEI
        if (event.getKeyCode() == GLFW.GLFW_KEY_K && Screen.hasControlDown()) {
            ItemStack hovered = getHoveredStackEverywhere(event.getScreen());
            if (!hovered.isEmpty()) {
                if (RecipeAndNoteManager.pinRecipeForStack(hovered)) {
                    Minecraft.getInstance().player.displayClientMessage(
                            Component.literal("📌 Рецепт крафта [" + hovered.getHoverName().getString() + "] закреплён в Combat Marker!")
                                    .withStyle(ChatFormatting.GREEN),
                            true
                    );
                    event.setCanceled(true);
                } else {
                    Minecraft.getInstance().player.displayClientMessage(
                            Component.literal("⚠ Для [" + hovered.getHoverName().getString() + "] не найден рецепт верстака.")
                                    .withStyle(ChatFormatting.YELLOW),
                            true
                    );
                }
            }
        }
    }

    // Универсальный поиск предмета под курсором: сначала в слотах GUI, затем через рефлексию JEI API
    public static ItemStack getHoveredStackEverywhere(Screen screen) {
        if (screen instanceof AbstractContainerScreen<?> containerScreen) {
            Slot slot = containerScreen.getSlotUnderMouse();
            if (slot != null && slot.hasItem()) {
                return slot.getItem();
            }
        }

        // Проверяем, наведён ли курсор на предмет в правой панели или рецепте JEI
        try {
            Class<?> runtimeHolder = Class.forName("mezz.jei.common.Internal");
            Method getRuntime = runtimeHolder.getMethod("getJeiRuntime");
            Object runtime = getRuntime.invoke(null);
            if (runtime != null) {
                Object ingredientListOverlay = runtime.getClass().getMethod("getIngredientListOverlay").invoke(runtime);
                if (ingredientListOverlay != null) {
                    Optional<?> underMouse = (Optional<?>) ingredientListOverlay.getClass().getMethod("getIngredientUnderMouse").invoke(ingredientListOverlay);
                    if (underMouse != null && underMouse.isPresent()) {
                        Object typedIng = underMouse.get();
                        Object ing = typedIng.getClass().getMethod("getIngredient").invoke(typedIng);
                        if (ing instanceof ItemStack st) return st;
                    }
                }
                Object bookmarkOverlay = runtime.getClass().getMethod("getBookmarkOverlay").invoke(runtime);
                if (bookmarkOverlay != null) {
                    Optional<?> underMouse = (Optional<?>) bookmarkOverlay.getClass().getMethod("getIngredientUnderMouse").invoke(bookmarkOverlay);
                    if (underMouse != null && underMouse.isPresent()) {
                        Object typedIng = underMouse.get();
                        Object ing = typedIng.getClass().getMethod("getIngredient").invoke(typedIng);
                        if (ing instanceof ItemStack st) return st;
                    }
                }
            }
        } catch (Throwable ignored) {}

        return ItemStack.EMPTY;
    }
}
