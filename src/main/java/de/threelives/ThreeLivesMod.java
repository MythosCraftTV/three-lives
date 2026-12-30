package de.threelives;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.server.players.UserBanListEntry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class ThreeLivesMod implements ModInitializer {

    private static final String MOD_ID = "three_lives";
    private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private static final int MAX_LIVES = 3;
    private static final String BAN_REASON = "Alle 3 Leben verbraucht!";
    private static final String FULL_HEART = "\u2764";          // rotes Herz
    private static final String EMPTY_HEART = "\uD83D\uDDA4";   // schwarzes Herz, grau eingefärbt

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Path file = FabricLoader.getInstance().getConfigDir().resolve("three_lives.json");
    private final Map<UUID, Integer> lives = new HashMap<>();
    // Spieler, die am Ende des Ticks gebannt werden (nicht mitten in der Todeslogik kicken)
    private final List<ServerPlayer> pendingBans = new ArrayList<>();

    @Override
    public void onInitialize() {
        load();

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> onJoin(handler.getPlayer()));

        ServerLivingEntityEvents.AFTER_DEATH.register((entity, damageSource) -> {
            if (entity instanceof ServerPlayer player) {
                onDeath(player);
            }
        });

        ServerTickEvents.END_SERVER_TICK.register(this::onEndTick);

        LOGGER.info("Three Lives geladen ({} gespeicherte Spieler)", lives.size());
    }

    private void onJoin(ServerPlayer player) {
        Integer current = lives.get(player.getUUID());
        // Neuer Spieler, oder ein Admin hat einen ausgeschiedenen Spieler per /pardon entbannt
        if (current == null || current <= 0) {
            lives.put(player.getUUID(), MAX_LIVES);
            save();
        }
        showHearts(player);
    }

    private void onDeath(ServerPlayer player) {
        int current = lives.getOrDefault(player.getUUID(), MAX_LIVES);
        if (current <= 0) {
            return;
        }

        int remaining = current - 1;
        lives.put(player.getUUID(), remaining);
        save();

        if (remaining == 0) {
            pendingBans.add(player);
        }
    }

    private void onEndTick(MinecraftServer server) {
        if (!pendingBans.isEmpty()) {
            for (ServerPlayer player : pendingBans) {
                ban(server, player);
            }
            pendingBans.clear();
        }
                // Die Actionbar blendet nach wenigen Sekunden aus, daher jede Sekunde neu senden
        if (server.getTickCount() % 20 == 0) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                showHearts(player);
            }
        }
    }

    private void showHearts(ServerPlayer player) {
        int remaining = lives.getOrDefault(player.getUUID(), MAX_LIVES);
        MutableComponent text = Component.empty();

        for (int i = 0; i < MAX_LIVES; i++) {
            if (i > 0) {
                text.append(" ");
            }
            boolean full = i < remaining;
            text.append(Component.literal(full ? FULL_HEART : EMPTY_HEART)
                    .withStyle(full ? ChatFormatting.RED : ChatFormatting.DARK_GRAY));
        }

        player.connection.send(new ClientboundSetActionBarTextPacket(text));
    }

    private void ban(MinecraftServer server, ServerPlayer player) {
        NameAndId id = new NameAndId(player.getGameProfile());
        // null bei "created" = jetzt, null bei "expires" = dauerhaft
        server.getPlayerList().getBans().add(new UserBanListEntry(id, null, MOD_ID, null, BAN_REASON));
        player.connection.disconnect(Component.literal(BAN_REASON));
        LOGGER.info("{} wurde gebannt: {}", id.name(), BAN_REASON);
    }

    private void load() {
        if (!Files.exists(file)) {
            return;
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            Map<UUID, Integer> data = GSON.fromJson(reader, new TypeToken<Map<UUID, Integer>>() {}.getType());
            if (data != null) {
                lives.putAll(data);
            }
        } catch (IOException | RuntimeException e) {
            // Lieber abbrechen, als alle Leben stillschweigend zurückzusetzen
            throw new IllegalStateException("Konnte " + file + " nicht lesen", e);
        }
    }

    private void save() {
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.createDirectories(file.getParent());
            try (Writer writer = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                GSON.toJson(lives, writer);
            }
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            LOGGER.error("Konnte {} nicht speichern", file, e);
        }
    }
}

        // Die Actionbar blendet nach wenigen Sekunden aus, daher jede Sekunde neu sen
