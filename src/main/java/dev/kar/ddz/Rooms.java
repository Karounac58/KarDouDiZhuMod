package dev.kar.ddz;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.security.SecureRandom;
import java.util.*;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;
import static dev.kar.ddz.Network.*;

/** Confined to the logical server thread, including payload callbacks. */
final class Rooms {
    private static final Map<Integer, Room> tables = new LinkedHashMap<>();
    private static final Map<UUID, Room> members = new HashMap<>();
    private static final Random random = new SecureRandom();
    private static long sequence;
    private static int nextId = 1000;

    static void clear() {
        members.clear();
        tables.clear();
    }

    static void commands(RegisterCommandsEvent event) {
        var root = literal("ddz").executes(c -> open(c.getSource().getPlayerOrException()))
            .then(literal("create").executes(c -> open(c.getSource().getPlayerOrException())))
            .then(literal("join").then(argument("id", IntegerArgumentType.integer(1000))
                .suggests((c, builder) -> {
                    for (Room r : tables.values())
                        if (r.game.phase == Game.Phase.WAIT) builder.suggest(r.id);
                    return builder.buildFuture();
                })
                .executes(c -> join(c.getSource().getPlayerOrException(),
                        tables.get(IntegerArgumentType.getInteger(c, "id"))))))
            .then(literal("list").executes(c -> {
                ServerPlayer p = c.getSource().getPlayerOrException();
                tell(p, "附近可加入的牌桌");
                int total = 0;
                for (Room r : tables.values()) {
                    if (r.game.phase != Game.Phase.WAIT || !r.near(p, 16)) continue;
                    tell(p, "#" + r.id + "   " + r.name(r.host()) + "   " + r.size() + "/3");
                    total++;
                }
                if (total == 0) tell(p, "请放置翡翠斗地主桌后右键入座");
                return 1;
            }))
            .then(literal("bots").executes(c -> {
                ServerPlayer p = c.getSource().getPlayerOrException();
                if (!members.containsKey(p.getUUID()) && open(p) == 0) return 0;
                Room r = members.get(p.getUUID());
                r.fill(p);
                return 1;
            }))
            .then(literal("leave").executes(c -> {
                ServerPlayer p = c.getSource().getPlayerOrException();
                Room r = members.get(p.getUUID());
                if (r == null) return tell(p, "你还未入座");
                r.leave(p, false);
                return 1;
            }));
        var voice = literal("voice").executes(c -> tell(c.getSource().getPlayerOrException(),
                "/ddz voice 后接 coffee、seventeen、bombshow、dede 或其他提示词。mute 切换互动语音，不影响报牌。"));
        for (String key : Clips.CHAT.keySet())
            voice.then(literal(key).executes(c -> voice(c.getSource().getPlayerOrException(), key)));
        voice.then(literal("mute").executes(c -> voice(c.getSource().getPlayerOrException(), "mute")));
        event.getDispatcher().register(root.then(voice));
    }

    private static int voice(ServerPlayer p, String key) {
        Room r = members.get(p.getUUID());
        if (r == null || p.getVehicle() != r.chairs[r.seat(p)]) return tell(p, "请先入座");
        int actor = r.seat(p);
        if (key.equals("mute")) {
            r.muted[actor] = !r.muted[actor];
            tell(p, r.muted[actor] ? "已屏蔽同桌互动语音" : "已恢复同桌互动语音");
            return 1;
        }
        if (r.muted[actor]) return tell(p, "输入 /ddz voice mute 恢复互动语音");
        int now = p.getServer().getTickCount();
        if (now < r.nextChat || now < r.nextLine[actor]) return tell(p, "请稍后再发送互动语音");
        r.nextChat = now + 60;
        r.nextLine[actor] = now + 160;
        var cue = Clips.chat(actor,key);
        String caption = "【语音】"+r.name(actor)+"  "+Clips.CHAT.get(key);
        for (int i=0; i<3; i++) {
            if (r.bot(i) || r.muted[i]) continue;
            var listener = p.getServer().getPlayerList().getPlayer(r.ids[i]);
            if (listener != null) r.send(listener,caption,cue);
        }
        return 1;
    }

