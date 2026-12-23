package dev.gxlg.autoenchanter;

import net.fabricmc.api.ClientModInitializer;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import org.lwjgl.glfw.GLFW;

import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class AutoEnchanter implements ClientModInitializer {
	public static final String MOD_ID = "auto-enchanter";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
	/** Stop keys: End and Numpad 6. Read straight from the keyboard, so they also work while an anvil screen is open. */
	public static final int STOP_KEY = GLFW.GLFW_KEY_END;
	public static final int STOP_KEY_KP = GLFW.GLFW_KEY_KP_6;

	public static boolean stopKeyDown() {
		MinecraftClient c = MinecraftClient.getInstance();
		if (c.getWindow() == null) return false;
		long h = c.getWindow().getHandle();
		return GLFW.glfwGetKey(h, STOP_KEY) == GLFW.GLFW_PRESS || GLFW.glfwGetKey(h, STOP_KEY_KP) == GLFW.GLFW_PRESS;
	}

	private static final int[] INPUT_KEYS = {
			GLFW.GLFW_KEY_W, GLFW.GLFW_KEY_A, GLFW.GLFW_KEY_S, GLFW.GLFW_KEY_D,
			GLFW.GLFW_KEY_SPACE, GLFW.GLFW_KEY_LEFT_SHIFT, GLFW.GLFW_KEY_ESCAPE,
			GLFW.GLFW_KEY_E, GLFW.GLFW_KEY_Q
	};

	// A key or mouse button that is already down when Auto set starts is not a takeover: it may be held from walking to the
	// station, or stuck after alt-tab. Only a fresh press after that counts.
	private static final boolean[] keyWasDown = new boolean[INPUT_KEYS.length];
	private static boolean mouseWasDown = false;

	/** Remember what is already held right now, so only new presses stop the run. */
	public static void armInputWatch() {
		MinecraftClient c = MinecraftClient.getInstance();
		if (c.getWindow() == null) return;
		long h = c.getWindow().getHandle();
		for (int i = 0; i < INPUT_KEYS.length; i++) keyWasDown[i] = GLFW.glfwGetKey(h, INPUT_KEYS[i]) == GLFW.GLFW_PRESS;
		mouseWasDown = GLFW.glfwGetMouseButton(h, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS
				|| GLFW.glfwGetMouseButton(h, GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_PRESS;
	}

	/** True when the player really takes over (the walks of the mod only change the game keys, never the real keyboard state). */
	public static boolean userInput() {
		MinecraftClient c = MinecraftClient.getInstance();
		if (c.getWindow() == null) return false;
		if (c.currentScreen instanceof net.minecraft.client.gui.screen.ChatScreen) return false; // typing in chat is not taking over
		long h = c.getWindow().getHandle();
		if (c.currentScreen != null) {
			// A screen is open: typing in the anvil name box or pressing E to close a window is not a takeover.
			// Only Esc (backing out of the anvil) stops the run; End / Numpad 6 and the Cancel button always work.
			return GLFW.glfwGetKey(h, GLFW.GLFW_KEY_ESCAPE) == GLFW.GLFW_PRESS;
		}
		for (int i = 0; i < INPUT_KEYS.length; i++) {
			boolean down = GLFW.glfwGetKey(h, INPUT_KEYS[i]) == GLFW.GLFW_PRESS;
			if (!down) keyWasDown[i] = false; // released: the next press counts again
			else if (!keyWasDown[i]) return true; // a fresh press while the bot works
		}
		boolean mouse = GLFW.glfwGetMouseButton(h, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS
				|| GLFW.glfwGetMouseButton(h, GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_PRESS;
		if (!mouse) { mouseWasDown = false; return false; }
		return !mouseWasDown;
	}

	@Override
	public void onInitializeClient() {
		LOGGER.info("Hello from Auto Enchanter!");
		Config.load();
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
