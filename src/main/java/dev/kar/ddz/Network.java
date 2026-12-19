package dev.kar.ddz;

import com.google.gson.Gson;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.function.Consumer;

final class Network {
    private static final Gson JSON = new Gson();
    static Consumer<State> clientReceiver = state -> {};

    enum Button { BID, PLAY, BOTS, READY }

    record Action(long revision, Button button, long value) implements CustomPacketPayload {
        static final Type<Action> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("karddz", "action"));
        static final StreamCodec<FriendlyByteBuf, Action> CODEC = CustomPacketPayload.codec(
                (packet, buf) -> buf.writeLong(packet.revision).writeEnum(packet.button).writeLong(packet.value),
                buf -> new Action(buf.readLong(), buf.readEnum(Button.class), buf.readLong()));
        @Override public Type<Action> type() { return TYPE; }
    }

    record Seat(String name, int count, boolean bot, String action, int score) {}

    // Only the viewing player's cards and public table data cross the network.
    record State(int room, long revision, long pos, String dimension, int self, int host, Seat[] seats,
                 Game.Phase phase, int turn, int landlord, int bid, int multiplier,
                 long hand, long kitty, long last, Cards.Move target, int leader, int winner, boolean spring,
                 int ticks, String notice, Clips.Cue sound) implements CustomPacketPayload {
        static final Type<State> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("karddz", "state"));
        static final StreamCodec<FriendlyByteBuf, State> CODEC = CustomPacketPayload.codec(
                (packet, buf) -> buf.writeUtf(JSON.toJson(packet)),
                buf -> JSON.fromJson(buf.readUtf(), State.class));
        @Override public Type<State> type() { return TYPE; }
    }

    static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("2");
        registrar.playToClient(State.TYPE, State.CODEC, (state, context) -> clientReceiver.accept(state));
        registrar.playToServer(Action.TYPE, Action.CODEC, (action, context) -> {
            if (context.player() instanceof ServerPlayer player) Rooms.handle(player, action);
        });
    }
}