    private static int tell(ServerPlayer player, String message) {
        player.sendSystemMessage(Component.literal("§6[斗地主] §f" + message));
        return 0;
    }

    static int sit(ServerPlayer p, BlockPos pos) {
        var location = GlobalPos.of(p.level().dimension(), pos.immutable());
        for (Room r : tables.values()) {
            if (location.equals(r.location)) return join(p, r);
        }
        return create(p, location);
    }

    private static int open(ServerPlayer p) {
        Room r = members.get(p.getUUID());
        if (r != null) {
            r.send(p, "");
            tell(p,"左键选牌，右键确认桌面操作，按 Shift 离桌");
            return 1;
        }
        if (p.pick(5,0,false) instanceof net.minecraft.world.phys.BlockHitResult hit) {
            var pos = hit.getBlockPos();
            var state = p.level().getBlockState(pos);
            if (state.getBlock() instanceof TableBlock) return sit(p, TableBlock.center(pos, state));
        }
        return tell(p, "请对准翡翠斗地主桌并右键入座，单人练习可对准牌桌输入 /ddz bots");
    }

    private static int create(ServerPlayer p, GlobalPos location) {
        if (members.containsKey(p.getUUID())) return open(p);
        Room r = new Room(nextId++, location);
        int result = join(p, r);
        if (result == 1) tables.put(r.id, r);
        return result;
    }

    private static int join(ServerPlayer p, Room r) {
        if (r == null) return tell(p, "找不到这张牌桌");
        if (members.get(p.getUUID()) == r) return open(p);
        if (members.containsKey(p.getUUID())) return tell(p, "请先用 /ddz leave 离开当前牌桌");
        if (r.game.phase != Game.Phase.WAIT) return tell(p, "本桌已开局");
        if (!r.near(p, 5.5)) return tell(p,"请走到牌桌旁边再入座");
        int slot = -1;
        double best = Double.MAX_VALUE;
        for (int i=0; i<3; i++) {
            BlockPos seat = Chair.spot(r.location.pos(),i);
            double distance = seat.distToCenterSqr(p.position());
            if (r.names[i] == null && distance < best && Chair.clear(p.level(),seat) && Chair.canReach(p,seat)
                    && p.level().getEntitiesOfClass(Chair.class, new net.minecraft.world.phys.AABB(seat)).isEmpty()) {
                best = distance;
                slot = i;
            }
        }
        if (slot < 0) return tell(p,"南、东、西需各留一个有地板的座位，座位上方请留三格空间");
        r.chairs[slot] = Chair.mount(p, r.location.pos(), slot);
        if (r.chairs[slot] == null) return tell(p,"暂时不能入座，请先离开其他载具");
        if (r.size() == 0) r.owner = slot;
        r.ids[slot] = p.getUUID();
        r.names[slot] = p.getGameProfile().getName();
        members.put(p.getUUID(), r);
        if (r.size() == 3) r.game.deal();
        r.update(p.getServer(), "");
        return 1;
    }

    static void handle(ServerPlayer p, Action a) {
        Room r = members.get(p.getUUID());
        if (r == null || a.revision() != r.revision) return;
        int seat = r.seat(p);
        if (p.getVehicle() != r.chairs[seat] || !r.near(p,3)) return;
        Game g = r.game;
        switch (a.button()) {
            case BOTS -> r.fill(p);
            case READY -> {
                if (g.phase != Game.Phase.END || r.ready[seat]) return;
                r.ready[seat] = true;
                for (int i = 0; i < 3; i++) {
                    if (!r.bot(i) && !r.ready[i]) {
                        r.broadcast(p.getServer(), "");
                        return;
                    }
                }
                r.restart(p.getServer());
            }
            case BID, PLAY -> {
                if (g.turn != seat) return;
                int oldDeals = g.deals;
                String error = a.button() == Button.BID
                        ? g.call(seat, (int)Math.clamp(a.value(), -1, 4)) : g.play(seat, a.value());
                if (error != null) r.send(p, error);
                else r.update(p.getServer(), g.deals != oldDeals ? "无人叫分，已重新发牌" : "");
            }
        }
    }

