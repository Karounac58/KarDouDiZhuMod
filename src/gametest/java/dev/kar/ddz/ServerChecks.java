package dev.kar.ddz;

import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.Map;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.neoforged.neoforge.network.registration.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder
@PrefixGameTestTemplate(false)
public final class ServerChecks {
    @SuppressWarnings("removal")
    private static ServerPlayer mock(GameTestHelper helper) {
        var p = helper.makeMockServerPlayerInLevel();
        // Embedded players skip the configuration handshake. Model its negotiated play channel.
        var id = Network.State.TYPE.id();
        ChannelAttributes.setPayloadSetup(p.connection.getConnection(), new NetworkPayloadSetup(
                Map.of(ConnectionProtocol.PLAY, Map.of(id, new NetworkChannel(id, "2")))));
        return p;
    }

    private static Network.State read(ServerPlayer p) {
        var channel = (EmbeddedChannel)p.connection.getConnection().channel();
        Network.State latest = null;
        for (Object obj; (obj = channel.readOutbound()) != null;) {
            if (obj instanceof ClientboundCustomPayloadPacket packet && packet.payload() instanceof Network.State state) {
                var buf = new FriendlyByteBuf(Unpooled.buffer());
                try {
                    Network.State.CODEC.encode(buf, state);
                    latest = Network.State.CODEC.decode(buf);
                } finally { buf.release(); }
            }
        }
        if (latest == null) throw new IllegalStateException("No state packet");
        return latest;
    }

    @GameTest(template = "village/plains/plains_lamp_1")
    public static void testTable(GameTestHelper helper) {
        for (String key : Clips.catalog()) {
            helper.assertTrue(BuiltInRegistries.SOUND_EVENT.containsKey(
                    ResourceLocation.fromNamespaceAndPath("karddz",key)), "Missing sound event "+key);
        }
        var id = ResourceLocation.fromNamespaceAndPath("karddz", "table");
        var block = BuiltInRegistries.BLOCK.get(id);
        helper.assertTrue(block instanceof TableBlock, "Table not registered");
        helper.assertTrue(block.asItem() == BuiltInRegistries.ITEM.get(id), "Missing table item");
        helper.assertTrue(helper.getLevel().getRecipeManager().byKey(id).isPresent(), "Missing recipe");
        BlockPos pos = new BlockPos(0, 1, 0);
        var center = helper.absolutePos(pos);
        for (int i=0;i<3;i++) {
            var seat = Chair.spot(center,i);
            helper.getLevel().setBlockAndUpdate(seat.below(),net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
            for(int j=0;j<3;j++) helper.getLevel().removeBlock(seat.above(j),false);
        }
        helper.setBlock(pos, block);
        block.setPlacedBy(helper.getLevel(), center, block.defaultBlockState(), null, block.asItem().getDefaultInstance());
        helper.assertBlockPresent(block, pos);
        var server = helper.getLevel().getServer();
        var commands = server.getCommands().getDispatcher();
        helper.assertTrue(commands.getRoot().getChild("ddz") != null, "Missing ddz");
        ServerPlayer player = mock(helper);
        ServerPlayer second = mock(helper);
        ServerPlayer third = mock(helper);
        ServerPlayer viewer = mock(helper);
        try {
            var source = player.createCommandSourceStack();
            viewer.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(center.north(4)));
            player.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(Chair.spot(center,0)));
            second.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(Chair.spot(center,1)));
            third.setPos(net.minecraft.world.phys.Vec3.atBottomCenterOf(Chair.spot(center,2)));
            helper.assertTrue(Rooms.sit(player, center) == 1, "Create failed");
            helper.assertTrue(player.getVehicle() instanceof Chair, "Not seated");
            helper.assertTrue(commands.execute("ddz voice coffee", source) == 1, "Voice command failed");
            var chat = read(player).sound();
            helper.assertTrue(chat.chat() && chat.voice().equals("chat_coffee"), "Missing voice line");
            helper.assertTrue(commands.execute("ddz voice dede",source)==0, "Voice cooldown missing");
            helper.assertTrue(commands.execute("ddz bots", source) == 1, "Bots failed");
            helper.assertTrue(commands.execute("ddz", source) == 1, "Reopen failed");
            helper.assertTrue(commands.execute("ddz leave", source) == 1, "Leave failed");
            Rooms.sit(player, helper.absolutePos(pos));
            int room = read(player).room();
            Rooms.sit(second, helper.absolutePos(pos));
            helper.assertTrue(commands.execute("ddz join "+room, third.createCommandSourceStack()) == 1, "Join failed");
            ServerPlayer[] users = {player, second, third};
            Network.State a = read(player), b = read(second), c = read(third);
            var audience = read(viewer);
            helper.assertTrue(audience.self() == -1 && audience.hand() == 0 && audience.kitty() == 0, "Spectator leak");
            helper.assertTrue(a.kitty() == 0 && b.kitty() == 0 && c.kitty() == 0, "Early reveal");
            helper.assertTrue(Long.bitCount(a.hand() | b.hand() | c.hand()) == 51, "Private hand overlap");
            Rooms.handle(users[a.turn()], new Network.Action(a.revision(), Network.Button.BID, 3));
            a = read(player);
            audience = read(viewer);
            helper.assertTrue(a.sound().voice().equals(Clips.bid(a.landlord(),3).voice()), "Wrong bid audio");
            helper.assertTrue(audience.sound() == null, "Spectator heard seat audio");
            commands.execute("ddz",source);
            helper.assertTrue(read(player).sound()==null,"Replayed announcement on refresh");
            helper.assertTrue(audience.hand() == 0 && audience.kitty() == a.kitty(), "Spectator reveal");
            helper.assertTrue(a.phase() == Game.Phase.PLAY && Long.bitCount(a.kitty()) == 3, "Failed to bid");
            for (int moves = 0; a.phase() == Game.Phase.PLAY && moves < 180; moves++) {
                Network.State own = a.turn() == 0 ? a : read(users[a.turn()]);
                long cards = Cards.suggest(own.hand(), own.target());
                Rooms.handle(users[a.turn()], new Network.Action(a.revision(), Network.Button.PLAY, cards));
                a = read(player);
                helper.assertTrue(a.sound()!=null && !a.sound().chat(), "Missing game announcement");
            }
            helper.assertTrue(a.phase() == Game.Phase.END, "Stuck game");
            for (ServerPlayer p : users) Rooms.handle(p, new Network.Action(a.revision(), Network.Button.READY, 0));
            helper.assertTrue(read(player).phase() == Game.Phase.BID, "Failed to restart");
            third.stopRiding();
            Rooms.tick(server);
            helper.assertTrue(read(third).self() == -1 && read(second).seats()[2].bot(), "Failed to stand up");
            helper.getLevel().removeBlock(center.east(),false);
            helper.assertTrue(!player.isPassenger() && !second.isPassenger() && !third.isPassenger(), "Stale chairs");
            helper.assertTrue(helper.getLevel().isEmptyBlock(center), "Stale table");
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            throw new IllegalStateException(e);
        } finally {
            server.getPlayerList().remove(player);
            server.getPlayerList().remove(second);
            server.getPlayerList().remove(third);
            server.getPlayerList().remove(viewer);
        }
        helper.succeed();
    }
}
