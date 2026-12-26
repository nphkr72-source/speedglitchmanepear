package com.speedglitch;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * /speedglitch <player> (toggle): that player builds up walking speed the longer they keep walking.
 * It takes 1 minute 30 seconds of walking to reach full speed (+100%). Standing still for 5 seconds
 * throws the momentum away. Uses an attribute modifier, so there are no particles and no effect icon.
 */
public final class SpeedGlitch {
    private static final Identifier MODIFIER_ID = Identifier.fromNamespaceAndPath("speedglitch", "momentum");

    // ---- tweak these ----
    private static final int FULL_SPEED_TICKS = 30 * 20;  // walking time to reach full speed (20 ticks = 1 second)
    private static final double MAX_BONUS = 1.0;          // +100% = double walking speed at full momentum
    private static final int STOP_TICKS = 15 * 20;         // standing still this long loses all momentum
    // ---------------------

    private static final double MOVE_THRESHOLD = 0.03;     // blocks per tick that count as walking
    private static final double TELEPORT_THRESHOLD = 2.0;  // bigger jumps (teleports, pearls) are ignored

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static final class State {
        Vec3 last;
        int momentum;
        int idle;
    }

    private static final class Data {
        List<String> players = new ArrayList<>();
    }

    private static final Set<UUID> AFFECTED = new HashSet<>();
    private static final Map<UUID, State> STATES = new HashMap<>();

    private SpeedGlitch() {}

    private static Path configPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("speedglitch.json");
    }

    private static void load() {
        AFFECTED.clear();
        try {
            Path p = configPath();
            if (Files.exists(p)) {
                Data d = GSON.fromJson(Files.readString(p), Data.class);
                if (d != null && d.players != null) {
                    for (String s : d.players) AFFECTED.add(UUID.fromString(s));
                }
            }
        } catch (Exception e) {
            // a broken config just means nobody is affected yet
        }
    }

    private static void save() {
        try {
            Data d = new Data();
            for (UUID id : AFFECTED) d.players.add(id.toString());
            Files.writeString(configPath(), GSON.toJson(d));
        } catch (Exception e) {
            // ignore
        }
    }

    public static void register() {
        load();
        ServerTickEvents.END_SERVER_TICK.register(SpeedGlitch::tick);
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> STATES.clear());

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(Commands.literal("speedglitch")
                        .requires(src -> src.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
                        .then(Commands.argument("target", EntityArgument.player())
                                .executes(ctx -> {
                                    ServerPlayer target = EntityArgument.getPlayer(ctx, "target");
                                    UUID id = target.getUUID();
                                    String name = target.getName().getString();
                                    if (AFFECTED.remove(id)) {
                                        STATES.remove(id);
                                        removeModifier(target);
                                        save();
                                        ctx.getSource().sendSuccess(
                                                () -> Component.literal("Speed glitch removed from " + name), true);
                                    } else {
                                        AFFECTED.add(id);
                                        save();
                                        ctx.getSource().sendSuccess(
                                                () -> Component.literal("Speed glitch added to " + name), true);
                                    }
                                    return 1;
                                }))));
    }

    private static void removeModifier(ServerPlayer p) {
        AttributeInstance inst = p.getAttribute(Attributes.MOVEMENT_SPEED);
        if (inst != null && inst.getModifier(MODIFIER_ID) != null) {
            inst.removeModifier(MODIFIER_ID);
        }
    }

    private static void tick(MinecraftServer server) {
        for (UUID id : new ArrayList<>(AFFECTED)) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null) {
                STATES.remove(id);
                continue;
            }
            State st = STATES.computeIfAbsent(id, k -> new State());
            Vec3 pos = p.position();

            if (st.last != null) {
                double dx = pos.x - st.last.x;
                double dz = pos.z - st.last.z;
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d <= TELEPORT_THRESHOLD) {
                    boolean walking = d >= MOVE_THRESHOLD && !p.isPassenger() && !p.isFallFlying();
                    if (walking) {
                        st.idle = 0;
                        st.momentum = Math.min(FULL_SPEED_TICKS, st.momentum + 1);
                    } else {
                        st.idle++;
                        if (st.idle >= STOP_TICKS) st.momentum = 0; // stopped for 5 seconds: momentum is gone
                    }
                }
            }
            st.last = pos;

            apply(p, st);
        }
    }

    private static void apply(ServerPlayer p, State st) {
        AttributeInstance inst = p.getAttribute(Attributes.MOVEMENT_SPEED);
        if (inst == null) return;

        double bonus = MAX_BONUS * st.momentum / (double) FULL_SPEED_TICKS;
        bonus = Math.round(bonus * 200.0) / 200.0; // update in 0.5% steps so we do not spam packets

        AttributeModifier current = inst.getModifier(MODIFIER_ID);
        if (bonus <= 0) {
            if (current != null) inst.removeModifier(MODIFIER_ID);
            return;
        }
        if (current == null || Math.abs(current.amount() - bonus) > 1e-9) {
            inst.addOrUpdateTransientModifier(
                    new AttributeModifier(MODIFIER_ID, bonus, AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
        }
    }
}