    static void logout(ServerPlayer p) {
        Room r = members.get(p.getUUID());
        if (r != null) r.leave(p, true);
    }

    static void login(ServerPlayer p) {
        Room r = members.get(p.getUUID());
        if (r == null) return;
        int i = r.seat(p);
        if (!r.near(p,5.5) || (r.chairs[i] = Chair.mount(p,r.location.pos(),i)) == null) {
            r.leave(p, false);
            return;
        }
        r.offline[i] = false;
        tell(p, "已恢复原牌桌座位");
        r.broadcast(p.getServer(), "");
    }

    static void destroy(net.minecraft.world.level.Level level, BlockPos pos) {
        for (Room r : List.copyOf(tables.values())) {
            if (r.location.equals(GlobalPos.of(level.dimension(),pos))) r.close(level.getServer());
        }
    }

    static void tick(MinecraftServer server) {
        if (tables.isEmpty()) return;
        for (Room r : List.copyOf(tables.values())) {
            var level = server.getLevel(r.location.dimension());
            if (level == null || !(level.getBlockState(r.location.pos()).getBlock() instanceof TableBlock)) {
                r.close(server);
                continue;
            }
            for (int i=0; i<3; i++) {
                if (r.bot(i)) continue;
                var p = server.getPlayerList().getPlayer(r.ids[i]);
                if (p != null && (!p.isAlive() || p.getVehicle() != r.chairs[i] || !r.near(p,3)))
                    r.leave(p,false);
            }
            if (!tables.containsKey(r.id)) continue;
            if (server.getTickCount()%20 == 0) r.spectators(server);
            Game g = r.game;
            if (!g.active() || --r.remaining > 0) continue;
            boolean bot = r.bot(g.turn);
            String actor = r.name(g.turn);
            g.auto();
            r.update(server, bot ? "" : actor + " 超时，已代打");
        }
    }

    private static final class Room {
        final int id;
        final GlobalPos location;
        final UUID[] ids = new UUID[3];
        final String[] names = new String[3];
        final boolean[] offline = new boolean[3], ready = new boolean[3];
        final boolean[] muted = new boolean[3];
        final int[] nextLine = new int[3];
        int nextChat;
        Game game = new Game(random);
        long revision;
        int remaining, owner;
        final Chair[] chairs = new Chair[3];

        boolean near(ServerPlayer player, double radius) {
            return location.dimension().equals(player.level().dimension())
                    && location.pos().distToCenterSqr(player.position()) < radius*radius;
        }

        boolean closed;
        void close(MinecraftServer server) {
            closed = true;
            tables.remove(id);
            for (int i=0; i<3; i++) {
                if (chairs[i] != null) chairs[i].discard();
                if (ids[i] != null) members.remove(ids[i]);
            }
            for (var p : server.getPlayerList().getPlayers())
                if (near(p,16)) send(p, "");
        }

        Room(int id, GlobalPos location) { this.id = id; this.location = location; }
        int seat(ServerPlayer p) { return Arrays.asList(ids).indexOf(p.getUUID()); }
        int empty() { return Arrays.asList(names).indexOf(null); }
        int size() { return (int)Arrays.stream(names).filter(Objects::nonNull).count(); }
        String name(int i) { return names[i] == null ? "空位" : names[i]; }
        boolean bot(int i) { return ids[i] == null || offline[i]; }
        int host() {
            if (!bot(owner)) return owner;
            for (int i = 0; i < 3; i++) if (!bot(i)) return owner = i;
            return -1;
        }

        void fill(ServerPlayer p) {
            if (game.phase != Game.Phase.WAIT || seat(p) != host()) {
                tell(p, "仅等待中的桌主能补位");
                return;
            }
            while (empty() >= 0) {
                int i = empty();
                names[i] = "牌友 " + (i + 1);
            }
            game.deal();
            update(p.getServer(), "");
        }

