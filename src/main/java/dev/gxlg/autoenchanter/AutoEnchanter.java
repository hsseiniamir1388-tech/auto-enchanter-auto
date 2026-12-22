package dev.gxlg.autoenchanter;

import net.fabricmc.api.ClientModInitializer;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;

import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class AutoEnchanter implements ClientModInitializer {
	public static final String MOD_ID = "auto-enchanter";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitializeClient() {
		LOGGER.info("Hello from Auto Enchanter!");
		Xp.load();

		ClientCommandRegistrationCallback.EVENT.register((l, d) -> l
				.register(ClientCommandManager.literal("autoenchanter")
						.then(ClientCommandManager.literal("cancel").executes(Worker::cancelCommand))
						.then(ClientCommandManager.literal("setlever").executes(ctx -> {
							MinecraftClient mc = MinecraftClient.getInstance();
							if (mc.world != null && mc.crosshairTarget != null && mc.crosshairTarget.getType() == HitResult.Type.BLOCK
								&& mc.world.getBlockState(((BlockHitResult) mc.crosshairTarget).getBlockPos()).isOf(Blocks.LEVER)) {
								Xp.setLever(((BlockHitResult) mc.crosshairTarget).getBlockPos());
								ctx.getSource().sendFeedback(Text.of("Lever saved: " + Xp.getLever().toShortString()));
							} else {
								ctx.getSource().sendFeedback(Text.of("Look at the lever first, then use this command"));
							}
							return 0;
						}))
						.then(ClientCommandManager.literal("shulkers").executes(ctx -> {
							var lines = Shulk.describe(MinecraftClient.getInstance());
							if (lines.isEmpty()) ctx.getSource().sendFeedback(Text.of("No shulker box within reach"));
							for (String line : lines) ctx.getSource().sendFeedback(Text.of(line));
							return 0;
						}))
						.then(ClientCommandManager.literal("clearlever").executes(ctx -> {
							Xp.setLever(null);
							ctx.getSource().sendFeedback(Text.of("Saved lever cleared (nearest lever is used)"));
							return 0;
						}))
				)
		);
	}
}