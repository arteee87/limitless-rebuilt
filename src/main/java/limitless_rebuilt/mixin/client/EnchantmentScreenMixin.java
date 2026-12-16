package limitless_rebuilt.mixin.client;

import java.util.ArrayList;
import java.util.List;
import limitless_rebuilt.LimitlessLogger;
import org.spongepowered.asm.mixin.Unique;
import limitless_rebuilt.config.Configuration;
import limitless_rebuilt.enchantment.ExperienceUtil;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.EnchantmentScreen;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.item.enchantment.Enchantment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Enchanting table screen.
 *
 * <p>Shows the level a player really pays next to the level the table asks for, and optionally
 * lists the enchantments the table would offer instead of the mystery phrase.
 *
 * <p>26.4 moved the option rendering into {@code EnchantmentOptionButton} widgets and split the
 * screen's own reads of the requirement array across four private methods: the per-slot loop that
 * skips a slot the table did not fill, the active state of each button, the tooltip body, and the
 * page-turn animation. The cap follows every read that reaches the player's eyes or the button
 * state; the animation read stays untouched for the reason given below.
 */
@Environment(EnvType.CLIENT)
@Mixin(EnchantmentScreen.class)
public abstract class EnchantmentScreenMixin extends AbstractContainerScreen<EnchantmentMenu> {
	protected EnchantmentScreenMixin(EnchantmentMenu handler, Inventory inventory, Component title) {
		super(handler, inventory, title);
	}

	/** Set once per screen so the requirement is logged on open rather than on every frame. */
	@Unique
	private String limitlessLastRequirement;

	/**
	 * Bounds the level requirement the screen itself checks.
	 *
	 * <p>The screen never asks the server before offering an option: it reads the requirement array
	 * to compare against {@code experienceLevel}, to print "Level Requirement: %s", and to pick the
	 * greyed-out button texture. Capping only {@code EnchantmentScreenHandler#onButtonClick} is
	 * therefore not enough — the click is never sent, because the client already refused the option.
	 *
	 * <p>The value shown as the enchantment level comes from {@code enchantmentLevel}, a different
	 * array, so what the table offers is unaffected. The page-turn animation also reads the array,
	 * but only to test it for zero while animating, and clamping there would break that animation
	 * at a limit of zero, so that read is left alone.
	 */
	@Redirect(
			method = "tickTooltipAndActiveState",
			at = @At(value = "FIELD", target = "Lnet/minecraft/world/inventory/EnchantmentMenu;costs:[I", ordinal = 0)
	)
	private int[] limitless_activeRequirement(EnchantmentMenu handler) {
		return cappedRequirement(handler);
	}

	@Redirect(
			method = "tickTooltipAndActiveState",
			at = @At(value = "FIELD", target = "Lnet/minecraft/world/inventory/EnchantmentMenu;costs:[I", ordinal = 1)
	)
	private int[] limitless_activeComparison(EnchantmentMenu handler) {
		return cappedRequirement(handler);
	}

	@Redirect(
			method = "getClue",
			at = @At(value = "FIELD", target = "Lnet/minecraft/world/inventory/EnchantmentMenu;costs:[I", ordinal = 0)
	)
	private int[] limitless_clueRequirement(EnchantmentMenu handler) {
		return cappedRequirement(handler);
	}

	@Redirect(
			method = "getTooltip",
			at = @At(value = "FIELD", target = "Lnet/minecraft/world/inventory/EnchantmentMenu;costs:[I", ordinal = 0)
	)
	private int[] limitless_tooltipRequirement(EnchantmentMenu handler) {
		return cappedRequirement(handler);
	}

	@Redirect(
			method = "getTooltip",
			at = @At(value = "FIELD", target = "Lnet/minecraft/world/inventory/EnchantmentMenu;costs:[I", ordinal = 1)
	)
	private int[] limitless_tooltipRequirementText(EnchantmentMenu handler) {
		return cappedRequirement(handler);
	}