        void leave(ServerPlayer p, boolean disconnected) {
            int i = seat(p);
            if (chairs[i] != null) chairs[i].discard();
            chairs[i] = null;
            if (disconnected && game.active()) {
                offline[i] = true;
            } else {
                members.remove(ids[i]);
                muted[i] = false;
                nextLine[i] = 0;
                ids[i] = null;
                names[i] = game.active() ? "牌友 " + (i + 1) : null;
                if (!disconnected) tell(p, "已离开 #" + id);
            }
            if (host() == -1) {
                close(p.getServer());
                return;
            }
            if (game.phase == Game.Phase.END) {
                game = new Game(random);
                Arrays.fill(ready, false);
                for (int j = 0; j < 3; j++) if (ids[j] == null) names[j] = null;
            }
            if (game.active()) {
                if (game.turn == i) remaining = Math.min(remaining, 30);
                broadcast(p.getServer(), "空缺座位由机器人接管");
            } else update(p.getServer(), "");
        }

        void restart(MinecraftServer server) {
            Arrays.fill(ready, false);
            game = new Game(random);
            game.deal();
            update(server, "");
        }

        void update(MinecraftServer server, String notice) {
            revision = ++sequence;
            remaining = game.active() ? (bot(game.turn) ? 30 : 600) : 0;
            if (game.phase == Game.Phase.END) {
                for (int i = 0; i < 3; i++) {
                    if (offline[i]) {
                        members.remove(ids[i]);
                        muted[i] = false;
                        nextLine[i] = 0;
                        ids[i] = null;
                        offline[i] = false;
                        names[i] = "牌友 " + (i + 1);
                    }
                    if (bot(i)) continue;
                    var p = server.getPlayerList().getPlayer(ids[i]);
                    if (p != null) tell(p, (game.winner == game.landlord ? "地主" : "农民")
                            + "获胜，本局得分 " + game.scores[i]);
                }
            }
            broadcast(server, notice);
            if (game.active() && !bot(game.turn)) {
                var p = server.getPlayerList().getPlayer(ids[game.turn]);
                if (p != null) {
                    p.playNotifySound(SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, .5f, 1.25f);
                }
            }
        }

        void broadcast(MinecraftServer server, String notice) {
            // Only a successful action has audio. Refreshes, spectators and reconnects get silent snapshots.
            Clips.Cue sound = game.pendingSound;
            game.pendingSound = null;
            for (int i = 0; i < 3; i++) {
                if (bot(i)) continue;
                var p = server.getPlayerList().getPlayer(ids[i]);
                if (p != null) send(p, notice, sound);
            }
            spectators(server);
        }

        void spectators(MinecraftServer server) {
            for (var p : server.getPlayerList().getPlayers())
                if (near(p,14) && seat(p) < 0) send(p, "");
        }

        void send(ServerPlayer p, String notice) {
            send(p,notice,null);
        }

        void send(ServerPlayer p, String notice, Clips.Cue sound) {
            int self = closed ? -1 : seat(p);
            Seat[] seats = new Seat[3];
            for (int i = 0; i < 3; i++) {
                String action = ready[i] ? "已准备" : game.actions[i];
                seats[i] = new Seat(name(i), Long.bitCount(game.hands[i]), bot(i) && names[i] != null,
                        action, game.scores[i]);
            }
            boolean revealed = game.phase == Game.Phase.PLAY || game.phase == Game.Phase.END;
            PacketDistributor.sendToPlayer(p, new State(id, revision, location.pos().asLong(), location.dimension().location().toString(),
                    self, closed ? -1 : host(), seats,
                    game.phase, game.turn, revealed ? game.landlord : -1, game.bid, game.multiplier,
                    self < 0 ? 0 : game.hands[self], revealed ? game.kitty : 0, game.last, game.target, game.leader,
                    game.winner, game.spring, remaining, notice, sound));
        }
    }
}
