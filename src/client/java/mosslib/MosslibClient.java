package mosslib;

import mosslib.core.bedrock.BedrockCache;
import mosslib.core.bedrock.command.BedrockDebugCommand;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.resources.Identifier;

import static mosslib.MossLib.MOD_ID;

public class MosslibClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
        BedrockCache.register(Identifier.fromNamespaceAndPath(MOD_ID, "bedrock"));
        BedrockDebugCommand.register();
    }
}