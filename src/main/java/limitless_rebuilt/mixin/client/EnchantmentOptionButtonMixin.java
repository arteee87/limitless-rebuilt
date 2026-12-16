package limitless_rebuilt.mixin.client;

import limitless_rebuilt.config.Configuration;
import limitless_rebuilt.config.enchantment.entry.normalization.EnchantmentNormalizationEntry;
import limitless_rebuilt.enchantment.ExperienceUtil;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.inventory.EnchantmentOptionButton;
import net.minecraft.world.inventory.EnchantmentMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * One enchantment option of the enchanting table screen.
 *
 * <p>26.4 moved the per-option drawing out of the screen and into this widget: the button prints
 * the level the table asks for, and the screen's normalized cost used to be drawn by the screen
 * itself at fixed offsets. Both hooks follow the text to the widget — the cap on the read the
 * button makes, and the "(N)" line drawn next to the option it belongs to.
 */
@Environment(EnvType.CLIENT)
@Mixin(EnchantmentOptionButton.class)
public abstract class EnchantmentOptionButtonMixin {
	@Shadow
	private EnchantmentMenu menu;

	@Shadow
	private int index;

	private static final int COLOR_ENABLED = 13172623;
	private static final int OUTLINE_ENABLED = 2957570;
	private static final int COLOR_DISABLED = 9199709;
	private static final int OUTLINE_DISABLED = 4666671;

	/**
	 * The level printed on the option must answer the configured limit, not the raw power: the same
	 * array the screen caps feeds this read, and an uncapped number here is the one the player sees
	 * on every frame of the screen.
	 */
	@Redirect(
			method = "extractContents",
			at = @At(value = "FIELD", target = "Lnet/minecraft/world/inventory/EnchantmentMenu;costs:[I", ordinal = 0)
	)
	private int[] limitless_cappedRequirement(EnchantmentMenu handler) {
		return ExperienceUtil.capRequiredLevels(
				handler.costs,
				Configuration.instance.enchantment.maxLevelRequirement);
	}

	/**
	 * What the player really pays for this option, printed next to it while the table charges more
	 * than normalization leaves.
	 *
	 * <p>The condition and the outline are the screen's own from 26.3: the line appears only above
	 * the level the player is past anyway, and its color answers whether the lapis slot is filled.
	 * The position is relative to the option now — seventy eight pixels right and five down lands
	 * where the screen's fixed offset did, because the option keeps the same width and row pitch.
	 * The power read here is deliberately the raw one: the condition compares against what the
	 * table actually charges, not against the capped display value. The button returns early when
	 * the capped cost is zero, so this hooks every return rather than only the final one.
	 */
	@Inject(method = "extractContents", at = @At("RETURN"))
	private void limitless_showNormalizedCost(GuiGraphicsExtractor context, CallbackInfo info) {
		EnchantmentNormalizationEntry normalization = Configuration.instance.enchantment.normalization;
		Minecraft minecraft = Minecraft.getInstance();

		if (!normalization.enabled || minecraft.player == null || minecraft.player.getAbilities().instabuild) {
			return;
		}

		int power = this.menu.costs[this.index];

		if (power <= 0 || minecraft.player.experienceLevel <= Math.max(normalization.offset, power)) {
			return;
		}

		EnchantmentOptionButton button = (EnchantmentOptionButton) (Object) this;
		int relative = ExperienceUtil.relativeCost(minecraft.player, normalization.offset, this.index + 1);
		String text = "(%d)".formatted(relative);
		int x = button.getX() + 78;
		int y = button.getY() + 5;

		boolean affordable = this.menu.getGoldCount() >= this.index + 1;
		int color = affordable ? COLOR_ENABLED : COLOR_DISABLED;
		int outline = affordable ? OUTLINE_ENABLED : OUTLINE_DISABLED;

		context.text(minecraft.font, text, x - 1, y, outline, false);
		context.text(minecraft.font, text, x + 1, y, outline, false);
		context.text(minecraft.font, text, x, y - 1, outline, false);
		context.text(minecraft.font, text, x, y + 1, outline, false);
		context.text(minecraft.font, text, x, y, color, false);
	}
}