	private int[] cappedRequirement(EnchantmentMenu handler) {
		return ExperienceUtil.capRequiredLevels(
				handler.costs,
				Configuration.instance.enchantment.maxLevelRequirement);
	}

	/**
	 * Reports the requirement of every slot, to confirm the cap took hold.
	 *
	 * <p>The guard used to be a plain printed-once flag, which made this blind for the rest of the
	 * session: swapping the item in the table re-offers completely different levels and nothing was
	 * printed. A stack the mod refuses to enchant offers zero in all three slots, and that is precisely
	 * the case worth reading — so the three lines are built first and compared, the same way the anvil
	 * screen compares its own.
	 *
	 * <p>26.4 deleted {@code extractRenderState}, so the line is reported from the per-tick hook the
	 * screen already runs while it is open; the comparison keeps it to one line per change.
	 */
	@Inject(method = "containerTick", at = @At("HEAD"))
	private void logRequirement(CallbackInfo info) {
		if (!Configuration.instance.debug || minecraft.player == null) {
			return;
		}

		int limit = Configuration.instance.enchantment.maxLevelRequirement;
		StringBuilder builder = new StringBuilder();

		for (int slot = 0; slot < menu.costs.length; slot++) {
			int offered = menu.costs[slot];
			int required = ExperienceUtil.capRequiredLevel(offered, limit);

			builder.append("slot %d: offered level=%d, required=%d (limit %d), player has %d -> %s%n"
					.formatted(
							slot,
							offered,
							required,
							limit,
							minecraft.player.experienceLevel,
							minecraft.player.experienceLevel >= required ? "affordable" : "NOT affordable"));
		}

		String message = builder.toString();

		if (!message.equals(this.limitlessLastRequirement)) {
			this.limitlessLastRequirement = message;
			LimitlessLogger.debug(message.stripTrailing());
		}
	}

	/**
	 * Lists every enchantment the table offers in place of the tooltip the vanilla screen built.
	 *
	 * <p>26.4 builds the tooltip body inside {@code getTooltip} as
	 * {@code joinLines(clue, EMPTY, costs)} and only then wraps it in
	 * {@code Tooltip.create(body, costs)}. The varargs {@code joinLines} call is therefore the hook:
	 * its first element is the mystery clue, so replacing that element with the revealed names keeps
	 * the blank line and the cost lines in place, in the order the 26.3 screen used. A slot the table
	 * did not fill carries -1 in both clue arrays and is skipped, and when nothing is found at all the
	 * vanilla body stands. The tooltip narration is the cost page from vanilla and is left untouched.
	 */
	@Redirect(
			method = "getTooltip",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/network/chat/CommonComponents;joinLines([Lnet/minecraft/network/chat/Component;)Lnet/minecraft/network/chat/Component;"
			)
	)
	private Component revealEnchantments(Component[] parts) {
		if (!Configuration.instance.enchantment.revealEnchantments
				|| minecraft.player == null
				|| minecraft.level == null) {
			return CommonComponents.joinLines(parts);
		}

		RegistryAccess registries = minecraft.level.registryAccess();
		Registry<Enchantment> registry = registries.lookupOrThrow(Registries.ENCHANTMENT);
		List<Component> revealed = new ArrayList<>();

		for (int slot = 0; slot < menu.costs.length; slot++) {
			int id = menu.enchantClue[slot];
			int level = menu.levelClue[slot];

			// the handler stores -1 in both for a slot the table did not fill
			if (id < 0 || level < 0) {
				continue;
			}

			Holder.Reference<Enchantment> enchantment = registry.get(id).orElse(null);

			if (enchantment != null) {
				revealed.add(Enchantment.getFullname(enchantment, level));
			}
		}

		if (revealed.isEmpty()) {
			return CommonComponents.joinLines(parts);
		}

		List<Component> combined = new ArrayList<>(revealed);
		for (int i = 1; i < parts.length; i++) {
			combined.add(parts[i]);
		}

		return CommonComponents.joinLines(combined);
	}
}